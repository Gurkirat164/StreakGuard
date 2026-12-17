package com.streakguard.app.platform.contests

import com.streakguard.app.data.prefs.SettingsStore
import com.streakguard.app.diagnostics.Diagnostics
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.supervisorScope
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

internal data class ContestFeed(val fetchedAt: Instant, val contests: List<Contest>) {
    fun isFresh(now: Instant): Boolean = now >= fetchedAt && now < fetchedAt.plusSeconds(900)
}

internal data class ContestSnapshot(val feed: ContestFeed?, val failed: Boolean)

// Keep active UI collectors subscribed across transient read failures.
internal fun <T> Flow<T>.retryContestReads() = retryWhen { error, attempt ->
    if (error !is IOException) return@retryWhen false
    if (attempt == 0L) Diagnostics.failure("contest_read", error)
    delay(1_000L shl attempt.coerceAtMost(5).toInt())
    true
}

internal class ContestRepository(
    private val fetch: suspend (ContestPlatform) -> List<Contest>?,
    private val readCache: (ContestPlatform) -> Flow<SettingsStore.ContestCache>,
    private val writeCache: suspend (ContestPlatform, String, String?) -> Boolean,
    private val onUpdated: suspend (ContestPlatform) -> Unit,
    private val onFeedsChanged: () -> Unit,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val locks = ContestPlatform.entries.associateWith { Mutex() }
    private val lastAttempts = ConcurrentHashMap<ContestPlatform, Instant>()
    private val mutableStatus = MutableStateFlow(emptyMap<ContestPlatform, ContestFeedStatus>())
    val status = mutableStatus.asStateFlow()

    fun contests(platform: ContestPlatform) = readCache(platform).map { decode(it.content)?.contests }

    fun snapshots(platforms: Set<ContestPlatform>): Flow<Map<ContestPlatform, ContestSnapshot>> =
        if (platforms.isEmpty()) flowOf(emptyMap())
        else combine(platforms.map { platform ->
            readCache(platform).map { platform to ContestSnapshot(decode(it.content), it.failed) }
        }) { it.toMap() }

    fun schedules(platforms: Set<ContestPlatform>) = snapshots(platforms)
        .map { feeds -> feeds.mapValues { it.value.feed?.contests } }
        .retryContestReads()

    // Publish once even if the screen closes after only some providers have saved their results.
    suspend fun refresh(
        platforms: Set<ContestPlatform>,
        force: Boolean = false,
        notifyWidget: Boolean = true,
    ): Set<ContestPlatform> {
        val changed = AtomicBoolean()
        try {
            return supervisorScope {
                platforms.map { platform ->
                    async {
                        locks.getValue(platform).withLock {
                            try {
                                if (refreshLocked(platform, force, changed)) platform else null
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                Diagnostics.failure("contest_refresh_${platform.key}", error)
                                setStatus(platform, ContestFeedStatus.UNAVAILABLE)
                                changed.set(true)
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull().toSet()
            }
        } finally {
            if (notifyWidget && changed.get()) onFeedsChanged()
        }
    }

    private suspend fun refreshLocked(platform: ContestPlatform, force: Boolean, changed: AtomicBoolean): Boolean {
        val now = clock.instant()
        val snapshot = readCache(platform).first()
        val cached = decode(snapshot.content)
        val previousStatus = status.value[platform]
        val lastAttempt = lastAttempts[platform]
        // Codeforces limits calls to one per two seconds. Ignore clock adjustments backwards.
        if (lastAttempt != null && now >= lastAttempt && now < lastAttempt.plusSeconds(2)) {
            return cached != null && !snapshot.failed && previousStatus == ContestFeedStatus.READY
        }
        val unavailable = snapshot.failed || previousStatus == ContestFeedStatus.UNAVAILABLE
        if (!force && !unavailable && cached?.isFresh(now) == true) {
            setStatus(platform, ContestFeedStatus.READY)
            return reconcile(platform)
        }
        lastAttempts[platform] = now
        setStatus(platform, if (unavailable) ContestFeedStatus.UNAVAILABLE else ContestFeedStatus.LOADING)
        try {
            val fresh = fetch(platform)
            val fetchedAt = clock.instant()
            val content = fresh?.let {
                encode(ContestFeed(fetchedAt, mergeContestSchedule(it, cached?.contests.orEmpty(), fetchedAt)))
            }
            if (!writeCache(platform, snapshot.generation, content)) return false
            changed.set(true)
            setStatus(platform, if (fresh == null) ContestFeedStatus.UNAVAILABLE else ContestFeedStatus.READY)
            return fresh != null && reconcile(platform)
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
        Diagnostics.failure("contest_schedule", error)
        false
    }

    private fun setStatus(platform: ContestPlatform, next: ContestFeedStatus) {
        mutableStatus.update { it + (platform to next) }
    }

    private fun encode(feed: ContestFeed): String = JSONObject()
        .put("fetchedAt", feed.fetchedAt.epochSecond)
        .put("contests", JSONArray(feed.contests.map {
            JSONObject().put("id", it.id).put("title", it.title).put("start", it.start.epochSecond)
                .put("duration", it.duration?.seconds)
        })).toString()

    private fun decode(raw: String?): ContestFeed? = raw?.let {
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
            ContestFeed(Instant.ofEpochSecond(data.getLong("fetchedAt")), contests)
        }.getOrNull()
    }
}
