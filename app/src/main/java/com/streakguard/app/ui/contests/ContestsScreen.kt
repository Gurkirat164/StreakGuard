package com.streakguard.app.ui.contests

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streakguard.app.R
import com.streakguard.app.di.AppContainer
import com.streakguard.app.platform.contests.Contest
import com.streakguard.app.platform.contests.ContestFeedStatus
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.platform.contests.ScheduledContest
import com.streakguard.app.platform.contests.contestAgenda
import com.streakguard.app.ui.components.AppHeader
import com.streakguard.app.ui.components.animatedClickable
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.platforms.PlatformAccent
import com.streakguard.app.ui.platforms.PlatformBrandTint
import com.streakguard.app.ui.platforms.PlatformIconTile
import com.streakguard.app.ui.platforms.PlatformMuted
import com.streakguard.app.ui.platforms.icon
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.CardBackground
import com.streakguard.app.ui.theme.CardInnerBackground
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily
import com.streakguard.app.ui.theme.OnPrimary
import com.streakguard.app.ui.theme.TextPrimary
import com.streakguard.app.util.ClockFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@Composable
internal fun ContestsScreen(container: AppContainer) {
    val model: ContestsViewModel = viewModel(factory = remember(container) { ContestsViewModel.Factory(container) })
    val statuses by model.statuses.collectAsStateWithLifecycle()
    val schedules by model.schedules.collectAsStateWithLifecycle()
    val use24Hour by model.use24Hour.collectAsStateWithLifecycle(
        initialValue = android.text.format.DateFormat.is24HourFormat(LocalContext.current))
    val filters by model.filters.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    val now by rememberContestClock(schedules)
    val zone = ZoneId.systemDefault()
    val today = now.atZone(zone).toLocalDate()
    val selected = filters.orEmpty()
    val platforms = when {
        filters == null -> emptySet()
        selected.isEmpty() -> allContestPlatforms
        else -> selected
    }
    val agenda = remember(schedules, platforms, now, zone) { contestAgenda(schedules, platforms, now, zone) }
    val next = agenda.upcoming.values.firstOrNull()?.firstOrNull()
    val unavailable = contestFilterOrder.filter { it in platforms && statuses[it] == ContestFeedStatus.UNAVAILABLE }
    val awaitingSchedule = platforms.any { platform ->
        schedules[platform] == null && platform !in unavailable &&
            (statuses[platform] != ContestFeedStatus.READY || refreshing)
    }
    val allUnavailable = platforms.isNotEmpty() && unavailable.size == platforms.size
    val openContest = rememberOpenContest()
    val context = LocalContext.current
    val saveError = stringResource(R.string.contest_filter_save_failed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun selectFilter(platform: ContestPlatform?) = model.selectFilter(platform)

    key(today) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh(force = false) }
    }
    LaunchedEffect(model, lifecycle, context, saveError) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.filterSaveFailed.collect { Toast.makeText(context, saveError, Toast.LENGTH_SHORT).show() }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().background(AppBackground),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        item(key = "header") {
            AppHeader(Modifier.padding(horizontal = 4.dp), showDate = true)
            ContestsHeader(refreshing) { model.refresh(force = true) }
            PlatformFilters(selected, enabled = filters != null, onSelect = ::selectFilter)
        }

        if (agenda.live.isNotEmpty()) {
            item(key = "live") { SectionHeading(stringResource(R.string.contest_live_now), live = true) }
            items(agenda.live, key = { it.itemKey() }) { entry ->
                ContestRow(
                    entry, zone, use24Hour, live = true, saved = entry.platform in unavailable,
                    onOpen = { openContest(entry) },
                )
            }
        }

        items(unavailable, key = { "unavailable:" + it.key }) { platform ->
            val showingSaved = agenda.live.any { it.platform == platform } ||
                agenda.upcoming.values.any { day -> day.any { it.platform == platform } }
            FeedUnavailable(platform, showingSaved)
        }

        for ((date, entries) in agenda.upcoming) {
            item(key = "date:$date") { SectionHeading(contestDateLabel(date, today)) }
            items(entries, key = { it.itemKey() }) { entry ->
                ContestRow(
                    entry, zone, use24Hour, next = entry == next, saved = entry.platform in unavailable,
                    onOpen = { openContest(entry) },
                )
            }
        }

        if (agenda.upcoming.isEmpty()) {
            if (filters == null || awaitingSchedule) {
                item(key = "loading-title") { LoadingHeading() }
                items(3, key = { "loading:$it" }) { LoadingRow() }
            } else {
                item(key = "empty") {
                    SectionHeading(stringResource(R.string.contest_upcoming))
                    val message = when {
                        allUnavailable ->
                            stringResource(R.string.contest_upcoming_unavailable)
                        selected.size == 1 ->
                            stringResource(R.string.contest_no_upcoming_platform, selected.first().displayName)
                        selected.isNotEmpty() -> stringResource(R.string.contest_no_upcoming_selected)
                        else -> stringResource(R.string.contest_no_upcoming)
                    }
                    val showAll: (() -> Unit)? = if (selected.isEmpty()) null else ({ selectFilter(null) })
                    EmptySchedule(message, onShowAll = showAll)
                }
            }
        }
    }
}

