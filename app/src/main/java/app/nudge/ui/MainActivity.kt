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
import androidx.compose.foundation.Image
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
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
    val ask by vm.ask.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val store = remember { app.nudge.data.SettingsStore.get(ctx) }
    var onboarded by rememberSaveable { mutableStateOf(store.onboarded) }

    LaunchedEffect(Unit) {
        // Latest wins: a new message replaces the one showing instead of queueing behind it.
        vm.toasts.receiveAsFlow().collectLatest { t ->
            val hasUndo = t.undo != null || t.onUndo != null
            val r = snack.showSnackbar(t.text, actionLabel = if (hasUndo) "Undo" else null,
                duration = if (hasUndo) SnackbarDuration.Long else SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) { t.onUndo?.invoke() ?: t.undo?.let { vm.undo(it) } }
        }
    }

    if (!onboarded) { Welcome { store.onboarded = true; onboarded = true }; return }

    Box(Modifier.fillMaxSize().background(P.bg)) {
        when (screen) {
            Screen.HOME -> HomeScreen(vm)
            Screen.SEARCH -> SearchScreen(vm)
            Screen.HISTORY -> HistoryScreen(vm)
            Screen.NOTES -> NotesScreen(vm)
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
    ask?.let { AskDialog(vm, it) }
    // Search handles Back itself: it returns to where it was opened from.
    BackHandler(screen != Screen.HOME && screen != Screen.SEARCH) { vm.screen.value = Screen.HOME }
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
    val haptic = LocalHapticFeedback.current
    val notifOn = notificationsOn()

    BackHandler(sel.isNotEmpty()) { vm.selection.value = emptySet() }

    BellBackdrop()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (sel.isEmpty()) Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(nudgeLogo(), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.weight(1f))
            TonalIcon("Notes", res = R.drawable.ic_note) { vm.screen.value = Screen.NOTES }
            TonalIcon("Done history", res = R.drawable.ic_history) { vm.screen.value = Screen.HISTORY }
            TonalIcon("Settings", Icons.Default.Settings) { vm.screen.value = Screen.SETTINGS }
        } else Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon("Cancel selection", Icons.Default.Close, border = false) { vm.selection.value = emptySet() }
            Text("${sel.size} selected", fontWeight = FontWeight.Medium, color = P.tx, modifier = Modifier.weight(1f).padding(start = 6.dp))
            RoundIcon("Mark selected done", Icons.Default.Check, border = false) { vm.askBulkDone(sel) }
            RoundIcon("Delete selected", Icons.Default.Delete, tint = P.miss, border = false) { vm.askBulkDelete(sel) }
        }

        val today = now.toLocalDate()
        val (missed, coming) = list.partition { it.at <= now.millis() }
        val groups = coming.groupBy { dateGroup(it.time.toLocalDate(), today) }
        val left = groups.entries.firstOrNull { it.key.kind == GroupKind.TODAY }?.value.orEmpty().count { it.id !in pending }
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
            if (list.isNotEmpty() && groups.keys.none { it.kind == GroupKind.TODAY }) {
                item(key = "h_Today") { GroupHeader("Today", accent = true) }
                item(key = "today_clear") { TodayClear() }
            }
            groups.forEach { (g, items) ->
                    val isToday = g.kind == GroupKind.TODAY
                    item(key = "h_${g.label}") {
                        GroupHeader(g.label, accent = isToday, trailing = when (g.kind) {
                            GroupKind.TODAY -> if (left == 0) "All done" else "$left left"
                            GroupKind.TOMORROW -> null
                            else -> "${items.size}"
                        })
                    }
                    itemsIndexed(items, key = { _, r -> r.id }) { i, r ->
                        SwipeRow(
                            r, g.kind, now, s.workMask, s.weekendMask, selected = r.id in sel, selecting = sel.isNotEmpty(), pending = r.id in pending,
                            shape = groupShape(i, items.size),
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

    if (sel.isEmpty()) Dock(vm, "Remind me to…", "a reminder") { vm.newDraft(it) }
}

/** The bar at the bottom of home and Notes: type, speak or search. [onAdd] gets the spoken text, or "" when typing. */
@Composable
fun Dock(vm: AppViewModel, hint: String, what: String, onAdd: (String) -> Unit) {
    val ctx = LocalContext.current
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { onAdd(it.replaceFirstChar { c -> c.uppercase() }) }
    }
    val hasVoice = remember {
        ctx.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
    }
    Row(
        Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(30.dp))
                .then(if (P.dark) Modifier.background(Color(0xF01E1E21)).border(1.dp, Color(0x17FFFFFF), RoundedCornerShape(30.dp)) else Modifier.background(P.s2))
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onAdd("") }.padding(start = 22.dp, end = 6.dp)
                .semantics { contentDescription = "Add $what" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(hint, color = P.mu, fontSize = 15.sp, modifier = Modifier.weight(1f))
            if (hasVoice) RoundIcon("Speak $what", res = R.drawable.ic_mic, tint = P.mu, border = false) {
                voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, hint))
            }
            RoundIcon("Search", Icons.Default.Search, tint = P.mu, border = false) { vm.openSearch() }
        }
    }
}

