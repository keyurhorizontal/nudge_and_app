package app.nudge.notify

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import app.nudge.R
import app.nudge.data.*
import app.nudge.domain.*
import app.nudge.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime

const val EXTRA_ID = "id"
const val EXTRA_AT = "at"
const val EXTRA_MIN = "min"
const val EXTRA_AGAIN = "again"
private const val AGAIN_OFFSET = 1_000_000_000

/** One exact alarm per reminder (request code = reminder id). */
object AlarmScheduler {
    private fun pi(ctx: Context, id: Long, at: Long, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(ctx, id.toInt(),
            Intent(ctx, AlarmReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, at),
            flags or PendingIntent.FLAG_IMMUTABLE)

    fun canExact(ctx: Context) = android.os.Build.VERSION.SDK_INT < 31 ||
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()

    fun schedule(ctx: Context, r: Reminder) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancel(ctx, r.id)
        if (r.at <= System.currentTimeMillis()) return
        val p = pi(ctx, r.id, r.at) ?: return
        if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, p)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, p)
    }

    fun cancel(ctx: Context, id: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        pi(ctx, id, 0)?.let { am.cancel(it) }
    }

    private fun againPi(ctx: Context, id: Long, occAt: Long, n: Int) = PendingIntent.getBroadcast(ctx, (id % AGAIN_OFFSET).toInt() + AGAIN_OFFSET,
        Intent(ctx, AlarmReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, occAt).putExtra(EXTRA_AGAIN, n),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Rings the same occurrence again in 10 min if nobody touched the notification. */
    fun scheduleAgain(ctx: Context, id: Long, occAt: Long, n: Int) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val t = System.currentTimeMillis() + 10 * 60_000L
        val p = againPi(ctx, id, occAt, n)
        if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p)
    }

    fun cancelAgain(ctx: Context, id: Long) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(againPi(ctx, id, 0, 0))
    }
}

object Notifier {
    /** Default reminder channel (tone + vibrate from Settings). */
    fun ensureChannel(ctx: Context): String {
        val s = SettingsStore.get(ctx).current
        return Tones.ensure(ctx, s.tone, s.vibrate, isDefault = true)
    }

    /** The reminder's own tone channel, or the default one. */
    fun channelFor(ctx: Context, r: Reminder, s: AppSettings): String =
        r.tone?.takeIf { it != s.tone }?.let { Tones.ensure(ctx, it, s.vibrate, isDefault = false) }
            ?: Tones.ensure(ctx, s.tone, s.vibrate, isDefault = true)

    /** Keeps only the channels in use: default + tones that pending reminders use. */
    suspend fun tidyChannels(ctx: Context) {
        val s = SettingsStore.get(ctx).current
        val ownTones = Repo.get(ctx).dao.allReminders().mapNotNull { it.tone }.filter { it != s.tone }.toSet()
        val keep = ownTones.map { Tones.ensure(ctx, it, s.vibrate, isDefault = false) }.toSet() + ensureChannel(ctx)
        Tones.cleanup(ctx, keep)
    }

    /** Removes the notification and any pending "ring again". */
    fun cancel(ctx: Context, id: Long) {
        ctx.getSystemService(NotificationManager::class.java).cancel(id.toInt())
        AlarmScheduler.cancelAgain(ctx, id)
    }

