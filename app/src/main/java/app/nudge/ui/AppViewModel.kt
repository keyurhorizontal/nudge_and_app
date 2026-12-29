package app.nudge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nudge.data.*
import app.nudge.domain.*
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class Screen { HOME, SEARCH, HISTORY, NOTES, SETTINGS }

/** What the add/edit sheet is working on. */
data class Draft(
    val id: Long = 0,
    val title: String = "",
    val at: LocalDateTime,
    val rule: RepeatRule? = null,
    val phone: String? = null,
    val contactName: String? = null,
    val ackDuplicate: Boolean = false,
    val suggestionUsed: Boolean = false,
    val restoreOf: Long? = null,
    val tone: String? = null,          // own tone; null = default
    val note: Boolean = false,         // a note, not a reminder: [id] is then a note's id, and only title, body and day are saved
    val body: String = "",
    val day: LocalDate = LocalDate.now(),
) { val isNew get() = id == 0L }

/** What a confirm pop-up is about; picks its icon and button colour. */
enum class AskKind { DELETE, DONE, DISCARD, REPLACE }

/** "Are you sure?" pop-up. Nothing happens until [onYes]. */
data class Ask(val kind: AskKind, val title: String, val text: String, val yes: String, val no: String = "Cancel", val onYes: () -> Unit)

