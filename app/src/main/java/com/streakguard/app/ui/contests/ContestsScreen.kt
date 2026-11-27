package com.streakguard.app.ui.contests

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.ContestFeedStatus
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.contests.ScheduledContest
import com.streakguard.app.platform.contests.isInProgress
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.components.animatedClickable
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.platforms.PlatformAccent
import com.streakguard.app.ui.platforms.PlatformBrandTint
import com.streakguard.app.ui.platforms.PlatformIconTile
import com.streakguard.app.ui.platforms.PlatformMuted
import com.streakguard.app.ui.platforms.icon
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily
import com.streakguard.app.ui.theme.TextPrimary
import com.streakguard.app.util.ClockFormat
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ContestsScreen(container: AppContainer) {
    val repository = container.contestRepository
    val statuses by repository.status.collectAsState()
    val use24Hour by container.settingsStore.use24HourTime.collectAsState(initial = true)
    val scope = rememberCoroutineScope()
    val openContest = rememberOpenContest()
    val refreshInteractions = remember { MutableInteractionSource() }
    var refreshing by remember { mutableStateOf(false) }
    val now by rememberContestClock()
    val zone = ZoneId.systemDefault()
    val localDay = now.atZone(zone).toLocalDate()
    val todayStart = localDay.atStartOfDay(zone).toInstant()
    suspend fun refresh(force: Boolean) {
        refreshing = true
        try {
            coroutineScope {
                ContestPlatform.entries.map { platform ->
                    async {
                        val contests = repository.refresh(platform, force)
                        if (contests != null) container.platformReminderScheduler.scheduleContests(platform, contests)
                    }
                }.awaitAll()
            }
        } finally {
            refreshing = false
        }
    }
    LaunchedEffect(container, localDay) { refresh(force = false) }

    LazyColumn(
        Modifier.fillMaxSize().background(AppBackground),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            AppHeader(Modifier.padding(horizontal = 4.dp), showDate = true)
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Contests", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Text("Local time", color = PlatformMuted, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                IconButton(
                    onClick = { scope.launch { refresh(force = true) } },
                    enabled = !refreshing,
                    interactionSource = refreshInteractions,
                ) {
                    Box(
                        Modifier.size(34.dp).pressScale(refreshInteractions)
                            .background(Color(0xFF1F293B), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = PlatformAccent, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                painterResource(R.drawable.ic_refresh), "Refresh contests",
                                modifier = Modifier.size(16.dp), tint = PlatformAccent,
                            )
                        }
                    }
                }
            }
        }
        items(ContestPlatform.entries, key = { it.key }) { platform ->
            val saved by remember(repository, platform) { repository.contests(platform) }.collectAsState(initial = null)
            val schedule = saved.orEmpty().filter { it.start >= todayStart || it.isInProgress(now) }
            ContestCard(platform, schedule, statuses[platform], saved != null, use24Hour, now) { contest ->
                openContest(ScheduledContest(platform, contest))
            }
        }
    }
}

@Composable
private fun ContestCard(
    platform: ContestPlatform,
    contests: List<Contest>,
    status: ContestFeedStatus?,
    hasSavedSchedule: Boolean,
    use24Hour: Boolean,
    now: Instant,
    onOpen: (Contest) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().background(ContestCardBackground, shape)
            .border(1.dp, ContestCardOutline, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlatformIconTile(platform.icon, tint = PlatformBrandTint, size = 32.dp)
            Text(
                platform.displayName, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        val message = when {
            status == ContestFeedStatus.UNAVAILABLE && contests.isNotEmpty() -> "Showing saved schedule"
            status == ContestFeedStatus.UNAVAILABLE -> "Couldn't load contests."
            contests.isNotEmpty() -> null
            hasSavedSchedule && status != ContestFeedStatus.LOADING -> "No contests scheduled."
            else -> "Loading contests…"
        }
        message?.let { Text(it, color = PlatformMuted, fontSize = 13.sp) }
        val next = contests.firstOrNull { it.start >= now }
        contests.forEach { contest ->
            ContestRow(contest, use24Hour, highlighted = contest == next) { onOpen(contest) }
        }
    }
}

@Composable
private fun ContestRow(contest: Contest, use24Hour: Boolean, highlighted: Boolean, onOpen: () -> Unit) {
    val localStart = contest.start.atZone(ZoneId.systemDefault())
    val details = buildList {
        add(localStart.format(ContestWeekdayFormat))
        add(ClockFormat.format(localStart.toLocalTime(), use24Hour))
        contest.duration?.toMinutes()?.takeIf { it > 0 }?.let { minutes ->
            val hours = minutes / 60
            val remainder = minutes % 60
            add(when {
                hours == 0L -> "${remainder}m"
                remainder == 0L -> "${hours}h"
                else -> "${hours}h ${remainder}m"
            })
        }
    }.joinToString(" · ")
    val shape = RoundedCornerShape(8.dp)
    val outline = if (highlighted) Color(0xFF54404A) else Color(0xFF30394B)
    val clipped = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
    val background = if (highlighted) clipped.background(NextContestBackground)
        else clipped.background(Color(0xFF171D2A))
    Row(
        background.border(1.dp, outline, shape).animatedClickable(onClick = onOpen)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContestDateBadge(localStart, highlighted)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                contest.title, color = TextPrimary, fontSize = 13.sp, lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                details, color = if (highlighted) ContestTimeAccent else PlatformMuted,
                fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, lineHeight = 13.sp,
            )
        }
        Icon(
            painterResource(R.drawable.ic_external), null,
            tint = if (highlighted) PlatformBrandTint else PlatformMuted, modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun ContestDateBadge(start: ZonedDateTime, highlighted: Boolean) {
    Column(
        Modifier.widthIn(min = 32.dp).heightIn(min = 33.dp)
            .background(if (highlighted) Color(0xFF4C3339) else Color(0xFF2B3042), RoundedCornerShape(5.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            start.format(ContestMonthFormat).uppercase(Locale.getDefault()),
            color = if (highlighted) ContestTimeAccent else PlatformMuted,
            fontFamily = JetBrainsMonoFontFamily, fontSize = 9.sp, lineHeight = 11.sp,
        )
        Text(
            start.dayOfMonth.toString().padStart(2, '0'),
            color = TextPrimary, fontFamily = JetBrainsMonoFontFamily,
            fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun rememberContestClock(): State<Instant> = produceState(initialValue = Instant.now()) {
    while (true) {
        val now = Instant.now()
        value = now
        delay(60_000L - now.toEpochMilli().mod(60_000L))
    }
}

@Composable
internal fun rememberOpenContest(): (ScheduledContest) -> Unit {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    return remember(context, uriHandler) {
        { (platform, contest) ->
            try {
                uriHandler.openUri(platform.contestUrl(contest.id))
            } catch (_: IllegalArgumentException) {
                Toast.makeText(context, "No browser available to open the contest.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private val ContestCardBackground = Brush.linearGradient(
    listOf(Color(0xFF151B29), Color(0xFF242936)),
    start = Offset(0f, Float.POSITIVE_INFINITY),
    end = Offset(Float.POSITIVE_INFINITY, 0f),
)
private val ContestCardOutline = Color(0xFF393448)
private val NextContestBackground = Brush.horizontalGradient(listOf(Color(0xFF332731), Color(0xFF232534)))
private val ContestTimeAccent = Color(0xFFFFC27C)
private val ContestWeekdayFormat = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
private val ContestMonthFormat = DateTimeFormatter.ofPattern("MMM", Locale.getDefault())
