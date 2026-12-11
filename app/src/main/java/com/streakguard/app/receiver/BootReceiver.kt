package com.streakguard.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.widget.ContestWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

/**
 * Re-arms the daily alarm after a reboot. Note: Android only delivers
 * BOOT_COMPLETED to apps the user has launched at least once.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
            android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        if (intent.action != android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            ContestWidgetProvider.refresh(context)
        }
        com.streakguard.app.diagnostics.Diagnostics.critical(com.streakguard.app.diagnostics.DiagnosticEvent.SYSTEM_EVENT,
            "kind" to intent.action)
        val pending = goAsync()
        val app = context.applicationContext as StreakGuardApp
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (intent.action == android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED &&
                    !app.container.alarmScheduler.isExactAlarmAllowed()) return@launch
                app.container.checkOrchestrator.recoverInterruptedHistoryReset()
                app.container.alarmScheduler.rescheduleFromSettings("system_${intent.action?.substringAfterLast('.')}")
                app.container.alarmScheduler.scheduleMidnightRefresh()
                app.container.platformReminderScheduler.refresh()
                if (intent.action != Intent.ACTION_TIMEZONE_CHANGED) app.container.challengeAlarm.restore()
                app.container.syncScheduler.schedule(app.container.settingsStore.syncInterval.first())
                if (app.container.settingsStore.usernameAccount.first().status == com.streakguard.app.domain.UsernameStatus.PENDING) {
                    app.container.usernameValidationScheduler.enqueue()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
