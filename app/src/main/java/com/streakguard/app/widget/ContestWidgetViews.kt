package com.streakguard.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.net.toUri
import com.streakguard.app.R
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestFeedStatus
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.contests.ScheduledContest
import com.streakguard.app.platform.contests.contestAgenda
import com.streakguard.app.ui.MainActivity
import com.streakguard.app.ui.platforms.icon
import com.streakguard.app.util.ClockFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

internal val widgetContestPlatforms = ContestPlatform.entries.toSet()

internal data class ContestWidgetSchedule(
    val rows: List<ContestWidgetRow>,
    val emptyMessage: Int,
    val boundary: Instant?,
)

internal sealed interface ContestWidgetRow {
    val stableId: Long

    data class Heading(val label: Int, val live: Boolean = false) : ContestWidgetRow {
        override val stableId: Long get() = -label.toLong()
    }

    data class Entry(
        val contest: ScheduledContest,
        val day: String,
        val time: String,
        val live: Boolean,
    ) : ContestWidgetRow {
        override val stableId: Long
            get() = (contest.platform.ordinal.toLong() shl 32) or contest.contest.id.hashCode().toUInt().toLong()
    }
}

internal suspend fun AppContainer.contestWidgetSchedule(loading: Boolean = false): ContestWidgetSchedule {
    val context = appContext()
    val use24Hour = settingsStore.use24HourTime.first()
    val schedules = contestRepository.schedules(widgetContestPlatforms).first()
    val status = contestRepository.status.value
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val tomorrow = today.plusDays(1)
    val agenda = contestAgenda(schedules, widgetContestPlatforms, now, zone)
    val unavailable = widgetContestPlatforms.any { schedules[it] == null || status[it] == ContestFeedStatus.UNAVAILABLE }
    val waitingForFeed = loading && widgetContestPlatforms.any {
        schedules[it] == null && status[it] != ContestFeedStatus.UNAVAILABLE
    }
    val dateFormat = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
    val upcoming = agenda.upcoming.values.asSequence().flatten()
    val rows = buildList {
        if (agenda.live.isNotEmpty()) {
            add(ContestWidgetRow.Heading(R.string.contest_live_now, live = true))
            agenda.live.take(16).forEach { entry ->
                val end = entry.contest.start.plus(requireNotNull(entry.contest.duration))
                add(ContestWidgetRow.Entry(entry, context.getString(R.string.contest_widget_ends_at),
                    ClockFormat.format(end.atZone(zone).toLocalTime(), use24Hour), live = true))
            }
        }
        if (agenda.upcoming.isNotEmpty()) {
            add(ContestWidgetRow.Heading(R.string.contest_widget_up_next))
            // Keep the RemoteViews payload small enough for the launcher's collection update.
            upcoming.take(40).forEach { entry ->
                val start = entry.contest.start.atZone(zone)
                val date = start.toLocalDate()
                val day = when (date) {
                    today -> context.getString(R.string.contest_today)
                    tomorrow -> context.getString(R.string.contest_tomorrow)
                    else -> date.format(dateFormat)
                }
                add(ContestWidgetRow.Entry(entry, day, ClockFormat.format(start.toLocalTime(), use24Hour), live = false))
            }
        }
        if (isNotEmpty() && unavailable && !waitingForFeed) {
            add(ContestWidgetRow.Heading(R.string.contest_feed_unavailable))
        }
    }
    val nextStart = upcoming.firstOrNull()?.contest?.start
    val nextFinish = agenda.live.minOfOrNull { entry ->
        entry.contest.start.plus(requireNotNull(entry.contest.duration))
    }
    val nextBoundary = listOfNotNull(nextStart, nextFinish, tomorrow.atStartOfDay(zone).toInstant().takeIf {
        agenda.upcoming.isNotEmpty()
    }).minOrNull()
    val emptyMessage = when {
        waitingForFeed -> R.string.contest_loading
        unavailable -> R.string.contest_upcoming_unavailable
        else -> R.string.contest_no_upcoming
    }
    return ContestWidgetSchedule(rows, emptyMessage, nextBoundary)
}

