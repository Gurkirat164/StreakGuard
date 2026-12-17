package com.streakguard.app.di

import android.content.Context
import okhttp3.OkHttpClient
import com.streakguard.app.data.local.AppDatabase
import com.streakguard.app.data.prefs.SettingsStore
import com.streakguard.app.domain.DailyCheckOrchestrator
import com.streakguard.app.notify.NotificationHelper
import com.streakguard.app.platform.PlatformRegistry
import com.streakguard.app.platform.contests.ContestApi
import com.streakguard.app.platform.contests.ContestRepository
import com.streakguard.app.platform.leetcode.LeetCodeApi
import com.streakguard.app.platform.leetcode.LeetCodePlatform
import com.streakguard.app.schedule.AlarmScheduler
import com.streakguard.app.widget.ContestWidgetProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Manual dependency container (no DI framework). Everything is lazy so the
 * app starts fast and receivers only pay for what they use.
 */
class AppContainer(context: Context,
    diagnosticsPolicy: com.streakguard.app.diagnostics.DiagnosticsAccessPolicy = com.streakguard.app.diagnostics.DiagnosticsFeaturePolicy) {

    private val appContext = context.applicationContext

    /** Application context for APIs that need it (e.g. device locale/format). */
    fun appContext(): android.content.Context = appContext

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val leetCodeApi: LeetCodeApi by lazy { LeetCodeApi(okHttpClient) }
    internal val contestRepository by lazy {
        ContestRepository(
            fetch = ContestApi(okHttpClient, leetCodeApi)::schedule,
            readCache = settingsStore::contestCacheSnapshot,
            writeCache = settingsStore::setContestCache,
            onUpdated = { platform -> platformReminderScheduler.reconcileContests(platform) },
            onFeedsChanged = { ContestWidgetProvider.refreshDisplay(appContext) },
        )
    }

    val platformRegistry: PlatformRegistry by lazy {
        PlatformRegistry(
            listOf(
                // To add a platform: implement StreakPlatform, then add one line here.
                LeetCodePlatform(leetCodeApi),
            )
        )
    }

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val diagnostics by lazy { com.streakguard.app.diagnostics.DiagnosticsService(appContext, settingsStore, diagnosticsPolicy) }
    val reminderState by lazy { com.streakguard.app.schedule.ReminderState(appContext) }
    val challengeAlarm by lazy { com.streakguard.app.notify.ChallengeAlarm(appContext) }

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }

    val notificationHelper: NotificationHelper by lazy { NotificationHelper(appContext) }

    val alarmScheduler: AlarmScheduler by lazy { AlarmScheduler(appContext, settingsStore, reminderState) }
    internal val platformReminderScheduler: com.streakguard.app.schedule.PlatformReminderScheduler by lazy {
        com.streakguard.app.schedule.PlatformReminderScheduler(appContext, settingsStore, notificationHelper) { platform ->
            contestRepository.contests(platform).first().orEmpty()
        }
    }
    val syncScheduler by lazy { com.streakguard.app.schedule.SyncScheduler(appContext, settingsStore) }
    val usernameValidationScheduler by lazy { com.streakguard.app.schedule.UsernameValidationScheduler(appContext) }
    val usernameManager by lazy {
        com.streakguard.app.domain.UsernameManager(
            profileExists = leetCodeApi::profileExists,
            saveAccount = { username, verified -> checkOrchestrator.changeUsername(username, verified) },
            readAccount = { settingsStore.usernameAccount.first() },
            completeValidation = { account, exists -> checkOrchestrator.finishUsernameValidation(account, exists) },
            enqueueRefresh = usernameValidationScheduler::enqueue,
            checkProfileAccess = leetCodeApi::checkProfile,
            completeAccessCheck = { account, access -> checkOrchestrator.finishProfileAccessCheck(account, access) },
        )
    }

    val checkOrchestrator: DailyCheckOrchestrator by lazy {
        DailyCheckOrchestrator(
            registry = platformRegistry,
            settings = settingsStore,
            db = database,
            notifications = notificationHelper,
            reminderState = reminderState,
            alarm = challengeAlarm,
            onCompleted = ::stopCompletedDayWork,
        )
    }

    internal suspend fun setDailyRemindersEnabled(enabled: Boolean) {
        checkOrchestrator.updateReminderSettings { settingsStore.setRemindersEnabled(enabled) }
        if (!enabled) {
            androidx.work.WorkManager.getInstance(appContext).cancelAllWorkByTag("countdown_reminder")
            notificationHelper.cancelReminders("leetcode")
            challengeAlarm.stop()
        }
        alarmScheduler.rescheduleFromSettings("daily_reminders_changed")
    }

    suspend fun stopCompletedDayWork() {
        // Keep tomorrow's daily alarms and the UTC-midnight refresh.
        alarmScheduler.rescheduleFromSettings("day_completed")
        notificationHelper.cancelReminders("leetcode")
        challengeAlarm.stopFor("leetcode", com.streakguard.app.util.TimeUtils.utcToday())
        syncScheduler.cancel()
        androidx.work.WorkManager.getInstance(appContext).cancelAllWorkByTag("countdown_reminder")
    }
}
