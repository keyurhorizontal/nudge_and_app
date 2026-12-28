package app.nudge.ui

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nudge.R
import app.nudge.data.Reminder
import app.nudge.data.ldt
import androidx.compose.ui.text.style.TextOverflow
import app.nudge.domain.*
import app.nudge.notify.Notifier
import app.nudge.notify.whatsAppMessage
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

private enum class Sub { DATE, TIME, REPEAT_LIST, REPEAT, TONE, NUMBER, SCOPE_SAVE }

private fun LocalDateTime.trim() = withSecond(0).withNano(0)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorSheet(vm: AppViewModel, d: Draft) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    var sub by remember { mutableStateOf<Sub?>(null) }
    val original = remember(d.id) { reminders.firstOrNull { it.id == d.id } }
    fun upd(x: Draft) { vm.draft.value = x }
    fun setAt(t: LocalDateTime) = upd(d.copy(at = t.trim(), rule = d.rule?.retimed(t.trim(), s.workMask, s.weekendMask)))

    val dup = vm.duplicateOf(d)
    val sug = if (d.isNew && !d.suggestionUsed) vm.suggestion(d.title) else null
    // A missed one-off can still be renamed without moving its time; a new or re-timed one must be in the future.
    val past = d.rule == null && !d.at.isAfter(LocalDateTime.now()) && (d.isNew || original == null || d.at != original.time.trim())
    val canSave = d.title.isNotBlank() && !past && dup == null

    ModalBottomSheet(
        onDismissRequest = { vm.draft.value = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = P.sf, dragHandle = { SheetHandle() },
    ) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val focus = remember { FocusRequester() }
            BasicTextField(
                value = d.title, onValueChange = { upd(d.copy(title = it.take(200), ackDuplicate = false)) },
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, color = P.tx),
                cursorBrush = SolidColor(P.acc),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "What to remember" },
                decorationBox = { inner -> Box { if (d.title.isEmpty()) Text("Remind me to…", fontSize = 20.sp, color = P.mu); inner() } },
            )
            if (d.isNew) LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }

            if (sug != null) Pill(
                "Usually ${fmtTime(sug.timeMin)}" + (RepeatRule.fromJson(sug.rule)?.let { " · " + it.shortLabel(s.workMask, s.weekendMask) } ?: "") +
                    (if (sug.phone != null) " · WhatsApp" else "") + " · use",
                small = true, bg = P.hl, color = P.tx, leading = Icons.Default.Star,
            ) { vm.applySuggestion(sug) }

            if (dup != null) WarnBox {
                Text("“${dup.title}” is already set for ${relDayLower(dup.time.toLocalDate())} ${fmtTime(dup.time)}" +
                    (dup.repeat?.let { " · " + it.shortLabel(s.workMask, s.weekendMask) } ?: "") + ".", color = P.warnTx, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Open it", small = true) { vm.editDraft(dup) }
                    Pill("Add anyway", small = true) { upd(d.copy(ackDuplicate = true)) }
                }
            }

            // When: two plain boxes, defaults = today + now
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PickBox(rememberVectorPainter(Icons.Default.DateRange), "Date", relDay(d.at.toLocalDate()), Modifier.weight(1f)) { sub = Sub.DATE }
                    PickBox(painterResource(R.drawable.ic_history), "Time", fmtTime(d.at), Modifier.weight(1f)) { sub = Sub.TIME }
                }
                // Quick picks from Settings. Date chips keep the chosen time; time chips light up only if just tapped.
                var picked by remember { mutableStateOf<Pair<String, LocalDateTime>?>(null) }
                val chips = Quick.parse(s.quick).mapNotNull { c -> Quick.resolve(c, d.at, s.weekendMask)?.let { c to it } }
                    .distinctBy { (c, t) -> if (Quick.isDateOnly(c)) t.toLocalDate().toString() else c }
                if (chips.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.forEach { (c, _) ->
                        val sel = picked?.let { (pc, pt) -> pt == d.at.trim() && pc == c }
                            ?: (Quick.isDateOnly(c) && Quick.resolve(c, d.at, s.weekendMask)?.toLocalDate() == d.at.toLocalDate())
                        Pill(Quick.label(c), small = true, selected = sel) {
                            Quick.resolve(c, d.at, s.weekendMask)?.let { t -> picked = c to t.trim(); setAt(t) }
                        }
                    }
                }
                Label("Tap date or time to change. Starts from now.", Modifier.padding(start = 4.dp, top = 6.dp))
                if (past) WarnBox {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${fmtTime(d.at)} ${relDayLower(d.at.toLocalDate())} has passed", color = P.warnTx, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Pill("Move to tomorrow", small = true) {
                            var t = d.at; while (!t.isAfter(LocalDateTime.now())) t = t.plusDays(1); setAt(t)
                        }
                    }
                }
            }

            // Repeat: one row, opens one list
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.s2)
                    .clickable(role = Role.Button) { sub = Sub.REPEAT_LIST }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_repeat), null, tint = P.acc, modifier = Modifier.size(20.dp))
                Text("Repeat", color = P.tx, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Text(d.rule?.shortLabel(s.workMask, s.weekendMask) ?: "Once", color = P.tx, fontWeight = FontWeight.Medium, fontSize = 14.sp,
                    maxLines = 1, modifier = Modifier.widthIn(max = 220.dp))
                Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu)
            }

            // Tone: optional own tone (e.g. louder for medicine); default comes from Settings → Sound
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.s2)
                    .clickable(role = Role.Button) { sub = Sub.TONE }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ctx = LocalContext.current
                Icon(painterResource(R.drawable.ic_music), null, tint = P.acc, modifier = Modifier.size(20.dp))
                Text("Tone", color = P.tx, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp).weight(1f))
                val toneLabel = remember(d.tone) { d.tone?.let { app.nudge.notify.Tones.label(ctx, it) } ?: "Default" }
                Text(toneLabel, color = if (d.tone == null) P.mu else P.tx,
                    fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
                Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu)
            }

            // WhatsApp number
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).border(1.dp, P.ln, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { sub = Sub.NUMBER }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_whatsapp), null, tint = androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(d.phone ?: "Add WhatsApp number", color = P.tx, fontSize = 14.sp)
                    Text(if (d.phone != null) (d.contactName ?: "WhatsApp") else "Optional · from contacts or type", color = P.mu, fontSize = 12.sp)
                }
                if (d.phone != null) RoundIcon("Remove number", Icons.Default.Close, size = 36.dp, border = false) { upd(d.copy(phone = null, contactName = null)) }
                else Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu)
            }

            // Summary in plain words, updates as you pick
            run {
                val first = d.rule?.next(d.at.minusSeconds(1)) ?: d.at
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.hl).padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text("YOU WILL BE REMINDED", color = P.acc, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("${fmtDate(first.toLocalDate())} at ${fmtTime(first)}", color = P.tx, fontWeight = FontWeight.Medium, fontSize = 16.sp, modifier = Modifier.padding(top = 2.dp))
                    d.rule?.let { Text("Then " + it.sentence().replaceFirstChar { c -> c.lowercase() }, color = P.tx, fontSize = 13.sp) }
                    if (d.phone != null) Text("WhatsApp button for ${d.phone}", color = P.tx, fontSize = 13.sp)
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!d.isNew) {
                    RoundIcon("Delete", Icons.Default.Delete, tint = P.miss) {
                        original?.let { vm.draft.value = null; vm.confirmDelete.value = it }
                    }
                    Pill("Done", leading = Icons.Default.Check) { vm.draft.value = null; vm.markDone(d.id) }
                }
                Spacer(Modifier.weight(1f))
                MainButton("Save", enabled = canSave, leading = Icons.Default.Check) {
                    if (!d.isNew && original?.repeat != null) sub = Sub.SCOPE_SAVE else vm.saveDraft(d)
                }
            }
        }
    }

    when (sub) {
        Sub.DATE -> DateTimeSheet(d.at, "Date", dateOnly = true, onClose = { sub = null }) {
            setAt(it.toLocalDate().atTime(d.at.hour, d.at.minute)); sub = null
        }
        Sub.TIME -> TimeDialog(d.at.hour * 60 + d.at.minute, title = "Time · ${relDay(d.at.toLocalDate())}", confirm = "OK",
            isValid = { m -> d.at.toLocalDate().atTime(m / 60, m % 60).isAfter(LocalDateTime.now()) || d.rule != null },
            onClose = { sub = null }) { m -> setAt(d.at.toLocalDate().atTime(m / 60, m % 60)); sub = null }
        Sub.REPEAT_LIST -> RepeatListSheet(d.at, d.rule, s.workMask, s.weekendMask, onClose = { sub = null },
            onPick = { upd(d.copy(rule = it)); sub = null }, onCustom = { sub = Sub.REPEAT })
        Sub.REPEAT -> CustomRepeatSheet(d.at, d.rule, s.workMask, s.weekendMask, onClose = { sub = null }) { r ->
            val first = r.next(LocalDateTime.now()) ?: d.at
            upd(d.copy(rule = r, at = first)); sub = null
        }
        Sub.TONE -> ToneSheet(d.tone, s.tone, perReminder = true, subtitle = d.title.ifBlank { "New reminder" }, onClose = { sub = null }) {
            upd(d.copy(tone = it?.takeIf { t -> t != s.tone })); sub = null
        }
        Sub.NUMBER -> NumberSheet(d, s.countryCode, onClose = { sub = null }) { p, n -> upd(d.copy(phone = p, contactName = n)); sub = null }
        Sub.SCOPE_SAVE -> ScopeSheet(false, d.title, original?.let { relDayLower(it.time.toLocalDate()) } ?: "", onClose = { sub = null }) {
            sub = null; vm.saveRepeating(d, thisOnly = it)
        }
        null -> {}
    }
}

