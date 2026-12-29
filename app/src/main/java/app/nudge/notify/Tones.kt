package app.nudge.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import androidx.annotation.RawRes
import app.nudge.R

/**
 * Reminder tones. A tone key is a built-in key, optionally with its length ("bell" plays once, "bell@10" for 10 seconds),
 * [SILENT], or "uri:<content uri>" for a phone tone.
 *
 * Android fixes a channel's sound and vibration once it is created, so every (tone, vibrate) pair gets its own
 * channel; unused ones are deleted by [cleanup].
 */
object Tones {
    /** [every] = seconds between repeats when made longer, [tail] = how long one takes to fade. */
    data class Tone(val key: String, val name: String, val note: String, @RawRes val res: Int, val every: Double, val tail: Double, val rising: Boolean = false)

    val SECS = 3..30
    const val DEFAULT_SECS = 10

    const val DEFAULT = "bell"
    const val SILENT = "silent"
    private const val PHONE = "uri:"
    private const val PREFIX = "r_"
    private const val LEGACY = "reminders"

    val BUILT_IN = listOf(
        Tone("bell", "Temple bell", "Default", R.raw.tone_bell, 2.2, 2.6),
        Tone("chime", "Soft chime", "", R.raw.tone_chime, 1.5, 1.3),
        Tone("knock", "Wood knock", "Quiet", R.raw.tone_knock, 1.2, .45),
        Tone("two", "Two notes", "", R.raw.tone_two, 1.8, 1.4),
        Tone("rise", "Rising bells", "Gets louder", R.raw.tone_rise, 3.0, 2.6, rising = true),
    )

    fun phoneKey(uri: Uri) = PHONE + uri
    fun isPhone(key: String) = key.startsWith(PHONE)

    /** The key without its length. */
    fun base(key: String) = if (isPhone(key)) key else key.substringBefore('@')
    /** The chosen length, or null when it just plays once (as before lengths existed), is silent or a phone tone. */
    fun secs(key: String): Int? = if (isPhone(key) || '@' !in key) null else key.substringAfter('@').toIntOrNull()?.takeIf { it in SECS }
    fun withSecs(key: String, secs: Int) = "${base(key)}@$secs"
    private fun builtIn(key: String) = BUILT_IN.firstOrNull { it.key == base(key) } ?: BUILT_IN.first()

    /** How long a built-in tone really plays, for the progress line. */
    fun playSeconds(key: String): Double = builtIn(key).let { t -> secs(key)?.let { ToneMix.seconds(it, t.every, t.tail) } ?: t.tail }

    fun uri(ctx: Context, key: String): Uri? = when {
        key == SILENT -> null
        isPhone(key) -> Uri.parse(key.removePrefix(PHONE))
        // By name, not number: numeric resource ids can change between builds, and Android stores this uri in the channel.
        secs(key) != null -> Uri.parse("${ContentResolver.SCHEME_CONTENT}://${ctx.packageName}.tones/${builtIn(key).key}/${secs(key)}")
        else -> builtIn(key).let {
            Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${ctx.packageName}/raw/${ctx.resources.getResourceEntryName(it.res)}")
        }
    }

    /** "Temple bell · 10 s", "Silent", or the phone tone's own title. */
    fun label(ctx: Context, key: String): String = when {
        key == SILENT -> "Silent"
        isPhone(key) -> runCatching { RingtoneManager.getRingtone(ctx, uri(ctx, key))?.getTitle(ctx) }.getOrNull() ?: "Phone tone"
        else -> builtIn(key).name + (secs(key)?.let { " · $it s" } ?: "")
    }

    private val PATTERNS = mapOf(1 to longArrayOf(0, 250, 150, 250), 2 to longArrayOf(0, 700, 300, 700, 300, 700))

    fun channelId(key: String, vibrate: Int) = "$PREFIX${vibrate}n_${Integer.toHexString(key.hashCode())}" // "n": sound uri by name

    /** Creates (if needed) the channel for this tone + vibrate setting and returns its id. */
    fun ensure(ctx: Context, key: String, vibrate: Int, isDefault: Boolean): String {
        val id = channelId(key, vibrate)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(id) == null) {
            val name = if (isDefault) "Reminders" else "Reminders · ${label(ctx, key)}"
            nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Your reminders at their time"
                setSound(uri(ctx, key), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                val p = PATTERNS[vibrate]
                enableVibration(p != null)
                if (p != null) vibrationPattern = p
            })
        }
        return id
    }

    /** Deletes tone channels nothing uses any more (and the pre-2.5 single channel). Keeps any with a notification showing. */
    fun cleanup(ctx: Context, keepIds: Set<String>) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val showing = runCatching { nm.activeNotifications.map { it.notification.channelId }.toSet() }.getOrDefault(emptySet())
        nm.notificationChannels.forEach { c ->
            val ours = c.id.startsWith(PREFIX) || c.id == LEGACY
            if (ours && c.id !in keepIds && c.id !in showing) nm.deleteNotificationChannel(c.id)
        }
    }

    /** True when the user changed the default channel's sound in Android settings, so our label would be wrong. */
    fun changedInAndroid(ctx: Context, key: String, vibrate: Int): Boolean {
        val c = ctx.getSystemService(NotificationManager::class.java).getNotificationChannel(channelId(key, vibrate)) ?: return false
        return c.sound != uri(ctx, key)
    }

    fun phoneSilent(ctx: Context) = ctx.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL

    /* ---------- Preview ---------- */

    private var playing: Ringtone? = null

    fun play(ctx: Context, key: String) {
        stop()
        val u = uri(ctx, key) ?: return
        playing = runCatching {
            RingtoneManager.getRingtone(ctx.applicationContext, u)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                play()
            }
        }.getOrNull()
    }

    fun isPlaying() = playing?.isPlaying == true

    fun stop() { runCatching { playing?.stop() }; playing = null }
}
