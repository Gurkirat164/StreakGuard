package com.streakguard.app.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.work.*
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.data.prefs.SettingsStore
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.notify.NotificationHelper
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.leetcode.ProfileAccess
import com.streakguard.app.util.TimeUtils
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val DELIVERY_TAG = "platform_reminder_delivery"
private const val REFRESH_TAG = "contest_feed_refresh"
private const val ACTIVITY_TAG = "activity-streak"
private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

internal data class ContestAlert(val platform: ContestPlatform, val slug: String, val start: Instant, val minutes: Int) {
    val key get() = "${platform.key}:$slug:${start.epochSecond}:$minutes"
    val at get() = start.minusSeconds(minutes * 60L)

    companion object {
        fun parse(key: String?): ContestAlert? {
            val parts = key?.split(':')?.takeIf { it.size == 4 } ?: return null
            val platform = ContestPlatform.entries.firstOrNull { it.key == parts[0] } ?: return null
            val slug = parts[1].takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) } ?: return null
            val start = parts[2].toLongOrNull()?.let { runCatching { Instant.ofEpochSecond(it) }.getOrNull() } ?: return null
            val minutes = parts[3].toIntOrNull()?.takeIf { it in 1..ReminderKind.CONTESTS.maxMinutes } ?: return null
            return ContestAlert(platform, slug, start, minutes)
        }
    }
}

internal fun desiredContestAlerts(
    platform: ContestPlatform,
    contests: List<Contest>,
    offsets: List<Int>,
    now: Instant,
): Set<ContestAlert> {
    val horizon = now.plus(Duration.ofDays(3))
    return contests.asSequence().filter { it.start > now }.flatMap { contest ->
        val alerts = offsets.map { ContestAlert(platform, contest.id, contest.start, it) }
        val catchUp = alerts.filter { it.at <= now }.maxByOrNull { it.at }
        (alerts.filter { it.at > now && it.at <= horizon } + listOfNotNull(catchUp)).asSequence()
    }.toSet()
}

