package com.streakguard.app.schedule

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Platform deadlines are UTC instants; changing the display zone must not move them. */
object ReminderPolicy {
    const val RETRY_SECONDS = 600L
    const val MAX_FINAL_RETRIES = 3
    const val MAX_RINGS = 3
    const val RING_MILLIS = 60_000L

    fun reset(day: String): Instant = LocalDate.parse(day).plusDays(1)
        .atStartOfDay(ZoneOffset.UTC).toInstant()

    fun trigger(day: String, minutes: List<Int>, tier: Int): Instant =
        reset(day).minusSeconds(minutes[tier] * 60L)

    fun cutoff(day: String, minutes: List<Int>, tier: Int): Instant =
        if (tier < minutes.lastIndex) {
            val next = trigger(day, minutes, tier + 1)
            val buffered = next.minusSeconds(1800)
            buffered.takeIf { it.isAfter(trigger(day, minutes, tier)) } ?: next
        } else reset(day)

    fun active(now: Instant, day: String, minutes: List<Int>, tier: Int): Boolean =
        tier in minutes.indices && !now.isBefore(trigger(day, minutes, tier)) && now.isBefore(cutoff(day, minutes, tier))

    fun nextRetry(now: Instant, day: String, minutes: List<Int>, tier: Int, attempt: Int): Instant? {
        if (tier == minutes.lastIndex && attempt >= MAX_FINAL_RETRIES) return null
        return now.plusSeconds(RETRY_SECONDS).takeIf { active(it, day, minutes, tier) }
    }

    internal fun nextPostingRetry(now: Instant, day: String, minutes: List<Int>, tier: Int, attempt: Int): Instant? {
        if (attempt !in 0..2) return null
        return now.plusSeconds(30L shl attempt).takeIf { active(it, day, minutes, tier) }
    }

    fun shouldRingAfterFailure(tier: Int, attempt: Int, lastCompleted: Boolean?, lastTier: Int = 2): Boolean =
        tier == lastTier && attempt == MAX_FINAL_RETRIES && lastCompleted != true

    fun nextRing(now: Instant, day: String, rings: Int): Instant? =
        now.plusSeconds(RETRY_SECONDS).takeIf { rings < MAX_RINGS && it.isBefore(reset(day)) }
}
