package com.streakguard.app.ui.contests

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestPlatform
import java.io.IOException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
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

    val refreshing = mutableRefreshing.asStateFlow()
    val statuses = repository.status
    val schedules = repository.schedules(allContestPlatforms)
    val use24Hour = settings.use24HourTime
    val filters = settings.contestPlatformFilter
        .stateIn(viewModelScope, SharingStarted.Lazily, null as Set<ContestPlatform>?)

    fun selectFilter(platform: ContestPlatform?, onSaveFailed: () -> Unit) {
        viewModelScope.launch {
            try {
                settings.selectContestFilter(platform)
            } catch (_: IOException) {
                onSaveFailed()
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
