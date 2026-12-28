package app.nudge.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.nudge.R
import app.nudge.data.Reminder
import app.nudge.data.ldt
import app.nudge.data.millis
import androidx.compose.runtime.saveable.rememberSaveable
import app.nudge.domain.*
import app.nudge.notify.EXTRA_AT
import app.nudge.notify.EXTRA_ID
import app.nudge.notify.Notifier
import java.time.LocalDateTime
import android.app.NotificationManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Image
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.unit.Dp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifier.ensureChannel(this)
        handle(intent)
        setContent {
            val s by vm.settings.collectAsStateWithLifecycle()
            val dark = when (s.theme) { 1 -> false; 2 -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bar = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            NudgeTheme(s.theme) { App(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == ACTION_LATER) {
            val id = i.getLongExtra(EXTRA_ID, -1)
            if (id > 0) { vm.screen.value = Screen.HOME; vm.laterReschedule.value = false; vm.laterFor.value = id to i.getLongExtra(EXTRA_AT, 0) }
        }
    }

    companion object { const val ACTION_LATER = "app.nudge.OPEN_LATER" }
}

@Composable
fun App(vm: AppViewModel) {
    val screen by vm.screen.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val later by vm.laterFor.collectAsStateWithLifecycle()
    val confirm by vm.confirmDelete.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val store = remember { app.nudge.data.SettingsStore.get(ctx) }
    var onboarded by rememberSaveable { mutableStateOf(store.onboarded) }

    LaunchedEffect(Unit) {
        for (t in vm.toasts) {
            snack.currentSnackbarData?.dismiss()
            val hasUndo = t.undo != null || t.onUndo != null
            val r = snack.showSnackbar(t.text, actionLabel = if (hasUndo) "Undo" else null, duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) { t.onUndo?.invoke() ?: t.undo?.let { vm.undo(it) } }
        }
    }

    if (!onboarded) { Welcome { store.onboarded = true; onboarded = true }; return }

    Box(Modifier.fillMaxSize().background(P.bg)) {
        when (screen) {
            Screen.HOME -> HomeScreen(vm)
            Screen.SEARCH -> SearchScreen(vm)
            Screen.HISTORY -> HistoryScreen(vm)
            Screen.SETTINGS -> SettingsScreen(vm)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)) {
            Snackbar(it, containerColor = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                actionColor = MaterialTheme.colorScheme.inversePrimary, shape = RoundedCornerShape(16.dp))
        }
    }
    draft?.let { EditorSheet(vm, it) }
    later?.let { (id, at) -> LaterSheet(vm, id, at) }
    confirm?.let { DeleteDialog(vm, it) }
    BackHandler(screen != Screen.HOME) { vm.screen.value = Screen.HOME }
}

/* ------------------------------ First open ------------------------------ */

@Composable
private fun Welcome(onDone: () -> Unit) {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onDone() }
    Column(Modifier.fillMaxSize().background(P.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
      Column(Modifier.weight(1f)) {
        Image(painterResource(R.drawable.welcome_art), null, contentScale = ContentScale.Crop,
            modifier = Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally).weight(1f, fill = false)
                .aspectRatio(1f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(36.dp)))
        Text("Reminders that\nring on time", color = P.tx, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 22.dp))
        Text("Allow notifications so nudge can remind you. Nothing else.", color = P.mu, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
      }
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp)).primaryFill()
            .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else onDone()
            }, contentAlignment = Alignment.Center) {
            Text("Allow notifications", color = P.onPr, fontWeight = FontWeight.Medium, fontSize = 16.sp)
        }
        TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) { Text("Not now", color = P.pr) }
    }
}

/* ------------------------------ Home ------------------------------ */

private enum class Group(val label: String) { MISSED("Missed"), TODAY("Today"), TOMORROW("Tomorrow"), LATER("Later") }