/** Shown in place of today's rows when nothing is left to ring today. */
@Composable
private fun TodayClear() = Row(
    Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(P.sf).padding(horizontal = 18.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    DoneTick()
    Text("Nothing left today", color = P.mu, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
}

private fun Set<Long>.toggle(id: Long) = if (id in this) this - id else this + id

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
                    Pill("Done all", leading = Icons.Default.Check, small = true, bg = P.bg, outlined = true) { vm.askBulkDone(missed.map { it.id }.toSet()) }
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
            SwipeToDismissBoxValue.StartToEnd -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.markDone(r.id, r.at); false }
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
            Modifier.fillMaxWidth().background(if (selected) P.acc.copy(alpha = .24f).compositeOver(P.sf) else if (notifOnBg) P.missBg else P.sf)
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
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress); vm.markDone(r.id, r.at)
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
    r: Reminder, g: GroupKind, now: LocalDateTime, work: Int, weekend: Int, selected: Boolean, selecting: Boolean, pending: Boolean,
    shape: RoundedCornerShape, modifier: Modifier, upNext: String? = null,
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
        ReminderRow(r, false, false, now, work, weekend, selected,
            Modifier.combinedClickable(onClick = onTap, onLongClick = onLong, onLongClickLabel = "Select"),
            pending = pending, shape = shape, upNext = upNext, group = g)
    }
}

