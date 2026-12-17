package com.streakguard.app

import android.content.Context
import android.app.Instrumentation
import android.os.Bundle
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.streakguard.app.domain.DailyCheckOrchestrator
import com.streakguard.app.platform.DailyChallenge
import com.streakguard.app.platform.PlatformRegistry
import com.streakguard.app.platform.StreakPlatform
import com.streakguard.app.schedule.StatusSyncWorker
import com.streakguard.app.util.TimeUtils
import com.streakguard.app.util.ClockMode
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.contests.ScheduledContest
import com.streakguard.app.widget.ContestWidgetRow
import com.streakguard.app.widget.contestWidgetSchedule
import com.streakguard.app.widget.views
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.Instant
import java.time.temporal.ChronoUnit
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.schedule.ReminderPolicy
import java.util.concurrent.TimeUnit


/** Checks are linked and optimized together with the isolated QA app. */
object OptimizedSmokeChecks {
    @JvmStatic fun run(context: Context): String {
            runBlocking {
                val app = context.applicationContext as StreakGuardApp
                val c = app.container
                val settings = c.settingsStore
                c.checkOrchestrator.clearUserData()
                check(settings.clockMode.first() == ClockMode.SYSTEM)
                for (mode in listOf(ClockMode.TWELVE, ClockMode.TWENTY_FOUR, ClockMode.SYSTEM)) {
                    settings.setClockMode(mode)
                    check(settings.clockMode.first() == mode)
                    check(settings.use24HourTime.first() == mode.resolve(android.text.format.DateFormat.is24HourFormat(context)))
                }
                val platform = ContestPlatform.LEETCODE
                val generation = settings.contestCacheSnapshot(platform).first().generation
                check(settings.setContestCache(platform, generation, """{"fetchedAt":1,"contests":[]}"""))
                check(settings.setContestCache(platform, generation, null))
                val saved = settings.contestCacheSnapshot(platform).first()
                check(saved.failed && saved.content != null)
                c.checkOrchestrator.clearUserData()
                check(!settings.setContestCache(platform, generation, saved.content))
                check(c.contestWidgetSchedule().rows.isEmpty())
                checkWidgetRecycling(context)
                settings.setUsername("leetcode", "smoke-alice")
                val fake = FakePlatform()
                fun checker() = DailyCheckOrchestrator(PlatformRegistry(listOf(fake)), settings,
                    c.database, c.notificationHelper, c.reminderState, c.challengeAlarm, c::stopCompletedDayWork)
                val today = TimeUtils.utcToday()
                val now = Instant.now()
                val reset = ReminderPolicy.reset(today)
                val minutes = (ChronoUnit.MINUTES.between(now, reset).toInt() + 1).coerceIn(1, 1440)
                settings.setPlatformReminderMinutes(ReminderKind.DAILY_POTD, listOf(minutes))
                c.alarmScheduler.scheduleReminderRetry(today, 0, 1, now.plusSeconds(120).toEpochMilli(),
                    c.alarmScheduler.signature())
                val retryPrefs = context.getSharedPreferences("reminder_retries", 0)
                check(retryPrefs.contains("day_0")) { "Retry fixture did not arm" }
                c.syncScheduler.schedule(15)
                val first = checker().runCheck(manual = false).single()
                check(first.completed == true && fake.fetches == 1 && fake.streakFetches == 1 && first.streak == 4)
                check(settings.isCompleted())
                check(c.database.checkLogDao().getForDate("leetcode", today)?.completed == true)
                // New orchestrator + SettingsStore read durable completion, not an in-memory flag.
                check(checker().runCheck(manual = true).single().completed == true)
                check(fake.fetches == 1) { "Manual refresh fetched a solved day" }
                check(checker().ifUnsolved(today) { error("Solved day delivered a reminder") } == null)
                check(!retryPrefs.contains("day_0")) { "Reminder retry survived completion" }
                val wm = WorkManager.getInstance(context)
                check(wm.getWorkInfosForUniqueWork("challenge_status_sync").get(10, TimeUnit.SECONDS)
                    .all { it.state.isFinished }) { "Periodic polling survived completion" }
                // Real WorkManager constructs an optimized worker by its persisted class name.
                val work = OneTimeWorkRequestBuilder<StatusSyncWorker>().build()
                wm.enqueue(work).result.get(10, TimeUnit.SECONDS)
                var info: WorkInfo? = null
                repeat(100) {
                    info = wm.getWorkInfoById(work.id).get(5, TimeUnit.SECONDS)
                    if (info?.state?.isFinished != true) kotlinx.coroutines.delay(100)
                }
                check(info?.state == WorkInfo.State.SUCCEEDED) { "Optimized background worker failed: ${info?.state}" }
                // A different account must be checked, even on a previously solved day.
                c.checkOrchestrator.changeUsername("smoke-bob", verified = true)
                fake.solved = false
                check(checker().runCheck(manual = true).single().completed == false)
                check(fake.fetches == 2 && !settings.isCompleted())
                // Simulate an expired completion marker; tomorrow automatically resumes checks.
                settings.markCompleted("leetcode", "smoke-bob", LocalDate.parse(today).minusDays(1).toString())
                check(checker().runCheck(manual = false).single().completed == false)
                check(fake.fetches == 3)
                // A stale response crossing UTC midnight must not deliver anything.
                check(checker().ifUnsolved(LocalDate.parse(today).minusDays(1).toString()) {
                    error("Expired day delivered a reminder")
                } == null)
                
                c.checkOrchestrator.clearUserData()
                settings.setUsername("leetcode", "smoke-alice")
                settings.setSyncOnOpen(false)
                fake.solved = true
                checker().runCheck(manual = false)
            }
        return "PASS: clock modes, contest cache reset, widget recycling, optimized Room, persisted completion, no-fetch solved refresh, account change, UTC rollover, retry/poll cancellation, reflective worker startup, stale delivery guard."
    }

