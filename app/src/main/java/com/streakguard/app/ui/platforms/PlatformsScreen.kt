package com.streakguard.app.ui.platforms

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.components.statusContentMotion
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.DangerLight
import com.streakguard.app.ui.theme.Primary
import com.streakguard.app.ui.theme.TextPrimary

internal val PlatformSurface = Color(0xFF131A29)
internal val PlatformOutline = Color(0xFF29354B)
internal val PlatformMuted = Color(0xFFA1AEC2)
internal val PlatformAccent = Color(0xFFFF713F)
internal val PlatformBrandTint = Color(0xFFFFA68C)

internal val ContestPlatform.icon: Int
    get() = when (this) {
        ContestPlatform.LEETCODE -> R.drawable.ic_platform_brand
        ContestPlatform.ATCODER -> R.drawable.ic_platform_atcoder
        ContestPlatform.CODEFORCES -> R.drawable.ic_platform_codeforces
        ContestPlatform.CODECHEF -> R.drawable.ic_platform_codechef
    }

internal val ReminderKind.icon: Int
    get() = when (this) {
        ReminderKind.CONTESTS -> R.drawable.ic_platform_contest
        ReminderKind.DAILY_POTD -> R.drawable.ic_platform_daily
        ReminderKind.ACTIVITY -> R.drawable.ic_platform_activity
    }

