package app.nudge.ui

import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.selectable
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.nudge.BuildConfig
import app.nudge.R
import app.nudge.data.DoneItem
import app.nudge.data.ldt
import app.nudge.data.BackupStatus
import app.nudge.data.millis
import app.nudge.domain.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
private fun TopBar(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon("Back", Icons.Default.ArrowBack, border = false, onClick = onBack)
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.weight(1f).padding(start = 6.dp))
        trailing()
    }
}

/** Matched words get an accent underline. */
@Composable
private fun highlighted(title: String, hits: Set<String>): AnnotatedString = buildAnnotatedString {
    Regex("\\S+|\\s+").findAll(title).forEach { m ->
        val w = words(m.value).firstOrNull()
        if (w != null && w in hits) withStyle(SpanStyle(fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)) { append(m.value) }
        else append(m.value)
    }
}

/* ------------------------------ Search ------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(vm: AppViewModel) {
    val list by vm.reminders.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var q by rememberSaveableString()
    var f by remember { mutableStateOf("All") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }

    val rs = remember(list, q, f) {
        if (f == "Done") emptyList() else list.filter { f == "All" || (f == "Repeating" && it.rule != null) || (f == "WhatsApp" && it.phone != null) }
            .map { it to fuzzy(q, it.title, (it.repeat?.shortLabel(s.workMask, s.weekendMask) ?: "") + " " + (it.phone ?: "").filter(Char::isDigit)) }
            .filter { it.second.score > 0 }.sortedWith(compareByDescending<Pair<app.nudge.data.Reminder, Match>> { it.second.score }.thenBy { it.first.at })
    }
    val ds = remember(done, q, f) {
        if (f != "All" && f != "Done") emptyList() else done.map { it to fuzzy(q, it.title) }.filter { it.second.score > 0 }.sortedByDescending { it.second.score }
    }

    androidx.activity.compose.BackHandler { vm.screen.value = Screen.HOME }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Repeating", "WhatsApp", "Done").forEach { Pill(it, selected = f == it, small = true) { f = it } }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            if (rs.isNotEmpty()) item { Label("Reminders", Modifier.padding(bottom = 6.dp)) }
            items(rs, key = { "r" + it.first.id }) { (r, m) ->
                Box(Modifier.padding(bottom = 6.dp)) {
                    ReminderRow(r, r.at <= now.millis(), true, now, s.workMask, s.weekendMask, false,
                        Modifier.clickable { vm.editDraft(r) }, { vm.markDone(r.id) },
                        titleText = { Text(highlighted(r.title, m.hits), color = P.tx, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) })
                }
            }
            if (ds.isNotEmpty()) item { Label("Done", Modifier.padding(top = 8.dp, bottom = 6.dp)) }
            items(ds, key = { "d" + it.first.id }) { (d, m) -> DoneRow(d, m.hits, true) { vm.restoreFromHistory(d) } }
            if (rs.isEmpty() && ds.isEmpty()) item {
                val what = when (f) { "All" -> ""; "WhatsApp" -> "WhatsApp "; else -> f.lowercase() + " " }
                Text(if (q.isBlank()) "No ${what}reminders yet" else "No ${what}reminders match “$q”", color = P.mu,
                    modifier = Modifier.fillMaxWidth().padding(top = 40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp)).background(P.s2).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = P.mu, modifier = Modifier.size(22.dp))
                BasicTextField(q, { q = it }, singleLine = true, textStyle = TextStyle(color = P.tx, fontSize = 15.sp), cursorBrush = SolidColor(P.acc),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.weight(1f).padding(start = 12.dp).focusRequester(focus).semantics { contentDescription = "Search reminders" },
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (q.isEmpty()) Text("Search reminders", color = P.mu, fontSize = 15.sp); inner() } })
                RoundIcon("Close search", Icons.Default.Close, tint = P.mu, border = false) { vm.screen.value = Screen.HOME }
            }
        }
    }
}

@Composable
private fun rememberSaveableString() = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

@Composable
private fun DoneRow(d: DoneItem, hits: Set<String>, showDay: Boolean, onRestore: () -> Unit) {
    val t = d.doneAt.ldt()
    Row(
        Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.sf).border(1.dp, P.ln, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(P.s2), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, null, tint = P.mu, modifier = Modifier.size(14.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(highlighted(d.title, hits), color = P.mu, fontSize = 14.sp, textDecoration = TextDecoration.LineThrough, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Done " + (if (showDay) relDayLower(t.toLocalDate()) + " " else "") + fmtTime(t), color = P.mu, fontSize = 12.sp)
        }
        Pill("Restore", small = true, outlined = true, leadingRes = R.drawable.ic_undo, onClick = onRestore)
    }
}

/* ------------------------------ History ------------------------------ */

