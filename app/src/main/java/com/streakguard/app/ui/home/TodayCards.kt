package com.streakguard.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.platform.contests.ScheduledContest
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.components.animatedClickable
import com.streakguard.app.ui.platforms.icon
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.components.statusContentMotion
import com.streakguard.app.ui.platforms.PlatformAccent
import com.streakguard.app.ui.platforms.PlatformIconTile
import com.streakguard.app.ui.platforms.PlatformMuted
import com.streakguard.app.ui.platforms.PlatformOutline
import com.streakguard.app.ui.platforms.PlatformSurface
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.GeistFontFamily
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily
import com.streakguard.app.ui.theme.TextPrimary
import com.streakguard.app.util.ClockFormat
import java.time.ZoneId

@Composable
internal fun EmptyTodayScreen(onOpenPlatforms: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    BoxWithConstraints(Modifier.fillMaxSize().background(AppBackground)) {
        val topSpace = (maxHeight * 0.24f).coerceAtLeast(28.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            AppHeader(Modifier.padding(top = 16.dp), showDate = true)
            Spacer(Modifier.height(topSpace))
            val shape = RoundedCornerShape(17.dp)
            Column(Modifier.fillMaxWidth().background(PlatformSurface, shape).border(1.dp, PlatformOutline, shape)
                .padding(horizontal = 28.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PlatformIconTile(R.drawable.ic_platform_layers, size = 54.dp)
                Text("Nothing enabled yet", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                Text("Enable LeetCode features or contest reminders in Platforms to see them here.",
                    color = PlatformMuted, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                Button(onClick = onOpenPlatforms,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).pressScale(interactions),
                    interactionSource = interactions,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PlatformAccent, contentColor = Color(0xFF17110E))) {
                    Text("Open Platforms", fontWeight = FontWeight.Bold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun TodayStreaksCard(daily: Int?, activity: Int?) {
    TodayPanel("LeetCode streaks", R.drawable.ic_platform_activity, StreaksPalette) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StreakMetric(
                label = "Daily POTD",
                days = daily,
                icon = R.drawable.ic_platform_daily,
                accent = StreaksPalette.accent,
                background = upwardGradient(listOf(Color(0xFF181C2A), Color(0xFF372833))),
                outline = Color(0xFF57404A),
                modifier = Modifier.weight(1f),
            )
            StreakMetric(
                label = "Activity",
                days = activity,
                icon = R.drawable.ic_platform_activity,
                accent = ContestsPalette.accent,
                background = upwardGradient(listOf(Color(0xFF1B2030), Color(0xFF302735))),
                outline = Color(0xFF4E3D49),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StreakMetric(
    label: String,
    days: Int?,
    icon: Int,
    accent: Color,
    background: Brush,
    outline: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier.background(background, shape).border(1.dp, outline, shape)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null, tint = accent, modifier = Modifier.size(13.dp))
            Text(label, color = Color(0xFFE3C8C3), fontSize = 11.sp, lineHeight = 14.sp)
        }
        AnimatedContent(days, transitionSpec = { statusContentMotion() }, label = "Streak days") { count ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    count?.toString() ?: "-",
                    modifier = Modifier.alignByBaseline(),
                    color = CardWarmWhite,
                    fontSize = 27.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (count != null) {
                    Text(
                        if (count == 1) "day" else "days",
                        modifier = Modifier.alignByBaseline(),
                        color = Color(0xFFCEAAA4),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TodayContestsCard(
    contests: List<ScheduledContest>,
    statusMessage: String?,
    use24Hour: Boolean,
    zone: ZoneId,
    onOpenContests: () -> Unit,
    onOpenContest: (ScheduledContest) -> Unit,
) {
    TodayPanel(
        title = "Today’s contests",
        icon = R.drawable.ic_platform_contest,
        palette = ContestsPalette,
        action = {
            Row(
                Modifier.clip(RoundedCornerShape(6.dp)).animatedClickable(onClick = onOpenContests)
                    .heightIn(min = 44.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "All contests", color = ContestsPalette.accent, fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    painterResource(R.drawable.ic_settings_expand_more), null, tint = ContestsPalette.accent,
                    modifier = Modifier.size(14.dp).rotate(-90f),
                )
            }
        },
    ) {
        Column(
            Modifier.animateContentSize(tween(ControlMotionMillis)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            statusMessage?.let { status ->
                AnimatedContent(status, transitionSpec = { statusContentMotion() }, label = "Today contest status") { message ->
                    Text(message, color = PlatformMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                }
            }
            contests.forEachIndexed { index, entry ->
                key(entry.platform, entry.contest.id) {
                    ContestRow(entry, use24Hour, zone, highlighted = index == 0) { onOpenContest(entry) }
                }
            }
        }
    }
}

@Composable
private fun ContestRow(
    entry: ScheduledContest,
    use24Hour: Boolean,
    zone: ZoneId,
    highlighted: Boolean,
    onOpen: () -> Unit,
) {
    val (platform, contest) = entry
    val shape = RoundedCornerShape(8.dp)
    val outline = if (highlighted) Color(0xFF56404A) else Color(0xFF313749)
    val row = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape)
    val background = if (highlighted) row.background(NextContestBackground)
        else row.background(Color(0xFF191D2C))
    val accent = if (highlighted) ContestsPalette.accent else Color(0xFFE6BC95)

    Row(
        background.border(1.dp, outline, shape).animatedClickable(onClick = onOpen)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(24.dp).background(
                if (highlighted) Color(0xFF4A3437) else Color(0xFF2B3042), RoundedCornerShape(6.dp),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(platform.icon), null, tint = accent, modifier = Modifier.size(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                contest.title, color = if (highlighted) CardWarmWhite else TextPrimary,
                fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold,
            )
            Text(platform.displayName, color = PlatformMuted, fontSize = 10.sp, lineHeight = 12.sp)
        }
        val time = ClockFormat.format(contest.start.atZone(zone).toLocalTime(), use24Hour)
        AnimatedContent(time, transitionSpec = { statusContentMotion() }, label = "Contest time") { label ->
            Text(
                label, color = accent, fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, softWrap = false,
            )
        }
        Icon(painterResource(R.drawable.ic_external), null, tint = accent, modifier = Modifier.size(13.dp))
    }
}

@Composable
private fun TodayPanel(
    title: String,
    icon: Int,
    palette: TodayCardPalette,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(15.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .drawWithCache {
                val center = Offset(size.width * 0.91f, size.height * 0.05f)
                val radius = size.height * 0.9f
                val horizontalScale = size.width * 0.55f / radius
                val glow = Brush.radialGradient(
                    0f to palette.glow.copy(alpha = 0.34f),
                    0.5f to palette.glow.copy(alpha = 0.15f),
                    1f to palette.glow.copy(alpha = 0f),
                    center = center,
                    radius = radius,
                )
                onDrawBehind {
                    drawRect(palette.surface)
                    scale(scaleX = horizontalScale, scaleY = 1f, pivot = center) {
                        drawCircle(glow, radius = radius, center = center)
                    }
                }
            }
            .border(1.dp, palette.outline, shape)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(25.dp).background(palette.iconBackground, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), null, tint = palette.accent, modifier = Modifier.size(16.dp))
            }
            Text(
                title,
                modifier = Modifier.weight(1f),
                color = CardWarmWhite,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            action?.invoke()
        }
        content()
    }
}

private class TodayCardPalette(
    val surface: Brush,
    val outline: Brush,
    val iconBackground: Brush,
    val glow: Color,
    val accent: Color,
)

private fun upwardGradient(colors: List<Color>): Brush = Brush.linearGradient(
    colors,
    start = Offset(0f, Float.POSITIVE_INFINITY),
    end = Offset(Float.POSITIVE_INFINITY, 0f),
)

private val CardWarmWhite = Color(0xFFFFF0E9)
private val StreaksPalette = TodayCardPalette(
    surface = upwardGradient(listOf(Color(0xFF191D2B), Color(0xFF1C202F), Color(0xFF302333))),
    outline = upwardGradient(listOf(Color(0xFF2A3245), Color(0xFF453545), Color(0xFF8B523F))),
    iconBackground = upwardGradient(listOf(Color(0xFF39262F), Color(0xFF643A34))),
    glow = Color(0xFFF76836),
    accent = Color(0xFFFFAB91),
)
private val ContestsPalette = TodayCardPalette(
    surface = upwardGradient(listOf(Color(0xFF161B29), Color(0xFF1D2232), Color(0xFF362B31))),
    outline = upwardGradient(listOf(Color(0xFF292F42), Color(0xFF493D47), Color(0xFF836147))),
    iconBackground = upwardGradient(listOf(Color(0xFF3B2C33), Color(0xFF674433))),
    glow = Color(0xFFE7A14E),
    accent = Color(0xFFFFBE77),
)
private val NextContestBackground = Brush.horizontalGradient(
    listOf(Color(0xFF392A32), Color(0xFF242432), Color(0xFF2B2733)),
)
