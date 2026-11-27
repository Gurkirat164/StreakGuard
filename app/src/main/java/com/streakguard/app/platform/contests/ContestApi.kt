package com.streakguard.app.platform.contests

import android.text.Html
import com.streakguard.app.platform.leetcode.LeetCodeApi
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

enum class ContestPlatform(val key: String, val displayName: String, private val contestBase: String) {
    LEETCODE("leetcode", "LeetCode", "https://leetcode.com/contest/"),
    ATCODER("atcoder", "AtCoder", "https://atcoder.jp/contests/"),
    CODEFORCES("codeforces", "Codeforces", "https://codeforces.com/contest/"),
    CODECHEF("codechef", "CodeChef", "https://www.codechef.com/");

    fun contestUrl(id: String): String = contestBase + id
}

data class Contest(val id: String, val title: String, val start: Instant, val duration: Duration?)

internal class ContestApi(private val client: OkHttpClient, private val leetCode: LeetCodeApi) {
    suspend fun schedule(platform: ContestPlatform): List<Contest>? = when (platform) {
        ContestPlatform.LEETCODE -> leetCode.getContestSchedule()
        ContestPlatform.ATCODER -> get("https://atcoder.jp/contests/?lang=en") { html ->
            ContestParsers.atCoder(html) { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString() }
        }
        ContestPlatform.CODEFORCES -> get("https://codeforces.com/api/contest.list?gym=false&lang=en") {
            ContestParsers.codeforces(JSONObject(it))
        }
        ContestPlatform.CODECHEF -> get(
            "https://www.codechef.com/api/list/contests/all?sort_by=START&sorting_order=desc&offset=0&mode=all",
        ) { ContestParsers.codeChef(JSONObject(it)) }
    }

    private suspend fun get(url: String, parse: (String) -> List<Contest>?): List<Contest>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(url).header("User-Agent", "StreakGuard/1.0").build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) parse(response.body.string()) else null
                }
            }.getOrNull()
        }
}

internal object ContestParsers {
    fun codeforces(root: JSONObject): List<Contest>? {
        if (root.optString("status") != "OK") return null
        val rows = root.optJSONArray("result")?.objects() ?: return null
        return parseRows(rows) { row ->
            val start = row.epochSeconds("startTimeSeconds") ?: return@parseRows null
            val duration = row.optLong("durationSeconds").takeIf { it > 0 }?.let(Duration::ofSeconds)
            contest(row.optLong("id").takeIf { it > 0 }?.toString(), row.text("name"), start, duration)
        }
    }

    fun codeChef(root: JSONObject): List<Contest>? {
        val future = root.optJSONArray("future_contests")?.objects() ?: return null
        val present = root.optJSONArray("present_contests")?.objects().orEmpty()
        val past = root.optJSONArray("past_contests")?.objects().orEmpty()
        return parseRows(future + present + past) { row ->
            val start = row.text("contest_start_date_iso")?.let(::offsetInstant) ?: return@parseRows null
            val duration = row.text("contest_end_date_iso")?.let(::offsetInstant)
                ?.takeIf { it.isAfter(start) }?.let { Duration.between(start, it) }
                ?: row.optLong("contest_duration").takeIf { it > 0 }?.let(Duration::ofMinutes)
            contest(row.text("contest_code"), row.text("contest_name"), start, duration)
        }
    }

    fun atCoder(html: String, decodeHtml: (String) -> String): List<Contest>? {
        val sections = contestSection.findAll(html).toList()
        if (sections.isEmpty()) return null
        val rows = buildList {
            sections.forEachIndexed { index, section ->
                if (section.groupValues[1].lowercase(Locale.ROOT) !in datedSections) return@forEachIndexed
                val end = sections.getOrNull(index + 1)?.range?.first ?: html.length
                val content = html.substring(section.range.last + 1, end)
                val table = tableBody.find(content)?.groupValues?.get(1) ?: return null
                addAll(tableRow.findAll(table).map { it.groupValues[1] })
            }
        }
        return parseRows(rows) { row ->
            val cells = tableCell.findAll(row).map { it.groupValues[1] }.toList()
            if (cells.size < 3) return@parseRows null
            val timeText = timeElement.find(cells[0])?.groupValues?.get(1)?.trim() ?: return@parseRows null
            val start = runCatching { OffsetDateTime.parse(timeText, atCoderDate).toInstant() }
                .getOrNull() ?: return@parseRows null
            val link = atCoderContestLink.find(cells[1]) ?: return@parseRows null
            val durationText = decodeHtml(cells[2]).trim()
            val duration = durationText.split(':').takeIf { it.size == 2 }?.let { (hours, minutes) ->
                val h = hours.toLongOrNull() ?: return@let null
                val m = minutes.toLongOrNull() ?: return@let null
                if (h < 0 || m !in 0..59) return@let null
                runCatching { Duration.ofHours(h).plusMinutes(m) }.getOrNull()
            }
            contest(link.groupValues[1], decodeHtml(link.groupValues[2]), start, duration)
        }
    }

    private fun JSONObject.epochSeconds(key: String): Instant? = optLong(key).takeIf { it > 0 }
        ?.let { runCatching { Instant.ofEpochSecond(it) }.getOrNull() }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key)
    private fun JSONArray.objects(): List<JSONObject>? = (0 until length()).map { optJSONObject(it) ?: return null }

    private fun <T> parseRows(rows: List<T>, parse: (T) -> Contest?): List<Contest>? =
        rows.mapNotNull(parse).takeIf { rows.isEmpty() || it.isNotEmpty() }

    private fun contest(id: String?, title: String?, start: Instant, duration: Duration?): Contest? {
        if (id == null || !contestId.matches(id) || title.isNullOrBlank()) return null
        return Contest(id, title.trim(), start, duration)
    }

    private fun offsetInstant(value: String): Instant? =
        runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value, compactOffsetDate).toInstant() }.getOrNull()

    private val contestId = Regex("[A-Za-z0-9_-]+")
    private val datedSections = setOf("active", "ongoing", "upcoming", "recent", "daily")
    private val contestSection = Regex("""\bid\s*=\s*["']contest-table-([a-z-]+)["']""", RegexOption.IGNORE_CASE)
    private val tableBody = Regex("""<tbody\b[^>]*>([\s\S]*?)</tbody>""", RegexOption.IGNORE_CASE)
    private val tableRow = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val tableCell = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
    private val timeElement = Regex("""<time\b[^>]*>([^<]+)</time>""", RegexOption.IGNORE_CASE)
    private val atCoderContestLink = Regex(
        """<a\b[^>]*\bhref\s*=\s*["']/contests/([A-Za-z0-9_-]+)/?["'][^>]*>([\s\S]*?)</a>""",
        RegexOption.IGNORE_CASE,
    )
    private val atCoderDate = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ssxx", Locale.ROOT)
    private val compactOffsetDate = DateTimeFormatterBuilder().appendPattern("uuuu-MM-dd'T'HH:mm:ss")
        .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true).appendOffset("+HHMM", "Z").toFormatter(Locale.ROOT)
}