/** Day number with the weekday (or the month, when the heading is a whole year). */
@Composable
fun DateTile(d: java.time.LocalDate, near: Boolean, showMonth: Boolean) {
    val c = if (near) P.acc else P.tx
    Column(Modifier.size(46.dp, 48.dp).clip(RoundedCornerShape(13.dp)).background(if (near) P.acc.copy(alpha = .2f) else P.s2)
        .clearAndSetSemantics { contentDescription = fmtDate(d) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val tight = androidx.compose.ui.text.TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
        Text("${d.dayOfMonth}", color = c, fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, style = tight, maxLines = 1)
        Text(if (showMonth) monthShort(d.monthValue) else DAY_SHORT[d.sunIdx()], color = if (near) P.acc else P.mu, fontSize = 11.sp, lineHeight = 14.sp, style = tight, maxLines = 1)
    }
}

/** Gold line down the left edge that follows the row's rounded corners, over an opaque [fill]. */
private fun Modifier.sideLine(line: Color, fill: Color, shape: RoundedCornerShape) = background(line).drawBehind {
    val w = 4.dp.toPx()
    translate(left = w) { drawOutline(shape.createOutline(androidx.compose.ui.geometry.Size(size.width - w, size.height), layoutDirection, this), fill) }
}

/** [group] is set on the home list only: it adds today's gold line, or the date tile and "In 3 days". */
@Composable
fun ReminderRow(
    r: Reminder, missed: Boolean, showDate: Boolean, now: LocalDateTime, work: Int, weekend: Int, selected: Boolean,
    clickMod: Modifier, titleText: (@Composable () -> Unit)? = null,
    pending: Boolean = false, shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    upNext: String? = null, group: GroupKind? = null,
) {
    val day = r.time.toLocalDate()
    val near = group == GroupKind.WEEK
    val dated = near || group == GroupKind.MONTH || group == GroupKind.YEAR
    val rest = buildList {
        if (missed || showDate) add(relDay(day, now.toLocalDate()))
        r.repeat?.let { add("↻ " + it.shortLabel(work, weekend)) }
    }.joinToString(" · ")
    val fill = if (P.dark) P.acc.copy(alpha = .09f).compositeOver(P.sf) else P.acc.copy(alpha = .10f).compositeOver(P.sf)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape)
            .then(if (selected) Modifier.background(P.acc.copy(alpha = .24f).compositeOver(P.sf)).border(1.5.dp, P.acc, shape)
                else if (pending) Modifier.background(P.hl) else if (group == GroupKind.TODAY) Modifier.sideLine(P.acc, fill, shape) else Modifier.background(P.sf))
            .then(clickMod)
            .padding(start = if (dated && !pending) 12.dp else 18.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pending) { DoneTick(); Spacer(Modifier.width(12.dp)) }
        else if (dated) { DateTile(day, near, showMonth = group == GroupKind.YEAR); Spacer(Modifier.width(13.dp)) }
        Column(Modifier.weight(1f)) {
            if (titleText != null) titleText()
            else Text(r.title, color = P.tx, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
            if (pending) Text(if (r.rule != null) "Done · moving to its next time" else "Done · moving to history", color = P.mu, fontSize = 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            else if (dated || rest.isNotEmpty() || r.phone != null) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                if (dated) Text(inText(day, now.toLocalDate()), color = if (near) P.acc else P.mu, fontSize = 13.sp, maxLines = 1, softWrap = false)
                if (rest.isNotEmpty()) Text(rest, color = if (missed) P.miss else P.mu, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                // Date, repeat and the full tag do not fit together, so the tag shrinks to its icon.
                if (r.phone != null) WhatsAppTag(iconOnly = dated && (r.rule != null || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f))
            }
            if (upNext != null && !pending && !selected) Text(upNext, color = P.bg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 5.dp).clip(RoundedCornerShape(9.dp)).background(P.acc).padding(horizontal = 9.dp, vertical = 2.dp))
        }
        Text(fmtTime(r.time), color = if (pending) P.mu else if (missed) P.miss else P.tx, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
    }
}

/* ------------------------------ Delete confirm ------------------------------ */

@Composable
fun DeleteDialog(vm: AppViewModel, r: Reminder) {
    fun close() { vm.confirmDelete.value = null }
    val s by vm.settings.collectAsStateWithLifecycle()
    if (r.repeat == null) ConfirmBox(AskKind.DELETE, "Delete reminder?", "“${r.title}” · ${relDay(r.time.toLocalDate())} ${fmtTime(r.time)}", ::close) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConfirmButton("Cancel", Modifier.weight(1f), onClick = ::close)
            ConfirmButton("Delete", Modifier.weight(1f), danger = true) { close(); vm.delete(r.id) }
        }
    }
    else ConfirmBox(AskKind.DELETE, "Delete repeating reminder?",
        "“${r.title}” · ${r.repeat!!.shortLabel(s.workMask, s.weekendMask)}, ${fmtTime(r.time)}", ::close) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ConfirmButton("Delete only ${relDayLower(r.time.toLocalDate())}", Modifier.fillMaxWidth()) { close(); vm.delete(r.id, wholeSeries = false, at = r.at) }
            ConfirmButton("Delete all future", Modifier.fillMaxWidth(), danger = true) { close(); vm.delete(r.id, wholeSeries = true) }
            ConfirmButton("Cancel", Modifier.fillMaxWidth(), onClick = ::close)
        }
    }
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
