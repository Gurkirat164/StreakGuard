package com.streakguard.app.platform.contests

import com.streakguard.app.R
import com.streakguard.app.data.prefs.SettingsStore.ContestCache
import com.streakguard.app.widget.ContestWidgetRow
import com.streakguard.app.widget.buildWidgetSchedule
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContestRefreshTest {
    private val now = Instant.parse("2026-11-28T18:00:00Z")
    private val platforms = ContestPlatform.entries.toSet()
    private val cache = mutableMapOf<ContestPlatform, ContestCache>()
    private val event = Contest("round", "Round", now.plusSeconds(600), Duration.ofHours(2))
    private val reconciled = mutableSetOf<ContestPlatform>()
    private var redraws = 0
    private var requests = 0

    private fun repository(
        at: Instant = now,
        writeError: ContestPlatform? = null,
        readError: ContestPlatform? = null,
        fetch: suspend (ContestPlatform) -> List<Contest>? = { listOf(event) },
    ) = ContestRepository(
        fetch = { requests++; fetch(it) },
        readCache = { platform ->
            if (platform == readError) throw IOException("read failed")
            flowOf(cache[platform] ?: ContestCache("current", null, false))
        },
        writeCache = { platform, generation, value ->
            if (platform == writeError) throw IOException("write failed")
            cache[platform] = ContestCache(generation, value ?: cache[platform]?.content, value == null)
            true
        },
        onUpdated = { reconciled += it },
        onFeedsChanged = { redraws++ },
        clock = Clock.fixed(at, ZoneOffset.UTC),
    )

    @Test fun storageFailuresAreIsolatedAndOneRedrawCoversTheBatch() = runBlocking {
        repository().refresh(platforms)
        val before = cache.toMap()
        reconciled.clear()
        val repo = repository(writeError = ContestPlatform.CODECHEF, readError = ContestPlatform.ATCODER)
        val expected = setOf(ContestPlatform.CODEFORCES, ContestPlatform.LEETCODE)
        assertEquals(expected, repo.refresh(platforms, force = true))
        assertEquals(expected, reconciled)
        for (platform in platforms - expected) {
            assertEquals(before[platform], cache[platform])
            assertEquals(ContestFeedStatus.UNAVAILABLE, repo.status.value[platform])
        }
        assertEquals(2, redraws)
    }

    @Test fun outageSurvivesRestartAndRecoveryBypassesFreshCache() = runBlocking {
        val platform = ContestPlatform.CODECHEF
        repository().refresh(platforms)
        repository { null }.refresh(setOf(platform), force = true)
        val restarted = repository()
        val saved = restarted.snapshots(platforms).first()
        assertTrue(saved.getValue(platform).failed)
        assertEquals(listOf(event), saved.getValue(platform).feed?.contests)
        assertEquals(ContestWidgetRow.Heading(R.string.contest_feed_unavailable), widget(saved).rows.last())
        restarted.refresh(platforms)
        assertEquals(6, requests)
        assertEquals(false, cache.getValue(platform).failed)
        assertEquals(3, redraws)
    }

    @Test fun resumedScreenUsesFreshFeedsAndWidgetFetchDoesNotQueueAnotherRedraw() = runBlocking {
        repository().refresh(platforms)
        repository(now.plusSeconds(899)).refresh(platforms)
        assertEquals(4, requests)
        repository(now.plusSeconds(900)).refresh(platforms, notifyWidget = false)
        assertEquals(8, requests)
        assertEquals(1, redraws)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotAnOutage() {
        runBlocking { repository { throw CancellationException() }.refresh(platforms) }
    }

    private fun widget(
        snapshots: Map<ContestPlatform, ContestSnapshot>,
        at: Instant = now,
        zone: ZoneId = ZoneOffset.UTC,
        loading: Boolean = false,
    ) = buildWidgetSchedule(snapshots, emptyMap(), at, zone, false, loading) { id ->
        when (id) {
            R.string.contest_widget_ends_date -> "Ends %s"
            R.string.contest_widget_updated -> "Updated %s"
            R.string.contest_widget_saved -> "Saved %s"
            else -> id.toString()
        }
    }

    @Test fun offlineEmptyFeedExpiresAndClearRemovesAllRowsAndBoundaries() {
        val empty = platforms.associateWith { ContestSnapshot(ContestFeed(now, emptyList()), false) }
        val current = widget(empty)
        assertEquals(R.string.contest_no_upcoming, current.emptyMessage)
        assertEquals("Updated 06:00 PM", current.subtitle)
        assertEquals(now.plusSeconds(3600), current.boundary)
        val expired = widget(empty, now.plusSeconds(3600))
        assertEquals(R.string.contest_upcoming_unavailable, expired.emptyMessage)
        assertEquals("Saved 06:00 PM", expired.subtitle)
        val cleared = widget(emptyMap())
        assertTrue(cleared.rows.isEmpty())
        assertEquals(null, cleared.boundary)
        assertEquals(R.string.contest_upcoming_unavailable, cleared.emptyMessage)
        assertEquals(R.string.contest_loading, widget(emptyMap(), loading = true).emptyMessage)
    }

    @Test fun widgetTracksStartsMidnightAndEndsInDeviceZone() {
        val zone = ZoneId.of("Asia/Kolkata")
        val schedules = platforms.associateWith {
            ContestSnapshot(ContestFeed(now, if (it == ContestPlatform.ATCODER) listOf(event) else emptyList()), false)
        }
        val upcoming = widget(schedules, now, zone)
        assertEquals(event.start, upcoming.boundary)
        val live = widget(schedules, event.start, zone)
        assertEquals(now.plusSeconds(1800), live.boundary)
        val row = live.rows.filterIsInstance<ContestWidgetRow.Entry>().single()
        val end = event.start.plus(requireNotNull(event.duration))
        assertEquals("Ends " + end.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d")), row.day)
        assertEquals("01:40 AM", row.time)
        assertTrue(row.live)
        val afterMidnight = widget(schedules, now.plusSeconds(1800), zone)
        assertEquals(R.string.contest_widget_ends_at.toString(),
            afterMidnight.rows.filterIsInstance<ContestWidgetRow.Entry>().single().day)
        assertTrue(widget(schedules, end, zone).rows.isEmpty())
    }
}
