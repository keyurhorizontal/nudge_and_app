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
 * Reminder tones. A tone key is one of the built-in keys, [SILENT], or "uri:<content uri>" for a phone tone.
 *
 * Android fixes a channel's sound and vibration once it is created, so every (tone, vibrate) pair gets its own
 * channel; unused ones are deleted by [cleanup].
 */
object Tones {
    data class Tone(val key: String, val name: String, val note: String, @RawRes val res: Int)

    const val DEFAULT = "bell"
    const val SILENT = "silent"
    private const val PHONE = "uri:"
    private const val PREFIX = "r_"
    private const val LEGACY = "reminders"

    val BUILT_IN = listOf(
        Tone("bell", "Temple bell", "Default · 2 s", R.raw.tone_bell),
        Tone("chime", "Soft chime", "1 s", R.raw.tone_chime),
        Tone("knock", "Wood knock", "Short, quiet", R.raw.tone_knock),
        Tone("two", "Two notes", "1 s", R.raw.tone_two),
        Tone("rise", "Rising bells", "Gets louder · 4 s", R.raw.tone_rise),
    )

    fun phoneKey(uri: Uri) = PHONE + uri
    fun isPhone(key: String) = key.startsWith(PHONE)

    fun uri(ctx: Context, key: String): Uri? = when {
        key == SILENT -> null
        isPhone(key) -> Uri.parse(key.removePrefix(PHONE))
        // By name, not number: numeric resource ids can change between builds, and Android stores this uri in the channel.
        else -> (BUILT_IN.firstOrNull { it.key == key } ?: BUILT_IN.first()).let {
            Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${ctx.packageName}/raw/${ctx.resources.getResourceEntryName(it.res)}")
        }
    }

    /** "Temple bell", "Silent", or the phone tone's own title. */
    fun label(ctx: Context, key: String): String = when {
        key == SILENT -> "Silent"
        isPhone(key) -> runCatching { RingtoneManager.getRingtone(ctx, uri(ctx, key))?.getTitle(ctx) }.getOrNull() ?: "Phone tone"
        else -> (BUILT_IN.firstOrNull { it.key == key } ?: BUILT_IN.first()).name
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
