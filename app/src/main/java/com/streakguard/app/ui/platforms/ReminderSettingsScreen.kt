package com.streakguard.app.ui.platforms

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streakguard.app.R
import com.streakguard.app.schedule.ReminderKind
import com.streakguard.app.schedule.ReminderSchedule
import com.streakguard.app.ui.theme.AppBackground
import com.streakguard.app.ui.theme.DangerLight
import com.streakguard.app.ui.theme.GeistFontFamily
import com.streakguard.app.ui.theme.Primary
import com.streakguard.app.ui.theme.TextPrimary
import kotlinx.coroutines.flow.Flow

private val FieldSurface = Color(0xFF0D1526)
private val SheetSurface = Color(0xFF141D30)
private val FieldShape = RoundedCornerShape(8.dp)

@Composable
internal fun ReminderSettingsScreen(vm: PlatformsViewModel, kind: ReminderKind, onBack: () -> Unit) {
    val times: Flow<List<Int>?> = remember(vm, kind) { vm.minutes(kind) }
    val saved by times.collectAsState(initial = null)
    val saving by vm.saving.collectAsState()
    val error by vm.error.collectAsState()
    Column(Modifier.fillMaxSize().background(AppBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary) }
            Text("Reminder settings", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        saved?.let { initial ->
            ReminderEditor(kind, initial, saving, error) { vm.save(kind, it, onBack) }
        }
    }
}

@Composable
private fun ReminderEditor(kind: ReminderKind, initial: List<Int>, saving: Boolean, error: String?,
    onSave: (List<Int>) -> Unit) {
    var draft by rememberSaveable(kind) { mutableStateOf(ArrayList(initial)) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var custom by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 116.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlatformIconTile(kind.icon, size = 50.dp)
                Column {
                    Text(kind.title, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(kind.subtitle, fontSize = 13.sp, color = PlatformMuted)
                }
            }
            Spacer(Modifier.height(20.dp))
            val shape = RoundedCornerShape(16.dp)
            Column(Modifier.fillMaxWidth().background(PlatformSurface, shape).border(1.dp, PlatformOutline, shape)
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Reminder timings", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp))
                draft.forEachIndexed { index, minutes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { editing = index }, enabled = !saving,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = FieldShape,
                            border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = FieldSurface, contentColor = TextPrimary),
                            contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(painterResource(R.drawable.ic_settings_schedule), null,
                                tint = PlatformAccent, modifier = Modifier.size(17.dp))
                            Text(timingLabel(kind, minutes), Modifier.weight(1f).padding(horizontal = 9.dp),
                                fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                            Icon(Icons.Filled.KeyboardArrowDown, null, tint = PlatformMuted, modifier = Modifier.size(18.dp))
                        }
                        OutlinedButton(onClick = { draft = ArrayList(draft.filterIndexed { i, _ -> i != index }) },
                            enabled = !saving, modifier = Modifier.size(48.dp), shape = FieldShape,
                            border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                            contentPadding = PaddingValues(0.dp)) {
                            Icon(Icons.Filled.Close, "Remove " + timingLabel(kind, minutes), tint = PlatformMuted,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
                OutlinedButton(onClick = { editing = draft.size },
                    enabled = !saving && draft.size < ReminderSchedule.MAX_REMINDERS,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), shape = FieldShape,
                    border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PlatformAccent)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add reminder", fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                }
            }
            error?.let { Text(it, color = DangerLight, modifier = Modifier.padding(top = 12.dp)) }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(AppBackground)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 56.dp)) {
            ReminderButton(if (saving) "Saving…" else "Save reminders", Modifier.fillMaxWidth(), enabled = !saving) {
                onSave(draft.toList())
            }
        }
    }
    editing?.let { index ->
        val otherTimes = draft.filterIndexed { i, _ -> i != index }
        fun apply(minutes: Int) {
            if (minutes in otherTimes) return
            draft = ArrayList((otherTimes + minutes).sortedDescending())
            editing = null
            custom = false
        }
        if (custom) {
            CustomReminderSheet(kind, draft.getOrNull(index), otherTimes,
                onClose = { editing = null; custom = false }, onAdd = ::apply)
        } else {
            ReminderPresetSheet(kind, otherTimes, onClose = { editing = null },
                onCustom = { custom = true }, onPick = ::apply)
        }
    }
}

