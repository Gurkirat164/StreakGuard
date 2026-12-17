package com.streakguard.app.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.streakguard.app.R
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestFeedStatus
import com.streakguard.app.platform.contests.contestsStartingOn
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.contests.rememberContestClock
import com.streakguard.app.ui.contests.rememberOpenContest
import java.time.ZoneId
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.components.PlatformCard
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.components.statusContentMotion
import com.streakguard.app.ui.settings.LeetCodeUsernameDialog
import com.streakguard.app.ui.settings.SettingsViewModel
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.DangerLight
import com.streakguard.app.ui.theme.TextMuted
import com.streakguard.app.ui.theme.Tertiary
import com.streakguard.app.ui.theme.TextPrimary
import com.streakguard.app.platform.leetcode.ProfileAccess
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext

internal enum class HomeWarning { PERMISSIONS, USERNAME, PRIVACY }

internal fun homeWarning(notificationsGranted: Boolean, exactAlarmsGranted: Boolean, username: String?,
    profileAccess: ProfileAccess = ProfileAccess.UNAVAILABLE): HomeWarning? = when {
    !notificationsGranted || !exactAlarmsGranted -> HomeWarning.PERMISSIONS
    username != null && username.isBlank() -> HomeWarning.USERNAME
    !username.isNullOrBlank() && profileAccess in setOf(ProfileAccess.RESTRICTED, ProfileAccess.NO_SUBMISSIONS) -> HomeWarning.PRIVACY
    else -> null
}

