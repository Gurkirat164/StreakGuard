package com.streakguard.app.ui.platforms

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.platform.contests.ContestPlatform
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.schedule.ReminderSchedule
import com.streakguard.app.ui.components.ControlMotionMillis
import com.streakguard.app.ui.components.pressScale
import com.streakguard.app.ui.components.statusContentMotion
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.DangerLight
import com.streakguard.app.ui.theme.GeistFontFamily
import com.streakguard.app.ui.theme.Primary
import com.streakguard.app.ui.theme.TextPrimary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private val FieldSurface = Color(0xFF0D1526)
private val SheetSurface = Color(0xFF141D30)
private val FieldShape = RoundedCornerShape(8.dp)

@Composable
internal fun ReminderSettingsScreen(
    vm: PlatformsViewModel,
    kind: ReminderKind,
    platform: ContestPlatform = ContestPlatform.LEETCODE,
    onBack: () -> Unit,
) {
    val times: Flow<List<Int>?> = remember(vm, kind, platform) { vm.minutes(kind, platform) }
    val saved by times.collectAsState(initial = null)
    val saving by vm.saving.collectAsState()
    val error by vm.error.collectAsState()
    BackHandler(enabled = saving) { }
    val backInteractions = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxSize().background(AppBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !saving, interactionSource = backInteractions) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = TextPrimary,
                    modifier = Modifier.pressScale(backInteractions, pressedScale = 0.88f))
            }
            Text(stringResource(R.string.reminder_settings), color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        saved?.let { initial ->
            val subtitle = if (platform == ContestPlatform.LEETCODE) kind.subtitle
                else stringResource(R.string.before_platform_contest, platform.displayName)
            ReminderEditor(kind, subtitle, initial, saving, error) { vm.save(kind, it, platform, onBack) }
        }
    }
}

@Composable
private fun ReminderEditor(kind: ReminderKind, subtitle: String, initial: List<Int>, saving: Boolean, error: String?,
    onSave: (List<Int>) -> Unit) {
    var draft by rememberSaveable(kind, stateSaver = listSaver<List<Int>, Int>(
        save = { it }, restore = { it.toList() },
    )) { mutableStateOf(initial.toList()) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var custom by rememberSaveable { mutableStateOf(false) }
    val addInteractions = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformIconTile(kind.icon, size = 50.dp)
                Column {
                    Text(kind.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(subtitle, fontSize = 13.sp, color = PlatformMuted)
                }
            }
            Spacer(Modifier.height(20.dp))
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.fillMaxWidth().background(PlatformSurface, shape).border(1.dp, PlatformOutline, shape)
                .animateContentSize(tween(ControlMotionMillis))
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.reminder_timings), color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp))
                draft.forEachIndexed { index, minutes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val editInteractions = remember { MutableInteractionSource() }
                        val removeInteractions = remember { MutableInteractionSource() }
                        OutlinedButton(onClick = { editing = index }, enabled = !saving,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).pressScale(editInteractions),
                            interactionSource = editInteractions, shape = FieldShape,
                            border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = FieldSurface, contentColor = TextPrimary),
                            contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(painterResource(R.drawable.ic_settings_schedule), null,
                                tint = PlatformAccent, modifier = Modifier.size(17.dp))
                            AnimatedContent(minutes, Modifier.weight(1f).padding(horizontal = 9.dp),
                                transitionSpec = { statusContentMotion() }, label = "Reminder time") { time ->
                                Text(timingLabel(kind, time), fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                            }
                            Icon(Icons.Filled.KeyboardArrowDown, null, tint = PlatformMuted, modifier = Modifier.size(18.dp))
                        }
                        OutlinedButton(onClick = { draft = draft.filterIndexed { i, _ -> i != index } },
                            enabled = !saving, modifier = Modifier.size(48.dp).pressScale(removeInteractions, 0.91f),
                            interactionSource = removeInteractions, shape = FieldShape,
                            border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                            contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Filled.Close, "Remove " + timingLabel(kind, minutes), tint = PlatformMuted,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
                OutlinedButton(onClick = { editing = draft.size },
                    enabled = !saving && draft.size < ReminderSchedule.MAX_REMINDERS,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).pressScale(addInteractions),
                    interactionSource = addInteractions, shape = FieldShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PlatformAccent)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.add_reminder), fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                }
            }
            AnimatedContent(error, transitionSpec = { statusContentMotion() }, label = "Reminder error") { message ->
                message?.let { Text(it, color = DangerLight, modifier = Modifier.padding(top = 12.dp)) }
            }
        }
        Box(Modifier.fillMaxWidth().background(AppBackground)
            .padding(horizontal = 16.dp, vertical = 12.dp)) {
            ReminderButton(stringResource(if (saving) R.string.saving_reminders else R.string.save_reminders), Modifier.fillMaxWidth(), enabled = !saving) {
                onSave(draft.toList())
            }
        }
    }
    editing?.let { index ->
        // Keep the editor's choices stable while the sheet is sliding away.
        val otherTimes = remember(index) { draft.filterIndexed { i, _ -> i != index } }
        val initialTime = remember(index) { draft.getOrNull(index) }
        ReminderSheet(onClose = {
            editing = null
            custom = false
        }) { dismiss ->
            val cancel = { dismiss {} }
            AnimatedContent(custom, transitionSpec = { statusContentMotion() }, label = "Reminder editor sheet") { isCustom ->
                val pick: (Int) -> Unit = { minutes ->
                    if (isCustom == custom && minutes !in otherTimes) {
                        dismiss { draft = (otherTimes + minutes).sortedDescending() }
                    }
                }
                if (isCustom) {
                    CustomReminderContent(kind, initialTime, otherTimes, onClose = cancel, onAdd = pick)
                } else {
                    ReminderPresetContent(kind, otherTimes, onClose = cancel, onCustom = { custom = true }, onPick = pick)
                }
            }
        }
    }
}