@Composable
fun HistoryScreen(vm: AppViewModel) {
    val done by vm.done.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Done", { vm.screen.value = Screen.HOME }) {
            if (done.isNotEmpty()) Pill("Clear all", small = true) { vm.clearHistory() }
        }
        Label("Done items clear after 30 days. Restore puts one back as a new reminder.", Modifier.padding(horizontal = 16.dp))
        if (done.isEmpty()) Text("Nothing done yet.", color = P.mu, modifier = Modifier.fillMaxWidth().padding(top = 60.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp)) {
            done.groupBy { it.doneAt.ldt().toLocalDate() }.forEach { (day, items) ->
                item(key = "h$day") { Label(relDay(day), Modifier.padding(top = 8.dp, bottom = 6.dp)) }
                items(items, key = { it.id }) { d -> DoneRow(d, emptySet(), false) { vm.restoreFromHistory(d) } }
            }
        }
    }
}

/* ------------------------------ Settings ------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editTpl by remember { mutableStateOf(false) }
    var editCc by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var toneSheet by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val resume = resumeTick()

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(vm.exportJson().toByteArray()) } }.isSuccess
            if (ok) app.nudge.data.BackupStatus.recordExport(ctx)
            refresh++
            vm.say(if (ok) "Backup file saved" else "Couldn't save the file")
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirmImport = runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() }.getOrNull()
            ?: run { vm.say("Couldn't read that file"); null }
    }

    // Live status, re-read when you come back from Android settings.
    val pm = ctx.getSystemService(PowerManager::class.java)
    val notifOn = remember(resume) { ctx.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled() }
    val exact = remember(resume) { app.nudge.notify.AlarmScheduler.canExact(ctx) }
    val battery = remember(resume) { pm.isIgnoringBatteryOptimizations(ctx.packageName) }
    val backup = remember(resume, refresh) { app.nudge.data.BackupStatus.read(ctx) }
    val alertsFix = listOf(notifOn, exact, battery).count { !it }
    val backupFix = backup.kind == app.nudge.data.BackupStatus.Kind.OLD || backup.kind == app.nudge.data.BackupStatus.Kind.FULL

    val tabs = listOf(
        SetTab("Reminders", "How reminders behave", R.drawable.ic_alarm),
        SetTab("Sound", "What you hear and feel", R.drawable.ic_music),
        SetTab("WhatsApp", "Message sent from the reminder", R.drawable.ic_chat),
        SetTab("Alerts", "So reminders ring on time", null, dot = alertsFix > 0),
        SetTab("Look", "Theme", R.drawable.ic_contrast),
        SetTab("Backup", "Keep your reminders safe", R.drawable.ic_backup, dot = backupFix),
    )

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Settings", { vm.screen.value = Screen.HOME })
        Row(Modifier.weight(1f).navigationBarsPadding()) {
            // Left: groups
            Column(Modifier.width(88.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tabs.forEachIndexed { i, t -> RailItem(t, i == tab) { tab = i } }
                Spacer(Modifier.weight(1f))
                Text("nudge ${BuildConfig.VERSION_NAME}", color = P.mu, fontSize = 11.sp, modifier = Modifier.padding(top = 16.dp))
            }
            VerticalDivider(color = P.ln.copy(alpha = .6f))
            // Right: only the chosen group
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                Text(tabs[tab].name, color = P.tx, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(tabs[tab].desc, color = P.mu, fontSize = 12.5.sp, modifier = Modifier.padding(bottom = 4.dp))
                when (tab) {
                    0 -> {
                        Label("Later button", Modifier.padding(top = 14.dp, bottom = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            app.nudge.data.SettingsStore.SNOOZES.forEach { m -> Pill(app.nudge.notify.Notifier.laterLabel(m), selected = s.laterMin == m, small = true) { vm.saveSettings(s.copy(laterMin = m)) } }
                        }
                        Label("Ring again if I ignore it", Modifier.padding(top = 10.dp, bottom = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "Off", 1 to "Once after 10 min", 2 to "Every 10 min until done").forEach { (v, l) ->
                                Pill(l, selected = s.reRing == v, small = true) { vm.saveSettings(s.copy(reRing = v)) }
                            }
                        }
                        Label("Work week", Modifier.padding(top = 10.dp, bottom = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill("Sun–Thu", selected = s.workMask == RepeatRule.SUN_THU, small = true,
                                modifier = Modifier.semantics { contentDescription = "Sunday to Thursday, weekend Friday and Saturday" }) {
                                vm.saveSettings(s.copy(workMask = RepeatRule.SUN_THU, weekendMask = RepeatRule.FRI_SAT))
                            }
                            Pill("Mon–Fri", selected = s.workMask == 0b0111110, small = true,
                                modifier = Modifier.semantics { contentDescription = "Monday to Friday, weekend Saturday and Sunday" }) {
                                vm.saveSettings(s.copy(workMask = 0b0111110, weekendMask = 0b1000001))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        QuickChipsSetting(s.quick) { vm.saveSettings(s.copy(quick = it)) }
                        SetCard(Modifier.padding(top = 12.dp)) {
                            SettingSwitch("Smart suggestions", "Learns your usual times, repeats and numbers", s.smart) { vm.saveSettings(s.copy(smart = it)) }
                        }
                    }
                    1 -> {
                        val changed = remember(s.tone, s.vibrate, resume) { app.nudge.notify.Tones.changedInAndroid(ctx, s.tone, s.vibrate) }
                        val toneLabel = remember(s.tone) { app.nudge.notify.Tones.label(ctx, s.tone) }
                        SetCard(Modifier.padding(top = 12.dp)) {
                            SetRow("Reminder tone", if (changed) "Changed in Android settings. Picking here resets it." else "Default for all reminders",
                                toneLabel, iconRes = R.drawable.ic_music) { toneSheet = true }
                        }
                        Label("Vibrate", Modifier.padding(top = 14.dp, bottom = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0 to "Off", 1 to "Short", 2 to "Long").forEach { (v, l) -> Pill(l, selected = s.vibrate == v, small = true) { vm.saveSettings(s.copy(vibrate = v)) } }
                        }
                        Note("Tip: give one reminder its own tone from its edit sheet, e.g. a louder one for medicine.")
                    }
                    2 -> {
                        Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(P.sf)
                            .clickable(role = Role.Button) { editTpl = true }.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Label("Message · tap to edit")
                            Text(s.template, color = P.tx, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        Label("Preview", Modifier.padding(top = 14.dp, bottom = 4.dp))
                        Text(fillTemplate(s.template, "Ahmed", "Call about the car service", "tomorrow", "10:00 AM"), color = P.mu, fontSize = 13.sp)
                        SetCard(Modifier.padding(top = 12.dp)) {
                            SetRow("Country code", "For numbers without +", s.countryCode) { editCc = true }
                        }
                    }
                    3 -> {
                        SetCard(Modifier.padding(top = 12.dp)) {
                            SetRow("Notifications", if (notifOn) "Allowed" else "Off. Reminders can't ring.", if (notifOn) "On" else "Fix", status = notifOn) {
                                ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                            }
                            HorizontalDivider(color = P.ln.copy(alpha = .5f))
                            SetRow("Exact alarms", "Rings at the exact minute", if (exact) "On" else "Fix", status = exact) {
                                if (Build.VERSION.SDK_INT >= 31) runCatching {
                                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
                                }
                            }
                            HorizontalDivider(color = P.ln.copy(alpha = .5f))
                            SetRow("Battery", if (battery) "Unrestricted" else "Limited can delay reminders", if (battery) "On" else "Fix", status = battery) {
                                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                            }
                        }
                        if (alertsFix > 0) Note(if (alertsFix == 1) "1 setting needs a fix. Your phone may delay or block reminders until it's done."
                            else "$alertsFix settings need a fix. Your phone may delay or block reminders until they're done.")
                    }
                    4 -> Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "System", 1 to "Light", 2 to "Dark").forEach { (v, l) ->
                            ThemeTile(l, v, s.theme == v, Modifier.weight(1f)) { vm.saveSettings(s.copy(theme = v)) }
                        }
                    }
                    else -> BackupPanel(backup, onExport = { export.launch("nudge-backup-${LocalDate.now()}.json") },
                        onImport = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
                }
            }
        }
    }

    if (toneSheet) ToneSheet(s.tone, s.tone, perReminder = false, subtitle = "Plays at your phone's notification volume",
        onClose = { toneSheet = false }) { picked -> toneSheet = false; if (picked != null) vm.saveSettings(s.copy(tone = picked)) }
    if (editTpl) TemplateDialog(s.template, onClose = { editTpl = false }) { vm.saveSettings(s.copy(template = it)); editTpl = false }
    if (editCc) {
        var v by remember { mutableStateOf(s.countryCode) }
        val ok = Regex("^\\+?\\d{1,4}$").matches(v.trim())
        AlertDialog(onDismissRequest = { editCc = false }, containerColor = P.sf,
            title = { Text("Country code", fontSize = 16.sp, color = P.tx) },
            text = {
                OutlinedTextField(v, { v = it.take(5) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    supportingText = { Text(if (ok) "Used when a number starts with 0" else "Like +966", color = if (ok) P.mu else P.miss) })
            },
            confirmButton = { TextButton(enabled = ok, onClick = { vm.saveSettings(s.copy(countryCode = "+" + v.filter(Char::isDigit))); editCc = false }) { Text("Save", color = P.acc) } },
            dismissButton = { TextButton(onClick = { editCc = false }) { Text("Cancel", color = P.mu) } })
    }
    confirmImport?.let { text ->
        AlertDialog(onDismissRequest = { confirmImport = null }, containerColor = P.sf,
            title = { Text("Replace with this backup?", fontSize = 16.sp, color = P.tx) },
            text = { Text("Your current reminders and history will be replaced by the file's contents.", color = P.mu) },
            confirmButton = { TextButton(onClick = { vm.importJson(text); confirmImport = null }) { Text("Replace", color = P.miss) } },
            dismissButton = { TextButton(onClick = { confirmImport = null }) { Text("Cancel", color = P.mu) } })
    }
}

private data class SetTab(val name: String, val desc: String, val icon: Int?, val dot: Boolean = false)

@Composable
private fun RailItem(t: SetTab, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(80.dp).clip(RoundedCornerShape(16.dp)).selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { if (t.dot) stateDescription = "Needs a fix" }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Box(Modifier.size(56.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(if (selected) P.hl else Color.Transparent),
                contentAlignment = Alignment.Center) {
                val tint = if (selected) P.acc else P.mu
                if (t.icon != null) Icon(painterResource(t.icon), null, tint = tint, modifier = Modifier.size(22.dp))
                else Icon(Icons.Default.Notifications, null, tint = tint, modifier = Modifier.size(22.dp))
            }
            if (t.dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 12.dp).size(8.dp).clip(CircleShape).background(P.miss))
        }
        Text(t.name, color = if (selected) P.tx else P.mu, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(top = 4.dp), maxLines = 1)
    }
}

@Composable
private fun SetCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(P.sf), content = content)

/** Card row: title + small sub, value on the right. [status] colours the value green (true) or red (false). */
@Composable
private fun SetRow(title: String, sub: String, value: String, status: Boolean? = null, iconRes: Int? = null, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (iconRes != null) Icon(painterResource(iconRes), null, tint = P.acc, modifier = Modifier.padding(end = 10.dp).size(20.dp))
    Column(Modifier.weight(1f)) {
        Text(title, color = P.tx, fontSize = 15.sp)
        Text(sub, color = P.mu, fontSize = 12.sp, lineHeight = 15.sp)
    }
    Text(value, color = when (status) { true -> P.wa; false -> P.miss; null -> P.mu }, fontSize = 13.sp,
        fontWeight = if (status != null) FontWeight.Medium else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 8.dp).widthIn(max = 110.dp))
    Icon(Icons.Default.KeyboardArrowRight, null, tint = P.mu, modifier = Modifier.size(20.dp))
}

