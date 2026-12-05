package com.streakguard.app.notify

import com.streakguard.app.schedule.ReminderKind

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.core.app.NotificationCompat
import com.streakguard.app.R
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.diagnostics.Diagnostics
import com.streakguard.app.diagnostics.DiagnosticEvent

/**
 * Separate vibration channels let the app setting take effect on existing installs.
 */
class NotificationHelper(private val context: Context) {

    private val manager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    init {
        createChannel()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "POTD Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Daily reminders when today's challenge isn't done yet"
        }
        manager.createNotificationChannel(channel)
    }

    fun notificationsEnabled(): Boolean = manager.areNotificationsEnabled()

    private fun canPost(kind: String, traceId: String? = null): Boolean = notificationsEnabled().also {
        if (!it) {
            Diagnostics.checkpoint(traceId, "notification_blocked", "reason" to "permission_disabled")
            Diagnostics.log(DiagnosticEvent.NOTIFICATION_BLOCKED, "trace_id" to traceId, "kind" to kind, "reason" to "permission_disabled")
        }
    }

    private fun post(id: Int, notification: android.app.Notification, kind: String, traceId: String? = null, tag: String? = null): Boolean {
        val channel = manager.getNotificationChannel(notification.channelId)
        if (channel?.importance == NotificationManager.IMPORTANCE_NONE) {
            Diagnostics.checkpoint(traceId, "notification_blocked", "channel" to notification.channelId, "reason" to "channel_disabled")
            Diagnostics.log(DiagnosticEvent.NOTIFICATION_BLOCKED, "kind" to kind,
                "channel" to notification.channelId, "reason" to "channel_disabled")
            return false
        }
        try {
            Diagnostics.checkpoint(traceId, "posting_attempted", "channel" to notification.channelId,
                "notification_id" to id, "importance" to channel?.importance,
                "sound_enabled" to (channel?.sound != null))
            manager.notify(tag, id, notification)
            Diagnostics.checkpoint(traceId, "notification_posted", "kind" to kind)
            // An active system record confirms registration, never that the user saw a banner.
            runCatching {
                Diagnostics.critical(DiagnosticEvent.REMINDER_TRACE, "trace_id" to traceId,
                    "stage" to "active_notification_snapshot", "notification_id" to id,
                    "active_after_post" to manager.activeNotifications.any { it.id == id && it.tag == tag })
            }.onFailure { Diagnostics.failure("active_notifications", it) }
            Diagnostics.log(DiagnosticEvent.NOTIFICATION_POSTED, "kind" to kind,
                "channel" to notification.channelId, "importance" to channel?.importance,
                "haptics" to channel?.shouldVibrate())
            return true
        } catch (error: RuntimeException) {
            Diagnostics.checkpoint(traceId, "notification_failed", "error_type" to error.javaClass.simpleName)
            Diagnostics.log(DiagnosticEvent.NOTIFICATION_FAILED, "kind" to kind, "error_type" to error.javaClass.simpleName)
            return false
        }
    }

    private fun challengeIntent(url: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            url.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Posted when today's challenge is confirmed not done. Tapping opens the problem. */
    fun notifyMissed(
        platformName: String,
        platformId: String,
        challengeTitle: String,
        challengeUrl: String,
        tier: Int,
        haptics: Boolean = true,
        traceId: String? = null,
    ): Boolean {
        if (!canPost("reminder", traceId)) return false
        val channelId = tierChannel(tier, haptics)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("$platformName: today's challenge isn't done yet")
            .setContentText(challengeTitle)
            .setStyle(NotificationCompat.BigTextStyle().bigText(challengeTitle))
            .setContentIntent(challengeIntent(challengeUrl))
            .setAutoCancel(true)
            .setPriority(if (tier == 0) {
                if (haptics) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_LOW
            } else NotificationCompat.PRIORITY_HIGH)
            .build()
        return post(NOTIF_MISSED_BASE + platformId.hashCode().and(0xFFF), notification, "reminder_tier_$tier", traceId)
    }

    private fun tierChannel(tier: Int, haptics: Boolean): String {
        val names = listOf("Passive ping", "Warning nudge", "Urgent buzzer")
        return vibrationChannel("reminder_$tier", names[tier.coerceIn(0, 2)],
            if (tier == 0) {
                if (haptics) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW
            } else NotificationManager.IMPORTANCE_HIGH, haptics, silent = tier == 0)
    }

    private fun vibrationChannel(
        baseId: String, name: String, importance: Int, haptics: Boolean, silent: Boolean = false,
    ): String {
        // Channel vibration cannot be changed after creation. Use fresh, separate IDs
        // for on/off so old channel settings do not retain the former tier-only policy.
        val id = "${baseId}_v2_${if (haptics) "haptic" else "quiet"}"
        val channel = NotificationChannel(id, name, importance).apply {
            description = if (baseId == ReminderKind.CONTESTS.key) "Reminders before coding contests"
                else "Reminders before the daily UTC reset"
            enableVibration(haptics)
            if (haptics) vibrationPattern = longArrayOf(0, 180, 120, 180)
            if (silent) setSound(null, null)
        }
        manager.createNotificationChannel(channel)
        return id
    }

    fun sendTest(haptics: Boolean) {
        if (!canPost("test")) return
        val channelId = vibrationChannel(CHANNEL_ID, "POTD Reminders", NotificationManager.IMPORTANCE_HIGH, haptics)
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("StreakGuard test notification")
            .setContentText("If you can read this, reminders will reach you.")
            .setAutoCancel(true)
            .build()
        post(NOTIF_TEST, notification, "test")
    }

    fun notifyFailure(willRetry: Boolean, haptics: Boolean, traceId: String? = null) {
        if (!canPost("failure", traceId)) return
        val network = context.getSystemService(android.net.ConnectivityManager::class.java)
        val online = network.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val reason = if (online) "Couldn't fetch challenge details." else "No internet connection."
        val message = reason + if (willRetry) " We'll check again in 10 minutes."
            else " We'll check at the next scheduled reminder."
        val channelId = vibrationChannel(FAILURE_CHANNEL, "Connection issues", NotificationManager.IMPORTANCE_DEFAULT, haptics)
        post(NOTIF_FAILURE, NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("StreakGuard couldn't check")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true).build(), "failure", traceId)
    }

    fun cancelFailure() { manager.cancel(NOTIF_FAILURE)
        Diagnostics.log(DiagnosticEvent.NOTIFICATION_CANCELLED, "kind" to "failure") }

    fun notifyInvalidUsername(haptics: Boolean) {
        if (!canPost("invalid_username")) return
        val open = PendingIntent.getActivity(context, NOTIF_USERNAME,
            Intent(context, com.streakguard.app.ui.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val message = "Your saved LeetCode username wasn't found. Open StreakGuard and correct it in Settings."
        val channel = vibrationChannel("username_validation", "Username validation", NotificationManager.IMPORTANCE_DEFAULT, haptics)
        post(NOTIF_USERNAME, NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("LeetCode username not valid")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open).setAutoCancel(true).build(), "invalid_username")
    }

    fun cancelInvalidUsername() { manager.cancel(NOTIF_USERNAME) }

    fun cancelReminders(platformId: String) {
        manager.cancel(NOTIF_MISSED_BASE + platformId.hashCode().and(0xFFF))
        Diagnostics.log(DiagnosticEvent.NOTIFICATION_CANCELLED, "kind" to "reminder")
        cancelFailure()
    }

    fun notifyPlatformReminder(
        kind: ReminderKind,
        title: String,
        body: String,
        url: String,
        haptics: Boolean,
        platform: ContestPlatform = ContestPlatform.LEETCODE,
        contestId: String? = null,
    ): Boolean {
        if (!canPost(kind.key)) return false
        val channel = vibrationChannel(kind.key, kind.title, NotificationManager.IMPORTANCE_DEFAULT, haptics)
        return post(kind.notificationId(platform), NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(challengeIntent(url))
            .setAutoCancel(true)
            .build(), kind.key, tag = contestId?.let { "contest:${platform.key}:$it" })
    }

    fun cancelPlatformReminder(kind: ReminderKind, platform: ContestPlatform = ContestPlatform.LEETCODE) {
        manager.cancel(kind.notificationId(platform))
        if (kind == ReminderKind.CONTESTS) {
            val prefix = "contest:${platform.key}:"
            manager.activeNotifications.filter { it.tag?.startsWith(prefix) == true }.forEach {
                manager.cancel(it.tag, it.id)
            }
        }
    }

    private fun ReminderKind.notificationId(platform: ContestPlatform): Int = 7000 + platform.ordinal * 10 + ordinal

    fun checkingNotification(): android.app.Notification {
        val channel = "reminder_checks"
        manager.createNotificationChannel(NotificationChannel(channel, "Reminder checks",
            NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
        return NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Checking today's challenge").setSilent(true).setOngoing(true).build()
    }

    fun alarmsEnabled(): Boolean {
        createAlarmChannel()
        return notificationsEnabled() && manager.getNotificationChannel(ALARM_CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun createAlarmChannel() {
        manager.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "StreakGuard alarms",
            NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Ringing alarms with Stop and Snooze controls"
            setSound(null, null)
            enableVibration(false)
        })
    }

    fun alarmNotification(alarm: ChallengeAlarm.Occurrence?, waiting: Boolean = false): android.app.Notification {
        createAlarmChannel()
        fun action(action: String, code: Int) = PendingIntent.getBroadcast(context, code,
            Intent(context, ChallengeAlarmReceiver::class.java).apply {
                this.action = action; putExtra("token", alarm?.token)
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(context, 3003,
            Intent(context, com.streakguard.app.ui.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(context, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(if (waiting) "StreakGuard alarm paused" else "StreakGuard alarm")
            .setContentText(if (waiting) "Ringing again in 10 minutes. Tap Stop to cancel." else alarm?.title ?: "Checking today's challenge")
            .setContentIntent(open).setOngoing(true).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setOnlyAlertOnce(true)
            .addAction(0, "Stop", action(ChallengeAlarm.ACTION_STOP, 3001))
        if (!waiting && (alarm?.rings ?: 0) < com.streakguard.app.schedule.ReminderPolicy.MAX_RINGS)
            builder.addAction(0, "Snooze 10 min", action(ChallengeAlarm.ACTION_SNOOZE, 3002))
        return builder.build()
    }

    fun notifyAlarmUnavailable() {
        if (!canPost("alarm_unavailable")) return
        post(NOTIF_TEST, NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("StreakGuard alarm needs permission")
            .setContentText("Allow Alarms & reminders in Settings for scheduled ringing.")
            .setAutoCancel(true).build(), "alarm_unavailable")
    }

    fun cancelAll() { manager.cancelAll(); Diagnostics.log(DiagnosticEvent.NOTIFICATION_CANCELLED, "kind" to "all") }

    companion object {
        const val CHANNEL_ID = "potd_reminder"
        private const val NOTIF_MISSED_BASE = 2000
        private const val NOTIF_TEST = 9999
        private const val FAILURE_CHANNEL = "connection_issues"
        private const val ALARM_CHANNEL = "streakguard_alarm"
        private const val NOTIF_FAILURE = 9998
        private const val NOTIF_USERNAME = 9997
    }
}