@android.annotation.SuppressLint("ApplySharedPref", "UseKtx")
internal class PlatformReminderScheduler(
    private val context: Context,
    private val settings: SettingsStore,
    private val notifications: NotificationHelper,
    private val contests: suspend (ContestPlatform) -> List<Contest>,
) {
    private val mutex = Mutex()
    private val refreshMutex = Mutex()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val work = WorkManager.getInstance(context)
    private val state = context.getSharedPreferences("platform_reminder_alarms", Context.MODE_PRIVATE)

    suspend fun refresh() = refreshMutex.withLock {
        if (!state.getBoolean("legacy_work_removed", false)) {
            for (name in listOf("leetcode_extra_reminder_refresh", "leetcode_extra_reminder_periodic")) {
                work.cancelUniqueWork(name).await()
            }
            for (tag in listOf("contests", ACTIVITY_TAG) + ContestPlatform.entries.map { "contests_${it.key}" }) {
                work.cancelAllWorkByTag(tag).await()
            }
            check(state.edit().putBoolean("legacy_work_removed", true).commit())
        }
        for (platform in ContestPlatform.entries) {
            reconcileContests(platform)
            val name = "$REFRESH_TAG:${platform.key}"
            if (offsets(platform).isEmpty()) {
                work.cancelUniqueWork(name).await()
                work.cancelUniqueWork("$name:now").await()
                continue
            }
            val input = workDataOf("platform" to platform.key)
            work.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<PlatformReminderRefreshWorker>(1, TimeUnit.HOURS)
                    .setInitialDelay(1, TimeUnit.HOURS).setConstraints(connected)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInputData(input).addTag(REFRESH_TAG).build()).await()
            work.enqueueUniqueWork("$name:now", ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<PlatformReminderRefreshWorker>().setConstraints(connected)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInputData(input).addTag(REFRESH_TAG).build()).await()
        }
        scheduleActivity()
    }

    private suspend fun offsets(platform: ContestPlatform): List<Int> =
        if (platform in settings.todayContestPlatforms.first()) settings.contestReminderMinutes(platform).first() else emptyList()

    suspend fun reconcileContests(platform: ContestPlatform) = mutex.withLock {
        val now = Instant.now()
        val name = "scheduled_${platform.key}"
        val offsets = offsets(platform)
        val desired = desiredContestAlerts(platform, if (offsets.isEmpty()) emptyList() else contests(platform), offsets, now)
        val previous = state.getStringSet(name, emptySet()).orEmpty().toSet()
        val wanted = desired.filterNot { delivered(it) }.associateBy(ContestAlert::key)
        // Journal the union first so an interruption after arming can still be reconciled.
        check(state.edit().putStringSet(name, previous + wanted.keys).commit())
        for (key in previous - wanted.keys) {
            pending(key, PendingIntent.FLAG_NO_CREATE)?.let { alarms.cancel(it); it.cancel() }
            work.cancelUniqueWork("$DELIVERY_TAG:$key").await()
        }
        for ((key, alert) in wanted) {
            val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            if (alert.at > now && exactAllowed && armExact(alert)) continue
            if (alert.at > now) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alert.at.toEpochMilli(),
                checkNotNull(pending(key)))
            enqueueDelivery(work, alert, Duration.between(now, alert.at).toMillis().coerceAtLeast(0))
        }
        check(state.edit().putStringSet(name, wanted.keys).apply {
            for ((key, value) in state.all) {
                if (key.startsWith("delivered_") && value is Long && value <= now.epochSecond) remove(key)
            }
        }.commit())
    }

    private fun pending(key: String, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, Intent(context, ContestReminderReceiver::class.java)
            .setData(Uri.Builder().scheme("streakguard").authority("contest-reminder").appendPath(key).build()),
            flags or PendingIntent.FLAG_IMMUTABLE)

    private fun armExact(alert: ContestAlert): Boolean = try {
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, alert.at.toEpochMilli(), checkNotNull(pending(alert.key)))
        true
    } catch (_: SecurityException) {
        false
    }

    private fun delivered(alert: ContestAlert) = state.contains("delivered_${alert.key}")

    suspend fun deliverContest(alert: ContestAlert): Boolean = mutex.withLock {
        val now = Instant.now()
        if (now < alert.at || now >= alert.start || delivered(alert) || alert.minutes !in offsets(alert.platform)) {
            return@withLock true
        }
        val contest = contests(alert.platform).firstOrNull { it.id == alert.slug && it.start == alert.start }
            ?: return@withLock true
        val posted = notifications.notifyPlatformReminder(ReminderKind.CONTESTS, contest.title,
            "Your ${alert.platform.displayName} contest starts soon.", alert.platform.contestUrl(contest.id),
            settings.hapticsEnabled.first(), alert.platform, contest.id)
        if (posted) check(state.edit().putLong("delivered_${alert.key}", alert.start.epochSecond).commit())
        posted
    }

    private suspend fun scheduleActivity() {
        val kind = ReminderKind.ACTIVITY
        val config = settings.dailyReminderConfig.first()
        val offsets = if (config.eligible && settings.platformRemindersEnabled(kind).first()) {
            settings.platformReminderMinutes(kind).first()
        } else emptyList()
        if (offsets.isEmpty()) {
            work.cancelAllWorkByTag(ACTIVITY_TAG).await()
            return
        }
        val now = Instant.now()
        val reset = ReminderPolicy.reset(TimeUtils.utcToday())
        for (deadline in listOf(reset, reset.plusSeconds(86_400))) {
            for (minutes in offsets) {
                val trigger = deadline.minusSeconds(minutes * 60L)
                if (trigger <= now) continue
                val request = OneTimeWorkRequestBuilder<PlatformReminderWorker>()
                    .setInitialDelay(Duration.between(now, trigger).toMillis(), TimeUnit.MILLISECONDS)
                    .setConstraints(connected).addTag(ACTIVITY_TAG)
                    .setInputData(workDataOf("activity_deadline" to deadline.epochSecond, "minutes" to minutes,
                        "account_revision" to config.account.revision)).build()
                work.enqueueUniqueWork("$ACTIVITY_TAG:${config.account.revision}:${deadline.epochSecond}:$minutes",
                    ExistingWorkPolicy.KEEP, request).await()
            }
        }
    }

    companion object {
        internal val diagnosticWorkTags = listOf(DELIVERY_TAG, REFRESH_TAG, ACTIVITY_TAG)
    }
}