@Composable
private fun Note(text: String) = Text(text, color = P.warnTx, fontSize = 12.5.sp, lineHeight = 17.sp,
    modifier = Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.warnBg).padding(horizontal = 12.dp, vertical = 10.dp))

@Composable
private fun ThemeTile(label: String, v: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val light = Color(0xFFFBF8F3); val dark = Color(0xFF0B0B0D)
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).border(if (selected) 2.dp else 1.dp, if (selected) P.acc else P.ln, RoundedCornerShape(14.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, P.ln, RoundedCornerShape(8.dp))
            .background(when (v) { 1 -> light; 2 -> dark; else -> Color.Transparent }),
        ) {
            if (v == 0) Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(light)); Box(Modifier.weight(1f).fillMaxHeight().background(dark))
            }
        }
        Text(label, color = P.tx, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Backup status (from [app.nudge.data.BackupStatus]) + manual file export / import. */
@Composable
private fun BackupPanel(b: app.nudge.data.BackupStatus.Status, onExport: () -> Unit, onImport: () -> Unit) {
    val ctx = LocalContext.current
    fun stamp(t: Long) = t.ldt().let { "${relDay(it.toLocalDate())}, ${fmtTime(it)}" }
    val (title, sub) = when (b.kind) {
        BackupStatus.Kind.OK -> "Backed up" to stamp(b.last!!)
        BackupStatus.Kind.WAITING -> "Waiting for first backup" to "Runs at night, when charging on Wi-Fi"
        BackupStatus.Kind.OLD -> (if (b.last != null) "Not backed up for ${b.days} days" else "No backup yet") to (b.last?.let { "Last: " + stamp(it) } ?: "Nothing has been backed up to Google yet")
        BackupStatus.Kind.FULL -> "Backup failed" to "Google storage is full"
    }
    val bad = b.kind == BackupStatus.Kind.OLD || b.kind == BackupStatus.Kind.FULL
    val (bg, fg, mark) = when {
        b.kind == BackupStatus.Kind.OK -> Triple(P.okBg, P.wa, "✓")
        bad -> Triple(P.missBg, P.miss, "!")
        else -> Triple(P.s2, P.mu, "…")
    }
    Row(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(bg)
        .semantics(mergeDescendants = true) {}.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(fg), contentAlignment = Alignment.Center) {
            Text(mark, color = bg, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = if (bad) P.miss else P.tx, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = P.mu, fontSize = 12.5.sp)
        }
    }
    if (bad) {
        Note(if (b.kind == BackupStatus.Kind.FULL) "Free up space in Google One. Your reminders are still safe on this phone."
            else "Check “Backup by Google One” is on, then charge on Wi-Fi tonight.")
        Pill("Open backup settings", outlined = true, modifier = Modifier.padding(top = 4.dp)) { openBackupSettings(ctx) }
    }
    SetCard(Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Google backup", color = P.tx, fontSize = 15.sp)
                Text("Automatic, about once a day", color = P.mu, fontSize = 12.sp)
            }
            Text(when (b.kind) { BackupStatus.Kind.OK -> "On"; BackupStatus.Kind.WAITING -> "Pending"; else -> "Check" }, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                color = when (b.kind) { BackupStatus.Kind.OK -> P.wa; BackupStatus.Kind.WAITING -> P.mu; else -> P.miss })
        }
        HorizontalDivider(color = P.ln.copy(alpha = .5f))
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("Last export to file", color = P.tx, fontSize = 15.sp)
            Text(b.lastExport?.let(::stamp) ?: "Never", color = P.mu, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    MainButton("Export to file", leading = null, onClick = onExport)
    Pill("Import from file", outlined = true, modifier = Modifier.fillMaxWidth(), onClick = onImport)
    Text("Import replaces current reminders and history.", color = P.mu, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
}

/** Google's backup screen when it exists, else Android's own settings. */
private fun openBackupSettings(ctx: android.content.Context) {
    val tries = listOf(
        Intent().setClassName("com.google.android.gms", "com.google.android.gms.backup.component.BackupSettingsActivity"),
        Intent(Settings.ACTION_PRIVACY_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    tries.firstOrNull { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

/** Bumps every time the screen comes back to the front (e.g. from Android settings). */
@Composable
fun resumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    return tick
}

@Composable
private fun SettingSwitch(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) { Text(title, color = P.tx); Text(sub, color = P.mu, fontSize = 12.sp) }
    Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = P.pr, checkedThumbColor = P.onPr, checkedBorderColor = P.pr).let {
        if (P.dark) it.copy(uncheckedTrackColor = P.s2, uncheckedThumbColor = P.mu, uncheckedBorderColor = P.ln) else it })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateDialog(initial: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var t by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial)) }
    AlertDialog(onDismissRequest = onClose, containerColor = P.sf,
        title = { Text("WhatsApp message", fontSize = 16.sp, color = P.tx) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(t, { t = it }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Label("Tap to insert")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("{name}" to "Name", "{task}" to "Task", "{date}" to "Date", "{time}" to "Time").forEach { (tok, l) ->
                        Pill("+ $l", small = true) {
                            val sel = t.selection
                            val nt = t.text.substring(0, sel.start) + tok + t.text.substring(sel.end)
                            t = androidx.compose.ui.text.input.TextFieldValue(nt, TextRange(sel.start + tok.length))
                        }
                    }
                }
                Text("Preview: " + fillTemplate(t.text, "Ahmed", "Call about the car service", "tomorrow", "10:00 AM"), color = P.mu, fontSize = 12.sp)
                if (!t.text.contains("{task}")) Text("Tip: add Task so the message says what it's about.", color = P.warnTx, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(enabled = t.text.isNotBlank(), onClick = { onSave(t.text.trim()) }) { Text("Save", color = P.acc) } },
        dismissButton = {
            Row {
                TextButton(onClick = { t = androidx.compose.ui.text.input.TextFieldValue(DEFAULT_TEMPLATE) }) { Text("Reset", color = P.mu) }
                TextButton(onClick = onClose) { Text("Cancel", color = P.mu) }
            }
        })
}

