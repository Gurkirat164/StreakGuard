package com.streakguard.app.schedule

enum class ReminderKind(
    val key: String,
    val title: String,
    val subtitle: String,
    val maxMinutes: Int,
    val defaults: List<Int>,
) {
    CONTESTS("contests", "Contest notifications", "Before each contest starts", 4320, listOf(1440, 60, 5)),
    DAILY_POTD("daily-potd", "Daily POTD reminders", "Before the daily reset", 1440, ReminderSchedule.defaultMinutes),
    ACTIVITY("activity-streak", "Activity streak reminders", "Before the daily reset", 1440, listOf(60, 5));

    val presets get() = listOf(5, 15, 30, 60, 1440)
    val customSubtitle get() = if (this == CONTESTS) "Before contest start" else subtitle
}
