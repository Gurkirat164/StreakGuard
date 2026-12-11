package com.streakguard.app.schedule

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.widget.ContestWidgetProvider
import com.streakguard.app.widget.contestWidgetSchedule
import com.streakguard.app.widget.publish
import com.streakguard.app.widget.widgetContestPlatforms
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class ContestWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container get() = (applicationContext as StreakGuardApp).container

    override suspend fun doWork(): Result {
        if (ContestWidgetProvider.widgetIds(applicationContext).isEmpty()) return Result.success()
        if (inputData.getBoolean(FETCH, false)) {
            coroutineScope {
                widgetContestPlatforms.forEach { platform ->
                    launch {
                        try {
                            container.contestRepository.refresh(platform)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Diagnostics.failure("contest_widget_feed", error)
                        }
                    }
                }
            }
        }
        updateWidget(loading = inputData.getBoolean(INITIAL_DISPLAY, false))
        return Result.success()
    }

    private suspend fun updateWidget(loading: Boolean = false) = updateMutex.withLock {
        val ids = ContestWidgetProvider.widgetIds(applicationContext)
        if (ids.isEmpty()) return@withLock
        val schedule = container.contestWidgetSchedule(loading)
        schedule.publish(applicationContext, ids)
        ContestWidgetProvider.scheduleBoundary(applicationContext, schedule.boundary)
    }

    companion object {
        private const val PERIODIC_WORK = "contest_widget_refresh"
        private const val FIRST_LOAD_WORK = "contest_widget_initial_load"
        private const val DISPLAY_WORK = "contest_widget_display"
        private const val FETCH = "fetch"
        private const val INITIAL_DISPLAY = "initial_display"
        private val updateMutex = Mutex()

        internal fun start(context: Context) {
            val work = WorkManager.getInstance(context)
            refreshDisplay(context, initial = true)
            work.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ContestWidgetWorker>(30, TimeUnit.MINUTES)
                    .setInitialDelay(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInputData(workDataOf(FETCH to true)).build())
            work.enqueueUniqueWork(FIRST_LOAD_WORK, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ContestWidgetWorker>()
                    .setInputData(workDataOf(FETCH to true)).build())
        }

        internal fun refreshDisplay(context: Context, initial: Boolean = false) {
            WorkManager.getInstance(context).enqueueUniqueWork(DISPLAY_WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ContestWidgetWorker>()
                    .setInputData(workDataOf(INITIAL_DISPLAY to initial)).build())
        }

        internal fun cancel(context: Context) {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(PERIODIC_WORK)
            work.cancelUniqueWork(FIRST_LOAD_WORK)
            work.cancelUniqueWork(DISPLAY_WORK)
        }
    }
}