@Composable
private fun ReminderPresetSheet(kind: ReminderKind, used: List<Int>, onClose: () -> Unit,
    onCustom: () -> Unit, onPick: (Int) -> Unit) {
    ReminderSheet(onClose) {
        Text("Add reminder", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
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
            Text("Custom…", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
        }
        Spacer(Modifier.height(6.dp))
        ReminderButton("Cancel", Modifier.fillMaxWidth(), secondary = true, onClick = onClose)
    }
}

private enum class TimingUnit(val label: String, val minutes: Int) {
    MINUTES("Minutes", 1), HOURS("Hours", 60), DAYS("Days", 1440),
}

@Composable
private fun CustomReminderSheet(kind: ReminderKind, initial: Int?, used: List<Int>,
    onClose: () -> Unit, onAdd: (Int) -> Unit) {
    val units = if (kind == ReminderKind.CONTESTS) TimingUnit.entries else TimingUnit.entries.take(2)
    val initialUnit = units.lastOrNull { initial != null && initial % it.minutes == 0 } ?: TimingUnit.MINUTES
    var unit by rememberSaveable { mutableStateOf(initialUnit) }
    var value by rememberSaveable { mutableStateOf(initial?.div(initialUnit.minutes)?.toString().orEmpty()) }
    var unitMenu by remember { mutableStateOf(false) }
    val minutes = value.toIntOrNull()?.takeIf { it in 1..(kind.maxMinutes / unit.minutes) }?.times(unit.minutes)
    ReminderSheet(onClose) {
        Text("Custom reminder", color = TextPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(kind.customSubtitle, color = PlatformMuted, fontSize = 13.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = value, onValueChange = { next ->
                if (next.length <= 4 && next.all { it in '0'..'9' }) value = next
            }, singleLine = true, modifier = Modifier.weight(0.36f).height(50.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                placeholder = { Text("0") }, shape = FieldShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Primary, unfocusedBorderColor = Primary,
                    focusedContainerColor = FieldSurface, unfocusedContainerColor = FieldSurface,
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary))
            Box(Modifier.weight(0.64f)) {
                OutlinedButton(onClick = { unitMenu = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    shape = FieldShape, border = androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = FieldSurface, contentColor = TextPrimary)) {
                    Text(unit.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
                    Icon(Icons.Filled.KeyboardArrowDown, "Choose unit", tint = PlatformMuted)
                }
                DropdownMenu(expanded = unitMenu, onDismissRequest = { unitMenu = false }) {
                    units.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = { unit = option; unitMenu = false })
                    }
                }
            }
        }
        val maximum = if (kind == ReminderKind.CONTESTS) "3 days" else "24 hours"
        Text(if (minutes in used) "This reminder is already added." else "Maximum lead time: " + maximum,
            color = PlatformMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp, bottom = 12.dp))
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
private fun ReminderSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetSurface, contentColor = TextPrimary, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 11.dp).size(46.dp, 4.dp)
                .background(Color(0xFF39475F), RoundedCornerShape(999.dp)))
        }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 19.dp, end = 19.dp, bottom = 16.dp), content = content)
    }
}

@Composable
private fun ReminderButton(label: String, modifier: Modifier, secondary: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 44.dp), shape = FieldShape,
        border = if (secondary) androidx.compose.foundation.BorderStroke(1.dp, PlatformOutline) else null,
        colors = ButtonDefaults.buttonColors(containerColor = if (secondary) FieldSurface else PlatformAccent,
            contentColor = if (secondary) TextPrimary else Color(0xFF17110E))) {
        Text(label, fontWeight = FontWeight.Bold, fontFamily = GeistFontFamily, letterSpacing = 0.sp)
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