data class Toast(val text: String, val undo: Snapshot? = null, val onUndo: (() -> Unit)? = null, val key: Long = System.nanoTime())

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repo.get(app)
    val settingsStore = SettingsStore.get(app)
    val settings = settingsStore.flow

    val reminders = repo.dao.reminders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val done = repo.dao.done().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val usage = repo.dao.usage().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val notes = repo.dao.notes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Ticks every 30 s so "Missed / Today / Tomorrow" stay right while the app is open. */
    val now = flow { while (true) { emit(LocalDateTime.now()); delay(30_000) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalDateTime.now())

    var screen = MutableStateFlow(Screen.HOME)
    /** Where search was opened from: Back returns there, and from Notes it starts on notes. */
    var searchFrom = Screen.HOME
        private set
    fun openSearch() { searchFrom = screen.value; screen.value = Screen.SEARCH }

    val selection = MutableStateFlow<Set<Long>>(emptySet())
    val draft = MutableStateFlow<Draft?>(null)
    val laterFor = MutableStateFlow<Pair<Long, Long>?>(null)   // reminder id, occurrence time
    /** Later sheet opened from the Missed strip: titled "Reschedule" and shows the missed time. */
    val laterReschedule = MutableStateFlow(false)
    val toasts = Channel<Toast>(Channel.BUFFERED)
    val confirmDelete = MutableStateFlow<Reminder?>(null)
    val ask = MutableStateFlow<Ask?>(null)

    /** Ticked rows wait a moment (green tick, Undo shown) before they really move to Done. */
    val pendingDone = MutableStateFlow<Set<Long>>(emptySet())
    private val pendingJobs = mutableMapOf<Long, kotlinx.coroutines.Job>()
    /** Which occurrence was ticked. A repeating one may ring and move on during the wait. */
    private val pendingAt = mutableMapOf<Long, Long>()

    fun tick(r: Reminder) {
        if (r.id in pendingDone.value) { pendingJobs.remove(r.id)?.cancel(); pendingDone.value -= r.id; return }
        pendingDone.value += r.id
        pendingAt[r.id] = r.at
        var snap: Snapshot? = null
        val job = viewModelScope.launch {
            delay(3500)
            // From here on it must finish, so a late Undo or flush never sees it half done.
            withContext(NonCancellable) { snap = commitTick(r.id) }
        }
        pendingJobs[r.id] = job
        val next = r.repeat?.next(r.time, r.fired + 1)
        viewModelScope.launch {
            toasts.send(Toast("Done · ${r.title}" + (next?.let { " · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" } ?: ""),
                onUndo = {
                    if (r.id in pendingDone.value && pendingJobs[r.id] === job) { job.cancel(); pendingJobs.remove(r.id); pendingDone.value -= r.id }
                    else viewModelScope.launch { job.join(); snap?.let { repo.restore(it) } }
                }))
        }
    }

    /** Moves a ticked row to Done. Returns the lists as they were just before, for Undo. */
    private suspend fun commitTick(id: Long): Snapshot {
        pendingJobs.remove(id)
        pendingDone.value -= id   // first, so onCleared can't mark it done a second time
        val snap = repo.snapshot()
        repo.markDone(id, pendingAt.remove(id))
        return snap
    }

    /** Finishes waiting ticks first, so undoing a later action can't bring them back. */
    private suspend fun flushTicks() {
        for ((id, job) in pendingJobs.toMap()) { job.cancel(); job.join(); if (id in pendingDone.value) commitTick(id) }
    }

    override fun onCleared() {
        // Leaving the app mid-wait still completes the ticks.
        val ids = pendingDone.value
        if (ids.isNotEmpty()) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { ids.forEach { repo.markDone(it, pendingAt[it]) } }
        super.onCleared()
    }

    init {
        viewModelScope.launch { repo.purgeOld(); repo.rearmAll(); tidyChannels() }
        BackupStatus.start(app)
    }

    /** Drops notification channels for tones nothing uses any more. */
    fun tidyChannels() = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { app.nudge.notify.Notifier.tidyChannels(getApplication()) }
    }

    private fun act(msg: (Any?) -> String, block: suspend () -> Any?) = viewModelScope.launch {
        flushTicks()
        val snap = repo.snapshot()
        val res = block()
        toasts.send(Toast(msg(res), snap))
        tidyChannels()
    }

    /* ---------- Learned defaults ---------- */

    /** The time of day used most often, or 9 AM. */
    fun usualMinute(): Int = usage.value.groupBy { it.timeMin }.maxByOrNull { e -> e.value.sumOf { it.count } }?.key ?: 9 * 60

    fun suggestion(title: String): Usage? {
        if (!settings.value.smart || title.trim().length < 2) return null
        val q = norm(title).trim()
        return usage.value.map { it to fuzzy(title, it.title).score }
            .filter { (u, s) -> s > 0 && (u.key == q || u.key.startsWith(q) || s >= words(title).size * 2.4) }
            .maxWithOrNull(compareBy({ it.second }, { it.first.count }))?.first
    }

    fun duplicateOf(d: Draft): Reminder? {
        if (!d.isNew || d.note || d.ackDuplicate) return null
        val k = norm(d.title).trim()
        if (k.isEmpty()) return null
        return reminders.value.firstOrNull { norm(it.title).trim() == k }
    }

    /* ---------- Draft ---------- */

    /** The draft as it was opened, to tell whether closing would lose anything. */
    private var opened: Draft? = null

    fun newDraft(title: String = "", phone: String? = null, name: String? = null) {
        opened = null
        val at = app.nudge.domain.defaultTime()
        autoAt = at
        draft.value = Draft(title = title, at = at, phone = phone, contactName = name)
    }

    fun newNote(title: String = "") { newDraft(title); draft.value = draft.value?.copy(note = true) }

    fun openNote(n: Note) {
        draft.value = Draft(id = n.id, title = n.title, at = app.nudge.domain.defaultTime(), note = true, body = n.body, day = n.date)
        opened = draft.value
    }

    /** Notes keep their own Undo: it changes only this note, never the reminders. */
    fun saveNote(d: Draft) {
        val (title, body) = noteText(d.title, d.body)
        draft.value = null
        viewModelScope.launch {
            val old = if (d.isNew) null else repo.dao.note(d.id)
            val n = old?.copy(title = title, body = body, day = d.day.toEpochDay()) ?: Note(title = title, body = body, day = d.day.toEpochDay())
            val id = repo.dao.upsert(n)
            toasts.send(Toast(if (old == null) "Saved in Notes · ${relDay(d.day)}" else "Note saved", onUndo = {
                viewModelScope.launch { if (old != null) repo.dao.upsert(old) else repo.dao.deleteNote(id) }
            }))
        }
    }

    fun askDeleteNote(id: Long) {
        val n = notes.value.firstOrNull { it.id == id } ?: return
        ask.value = Ask(AskKind.DELETE, "Delete note?", "“${n.title}” · ${relDay(n.date)}", "Delete") {
            draft.value = null
            viewModelScope.launch {
                repo.dao.deleteNote(id)
                toasts.send(Toast("Note deleted", onUndo = { viewModelScope.launch { repo.dao.upsert(n) } }))
            }
        }
    }

    /** The time a new draft was given, not chosen by the user. */
    private var autoAt: LocalDateTime? = null

    /** If the given time of a new draft has gone by while typing, moves it to the next one. Returns the draft to use. */
    fun freshTime(d: Draft): Draft {
        if (!d.isNew || d.rule != null || d.at != autoAt || d.at.isAfter(LocalDateTime.now())) return d
        val at = app.nudge.domain.defaultTime()
        autoAt = at
        opened = opened?.copy(at = at)
        return d.copy(at = at).also { draft.value = it }
    }

    /** True if closing [d] would lose something typed or changed. */
    fun hasUnsaved(d: Draft): Boolean {
        val o = opened ?: return d.title.isNotBlank() || d.body.isNotBlank() || d.phone != null || d.rule != null || d.tone != null
        return d.copy(ackDuplicate = o.ackDuplicate, suggestionUsed = o.suggestionUsed) != o
    }

    /** Closes the add/edit sheet, asking first if something would be lost. */
    fun closeDraft() {
        val d = draft.value ?: return
        if (!hasUnsaved(d)) { draft.value = null; return }
        val what = if (d.note) "note" else "reminder"
        val name = noteText(d.title, d.body).first.ifEmpty { "This $what" }
        ask.value = if (d.isNew) Ask(AskKind.DISCARD, "Discard this $what?", "“$name” is not saved yet.", "Discard", "Keep editing") { draft.value = null }
        else Ask(AskKind.DISCARD, "Discard changes?", "Your changes to “$name” are not saved yet.", "Discard", "Keep editing") { draft.value = null }
    }

    /** From the "already set" warning. Asks first if details typed for a note would be lost. */
    fun openDuplicate(r: Reminder) {
        if (draft.value?.body.isNullOrBlank()) { editDraft(r); return }
        ask.value = Ask(AskKind.DISCARD, "Discard your note details?", "Opening “${r.title}” drops the details you typed.", "Discard", "Keep editing") { editDraft(r) }
    }

    fun editDraft(r: Reminder) {
        // Opening a row that is still waiting to move means it isn't done after all.
        if (r.id in pendingDone.value) {
            pendingJobs.remove(r.id)?.cancel(); pendingDone.value -= r.id
            say("Not marked done · ${r.title}")
        }
        draft.value = Draft(id = r.id, title = r.title, at = r.time, rule = r.repeat, phone = r.phone, contactName = r.contactName, tone = r.tone)
        opened = draft.value
    }

    fun applySuggestion(u: Usage) {
        val d = draft.value ?: return
        val s = settings.value
        val n = LocalDateTime.now()
        var at = LocalDate.now().atTime(LocalTime.of(u.timeMin / 60, u.timeMin % 60))
        if (!at.isAfter(n)) at = at.plusDays(1)
        var rule = RepeatRule.fromJson(u.rule)?.let { r ->
            if (r.preset == "custom") r.copy(startDay = maxOf(r.startDay, LocalDate.now().toEpochDay()), end = EndMode.NEVER)
            else r.retimed(at, s.workMask, s.weekendMask)
        }
        rule?.next(n)?.let { at = it }
        draft.value = d.copy(at = at, rule = rule, phone = d.phone ?: u.phone, contactName = d.contactName ?: u.contactName, suggestionUsed = true)
    }

    /** Saves a new reminder or a one-off edit. Repeating edits go through [saveRepeating]. */
    fun saveDraft(d: Draft) {
        val at = d.rule?.firstFrom(d.at) ?: d.at
        draft.value = null
        if (d.isNew) act({ "Saved · ${fmtDate(at.toLocalDate())}, ${fmtTime(at)}" + (d.rule?.let { " · repeats " + it.shortLabel().replaceFirstChar { c -> c.lowercase() } } ?: "") }) {
            d.restoreOf?.let { repo.dao.deleteDone(it) }
            repo.add(Reminder(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone))
        } else act({ if (it == null) GONE else "Saved" }) {
            val old = repo.dao.reminder(d.id) ?: return@act null
            repo.save(old.copy(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone,
                fired = if (old.rule == d.rule?.toJson()) old.fired else 0))
        }
    }

    private val GONE = "Not saved · already done or deleted"

    fun saveRepeating(d: Draft, thisOnly: Boolean) {
        val shownAt = opened?.takeIf { it.id == d.id }?.at?.millis()
        draft.value = null
        act({ if (it == null) GONE else if (thisOnly) "Changed this one only" else "All future changed" }) {
            val old = repo.dao.reminder(d.id) ?: return@act null
            if (thisOnly) repo.saveThisOnly(old, old.copy(title = d.title.trim(), at = d.at.millis(), phone = d.phone, contactName = d.contactName, tone = d.tone), shownAt)
            else {
                val at = d.rule?.firstFrom(d.at) ?: d.at
                repo.save(old.copy(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone,
                    fired = if (old.rule == d.rule?.toJson()) old.fired else 0))
            }
        }
    }

    /** [at] = the occurrence shown, when skipping only that one. */
    fun delete(id: Long, wholeSeries: Boolean = true, at: Long? = null) {
        draft.value = null
        act({ if (it is LocalDateTime) "Skipped · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else if (wholeSeries) "Deleted" else "Skipped" }) {
            val r = repo.dao.reminder(id) ?: return@act null
            if (!wholeSeries && r.repeat != null) { if (at == null || at == r.at) repo.advance(r) else r.time } else { repo.delete(id); null }
        }
    }

    fun markDoneOccurrence(id: Long, occAt: Long) = act({ "Done" }) { repo.markDone(id, occAt) }

    fun restoreFromHistory(d: DoneItem) {
        newDraft(d.title, d.phone, d.contactName)
        draft.value = draft.value?.copy(restoreOf = d.id)
        opened = draft.value   // the item is still in history, so closing loses nothing
    }

    /** [at] = the occurrence shown when it was marked done. */
    fun markDone(id: Long, at: Long?) {
        val name = reminders.value.firstOrNull { it.id == id }?.let { " · ${it.title}" } ?: ""
        act({ "Done$name" + if (it is LocalDateTime) " · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else "" }) { repo.markDone(id, at) }
    }

    fun snooze(id: Long, until: LocalDateTime, minutes: Int? = null) = act({ "Later · ${relDayLower(until.toLocalDate())} ${fmtTime(until)}" }) {
        repo.snooze(id, until); if (minutes != null) settingsStore.recordSnooze(minutes)
    }

    fun skipOccurrence(id: Long) = act({ if (it is LocalDateTime) "Skipped · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else "Skipped" }) {
        repo.dao.reminder(id)?.let { if (it.repeat != null) repo.advance(it) else { repo.markDone(id); null } }
    }

    private fun bulkDone(all: List<Reminder>) {
        selection.value = emptySet()
        val rs = all.filter { it.id !in pendingDone.value }   // already ticked ones finish on their own
        if (rs.isNotEmpty()) act({ "${rs.size} marked done" }) { rs.forEach { repo.markDone(it.id, it.at) } }
    }

    /** Marking several at once asks first; one alone just gets Undo. */
    fun askBulkDone(ids: Set<Long>) {
        // Some may be gone already, e.g. marked done from a notification while selected.
        val rs = reminders.value.filter { it.id in ids }
        if (rs.size < 2) { bulkDone(rs); return }
        val names = rs.map { it.title }
        val what = when {
            names.size > 3 -> names.take(2).joinToString(", ") + " and ${names.size - 2} more"
            else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
        }
        ask.value = Ask(AskKind.DONE, "Mark ${rs.size} as done?", "$what will move to history." +
            if (rs.any { it.rule != null }) " Repeating ones stay for their next time." else "", "Mark done") { bulkDone(rs) }
    }

    fun askBulkDelete(ids: Set<Long>) {
        val rep = reminders.value.any { it.id in ids && it.rule != null }
        ask.value = Ask(AskKind.DELETE, if (ids.size == 1) "Delete reminder?" else "Delete ${ids.size} reminders?",
            (if (ids.size == 1) "It will not ring again." else "They will not ring again.") + if (rep) " Repeating ones stop for good." else "", "Delete") { bulkDelete(ids) }
    }

    fun askClearHistory() {
        val n = done.value.size
        ask.value = Ask(AskKind.DELETE, "Clear all history?", "$n done ${if (n == 1) "item" else "items"} will be removed. Your active reminders and notes stay.", "Clear all") { clearHistory() }
    }

    fun askImport(text: String) {
        // Backups made before notes existed have none, and leave yours alone.
        val hasNotes = runCatching { org.json.JSONObject(text).has("notes") }.getOrDefault(false)
        ask.value = Ask(AskKind.REPLACE, "Replace with this backup?", if (hasNotes) "Your current reminders, history and notes will be replaced by the file's contents."
            else "Your current reminders and history will be replaced by the file's contents. Your notes stay.", "Replace") { importJson(text) }
    }

    fun bulkDelete(ids: Set<Long>) {
        selection.value = emptySet()
        val rep = reminders.value.any { it.id in ids && it.rule != null }
        act({ "${ids.size} deleted" + if (rep) " (incl. repeating)" else "" }) { ids.forEach { repo.delete(it) } }
    }

    fun clearHistory() = act({ "History cleared" }) { repo.clearDone() }

    fun undo(s: Snapshot) = viewModelScope.launch { repo.restore(s) }

    fun saveSettings(s: AppSettings) {
        val old = settings.value
        settingsStore.save(s)
        if (old.tone != s.tone || old.vibrate != s.vibrate) tidyChannels()
    }

    suspend fun exportJson() = repo.exportJson()
    fun importJson(text: String) = viewModelScope.launch {
        val msg = runCatching { repo.importJson(text).let { (r, n) -> "Imported $r reminders" + if (n != null) " and $n notes" else "" } }.getOrElse { "That file isn't a nudge backup" }
        toasts.send(Toast(msg))
    }
    fun say(text: String) = viewModelScope.launch { toasts.send(Toast(text)) }
}
