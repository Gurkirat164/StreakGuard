package com.streakguard.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    TodayPanel("LeetCode streaks", R.drawable.ic_platform_activity) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StreakMetric("Daily POTD", daily, Modifier.weight(1f))
            StreakMetric("Activity", activity, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StreakMetric(label: String, days: Int?, modifier: Modifier) {
    Column(modifier.background(AppBackground, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 7.dp)) {
        Text(label, color = PlatformMuted, fontSize = 11.sp)
        val count = days?.let { it.toString() + if (it == 1) " day" else " days" } ?: "—"
        Text(count, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun TodayContestsCard(contests: List<UpcomingContest>, use24Hour: Boolean) {
    val now = Instant.now()
    val future = contests.filter { it.start.isAfter(now) }
    TodayPanel("Upcoming contests", R.drawable.ic_platform_contest) {
        ContestTime("Weekly Contest", future.firstOrNull { it.slug.startsWith("weekly-contest-") }, use24Hour)
        HorizontalDivider(color = PlatformOutline)
        ContestTime("Biweekly Contest", future.firstOrNull { it.slug.startsWith("biweekly-contest-") }, use24Hour)
    }
}

@Composable
private fun ContestTime(label: String, contest: UpcomingContest?, use24Hour: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f))
        val time = contest?.start?.atZone(ZoneId.systemDefault())?.let {
            it.format(ContestDayFormat) + " · " + ClockFormat.format(it.toLocalTime(), use24Hour)
        } ?: "—"
        Text(time, color = PlatformMuted, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
    }
}

private val ContestDayFormat = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

@Composable
private fun TodayPanel(title: String, icon: Int, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().background(PlatformSurface, shape).border(1.dp, PlatformOutline, shape)
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = PlatformAccent, modifier = Modifier.size(17.dp))
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        content()
    }
}
