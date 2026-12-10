package com.streakguard.app.platform.contests

import com.streakguard.app.platform.leetcode.LeetCodeApi
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContestParsersTest {
    @Test
    fun codeforcesReadsFinishedAndUpcomingRoundsUsingEpochSeconds() {
        val contests = ContestParsers.codeforces(JSONObject("""
            {"status":"OK","result":[
                {"id":2289,"name":"Past round","phase":"FINISHED","startTimeSeconds":1795338300,"durationSeconds":7200},
                {"id":2292,"name":"Codeforces Round 1138 (Div. 3)","phase":"BEFORE","startTimeSeconds":1795790100,"durationSeconds":8100}
            ]}
        """.trimIndent()))!!
        assertEquals(listOf("2289", "2292"), contests.map(Contest::id))
        val upcoming = contests.last()
        assertEquals("2292", upcoming.id)
        assertEquals(Instant.ofEpochSecond(1795790100), upcoming.start)
        assertEquals(Duration.ofMinutes(135), upcoming.duration)
        assertNull(ContestParsers.codeforces(JSONObject("""{"status":"FAILED"}""")))
    }

    @Test
    fun codeChefReadsAllScheduleSectionsAndHonorsExplicitTimeZones() {
        val contests = ContestParsers.codeChef(JSONObject("""
            {"future_contests":[
                {"contest_code":"START266","contest_name":"Starters 266",
                 "contest_start_date_iso":"2026-11-25T20:00:00+05:30",
                 "contest_end_date_iso":"2026-11-25T22:00:00+0530"},
                {"contest_code":"START267","contest_name":"Starters 267",
                 "contest_start_date_iso":"2026-12-02T14:30:00Z","contest_duration":"120"}
            ],"present_contests":[
                {"contest_code":"CURRENT","contest_name":"Current",
                 "contest_start_date_iso":"2026-11-25T15:30:00Z"}
            ],"past_contests":[
                {"contest_code":"PAST","contest_name":"Recent",
                 "contest_start_date_iso":"2026-11-25T09:00:00Z"}
            ]}
        """.trimIndent()))!!
        assertEquals(Instant.parse("2026-11-25T14:30:00Z"), contests[0].start)
        assertEquals(Instant.parse("2026-12-02T14:30:00Z"), contests[1].start)
        assertEquals(listOf("START266", "START267", "CURRENT", "PAST"), contests.map(Contest::id))
        assertEquals(listOf(Duration.ofHours(2), Duration.ofHours(2)), contests.take(2).map(Contest::duration))
        assertEquals(emptyList<Contest>(), ContestParsers.codeChef(JSONObject("""{"future_contests":[]}""")))
        assertNull(ContestParsers.codeChef(JSONObject("{}")))
    }

    @Test
    fun atCoderReadsActiveUpcomingAndRecentRowsAndConvertsJapanTime() {
        val row = """
            <tr><td><a href="https://www.timeanddate.com/">
                <time class="fixtime-full">2026-11-28 21:00:00+0900</time>
            </a></td><td><span>ABC</span><a href="/contests/abc486">AtCoder Beginner Contest 486</a></td>
            <td>01:40</td><td> - 1999</td></tr>
        """.trimIndent()
        val upcoming = """<div id="contest-table-upcoming"><table><tbody>$row</tbody></table></div>"""
        val recent = """<div id="contest-table-recent"><table><tbody>$row</tbody></table></div>"""
            .replace("abc486", "abc485")
        val active = """<div id="contest-table-active"><table><tbody>$row</tbody></table></div>"""
            .replace("abc486", "abc487")
        val contests = ContestParsers.atCoder(upcoming + active + recent) { it }!!
        assertEquals(listOf("abc486", "abc487", "abc485"), contests.map(Contest::id))
        val contest = contests.first()
        assertEquals("abc486", contest.id)
        assertEquals(Instant.parse("2026-11-28T12:00:00Z"), contest.start)
        assertEquals(Duration.ofMinutes(100), contest.duration)
        assertNull(ContestParsers.atCoder("""<div id="contest-table-upcoming"></div>""" + recent) { it })
    }

    @Test
    fun leetCodeMergesUpcomingCurrentAndPastWithoutDuplicatingContests() {
        val api = LeetCodeApi(OkHttpClient())
        val contests = api.parseContestSchedule(JSONObject("""
            {"data":{
                "upcomingContests":[{"title":"Weekly","titleSlug":"weekly","startTime":1795790100,"duration":5400}],
                "topTwoContests":[{"title":"Weekly","titleSlug":"weekly","startTime":1795790100},
                    {"title":"Live","titleSlug":"live","startTime":1795785000,"duration":5400}],
                "pastContests":{"data":[{"title":"Biweekly","titleSlug":"biweekly","startTime":1795770000}]}
            }}
        """.trimIndent()))!!
        assertEquals(listOf("weekly", "live", "biweekly"), contests.map(Contest::id))
        assertEquals(Duration.ofMinutes(90), contests.first().duration)
    }

    @Test
    fun todayIncludesEveryStartWithinLocalMidnightsFromEnabledPlatforms() {
        val zone = ZoneId.of("Asia/Kolkata")
        val day = LocalDate.parse("2026-11-28")
        val schedules = mapOf(
            ContestPlatform.CODEFORCES to listOf(
                contest("last-minute", "2026-11-28T18:29:59Z"),
                contest("tomorrow", "2026-11-28T18:30:00Z"),
                contest("noon", "2026-11-28T07:00:00Z"),
            ),
            ContestPlatform.ATCODER to listOf(
                contest("midnight", "2026-11-27T18:30:00Z"),
                contest("yesterday", "2026-11-27T18:29:59Z"),
            ),
            ContestPlatform.LEETCODE to listOf(contest("disabled", "2026-11-28T07:30:00Z")),
            ContestPlatform.CODECHEF to null,
        )
        val enabled = setOf(ContestPlatform.ATCODER, ContestPlatform.CODEFORCES)
        assertEquals(listOf("midnight", "noon", "last-minute"),
            contestsStartingOn(schedules, enabled, day, zone).map { it.contest.id })
        assertEquals(listOf("tomorrow"),
            contestsStartingOn(schedules, enabled, day.plusDays(1), zone).map { it.contest.id })
        assertTrue(contestsStartingOn(schedules, emptySet(), day, zone).isEmpty())
    }

    @Test
    fun agendaFiltersPlatformsAndGroupsUpcomingStartsByLocalDate() {
        val now = Instant.parse("2026-11-28T18:00:00Z")
        val zone = ZoneId.of("Asia/Kolkata")
        val schedules = mapOf(
            ContestPlatform.LEETCODE to listOf(
                contest("later", "2026-11-30T06:00:00Z"),
                contest("tomorrow", "2026-11-28T18:30:00Z"),
                contest("second-today", "2026-11-28T18:29:59Z"),
            ),
            ContestPlatform.ATCODER to listOf(
                contest("first-today", "2026-11-28T18:15:00Z"),
                contest("ends-now", "2026-11-28T17:00:00Z").copy(duration = Duration.ofHours(1)),
                contest("spans-midnight", "2026-11-27T18:00:00Z").copy(duration = Duration.ofDays(2)),
            ),
            ContestPlatform.CODECHEF to listOf(
                contest("starts-now", "2026-11-28T18:00:00Z").copy(duration = Duration.ofHours(1)),
            ),
            ContestPlatform.CODEFORCES to listOf(contest("not-selected", "2026-11-28T18:01:00Z")),
        )
        val selected = setOf(ContestPlatform.LEETCODE, ContestPlatform.ATCODER, ContestPlatform.CODECHEF)
        val agenda = contestAgenda(schedules, selected, now, zone)

        assertEquals(listOf("spans-midnight", "starts-now"), agenda.live.map { it.contest.id })
        assertEquals(
            listOf(
                LocalDate.parse("2026-11-28") to listOf("first-today", "second-today"),
                LocalDate.parse("2026-11-29") to listOf("tomorrow"),
                LocalDate.parse("2026-11-30") to listOf("later"),
            ),
            agenda.upcoming.map { (day, contests) -> day to contests.map { it.contest.id } },
        )

        val liveOnly = contestAgenda(schedules, setOf(ContestPlatform.CODECHEF), now, zone)
        assertEquals(listOf("starts-now"), liveOnly.live.map { it.contest.id })
        assertTrue(liveOnly.upcoming.isEmpty())
        assertTrue(contestAgenda(schedules, selected, now.plus(Duration.ofHours(26)), zone).live.isEmpty())
    }

    @Test
    fun refreshRetainsStartedContestsAndUsesCurrentScheduleForFutureContests() {
        val now = Instant.parse("2026-11-28T15:00:00Z")
        val started = contest("started", "2026-11-28T12:00:00Z").copy(duration = Duration.ofHours(2))
        val active = contest("multi-day", "2026-11-25T12:00:00Z").copy(duration = Duration.ofDays(4))
        val cached = listOf(
            started,
            active,
            contest("old", "2026-11-24T07:00:00Z"),
            contest("removed", "2026-11-29T07:00:00Z"),
            contest("rescheduled", "2026-11-30T07:00:00Z"),
        )
        val fresh = listOf(contest("rescheduled", "2026-11-29T08:00:00Z"), started.copy(duration = null))
        val schedule = mergeContestSchedule(fresh, cached, now)
        assertEquals(listOf("multi-day", "started", "rescheduled"), schedule.map(Contest::id))
        assertEquals(started.duration, schedule[1].duration)
        assertEquals(fresh.first().start, schedule.last().start)
        assertTrue(active.isInProgress(now))
        assertEquals(listOf("multi-day", "started", "rescheduled"),
            mergeContestSchedule(fresh.take(1), cached, now).map(Contest::id))
    }

    @Test
    fun malformedFeedsAreDistinctFromEmptySchedules() {
        val api = LeetCodeApi(OkHttpClient())
        assertNull(api.parseContestSchedule(JSONObject("""{"data":{"upcomingContests":[{"title":"Bad"}]}}""")))
        assertEquals(emptyList<Contest>(), api.parseContestSchedule(JSONObject("""{"data":{"upcomingContests":[]}}""")))
        assertNull(ContestParsers.atCoder("""<div id="contest-table-new"><table><tbody></tbody></table></div>""") { it })
        assertEquals(emptyList<Contest>(),
            ContestParsers.atCoder("""<div id="contest-table-upcoming"><table><tbody></tbody></table></div>""") { it })
    }

    @Test
    fun contestAlertsUseTheLatestMissedSlotAndKeepFutureSlots() {
        val now = Instant.parse("2026-11-28T15:00:00Z")
        val soon = contest("soon", "2026-11-28T15:30:00Z")
        val other = contest("same-time", "2026-11-28T15:30:00Z")
        val alerts = com.streakguard.app.schedule.desiredContestAlerts(ContestPlatform.LEETCODE,
            listOf(soon, other, contest("past", "2026-11-28T14:00:00Z")), listOf(1440, 60, 5), now)
        assertEquals(setOf("soon" to 60, "soon" to 5, "same-time" to 60, "same-time" to 5),
            alerts.map { it.slug to it.minutes }.toSet())
        assertEquals(alerts.toSet(), alerts.mapNotNull { com.streakguard.app.schedule.ContestAlert.parse(it.key) }.toSet())
    }

    private fun contest(id: String, start: String) = Contest(id, id, Instant.parse(start), duration = null)
}
