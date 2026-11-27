package com.streakguard.app.schedule

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.data.prefs.SettingsStore
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.ContestPlatform
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val LEETCODE = "leetcode"
private const val REFRESH_WORK = "leetcode_extra_reminder_refresh"
private const val PERIODIC_WORK = "leetcode_extra_reminder_periodic"
private val extraKinds = listOf(ReminderKind.CONTESTS, ReminderKind.ACTIVITY)
private val otherContestPlatforms = ContestPlatform.entries.filter { it != ContestPlatform.LEETCODE }

private fun contestWorkTag(platform: ContestPlatform) = "contests_${platform.key}"

class PlatformReminderScheduler(private val context: Context, private val settings: SettingsStore) {
    suspend fun refresh() {
        val work = WorkManager.getInstance(context)
        val enabled = settings.enabled(LEETCODE).first()
        val active = extraKinds.filter { enabled && settings.platformRemindersEnabled(it).first() }
        (extraKinds - active.toSet()).forEach { work.cancelAllWorkByTag(it.key) }
        val activeContestPlatforms = otherContestPlatforms.filter { settings.contestRemindersEnabled(it).first() }
        (otherContestPlatforms - activeContestPlatforms.toSet()).forEach { work.cancelAllWorkByTag(contestWorkTag(it)) }
        if (active.isEmpty() && activeContestPlatforms.isEmpty()) {
            work.cancelUniqueWork(PERIODIC_WORK)
            work.cancelUniqueWork(REFRESH_WORK)
            return
        }
        work.enqueueUniqueWork(REFRESH_WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PlatformReminderRefreshWorker>().build())
        work.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PlatformReminderRefreshWorker>(6, TimeUnit.HOURS)
                .setInitialDelay(6, TimeUnit.HOURS).build())
    }

    internal suspend fun scheduleContests(platform: ContestPlatform, contests: List<Contest>) {
        if (platform == ContestPlatform.LEETCODE && !settings.enabled(LEETCODE).first()) return
        if (!settings.contestRemindersEnabled(platform).first()) return
        val offsets = settings.contestReminderMinutes(platform).first()
        contests.forEach {
            enqueue(ReminderKind.CONTESTS, it.start, offsets, it.title, it.id, platform)
        }
    }

    internal fun enqueue(
        kind: ReminderKind,
        deadline: Instant,
        offsets: List<Int>,
        title: String,
        slug: String = "",
        platform: ContestPlatform = ContestPlatform.LEETCODE,
    ) {
        val work = WorkManager.getInstance(context)
        val now = Instant.now()
        offsets.forEach { minutes ->
            val trigger = deadline.minusSeconds(minutes * 60L)
            if (!trigger.isAfter(now)) return@forEach
            val tag = if (platform == ContestPlatform.LEETCODE) kind.key else contestWorkTag(platform)
            val request = OneTimeWorkRequestBuilder<PlatformReminderWorker>()
                .setInitialDelay(trigger.toEpochMilli() - now.toEpochMilli(), TimeUnit.MILLISECONDS)
                .addTag(tag)
                .setInputData(workDataOf("kind" to kind.key, "deadline" to deadline.epochSecond,
                    "minutes" to minutes, "title" to title, "slug" to slug, "platform" to platform.key))
                .build()
            val key = listOf(tag, slug, deadline.epochSecond, minutes).joinToString(":")
            work.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request)
        }
    }
}

class PlatformReminderRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = coroutineScope {
        val container = (applicationContext as StreakGuardApp).container
        val settings = container.settingsStore
        val leetCodeEnabled = settings.enabled(LEETCODE).first()

        val activity = ReminderKind.ACTIVITY
        if (leetCodeEnabled && settings.platformRemindersEnabled(activity).first()) {
            val offsets = settings.platformReminderMinutes(activity).first()
            val today = com.streakguard.app.util.TimeUtils.utcToday()
            val reset = ReminderPolicy.reset(today)
            container.platformReminderScheduler.enqueue(activity, reset, offsets, "Activity streak reminder")
            container.platformReminderScheduler.enqueue(activity, reset.plusSeconds(86400), offsets, "Activity streak reminder")
        }

        val feeds = ContestPlatform.entries.filter { platform ->
            (platform != ContestPlatform.LEETCODE || leetCodeEnabled) &&
                settings.contestRemindersEnabled(platform).first() &&
                settings.contestReminderMinutes(platform).first().isNotEmpty()
        }.map { platform ->
            async {
                val upcoming = container.contestRepository.refresh(platform) ?: return@async false
                container.platformReminderScheduler.scheduleContests(platform, upcoming)
                true
            }
        }
        if (feeds.awaitAll().all { it }) Result.success() else Result.retry()
    }
}

class PlatformReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as StreakGuardApp).container
        val store = container.settingsStore
        val kind = extraKinds.firstOrNull { it.key == inputData.getString("kind") } ?: return Result.failure()
        val leadTime = inputData.getInt("minutes", 0)
        val deadline = Instant.ofEpochSecond(inputData.getLong("deadline", 0))
        val title = inputData.getString("title") ?: return Result.failure()
        val platform = inputData.getString("platform")?.let { key -> ContestPlatform.entries.firstOrNull { it.key == key } }
            ?: ContestPlatform.LEETCODE
        if (platform != ContestPlatform.LEETCODE) return notifyContest(platform, deadline, leadTime)
        suspend fun isCurrent(): Boolean =
            Instant.now().isBefore(deadline) && store.enabled(LEETCODE).first() &&
                store.platformRemindersEnabled(kind).first() && leadTime in store.platformReminderMinutes(kind).first()
        if (!isCurrent()) return Result.success()

        val body: String
        val url: String
        when (kind) {
            ReminderKind.ACTIVITY -> {
                val username = store.username(LEETCODE).first()
                if (username.isBlank()) return Result.success()
                val latest = container.leetCodeApi.getRecentSubmissions(username, limit = 1) ?: return Result.retry()
                if (store.username(LEETCODE).first() != username ||
                    latest.any { it.timestamp >= deadline.epochSecond - 86400 }) return Result.success()
                body = "Solve a LeetCode problem before the daily reset to keep your activity streak."
                url = "https://leetcode.com/problemset/"
            }
            ReminderKind.CONTESTS -> {
                val slug = inputData.getString("slug") ?: return Result.failure()
                body = "Your LeetCode contest starts soon."
                url = "https://leetcode.com/contest/" + android.net.Uri.encode(slug) + "/"
            }
            ReminderKind.DAILY_POTD -> return Result.failure()
        }
        val haptics = store.hapticsEnabled.first()
        if (isCurrent()) container.notificationHelper.notifyPlatformReminder(kind, title, body, url, haptics)
        return Result.success()
    }

    private suspend fun notifyContest(platform: ContestPlatform, deadline: Instant, leadTime: Int): Result {
        val container = (applicationContext as StreakGuardApp).container
        val settings = container.settingsStore
        val slug = inputData.getString("slug") ?: return Result.failure()
        val contest = container.contestRepository.contests(platform).first()
            ?.firstOrNull { it.id == slug && it.start == deadline } ?: return Result.success()
        val haptics = settings.hapticsEnabled.first()
        if (settings.contestRemindersEnabled(platform).first() &&
            leadTime in settings.contestReminderMinutes(platform).first() && Instant.now().isBefore(deadline)) {
            container.notificationHelper.notifyPlatformReminder(
                ReminderKind.CONTESTS, contest.title, "Your ${platform.displayName} contest starts soon.",
                platform.contestUrl(contest.id), haptics, platform,
            )
        }
        return Result.success()
    }
}
