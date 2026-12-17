package com.streakguard.app.ui.settings

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.streakguard.app.di.AppContainer
import com.streakguard.app.schedule.ReminderSchedule
import com.streakguard.app.widget.ContestWidgetProvider
import com.streakguard.app.util.ClockMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    var username by mutableStateOf("")
        private set
    var profileVerified by mutableStateOf(false)
        private set
    var usernameStatus by mutableStateOf(com.streakguard.app.domain.UsernameStatus.VALID)
        private set
    var isSavingUsername by mutableStateOf(false)
        private set
    var usernameSaveError by mutableStateOf<String?>(null)
        private set
    var remindersEnabled by mutableStateOf(true)
        private set
    var hapticsEnabled by mutableStateOf(true)
        private set
    var syncOnOpen by mutableStateOf(true)
        private set
    var syncInterval by mutableIntStateOf(15)
        private set
    var reminderMinutes by mutableStateOf(ReminderSchedule.defaultMinutes)
        private set
    var clockMode by mutableStateOf(ClockMode.SYSTEM)
        private set
    var alarmsEnabled by mutableStateOf(false)
        private set
    var displayTimezone by mutableStateOf("UTC")
        private set
    var isClearing by mutableStateOf(false)
        private set
    var initialized by mutableStateOf(false)
        private set
    var isTesting by mutableStateOf(false)
        private set
    var connectionLatency by mutableStateOf<Long?>(null)
        private set
    var connectionOk by mutableStateOf<Boolean?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private val edits = Mutex()
    val zone: ZoneId get() = if (displayTimezone == "DEVICE") ZoneId.systemDefault()
        else runCatching { ZoneId.of(displayTimezone) }.getOrDefault(ZoneId.of("UTC"))

    init {
        viewModelScope.launch {
            combine(container.settingsStore.usernameAccount, container.settingsStore.verifiedUsername("leetcode")) { account, verified ->
                account to verified
            }.collect { (account, verified) ->
                username = account.username
                usernameStatus = account.status
                profileVerified = username.isNotBlank() && verified == username
            }
        }
        viewModelScope.launch {
            container.settingsStore.dailyReminderConfig.collect { config ->
                remindersEnabled = config.remindersEnabled
                reminderMinutes = config.offsets
            }
        }
        viewModelScope.launch {
            try {
                loadSettings()
            } catch (_: Exception) { message = "Couldn't load settings. Please reopen this screen." }
            finally { initialized = true }
        }
    }
    private suspend fun loadSettings() {
        val store = container.settingsStore
        username = store.username("leetcode").first()
        profileVerified = username.isNotBlank() && store.verifiedUsername("leetcode").first() == username
        hapticsEnabled = store.hapticsEnabled.first()
        syncOnOpen = store.syncOnOpen.first()
        syncInterval = store.syncInterval.first()
        clockMode = store.clockMode.first()
        alarmsEnabled = store.alarmsEnabled.first()
        displayTimezone = store.displayTimezone.first()
    }
    private fun edit(action: suspend () -> Unit) {
        if (!initialized || isClearing) return
        viewModelScope.launch {
            edits.withLock {
                try { action(); message = null
                    com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.SETTINGS_CHANGED)
                }
                catch (_: Exception) { message = "Couldn't save the change. Please try again." }
            }
        }
    }
    fun clearUsernameError() { usernameSaveError = null }

    fun changeUsername(value: String, onSaved: () -> Unit) {
        if (!initialized || isClearing || isSavingUsername || isTesting) return
        val handle = value.trim().removePrefix("@")
        if (handle.isBlank() || handle.any { it.isWhitespace() }) {
            usernameSaveError = "Enter a public LeetCode username without spaces."; return
        }
        isSavingUsername = true
        usernameSaveError = null
        viewModelScope.launch {
            try {
                edits.withLock {
                    when (container.usernameManager.save(handle)) {
                        com.streakguard.app.domain.UsernameSaveResult.INVALID -> {
                            usernameSaveError = "That public LeetCode profile wasn't found. Check your username."
                        }
                        else -> {
                            connectionOk = null; connectionLatency = null
                            message = null
                            container.alarmScheduler.rescheduleFromSettings("username_changed")
                            container.syncScheduler.schedule(syncInterval)
                            container.platformReminderScheduler.refresh()
                            onSaved()
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                usernameSaveError = "Couldn't save your username. Please try again."
            } finally {
                isSavingUsername = false
            }
        }
    }
    fun setReminders(value: Boolean) = edit {
        container.setDailyRemindersEnabled(value)
    }
    fun setHaptics(value: Boolean) = edit {
        container.settingsStore.setHapticsEnabled(value); hapticsEnabled = value
    }
    fun setTimeFormat(value: ClockMode) = edit {
        container.settingsStore.setClockMode(value)
        clockMode = value
        ContestWidgetProvider.refreshDisplay(container.appContext())
    }
    fun setAlarms(value: Boolean) = edit {
        if (value && !com.streakguard.app.notify.AlarmFeature.ENABLED) return@edit
        container.settingsStore.setAlarmsEnabled(value); alarmsEnabled = value
        if (!value) container.challengeAlarm.stop()
    }
    fun onSyncOnOpenChange(value: Boolean) = edit {
        container.settingsStore.setSyncOnOpen(value); syncOnOpen = value
    }
    fun setInterval(value: Int) = edit {
        container.settingsStore.setSyncInterval(value); syncInterval = value
        container.syncScheduler.schedule(value)
    }
    fun setTimezone(value: String) = edit {
        container.settingsStore.setDisplayTimezone(value); displayTimezone = value
    }
    fun clearData() {
        if (!initialized || isClearing || isTesting || isSavingUsername) return
        isClearing = true
        viewModelScope.launch {
            try {
                edits.withLock {
                    val workManager = androidx.work.WorkManager.getInstance(container.appContext())
                    workManager.cancelAllWorkByTag("countdown_reminder")
                    workManager.cancelUniqueWork("challenge_status_sync")
                    container.usernameValidationScheduler.cancel()
                    container.alarmScheduler.cancel()
                    container.checkOrchestrator.clearUserData()
                    ContestWidgetProvider.refreshDisplay(container.appContext())
                    container.platformReminderScheduler.refresh()
                    container.diagnostics.clear()
                    loadSettings()
                    connectionOk = null
                    connectionLatency = null
                    container.syncScheduler.schedule(syncInterval)
                    message = "Local data cleared."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                message = "Couldn't clear local data. Please try again."
            } finally {
                isClearing = false
            }
        }
    }
    fun testConnection() {
        if (isTesting || isClearing || isSavingUsername || username.isBlank()) return
        val handle = username
        isTesting = true
        viewModelScope.launch {
            try {
                val started = SystemClock.elapsedRealtime()
                val account = container.settingsStore.usernameAccount.first()
                if (account.username != handle) return@launch
                val exists = container.leetCodeApi.profileExists(handle)
                if (container.settingsStore.usernameAccount.first() != account) return@launch
                connectionLatency = SystemClock.elapsedRealtime() - started
                connectionOk = exists == true
                message = when (exists) {
                    true -> null
                    false -> "That public LeetCode profile wasn't found. Check your username."
                    null -> "Couldn't reach LeetCode. Check your connection and try again."
                }
            } catch (_: Exception) { connectionOk = false; message = "Connection test failed. Please try again." }
            finally { isTesting = false }
        }
    }
    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(container) as T
    }
}
