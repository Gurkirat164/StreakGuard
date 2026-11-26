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
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val LEETCODE = "leetcode"
private const val REFRESH_WORK = "leetcode_extra_reminder_refresh"
private const val PERIODIC_WORK = "leetcode_extra_reminder_periodic"
private val extraKinds = listOf(ReminderKind.CONTESTS, ReminderKind.ACTIVITY)

class PlatformReminderScheduler(private val context: Context, private val settings: SettingsStore) {
    suspend fun refresh() {
        val work = WorkManager.getInstance(context)
        val enabled = settings.enabled(LEETCODE).first()
        val active = extraKinds.filter { enabled && settings.platformRemindersEnabled(it).first() }
        (extraKinds - active.toSet()).forEach { work.cancelAllWorkByTag(it.key) }
        if (active.isEmpty()) {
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

    internal fun enqueue(kind: ReminderKind, deadline: Instant, offsets: List<Int>, title: String, slug: String = "") {
        val work = WorkManager.getInstance(context)
        val now = Instant.now()
        offsets.forEach { minutes ->
            val trigger = deadline.minusSeconds(minutes * 60L)
            if (!trigger.isAfter(now)) return@forEach
            val request = OneTimeWorkRequestBuilder<PlatformReminderWorker>()
                .setInitialDelay(trigger.toEpochMilli() - now.toEpochMilli(), TimeUnit.MILLISECONDS)
                .addTag(kind.key)
                .setInputData(workDataOf("kind" to kind.key, "deadline" to deadline.epochSecond,
                    "minutes" to minutes, "title" to title, "slug" to slug))
                .build()
            val key = listOf(kind.key, slug, deadline.epochSecond, minutes).joinToString(":")
            work.enqueueUniqueWork(key, ExistingWorkPolicy.KEEP, request)
        }
    }
}

class PlatformReminderRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as StreakGuardApp).container
        val settings = container.settingsStore
        if (!settings.enabled(LEETCODE).first()) return Result.success()

        val activity = ReminderKind.ACTIVITY
        if (settings.platformRemindersEnabled(activity).first()) {
            val offsets = settings.platformReminderMinutes(activity).first()
            val today = com.streakguard.app.util.TimeUtils.utcToday()
            val reset = ReminderPolicy.reset(today)
            container.platformReminderScheduler.enqueue(activity, reset, offsets, "Activity streak reminder")
            container.platformReminderScheduler.enqueue(activity, reset.plusSeconds(86400), offsets, "Activity streak reminder")
        }

        val contests = ReminderKind.CONTESTS
        if (settings.platformRemindersEnabled(contests).first()) {
            val offsets = settings.platformReminderMinutes(contests).first()
            if (offsets.isEmpty()) return Result.success()
            val upcoming = container.leetCodeApi.getUpcomingContests() ?: return Result.retry()
            upcoming.forEach {
                container.platformReminderScheduler.enqueue(contests, it.start, offsets, it.title, it.slug)
            }
        }
        return Result.success()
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
}