@Composable
internal fun PlatformsScreen(
    vm: PlatformsViewModel,
    openReminder: (ReminderKind) -> Unit,
    openContestReminder: (ContestPlatform) -> Unit,
) {
    val enabled by vm.enabled.collectAsState()
    val reminderSwitches by vm.reminderSwitches.collectAsState()
    val saving by vm.saving.collectAsState()
    val error by vm.error.collectAsState()
    val platformEnabled = enabled == true
    val controlsEnabled = platformEnabled && !saving
    val activation = animateFloatAsState(
        if (platformEnabled) 1f else 0f, tween(ControlMotionMillis), label = "LeetCode card",
    )

    Column(
        Modifier.fillMaxSize().background(AppBackground).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        AppHeader(Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp), showDate = true)
        Text(
            "Platforms",
            color = TextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 18.dp, bottom = 16.dp).semantics { heading() },
        )
        Column(
            Modifier.fillMaxWidth().platformCardSurface(platformEnabled, activation)
                .padding(start = 12.dp, end = 12.dp, bottom = 18.dp),
        ) {
            LeetCodeHeader(platformEnabled, enabled != null, saving, vm::setPlatformEnabled)
            HorizontalDivider(
                Modifier.padding(horizontal = 4.dp),
                color = if (platformEnabled) Color(0xFF454051) else Color(0xFF313B4E),
            )
            Text(
                "Reminders",
                color = if (platformEnabled) WarmText else DisabledTitle,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp, top = 11.dp, bottom = 10.dp)
                    .semantics { heading() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReminderKind.entries.forEach { kind ->
                    val minutes by remember(vm, kind) { vm.minutes(kind) }.collectAsState(initial = null)
                    PlatformReminderRow(
                        kind = kind,
                        summary = reminderSummary(kind, minutes, platformEnabled),
                        checked = platformEnabled && reminderSwitches[kind] == true,
                        platformEnabled = platformEnabled,
                        settingsEnabled = controlsEnabled,
                        switchAvailable = platformEnabled && kind in reminderSwitches,
                        onOpenSettings = { openReminder(kind) },
                        onCheckedChange = { vm.setReminderEnabled(kind, it) },
                    )
                }
            }
            AnimatedVisibility(
                visible = enabled == false,
                enter = expandVertically(tween(ControlMotionMillis), expandFrom = Alignment.Top) + fadeIn(),
                exit = shrinkVertically(tween(ControlMotionMillis), shrinkTowards = Alignment.Top) + fadeOut(),
            ) {
                Column {
                    HorizontalDivider(Modifier.padding(horizontal = 4.dp, vertical = 10.dp), color = Color(0xFF2D3547))
                    Row(
                        Modifier.padding(start = 6.dp, end = 4.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Info, null, tint = PlatformMuted, modifier = Modifier.size(16.dp))
                        Text(
                            "Turn on LeetCode to manage reminders.",
                            color = Color(0xFFAFBBD1),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
        AnimatedContent(error, transitionSpec = { statusContentMotion() }, label = "Platform error") { message ->
            message?.let { Text(it, color = DangerLight, modifier = Modifier.padding(top = 12.dp)) }
        }
        ContestPlatform.entries.filter { it != ContestPlatform.LEETCODE }.forEach { platform ->
            Spacer(Modifier.height(12.dp))
            ContestPlatformSettingsCard(vm, platform, saving) { openContestReminder(platform) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ContestPlatformSettingsCard(
    vm: PlatformsViewModel,
    platform: ContestPlatform,
    saving: Boolean,
    openSettings: () -> Unit,
) {
    val kind = ReminderKind.CONTESTS
    val enabled by remember(vm, platform) { vm.contestRemindersEnabled(platform) }.collectAsState(initial = null)
    val minutes by remember(vm, platform) { vm.minutes(kind, platform) }.collectAsState(initial = null)
    val controlLabel = "${platform.displayName} ${kind.title}"
    val summary = when {
        enabled == false -> "Contest reminders · Off"
        minutes == null -> "Contest reminders"
        else -> "Contest reminders · ${reminderSummary(kind, minutes, platformEnabled = true)}"
    }

    Row(
        Modifier.fillMaxWidth().platformCardSurface(enabled = true, cornerRadius = 13.dp)
            .heightIn(min = 69.dp).padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformIconTile(platform.icon, tint = PlatformBrandTint, size = 39.dp)
        Column(
            Modifier.weight(1f).padding(start = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                platform.displayName, color = WarmText,
                fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(summary, color = PlatformMuted, fontSize = 11.sp, lineHeight = 14.sp)
        }
        ReminderSettingsButton(
            label = "$controlLabel settings",
            enabled = minutes != null && !saving,
            platformEnabled = true,
            onClick = openSettings,
        )
        PlatformSwitch(
            label = controlLabel, checked = enabled == true, available = enabled != null,
            enabled = enabled != null && !saving, width = 42.dp, height = 23.dp,
            onCheckedChange = { vm.setContestRemindersEnabled(platform, it) },
        )
    }
}

@Composable
private fun LeetCodeHeader(checked: Boolean, available: Boolean, saving: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    val tile = Modifier.size(46.dp)
    val background = if (checked) tile.background(CoralTile, shape) else tile.background(Color(0xFF253044), shape)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 95.dp).padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            background.border(1.dp, if (checked) Color(0xFF76504A) else Color(0xFF354258), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_platform_brand), null,
                tint = if (checked) Color(0xFFFF9B7A) else Color(0xFFA9B4C8),
                modifier = Modifier.size(27.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "LeetCode", color = if (checked) WarmText else TextPrimary,
                fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                "Streaks, daily problems & contests",
                color = if (checked) Color(0xFFD6C0C0) else Color(0xFFA9B6CD),
                fontSize = 12.sp, lineHeight = 16.sp,
            )
        }
        PlatformSwitch("LeetCode", checked, available, available && !saving, 49.dp, 27.dp, onCheckedChange)
    }
}

@Composable
private fun PlatformReminderRow(
    kind: ReminderKind,
    summary: String,
    checked: Boolean,
    platformEnabled: Boolean,
    settingsEnabled: Boolean,
    switchAvailable: Boolean,
    onOpenSettings: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
) {
    val rowShape = RoundedCornerShape(10.dp)
    val tileShape = RoundedCornerShape(8.dp)
    val activation = animateFloatAsState(if (checked) 1f else 0f, tween(ControlMotionMillis), label = "Reminder card")
    val outline by animateColorAsState(
        when {
            checked -> Color(0xFF3C384A)
            platformEnabled -> Color(0xFF30394C)
            else -> Color(0xFF262D3F)
        },
        tween(ControlMotionMillis), label = "Reminder border",
    )
    val isContest = kind == ReminderKind.CONTESTS
    val tile = Modifier.size(32.dp)
    val tileBackground = if (checked) tile.background(if (isContest) AmberTile else CoralTile, tileShape)
        else tile.background(Color(0xFF242D3E), tileShape)

    Row(
        Modifier.fillMaxWidth().heightIn(min = 55.dp).clip(rowShape)
            .background(Color(0xFF171D2A))
            .drawBehind { drawRect(ActiveReminderSurface, alpha = activation.value) }
            .border(1.dp, outline, rowShape).padding(start = 9.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(tileBackground, contentAlignment = Alignment.Center) {
            Icon(
                painterResource(kind.icon), null,
                tint = when {
                    !platformEnabled -> Color(0xFF93A1BA)
                    isContest -> Color(0xFFFFC27C)
                    else -> PlatformBrandTint
                },
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            Modifier.weight(1f).padding(start = 10.dp, end = 3.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                kind.title, color = if (platformEnabled) TextPrimary else Color(0xFFAEB9CF),
                fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold,
            )
            Text(summary, modifier = Modifier.animateContentSize(tween(ControlMotionMillis)),
                color = if (platformEnabled) Color(0xFFB7B7C7) else Color(0xFF99A7BE),
                fontSize = 11.sp, lineHeight = 14.sp)
        }
        ReminderSettingsButton("${kind.title} settings", settingsEnabled, platformEnabled, onOpenSettings)
        PlatformSwitch(kind.title, checked, switchAvailable, switchAvailable && settingsEnabled, 42.dp, 23.dp,
            onCheckedChange)
    }
}

@Composable
private fun ReminderSettingsButton(label: String, enabled: Boolean, platformEnabled: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp), interactionSource = interactions) {
        Box(
            Modifier.size(36.dp).pressScale(interactions, pressedScale = 0.90f)
                .background(if (platformEnabled) Color(0xFF232B3D) else Color(0xFF1C2434), shape)
                .border(1.dp, if (platformEnabled) Color(0xFF384256) else Color(0xFF293244), shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_platform_gear), label,
                tint = if (enabled) Color(0xFFCAD0E0) else Color(0xFF737F99),
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

private fun reminderSummary(kind: ReminderKind, minutes: List<Int>?, platformEnabled: Boolean): String {
    if (!platformEnabled || minutes == null) return kind.subtitle
    if (minutes.isEmpty()) return "No reminder times set"

    val offsets = minutes.joinToString(", ") { timingLabel(kind, it, compact = true) }
    return offsets + if (kind == ReminderKind.CONTESTS) " before start" else " before reset"
}

@Composable
internal fun PlatformIconTile(icon: Int, tint: Color = PlatformAccent, size: Dp = 44.dp) {
    Box(Modifier.size(size).background(tint.copy(alpha = 0.12f), RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(size / 2))
    }
}

@Composable
private fun PlatformSwitch(
    label: String,
    checked: Boolean,
    available: Boolean,
    enabled: Boolean,
    width: Dp,
    height: Dp,
    onCheckedChange: (Boolean) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val thumbOffset = animateDpAsState(
        if (checked) width - height else 0.dp, tween(ControlMotionMillis), label = "Platform switch thumb",
    )
    val trackColor by animateColorAsState(
        if (available) Color(0xFF313B4D) else Color(0xFF242C3C),
        tween(ControlMotionMillis), label = "Platform switch track",
    )
    val gradientAlpha = animateFloatAsState(
        if (checked && available) 1f else 0f, tween(ControlMotionMillis), label = "Platform switch fill",
    )
    val thumb by animateColorAsState(
        when {
            !available -> Color(0xFF788297)
            checked -> Color(0xFF311515)
            else -> Color(0xFFC7D1E2)
        },
        tween(ControlMotionMillis), label = "Platform switch color",
    )
    Box(
        Modifier.size(width.coerceAtLeast(48.dp), 48.dp)
            .semantics { contentDescription = label }
            .toggleable(
                value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange,
                interactionSource = interactions, indication = ripple(),
            ),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(Modifier.size(width, height).clip(CircleShape).background(trackColor)
            .drawBehind { drawRect(SwitchGradient, alpha = gradientAlpha.value) }.padding(3.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).offset { IntOffset(thumbOffset.value.roundToPx(), 0) }
                    .size(height - 6.dp).pressScale(interactions, pressedScale = 0.85f)
                    .background(thumb, CircleShape),
            )
        }
    }
}

private fun Modifier.platformCardSurface(
    enabled: Boolean,
    activation: State<Float>? = null,
    cornerRadius: Dp = 17.dp,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)

    val surface = clip(shape).background(Color(0xFF171E2D)).drawWithCache {
        val glow = Brush.radialGradient(
            0f to Color(0x47FF7443),
            0.55f to Color(0x1FC85A41),
            1f to Color(0x00C85A41),
            center = Offset(size.width * 0.92f, 17.dp.toPx()),
            radius = size.width * 0.55f,
        )
        onDrawBehind {
            val alpha = activation?.value ?: 1f
            drawRect(PlatformCardGradient, alpha = alpha)
            drawRect(glow, alpha = alpha)
        }
    }
    return if (enabled) surface.border(1.dp, PlatformCardOutlineGradient, shape)
        else surface.border(1.dp, Color(0xFF2D384C), shape)
}

private fun platformGradient(colors: List<Color>): Brush = Brush.linearGradient(
    colors, start = Offset(0f, Float.POSITIVE_INFINITY), end = Offset(Float.POSITIVE_INFINITY, 0f),
)

private val WarmText = Color(0xFFFFF0E9)
private val DisabledTitle = Color(0xFFD7DEEB)
private val PlatformCardGradient = platformGradient(listOf(Color(0xFF141A28), Color(0xFF1A2030), Color(0xFF322735)))
private val PlatformCardOutlineGradient = platformGradient(listOf(Color(0xFF30394B), Color(0xFF553E4A), Color(0xFF8B503C)))
private val ActiveReminderSurface = platformGradient(listOf(Color(0xFF191E2C), Color(0xFF262635)))
private val CoralTile = platformGradient(listOf(Color(0xFF3B2731), Color(0xFF5C3736)))
private val AmberTile = platformGradient(listOf(Color(0xFF392B30), Color(0xFF604332)))
private val SwitchGradient = Brush.horizontalGradient(listOf(Primary, Color(0xFFFFA88D)))
