package com.streakguard.app.data.prefs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.streakguard.app.domain.UsernameAccount
import com.streakguard.app.domain.UsernameStatus
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.schedule.ReminderSchedule
import com.streakguard.app.util.ClockMode
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

    private fun Preferences.account() = UsernameAccount(
        this[stringPreferencesKey("username_leetcode")].orEmpty(),
        this[stringPreferencesKey("username_revision")].orEmpty(),
        runCatching { UsernameStatus.valueOf(this[stringPreferencesKey("username_status")] ?: "VALID") }
            .getOrDefault(UsernameStatus.PENDING),
    )

    private fun Preferences.leetCodeEnabled() = this[booleanPreferencesKey("platform_choice_leetcode")]
        ?: if (account().status == UsernameStatus.VALID) this[booleanPreferencesKey("enabled_leetcode")] ?: true else true

    val usernameAccount = context.dataStore.data.map { it.account() }.distinctUntilChanged()

    internal data class DailyReminderConfig(
        val account: UsernameAccount,
        val platformEnabled: Boolean,
        val remindersEnabled: Boolean,
        val offsets: List<Int>,
        val completedDay: String?,
    ) {
        val eligible get() = platformEnabled && account.username.isNotBlank() && account.status == UsernameStatus.VALID
        val signature get() = "${account.revision}:$platformEnabled:$remindersEnabled:${offsets.joinToString(",")}"
    }

    internal val dailyReminderConfig = context.dataStore.data.map { prefs ->
        val account = prefs.account()
        DailyReminderConfig(account, prefs.leetCodeEnabled(), prefs[booleanPreferencesKey("reminders_enabled")] ?: true,
            prefs.effectiveReminderMinutes(), prefs[stringPreferencesKey("completed_day_leetcode_${account.username}")])
    }.distinctUntilChanged()

    private val historyResetKey = booleanPreferencesKey("history_reset_pending")
    internal val historyResetPending = context.dataStore.data.map { it[historyResetKey] == true }.distinctUntilChanged()
    internal suspend fun finishHistoryReset() {
        context.dataStore.edit { it.remove(historyResetKey) }
    }

    suspend fun saveLeetCodeAccount(username: String, verified: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[booleanPreferencesKey("platform_choice_leetcode")] = prefs.leetCodeEnabled()
            prefs[historyResetKey] = true
            prefs.asMap().keys.filter { it.name.startsWith("completed_day_leetcode_") }.forEach { prefs.remove(it) }
            prefs[stringPreferencesKey("username_leetcode")] = username
            prefs[stringPreferencesKey("username_revision")] = java.util.UUID.randomUUID().toString()
            prefs[stringPreferencesKey("username_status")] = if (verified) "VALID" else "PENDING"
            prefs[stringPreferencesKey("verified_username_leetcode")] = if (verified) username else ""
            prefs[stringPreferencesKey("checked_username_leetcode")] = ""
            prefs.remove(stringPreferencesKey("leetcode_profile_access"))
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

    private val clockKey = booleanPreferencesKey("use_24_hour_time")
    val clockMode = context.dataStore.data.map { ClockMode.fromPreference(it[clockKey]) }.distinctUntilChanged()
    private val systemClock = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(DateFormat.is24HourFormat(context))
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_LOCALE_CHANGED) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(DateFormat.is24HourFormat(context))
        awaitClose { context.unregisterReceiver(receiver) }
    }
    val use24HourTime = combine(clockMode, systemClock) { mode, system -> mode.resolve(system) }.distinctUntilChanged()

    /** Only non-identifying values may cross into diagnostics. Never expose usernames or raw preferences. */
    val diagnosticSettings = context.dataStore.data.map { prefs ->
        mapOf<String, Any?>(
            "reminders" to (prefs[booleanPreferencesKey("reminders_enabled")] ?: true),
            "haptics" to (prefs[booleanPreferencesKey("haptics_enabled")] ?: true),
            "alarms" to (prefs[booleanPreferencesKey("alarms_enabled")] ?: false),
            "sync_on_open" to (prefs[booleanPreferencesKey("sync_on_open")] ?: true),
            "sync_interval" to (prefs[intPreferencesKey("sync_interval")] ?: 15),
            "timezone" to (prefs[stringPreferencesKey("display_timezone")] ?: "UTC"),
            "use_24_hour" to (prefs[clockKey] ?: DateFormat.is24HourFormat(context)),
            "username_configured" to !prefs[stringPreferencesKey("username_leetcode")].isNullOrBlank(),
            "profile_verified" to (prefs[stringPreferencesKey("username_leetcode")]?.let {
                it.isNotBlank() && it == prefs[stringPreferencesKey("verified_username_leetcode")]
            } ?: false),
            "platform_enabled" to prefs.leetCodeEnabled(),
            "reminder_minutes" to prefs.effectiveReminderMinutes().joinToString(","),
            "contest_reminders" to ContestPlatform.entries.joinToString("|") { platform ->
                val active = prefs[contestEnabledKey(platform)] ?: false
                val offsets = platformReminderValues(prefs[contestMinutesKey(platform)], ReminderKind.CONTESTS)
                "${platform.key}=$active:${offsets.joinToString(",")}"
            },
            "activity_reminder_minutes" to platformReminderValues(
                prefs[stringPreferencesKey("platform_reminder_activity-streak_minutes")], ReminderKind.ACTIVITY).joinToString(","))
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
    private val contestPlatformFilterKey = stringSetPreferencesKey("contest_platform_filter")

    private fun Preferences.contestFilter(): Set<ContestPlatform> {
        val keys = this[contestPlatformFilterKey].orEmpty()
        return ContestPlatform.entries.filterTo(mutableSetOf()) { it.key in keys }
    }

    // An empty filter means All platforms. This preference only applies to the Contests tab.
    internal val contestPlatformFilter = context.dataStore.data.map { it.contestFilter() }.distinctUntilChanged()

    internal suspend fun selectContestFilter(platform: ContestPlatform?) {
        context.dataStore.edit { prefs ->
            val selected = prefs.contestFilter()
            val updated = when {
                platform == null -> emptySet()
                platform in selected -> selected - platform
                else -> selected + platform
            }
            if (updated.isEmpty()) prefs.remove(contestPlatformFilterKey)
            else prefs[contestPlatformFilterKey] = updated.mapTo(mutableSetOf()) { it.key }
        }
    }

    val alarmsEnabled = context.dataStore.data.map { it[booleanPreferencesKey("alarms_enabled")] ?: false }
    val batteryPromptsSuppressed = context.dataStore.data.map {
        it[booleanPreferencesKey("battery_prompts_suppressed")] ?: false
    }.distinctUntilChanged()
    val batteryRequestAttempted = context.dataStore.data.map {
        it[booleanPreferencesKey("battery_request_attempted")] ?: false
    }.distinctUntilChanged()
    val reminderMinutes = context.dataStore.data.map { it.effectiveReminderMinutes() }.distinctUntilChanged()

    private fun Preferences.effectiveReminderMinutes(): List<Int> =
        this[stringPreferencesKey("platform_reminder_daily-potd_minutes")]?.let {
            platformReminderValues(it, ReminderKind.DAILY_POTD)
        } ?: ReminderSchedule.fromStoredValues(this[stringPreferencesKey("reminder_minutes")],
            this[stringPreferencesKey("reminder_hours")])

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
        saveReminderOffsets(stringPreferencesKey("platform_reminder_${kind.key}_minutes"), kind, minutes)
    }

    private val cacheGenerationKey = stringPreferencesKey("contest_cache_generation")
    internal data class ContestCache(val generation: String, val content: String?, val failed: Boolean)
    private fun contestFailureKey(platform: ContestPlatform) = booleanPreferencesKey("contest_failed_${platform.key}")
    internal fun contestCacheSnapshot(platform: ContestPlatform) = context.dataStore.data.map {
        ContestCache(it[cacheGenerationKey].orEmpty(), it[stringPreferencesKey("contest_cache_${platform.key}")],
            it[contestFailureKey(platform)] == true)
    }.distinctUntilChanged()

    // A failed fetch records the outage without overwriting the last good schedule.
    internal suspend fun setContestCache(platform: ContestPlatform, generation: String, value: String?): Boolean {
        var applied = false
        context.dataStore.edit {
            if (it[cacheGenerationKey].orEmpty() == generation) {
                if (value == null) {
                    it[contestFailureKey(platform)] = true
                } else {
                    it[stringPreferencesKey("contest_cache_${platform.key}")] = value
                    it.remove(contestFailureKey(platform))
                }
                applied = true
            }
        }
        return applied
    }

    private fun contestEnabledKey(platform: ContestPlatform) = booleanPreferencesKey(
        if (platform == ContestPlatform.LEETCODE) "platform_reminder_contests_enabled" else "contest_reminders_${platform.key}",
    )

    private fun contestMinutesKey(platform: ContestPlatform) = stringPreferencesKey(
        if (platform == ContestPlatform.LEETCODE) "platform_reminder_contests_minutes" else "contest_minutes_${platform.key}",
    )

    internal val todayContestPlatforms = context.dataStore.data.map { prefs ->
        ContestPlatform.entries.filter { platform ->
            (platform != ContestPlatform.LEETCODE || prefs.leetCodeEnabled()) &&
                prefs[contestEnabledKey(platform)] == true
        }.toSet()
    }.distinctUntilChanged()

    fun contestRemindersEnabled(platform: ContestPlatform): Flow<Boolean> =
        context.dataStore.data.map { it[contestEnabledKey(platform)] ?: false }.distinctUntilChanged()

    suspend fun setContestRemindersEnabled(platform: ContestPlatform, enabled: Boolean) {
        context.dataStore.edit { it[contestEnabledKey(platform)] = enabled }
    }

    fun contestReminderMinutes(platform: ContestPlatform): Flow<List<Int>> =
        context.dataStore.data.map {
            platformReminderValues(it[contestMinutesKey(platform)], ReminderKind.CONTESTS)
        }.distinctUntilChanged()

    suspend fun setContestReminderMinutes(platform: ContestPlatform, minutes: List<Int>) {
        saveReminderOffsets(contestMinutesKey(platform), ReminderKind.CONTESTS, minutes)
    }

    private suspend fun saveReminderOffsets(key: Preferences.Key<String>, kind: ReminderKind, minutes: List<Int>) {
        require(minutes.size <= ReminderSchedule.MAX_REMINDERS)
        require(minutes.distinct().size == minutes.size && minutes.all { it in 1..kind.maxMinutes })
        context.dataStore.edit { it[key] = minutes.sortedDescending().joinToString(",") }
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
    suspend fun setClockMode(mode: ClockMode) {
        context.dataStore.edit { prefs ->
            val value = mode.override24Hour
            if (value == null) prefs.remove(clockKey) else prefs[clockKey] = value
        }
    }
    suspend fun setAlarmsEnabled(value: Boolean) { context.dataStore.edit { it[booleanPreferencesKey("alarms_enabled")] = value } }
    suspend fun setBatteryPromptsSuppressed(value: Boolean) {
        context.dataStore.edit { it[booleanPreferencesKey("battery_prompts_suppressed")] = value }
    }
    suspend fun markBatteryRequestAttempted() {
        context.dataStore.edit { it[booleanPreferencesKey("battery_request_attempted")] = true }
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
    // --- Per-platform username ---

    fun username(platformId: String): Flow<String> =
        context.dataStore.data.map { it[stringPreferencesKey("username_$platformId")] ?: "" }

    suspend fun setUsername(platformId: String, value: String) {
        context.dataStore.edit { it[stringPreferencesKey("username_$platformId")] = value }
    }

    // --- Per-platform enabled toggle ---

    fun enabled(platformId: String): Flow<Boolean> =
        context.dataStore.data.map {
            if (platformId == "leetcode") it.leetCodeEnabled() else it[booleanPreferencesKey("enabled_$platformId")] ?: true
        }.distinctUntilChanged()

    suspend fun setEnabled(platformId: String, value: Boolean) {
        context.dataStore.edit {
            val key = if (platformId == "leetcode") "platform_choice_leetcode" else "enabled_$platformId"
            it[booleanPreferencesKey(key)] = value
        }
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
            it[historyResetKey] = true
            it[cacheGenerationKey] = UUID.randomUUID().toString()
            it[permissionSetupKey] = true
        }
    }
}