@Composable
private fun PickBox(icon: androidx.compose.ui.graphics.painter.Painter, desc: String, text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(P.s2).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$desc: $text. Tap to change" }.padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, tint = P.acc, modifier = Modifier.size(22.dp))
        Text(text, color = P.tx, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1)
    }
}

/** One list for every repeat choice; "Custom…" opens the full custom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RepeatListSheet(at: LocalDateTime, current: RepeatRule?, work: Int, weekend: Int, onClose: () -> Unit, onPick: (RepeatRule?) -> Unit, onCustom: () -> Unit) {
    val d = at.toLocalDate()
    val rows = listOf(
        Triple("once", "Once|", null as RepeatRule?),
        Triple("daily", "Every day|", RepeatRule.daily(at)),
        Triple("work", maskName(work) + "|work days", RepeatRule.weekDays(at, work, "work")),
        Triple("weekend", maskName(weekend) + "|weekend", RepeatRule.weekDays(at, weekend, "weekend")),
        Triple("weekly", "Every week|on ${DAY_SHORT[d.sunIdx()]}", RepeatRule.weekly(at)),
        Triple("monthly", "Every month|on the ${ordinal(at.dayOfMonth)}", RepeatRule.monthly(at)),
        Triple("yearly", "Every year|${at.dayOfMonth} ${monthShort(at.monthValue)}", RepeatRule.yearly(at)),
    )
    val sel = current?.preset ?: "once"
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = P.sf, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text("Repeat", fontSize = 18.sp, fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.padding(bottom = 6.dp))
            rows.forEach { (key, label, rule) ->
                val (name, hint) = label.split("|")
                RepeatRow(name, hint, selected = sel == key, onClick = { onPick(rule) })
            }
            RepeatRow(if (sel == "custom") current!!.shortLabel(work, weekend) else "Custom…", "", selected = sel == "custom", onClick = onCustom, arrow = true)
            Label("Repeats until you delete it. Custom lets you pick days or every N days.", Modifier.padding(top = 10.dp, bottom = 18.dp))
        }
    }
}

@Composable
private fun RepeatRow(name: String, hint: String, selected: Boolean, arrow: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = P.pr, unselectedColor = P.mu))
        Text(name, color = P.tx, fontSize = 16.sp, modifier = Modifier.padding(start = 14.dp).weight(1f))
        if (hint.isNotEmpty()) Text(hint, color = P.mu, fontSize = 13.sp)
        if (arrow) Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu)
    }
}

/* ------------------------------ Date and time ------------------------------ */