private fun ScheduledContest.itemKey() = "contest:" + platform.key + ":" + contest.id

@Composable
private fun ContestsHeader(refreshing: Boolean, onRefresh: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.contests_title), color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Text(stringResource(R.string.contest_local_time), color = PlatformMuted, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
        IconButton(onClick = onRefresh, enabled = !refreshing, interactionSource = interactions) {
            Box(
                Modifier.size(34.dp).pressScale(interactions)
                    .background(RefreshButtonSurface, ContestRowShape),
                contentAlignment = Alignment.Center,
            ) {
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = PlatformAccent, strokeWidth = 2.dp)
                } else {
                    Icon(
                        painterResource(R.drawable.ic_refresh), stringResource(R.string.contest_refresh),
                        modifier = Modifier.size(16.dp), tint = PlatformAccent,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlatformFilters(
    selected: Set<ContestPlatform>,
    enabled: Boolean,
    onSelect: (ContestPlatform?) -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlatformFilterChip(stringResource(R.string.contest_all_platforms), null, selected.isEmpty(), enabled) { onSelect(null) }
        for (platform in contestFilterOrder) {
            PlatformFilterChip(platform.displayName, platform, platform in selected, enabled) { onSelect(platform) }
        }
    }
}

@Composable
private fun PlatformFilterChip(
    label: String,
    platform: ContestPlatform?,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val textColor = if (selected) FilterSelectedText else TextPrimary
    val surface = if (selected) FilterSelectedSurface else FilterSurface
    val outline = if (selected) FilterSelectedOutline else ContestRowOutline
    Box(
        Modifier.heightIn(min = 48.dp).toggleable(
            value = selected, interactionSource = interactions, indication = null, enabled = enabled,
            role = Role.Checkbox, onValueChange = { onSelect() },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.then(if (platform == null) Modifier.widthIn(min = 115.dp) else Modifier)
                .heightIn(min = 34.dp).pressScale(interactions).clip(CircleShape)
                .background(surface).border(1.dp, outline, CircleShape)
                .indication(interactions, ripple()).padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Icon(Icons.Filled.Check, null, Modifier.size(15.dp), tint = textColor)
            } else if (platform != null) {
                Icon(painterResource(platform.icon), null, Modifier.size(15.dp), tint = FilterIconTint)
            }
            Text(label, color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun contestDateLabel(date: LocalDate, today: LocalDate): String {
    val locale = LocalLocale.current.platformLocale
    return when (date) {
        today -> stringResource(R.string.contest_today)
        today.plusDays(1) -> stringResource(R.string.contest_tomorrow)
        else -> {
            val sameYear = date.year == today.year
            val formatter = remember(locale, sameYear) {
                DateTimeFormatter.ofPattern(if (sameYear) "EEE, d MMM" else "EEE, d MMM yyyy", locale)
            }
            date.format(formatter)
        }
    }
}

@Composable
private fun SectionHeading(label: String, live: Boolean = false) {
    Row(
        Modifier.padding(top = 10.dp, bottom = 7.dp).semantics { heading() },
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live) Box(Modifier.size(8.dp).background(LiveAccent, CircleShape))
        Text(label, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContestRow(
    entry: ScheduledContest,
    zone: ZoneId,
    use24Hour: Boolean,
    live: Boolean = false,
    next: Boolean = false,
    saved: Boolean = false,
    onOpen: () -> Unit,
) {
    val (platform, contest) = entry
    val start = ClockFormat.format(contest.start.atZone(zone).toLocalTime(), use24Hour)
    val time = if (live) stringResource(R.string.contest_started_at, start) else start
    val clipped = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(ContestRowShape)
    val surface = if (next) clipped.background(NextContestBackground) else clipped.background(ContestRowSurface)
    Row(
        Modifier.padding(bottom = 6.dp).then(surface)
            .border(1.dp, if (next) ContestWarmOutline else ContestRowOutline, ContestRowShape)
            .animatedClickable(onClick = onOpen).padding(horizontal = 11.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlatformIconTile(platform.icon, tint = PlatformBrandTint, size = 32.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(contest.title, color = TextPrimary, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    ContestLabel(platform.displayName, PlatformMuted)
                    if (saved) {
                        ContestLabel(
                            stringResource(R.string.contest_saved), ContestTimeAccent,
                            Modifier.background(SavedBadgeSurface, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp),
                        )
                    }
                }
                val timeColor = when {
                    live -> LiveAccent
                    next -> ContestTimeAccent
                    else -> PlatformMuted
                }
                ContestLabel(time, timeColor, Modifier.padding(start = 6.dp))
            }
        }
        Icon(
            painterResource(R.drawable.ic_external), null, Modifier.size(15.dp),
            tint = if (next) PlatformBrandTint else PlatformMuted,
        )
    }
}

@Composable
private fun ContestLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = JetBrainsMonoFontFamily)
}

@Composable
private fun FeedUnavailable(platform: ContestPlatform, showingSaved: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
            .background(UnavailableSurface, ContestRowShape).border(1.dp, ContestWarmOutline, ContestRowShape)
            .padding(11.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Info, null, Modifier.size(20.dp), tint = ContestTimeAccent)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.contest_provider_unavailable, platform.displayName),
                color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
            if (showingSaved) Text(stringResource(R.string.contest_saved_schedule), color = PlatformMuted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun EmptySchedule(message: String, onShowAll: (() -> Unit)?) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().background(CardBackground, shape).border(1.dp, ContestRowOutline, shape).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PlatformIconTile(R.drawable.ic_platform_contest, tint = PlatformBrandTint, size = 40.dp)
        Text(message, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (onShowAll != null) {
            Button(
                onClick = onShowAll, shape = ContestRowShape, modifier = Modifier.widthIn(min = 112.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PlatformAccent, contentColor = OnPrimary),
            ) {
                Text(stringResource(R.string.contest_show_all), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LoadingHeading() {
    Row(
        Modifier.padding(top = 12.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), color = PlatformAccent, strokeWidth = 2.dp)
        Text(stringResource(R.string.contest_loading), color = PlatformMuted, fontSize = 14.sp)
    }
}

@Composable
private fun LoadingRow() {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 7.dp).height(56.dp)
            .background(ContestRowSurface, ContestRowShape).border(1.dp, ContestRowOutline, ContestRowShape)
            .padding(horizontal = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).background(CardInnerBackground, ContestRowShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.57f).height(10.dp).background(ContestRowOutline, CircleShape))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.width(74.dp).height(8.dp).background(CardInnerBackground, CircleShape))
                Box(Modifier.width(53.dp).height(8.dp).background(CardInnerBackground, CircleShape))
            }
        }
    }
}

@Composable
internal fun rememberContestClock(schedules: Map<ContestPlatform, List<Contest>?> = emptyMap()): State<Instant> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(initialValue = Instant.now(), schedules, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = Instant.now()
                value = now
                val zone = ZoneId.systemDefault()
                val tomorrow = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
                val boundary = schedules.values.asSequence().filterNotNull().flatten().flatMap { contest ->
                    sequenceOf(contest.start, contest.duration?.let(contest.start::plus))
                }.filterNotNull().filter { it > now }.minOrNull()
                val next = minOf(tomorrow, boundary ?: tomorrow)
                delay(Duration.between(now, next).toMillis().coerceAtLeast(1))
            }
        }
    }
}

