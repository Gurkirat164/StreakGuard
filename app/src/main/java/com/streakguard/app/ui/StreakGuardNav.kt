package com.streakguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.streakguard.app.R
import com.streakguard.app.di.AppContainer
import com.streakguard.app.schedule.ReminderKind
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
    Tab("platforms", "Platforms", R.drawable.ic_platform_layers),
    Tab("settings", "Settings", R.drawable.ic_platform_gear),
)

@Composable
fun StreakGuardNav(container: AppContainer) {
    val navController = rememberNavController()
    val platforms: PlatformsViewModel = viewModel(factory = remember(container) { PlatformsViewModel.Factory(container) })
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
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
    Scaffold(
        containerColor = AppBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (Tabs.any { it.route == currentRoute }) {
                Column(Modifier.fillMaxWidth().background(Color(0xFF080E1B))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                    HorizontalDivider(color = Color(0xFF202638))
                    Row(Modifier.fillMaxWidth().height(62.dp).selectableGroup()) {
                        Tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val tint = if (selected) Primary else Color(0xFFAB8980)
                            Column(Modifier.weight(1f).fillMaxHeight()
                                .selectable(selected = selected, role = Role.Tab, onClick = { openTab(tab.route) }),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                                Icon(painterResource(tab.icon), null, tint = tint, modifier = Modifier.size(20.dp))
                                Text(tab.label, fontFamily = JetBrainsMonoFontFamily, color = tint,
                                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController = navController, startDestination = "today",
            modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable("today") {
                HomeScreen(container = container, onOpenPlatforms = { openTab("platforms") }, onOpenPermissions = {
                    openTab("settings")
                    navController.currentBackStackEntry?.savedStateHandle?.set("review_permissions", true)
                })
            }
            composable("platforms") { PlatformsScreen(platforms, ::openReminder) }
            composable("settings") { entry ->
                val reviewPermissions by entry.savedStateHandle
                    .getStateFlow("review_permissions", false).collectAsState()
                SettingsScreen(container = container, reviewPermissions = reviewPermissions,
                    onPermissionsShown = { entry.savedStateHandle["review_permissions"] = false },
                    onEditReminderSchedule = { openReminder(ReminderKind.DAILY_POTD) })
            }
            composable("reminders/{kind}") { entry ->
                val kind = ReminderKind.entries.firstOrNull { it.key == entry.arguments?.getString("kind") }
                if (kind != null) ReminderSettingsScreen(platforms, kind) { navController.popBackStack() }
            }
        }
    }
}
