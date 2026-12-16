package com.streakguard.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestPlatform
import java.time.LocalDate
import com.streakguard.app.util.TimeUtils
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.snapshotFlow
import com.streakguard.app.util.runSuspendCatching

data class PlatformUiState(
    val platformId: String,
    val displayName: String,
    val username: String,
    val challengeTitle: String?,
    val challengeUrl: String?,
    /** null = unknown */
    val completed: Boolean?,
    val streak: Int?,
    val dailyStreak: Int? = null,
    val difficulty: String?,
    val questionNumber: String?,
    /** True when today's question details were never fetched. */
    val questionMissing: Boolean,
    /** True when we know the question but its solved-status is unknown. */
    val statusUnknown: Boolean,
)

/**
 * Plain ViewModel (no DI framework): takes the [AppContainer] via a simple factory.
 *
 * On launch it shows the last persisted check for today's UTC platform day -
 * no network call. If today's data is missing or stale (e.g. right after the
 * UTC-day rollover) it triggers one automatic background refresh.
 *
 * The streak count is sticky: it falls back to the most recent known value
 * across all days and is only replaced when a newer value is fetched.
 */
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    var platforms by mutableStateOf<List<PlatformUiState>>(emptyList())
        private set
    private var contestRefresh: Job? = null
    private var refreshingPlatforms = emptySet<ContestPlatform>()

    internal fun refreshTodayContests(platforms: Set<ContestPlatform>, force: Boolean = false) {
        if (contestRefresh?.isActive == true && refreshingPlatforms == platforms && !force) return
        contestRefresh?.cancel()
        refreshingPlatforms = platforms
        if (platforms.isEmpty()) return
        contestRefresh = viewModelScope.launch {
            platforms.forEach { platform ->
                launch {
                    container.contestRepository.refresh(platform, force)
                }
            }
        }
    }

    var isChecking by mutableStateOf(false)
        private set
    var lastCheckedText by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    /** True once the initial cache load finished (drives the splash screen). */
    var initialized by mutableStateOf(false)
        private set


    init {
        viewModelScope.launch {
            loadFromCache()
            initialized = true
            container.platformRegistry.platforms.forEach { platform ->
                viewModelScope.launch {
                    combine(
                        container.settingsStore.username(platform.id),
                        container.settingsStore.checkedUsername(platform.id),
                        container.database.checkLogDao().getRecent(1),
                        container.settingsStore.use24HourTime,
                        container.settingsStore.usernameAccount,
                    ) { _, _, _, _, _ -> Unit }.collect { loadFromCache() }
                }
            }
        }
    }

    /** Load the persisted check for today's UTC day; no network involved. */
    private suspend fun loadFromCache() {
        val todayUtc = TimeUtils.utcToday()
        var latestEpoch: Long? = null
        platforms = container.platformRegistry.platforms.map { platform ->
            val username = runSuspendCatching { container.settingsStore.username(platform.id).first() }
                .getOrDefault("")
            val matchesUsername = !container.settingsStore.historyResetPending.first() &&
                container.settingsStore.checkedUsername(platform.id).first() == username
            val cached = runSuspendCatching {
                container.database.checkLogDao().getForDate(platform.id, todayUtc)
            }.getOrNull().takeIf { matchesUsername }
            // Streak stays cached until a newer value arrives.
            val latest = runSuspendCatching {
                container.database.checkLogDao().getLatest(platform.id)
            }.getOrNull().takeIf { matchesUsername }
            cached?.checkedAtEpoch?.let { epoch ->
                if (latestEpoch == null || epoch > latestEpoch!!) latestEpoch = epoch
            }
            val completedDay = container.settingsStore.isCompleted(platform.id, todayUtc)
            val known = completedDay || cached?.known == true
            PlatformUiState(
                platformId = platform.id,
                displayName = platform.displayName,
                username = username,
                challengeTitle = cached?.challengeTitle,
                challengeUrl = cached?.challengeUrl,
                completed = if (completedDay) true else if (known) cached?.completed else null,
                streak = cached?.streak ?: latest?.streak,
                dailyStreak = if (matchesUsername && username.isNotBlank()) {
                    val today = LocalDate.parse(todayUtc)
                    val solvedToday = completedDay || cached?.let { it.known && it.completed } == true
                    val previous = container.database.checkLogDao().completedStreak(platform.id, today.minusDays(1).toString())
                    (previous + if (solvedToday) 1 else 0).takeIf { it > 0 || latest != null }
                } else null,
                difficulty = cached?.difficulty,
                questionNumber = cached?.questionNumber,
                questionMissing = cached?.challengeTitle.isNullOrBlank(),
                statusUnknown = !known,
            )
        }
        lastCheckedText = latestEpoch?.let {
            "Last checked " + TimeUtils.formatLocalTime(container.appContext(), it,
                container.settingsStore.use24HourTime.first())
        }
    }

    fun refreshOnOpen() {
        viewModelScope.launch {
            snapshotFlow { initialized }.first { it }
            if (!isChecking) loadFromCache()
            if (container.settingsStore.syncOnOpen.first()) checkNow()
        }
    }

    fun refreshProfileAccess() {
        viewModelScope.launch {
            if (container.settingsStore.usernameAccount.first().username.isNotBlank()) {
                container.usernameValidationScheduler.enqueue()
            }
        }
    }

    fun checkNow() {
        if (isChecking) return
        viewModelScope.launch {
            isChecking = true
            errorMessage = null
            try {
                val results = container.checkOrchestrator.runCheck(manual = true)
                // Re-read what was just persisted: single source of truth.
                loadFromCache()
                when {
                    results.isEmpty() -> {
                        val account = container.settingsStore.usernameAccount.first()
                        errorMessage = when (account.status) {
                            com.streakguard.app.domain.UsernameStatus.PENDING -> "Username saved. Waiting for LeetCode to verify it when online."
                            com.streakguard.app.domain.UsernameStatus.INVALID -> "Your LeetCode username wasn't found. Update it in Settings."
                            else -> "Add your LeetCode username to start checking."
                        }
                    }
                    results.all { it.completed == null } ->
                        errorMessage = "Couldn't reach the platform. Check your connection and username."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                errorMessage = "Check failed: ${e.message}"
            } finally {
                isChecking = false
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            HomeViewModel(container) as T
    }
}
