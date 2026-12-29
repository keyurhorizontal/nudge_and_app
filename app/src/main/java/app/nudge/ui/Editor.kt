package app.nudge.ui

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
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
    val original = remember(d.id, d.note) { if (d.note) null else reminders.firstOrNull { it.id == d.id } }
    fun upd(x: Draft) { vm.draft.value = x }
    fun setAt(t: LocalDateTime) = upd(d.copy(at = t.trim(), rule = d.rule?.retimed(t.trim(), s.workMask, s.weekendMask)))

    val dup = vm.duplicateOf(d)
    val sug = if (d.isNew && !d.note && !d.suggestionUsed) vm.suggestion(d.title) else null
    // Recheck when the chosen time arrives while the sheet is open.
    var passed by remember { mutableIntStateOf(0) }
    LaunchedEffect(d.at) {
        val wait = java.time.Duration.between(LocalDateTime.now(), d.at).toMillis()
        if (wait >= 0) { delay(wait + 50); vm.draft.value?.let(vm::freshTime); passed++ }
    }
    // A missed one-off can still be renamed without moving its time; a new or re-timed one must be in the future.
    fun isPast(x: Draft) = x.rule?.firstFrom(x.at) == null && !x.at.isAfter(LocalDateTime.now()) && (x.isNew || original == null || x.at != original.time.trim())
    val past = remember(d, passed) { isPast(d) }
    val canSave = if (d.note) d.title.isNotBlank() || d.body.isNotBlank() else d.title.isNotBlank() && !past && dup == null

    // Swiping down, tapping outside or Back asks first when something typed would be lost.
    val latest by rememberUpdatedState(d)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { v ->
        if (v == SheetValue.Hidden && vm.hasUnsaved(latest)) { vm.closeDraft(); false } else true
    })
    val screenH = LocalConfiguration.current.screenHeightDp

    ModalBottomSheet(
        onDismissRequest = { vm.closeDraft() }, sheetState = sheet,
        containerColor = P.sf, dragHandle = { SheetHandle() }, properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
      BackHandler { vm.closeDraft() }
      // Sheet + keyboard never fill the screen, so home stays visible above. The sheet already sits on top of the
      // keyboard, so its height is taken off here. What doesn't fit scrolls; the Save row is always shown.
      val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
      val share = if (screenH >= 700) .78f else if (screenH >= 480) .84f else .9f
      Column(Modifier.fillMaxWidth().heightIn(max = ((screenH * share).dp - keyboard).coerceAtLeast(150.dp)).imePadding()) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // A done reminder being restored is always a reminder.
            if (d.isNew && d.restoreOf == null) KindSwitch(d.note) { upd(d.copy(note = it)) }
            val focus = remember { FocusRequester() }
            val details = remember { FocusRequester() }
            var tooLong by remember { mutableStateOf(false) }
            BasicTextField(
                value = d.title,
                onValueChange = {
                    // In a note, Enter (or pasting several lines) carries on in the details.
                    if (d.note && it.length > d.title.length && it.length + d.body.length > NOTE_MAX) tooLong = true
                    else if (d.note && '\n' in it) {
                        val rest = it.substringAfter('\n')
                        upd(d.copy(title = it.substringBefore('\n'), body = if (rest.isBlank() || d.body.isBlank()) rest + d.body else rest + "\n" + d.body))
                        details.requestFocus()
                    } else if (d.note || it.length < d.title.length) { tooLong = false; upd(d.copy(title = it, ackDuplicate = false)) }
                    // Text typed as a long note and then switched to a reminder is never cut; it just can't grow.
                    else if (d.title.length <= 200) upd(d.copy(title = it.take(200), ackDuplicate = false))
                },
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, color = P.tx),
                cursorBrush = SolidColor(P.acc), maxLines = if (d.note) 6 else 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (d.note) ImeAction.Next else ImeAction.Done),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = if (d.note) "Note title" else "What to remember" },
                decorationBox = { inner -> Box { if (d.title.isEmpty()) Text(if (d.note) "What happened?" else "Remind me to…", fontSize = 20.sp, color = P.mu); inner() } },
            )
            if (d.isNew) LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }

            if (d.note && tooLong) Label("That is too long for one note, so it was not added.", color = P.miss)
            if (d.note) NoteFields(d, now.toLocalDate(), details, onChange = { tooLong = false; upd(it) }, onTooLong = { tooLong = true }) { sub = Sub.DATE }
            else {
                if (d.body.isNotBlank()) Label("Details are kept only in notes. Switch back to Note to save them.", color = P.warnTx)

                if (sug != null) Pill(
                    "Usually ${fmtTime(sug.timeMin)}" + (RepeatRule.fromJson(sug.rule)?.let { " · " + it.shortLabel(s.workMask, s.weekendMask) } ?: "") +
                        (if (sug.phone != null) " · WhatsApp" else "") + " · use",
                    small = true, bg = P.hl, color = P.tx, leading = Icons.Default.Star,
                ) { vm.applySuggestion(sug) }

                if (dup != null) WarnBox {
                    Text("“${dup.title}” is already set for ${relDayLower(dup.time.toLocalDate())} ${fmtTime(dup.time)}" +
                        (dup.repeat?.let { " · " + it.shortLabel(s.workMask, s.weekendMask) } ?: "") + ".", color = P.warnTx, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Open it", small = true) { vm.openDuplicate(dup) }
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
                    if (chips.isNotEmpty()) Row(Modifier.padding(top = 2.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        chips.forEach { (c, _) ->
                            val sel = picked?.let { (pc, pt) -> pt == d.at.trim() && pc == c }
                                ?: (Quick.isDateOnly(c) && Quick.resolve(c, d.at, s.weekendMask)?.toLocalDate() == d.at.toLocalDate())
                            Pill(Quick.label(c), small = true, selected = sel) {
                                Quick.resolve(c, d.at, s.weekendMask)?.let { t -> picked = c to t.trim(); setAt(t) }
                            }
                        }
                    }
                    if (past) WarnBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${fmtTime(d.at)} ${relDayLower(d.at.toLocalDate())} has passed", color = P.warnTx, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Pill("Move to tomorrow", small = true) {
                                var t = d.at; while (!t.isAfter(LocalDateTime.now())) t = t.plusDays(1); setAt(t)
                            }
                        }
                    }
                }

                // Extras: three small buttons; a set one is filled and shows its value
                val ctx = LocalContext.current
                val toneLabel = remember(d.tone) { d.tone?.let { app.nudge.notify.Tones.label(ctx, it) } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExtraBox(R.drawable.ic_repeat, "Repeat", d.rule?.shortLabel(s.workMask, s.weekendMask)?.substringBefore(" · "), Modifier.weight(1f)) { sub = Sub.REPEAT_LIST }
                    ExtraBox(R.drawable.ic_music, "Tone", toneLabel, Modifier.weight(1f)) { sub = Sub.TONE }
                    ExtraBox(R.drawable.ic_whatsapp, "WhatsApp", d.phone?.let { d.contactName ?: it }, Modifier.weight(1f), tinted = false) { sub = Sub.NUMBER }
                }
            }
        }

        // Always on screen: when it rings, and Save
        val first = d.rule?.firstFrom(d.at) ?: d.at
        val summary: @Composable (Modifier) -> Unit = { m ->
            if (d.note) Column(m) {
                Text("Saved for this date", color = P.mu, fontSize = 12.sp)
                Text("No alert, only a note", color = P.acc, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            }
            else Column(m) {
                Text(if (past) "This time has passed" else "You will be reminded", color = if (past) P.miss else P.mu, fontSize = 12.sp)
                Text("${relDay(first.toLocalDate())} at ${fmtTime(first)}", color = P.acc, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                d.rule?.let { Text("Then " + it.sentence().replaceFirstChar { c -> c.lowercase() }, color = P.mu, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        val save: @Composable () -> Unit = {
            MainButton("Save", enabled = canSave, leading = Icons.Default.Check) {
                if (d.note) vm.saveNote(d)
                else if (!d.isNew && original?.repeat != null) sub = Sub.SCOPE_SAVE else {
                    val x = vm.freshTime(d)
                    if (isPast(x)) passed++ else vm.saveDraft(x)
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), color = P.ln)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (d.isNew) Row(verticalAlignment = Alignment.CenterVertically) { summary(Modifier.weight(1f).padding(end = 10.dp)); save() }
            else if (d.note) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Pill("Delete", leading = Icons.Default.Delete, color = P.miss, outlined = true) { vm.askDeleteNote(d.id) }
                Spacer(Modifier.weight(1f))
                save()
            }
            else {
                summary(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundIcon("Delete", Icons.Default.Delete, tint = P.miss) {
                        original?.let { vm.draft.value = null; vm.confirmDelete.value = it }
                    }
                    Pill("Done", leading = Icons.Default.Check) { vm.draft.value = null; vm.markDone(d.id, original?.at) }
                    Spacer(Modifier.weight(1f))
                    save()
                }
            }
        }
      }
    }

    when (sub) {
        Sub.DATE -> if (d.note) DateTimeSheet(d.day.atStartOfDay(), "Date it happened", dateOnly = true, past = true, onClose = { sub = null }) {
            upd(d.copy(day = it.toLocalDate())); sub = null
        } else DateTimeSheet(d.at, "Date", dateOnly = true, onClose = { sub = null }) {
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
        Sub.SCOPE_SAVE -> ScopeSheet(false, d.title, original?.let { relDayLower(it.time.toLocalDate()) } ?: "", onClose = { sub = null },
            onlyPast = if (d.at.isAfter(LocalDateTime.now())) null else "${fmtTime(d.at)} ${relDayLower(d.at.toLocalDate())} has passed, so it can't ring for this one only.") {
            // Checked again here: the time may arrive while this is open.
            if (!it || d.at.isAfter(LocalDateTime.now())) { sub = null; vm.saveRepeating(d, thisOnly = it) } else passed++
        }
        null -> {}
    }
}

/** Longest note, title and details together. Far more than anyone types; keeps one note from getting too big to read back. */
private const val NOTE_MAX = 100_000

/** Reminder or Note, at the top of the add sheet. */
@Composable
private fun KindSwitch(note: Boolean, onPick: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(P.s2).padding(4.dp).selectableGroup(),
) {
    listOf(false to "Reminder", true to "Note").forEach { (isNote, name) ->
        val on = note == isNote
        Row(
            Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(if (on) P.sel else androidx.compose.ui.graphics.Color.Transparent)
                .selectable(selected = on, role = Role.Tab) { onPick(isNote) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            val c = if (on) P.onSel else P.mu
            if (isNote) Icon(painterResource(R.drawable.ic_note), null, tint = c, modifier = Modifier.size(17.dp))
            else Icon(Icons.Default.Notifications, null, tint = c, modifier = Modifier.size(17.dp))
            Text(name, color = c, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 7.dp))
        }
    }
}

/** Details and the date it happened. No time: a note never rings. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NoteFields(d: Draft, today: LocalDate, focus: FocusRequester, onChange: (Draft) -> Unit, onTooLong: () -> Unit, onPickDate: () -> Unit) {
    // The sheet scrolls, not the text box, so keep the line being typed in view as the text grows.
    var typed by remember { mutableStateOf(TextFieldValue(d.body)) }
    val value = if (typed.text == d.body) typed else TextFieldValue(d.body, TextRange(d.body.length))
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var focused by remember { mutableStateOf(false) }
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(value.selection, layout, focused) {
        val l = layout ?: return@LaunchedEffect
        if (!focused) return@LaunchedEffect
        withFrameNanos {}   // once the taller text has been laid out
        view.bringIntoView(l.getCursorRect(value.selection.end.coerceAtMost(l.layoutInput.text.length)))
    }
    BasicTextField(
        value = value, onValueChange = { v ->
            // Never cuts what is there: an addition that doesn't fit is refused as a whole.
            if (v.text.length > d.body.length && d.title.length + v.text.length > NOTE_MAX) onTooLong()
            else { typed = v; if (v.text != d.body) onChange(d.copy(body = v.text)) }
        },
        onTextLayout = { layout = it },
        textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, color = P.tx), cursorBrush = SolidColor(P.acc),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).bringIntoViewRequester(view).focusRequester(focus).onFocusChanged { focused = it.isFocused }.semantics { contentDescription = "Details" },
        decorationBox = { inner -> Box { if (d.body.isEmpty()) Text("Add details (optional)", fontSize = 15.sp, color = P.mu); inner() } },
    )
    Column {
        PickBox(rememberVectorPainter(Icons.Default.DateRange), "Date", fullDate(d.day), Modifier.fillMaxWidth(), onPickDate)
        Row(Modifier.padding(top = 2.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Today", "Yesterday", "2 days ago").forEachIndexed { i, name ->
                val day = today.minusDays(i.toLong())
                Pill(name, small = true, selected = d.day == day) { onChange(d.copy(day = day)) }
            }
            Pill("Pick a date", small = true, selected = d.day < today.minusDays(2), onClick = onPickDate)
        }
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

/** Small optional setting. Not set: outlined with its name. Set: filled, showing [value]. */
@Composable
private fun ExtraBox(icon: Int, name: String, value: String?, modifier: Modifier, tinted: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val fs = LocalDensity.current.fontScale   // three share one row, so very large text is held back a little here
    Row(
        modifier.heightIn(min = 48.dp).clip(shape).then(if (value != null) Modifier.background(P.s2) else Modifier.border(1.dp, P.ln, shape))
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$name: ${value ?: "not set"}. Tap to change"; role = Role.Button; onClick { onClick(); true } }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), null, tint = if (tinted) P.acc else androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.size(18.dp))
        Text(value ?: name, color = if (value != null) P.tx else P.mu, fontSize = (13 / fs * fs.coerceAtMost(1.1f)).sp,
            fontWeight = if (value != null) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false))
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

/** Standard Android pickers: calendar dialog, then (unless [dateOnly]) the clock dial. [past] = up to today instead of from today. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeSheet(initial: LocalDateTime, title: String = "When", dateOnly: Boolean = false, past: Boolean = false, onClose: () -> Unit, onDone: (LocalDateTime) -> Unit) {
    val today = LocalDate.now()
    var date by remember { mutableStateOf<LocalDate?>(null) }
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = (if (past) minOf(initial.toLocalDate(), today) else maxOf(initial.toLocalDate(), today)).utcMillis(),
        yearRange = if (past) 1950..today.year else today.year..(today.year + 10),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.utcDate().let { if (past) !it.isAfter(today) else !it.isBefore(today) }
            override fun isSelectableYear(year: Int) = if (past) year <= today.year else year >= today.year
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
fun ScopeSheet(delete: Boolean, title: String, whenText: String, onClose: () -> Unit, onlyPast: String? = null, onPick: (thisOnly: Boolean) -> Unit) {
    AlertDialog(onDismissRequest = onClose, containerColor = P.sf,
        title = { Text(if (delete) "Delete repeating reminder?" else "Save repeating reminder", color = P.tx) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = P.mu)
                if (onlyPast != null) Text(onlyPast, color = P.miss, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(enabled = onlyPast == null, onClick = { onPick(true) }) { Text("Only $whenText", color = if (onlyPast == null) P.pr else P.mu.copy(alpha = .5f)) }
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