@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenPlatforms: () -> Unit,
    onOpenContests: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    LaunchedEffect(Unit) {
        com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.SCREEN_OPENED, "screen" to "today")
    }
    // Activity-scoped so refresh-on-open and this page use the same state.
    val activity = LocalActivity.current as ComponentActivity
    val vm: HomeViewModel = viewModel(
        viewModelStoreOwner = activity,
        factory = remember(container) { HomeViewModel.Factory(container) },
    )
    val settings = container.settingsStore
    val leetCodeEnabled by remember(settings) { settings.enabled("leetcode") }.collectAsStateWithLifecycle(initialValue = null)
    val contestPlatforms by remember(settings) { settings.todayContestPlatforms }.collectAsStateWithLifecycle(initialValue = null)
    val use24Hour by settings.use24HourTime.collectAsStateWithLifecycle(
        initialValue = android.text.format.DateFormat.is24HourFormat(container.appContext()))
    val enabled = contestPlatforms.orEmpty()
    val repository = container.contestRepository
    val schedules by remember(repository, enabled) { repository.schedules(enabled) }.collectAsStateWithLifecycle(initialValue = emptyMap())
    val statuses by repository.status.collectAsStateWithLifecycle()
    val now by rememberContestClock()
    val zone = ZoneId.systemDefault()
    val day = now.atZone(zone).toLocalDate()
    val contests = remember(schedules, enabled, day, zone) {
        contestsStartingOn(schedules, enabled, day, zone)
    }
    val openContest = rememberOpenContest()
    LaunchedEffect(enabled, day) { vm.refreshTodayContests(enabled) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshTodayContests(enabled) }

    if (leetCodeEnabled == null || contestPlatforms == null) {
        Box(Modifier.fillMaxSize().background(AppBackground))
        return
    }
    if (leetCodeEnabled == false && enabled.isEmpty()) {
        EmptyTodayScreen(onOpenPlatforms)
        return
    }

    Column(
        Modifier.fillMaxSize().background(AppBackground).padding(horizontal = 12.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(16.dp))
        AppHeader(Modifier.padding(horizontal = 4.dp), showDate = true, compact = true)
        Spacer(Modifier.height(16.dp))
        if (leetCodeEnabled == true) {
            LeetCodeTodayContent(container, vm, activity, onOpenPermissions) {
                vm.refreshTodayContests(enabled, force = true)
            }
        }

        AnimatedVisibility(
            visible = enabled.isNotEmpty(),
            enter = expandVertically(tween(ControlMotionMillis)) + fadeIn(tween(ControlMotionMillis)),
            exit = shrinkVertically(tween(ControlMotionMillis)) + fadeOut(tween(ControlMotionMillis)),
        ) {
            Column {
                val message = when {
                    enabled.any { statuses[it] == ContestFeedStatus.UNAVAILABLE } -> stringResource(R.string.contest_feed_unavailable)
                    contests.isNotEmpty() -> null
                    enabled.any { schedules[it] == null } -> stringResource(R.string.contest_loading)
                    else -> stringResource(R.string.contest_none_today)
                }
                TodayContestsCard(contests, message, use24Hour, zone, onOpenContests, openContest)
                Spacer(Modifier.height(10.dp))
            }
        }

        if (leetCodeEnabled == true) {
            AnimatedContent(vm.lastCheckedText, Modifier.align(Alignment.CenterHorizontally),
                transitionSpec = { statusContentMotion() }, label = "Last checked") { checkedText ->
                checkedText?.let { Text(it, color = TextMuted, fontSize = 11.sp) }
            }
            AnimatedContent(vm.errorMessage, transitionSpec = { statusContentMotion() }, label = "Today error") { error ->
                error?.let { Text(it, color = DangerLight, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LeetCodeTodayContent(
    container: AppContainer,
    vm: HomeViewModel,
    activity: ComponentActivity,
    onOpenPermissions: () -> Unit,
    onRefreshContests: () -> Unit,
) {
    val activityEnabled by remember(container) {
        container.settingsStore.platformRemindersEnabled(ReminderKind.ACTIVITY)
    }.collectAsStateWithLifecycle(initialValue = false)
    var notificationsGranted by remember { mutableStateOf(container.notificationHelper.notificationsEnabled()) }
    var exactAlarmsGranted by remember { mutableStateOf(container.alarmScheduler.isExactAlarmAllowed()) }
    fun refreshPermissions() {
        notificationsGranted = container.notificationHelper.notificationsEnabled()
        exactAlarmsGranted = container.alarmScheduler.isExactAlarmAllowed()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshPermissions()
        vm.refreshProfileAccess()
    }
    val permissionSetupComplete by container.settingsStore.permissionSetupComplete.collectAsStateWithLifecycle(initialValue = false)
    LaunchedEffect(permissionSetupComplete) { refreshPermissions() }
    val username by remember(container) { container.settingsStore.username("leetcode") }.collectAsStateWithLifecycle(initialValue = null)
    val profileAccess by container.settingsStore.leetCodeProfileAccess.collectAsStateWithLifecycle(initialValue = ProfileAccess.UNAVAILABLE)
    val context = LocalContext.current
    var editUsername by rememberSaveable { mutableStateOf(false) }
    if (editUsername) {
        val settings: SettingsViewModel = viewModel(
            viewModelStoreOwner = activity,
            factory = remember { SettingsViewModel.Factory(container) },
        )
        LeetCodeUsernameDialog(
            username = username.orEmpty(), enabled = settings.initialized && !settings.isClearing,
            saving = settings.isSavingUsername, error = settings.usernameSaveError, onEdit = settings::clearUsernameError,
            onSave = { settings.changeUsername(it) { editUsername = false } },
            onDismiss = { editUsername = false; settings.clearUsernameError() },
        )
    }

    val warning = homeWarning(notificationsGranted, exactAlarmsGranted, username, profileAccess)
    AnimatedContent(
        targetState = Triple(warning, notificationsGranted, exactAlarmsGranted),
        contentKey = { it.first },
        transitionSpec = { statusContentMotion() },
        label = "Today setup warning",
    ) { (visibleWarning, notifications, exactAlarms) ->
        if (visibleWarning != null) {
            Column {
                when (visibleWarning) {
                    HomeWarning.PERMISSIONS ->
                        ReminderPermissionWarning(notifications, exactAlarms) {
                            if (warning == visibleWarning) onOpenPermissions()
                        }
                    HomeWarning.USERNAME -> SetupWarning(
                        title = "LeetCode username needed",
                        message = "Add your public LeetCode username to track your streak and receive daily reminders.",
                        actionLabel = "Add username", icon = R.drawable.ic_settings_account_circle,
                        onAction = { if (warning == visibleWarning) editUsername = true },
                    )
                    HomeWarning.PRIVACY -> SetupWarning(
                        title = "LeetCode submission history unavailable",
                        message = if (profileAccess == ProfileAccess.NO_SUBMISSIONS)
                            "No public accepted submissions are visible. Review your LeetCode privacy settings. If your account is new, make your first accepted submission."
                        else "Your public submission history couldn't be read. Review your LeetCode privacy settings, then return to StreakGuard to retry.",
                        actionLabel = "Open LeetCode privacy", icon = R.drawable.ic_settings_account_circle,
                        onAction = { if (warning == visibleWarning) openLeetCodePrivacy(context) },
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    val platforms = vm.platforms
    AnimatedVisibility(visible = platforms.isEmpty()) {
        Text("Loading.", color = TextMuted, modifier = Modifier.padding(vertical = 24.dp))
    }
    platforms.forEach { platform ->
        key(platform.platformId) {
            PlatformCard(
                platform = platform,
                isChecking = vm.isChecking,
                onRefresh = {
                    vm.checkNow()
                    onRefreshContests()
                },
            )
            Spacer(Modifier.height(12.dp))
            AnimatedVisibility(visible = activityEnabled) {
                Column {
                    TodayStreaksCard(platform.dailyStreak, platform.streak)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

private fun openLeetCodePrivacy(context: android.content.Context) {
    val uri = "https://leetcode.com/profile/privacy/".toUri()
    fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) { false }
      catch (_: SecurityException) { false }

    val appLink = Intent(Intent.ACTION_VIEW, uri).setPackage("com.leetcode.android")
    if (appLink.resolveActivity(context.packageManager) != null && launch(appLink)) return
    // Older app versions may not support privacy links; preserve the destination on web.
    if (!launch(Intent(Intent.ACTION_VIEW, uri))) {
        Toast.makeText(context, "No app available to open LeetCode privacy settings.", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun ReminderPermissionWarning(
    notificationsGranted: Boolean,
    exactAlarmsGranted: Boolean,
    onOpenPermissions: () -> Unit,
) {
    val message = when {
        !notificationsGranted && !exactAlarmsGranted ->
            "Enable notifications and exact-alarm access so StreakGuard can show reminders on time."
        !notificationsGranted -> "Notifications are off. Enable them to receive your streak reminders."
        else -> "Exact-alarm access is off. Enable it to help reminders arrive on time."
    }
    SetupWarning("Reminder permissions needed", message, "Review permissions",
        R.drawable.ic_settings_notification_important, onOpenPermissions)
}

@Composable
private fun SetupWarning(title: String, message: String, actionLabel: String, icon: Int, onAction: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    Surface(modifier = Modifier.fillMaxWidth(), color = Color(0xFF292215), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(icon), contentDescription = null,
                    tint = Tertiary, modifier = Modifier.size(22.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text(message, color = Color(0xFFE6CFA7), fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
            TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End).pressScale(interactions),
                interactionSource = interactions) {
                Text(actionLabel, color = Tertiary)
            }
        }
    }
}