@Composable
internal fun rememberOpenContest(): (ScheduledContest) -> Unit {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val openError = stringResource(R.string.contest_open_failed)
    return remember(context, uriHandler, openError) {
        { (platform, contest) ->
            try {
                uriHandler.openUri(platform.contestUrl(contest.id))
            } catch (_: IllegalArgumentException) {
                Toast.makeText(context, openError, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private val ContestRowShape = RoundedCornerShape(8.dp)
private val ContestRowSurface = Color(0xFF171D2A)
private val ContestRowOutline = Color(0xFF30394B)
private val ContestWarmOutline = Color(0xFF5A4449)
private val NextContestBackground = Brush.horizontalGradient(listOf(Color(0xFF352832), Color(0xFF232534)))
private val ContestTimeAccent = Color(0xFFFFC27C)
private val LiveAccent = Color(0xFF57DBA9)
private val RefreshButtonSurface = Color(0xFF1F293B)
private val FilterSurface = Color(0xFF171F30)
private val FilterSelectedSurface = Color(0xFF402A2D)
private val FilterSelectedOutline = Color(0xFFA65E4A)
private val FilterSelectedText = Color(0xFFFFD0BF)
private val FilterIconTint = Color(0xFFC0A09D)
private val SavedBadgeSurface = Color(0xFF383040)
private val UnavailableSurface = Color(0xFF28232D)
