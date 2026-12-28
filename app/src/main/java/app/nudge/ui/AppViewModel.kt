package app.nudge.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.nudge.data.*
import app.nudge.domain.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class Screen { HOME, SEARCH, HISTORY, SETTINGS }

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
) { val isNew get() = id == 0L }

data class Toast(val text: String, val undo: Snapshot? = null, val onUndo: (() -> Unit)? = null, val key: Long = System.nanoTime())

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repo.get(app)
    val settingsStore = SettingsStore.get(app)
    val settings = settingsStore.flow

    val reminders = repo.dao.reminders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val done = repo.dao.done().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val usage = repo.dao.usage().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Ticks every 30 s so "Missed / Today / Tomorrow" stay right while the app is open. */
    val now = flow { while (true) { emit(LocalDateTime.now()); delay(30_000) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalDateTime.now())

    var screen = MutableStateFlow(Screen.HOME)
    val selection = MutableStateFlow<Set<Long>>(emptySet())
    val draft = MutableStateFlow<Draft?>(null)
    val laterFor = MutableStateFlow<Pair<Long, Long>?>(null)   // reminder id, occurrence time
    /** Later sheet opened from the Missed strip: titled "Reschedule" and shows the missed time. */
    val laterReschedule = MutableStateFlow(false)
    val toasts = Channel<Toast>(Channel.BUFFERED)
    val confirmDelete = MutableStateFlow<Reminder?>(null)
    val confirmBulk = MutableStateFlow<Set<Long>?>(null)

    /** Ticked rows wait a moment (struck through, Undo shown) before they really move to Done. */
    val pendingDone = MutableStateFlow<Set<Long>>(emptySet())
    private val pendingJobs = mutableMapOf<Long, kotlinx.coroutines.Job>()

    fun tick(r: Reminder) {
        if (r.id in pendingDone.value) { pendingJobs.remove(r.id)?.cancel(); pendingDone.value -= r.id; return }
        pendingDone.value += r.id
        viewModelScope.launch {
            val snap = repo.snapshot()
            val job = launch {
                delay(3500)
                pendingJobs.remove(r.id); pendingDone.value -= r.id
                repo.markDone(r.id)
            }
            pendingJobs[r.id] = job
            val next = r.repeat?.next(r.time, r.fired + 1)
            toasts.send(Toast("Done · ${r.title}" + (next?.let { " · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" } ?: ""),
                onUndo = {
                    if (job.isActive) { job.cancel(); pendingJobs.remove(r.id); pendingDone.value -= r.id } else undo(snap)
                }))
        }
    }

    override fun onCleared() {
        // Leaving the app mid-wait still completes the ticks.
        val ids = pendingDone.value
        if (ids.isNotEmpty()) kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { ids.forEach { repo.markDone(it) } }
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
        if (!d.isNew || d.ackDuplicate) return null
        val k = norm(d.title).trim()
        if (k.isEmpty()) return null
        return reminders.value.firstOrNull { norm(it.title).trim() == k }
    }

    /* ---------- Draft ---------- */

    fun newDraft(title: String = "", phone: String? = null, name: String? = null) {
        draft.value = Draft(title = title, at = app.nudge.domain.defaultTime(), phone = phone, contactName = name)
    }

    fun editDraft(r: Reminder) {
        draft.value = Draft(id = r.id, title = r.title, at = r.time, rule = r.repeat, phone = r.phone, contactName = r.contactName, tone = r.tone)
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
        val at = d.rule?.next(d.at.minusSeconds(1)) ?: d.at
        draft.value = null
        if (d.isNew) act({ "Saved · ${fmtDate(at.toLocalDate())}, ${fmtTime(at)}" + (d.rule?.let { " · repeats " + it.shortLabel().replaceFirstChar { c -> c.lowercase() } } ?: "") }) {
            d.restoreOf?.let { repo.dao.deleteDone(it) }
            repo.add(Reminder(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone))
        } else act({ "Saved" }) {
            val old = repo.dao.reminder(d.id) ?: return@act null
            repo.save(old.copy(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone,
                fired = if (old.rule == d.rule?.toJson()) old.fired else 0))
        }
    }

    fun saveRepeating(d: Draft, thisOnly: Boolean) {
        draft.value = null
        act({ if (thisOnly) "Changed this one only" else "All future changed" }) {
            val old = repo.dao.reminder(d.id) ?: return@act null
            if (thisOnly) repo.saveThisOnly(old, old.copy(title = d.title.trim(), at = d.at.millis(), phone = d.phone, contactName = d.contactName, tone = d.tone))
            else {
                val at = d.rule?.next(d.at.minusSeconds(1)) ?: d.at
                repo.save(old.copy(title = d.title.trim(), at = at.millis(), rule = d.rule?.toJson(), phone = d.phone, contactName = d.contactName, tone = d.tone,
                    fired = if (old.rule == d.rule?.toJson()) old.fired else 0))
            }
        }
    }

    fun delete(id: Long, wholeSeries: Boolean = true) {
        draft.value = null
        act({ if (it is LocalDateTime) "Skipped · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else if (wholeSeries) "Deleted" else "Skipped" }) {
            val r = repo.dao.reminder(id) ?: return@act null
            if (!wholeSeries && r.repeat != null) repo.advance(r) else { repo.delete(id); null }
        }
    }

    fun markDoneOccurrence(id: Long, occAt: Long) = act({ "Done" }) { repo.markDone(id, occAt) }

    fun restoreFromHistory(d: DoneItem) {
        newDraft(d.title, d.phone, d.contactName)
        draft.value = draft.value?.copy(restoreOf = d.id)
    }

    fun markDone(id: Long) = act({ if (it is LocalDateTime) "Done · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else "Done" }) {
        repo.markDone(id)
    }

    fun snooze(id: Long, until: LocalDateTime, minutes: Int? = null) = act({ "Later · ${relDayLower(until.toLocalDate())} ${fmtTime(until)}" }) {
        repo.snooze(id, until); if (minutes != null) settingsStore.recordSnooze(minutes)
    }

    fun skipOccurrence(id: Long) = act({ if (it is LocalDateTime) "Skipped · next ${relDayLower(it.toLocalDate())} ${fmtTime(it)}" else "Skipped" }) {
        repo.dao.reminder(id)?.let { if (it.repeat != null) repo.advance(it) else { repo.markDone(id); null } }
    }

    fun bulkDone(ids: Set<Long>) { selection.value = emptySet(); act({ "${ids.size} marked done" }) { ids.forEach { repo.markDone(it) } } }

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
        val msg = runCatching { "Imported ${repo.importJson(text)} reminders" }.getOrElse { "That file isn't a nudge backup" }
        toasts.send(Toast(msg))
    }
    fun say(text: String) = viewModelScope.launch { toasts.send(Toast(text)) }
}
