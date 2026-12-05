package com.streakguard.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.*
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.diagnostics.DiagnosticEvent
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.util.TimeUtils
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/** Re-arms the next UTC rollover before handing the check off to durable work. */
class MidnightRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val container = (context.applicationContext as StreakGuardApp).container
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatching { container.alarmScheduler.scheduleMidnightRefresh() }
                Diagnostics.log(DiagnosticEvent.MIDNIGHT_RECEIVED)
                val day = TimeUtils.utcToday()
                val request = OneTimeWorkRequestBuilder<MidnightRefreshWorker>()
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
                    .setInputData(workDataOf("day" to day)).build()
                WorkManager.getInstance(context).enqueueUniqueWork("midnight_refresh:$day",
                    ExistingWorkPolicy.KEEP, request).await()
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                Diagnostics.failure("midnight_enqueue", error)
            } finally {
                pending.finish()
            }
        }
    }
}

class MidnightRefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (inputData.getString("day") != TimeUtils.utcToday()) return Result.success()
        val container = (applicationContext as StreakGuardApp).container
        container.alarmScheduler.rescheduleFromSettings("midnight_rearm")
        container.syncScheduler.schedule(container.settingsStore.syncInterval.first())
        container.platformReminderScheduler.refresh()
        val results = container.checkOrchestrator.runCheck(manual = false)
        val unavailable = results.isNotEmpty() && results.all { it.completed == null && it.challengeTitle == null }
        return if (unavailable && runAttemptCount < 6) Result.retry() else Result.success()
    }
}