@Composable
private fun ReminderPresetContent(kind: ReminderKind, used: List<Int>, onClose: () -> Unit,
    onCustom: () -> Unit, onPick: (Int) -> Unit) {
    Column {
        Text(stringResource(R.string.add_reminder), color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        kind.presets.forEach { minutes ->
            TextButton(onClick = { onPick(minutes) }, enabled = minutes !in used, shape = FieldShape,
                modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = TextPrimary)) {
                Text(timingLabel(kind, minutes), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
            }
            HorizontalDivider(color = PlatformOutline)
        }
        TextButton(onClick = onCustom, modifier = Modifier.fillMaxWidth(), shape = FieldShape,
            contentPadding = PaddingValues(horizontal = 12.dp), colors = ButtonDefaults.textButtonColors(contentColor = PlatformAccent)) {
            Text("Custom.", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
        }
        Spacer(Modifier.height(6.dp))
        ReminderButton("Cancel", Modifier.fillMaxWidth(), secondary = true, onClick = onClose)
    }
}

private enum class TimingUnit(val label: String, val minutes: Int) {
    MINUTES("Minutes", 1), HOURS("Hours", 60), DAYS("Days", 1440),
}

@Composable
private fun CustomReminderContent(kind: ReminderKind, initial: Int?, used: List<Int>,
    onClose: () -> Unit, onAdd: (Int) -> Unit) {
    val quantityLabel = stringResource(R.string.reminder_quantity)
    val units = if (kind == ReminderKind.CONTESTS) TimingUnit.entries else TimingUnit.entries.take(2)
    val initialUnit = units.lastOrNull { initial != null && initial % it.minutes == 0 } ?: TimingUnit.MINUTES
    var unit by rememberSaveable { mutableStateOf(initialUnit) }
    var value by rememberSaveable { mutableStateOf(initial?.div(initialUnit.minutes)?.toString().orEmpty()) }
    var unitMenu by remember { mutableStateOf(false) }
    val unitInteractions = remember { MutableInteractionSource() }
    val arrowRotation = animateFloatAsState(if (unitMenu) 180f else 0f, tween(ControlMotionMillis),
        label = "Reminder unit menu arrow")
    val minutes = value.toIntOrNull()?.takeIf { it in 1..(kind.maxMinutes / unit.minutes) }?.times(unit.minutes)
    Column {
        Text("Custom reminder", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(kind.customSubtitle, color = PlatformMuted, fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = value, onValueChange = { next ->
                if (next.length <= 4 && next.all { it in '0'..'9' }) value = next
            }, singleLine = true, modifier = Modifier.weight(0.36f).heightIn(min = 50.dp)
                .semantics { contentDescription = quantityLabel },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                placeholder = { Text("0") }, shape = FieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Primary, unfocusedBorderColor = Primary,
                    focusedContainerColor = FieldSurface, unfocusedContainerColor = FieldSurface,
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary))
            Box(Modifier.weight(0.64f)) {
                OutlinedButton(onClick = { unitMenu = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).pressScale(unitInteractions),
                    interactionSource = unitInteractions,
                    shape = FieldShape, border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = FieldSurface, contentColor = TextPrimary)) {
                    AnimatedContent(unit, Modifier.weight(1f), transitionSpec = { statusContentMotion() },
                        label = "Reminder unit") { selected ->
                        Text(selected.label, fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                    }
                    Icon(Icons.Filled.KeyboardArrowDown, "Choose unit", tint = PlatformMuted,
                        modifier = Modifier.rotate(arrowRotation.value))
                }
                DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                    units.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = { unit = option; unitMenu = false })
                    }
                }
            }
        }
        val maximum = if (kind == ReminderKind.CONTESTS) "3 days" else "24 hours"
        AnimatedContent(minutes in used, Modifier.padding(top = 14.dp, bottom = 12.dp),
            transitionSpec = { statusContentMotion() }, label = "Custom reminder validation") { duplicate ->
            Text(if (duplicate) "This reminder is already added." else "Maximum lead time: " + maximum,
                color = PlatformMuted, fontSize = 12.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReminderButton("Cancel", Modifier.weight(0.39f), secondary = true, onClick = onClose)
            ReminderButton("Add reminder", Modifier.weight(0.61f), enabled = minutes != null && minutes !in used) {
                minutes?.let(onAdd)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSheet(onClose: () -> Unit, content: @Composable (dismiss: (() -> Unit) -> Unit) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val dismiss: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            closing = true
            action()
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    onClose()
                }
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState,
        containerColor = SheetSurface, contentColor = TextPrimary, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 11.dp).size(46.dp, 4.dp)
                .background(Color(0xFF39475F), RoundedCornerShape(999.dp)))
        }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 19.dp, end = 19.dp, bottom = 16.dp)) { content(dismiss) }
    }
}

@Composable
private fun ReminderButton(label: String, modifier: Modifier, secondary: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 44.dp).pressScale(interactions),
        interactionSource = interactions, shape = FieldShape,
        border = if (secondary) androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline) else null,
        colors = ButtonDefaults.buttonColors(containerColor = if (secondary) FieldSurface else PlatformAccent,
            contentColor = if (secondary) TextPrimary else Color(0xFF17110E))) {
        AnimatedContent(label, transitionSpec = { statusContentMotion() }, label = "Reminder button label") { text ->
            Text(text, fontWeight = FontWeight.Bold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
        }
    }
}

internal fun timingLabel(kind: ReminderKind, minutes: Int, compact: Boolean = false): String = when {
    kind == ReminderKind.CONTESTS && minutes % 1440 == 0 -> {
        val days = minutes / 1440
        days.toString() + if (days == 1) " day" else " days"
    }
    minutes % 60 == 0 -> {
        val hours = minutes / 60
        hours.toString() + when {
            compact -> " hr"
            hours == 1 -> " hour"
            else -> " hours"
        }
    }
    else -> minutes.toString() + " min"
}