private fun LocalDate.utcMillis() = atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.utcDate(): LocalDate = java.time.Instant.ofEpochMilli(this).atZone(java.time.ZoneOffset.UTC).toLocalDate()

/** Standard Android pickers: calendar dialog, then (unless [dateOnly]) the clock dial. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSheet(initial: LocalDateTime, title: String = "When", dateOnly: Boolean = false, onClose: () -> Unit, onDone: (LocalDateTime) -> Unit) {
    val today = LocalDate.now()
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = maxOf(initial.toLocalDate(), today).utcMillis(),
        yearRange = today.year..(today.year + 10),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !utcTimeMillis.utcDate().isBefore(today)
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    val colors = DatePickerDefaults.colors(containerColor = P.sf, selectedDayContainerColor = P.pr, selectedDayContentColor = P.onPr,
        todayDateBorderColor = P.pr, todayContentColor = P.pr, selectedYearContainerColor = P.pr, selectedYearContentColor = P.onPr)
    val d = date
    if (d == null) DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                val picked = dateState.selectedDateMillis?.utcDate() ?: return@TextButton
                if (dateOnly) onDone(picked.atTime(12, 0)) else date = picked
            }, enabled = dateState.selectedDateMillis != null) { Text(if (dateOnly) "OK" else "Next", color = P.pr) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = P.pr) } },
        colors = colors,
    ) {
        DatePicker(dateState, colors = colors, showModeToggle = true,
            title = { Text(title, color = P.mu, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) })
    }
    else TimeDialog(initial.hour * 60 + initial.minute, title = "${relDay(d)} · pick time", confirm = "Save", back = "Back",
        isValid = { m -> d.atTime(m / 60, m % 60).isAfter(LocalDateTime.now()) },
        onClose = { date = null }) { m -> onDone(d.atTime(m / 60, m % 60)) }
}

/** Standard clock dial (12-hour, AM/PM) with a keyboard toggle to type the time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(
    initial: Int, title: String = "Pick time", confirm: String = "Add", back: String = "Cancel",
    isValid: (Int) -> Boolean = { true }, onClose: () -> Unit, onPick: (Int) -> Unit,
) {
    val state = rememberTimePickerState(initial / 60, initial % 60, is24Hour = false)
    var typing by remember { mutableStateOf(false) }
    val m = state.hour * 60 + state.minute
    val ok = isValid(m)
    val colors = TimePickerDefaults.colors(
        clockDialColor = P.s2, selectorColor = P.pr, containerColor = P.sf,
        timeSelectorSelectedContainerColor = P.hl, timeSelectorSelectedContentColor = P.tx,
        timeSelectorUnselectedContainerColor = P.s2, timeSelectorUnselectedContentColor = P.tx,
        periodSelectorSelectedContainerColor = P.pr, periodSelectorSelectedContentColor = P.onPr,
        periodSelectorUnselectedContentColor = P.tx, periodSelectorBorderColor = P.ln,
    )
    AlertDialog(
        onDismissRequest = onClose, containerColor = P.sf,
        title = { Text(title, color = P.mu, fontSize = 14.sp) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                if (typing) TimeInput(state, colors = colors) else TimePicker(state, colors = colors)
                if (!ok) Text("That time has passed — pick a later one", color = P.miss, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(m) }, enabled = ok) { Text(confirm, color = if (ok) P.pr else P.mu) } },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { typing = !typing }) {
                    Icon(if (typing) Icons.Default.DateRange else Icons.Default.Edit, if (typing) "Use clock" else "Type the time", tint = P.mu)
                }
                TextButton(onClick = onClose) { Text(back, color = P.pr) }
            }
        },
    )
}

/* ------------------------------ Custom repeat ------------------------------ */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomRepeatSheet(start: LocalDateTime, current: RepeatRule?, work: Int, weekend: Int, onClose: () -> Unit, onUse: (RepeatRule) -> Unit) {
    val today = LocalDate.now()
    val startDay = maxOf(start.toLocalDate(), today)
    var r by remember {
        mutableStateOf(
            current?.copy(preset = "custom", startDay = minOf(current.startDay, startDay.toEpochDay()).coerceAtLeast(0))
                ?: RepeatRule(RUnit.WEEK, days = 1 shl startDay.sunIdx(), monthDay = startDay.dayOfMonth, nthDay = startDay.sunIdx(),
                    nth = ((startDay.dayOfMonth - 1) / 7 + 1).coerceAtMost(4), yearMonth = startDay.monthValue, yearDay = startDay.dayOfMonth,
                    times = listOf(start.hour * 60 + start.minute), startDay = startDay.toEpochDay(), preset = "custom")
        )
    }
    var addTime by remember { mutableStateOf(false) }
    var endPick by remember { mutableStateOf(false) }
    val rule = r.copy(startDay = if (r.unit == RUnit.MONTH || r.unit == RUnit.YEAR) minOf(r.startDay, startDay.withDayOfMonth(1).toEpochDay()) else r.startDay)
    val nexts = remember(rule) {
        buildList { var t = LocalDateTime.now(); var f = 0; repeat(3) { val n = rule.next(t, f) ?: return@repeat; add(n); t = n; f++ } }
    }
    val unitWord = when (r.unit) { RUnit.HOUR -> "hour"; RUnit.DAY -> "day"; RUnit.WEEK -> "week"; RUnit.MONTH -> "month"; RUnit.YEAR -> "year" }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = P.sf, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Custom repeat", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = P.tx)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(RUnit.HOUR to "Hour", RUnit.DAY to "Day", RUnit.WEEK to "Week", RUnit.MONTH to "Month", RUnit.YEAR to "Year").forEach { (u, l) ->
                    Pill(l, selected = r.unit == u, small = true) { r = r.copy(unit = u, days = if (u == RUnit.WEEK && r.days == 0) 1 shl startDay.sunIdx() else r.days) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Every", color = P.tx)
                Stepper("${r.every}", what = "often", onMinus = { r = r.copy(every = (r.every - 1).coerceAtLeast(1)) }, onPlus = { r = r.copy(every = (r.every + 1).coerceAtMost(99)) })
                Text(if (r.every > 1) unitWord + "s" else unitWord, color = P.tx)
            }

            when (r.unit) {
                RUnit.HOUR -> Column {
                    Label("Between")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Stepper(fmtTimeShort(r.hourFrom * 60), 56.dp, what = "start", onMinus = { r = r.copy(hourFrom = (r.hourFrom - 1).coerceAtLeast(0)) },
                            onPlus = { r = r.copy(hourFrom = (r.hourFrom + 1).coerceAtMost(r.hourTo - 1)) })
                        Text("to", color = P.mu, fontSize = 12.sp)
                        Stepper(fmtTimeShort(r.hourTo * 60), 56.dp, what = "end", onMinus = { r = r.copy(hourTo = (r.hourTo - 1).coerceAtLeast(r.hourFrom + 1)) },
                            onPlus = { r = r.copy(hourTo = (r.hourTo + 1).coerceAtMost(23)) })
                    }
                }
                RUnit.WEEK -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label("On")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DAY_2.forEachIndexed { i, l -> Pill(l, selected = r.hasDay(i), small = true) { r = r.copy(days = r.days xor (1 shl i)) } }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(maskName(work), selected = r.days == work, small = true) { r = r.copy(days = work) }
                        Pill(maskName(weekend), selected = r.days == weekend, small = true) { r = r.copy(days = weekend) }
                        Pill("Every day", selected = r.days == 0b1111111, small = true) { r = r.copy(days = 0b1111111) }
                    }
                    if (r.days == 0) Text("Pick at least one day", color = P.miss, fontSize = 12.sp)
                }
                RUnit.MONTH -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label("On")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("A date", selected = r.monthMode == MonthMode.DATE, small = true) { r = r.copy(monthMode = MonthMode.DATE) }
                        Pill("A weekday", selected = r.monthMode == MonthMode.NTH, small = true) { r = r.copy(monthMode = MonthMode.NTH) }
                        Pill("Last day", selected = r.monthMode == MonthMode.LAST, small = true) { r = r.copy(monthMode = MonthMode.LAST) }
                    }
                    when (r.monthMode) {
                        MonthMode.DATE -> {
                            DayGrid(31, r.monthDay) { r = r.copy(monthDay = it) }
                            if (r.monthDay > 28) Label("Shorter months use their last day.")
                        }
                        MonthMode.NTH -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(1 to "1st", 2 to "2nd", 3 to "3rd", 4 to "4th", 5 to "Last").forEach { (k, l) -> Pill(l, selected = r.nth == k, small = true) { r = r.copy(nth = k) } }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                DAY_SHORT.forEachIndexed { i, l -> Pill(l, selected = r.nthDay == i, small = true) { r = r.copy(nthDay = i) } }
                            }
                        }
                        MonthMode.LAST -> {}
                    }
                }
                RUnit.YEAR -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label("On")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..12).forEach { m -> Pill(monthShort(m), selected = r.yearMonth == m, small = true) { r = r.copy(yearMonth = m) } }
                    }
                    val max = YearMonth.of(2028, r.yearMonth).lengthOfMonth()
                    DayGrid(max, r.yearDay.coerceAtMost(max)) { r = r.copy(yearDay = it) }
                    if (r.yearMonth == 2 && r.yearDay == 29) Label("Uses 28 Feb when there's no 29th.")
                }
                RUnit.DAY -> {}
            }

            if (r.unit != RUnit.HOUR) Column {
                Label("At")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    r.times.distinct().sorted().forEach { t ->
                        Pill(fmtTime(t) + if (r.times.size > 1) "  ✕" else "", selected = true, small = true,
                            modifier = Modifier.semantics { contentDescription = "Remove ${fmtTime(t)}" }) {
                            if (r.times.size > 1) r = r.copy(times = r.times - t)
                        }
                    }
                    Pill("Add time", small = true, leading = Icons.Default.Add) { addTime = true }
                }
            }

            Column {
                Label("Ends")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Never", selected = r.end == EndMode.NEVER, small = true) { r = r.copy(end = EndMode.NEVER) }
                    Pill(if (r.end == EndMode.DATE) "On ${fmtDate(LocalDate.ofEpochDay(r.endDay))}" else "On a date", selected = r.end == EndMode.DATE, small = true) { endPick = true }
                    Pill(if (r.end == EndMode.COUNT) "After ${r.endCount} times" else "After N times", selected = r.end == EndMode.COUNT, small = true) { r = r.copy(end = EndMode.COUNT) }
                }
                if (r.end == EndMode.COUNT) Stepper("${r.endCount}", what = "times", onMinus = { r = r.copy(endCount = (r.endCount - 1).coerceAtLeast(1)) },
                    onPlus = { r = r.copy(endCount = (r.endCount + 1).coerceAtMost(999)) })
            }

            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.s2).padding(12.dp)) {
                Text(rule.sentence(), color = P.tx, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(if (nexts.isEmpty()) "No upcoming dates" else "Next: " + nexts.joinToString(" · ") { "${fmtDate(it.toLocalDate())} ${fmtTime(it)}" },
                    color = if (nexts.isEmpty()) P.miss else P.acc, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.End) {
                MainButton("Use", enabled = nexts.isNotEmpty(), leading = Icons.Default.Check) { onUse(rule) }
            }
        }
    }
    if (addTime) TimeDialog(r.times.maxOrNull()?.let { (it + 12 * 60) % 1440 } ?: 9 * 60, onClose = { addTime = false }) {
        r = r.copy(times = (r.times + it).distinct()); addTime = false
    }
    if (endPick) DateTimeSheet(LocalDate.now().plusMonths(3).atTime(12, 0), "Ends on", dateOnly = true, onClose = { endPick = false }) {
        r = r.copy(end = EndMode.DATE, endDay = it.toLocalDate().toEpochDay()); endPick = false
    }
}

