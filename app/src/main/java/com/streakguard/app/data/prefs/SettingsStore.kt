package com.streakguard.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * App settings backed by DataStore Preferences.
 *
 * Per-platform keys are namespaced by platform id so new platforms added to
 * the registry get their own settings automatically.
 */
class SettingsStore(private val context: Context) {
    val leetCodeProfileAccess = context.dataStore.data.map {
        runCatching { com.streakguard.app.platform.leetcode.ProfileAccess.valueOf(
            it[stringPreferencesKey("leetcode_profile_access")] ?: "UNAVAILABLE")
        }.getOrDefault(com.streakguard.app.platform.leetcode.ProfileAccess.UNAVAILABLE)
    }.distinctUntilChanged()

    val usernameAccount = context.dataStore.data.map {
        com.streakguard.app.domain.UsernameAccount(
            it[stringPreferencesKey("username_leetcode")] ?: "",
            it[stringPreferencesKey("username_revision")] ?: "",
            runCatching { com.streakguard.app.domain.UsernameStatus.valueOf(
                it[stringPreferencesKey("username_status")] ?: "VALID") }.getOrDefault(com.streakguard.app.domain.UsernameStatus.PENDING),
        )
    }.distinctUntilChanged()

    suspend fun saveLeetCodeAccount(username: String, verified: Boolean) {
        context.dataStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith("completed_day_leetcode_") }.forEach { prefs.remove(it) }
            prefs[stringPreferencesKey("username_leetcode")] = username
            prefs[stringPreferencesKey("username_revision")] = java.util.UUID.randomUUID().toString()
            prefs[stringPreferencesKey("username_status")] = if (verified) "VALID" else "PENDING"
            prefs[stringPreferencesKey("verified_username_leetcode")] = if (verified) username else ""
            prefs[stringPreferencesKey("checked_username_leetcode")] = ""
            prefs.remove(stringPreferencesKey("leetcode_profile_access"))
            prefs[booleanPreferencesKey("enabled_leetcode")] = verified
        }
    }

    suspend fun finishUsernameValidation(account: com.streakguard.app.domain.UsernameAccount, exists: Boolean): Boolean {
        var applied = false
        context.dataStore.edit {
            if (it[stringPreferencesKey("username_leetcode")] == account.username &&
                it[stringPreferencesKey("username_revision")] == account.revision &&
                it[stringPreferencesKey("username_status")] == "PENDING") {
                it[stringPreferencesKey("username_status")] = if (exists) "VALID" else "INVALID"
                it[stringPreferencesKey("verified_username_leetcode")] = if (exists) account.username else ""
                it[booleanPreferencesKey("enabled_leetcode")] = exists
                applied = true
            }
        }
        return applied
    }

    suspend fun finishProfileAccessCheck(account: com.streakguard.app.domain.UsernameAccount,
        access: com.streakguard.app.platform.leetcode.ProfileAccess): Boolean {
        var applied = false
        context.dataStore.edit {
            if (it[stringPreferencesKey("username_leetcode")] == account.username &&
                (it[stringPreferencesKey("username_revision")] ?: "") == account.revision &&
                (it[stringPreferencesKey("username_status")] ?: "VALID") == account.status.name) {
                it[stringPreferencesKey("leetcode_profile_access")] = access.name
                applied = true
            }
        }
        return applied
    }

    /** Only non-identifying values may cross into diagnostics. Never expose usernames or raw preferences. */
    val diagnosticSettings = context.dataStore.data.map { prefs ->
        mapOf<String, Any?>(
            "reminders" to (prefs[booleanPreferencesKey("reminders_enabled")] ?: true),
            "haptics" to (prefs[booleanPreferencesKey("haptics_enabled")] ?: true),
            "alarms" to (prefs[booleanPreferencesKey("alarms_enabled")] ?: false),
            "sync_on_open" to (prefs[booleanPreferencesKey("sync_on_open")] ?: true),
            "sync_interval" to (prefs[intPreferencesKey("sync_interval")] ?: 15),
            "timezone" to (prefs[stringPreferencesKey("display_timezone")] ?: "UTC"),
            "use_24_hour" to (prefs[booleanPreferencesKey("use_24_hour_time")] ?: true),
            "username_configured" to !prefs[stringPreferencesKey("username_leetcode")].isNullOrBlank(),
            "profile_verified" to (prefs[stringPreferencesKey("username_leetcode")]?.let {
                it.isNotBlank() && it == prefs[stringPreferencesKey("verified_username_leetcode")]
            } ?: false),
            "platform_enabled" to (prefs[booleanPreferencesKey("enabled_leetcode")] ?: true),
            "reminder_minutes" to com.streakguard.app.schedule.ReminderSchedule.fromStoredValues(
                prefs[stringPreferencesKey("reminder_minutes")], prefs[stringPreferencesKey("reminder_hours")]).joinToString(","))
    }.distinctUntilChanged()
    fun completedDay(platformId: String, username: String): Flow<String?> =
        context.dataStore.data.map { it[stringPreferencesKey("completed_day_${platformId}_$username")] }

    suspend fun isCompleted(platformId: String = "leetcode", day: String = com.streakguard.app.util.TimeUtils.utcToday()): Boolean {
        val username = username(platformId).first()
        return com.streakguard.app.domain.CompletedDay.matches(completedDay(platformId, username).first(), day, username)
    }

    suspend fun markCompleted(platformId: String, username: String, day: String) {
        context.dataStore.edit { it[stringPreferencesKey("completed_day_${platformId}_$username")] = day }
    }

    val remindersEnabled = context.dataStore.data.map { it[booleanPreferencesKey("reminders_enabled")] ?: true }
    val hapticsEnabled = context.dataStore.data.map { it[booleanPreferencesKey("haptics_enabled")] ?: true }
    val syncOnOpen = context.dataStore.data.map { it[booleanPreferencesKey("sync_on_open")] ?: true }
    val syncInterval = context.dataStore.data.map { it[intPreferencesKey("sync_interval")] ?: 15 }
    val displayTimezone = context.dataStore.data.map { it[stringPreferencesKey("display_timezone")] ?: "UTC" }
    val use24HourTime = context.dataStore.data.map { it[booleanPreferencesKey("use_24_hour_time")] ?: true }
    val alarmsEnabled = context.dataStore.data.map { it[booleanPreferencesKey("alarms_enabled")] ?: false }
    val batteryPromptsSuppressed = context.dataStore.data.map {
        it[booleanPreferencesKey("battery_prompts_suppressed")] ?: false
    }.distinctUntilChanged()
    val batteryRequestAttempted = context.dataStore.data.map {
        it[booleanPreferencesKey("battery_request_attempted")] ?: false
    }.distinctUntilChanged()
    val reminderMinutes = context.dataStore.data.map { prefs ->
        val custom = prefs[stringPreferencesKey("platform_reminder_daily-potd_minutes")]
        if (custom != null) return@map platformReminderValues(custom, com.streakguard.app.schedule.ReminderKind.DAILY_POTD)
        com.streakguard.app.schedule.ReminderSchedule.fromStoredValues(
            prefs[stringPreferencesKey("reminder_minutes")], prefs[stringPreferencesKey("reminder_hours")])
    }

    fun platformRemindersEnabled(kind: com.streakguard.app.schedule.ReminderKind): Flow<Boolean> =
        if (kind == com.streakguard.app.schedule.ReminderKind.DAILY_POTD) remindersEnabled
        else context.dataStore.data.map { it[booleanPreferencesKey("platform_reminder_${kind.key}_enabled")] ?: false }

    suspend fun setPlatformRemindersEnabled(kind: com.streakguard.app.schedule.ReminderKind, enabled: Boolean) {
        if (kind == com.streakguard.app.schedule.ReminderKind.DAILY_POTD) setRemindersEnabled(enabled)
        else context.dataStore.edit { it[booleanPreferencesKey("platform_reminder_${kind.key}_enabled")] = enabled }
    }

    fun platformReminderMinutes(kind: com.streakguard.app.schedule.ReminderKind): Flow<List<Int>> =
        if (kind == com.streakguard.app.schedule.ReminderKind.DAILY_POTD) reminderMinutes
        else context.dataStore.data.map { platformReminderValues(it[stringPreferencesKey("platform_reminder_${kind.key}_minutes")], kind) }

    suspend fun setPlatformReminderMinutes(kind: com.streakguard.app.schedule.ReminderKind, minutes: List<Int>) {
        require(minutes.size <= com.streakguard.app.schedule.ReminderSchedule.MAX_REMINDERS)
        require(minutes.distinct().size == minutes.size && minutes.all { it in 1..kind.maxMinutes })
        context.dataStore.edit { it[stringPreferencesKey("platform_reminder_${kind.key}_minutes")] = minutes.sortedDescending().joinToString(",") }
    }

    fun contestCache(platform: ContestPlatform): Flow<String?> =
        context.dataStore.data.map { it[stringPreferencesKey("contest_cache_${platform.key}")] }.distinctUntilChanged()

    suspend fun setContestCache(platform: ContestPlatform, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("contest_cache_${platform.key}")] = value }
    }

    internal val todayContestPlatforms: Flow<Set<ContestPlatform>>
        get() = combine(ContestPlatform.entries.map { platform ->
            val reminders = contestRemindersEnabled(platform)
            if (platform == ContestPlatform.LEETCODE) {
                combine(enabled(platform.key), reminders) { active, contests -> active && contests }
            } else reminders
        }) { states ->
            ContestPlatform.entries.filterIndexed { index, _ -> states[index] }.toSet()
        }.distinctUntilChanged()

    fun contestRemindersEnabled(platform: ContestPlatform): Flow<Boolean> =
        if (platform == ContestPlatform.LEETCODE) platformRemindersEnabled(ReminderKind.CONTESTS)
        else context.dataStore.data.map { it[booleanPreferencesKey("contest_reminders_${platform.key}")] ?: false }
            .distinctUntilChanged()

    suspend fun setContestRemindersEnabled(platform: ContestPlatform, enabled: Boolean) {
        if (platform == ContestPlatform.LEETCODE) setPlatformRemindersEnabled(ReminderKind.CONTESTS, enabled)
        else context.dataStore.edit { it[booleanPreferencesKey("contest_reminders_${platform.key}")] = enabled }
    }

    fun contestReminderMinutes(platform: ContestPlatform): Flow<List<Int>> =
        if (platform == ContestPlatform.LEETCODE) platformReminderMinutes(ReminderKind.CONTESTS)
        else context.dataStore.data.map {
            platformReminderValues(it[stringPreferencesKey("contest_minutes_${platform.key}")], ReminderKind.CONTESTS)
        }.distinctUntilChanged()

    suspend fun setContestReminderMinutes(platform: ContestPlatform, minutes: List<Int>) {
        if (platform == ContestPlatform.LEETCODE) {
            setPlatformReminderMinutes(ReminderKind.CONTESTS, minutes)
            return
        }
        require(minutes.size <= com.streakguard.app.schedule.ReminderSchedule.MAX_REMINDERS)
        require(minutes.distinct().size == minutes.size && minutes.all { it in 1..ReminderKind.CONTESTS.maxMinutes })
        context.dataStore.edit {
            it[stringPreferencesKey("contest_minutes_${platform.key}")] = minutes.sortedDescending().joinToString(",")
        }
    }

    private fun platformReminderValues(raw: String?, kind: com.streakguard.app.schedule.ReminderKind): List<Int> =
        raw?.split(',')?.mapNotNull(String::toIntOrNull)?.filter { it in 1..kind.maxMinutes }
            ?.distinct()?.sortedDescending()?.take(com.streakguard.app.schedule.ReminderSchedule.MAX_REMINDERS) ?: kind.defaults

    suspend fun setRemindersEnabled(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("reminders_enabled")] = value } }
    suspend fun setHapticsEnabled(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("haptics_enabled")] = value } }
    suspend fun setSyncOnOpen(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("sync_on_open")] = value } }
    suspend fun setSyncInterval(value: Int) {
        require(value in listOf(15, 30, 60))
        context.dataStore.edit { it[intPreferencesKey("sync_interval")] = value }
    }
    suspend fun setDisplayTimezone(value: String) {
        if (value != "DEVICE") java.time.ZoneId.of(value)
        context.dataStore.edit { it[stringPreferencesKey("display_timezone")] = value }
    }
    suspend fun setUse24HourTime(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("use_24_hour_time")] = value } }
    suspend fun setAlarmsEnabled(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("alarms_enabled")] = value } }
    suspend fun setBatteryPromptsSuppressed(value: Boolean) {
        context.dataStore.edit { it[booleanPreferencesKey("battery_prompts_suppressed")] = value }
    }
    suspend fun markBatteryRequestAttempted() {
        context.dataStore.edit { it[booleanPreferencesKey("battery_request_attempted")] = true }
    }
    suspend fun setReminderMinutes(value: List<Int>) {
        require(com.streakguard.app.schedule.ReminderSchedule.valid(value))
        context.dataStore.edit {
            it.remove(stringPreferencesKey("platform_reminder_daily-potd_minutes"))
            it[stringPreferencesKey("reminder_minutes")] = value.joinToString(",")
            it.remove(stringPreferencesKey("reminder_hours"))
        }
    }
    fun verifiedUsername(platformId: String) = context.dataStore.data.map {
        it[stringPreferencesKey("verified_username_$platformId")] ?: ""
    }
    fun checkedUsername(platformId: String) = context.dataStore.data.map {
        it[stringPreferencesKey("checked_username_$platformId")] ?: ""
    }
    suspend fun setCheckedUsername(platformId: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("checked_username_$platformId")] = value }
    }
    suspend fun setVerifiedUsername(platformId: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("verified_username_$platformId")] = value }
    }

    // --- Per-platform username ---

    fun username(platformId: String): Flow<String> =
        context.dataStore.data.map { it[stringPreferencesKey("username_$platformId")] ?: "" }

    suspend fun setUsername(platformId: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("username_$platformId")] = value }
    }

    // --- Per-platform enabled toggle ---

    fun enabled(platformId: String): Flow<Boolean> =
        context.dataStore.data.map { it[booleanPreferencesKey("enabled_$platformId")] ?: true }

    suspend fun setEnabled(platformId: String, value: Boolean) {
        context.dataStore.edit { it[booleanPreferencesKey("enabled_$platformId")] = value }
    }

    // --- Native permission setup ---

    private val permissionSetupKey = booleanPreferencesKey("permission_setup_complete")

    val permissionSetupComplete: Flow<Boolean> =
        context.dataStore.data.map { it[permissionSetupKey] ?: false }

    suspend fun setPermissionSetupComplete(value: Boolean) {
        context.dataStore.edit { it[permissionSetupKey] = value }
    }

    /** Clear local preferences without replaying first-install permission requests. */
    suspend fun clearUserData() {
        context.dataStore.edit {
            it.clear()
            it[permissionSetupKey] = true
        }
    }
}