private fun groupOf(r: Reminder, now: LocalDateTime): Group {
    val d = r.time.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()
    return when { r.at <= now.millis() -> Group.MISSED; d == 0L -> Group.TODAY; d == 1L -> Group.TOMORROW; else -> Group.LATER }
}

/** Rounded group corners: big on the outside of a group, small between rows (Expressive list). */
fun groupShape(i: Int, n: Int): RoundedCornerShape {
    val big = 22.dp; val small = 6.dp
    return RoundedCornerShape(topStart = if (i == 0) big else small, topEnd = if (i == 0) big else small,
        bottomStart = if (i == n - 1) big else small, bottomEnd = if (i == n - 1) big else small)
}

@Composable
fun notificationsOn(): Boolean {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    return remember(tick) { ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel) {
    val list by vm.reminders.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val sel by vm.selection.collectAsStateWithLifecycle()
    val pending by vm.pendingDone.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val notifOn = notificationsOn()

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.newDraft(it.replaceFirstChar { c -> c.uppercase() }) }
    }
    val hasVoice = remember {
        ctx.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
    }
    BackHandler(sel.isNotEmpty()) { vm.selection.value = emptySet() }

    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(painterResource(R.drawable.home_art), null, Modifier.fillMaxWidth().aspectRatio(1f).align(Alignment.TopCenter),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(colorStops = arrayOf(
            0f to P.bg.copy(alpha = if (P.dark) .62f else .55f), .18f to P.bg.copy(alpha = if (P.dark) .74f else .68f),
            .32f to P.bg.copy(alpha = .95f), .4f to P.bg))))
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (sel.isEmpty()) Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(buildLogo(), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.weight(1f))
            TonalIcon("Done history", res = R.drawable.ic_history) { vm.screen.value = Screen.HISTORY }
            TonalIcon("Settings", Icons.Default.Settings) { vm.screen.value = Screen.SETTINGS }
        } else Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon("Cancel selection", Icons.Default.Close, border = false) { vm.selection.value = emptySet() }
            Text("${sel.size} selected", fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.weight(1f).padding(start = 6.dp))
            RoundIcon("Mark selected done", Icons.Default.Check, border = false) { vm.bulkDone(sel) }
            RoundIcon("Delete selected", Icons.Default.Delete, tint = P.miss, border = false) { vm.confirmBulk.value = sel }
        }

        val groups = list.groupBy { groupOf(it, now) }
        val missed = groups[Group.MISSED].orEmpty()
        val left = groups[Group.TODAY].orEmpty().count { it.id !in pending }
        // Next reminder within 24 h: highlighted in its own group (no separate card, so it never shows twice).
        val next = list.firstOrNull { it.at > now.millis() && it.id !in pending && it.at - now.millis() <= 24 * 3_600_000L }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 110.dp)) {
            item(key = "hero") {
                Column(Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp)) {
                    Text("Today", color = P.tx, fontSize = 36.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp)
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append(fmtDate(now.toLocalDate()))
                        if (list.isNotEmpty()) append(" · $left left")
                        if (missed.isNotEmpty()) {
                            append(" · ")
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = if (notifOn) P.miss else P.mu))
                            append("${missed.size} ${if (notifOn) "missed" else "past due"}"); pop()
                        }
                    }, color = P.mu, fontSize = 14.sp)
                }
            }
            item(key = "banner") { NotifBanner(notifOn) }
            if (missed.isNotEmpty()) item(key = "missed") {
                MissedStrip(vm, missed, now, s.workMask, s.weekendMask, notifOn, sel, Modifier.animateItem())
            }
            if (list.isEmpty()) item(key = "empty") { EmptyHome() }
            Group.entries.filter { it != Group.MISSED }.forEach { g ->
                val items = groups[g].orEmpty()
                if (items.isNotEmpty()) {
                    val label = g.label
                    item(key = "h_$g") {
                        Text(if (P.dark) label.uppercase() else label, Modifier.padding(start = 24.dp, top = 16.dp, bottom = 6.dp),
                            fontSize = if (P.dark) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (P.dark) 1.3.sp else 0.sp,
                            color = P.mu)
                    }
                    itemsIndexed(items, key = { _, r -> r.id }) { i, r ->
                        SwipeRow(
                            r, g, now, s.workMask, s.weekendMask, selected = r.id in sel, selecting = sel.isNotEmpty(), pending = r.id in pending,
                            shape = groupShape(i, items.size), missedStyle = false,
                            upNext = if (r.id == next?.id && sel.isEmpty()) "Up next · in ${countdown(r.at, now)}" else null,
                            modifier = Modifier.animateItem(),
                            onTap = { if (sel.isNotEmpty()) vm.selection.value = sel.toggle(r.id) else vm.editDraft(r) },
                            onLong = { vm.selection.value = sel + r.id },
                            onCircle = {
                                if (sel.isNotEmpty()) vm.selection.value = sel.toggle(r.id)
                                else { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.tick(r) }
                            },
                            onDone = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.tick(r) },
                            onDelete = { vm.confirmDelete.value = r },
                        )
                    }
                }
            }
        }
    }

    if (sel.isEmpty()) Row(
        Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp))
                .then(if (P.dark) Modifier.background(Color(0xF01E1E21)).border(1.dp, Color(0x17FFFFFF), RoundedCornerShape(30.dp)) else Modifier.background(P.s2))
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { vm.newDraft() }.padding(start = 22.dp, end = 6.dp)
                .semantics { contentDescription = "Add a reminder" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Remind me to…", color = P.mu, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (hasVoice) RoundIcon("Speak a reminder", res = R.drawable.ic_mic, tint = P.mu, border = false) {
                voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Remind me to…"))
            }
            RoundIcon("Search reminders", Icons.Default.Search, tint = P.mu, border = false) { vm.screen.value = Screen.SEARCH }
        }
    }

    val bulk by vm.confirmBulk.collectAsStateWithLifecycle()
    bulk?.let { ids ->
        AlertDialog(onDismissRequest = { vm.confirmBulk.value = null }, containerColor = P.sf,
            icon = { Icon(Icons.Default.Delete, null, tint = P.miss) },
            title = { Text("Delete ${ids.size} reminders?", color = P.tx) },
            text = { Text("Repeating ones stop for good.", color = P.mu) },
            confirmButton = { TextButton(onClick = { vm.confirmBulk.value = null; vm.bulkDelete(ids) }) { Text("Delete", color = P.miss) } },
            dismissButton = { TextButton(onClick = { vm.confirmBulk.value = null }) { Text("Cancel", color = P.pr) } })
    }
}

