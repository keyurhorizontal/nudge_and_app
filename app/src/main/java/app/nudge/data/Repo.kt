package app.nudge.data

import android.content.Context
import app.nudge.domain.*
import app.nudge.notify.AlarmScheduler
import app.nudge.notify.Notifier
import app.nudge.notify.Tones
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

data class Snapshot(val reminders: List<Reminder>, val done: List<DoneItem>)

/** All writes go through here so the alarms always match the database. */
class Repo private constructor(ctx: Context) {
    private val app = ctx.applicationContext
    val dao = NudgeDb.get(app).dao()
    private val settings get() = SettingsStore.get(app).current

    suspend fun snapshot() = Snapshot(dao.allReminders(), dao.allDone())

    suspend fun restore(s: Snapshot) {
        val before = dao.allReminders()
        dao.replaceAll(s.reminders, s.done)
        before.forEach { AlarmScheduler.cancel(app, it.id) }
        s.reminders.forEach { AlarmScheduler.schedule(app, it) }
    }

    suspend fun add(r: Reminder): Long {
        val id = dao.insert(r)
        dao.reminder(id)?.let { AlarmScheduler.schedule(app, it); learn(it) }
        return id
    }

    suspend fun save(r: Reminder) {
        val fresh = r.copy(notifiedAt = if (r.at > System.currentTimeMillis()) null else r.notifiedAt)
        dao.update(fresh)
        AlarmScheduler.schedule(app, fresh)
        Notifier.cancel(app, r.id)
        learn(fresh)
    }

    /** "Edit this one only" for a repeating reminder: a one-off copy for this time, series moves on. */
    suspend fun saveThisOnly(series: Reminder, edited: Reminder, shownAt: Long? = null) {
        add(edited.copy(id = 0, rule = null, fired = 0, notifiedAt = null))
        // If it rang while being edited, the series has moved on already.
        if (shownAt == null || shownAt == series.at) advance(series)
    }

    suspend fun delete(id: Long) {
        dao.deleteReminder(id); AlarmScheduler.cancel(app, id); Notifier.cancel(app, id)
    }

    /** Skip the current occurrence of a repeating reminder. Returns the next time, or null if the series ended. */
    suspend fun advance(r: Reminder): LocalDateTime? {
        val rule = r.repeat ?: run { delete(r.id); return null }
        val next = rule.next(r.time, r.fired + 1)
        if (next == null) { delete(r.id); return null }
        val n = r.copy(at = next.millis(), fired = r.fired + 1, notifiedAt = null)
        dao.update(n); AlarmScheduler.schedule(app, n); Notifier.cancel(app, r.id)
        return next
    }

    /**
     * Done. One-off: moves to history. Repeating: logs this occurrence; if it hasn't fired yet (done early)
     * the series moves to the next time. [occAt] = the occurrence from a notification (series may have moved on).
     */
    suspend fun markDone(id: Long, occAt: Long? = null): LocalDateTime? {
        val r = dao.reminder(id) ?: return null
        val now = System.currentTimeMillis()
        dao.insert(DoneItem(title = r.title, doneAt = now, at = occAt ?: r.at, phone = r.phone, contactName = r.contactName))
        Notifier.cancel(app, id)
        if (r.repeat == null) { dao.deleteReminder(id); AlarmScheduler.cancel(app, id); return null }
        return if (occAt == null || occAt == r.at) advance(r) else r.time
    }

    /** Later. One-off: moves its time. Repeating: a one-off copy at the new time, series untouched. */
    suspend fun snooze(id: Long, until: LocalDateTime) {
        val r = dao.reminder(id) ?: return
        Notifier.cancel(app, id)
        if (r.repeat == null) {
            val n = r.copy(at = until.millis(), notifiedAt = null)
            dao.update(n); AlarmScheduler.schedule(app, n)
        } else {
            val cid = dao.insert(Reminder(title = r.title, at = until.millis(), phone = r.phone, contactName = r.contactName, tone = r.tone))
            dao.reminder(cid)?.let { AlarmScheduler.schedule(app, it) }
            if (r.at <= System.currentTimeMillis()) advance(r)
        }
    }

    suspend fun restoreDone(d: DoneItem, at: LocalDateTime) {
        dao.deleteDone(d.id)
        add(Reminder(title = d.title, at = at.millis(), phone = d.phone, contactName = d.contactName))
    }

    suspend fun clearDone() = dao.clearDone()
    suspend fun purgeOld() = dao.purgeDone(System.currentTimeMillis() - 30L * 24 * 3600 * 1000)

    /** Alarm fired (or found overdue after boot): show it, then move a repeating series to its next time. */
    suspend fun fire(r: Reminder) {
        Notifier.show(app, r, settings)
        val rule = r.repeat
        if (rule == null) { dao.update(r.copy(notifiedAt = System.currentTimeMillis())); return }
        val next = rule.next(maxOf(r.time, LocalDateTime.now().minusSeconds(1)), r.fired + 1)
        if (next == null) dao.update(r.copy(rule = null, notifiedAt = System.currentTimeMillis()))
        else {
            val n = r.copy(at = next.millis(), fired = r.fired + 1, notifiedAt = null)
            dao.update(n); AlarmScheduler.schedule(app, n)
        }
    }

