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
internal data class ContestAgenda(val live: List<ScheduledContest>, val upcoming: Map<LocalDate, List<ScheduledContest>>)

private val byStartTime = compareBy<ScheduledContest>({ it.contest.start }, { it.platform.ordinal }, { it.contest.id })

private fun Map<ContestPlatform, List<Contest>?>.selectedContests(platforms: Set<ContestPlatform>) = asSequence()
    .filter { (platform, _) -> platform in platforms }
    .flatMap { (platform, contests) -> contests.orEmpty().asSequence().map { ScheduledContest(platform, it) } }

internal fun contestAgenda(
    schedules: Map<ContestPlatform, List<Contest>?>,
    selectedPlatforms: Set<ContestPlatform>,
    now: Instant,
    zone: ZoneId,
): ContestAgenda {
    val (live, upcoming) = schedules.selectedContests(selectedPlatforms)
        .filter { it.contest.start > now || it.contest.isInProgress(now) }
        .sortedWith(byStartTime)
        .partition { it.contest.start <= now }
    return ContestAgenda(live, upcoming.groupBy { it.contest.start.atZone(zone).toLocalDate() })
}

internal fun contestsStartingOn(
    schedules: Map<ContestPlatform, List<Contest>?>,
    enabledPlatforms: Set<ContestPlatform>,
    day: LocalDate,
    zone: ZoneId,
): List<ScheduledContest> {
    val start = day.atStartOfDay(zone).toInstant()
    val end = day.plusDays(1).atStartOfDay(zone).toInstant()
    return schedules.selectedContests(enabledPlatforms)
        .filter { it.contest.start >= start && it.contest.start < end }
        .sortedWith(byStartTime)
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

    /**
     * Fetches [platform]'s schedule when the cache is stale. Storage and parsing failures are logged and
     * reported as an unavailable feed, so callers only need to handle cancellation.
     */
    suspend fun refresh(platform: ContestPlatform, force: Boolean = false): List<Contest>? = try {
        refreshLocked(platform, force)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        com.streakguard.app.diagnostics.Diagnostics.failure("contest_refresh", error)
        setStatus(platform, ContestFeedStatus.UNAVAILABLE)
        null
    }

    private suspend fun refreshLocked(platform: ContestPlatform, force: Boolean): List<Contest>? =
        locks.getValue(platform).withLock {
            val now = Instant.now()
            val snapshot = settings.contestCacheSnapshot(platform).first()
            val cached = decode(snapshot.content)
            val previousStatus = status.value[platform]
            val lastAttempt = synchronized(lastAttempts) { lastAttempts[platform] }
            // Codeforces limits calls to one per two seconds.
            if (lastAttempt != null && now.isBefore(lastAttempt.plusSeconds(2))) {
                return@withLock cached?.contests?.takeIf { previousStatus == ContestFeedStatus.READY }
            }
            if (!force && previousStatus != ContestFeedStatus.UNAVAILABLE &&
                cached != null && now.isBefore(cached.fetchedAt.plusSeconds(900))) {
                setStatus(platform, ContestFeedStatus.READY)
                if (!reconcile(platform)) return@withLock null
                return@withLock cached.contests
            }
            synchronized(lastAttempts) { lastAttempts[platform] = now }
            // Keep cached entries marked as saved until the provider recovers.
            if (previousStatus != ContestFeedStatus.UNAVAILABLE) setStatus(platform, ContestFeedStatus.LOADING)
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
