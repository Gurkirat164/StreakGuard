package com.streakguard.app.platform.leetcode

import com.streakguard.app.platform.DailyChallenge
import com.streakguard.app.platform.StreakPlatform
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * LeetCode implementation of [StreakPlatform].
 *
 * Completion rule: the POTD counts as done when the user has an accepted
 * submission for its titleSlug with a timestamp at or after the start of the
 * current UTC day (LeetCode's day flips at UTC midnight).
 */
class LeetCodePlatform(private val api: LeetCodeApi) : StreakPlatform {

    override val id: String = "leetcode"
    override val displayName: String = "LeetCode"

    override suspend fun getDailyChallenge(): DailyChallenge? {
        val question = api.getDailyQuestion()?.takeIf { it.utcDay != null } ?: return null
        return DailyChallenge(
            title = question.title,
            slug = question.titleSlug,
            url = "https://leetcode.com" + question.link,
            difficulty = question.difficulty.ifBlank { null },
            questionNumber = question.questionFrontendId.ifBlank { null },
            utcDay = question.utcDay,
        )
    }

    override suspend fun isCompletedToday(username: String, challenge: DailyChallenge, utcDay: String): Boolean? {
        if (challenge.utcDay != utcDay) return null
        val limit = 20
        val submissions = api.getRecentSubmissions(username, limit) ?: return null
        val start = LocalDate.parse(utcDay).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        val end = start + 86_400
        if (submissions.any { it.titleSlug == challenge.slug && it.timestamp in start until end }) return true
        return if (submissions.size >= limit && submissions.all { it.timestamp >= start }) null else false
    }

    override suspend fun getStreak(username: String): Int? = api.getStreak(username)
}
