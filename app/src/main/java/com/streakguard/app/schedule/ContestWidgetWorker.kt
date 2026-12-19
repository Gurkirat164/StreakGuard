package com.streakguard.app.schedule

import android.content.Context
import android.os.SystemClock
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
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ContestWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container get() = (applicationContext as StreakGuardApp).container

    override suspend fun doWork(): Result {
        if (ContestWidgetProvider.widgetIds(applicationContext).isEmpty()) return Result.success()
        val userRefresh = inputData.getBoolean(FORCE, false)
        return try {
            if (inputData.getBoolean(FETCH, false)) {
                if (userRefresh) userRefreshing.set(true)
                try {
                    // Advance local start/end labels immediately, even if a provider is slow.
                    if (userRefresh) updateWidget()
                    val started = SystemClock.elapsedRealtime()
                    container.contestRepository.refresh(widgetContestPlatforms, force = userRefresh, notifyWidget = false)
                    // Keep the spinner long enough to register as feedback when the feeds answer instantly.
                    if (userRefresh) delay(MIN_REFRESH_FEEDBACK_MILLIS - (SystemClock.elapsedRealtime() - started))
                } finally {
                    if (userRefresh) userRefreshing.set(false)
                }
            }
            updateWidget(loading = inputData.getBoolean(INITIAL_DISPLAY, false))
            Result.success()
        } catch (error: IOException) {
            Diagnostics.failure("contest_widget_read", error)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } finally {
            // A stopped refresh must not leave the spinner in place of the refresh button.
            if (userRefresh && isStopped) withContext(NonCancellable) { runCatching { updateWidget() } }
        }
    }

    private suspend fun updateWidget(loading: Boolean = false) = updateMutex.withLock {
        val ids = ContestWidgetProvider.widgetIds(applicationContext)
        if (ids.isEmpty()) return@withLock
        val schedule = container.contestWidgetSchedule(loading)
        schedule.publish(applicationContext, ids, refreshing = userRefreshing.get())
        ContestWidgetProvider.scheduleBoundary(applicationContext, schedule.boundary)
    }

    companion object {
        private const val PERIODIC_WORK = "contest_widget_refresh"
        private const val FIRST_LOAD_WORK = "contest_widget_initial_load"
        private const val DISPLAY_WORK = "contest_widget_display"
        private const val FETCH = "fetch"
        private const val FORCE = "force"
        private const val INITIAL_DISPLAY = "initial_display"
        private const val MIN_REFRESH_FEEDBACK_MILLIS = 800L
        private val updateMutex = Mutex()
        /** True while a user-requested fetch runs, so every redraw keeps the spinner until it ends. */
        private val userRefreshing = AtomicBoolean(false)
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        internal fun start(context: Context) {
            val work = WorkManager.getInstance(context)
            // Draw the saved schedule now; fetches wait for a connection instead of reporting feeds as unavailable.
            refreshDisplay(context, initial = true)
            work.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ContestWidgetWorker>(30, TimeUnit.MINUTES)
                    .setInitialDelay(30, TimeUnit.MINUTES)
                    .setConstraints(online)
                    .setInputData(workDataOf(FETCH to true)).build())
            fetch(context, force = false)
        }

        internal fun fetch(context: Context, force: Boolean) {
            WorkManager.getInstance(context).enqueueUniqueWork(FIRST_LOAD_WORK,
                if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ContestWidgetWorker>()
                    // A user refresh runs now so an offline device shows the saved schedule instead of waiting.
                    .apply { if (!force) setConstraints(online) }
                    .setInputData(workDataOf(FETCH to true, FORCE to force)).build())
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