    private suspend fun checkWidgetRecycling(context: Context) = withContext(Dispatchers.Main) {
        val contest = ScheduledContest(ContestPlatform.LEETCODE, Contest("round", "Round", Instant.now(), null))
        val live = ContestWidgetRow.Entry(contest, "Ends at", "16:00", true)
        val next = live.copy(day = "Today", time = "18:00", live = false)
        val parent = android.widget.FrameLayout(context)
        val row = live.views(context).apply(context, parent)
        val time = row.findViewById<android.widget.TextView>(R.id.contest_widget_item_time)
        check(time.currentTextColor == 0xFFFFAC8E.toInt())
        next.views(context).reapply(context, row)
        check(time.currentTextColor == 0xFFEBEEF6.toInt() && time.text.toString() == next.time)
        val heading = ContestWidgetRow.Heading(R.string.contest_live_now, true).views(context).apply(context, parent)
        ContestWidgetRow.Heading(R.string.contest_widget_up_next).views(context).reapply(context, heading)
        check((heading as android.widget.TextView).currentTextColor == 0xFFADB7CA.toInt())
    }
    @JvmStatic fun verifyRestart(context: Context): String = runBlocking {
        val c = (context.applicationContext as StreakGuardApp).container
        val fake = FakePlatform()
        check(c.settingsStore.isCompleted()) { "Solved marker did not survive process restart" }
        val checks = DailyCheckOrchestrator(PlatformRegistry(listOf(fake)), c.settingsStore,
            c.database, c.notificationHelper, c.reminderState, c.challengeAlarm, c::stopCompletedDayWork)
        check(checks.runCheck(manual = true).single().completed == true)
        check(fake.fetches == 0) { "Restart fetched an already solved question" }
        "PASS: process restart preserves completion and cached Room data; zero platform fetches."
    }
    private class FakePlatform : StreakPlatform {
        override val id = "leetcode"
        override val displayName = "LeetCode"
        var solved = true
        var fetches = 0
        var streakFetches = 0
        override suspend fun getDailyChallenge(): DailyChallenge {
            fetches++
            return DailyChallenge("Smoke challenge", "smoke", "https://example.com/smoke")
        }
        override suspend fun isCompletedToday(username: String, challenge: DailyChallenge, utcDay: String) = solved
        override suspend fun getStreak(username: String): Int { streakFetches++; return 4 }
    }
}
