package com.streakguard.app.platform.contests

import com.streakguard.app.data.prefs.SettingsStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal enum class ContestFeedStatus { LOADING, READY, UNAVAILABLE }

internal data class ScheduledContest(val platform: ContestPlatform, val contest: Contest)

internal fun contestsStartingOn(
    schedules: Map<ContestPlatform, List<Contest>?>,
    enabledPlatforms: Set<ContestPlatform>,
    day: LocalDate,
    zone: ZoneId,
): List<ScheduledContest> {
    val start = day.atStartOfDay(zone).toInstant()
    val end = day.plusDays(1).atStartOfDay(zone).toInstant()
    return schedules.asSequence()
        .filter { (platform, _) -> platform in enabledPlatforms }
        .flatMap { (platform, contests) ->
            contests.orEmpty().asSequence()
                .filter { it.start >= start && it.start < end }
                .map { ScheduledContest(platform, it) }
        }
        .sortedWith(compareBy({ it.contest.start }, { it.platform.ordinal }, { it.contest.id }))
        .toList()
}

internal fun Contest.isInProgress(now: Instant): Boolean =
    start <= now && duration?.let { Duration.between(start, now) < it } == true

internal fun mergeContestSchedule(fresh: List<Contest>, cached: List<Contest>, now: Instant): List<Contest> {
    // Keep starts that can still belong to today's date in any device time zone.
    val earliest = now.minus(Duration.ofDays(2))
    val previousById = cached.associateBy(Contest::id)
    val reported = fresh.map { contest ->
        contest.copy(duration = contest.duration ?: previousById[contest.id]?.duration)
    }
    // Providers may drop a contest from the upcoming feed before adding it to the archive.
    val started = cached.filter { it.start <= now }
    return (reported + started).distinctBy(Contest::id)
        .filter { it.start >= earliest || it.isInProgress(now) }
        .let { contests ->
            val upcoming = contests.filter { it.start >= now }
            val started = contests.filter { it.start < now }.sortedByDescending(Contest::start)
            (upcoming.sortedBy(Contest::start) + started).take(512).sortedBy(Contest::start)
        }
}

internal class ContestRepository(private val api: ContestApi, private val settings: SettingsStore,
    private val onUpdated: suspend (ContestPlatform) -> Unit,
) {
    private val locks = ContestPlatform.entries.associateWith { Mutex() }
    private val lastAttempts = mutableMapOf<ContestPlatform, Instant>()
    private val mutableStatus = MutableStateFlow(emptyMap<ContestPlatform, ContestFeedStatus>())
    val status = mutableStatus.asStateFlow()

    fun contests(platform: ContestPlatform) = settings.contestCacheSnapshot(platform).map { decode(it.content)?.contests }

    fun schedules(platforms: Set<ContestPlatform>) =
        if (platforms.isEmpty()) flowOf(emptyMap())
        else combine(platforms.map { platform -> contests(platform).map { platform to it } }) { it.toMap() }

    suspend fun refresh(platform: ContestPlatform, force: Boolean = false): List<Contest>? =
        locks.getValue(platform).withLock {
            val now = Instant.now()
            val snapshot = settings.contestCacheSnapshot(platform).first()
            val cached = decode(snapshot.content)
            val lastAttempt = synchronized(lastAttempts) { lastAttempts[platform] }
            // Codeforces limits calls to one per two seconds.
            if (lastAttempt != null && now.isBefore(lastAttempt.plusSeconds(2))) {
                return@withLock cached?.contests?.takeIf { status.value[platform] == ContestFeedStatus.READY }
            }
            if (!force && cached != null && now.isBefore(cached.fetchedAt.plusSeconds(900))) {
                setStatus(platform, ContestFeedStatus.READY)
                if (!reconcile(platform)) return@withLock null
                return@withLock cached.contests
            }
            synchronized(lastAttempts) { lastAttempts[platform] = now }
            val previousStatus = status.value[platform]
            setStatus(platform, ContestFeedStatus.LOADING)
            try {
                val fresh = api.schedule(platform)
                if (fresh == null) {
                    setStatus(platform, ContestFeedStatus.UNAVAILABLE)
                    return@withLock null
                }
                val fetchedAt = Instant.now()
                val contests = mergeContestSchedule(fresh, cached?.contests.orEmpty(), fetchedAt)
                if (!settings.setContestCache(platform, snapshot.generation, encode(Feed(fetchedAt, contests)))) {
                    return@withLock null
                }
                setStatus(platform, ContestFeedStatus.READY)
                if (!reconcile(platform)) return@withLock null
                contests
            } finally {
                if (status.value[platform] == ContestFeedStatus.LOADING) {
                    setStatus(platform, previousStatus ?: ContestFeedStatus.UNAVAILABLE)
                }
            }
        }

    private suspend fun reconcile(platform: ContestPlatform): Boolean = try {
        onUpdated(platform)
        true
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        com.streakguard.app.diagnostics.Diagnostics.failure("contest_schedule", error)
        false
    }

    private fun setStatus(platform: ContestPlatform, next: ContestFeedStatus) {
        mutableStatus.update { it + (platform to next) }
    }

    private data class Feed(val fetchedAt: Instant, val contests: List<Contest>)

    private fun encode(feed: Feed): String = JSONObject()
        .put("fetchedAt", feed.fetchedAt.epochSecond)
        .put("contests", JSONArray(feed.contests.map {
            JSONObject().put("id", it.id).put("title", it.title).put("start", it.start.epochSecond)
                .put("duration", it.duration?.seconds)
        })).toString()

    private fun decode(raw: String?): Feed? = raw?.let {
        runCatching {
            val data = JSONObject(it)
            val rows = data.getJSONArray("contests")
            val contests = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                Contest(
                    row.getString("id"),
                    row.getString("title"),
                    Instant.ofEpochSecond(row.getLong("start")),
                    row.optLong("duration").takeIf { value -> value > 0 }?.let(Duration::ofSeconds),
                )
            }
            Feed(Instant.ofEpochSecond(data.getLong("fetchedAt")), contests)
        }.getOrNull()
    }
}
