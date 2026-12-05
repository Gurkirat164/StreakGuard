package com.streakguard.app.domain

import com.streakguard.app.data.local.AppDatabase
import com.streakguard.app.data.local.CheckLog
import com.streakguard.app.data.prefs.SettingsStore
import com.streakguard.app.notify.NotificationHelper
import com.streakguard.app.platform.PlatformRegistry
import com.streakguard.app.util.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.diagnostics.DiagnosticEvent

/**
 * Runs the daily check for every enabled platform that has a username set:
 * fetch today's challenge, determine completion, and preserve the latest known data.
 * Scheduled notifications and bounded retries are owned by ReminderCheckWorker.
 */
class DailyCheckOrchestrator(
    private val registry: PlatformRegistry,
    private val settings: SettingsStore,
    private val db: AppDatabase,
    private val notifications: NotificationHelper,
    private val reminderState: com.streakguard.app.schedule.ReminderState,
    private val alarm: com.streakguard.app.notify.ChallengeAlarm,
    private val onCompleted: suspend () -> Unit,
) {
    private val checkMutex = Mutex()

    data class PlatformStatus(
        val platformId: String,
        val displayName: String,
        val challengeTitle: String?,
        val challengeUrl: String?,
        /** null = unknown */
        val completed: Boolean?,
        val streak: Int?,
        val difficulty: String?,
        val questionNumber: String?,
    )

    suspend fun runCheck(manual: Boolean): List<PlatformStatus> = checkMutex.withLock {
        completeHistoryReset()
        val today = TimeUtils.utcToday()
        Diagnostics.log(DiagnosticEvent.CHECK_STARTED, "manual" to manual, "day" to today)
        val results = mutableListOf<PlatformStatus>()

        for (platform in registry.platforms) {
            val account = settings.dailyReminderConfig.first()
            val enabled = if (platform.id == "leetcode") account.eligible else settings.enabled(platform.id).first()
            if (!enabled) { Diagnostics.log(DiagnosticEvent.CHECK_SKIPPED, "reason" to "platform_disabled"); continue }

            val username = runCatching { settings.username(platform.id).first() }.getOrDefault("")
            if (username.isBlank()) { Diagnostics.log(DiagnosticEvent.CHECK_SKIPPED, "reason" to "username_missing"); continue }

            val existing = db.checkLogDao().getForDate(platform.id, today)
                .takeIf { settings.checkedUsername(platform.id).first() == username }
            val completedDay = settings.isCompleted(platform.id, today)
            // Also adopt solved rows written by versions before the completion gate.
            if (completedDay || existing?.let { it.known && it.completed } == true) {
                Diagnostics.log(DiagnosticEvent.CHECK_SKIPPED, "reason" to "already_solved", "day" to today)
                if (!completedDay) {
                    settings.markCompleted(platform.id, username, today)
                }
                onCompleted()
                results.add(PlatformStatus(platform.id, platform.displayName, existing?.challengeTitle,
                    existing?.challengeUrl, true, existing?.streak, existing?.difficulty, existing?.questionNumber))
                continue
            }

            var challengeTitle: String? = null
            var challengeUrl: String? = null
            var completed: Boolean? = null
            var streak: Int? = null
            var difficulty: String? = null
            var questionNumber: String? = null
            try {
                val challenge = platform.getDailyChallenge()?.takeIf { it.utcDay == null || it.utcDay == today }
                challengeTitle = challenge?.title
                challengeUrl = challenge?.url
                difficulty = challenge?.difficulty
                questionNumber = challenge?.questionNumber
                completed = challenge?.let { platform.isCompletedToday(username, it, today) }
                // A newly configured account still needs its initial streak value.
                streak = if (completed == true && existing?.streak != null) existing.streak
                    else runCatching { platform.getStreak(username) }.getOrNull()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Diagnostics.log(DiagnosticEvent.API_FAILED, "error_type" to e.javaClass.simpleName)
                completed = null
            }

            val fetchedAnything = completed != null || challengeTitle != null
            // Never save or deliver a response for an account/day that changed in flight.
            if (TimeUtils.utcToday() != today || settings.username(platform.id).first() != username ||
                (platform.id == "leetcode" && settings.dailyReminderConfig.first().let { !it.eligible || it.account != account.account })) {
                Diagnostics.log(DiagnosticEvent.CHECK_SKIPPED, "reason" to "day_or_account_changed"); continue
            }
            if (completed == true) settings.markCompleted(platform.id, username, today)
            runCatching {
                // Never let a failed check wipe out today's good data: only
                // persist when we learned something or nothing was stored yet.
                if (fetchedAnything || existing == null) {
                    db.checkLogDao().insert(
                        CheckLog(
                            platformId = platform.id,
                            date = today,
                            completed = completed ?: existing?.completed ?: false,
                            known = completed != null || existing?.known == true,
                            checkedAtEpoch = System.currentTimeMillis(),
                            challengeTitle = challengeTitle ?: existing?.challengeTitle,
                            challengeUrl = challengeUrl ?: existing?.challengeUrl,
                            streak = streak ?: existing?.streak,
                            difficulty = difficulty ?: existing?.difficulty,
                            questionNumber = questionNumber ?: existing?.questionNumber,
                        )
                    )
                    settings.setCheckedUsername(platform.id, username)
                }
            }.onFailure { Diagnostics.log(DiagnosticEvent.DATABASE_FAILED, "error_type" to it.javaClass.simpleName) }
            Diagnostics.log(DiagnosticEvent.CHECK_FINISHED, "day" to today, "completed" to completed, "known" to (completed != null))

            results.add(
                PlatformStatus(
                    platformId = platform.id,
                    displayName = platform.displayName,
                    challengeTitle = challengeTitle,
                    challengeUrl = challengeUrl,
                    completed = completed,
                    streak = streak,
                    difficulty = difficulty,
                    questionNumber = questionNumber,
                )
            )
            if (completed == true) {
                alarm.stopFor(platform.id, today)
                notifications.cancelReminders(platform.id)
                onCompleted()
            }
        }
        if (results.isNotEmpty() && results.all { it.completed != null }) {
            reminderState.recovered()
            notifications.cancelFailure()
        }
        results
    }

    /** Delivery shares the check lock: a concurrent solve cannot race a stale reminder. */
    suspend fun <T> ifUnsolved(day: String, action: suspend () -> T): T? = checkMutex.withLock {
        if (day != TimeUtils.utcToday() || settings.isCompleted(day = day)) null else action()
    }

    internal suspend fun <T> updateReminderSettings(change: suspend () -> T): T = checkMutex.withLock { change() }

    /** Replace account state under the check lock so old responses cannot repopulate its cache. */
    suspend fun changeUsername(username: String, verified: Boolean) = checkMutex.withLock {
        settings.saveLeetCodeAccount(username, verified)
        completeHistoryReset()
        notifications.cancelPlatformReminder(com.streakguard.app.schedule.ReminderKind.ACTIVITY)
        notifications.cancelReminders("leetcode")
        notifications.cancelInvalidUsername()
        alarm.stop()
    }

    suspend fun finishUsernameValidation(account: UsernameAccount, exists: Boolean) = checkMutex.withLock {
        if (settings.finishUsernameValidation(account, exists) && !exists) {
            notifications.notifyInvalidUsername(settings.hapticsEnabled.first())
        }
    }

    suspend fun finishProfileAccessCheck(account: UsernameAccount,
        access: com.streakguard.app.platform.leetcode.ProfileAccess) = checkMutex.withLock {
        if (settings.finishProfileAccessCheck(account, access) &&
            access != com.streakguard.app.platform.leetcode.ProfileAccess.PUBLIC) {
            notifications.cancelReminders("leetcode")
            alarm.stop()
        }
    }

    /** Serialize deletion with checks so an in-flight fetch cannot restore deleted data. */
    suspend fun clearUserData() = checkMutex.withLock {
        settings.clearUserData()
        completeHistoryReset()
        notifications.cancelAll()
        alarm.stop()
    }

    suspend fun recoverInterruptedHistoryReset() = checkMutex.withLock { completeHistoryReset() }

    private suspend fun completeHistoryReset() {
        if (settings.historyResetPending.first()) {
            db.checkLogDao().deleteAll()
            reminderState.clear()
            settings.finishHistoryReset()
        }
    }
}
