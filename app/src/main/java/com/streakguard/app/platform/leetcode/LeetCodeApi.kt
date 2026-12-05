package com.streakguard.app.platform.leetcode

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.readBoundedText

data class Submission(
    val titleSlug: String,
    /** Epoch seconds, as returned by LeetCode. */
    val timestamp: Long,
)

data class DailyQuestion(
    val title: String,
    val titleSlug: String,
    /** Relative link, e.g. "/problems/two-sum/". */
    val link: String,
    /** "Easy", "Medium" or "Hard"; empty when unknown. */
    val difficulty: String = "",
    /** Frontend question id, e.g. "3152"; empty when unknown. */
    val questionFrontendId: String = "",
    val utcDay: String? = null,
)

private const val GRAPHQL_URL = "https://leetcode.com/graphql"
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

enum class ProfileAccess { PUBLIC, NOT_FOUND, RESTRICTED, NO_SUBMISSIONS, UNAVAILABLE }

/**
 * Thin client over LeetCode's public (unofficial) GraphQL endpoint.
 *
 * No auth needed. Every method is fully defensive: any null, missing field
 * or error results in null / empty, never a crash.
 */
class LeetCodeApi(private val client: OkHttpClient) {

    /** Username entry checks existence only; privacy is checked after saving. */
    suspend fun profileExists(username: String): Boolean? {
        val root = postGraphql("""{ matchedUser(username: "${safeUsername(username)}") { username } }""") ?: return null
        return parseProfileExists(root)
    }

    internal fun parseProfileExists(root: JSONObject): Boolean? {
        val errors = root.optJSONArray("errors")
        if (errors != null && errors.length() > 0) {
            val missingOnly = (0 until errors.length()).all { index ->
                val error = errors.optJSONObject(index)
                error?.optString("message") == "That user does not exist." &&
                    error.optJSONArray("path")?.optString(0) == "matchedUser"
            }
            return if (missingOnly) false else null
        }
        val data = root.optJSONObject("data") ?: return null
        if (!data.has("matchedUser")) return null
        if (data.isNull("matchedUser")) return false
        return data.optJSONObject("matchedUser")?.optString("username")?.takeIf { it.isNotBlank() }?.let { true }
    }

    /** Verify both the account and the public submission data needed for reminders. */
    suspend fun checkProfile(username: String): ProfileAccess {
        val root = postGraphql("""{ matchedUser(username: "${safeUsername(username)}") { username } recentAcSubmissionList(username: "${safeUsername(username)}", limit: 1) { titleSlug timestamp } }""")
            ?: return ProfileAccess.UNAVAILABLE
        return parseProfileAccess(root)
    }

    internal fun parseProfileAccess(root: JSONObject): ProfileAccess {
        when (parseProfileExists(root)) {
            false -> return ProfileAccess.NOT_FOUND
            null -> return ProfileAccess.UNAVAILABLE
            true -> Unit
        }
        val data = root.getJSONObject("data")
        // A null list means submission data is inaccessible, not proof of a private account.
        if (!data.has("recentAcSubmissionList")) return ProfileAccess.UNAVAILABLE
        if (data.isNull("recentAcSubmissionList")) return ProfileAccess.RESTRICTED
        val submissions = data.optJSONArray("recentAcSubmissionList") ?: return ProfileAccess.UNAVAILABLE
        // Empty history cannot distinguish hidden submissions from a new account.
        if (submissions.length() == 0) return ProfileAccess.NO_SUBMISSIONS
        for (i in 0 until submissions.length()) {
            val submission = submissions.optJSONObject(i) ?: return ProfileAccess.UNAVAILABLE
            if (submission.optString("titleSlug").isBlank() ||
                submission.optString("timestamp").toLongOrNull() == null) return ProfileAccess.UNAVAILABLE
        }
        return ProfileAccess.PUBLIC
    }