@OptIn(ExperimentalLayoutApi::class)
/** Settings → which quick-pick chips show under Date/Time, in order. Tap × to remove, + to add, or build your own. */
@Composable
private fun QuickChipsSetting(value: String, onChange: (String) -> Unit) {
    val list = Quick.parse(value)
    Label("Quick picks in the editor")
    if (list.isEmpty()) Text("None. Add some below.", color = P.mu, fontSize = 12.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { c ->
            Pill(Quick.label(c) + "  ×", selected = true, small = true,
                modifier = Modifier.semantics { contentDescription = "Remove ${Quick.label(c)}" }) { onChange(Quick.join(list - c)) }
        }
    }
    val left = Quick.PRESETS.filter { it !in list }
    if (left.isNotEmpty()) {
        Label("Add", Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            left.forEach { c -> Pill("+ " + Quick.label(c), small = true, outlined = true) { onChange(Quick.join(list + c)) } }
        }
    }
    // Your own: In N min / hours / days
    var n by remember { mutableIntStateOf(2) }
    var unit by remember { mutableStateOf('h') }
    val max = when (unit) { 'm' -> 720; 'h' -> 72; else -> 365 }
    Label("Make your own", Modifier.padding(top = 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("In", color = P.tx)
        Stepper("$n", what = "amount", onMinus = { n = (n - (if (unit == 'm') 5 else 1)).coerceAtLeast(1) },
            onPlus = { n = (n + (if (unit == 'm') 5 else 1)).coerceAtMost(max) })
    }
    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf('m' to "min", 'h' to "hours", 'd' to "days").forEach { (u, l) -> Pill(l, selected = unit == u, small = true) { unit = u; n = n.coerceAtMost(when (u) { 'm' -> 720; 'h' -> 72; else -> 365 }) } }
        val code = "$unit$n"
        Pill("Add “${Quick.label(code)}”", small = true, leading = Icons.Default.Add, bg = P.acc, color = P.bg) {
            if (code !in list) onChange(Quick.join(list + code))
        }
    }
    if (list.isNotEmpty() && Quick.join(list) != Quick.DEFAULT)
        Text("Reset to default", color = P.acc, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onChange(Quick.DEFAULT) })
}
