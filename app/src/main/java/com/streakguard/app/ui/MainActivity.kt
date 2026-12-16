package com.streakguard.app.ui

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streakguard.app.StreakGuardApp
import com.streakguard.app.di.AppContainer
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.home.HomeViewModel
import com.streakguard.app.ui.permissions.StartupPermissions
import com.streakguard.app.ui.splash.StaticSplashScreen
import com.streakguard.app.ui.theme.StreakGuardTheme
import com.streakguard.app.widget.ContestWidgetProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModelProvider
import com.streakguard.app.util.runSuspendCatching

class MainActivity : ComponentActivity() {
    private var openContestsFromWidget by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        openContestsFromWidget = savedInstanceState?.getBoolean(STATE_OPEN_CONTESTS)
            ?: (intent.action == ContestWidgetProvider.ACTION_OPEN_CONTESTS)
        splashScreen.setOnExitAnimationListener { splash ->
            ObjectAnimator.ofFloat(splash.view, View.ALPHA, 0f).apply {
                duration = ControlMotionMillis.toLong()
                doOnEnd { splash.remove() }
                start()
            }
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val container: AppContainer = (application as StreakGuardApp).container

        // Keep the silent midnight refresh armed (cheap, idempotent).
        lifecycleScope.launch {
            runSuspendCatching { container.checkOrchestrator.recoverInterruptedHistoryReset() }
            runSuspendCatching { container.alarmScheduler.scheduleMidnightRefresh() }
            runSuspendCatching { container.platformReminderScheduler.refresh() }
            runSuspendCatching { container.alarmScheduler.rescheduleFromSettings("app_open") }
            runSuspendCatching { container.challengeAlarm.restore() }
            runSuspendCatching { container.syncScheduler.schedule(container.settingsStore.syncInterval.first()) }
            if (container.settingsStore.usernameAccount.first().status == com.streakguard.app.domain.UsernameStatus.PENDING) {
                container.usernameValidationScheduler.enqueue()
            }
        }

        setContent {
            StreakGuardTheme {
                // Activity-scoped: the same instance HomeScreen uses.
                val vm: HomeViewModel =
                    viewModel(factory = remember { HomeViewModel.Factory(container) })

                var splashDone by remember { mutableStateOf(false) }
                splashScreen.setKeepOnScreenCondition { !splashDone }

                var permissionsNeeded by remember { mutableStateOf<Boolean?>(null) }
                LaunchedEffect(Unit) {
                    permissionsNeeded =
                        !runSuspendCatching { container.settingsStore.permissionSetupComplete.first() }
                            .getOrDefault(true)
                }

                if (!splashDone) {
                    StaticSplashScreen(
                        isReady = vm.initialized,
                        onDone = { splashDone = true },
                    )
                } else {
                    com.streakguard.app.ui.battery.BatteryReliabilityHost(
                        store = container.settingsStore, ready = permissionsNeeded == false,
                    ) {
                        StreakGuardNav(container, openContestsFromWidget) { openContestsFromWidget = false }
                        if (permissionsNeeded == true) {
                            StartupPermissions(
                                container = container,
                                onDone = { permissionsNeeded = false },
                            )
                        }
                    }
                }
            }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ContestWidgetProvider.ACTION_OPEN_CONTESTS) openContestsFromWidget = true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_OPEN_CONTESTS, openContestsFromWidget)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        val container = (application as StreakGuardApp).container
        com.streakguard.app.diagnostics.Diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.APP_OPENED)
        container.diagnostics.log(com.streakguard.app.diagnostics.DiagnosticEvent.PERMISSIONS_SNAPSHOT, container.diagnostics.permissionFields())
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            container.diagnostics.captureRecoveryEvidence("app_open")
        }
        ViewModelProvider(this, HomeViewModel.Factory(container))[HomeViewModel::class.java].refreshOnOpen()
    }

    override fun onStop() {
        super.onStop()
        val diagnostics = (application as StreakGuardApp).container.diagnostics
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runSuspendCatching {
                diagnostics.critical(com.streakguard.app.diagnostics.DiagnosticEvent.RUNTIME_SNAPSHOT,
                    diagnostics.permissionFields() + mapOf("reason" to "app_background"))
            }.onFailure { com.streakguard.app.diagnostics.Diagnostics.failure("background_snapshot", it) }
        }
    }

    companion object {
        private const val STATE_OPEN_CONTESTS = "open_contests_from_widget"
    }
}
