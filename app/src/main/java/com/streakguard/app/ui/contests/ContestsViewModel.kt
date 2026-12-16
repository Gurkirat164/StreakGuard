package com.streakguard.app.ui.contests

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.contests.Contest
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal val contestFilterOrder = listOf(
    ContestPlatform.LEETCODE, ContestPlatform.CODEFORCES, ContestPlatform.ATCODER, ContestPlatform.CODECHEF,
)
internal val allContestPlatforms = contestFilterOrder.toSet()

internal class ContestsViewModel(container: AppContainer) : ViewModel() {
    private val repository = container.contestRepository
    private val settings = container.settingsStore
    private val mutableRefreshing = MutableStateFlow(false)

    private val filterSaveFailures = Channel<Unit>(Channel.CONFLATED)

    val refreshing = mutableRefreshing.asStateFlow()
    val statuses = repository.status
    // Shared so a configuration change keeps the last schedule instead of starting from an empty map.
    val schedules: StateFlow<Map<ContestPlatform, List<Contest>?>> = repository.schedules(allContestPlatforms)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val use24Hour = settings.use24HourTime
    val filters = settings.contestPlatformFilter
        .stateIn(viewModelScope, SharingStarted.Lazily, null as Set<ContestPlatform>?)

    /** One event per failed filter save, collected by the screen while it is shown. */
    val filterSaveFailed: Flow<Unit> = filterSaveFailures.receiveAsFlow()

    fun selectFilter(platform: ContestPlatform?) {
        viewModelScope.launch {
            try {
                settings.selectContestFilter(platform)
            } catch (_: IOException) {
                filterSaveFailures.trySend(Unit)
            }
        }
    }

    fun refresh(force: Boolean) {
        if (!mutableRefreshing.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                coroutineScope {
                    allContestPlatforms.forEach { platform -> launch { repository.refresh(platform, force) } }
                }
            } finally {
                mutableRefreshing.value = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ContestsViewModel(container) as T
    }
}