@Composable
private fun DayGrid(max: Int, selected: Int, onPick: (Int) -> Unit) {
    Column {
        (1..max).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    Box(Modifier.weight(1f).height(36.dp), contentAlignment = Alignment.Center) {
                        if (d != null) Box(
                            Modifier.size(32.dp).clip(CircleShape).background(if (d == selected) P.sel else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable(role = Role.Button) { onPick(d) }.semantics { contentDescription = "Day $d" },
                            contentAlignment = Alignment.Center,
                        ) { Text("$d", fontSize = 12.sp, color = if (d == selected) P.onSel else P.tx) }
                    }
                }
            }
        }
    }
}

/* ------------------------------ WhatsApp number ------------------------------ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NumberSheet(d: Draft, cc: String, onClose: () -> Unit, onSave: (String?, String?) -> Unit) {
    val ctx = LocalContext.current
    var raw by remember { mutableStateOf(d.phone ?: "") }
    var name by remember { mutableStateOf(d.contactName ?: "") }
    val normalized = normalizePhone(raw, cc)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        if (res.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { raw = c.getString(0) ?: ""; name = (c.getString(1) ?: "").substringBefore(' ').ifEmpty { c.getString(1) ?: "" } }
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = P.sf, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("WhatsApp number", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = P.tx)
            Pill("Pick from contacts", leadingRes = R.drawable.ic_contacts, outlined = true) {
                pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            }
            OutlinedTextField(raw, { raw = it.take(25) }, label = { Text("Mobile number") }, singleLine = true,
                placeholder = { Text("05x xxx xxxx") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                supportingText = {
                    Text(when {
                        raw.isBlank() -> "Local numbers get $cc (change in Settings)"
                        normalized == null -> "Enter a full mobile number"
                        else -> "Will send to $normalized"
                    }, color = if (raw.isNotBlank() && normalized == null) P.miss else P.mu)
                }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name in the message (optional)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
            if (normalized != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(P.s2).padding(12.dp)) {
                Label("Message preview")
                Text(whatsAppMessage(ctx, name.ifBlank { null }, d.title.ifBlank { "your task" }, d.at), color = P.tx, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (d.phone != null) Pill("Remove", color = P.miss) { onSave(null, null) }
                Spacer(Modifier.weight(1f))
                MainButton("Save", enabled = normalized != null, leading = Icons.Default.Check) { onSave(normalized, name.trim().ifEmpty { null }) }
            }
        }
    }
}

/* ------------------------------ This one / all ------------------------------ */