internal fun ContestWidgetRow.views(context: Context): RemoteViews = when (this) {
    is ContestWidgetRow.Heading -> RemoteViews(context.packageName, R.layout.contest_widget_heading).apply {
        setTextViewText(R.id.contest_widget_heading, context.getText(label))
        if (live) setTextColor(R.id.contest_widget_heading, context.getColor(R.color.contest_widget_live_heading))
    }
    is ContestWidgetRow.Entry -> RemoteViews(context.packageName, R.layout.contest_widget_item).apply {
        val platform = contest.platform
        setTextViewText(R.id.contest_widget_item_title, contest.contest.title)
        setTextViewText(R.id.contest_widget_item_platform, platform.displayName)
        setTextViewText(R.id.contest_widget_item_day, day)
        setTextViewText(R.id.contest_widget_item_time, time)
        setImageViewResource(R.id.contest_widget_platform_icon, platform.icon)
        val tint = when (platform) {
            ContestPlatform.ATCODER -> R.color.contest_widget_tint_atcoder
            ContestPlatform.CODEFORCES -> R.color.contest_widget_tint_codeforces
            ContestPlatform.LEETCODE -> R.color.contest_widget_tint_leetcode
            ContestPlatform.CODECHEF -> R.color.contest_widget_tint_codechef
        }
        setInt(R.id.contest_widget_platform_icon, "setColorFilter", context.getColor(tint))
        if (live) {
            setInt(R.id.contest_widget_item_card, "setBackgroundResource", R.drawable.contest_widget_live_row)
            setTextColor(R.id.contest_widget_item_time, context.getColor(R.color.contest_widget_live_time))
        }
        setOnClickFillInIntent(R.id.contest_widget_item, Intent().apply {
            putExtra(ContestWidgetLinkActivity.EXTRA_PLATFORM, platform.key)
            putExtra(ContestWidgetLinkActivity.EXTRA_CONTEST_ID, contest.contest.id)
        })
    }
}

@Suppress("DEPRECATION") // The service adapter is required on API 26–30.
internal fun ContestWidgetSchedule.publish(context: Context, ids: IntArray) {
    val manager = AppWidgetManager.getInstance(context)
    val header = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).setAction(ContestWidgetProvider.ACTION_OPEN_CONTESTS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val rowTemplate = PendingIntent.getActivity(context, 0, Intent(context, ContestWidgetLinkActivity::class.java),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
    val views = RemoteViews(context.packageName, R.layout.contest_widget).apply {
        setOnClickPendingIntent(R.id.contest_widget_header, header)
        setTextViewText(R.id.contest_widget_empty, context.getText(emptyMessage))
        setEmptyView(R.id.contest_widget_list, R.id.contest_widget_empty)
        setPendingIntentTemplate(R.id.contest_widget_list, rowTemplate)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(2)
        rows.forEach { items.addItem(it.stableId, it.views(context)) }
        views.setRemoteAdapter(R.id.contest_widget_list, items.build())
        manager.updateAppWidget(ids, views)
    } else {
        ids.forEach { id ->
            val service = Intent(context, ContestWidgetService::class.java)
                .setData("streakguard://contest-widget/$id".toUri())
            views.setRemoteAdapter(R.id.contest_widget_list, service)
            manager.updateAppWidget(id, views)
        }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.contest_widget_list)
    }
}

internal class ContestWidgetFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    @Volatile private var rows: List<ContestWidgetRow> = emptyList()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val container = (context.applicationContext as StreakGuardApp).container
        rows = runBlocking { container.contestWidgetSchedule().rows }
    }

    override fun onDestroy() { rows = emptyList() }
    override fun getCount(): Int = rows.size
    override fun getViewAt(position: Int): RemoteViews? = rows.getOrNull(position)?.views(context)
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 2
    override fun getItemId(position: Int): Long = rows.getOrNull(position)?.stableId ?: Long.MIN_VALUE
    override fun hasStableIds(): Boolean = true
}