private suspend fun enqueueDelivery(work: WorkManager, alert: ContestAlert, delayMillis: Long = 0) {
    val request = OneTimeWorkRequestBuilder<PlatformReminderWorker>()
        .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
        .setInputData(workDataOf("contest_alert" to alert.key)).addTag(DELIVERY_TAG).build()
    work.enqueueUniqueWork("$DELIVERY_TAG:${alert.key}", ExistingWorkPolicy.KEEP, request).await()
}

class ContestReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alert = ContestAlert.parse(intent.data?.lastPathSegment) ?: return
        val pending = goAsync()
        val scheduler = (context.applicationContext as StreakGuardApp).container.platformReminderScheduler
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (!scheduler.deliverContest(alert)) enqueueDelivery(WorkManager.getInstance(context), alert)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Diagnostics.failure("contest_delivery", error)
            } finally {
                pending.finish()
            }
        }
    }
}

class PlatformReminderRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val platform = ContestPlatform.entries.firstOrNull { it.key == inputData.getString("platform") }
            ?: return Result.success()
        val container = (applicationContext as StreakGuardApp).container
        if (platform !in container.settingsStore.todayContestPlatforms.first() ||
            container.settingsStore.contestReminderMinutes(platform).first().isEmpty()) return Result.success()
        val refreshed = container.contestRepository.refresh(setOf(platform))
        return if (platform !in refreshed && runAttemptCount < 3) Result.retry() else Result.success()
    }
}

class PlatformReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as StreakGuardApp).container
        val alert = ContestAlert.parse(inputData.getString("contest_alert"))
        if (alert != null) {
            val posted = container.platformReminderScheduler.deliverContest(alert)
            return if (!posted && runAttemptCount < 3 && Instant.now() < alert.start) Result.retry() else Result.success()
        }

        val deadline = Instant.ofEpochSecond(inputData.getLong("activity_deadline", 0))
        val minutes = inputData.getInt("minutes", 0)
        val store = container.settingsStore
        val kind = ReminderKind.ACTIVITY
        val account = store.dailyReminderConfig.first().account
        suspend fun isCurrent(): Boolean {
            val config = store.dailyReminderConfig.first()
            return Instant.now() < deadline && config.eligible && config.account == account &&
                config.account.revision == inputData.getString("account_revision") &&
                store.platformRemindersEnabled(kind).first() && minutes in store.platformReminderMinutes(kind).first()
        }
        if (!isCurrent()) return Result.success()
        val access = store.leetCodeProfileAccess.first()
        if (access in setOf(ProfileAccess.RESTRICTED, ProfileAccess.NO_SUBMISSIONS, ProfileAccess.NOT_FOUND)) return Result.success()
        val latest = container.leetCodeApi.getRecentSubmissions(account.username, limit = 1)
            ?: return if (runAttemptCount < 3) Result.retry() else Result.success()
        if (latest.any { it.timestamp >= deadline.epochSecond - 86_400 }) return Result.success()
        val posted = container.checkOrchestrator.updateReminderSettings {
            !isCurrent() || container.notificationHelper.notifyPlatformReminder(kind, "Activity streak reminder",
                "Solve a LeetCode problem before the daily reset to keep your activity streak.",
                "https://leetcode.com/problemset/", store.hapticsEnabled.first())
        }
        if (!posted && runAttemptCount < 3) return Result.retry()
        return Result.success()
    }
}