@Composable
fun ScopeSheet(delete: Boolean, title: String, whenText: String, onClose: () -> Unit, onPick: (thisOnly: Boolean) -> Unit) {
    AlertDialog(onDismissRequest = onClose, containerColor = P.sf,
        title = { Text(if (delete) "Delete repeating reminder?" else "Save repeating reminder", color = P.tx) },
        text = { Text(title, color = P.mu) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onPick(true) }) { Text("Only $whenText", color = P.pr) }
                TextButton(onClick = { onPick(false) }) { Text("All future", color = P.pr) }
                TextButton(onClick = onClose) { Text("Cancel", color = P.mu) }
            }
        })
}

/* ------------------------------ Later (from notification tap) ------------------------------ */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LaterSheet(vm: AppViewModel, id: Long, occAt: Long) {
    val reminders by vm.reminders.collectAsStateWithLifecycle()
    val r: Reminder? = reminders.firstOrNull { it.id == id }
    val ctx = LocalContext.current
    var pick by remember { mutableStateOf(false) }
    val laterMin = vm.settings.collectAsStateWithLifecycle().value.laterMin
    val reschedule by vm.laterReschedule.collectAsStateWithLifecycle()
    fun close() { vm.laterFor.value = null; vm.laterReschedule.value = false }
    if (r == null) { LaunchedEffect(reminders) { delay(600); if (vm.reminders.value.none { it.id == id }) close() }; return }
    val n = LocalDateTime.now().withSecond(0).withNano(0)
    val opts = buildList {
        listOf(10, 15, 30, 60).forEach { add(Triple(if (it < 60) "$it min" else "1 h", n.plusMinutes(it.toLong()), it)) }
        if (n.toLocalTime() < LocalTime.of(20, 30)) add(Triple("Tonight 9 PM", n.toLocalDate().atTime(21, 0), null))
        add(Triple("Tomorrow 9 AM", n.toLocalDate().plusDays(1).atTime(9, 0), null))
    }
    ModalBottomSheet(onDismissRequest = ::close, containerColor = P.sf, dragHandle = { SheetHandle() }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text(if (reschedule) "Reschedule" else "Remind me again", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = P.tx)
                Text(if (reschedule) "${r.title} · was ${fmtTime(occAt.ldt())}" else r.title, color = P.mu, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ButtonGroup(opts.take(4).map { it.first }, highlight = opts.indexOfFirst { it.third == laterMin }) { i ->
                val (_, t, m) = opts[i]; close(); vm.snooze(id, t, m)
            }
            ButtonGroup(opts.drop(4).map { it.first }) { i ->
                val (_, t, m) = opts[4 + i]; close(); vm.snooze(id, t, m)
            }
            Pill("Pick date & time", leading = Icons.Default.DateRange) { pick = true }
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.repeat != null) Pill("Skip this time", color = P.miss) {
                    close()
                    if (r.at == occAt) vm.skipOccurrence(id) else { Notifier.cancel(ctx, id); vm.say("Skipped") }
                }
                Spacer(Modifier.weight(1f))
                Pill("Done", leading = Icons.Default.Check, selected = true) { close(); vm.markDoneOccurrence(id, occAt) }
            }
        }
    }
    if (pick) DateTimeSheet(n.plusHours(1), if (reschedule) "Reschedule" else "Remind me again", onClose = { pick = false }) { pick = false; close(); vm.snooze(id, it) }
}

/** Connected buttons (Material 3 Expressive button group): round outer ends, tight inner corners. */
@Composable
fun ButtonGroup(labels: List<String>, highlight: Int = -1, onClick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { i, l ->
            val shape = RoundedCornerShape(
                topStart = if (i == 0) 26.dp else 8.dp, bottomStart = if (i == 0) 26.dp else 8.dp,
                topEnd = if (i == labels.lastIndex) 26.dp else 8.dp, bottomEnd = if (i == labels.lastIndex) 26.dp else 8.dp)
            val on = i == highlight
            Box(Modifier.weight(1f).height(52.dp).clip(shape).then(if (on) Modifier.primaryFill() else Modifier.background(if (P.dark) P.s2 else P.okBg))
                .clickable(role = Role.Button) { onClick(i) }, contentAlignment = Alignment.Center) {
                Text(l, color = if (on) P.onPr else if (P.dark) P.tx else P.okTx, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}