    private suspend fun postGraphql(query: String): JSONObject? = withContext(Dispatchers.IO) {
        val started = android.os.SystemClock.elapsedRealtime()
        com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.API_STARTED, "api" to "leetcode_graphql")
        runCatching {
            val body = JSONObject().put("query", query).toString().toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(GRAPHQL_URL)
                .post(body)
                .header("User-Agent", "StreakGuard/1.0")
                .header("Referer", "https://leetcode.com/")
                .build()
            client.newCall(request).execute().use { response ->
                com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.API_FINISHED,
                    "api" to "leetcode_graphql", "http_status" to response.code,
                    "duration_ms" to android.os.SystemClock.elapsedRealtime() - started)
                if (!response.isSuccessful) return@runCatching null
                val text = response.body.readBoundedText()
                JSONObject(text)
            }
        }.onFailure {
            com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.API_FAILED,
                "api" to "leetcode_graphql", "error_type" to it.javaClass.simpleName,
                "duration_ms" to android.os.SystemClock.elapsedRealtime() - started)
        }.getOrNull()
    }

    internal suspend fun getContestSchedule(): List<Contest>? {
        val schedule = postGraphql(
            """{
                upcomingContests { title titleSlug startTime duration }
                topTwoContests { title titleSlug startTime duration }
                pastContests(pageNo: 1, numPerPage: 20) { data { title titleSlug startTime } }
            }""",
        )?.let(::parseContestSchedule)
        return schedule ?: postGraphql("{ upcomingContests { title titleSlug startTime duration } }")
            ?.let(::parseContestSchedule)
    }

    internal fun parseContestSchedule(root: JSONObject): List<Contest>? {
        if (root.optJSONArray("errors")?.length()?.let { it > 0 } == true) return null
        val data = root.optJSONObject("data") ?: return null
        val upcoming = data.optJSONArray("upcomingContests") ?: return null
        val upcomingContests = (0 until upcoming.length()).map { index ->
            parseContest(upcoming.optJSONObject(index)) ?: return null
        }
        val otherContests = sequenceOf(data.optJSONArray("topTwoContests"),
            data.optJSONObject("pastContests")?.optJSONArray("data")).filterNotNull().flatMap { rows ->
            (0 until rows.length()).asSequence().mapNotNull { index -> parseContest(rows.optJSONObject(index)) }
        }
        return (upcomingContests.asSequence() + otherContests).distinctBy(Contest::id).toList()
    }

    private fun parseContest(row: JSONObject?): Contest? {
        row ?: return null
        val title = row.optString("title").trim().take(240)
        val slug = row.optString("titleSlug")
        val start = row.optLong("startTime")
        if (title.isBlank() || !slug.matches(Regex("[A-Za-z0-9_-]{1,160}")) || start <= 0) return null
        val instant = runCatching { Instant.ofEpochSecond(start) }.getOrNull() ?: return null
        return Contest(slug, title, instant, row.optLong("duration").takeIf { it > 0 }?.let(Duration::ofSeconds))
    }

    /** Escape a username so it can be safely inlined into a GraphQL string literal. */
    private fun safeUsername(username: String): String =
        username.replace("\\", "\\\\").replace("\"", "\\\"")

    suspend fun getDailyQuestion(): DailyQuestion? {
        val root = postGraphql(
            "{ activeDailyCodingChallengeQuestion { date link question { title titleSlug difficulty questionFrontendId } } }"
        ) ?: return null
        return runCatching {
            val node = root.getJSONObject("data")
                .getJSONObject("activeDailyCodingChallengeQuestion")
            val link = node.optString("link", "")
            val question = node.getJSONObject("question")
            DailyQuestion(
                title = question.optString("title", ""),
                titleSlug = question.optString("titleSlug", ""),
                link = link,
                difficulty = question.optString("difficulty", ""),
                questionFrontendId = question.optString("questionFrontendId", ""),
                utcDay = node.optString("date").ifBlank { null },
            ).takeIf { it.titleSlug.isNotBlank() }
        }.getOrNull()
    }

    suspend fun getRecentSubmissions(username: String, limit: Int = 20): List<Submission>? {
        val query = """{ recentAcSubmissionList(username: "${safeUsername(username)}", limit: $limit) { titleSlug timestamp } }"""
        val root = postGraphql(query) ?: return null
        return parseRecentSubmissions(root)
    }

    internal fun parseRecentSubmissions(root: JSONObject): List<Submission>? {
        if (root.has("errors")) return null
        return runCatching {
            val arr = root.getJSONObject("data").optJSONArray("recentAcSubmissionList")
                ?: return@runCatching null
            // Hidden history can return []; never interpret it as an unsolved challenge.
            if (arr.length() == 0) return@runCatching null
            buildList<Submission> {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: return@runCatching null
                    val slug = obj.optString("titleSlug", "")
                    val ts = obj.optString("timestamp", "").toLongOrNull() ?: return@runCatching null
                    if (slug.isBlank()) return@runCatching null
                    add(Submission(slug, ts))
                }
            }
        }.getOrNull()
    }

    suspend fun getStreak(username: String): Int? {
        val query = """{ matchedUser(username: "${safeUsername(username)}") { userCalendar { streak } } }"""
        val root = postGraphql(query) ?: return null
        return runCatching {
            root.getJSONObject("data")
                .optJSONObject("matchedUser")
                ?.optJSONObject("userCalendar")
                ?.optInt("streak", -1)
                ?.takeIf { it >= 0 }
        }.getOrNull()
    }
}