@Composable
private fun TonalIcon(desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, res: Int? = null, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 2.dp).size(40.dp).clip(CircleShape)
        .then(if (P.dark) Modifier.background(Color(0x14FFFFFF)).border(1.dp, Color(0x12FFFFFF), CircleShape) else Modifier.background(P.s2))
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, null, tint = P.mu, modifier = Modifier.size(20.dp))
        if (res != null) Icon(painterResource(res), null, tint = P.mu, modifier = Modifier.size(20.dp))
    }
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

@Composable
private fun buildLogo() = androidx.compose.ui.text.buildAnnotatedString {
    append("nudge")
    pushStyle(androidx.compose.ui.text.SpanStyle(color = P.acc)); append("."); pop()
}

/** "40 min" / "2h" / "3h 15m" until [at]. */
fun countdown(at: Long, now: LocalDateTime): String {
    val mins = ((at - now.millis() + 59_999) / 60_000).coerceAtLeast(1)
    return when {
        mins < 60 -> "$mins min"
        mins % 60 == 0L -> "${mins / 60}h"
        else -> "${mins / 60}h ${mins % 60}m"
    }
}

/**
 * Missed reminders folded into one strip so Today stays on top. Collapsed: count + names.
 * Open: each item gets Done + Reschedule; swipe → Done, ← Delete; tap = edit; long-press = select.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun MissedStrip(
    vm: AppViewModel, missed: List<Reminder>, now: LocalDateTime, work: Int, weekend: Int, notifOn: Boolean,
    sel: Set<Long>, modifier: Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val tint = if (notifOn) P.miss else P.mu
    val shape = RoundedCornerShape(22.dp)
    val line = tint.copy(alpha = .28f)
    val names = missed.map { it.title }
    val preview = names.take(2).joinToString(", ") + if (names.size > 2) " +${names.size - 2}" else ""
    val label = "${missed.size} ${if (notifOn) "missed" else "past due"}"
    Column(modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(shape)
        .background(if (notifOn) P.missBg else P.sf).border(1.dp, line, shape)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { open = !open }
                .semantics(mergeDescendants = true) { stateDescription = if (open) "Shown" else "Hidden" }
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_notif_off), null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(label, color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(if (open) "Not marked done yet" else preview, color = P.mu, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(if (open) "Hide" else "Show", color = tint, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null, tint = tint, modifier = Modifier.size(20.dp))
        }
        androidx.compose.animation.AnimatedVisibility(open) {
            Column {
                missed.forEach { r -> MissedItem(vm, r, now, work, weekend, tint, line, notifOn, selected = r.id in sel, selecting = sel.isNotEmpty()) }
                if (missed.size > 1 && sel.isEmpty()) HorizontalDivider(color = line)
                if (missed.size > 1 && sel.isEmpty()) Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Swipe → Done · ← Delete", color = P.mu, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Pill("Done all", leading = Icons.Default.Check, small = true, bg = P.bg, outlined = true) { vm.bulkDone(missed.map { it.id }.toSet()) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun MissedItem(
    vm: AppViewModel, r: Reminder, now: LocalDateTime, work: Int, weekend: Int, tint: Color, line: Color, notifOnBg: Boolean,
    selected: Boolean, selecting: Boolean,
) {
    val haptic = LocalHapticFeedback.current
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        when (it) {
            SwipeToDismissBoxValue.StartToEnd -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.markDone(r.id); false }
            SwipeToDismissBoxValue.EndToStart -> { vm.confirmDelete.value = r; false }
            else -> false
        }
    })
    HorizontalDivider(color = line)
    SwipeToDismissBox(state, enableDismissFromStartToEnd = !selecting, enableDismissFromEndToStart = !selecting, backgroundContent = {
        val toDone = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
        Row(Modifier.fillMaxSize().background(if (toDone) P.okBg else P.miss).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (toDone) Arrangement.Start else Arrangement.End) {
            if (toDone) { Icon(Icons.Default.Check, null, tint = P.okTx); Text(" Done", color = P.okTx, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            else { val c = if (P.dark) P.missBg else Color.White
                Icon(Icons.Default.Delete, null, tint = c); Text(" Delete", color = c, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
    }) {
        val sub = buildList {
            add(relDay(r.time.toLocalDate(), now.toLocalDate()))
            r.repeat?.let { add("↻ " + it.shortLabel(work, weekend)) }
        }.joinToString(" · ")
        Column(
            Modifier.fillMaxWidth().background(if (selected) P.hl else if (notifOnBg) P.missBg else P.sf)
                .combinedClickable(onClick = { if (selecting) vm.selection.value = vm.selection.value.let { s -> if (r.id in s) s - r.id else s + r.id } else vm.editDraft(r) },
                    onLongClick = { vm.selection.value = vm.selection.value + r.id }, onLongClickLabel = "Select")
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (selecting) 12.dp else 6.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(r.title, color = P.tx, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(fmtTime(r.time), color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                Text(sub, color = P.mu, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r.phone != null) Row(Modifier.padding(start = 6.dp).clip(RoundedCornerShape(10.dp)).background(P.okBg).padding(horizontal = 7.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_whatsapp), null, tint = Color.Unspecified, modifier = Modifier.size(12.dp))
                    Text(" WhatsApp", color = P.okTx, fontSize = 11.sp)
                }
            }
            if (!selecting) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Done", selected = true, leading = Icons.Default.Check, modifier = Modifier.semantics { contentDescription = "Done: ${r.title}" }) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.markDone(r.id)
                }
                Pill("Reschedule", leadingRes = R.drawable.ic_snooze, bg = P.bg, outlined = true,
                    modifier = Modifier.semantics { contentDescription = "Reschedule: ${r.title}" }) {
                    vm.laterReschedule.value = true; vm.laterFor.value = r.id to r.at
                }
            }
        }
    }
}

@Composable
private fun EmptyHome() = Column(Modifier.fillMaxWidth().padding(top = 120.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(72.dp).clip(CircleShape).background(P.hl), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Notifications, null, tint = P.pr, modifier = Modifier.size(32.dp))
    }
    Text("No reminders yet", color = P.tx, fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
    Text("Tap below and type what to remember", color = P.mu, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    r: Reminder, g: Group, now: LocalDateTime, work: Int, weekend: Int, selected: Boolean, selecting: Boolean, pending: Boolean,
    shape: RoundedCornerShape, missedStyle: Boolean, modifier: Modifier, upNext: String? = null,
    onTap: () -> Unit, onLong: () -> Unit, onCircle: () -> Unit, onDone: () -> Unit, onDelete: () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        when (it) {
            SwipeToDismissBoxValue.StartToEnd -> { onDone(); false }
            SwipeToDismissBoxValue.EndToStart -> { onDelete(); false }
            else -> false
        }
    })
    SwipeToDismissBox(
        state, enableDismissFromStartToEnd = !selecting && !pending, enableDismissFromEndToStart = !selecting && !pending,
        modifier = modifier.padding(horizontal = 12.dp).padding(bottom = 2.dp),
        backgroundContent = {
            val toDone = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Row(Modifier.fillMaxSize().clip(shape).background(if (toDone) P.okBg else P.miss).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (toDone) Arrangement.Start else Arrangement.End) {
                if (toDone) { Icon(Icons.Default.Check, null, tint = P.okTx); Text(" Done", color = P.okTx, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                else { val c = if (P.dark) P.missBg else Color.White
                    Icon(Icons.Default.Delete, null, tint = c); Text(" Delete", color = c, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
    ) {
        ReminderRow(r, g == Group.MISSED, g == Group.LATER, now, work, weekend, selected,
            Modifier.combinedClickable(onClick = onTap, onLongClick = onLong, onLongClickLabel = "Select"), onCircle,
            pending = pending, shape = shape, missedStyle = missedStyle, upNext = upNext)
    }
}

@Composable
fun ReminderRow(
    r: Reminder, missed: Boolean, showDate: Boolean, now: LocalDateTime, work: Int, weekend: Int, selected: Boolean,
    clickMod: Modifier, onCircle: () -> Unit, titleText: (@Composable () -> Unit)? = null,
    pending: Boolean = false, shape: RoundedCornerShape = RoundedCornerShape(22.dp), missedStyle: Boolean = missed,
    upNext: String? = null,
) {
    val sub = buildList {
        if (missed || showDate) add(relDay(r.time.toLocalDate(), now.toLocalDate()))
        r.repeat?.let { add("↻ " + it.shortLabel(work, weekend)) }
    }.joinToString(" · ")
    val checked = pending || selected
    val corner by animateDpAsState(if (checked) 9.dp else 13.dp, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "ck")
    val bg = when { selected -> P.hl; pending -> P.hl; else -> P.sf }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(bg)
            .then(if (upNext != null && !checked) Modifier
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(P.acc.copy(alpha = .14f), Color.Transparent)))
                .border(1.dp, P.acc.copy(alpha = .45f), shape) else Modifier)
            .then(clickMod)
            .padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (titleText != null) titleText()
            else Text(r.title, color = if (pending) P.mu else P.tx, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp,
                textDecoration = if (pending) TextDecoration.LineThrough else null)
            if (sub.isNotEmpty() || r.phone != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                if (r.phone != null) Row(Modifier.padding(end = 6.dp).clip(RoundedCornerShape(10.dp)).background(P.okBg).padding(horizontal = 7.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_whatsapp), null, tint = Color.Unspecified, modifier = Modifier.size(12.dp))
                    Text(" WhatsApp", color = P.okTx, fontSize = 11.sp)
                }
                if (sub.isNotEmpty()) Text(sub, color = if (missedStyle) P.miss else P.mu, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (upNext != null && !checked) Text(upNext, color = P.acc, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        }
        Text(fmtTime(r.time), color = if (pending) P.mu else if (missedStyle) P.miss else P.tx, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
    }
}

/* ------------------------------ Delete confirm ------------------------------ */