    fun isShowing(ctx: Context, id: Long) = runCatching {
        ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == id.toInt() }
    }.getOrDefault(false)

    private val LINK = Regex("""(https?://\S+|www\.\S+|\b[\w-]+\.(com|sa|net|org|io|gov\.sa|com\.sa)\S*)""", RegexOption.IGNORE_CASE)
    fun linkIn(title: String): String? = LINK.find(title)?.value?.let { if (it.startsWith("http", true)) it else "https://$it" }
    fun isCall(title: String) = title.trim().let { it.startsWith("call", true) || it.startsWith("ring ", true) || it.startsWith("اتصل") }

    /** Third button: Call → WhatsApp → Open link → Skip (repeating) → Tomorrow. */
    fun slot3(r: Reminder): String = when {
        r.phone != null && isCall(r.title) -> "call"
        r.phone != null -> "wa"
        linkIn(r.title) != null -> "open"
        r.repeat != null -> "skip"
        else -> "tomorrow"
    }

    fun show(ctx: Context, r: Reminder, s: AppSettings, occAt: Long = r.at, again: Int = 0) {
        val channel = channelFor(ctx, r, s)
        val id = r.id.toInt()
        val occ = occAt.ldt()
        val sub = if (again > 0) "Again · was ${fmtTime(occ)}"
            else fmtTime(occ) + (r.repeat?.let { " · " + it.shortLabel(s.workMask, s.weekendMask) } ?: "")
        fun act(action: String, code: Int) = PendingIntent.getBroadcast(ctx, id * 10 + code,
            Intent(ctx, ActionReceiver::class.java).setAction(action).putExtra(EXTRA_ID, r.id).putExtra(EXTRA_AT, occAt)
                .putExtra(EXTRA_MIN, s.laterMin), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(ctx, id * 10 + 3,
            Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_LATER).putExtra(EXTRA_ID, r.id).putExtra(EXTRA_AT, occAt)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val rv = android.widget.RemoteViews(ctx.packageName, R.layout.notif_content).apply {
            setTextViewText(R.id.nt, r.title); setTextViewText(R.id.ns, sub)
            val src = android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.notif_large)
            val bmp = android.graphics.Bitmap.createBitmap(src.width, src.height, android.graphics.Bitmap.Config.ARGB_8888)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.BitmapShader(src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            android.graphics.Canvas(bmp).drawCircle(src.width / 2f, src.height / 2f, src.width / 2f, paint)
            setImageViewBitmap(R.id.ni, bmp)
        }
        val b = Notification.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_nudge)
            .setColor(0xFF8A5A1F.toInt())
            .setContentTitle(r.title)
            .setContentText(sub)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(rv).setCustomBigContentView(rv)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setDeleteIntent(act(ActionReceiver.DISMISS, 5))
            .setAutoCancel(true)
            .setShowWhen(false).setWhen(occAt)
            .addAction(Notification.Action.Builder(null, "Done", act(ActionReceiver.DONE, 1)).build())
            .addAction(Notification.Action.Builder(null, "Later · ${laterLabel(s.laterMin)}", act(ActionReceiver.LATER, 2)).build())
        val third: Pair<String, PendingIntent>? = when (slot3(r)) {
            "call" -> "Call" to PendingIntent.getActivity(ctx, id * 10 + 4,
                Intent(ctx, SendActivity::class.java).putExtra(EXTRA_ID, r.id).putExtra(EXTRA_AT, occAt).putExtra("call", true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            "wa" -> "WhatsApp" to PendingIntent.getActivity(ctx, id * 10 + 4,
                Intent(ctx, SendActivity::class.java).putExtra(EXTRA_ID, r.id).putExtra(EXTRA_AT, occAt),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            "open" -> "Open" to PendingIntent.getActivity(ctx, id * 10 + 4,
                Intent(ctx, SendActivity::class.java).putExtra(EXTRA_ID, r.id).putExtra(EXTRA_AT, occAt).putExtra("open", true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            "skip" -> "Skip" to act(ActionReceiver.SKIP, 6)
            else -> "Tomorrow" to act(ActionReceiver.TOMORROW, 7)
        }
        third?.let { (l, p) -> b.addAction(Notification.Action.Builder(null, l, p).build()) }
        runCatching { ctx.getSystemService(NotificationManager::class.java).notify(id, b.build()) }
        val limit = when (s.reRing) { 1 -> 1; 2 -> 6; else -> 0 }
        if (again < limit) AlarmScheduler.scheduleAgain(ctx, r.id, occAt, again + 1)
    }

    fun laterLabel(min: Int) = if (min % 60 == 0) "${min / 60} h" else "$min min"
}

private fun BroadcastReceiver.async(block: suspend () -> Unit) {
    val pr = goAsync()
    CoroutineScope(Dispatchers.IO).launch { try { block() } catch (_: Exception) { } finally { pr.finish() } }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1); val at = intent.getLongExtra(EXTRA_AT, 0)
        val again = intent.getIntExtra(EXTRA_AGAIN, 0)
        async {
            val repo = Repo.get(ctx)
            val r = repo.dao.reminder(id) ?: return@async
            if (again > 0) {
                // Only if the notification is still there untouched (swiped away = seen, so stay quiet).
                if (Notifier.isShowing(ctx, id) && (r.repeat != null || r.at == at))
                    Notifier.show(ctx, r, SettingsStore.get(ctx).current, occAt = at, again = again)
                return@async
            }
            if (r.at != at) { AlarmScheduler.schedule(ctx, r); return@async } // stale alarm: re-arm the real one
            repo.fire(r)
        }
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1); val at = intent.getLongExtra(EXTRA_AT, 0)
        val min = intent.getIntExtra(EXTRA_MIN, 15)
        async {
            val repo = Repo.get(ctx)
            when (intent.action) {
                DONE -> repo.markDone(id, at)
                LATER -> { repo.snooze(id, LocalDateTime.now().plusMinutes(min.toLong())); SettingsStore.get(ctx).recordSnooze(min) }
                TOMORROW -> {
                    var t = at.ldt().plusDays(1); while (!t.isAfter(LocalDateTime.now())) t = t.plusDays(1)
                    repo.snooze(id, t)
                }
                SKIP -> Notifier.cancel(ctx, id)            // series already moved on when it rang
                DISMISS -> AlarmScheduler.cancelAgain(ctx, id) // swiped away: seen, not done — stays in the app
            }
        }
    }
    companion object {
        const val DONE = "app.nudge.DONE"; const val LATER = "app.nudge.LATER"; const val TOMORROW = "app.nudge.TOMORROW"
        const val SKIP = "app.nudge.SKIP"; const val DISMISS = "app.nudge.DISMISS"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        async { Repo.get(ctx).rearmAll() }
    }
    private companion object {
        val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED")
    }
}

/** Opens WhatsApp with the filled template. Invisible; the notification stays so the user can still tap Done. */
class SendActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(EXTRA_ID, -1); val at = intent.getLongExtra(EXTRA_AT, 0)
        val r = runBlocking { Repo.get(this@SendActivity).dao.reminder(id) }
        when {
            r == null -> {}
            intent.getBooleanExtra("call", false) && r.phone != null -> runCatching {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${r.phone}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            intent.getBooleanExtra("open", false) -> Notifier.linkIn(r.title)?.let { link ->
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show() }
            }
            r.phone != null -> openWhatsApp(this, r.phone, r.contactName, r.title, if (at > 0) at.ldt() else r.time)
        }
        finish()
    }
}

fun whatsAppMessage(ctx: Context, name: String?, title: String, t: LocalDateTime): String =
    fillTemplate(SettingsStore.get(ctx).current.template, name, title, relDayLower(t.toLocalDate()), fmtTime(t))

fun openWhatsApp(ctx: Context, phone: String, name: String?, title: String, t: LocalDateTime) {
    val msg = whatsAppMessage(ctx, name, title, t)
    val uri = Uri.parse("https://wa.me/${phone.filter { it.isDigit() }}?text=${Uri.encode(msg)}")
    val pm = ctx.packageManager
    val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { runCatching { pm.getPackageInfo(it, 0) }.isSuccess }
    val i = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (pkg != null) i.setPackage(pkg)
    try { ctx.startActivity(i) } catch (_: Exception) {
        Toast.makeText(ctx, "WhatsApp isn't installed", Toast.LENGTH_SHORT).show()
    }
}