    /** Boot / time change / app start: re-arm every alarm; show anything missed while the phone was off. */
    suspend fun rearmAll() {
        val now = System.currentTimeMillis()
        for (r in dao.allReminders()) {
            if (r.at > now) AlarmScheduler.schedule(app, r)
            else if (r.notifiedAt == null) fire(r)
        }
    }

    /* ---------- Learning ---------- */

    private suspend fun learn(r: Reminder) {
        val key = norm(r.title).trim()
        if (key.isEmpty()) return
        val old = dao.usage(key)
        dao.upsert(Usage(key, r.title, r.time.toLocalTime().mins(), r.rule, r.phone ?: old?.phone,
            r.contactName ?: old?.contactName, (old?.count ?: 0) + 1))
    }

    /* ---------- Export / import (manual backup file) ---------- */

    suspend fun exportJson(): String {
        val o = JSONObject().put("app", "nudge").put("v", 1).put("exportedAt", System.currentTimeMillis())
        o.put("reminders", JSONArray(dao.allReminders().map {
            JSONObject().put("title", it.title).put("at", it.at).put("rule", it.rule ?: JSONObject.NULL)
                .put("phone", it.phone ?: JSONObject.NULL).put("name", it.contactName ?: JSONObject.NULL).put("fired", it.fired)
                .put("tone", it.tone ?: JSONObject.NULL)
        }))
        o.put("done", JSONArray(dao.allDone().map {
            JSONObject().put("title", it.title).put("doneAt", it.doneAt).put("at", it.at)
                .put("phone", it.phone ?: JSONObject.NULL).put("name", it.contactName ?: JSONObject.NULL)
        }))
        o.put("notes", JSONArray(dao.allNotes().map {
            JSONObject().put("title", it.title).put("body", it.body).put("day", it.day).put("c", it.createdAt)
        }))
        o.put("usage", JSONArray(dao.allUsage().map {
            JSONObject().put("key", it.key).put("title", it.title).put("t", it.timeMin).put("rule", it.rule ?: JSONObject.NULL)
                .put("phone", it.phone ?: JSONObject.NULL).put("name", it.contactName ?: JSONObject.NULL).put("c", it.count).put("l", it.lastUsed)
        }))
        val s = settings
        o.put("settings", JSONObject().put("tpl", s.template).put("cc", s.countryCode).put("later", s.laterMin)
            .put("work", s.workMask).put("weekend", s.weekendMask).put("tone", s.tone).put("vib", s.vibrate))
        return o.toString(2)
    }

    /**
     * Replaces everything with the file's contents. Throws if the file isn't a nudge backup.
     * A file made before notes existed leaves the current notes alone.
     * Phone tones are dropped (that tone may not exist on this phone, and a missing one can ring silently).
     */
    suspend fun importJson(text: String): Pair<Int, Int?> {
        val o = JSONObject(text)
        require(o.optString("app") == "nudge") { "Not a nudge backup" }
        fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k)
        val ra = o.getJSONArray("reminders")
        val rs = (0 until ra.length()).map { ra.getJSONObject(it) }.map {
            Reminder(title = it.getString("title"), at = it.getLong("at"), rule = it.str("rule"), phone = it.str("phone"),
                contactName = it.str("name"), fired = it.optInt("fired"), tone = it.str("tone")?.takeUnless(Tones::isPhone))
        }
        val da = o.optJSONArray("done") ?: JSONArray()
        val ds = (0 until da.length()).map { da.getJSONObject(it) }.map {
            DoneItem(title = it.getString("title"), doneAt = it.getLong("doneAt"), at = it.getLong("at"), phone = it.str("phone"), contactName = it.str("name"))
        }
        val ua = o.optJSONArray("usage") ?: JSONArray()
        val us = (0 until ua.length()).map { ua.getJSONObject(it) }.map {
            Usage(it.getString("key"), it.getString("title"), it.getInt("t"), it.str("rule"), it.str("phone"), it.str("name"), it.optInt("c", 1), it.optLong("l"))
        }
        val ns = o.optJSONArray("notes")?.let { na ->
            (0 until na.length()).map { na.getJSONObject(it) }.map {
                Note(title = it.getString("title"), body = it.optString("body"), day = it.getLong("day"), createdAt = it.optLong("c", System.currentTimeMillis()))
            }
        }
        dao.allReminders().forEach { AlarmScheduler.cancel(app, it.id); Notifier.cancel(app, it.id) }
        dao.replaceAll(emptyList(), ds)
        dao.wipeUsage(); dao.putUsage(us)
        rs.forEach { dao.insert(it) }
        ns?.let { dao.replaceNotes(it) }
        o.optJSONObject("settings")?.let { st ->
            val ss = SettingsStore.get(app)
            ss.save(ss.current.copy(template = st.optString("tpl", ss.current.template), countryCode = st.optString("cc", ss.current.countryCode),
                laterMin = st.optInt("later", ss.current.laterMin), workMask = st.optInt("work", ss.current.workMask),
                weekendMask = st.optInt("weekend", ss.current.weekendMask), tone = st.optString("tone", ss.current.tone).takeUnless(Tones::isPhone) ?: ss.current.tone,
                vibrate = st.optInt("vib", ss.current.vibrate)))
        }
        rearmAll()
        return rs.size to ns?.size
    }

    companion object {
        @Volatile private var inst: Repo? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: Repo(ctx).also { inst = it } }
    }
}