@Composable
fun DeleteDialog(vm: AppViewModel, r: Reminder) {
    fun close() { vm.confirmDelete.value = null }
    val s by vm.settings.collectAsStateWithLifecycle()
    if (r.repeat == null) AlertDialog(onDismissRequest = ::close, containerColor = P.sf,
        icon = { Icon(Icons.Default.Delete, null, tint = P.miss) },
        title = { Text("Delete reminder?", color = P.tx) },
        text = { Text("“${r.title}” · ${relDay(r.time.toLocalDate())} ${fmtTime(r.time)}", color = P.mu) },
        confirmButton = { TextButton(onClick = { close(); vm.delete(r.id) }) { Text("Delete", color = P.miss) } },
        dismissButton = { TextButton(onClick = ::close) { Text("Cancel", color = P.pr) } })
    else AlertDialog(onDismissRequest = ::close, containerColor = P.sf,
        icon = { Icon(Icons.Default.Delete, null, tint = P.miss) },
        title = { Text("Delete repeating reminder?", color = P.tx) },
        text = { Text("“${r.title}” · ${r.repeat!!.shortLabel(s.workMask, s.weekendMask)}, ${fmtTime(r.time)}", color = P.mu) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { close(); vm.delete(r.id, wholeSeries = false) }) { Text("Only ${relDayLower(r.time.toLocalDate())}", color = P.miss) }
                TextButton(onClick = { close(); vm.delete(r.id, wholeSeries = true) }) { Text("All future", color = P.miss) }
                TextButton(onClick = ::close) { Text("Cancel", color = P.pr) }
            }
        })
}

