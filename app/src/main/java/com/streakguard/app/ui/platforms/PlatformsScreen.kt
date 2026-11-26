package com.streakguard.app.ui.platforms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.DangerLight
import com.streakguard.app.ui.theme.Primary
import com.streakguard.app.ui.theme.TextPrimary

internal val PlatformSurface = Color(0xFF131A29)
internal val PlatformOutline = Color(0xFF29354B)
internal val PlatformMuted = Color(0xFFA1AEC2)
internal val PlatformAccent = Color(0xFFFF713F)

internal val ReminderKind.icon: Int
    get() = when (this) {
        ReminderKind.CONTESTS -> R.drawable.ic_platform_contest
        ReminderKind.DAILY_POTD -> R.drawable.ic_platform_daily
        ReminderKind.ACTIVITY -> R.drawable.ic_platform_activity
    }

@Composable
internal fun PlatformsScreen(vm: PlatformsViewModel, openReminder: (ReminderKind) -> Unit) {
    val enabled by vm.enabled.collectAsState()
    val reminderSwitches by vm.reminderSwitches.collectAsState()
    val saving by vm.saving.collectAsState()
    val error by vm.error.collectAsState()
    val shape = RoundedCornerShape(18.dp)

    Column(
        Modifier.fillMaxSize().background(AppBackground).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        AppHeader(Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp), showDate = true)
        Text("Platforms", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 18.dp, bottom = 16.dp))
        Column(Modifier.fillMaxWidth().background(PlatformSurface, shape).border(1.dp, PlatformOutline, shape)
            .padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 80.dp), verticalAlignment = Alignment.CenterVertically) {
                PlatformIconTile(R.drawable.ic_platform_brand, if (enabled == false) PlatformMuted else PlatformAccent)
                Text("LeetCode", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(start = 12.dp))
                PlatformSwitch("LeetCode", enabled == true, enabled != null && !saving, 50.dp, 26.dp,
                    vm::setPlatformEnabled)
            }
            HorizontalDivider(color = PlatformOutline)
            ReminderKind.entries.forEach { kind ->
                val controlsEnabled = enabled == true && !saving
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(kind.icon), null, tint = if (enabled == true) PlatformAccent else PlatformMuted,
                        modifier = Modifier.size(22.dp))
                    Text(kind.title, color = if (enabled == true) TextPrimary else PlatformMuted,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(start = 10.dp))
                    IconButton(onClick = { openReminder(kind) }, enabled = controlsEnabled,
                        modifier = Modifier.size(48.dp)) {
                        Icon(painterResource(R.drawable.ic_platform_gear), kind.title + " settings",
                            tint = if (controlsEnabled) PlatformMuted else PlatformMuted.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp))
                    }
                    PlatformSwitch(kind.title, enabled == true && reminderSwitches[kind] == true,
                        controlsEnabled && kind in reminderSwitches, 42.dp, 23.dp) {
                        vm.setReminderEnabled(kind, it)
                    }
                }
            }
            if (enabled == false) {
                Text("Turn on LeetCode to manage reminders.", color = PlatformMuted, fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 16.dp, top = 2.dp))
            }
        }
        error?.let { Text(it, color = DangerLight, modifier = Modifier.padding(top = 12.dp)) }
    }
}

@Composable
internal fun PlatformIconTile(icon: Int, tint: Color = PlatformAccent, size: Dp = 44.dp) {
    Box(Modifier.size(size).background(tint.copy(alpha = 0.12f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun PlatformSwitch(label: String, checked: Boolean, enabled: Boolean, width: Dp, height: Dp,
    onCheckedChange: (Boolean) -> Unit) {
    val track = when {
        !enabled -> Color(0xFF263044)
        checked -> Primary
        else -> Color(0xFF3A455A)
    }
    Box(Modifier.size(width.coerceAtLeast(48.dp), 48.dp)
        .semantics { contentDescription = label }
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(width, height).background(track, CircleShape).padding(3.dp)) {
            Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .size(height - 6.dp).background(if (enabled) Color.White else PlatformMuted, CircleShape))
        }
    }
}
