package com.streakguard.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import com.streakguard.app.platform.leetcode.UpcomingContest
import com.streakguard.app.ui.components.AppHeader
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
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun EmptyTodayScreen(onOpenPlatforms: () -> Unit) {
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
                Text("Enable LeetCode features in Platforms to see your progress and upcoming contests.",
                    color = PlatformMuted, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                Button(onClick = onOpenPlatforms, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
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
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                days?.toString() ?: "—",
                modifier = Modifier.alignByBaseline(),
                color = CardWarmWhite,
                fontSize = 27.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            if (days != null) {
                Text(
                    if (days == 1) "day" else "days",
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

@Composable
internal fun TodayContestsCard(contests: List<UpcomingContest>, use24Hour: Boolean) {
    val now = Instant.now()
    val upcoming = contests.filter { it.start.isAfter(now) }.sortedBy(UpcomingContest::start)
    val nextContests = listOf(
        "Weekly Contest" to upcoming.firstOrNull { it.slug.startsWith("weekly-contest-") },
        "Biweekly Contest" to upcoming.firstOrNull { it.slug.startsWith("biweekly-contest-") },
    ).sortedBy { (_, contest) -> contest?.start ?: Instant.MAX }
    val zone = ZoneId.systemDefault()

    TodayPanel("Upcoming contests", R.drawable.ic_platform_contest, ContestsPalette, label = "Local time") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            nextContests.forEachIndexed { index, (title, contest) ->
                ContestRow(
                    title = title,
                    start = contest?.start?.atZone(zone),
                    use24Hour = use24Hour,
                    highlighted = index == 0 && contest != null,
                )
            }
        }
    }
}

@Composable
private fun ContestRow(title: String, start: ZonedDateTime?, use24Hour: Boolean, highlighted: Boolean) {
    val shape = RoundedCornerShape(8.dp)
    val outline = if (highlighted) Color(0xFF56404A) else Color(0xFF313749)
    val row = Modifier.fillMaxWidth().border(1.dp, outline, shape)
    val background = if (highlighted) row.background(NextContestBackground, shape)
        else row.background(Color(0xFF191D2C), shape)

    Row(
        background.padding(start = 4.dp, end = 11.dp, top = 3.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContestDate(start, highlighted)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (highlighted) CardWarmWhite else TextPrimary,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            if (start != null) {
                Text(
                    start.format(ContestWeekdayFormat),
                    color = if (highlighted) Color(0xFFD9B9AC) else Color(0xFFABB4CB),
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                )
            }
        }
        Text(
            start?.let { ClockFormat.format(it.toLocalTime(), use24Hour) } ?: "—",
            color = if (highlighted) ContestsPalette.accent else Color(0xFFE6BC95),
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            softWrap = false,
        )
    }
}

@Composable
private fun ContestDate(start: ZonedDateTime?, highlighted: Boolean) {
    val shape = RoundedCornerShape(5.dp)
    val tile = Modifier.widthIn(min = 32.dp).heightIn(min = 24.dp)
    val background = if (highlighted) tile.background(ContestsPalette.iconBackground, shape)
        else tile.background(Color(0xFF2B3042), shape)
    Column(
        background.padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            start?.dayOfMonth?.toString()?.padStart(2, '0') ?: "—",
            color = if (highlighted) Color(0xFFFFE0B6) else TextPrimary,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        if (start != null) {
            Text(
                start.format(ContestMonthFormat).uppercase(Locale.ROOT),
                color = if (highlighted) Color(0xFFE9B48D) else Color(0xFFB3BBD0),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.sp,
                lineHeight = 9.sp,
            )
        }
    }
}

@Composable
private fun TodayPanel(
    title: String,
    icon: Int,
    palette: TodayCardPalette,
    label: String? = null,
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
            if (label != null) {
                Text(
                    label.uppercase(Locale.ROOT),
                    color = Color(0xFFDFC1AF),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 0.6.sp,
                )
            }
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
private val ContestWeekdayFormat = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val ContestMonthFormat = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