/* ------------------------------ Banners ------------------------------ */

@Composable
private fun NotifBanner(notifOn: Boolean) {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    val battery = remember { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    val exact = remember { app.nudge.notify.AlarmScheduler.canExact(ctx) }
    val store = remember { app.nudge.data.SettingsStore.get(ctx) }
    var hidden by remember { mutableStateOf(store.batteryHintHidden) }
    when {
        !notifOn -> Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(P.missBg)
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Notifications, null, tint = P.miss, modifier = Modifier.size(20.dp))
            Text("Notifications are off. Reminders can't ring.", color = P.tx, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
            TextButton(onClick = {
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                else ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }) { Text("Turn on", color = P.pr, fontWeight = FontWeight.SemiBold) }
        }
        !exact -> HintCard("Allow alarms so reminders ring at the exact minute.", "Allow") {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
        }
        !battery && !hidden -> HintCard("Set battery to Unrestricted, or your phone may delay reminders.", "Open", onHide = { hidden = true; store.batteryHintHidden = true }) {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }
    }
}

@Composable
private fun HintCard(text: String, action: String, onHide: (() -> Unit)? = null, onClick: () -> Unit) =
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(P.warnBg)
        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = P.warnTx, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (onHide != null) TextButton(onClick = onHide) { Text("Not now", color = P.warnTx) }
        TextButton(onClick = onClick) { Text(action, color = P.pr, fontWeight = FontWeight.SemiBold) }
    }
