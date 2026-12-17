package com.streakguard.app.util

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ClockMode(val override24Hour: Boolean?) {
    SYSTEM(null), TWELVE(false), TWENTY_FOUR(true);

    fun resolve(system24Hour: Boolean) = override24Hour ?: system24Hour

    companion object {
        fun fromPreference(value: Boolean?) = entries.first { it.override24Hour == value }
    }
}

/** Display preference only: never changes a scheduled instant or the UTC platform day. */
object ClockFormat {
    fun format(time: LocalTime, use24Hour: Boolean): String = time.format(
        DateTimeFormatter.ofPattern(if (use24Hour) "HH:mm" else "hh:mm a", Locale.US)
    )
}
