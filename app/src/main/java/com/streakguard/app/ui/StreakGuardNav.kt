package com.streakguard.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.streakguard.app.R
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.components.ScreenMotionMillis
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.contests.ContestsScreen
import com.streakguard.app.ui.home.HomeScreen
import com.streakguard.app.ui.platforms.PlatformsScreen
import com.streakguard.app.ui.platforms.PlatformsViewModel
import com.streakguard.app.ui.platforms.ReminderSettingsScreen
import com.streakguard.app.ui.settings.SettingsScreen
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.Primary
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily

private data class Tab(val route: String, val label: String, val icon: Int)

private val Tabs = listOf(
    Tab("today", "Today", R.drawable.ic_flame),
    Tab("contests", "Contests", R.drawable.ic_platform_contest),
    Tab("platforms", "Platforms", R.drawable.ic_platform_layers),
    Tab("settings", "Settings", R.drawable.ic_platform_gear),
)

private fun screenOrder(route: String?): Int = Tabs.indexOfFirst { it.route == route }
    .takeIf { it >= 0 } ?: Tabs.size

@Composable
fun StreakGuardNav(container: AppContainer, openContestsFromWidget: Boolean, onWidgetRouteOpened: () -> Unit) {
    val navController = rememberNavController()
    val platforms: PlatformsViewModel = viewModel(factory = remember(container) { PlatformsViewModel.Factory(container) })
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val tabsVisible = Tabs.any { it.route == currentRoute }
    val forwardDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    fun direction(from: String?, to: String?): Int =
        if (screenOrder(to) >= screenOrder(from)) forwardDirection else -forwardDirection
    fun openTab(route: String) {
        if (navController.currentDestination?.route == route) return
        if (route == "today") {
            navController.popBackStack("today", inclusive = false, saveState = true)
        } else {
            navController.navigate(route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    fun openReminder(kind: ReminderKind) {
        platforms.dismissError()
        navController.navigate("reminders/" + kind.key) { launchSingleTop = true }
    }
    LaunchedEffect(openContestsFromWidget) {
        if (openContestsFromWidget) {
            openTab("contests")
            onWidgetRouteOpened()
        }
    }
    Scaffold(
        containerColor = AppBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            AnimatedVisibility(
                visible = tabsVisible,
                enter = expandVertically(tween(ScreenMotionMillis), expandFrom = Alignment.Bottom) +
                    fadeIn(tween(ControlMotionMillis)),
                exit = shrinkVertically(tween(ScreenMotionMillis), shrinkTowards = Alignment.Bottom) +
                    fadeOut(tween(ControlMotionMillis)),
            ) {
                Column(Modifier.fillMaxWidth().background(Color(0xFF080E1B))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                    HorizontalDivider(color = Color(0xFF202638))
                    Row(Modifier.fillMaxWidth().height(62.dp).selectableGroup()) {
                        Tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val interactions = remember { MutableInteractionSource() }
                            val tint by animateColorAsState(
                                if (selected) Primary else Color(0xFFAB8980), tween(ControlMotionMillis),
                                label = "Tab color",
                            )
                            val scale = animateFloatAsState(
                                if (selected) 1.08f else 1f, tween(ControlMotionMillis), label = "Tab icon",
                            )
                            Column(Modifier.weight(1f).fillMaxHeight()
                                .selectable(
                                    selected = selected, enabled = tabsVisible, role = Role.Tab,
                                    interactionSource = interactions, indication = ripple(),
                                    onClick = { openTab(tab.route) },
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                                Icon(painterResource(tab.icon), null, tint = tint, modifier = Modifier.size(20.dp)
                                    .pressScale(interactions, pressedScale = 0.90f)
                                    .graphicsLayer { scaleX = scale.value; scaleY = scale.value })
                                Text(tab.label, fontFamily = JetBrainsMonoFontFamily, color = tint,
                                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "today",
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            enterTransition = {
                val sign = direction(initialState.destination.route, targetState.destination.route)
                slideInHorizontally(tween(ScreenMotionMillis)) { sign * it / 5 } +
                    fadeIn(tween(ScreenMotionMillis))
            },
            exitTransition = {
                val sign = direction(initialState.destination.route, targetState.destination.route)
                slideOutHorizontally(tween(ScreenMotionMillis)) { -sign * it / 5 } +
                    fadeOut(tween(ControlMotionMillis))
            },
        ) {
            composable("today") {
                HomeScreen(
                    container = container,
                    onOpenPlatforms = { openTab("platforms") },
                    onOpenContests = { openTab("contests") },
                    onOpenPermissions = {
                        openTab("settings")
                        navController.currentBackStackEntry?.savedStateHandle?.set("review_permissions", true)
                    },
                )
            }
            composable("contests") { ContestsScreen(container) }
            composable("platforms") {
                PlatformsScreen(platforms, ::openReminder) { platform ->
                    platforms.dismissError()
                    navController.navigate("contest-reminders/${platform.key}") { launchSingleTop = true }
                }
            }
            composable("settings") { entry ->
                val reviewPermissions by entry.savedStateHandle
                    .getStateFlow("review_permissions", false).collectAsState()
                SettingsScreen(container = container, reviewPermissions = reviewPermissions,
                    onPermissionsShown = { entry.savedStateHandle["review_permissions"] = false },
                    onEditReminderSchedule = { openReminder(ReminderKind.DAILY_POTD) })
            }
            composable("contest-reminders/{platform}") { entry ->
                val platform = ContestPlatform.entries.firstOrNull { it.key == entry.arguments?.getString("platform") }
                if (platform != null) {
                    ReminderSettingsScreen(platforms, ReminderKind.CONTESTS, platform) { if (navController.currentBackStackEntry == entry) navController.popBackStack() }
                }
            }
            composable("reminders/{kind}") { entry ->
                val kind = ReminderKind.entries.firstOrNull { it.key == entry.arguments?.getString("kind") }
                if (kind != null) ReminderSettingsScreen(platforms, kind) { if (navController.currentBackStackEntry == entry) navController.popBackStack() }
            }
        }
    }
}
