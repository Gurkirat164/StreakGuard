package com.streakguard.app.widget

import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViewsService
import android.widget.Toast
import androidx.core.net.toUri
import com.streakguard.app.R
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ContestWidgetWorker
import java.time.Instant

class ContestWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        refresh(context)
    }

    override fun onDisabled(context: Context) {
        ContestWidgetWorker.cancel(context)
        scheduleBoundary(context, null)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_BOUNDARY, Intent.ACTION_LOCALE_CHANGED -> refreshDisplay(context)
            ACTION_REFRESH -> {
                // Advance local start/end labels immediately, even if a provider is slow.
                refreshDisplay(context)
                ContestWidgetWorker.fetch(context, force = true)
            }
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        internal const val ACTION_REFRESH = "com.streakguard.app.action.REFRESH_CONTEST_WIDGET"
        private const val ACTION_BOUNDARY = "com.streakguard.app.action.CONTEST_WIDGET_BOUNDARY"
        internal const val ACTION_OPEN_CONTESTS = "com.streakguard.app.action.OPEN_CONTESTS"

        internal fun widgetIds(context: Context): IntArray = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, ContestWidgetProvider::class.java))

        internal fun refresh(context: Context) {
            if (widgetIds(context).isNotEmpty()) ContestWidgetWorker.start(context)
        }

        internal fun refreshDisplay(context: Context) {
            try {
                if (widgetIds(context).isNotEmpty()) ContestWidgetWorker.refreshDisplay(context)
            } catch (error: RuntimeException) {
                // A launcher or WorkManager failure must not fail a successful settings or feed write.
                Diagnostics.failure("contest_widget_display", error)
            }
        }

        internal fun scheduleBoundary(context: Context, boundary: Instant?) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = Intent(context, ContestWidgetProvider::class.java).setAction(ACTION_BOUNDARY)
            val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            // Launcher content uses a non-waking alarm and updates when Android can run it.
            if (boundary == null) alarms.cancel(pending)
            else alarms.setWindow(AlarmManager.RTC, boundary.toEpochMilli(), 10 * 60_000L, pending)
        }
    }
}

/** Android 8–11 collection widgets pull their rows from a RemoteViews service. */
class ContestWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = ContestWidgetFactory(applicationContext)
}

/** The template is explicit and private. Build the link from the provider and contest ID. */
class ContestWidgetLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val platform = ContestPlatform.entries.firstOrNull { it.key == intent.getStringExtra(EXTRA_PLATFORM) }
        val id = intent.getStringExtra(EXTRA_CONTEST_ID)
        if (platform != null && !id.isNullOrBlank()) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, platform.contestUrl(id).toUri()))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.contest_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    companion object {
        internal const val EXTRA_PLATFORM = "contest_widget_platform"
        internal const val EXTRA_CONTEST_ID = "contest_widget_id"
    }
}
