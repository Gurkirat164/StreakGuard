package com.streakguard.app.ui.platforms

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PlatformsViewModel(private val container: AppContainer) : ViewModel() {
    private val store = container.settingsStore
    private val edits = Mutex()
    val saving = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    val enabled = store.enabled("leetcode")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as Boolean?)
    val reminderSwitches = combine(ReminderKind.entries.map(store::platformRemindersEnabled)) { values ->
        ReminderKind.entries.zip(values.toList()).toMap()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun minutes(kind: ReminderKind, platform: ContestPlatform = ContestPlatform.LEETCODE) =
        if (kind == ReminderKind.CONTESTS) store.contestReminderMinutes(platform) else store.platformReminderMinutes(kind)

    fun contestRemindersEnabled(platform: ContestPlatform) = store.contestRemindersEnabled(platform)

    fun setContestRemindersEnabled(platform: ContestPlatform, value: Boolean) = update {
        store.setContestRemindersEnabled(platform, value)
        container.platformReminderScheduler.refresh()
        if (!value) container.notificationHelper.cancelPlatformReminder(ReminderKind.CONTESTS, platform)
    }

    fun setPlatformEnabled(value: Boolean) = update {
        container.checkOrchestrator.updateReminderSettings { store.setEnabled("leetcode", value) }
        container.alarmScheduler.rescheduleFromSettings("platform_changed")
        container.syncScheduler.schedule(store.syncInterval.first())
        container.platformReminderScheduler.refresh()
        if (!value) {
            container.challengeAlarm.stop()
            container.notificationHelper.cancelReminders("leetcode")
            container.notificationHelper.cancelPlatformReminder(ReminderKind.CONTESTS)
            container.notificationHelper.cancelPlatformReminder(ReminderKind.ACTIVITY)
        }
    }

    fun setReminderEnabled(kind: ReminderKind, value: Boolean) = update {
        if (kind == ReminderKind.DAILY_POTD) {
            container.setDailyRemindersEnabled(value)
        } else {
            container.checkOrchestrator.updateReminderSettings { store.setPlatformRemindersEnabled(kind, value) }
            container.platformReminderScheduler.refresh()
            if (!value) container.notificationHelper.cancelPlatformReminder(kind)
        }
    }

    fun save(kind: ReminderKind, minutes: List<Int>, platform: ContestPlatform, onSaved: () -> Unit) = update {
        if (kind == ReminderKind.CONTESTS) store.setContestReminderMinutes(platform, minutes)
        else container.checkOrchestrator.updateReminderSettings { store.setPlatformReminderMinutes(kind, minutes) }
        if (kind == ReminderKind.DAILY_POTD) {
            container.alarmScheduler.rescheduleFromSettings("platform_reminder_times_saved")
        } else {
            container.platformReminderScheduler.refresh()
        }
        onSaved()
    }

    fun dismissError() { error.value = null }

    private fun update(change: suspend () -> Unit) {
        viewModelScope.launch {
            edits.withLock {
                saving.value = true
                error.value = null
                try {
                    change()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error.value = "Couldn't save your reminder settings. Please try again."
                } finally {
                    saving.value = false
                }
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = PlatformsViewModel(container) as T
    }
}
