package app.nudge.notify

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/** Repeats a short recording to fill a chosen number of seconds. Plain maths, no Android. */
object ToneMix {
    /** How many times the sound is struck. Only whole strikes, so it ends naturally up to one strike early. */
    fun strikes(secs: Int, every: Double, tail: Double) = ((secs - tail) / every + 1e-6).toInt().coerceAtLeast(0) + 1

    fun seconds(secs: Int, every: Double, tail: Double) = minOf(secs.toDouble(), (strikes(secs, every, tail) - 1) * every + tail)

    /** [rising]: each strike is louder than the one before. */
    fun mix(sound: ShortArray, rate: Int, secs: Int, every: Double, tail: Double, rising: Boolean): ShortArray {
        val n = strikes(secs, every, tail)
        val out = FloatArray((seconds(secs, every, tail) * rate).roundToInt())
        for (h in 0 until n) {
            val gain = if (rising && n > 1) .4f + .6f * h / (n - 1) else 1f
            val at = (h * every * rate).roundToInt()
            for (i in sound.indices) { if (at + i >= out.size) break; out[at + i] += sound[i] * gain }
        }
        val peak = out.maxOf { abs(it) }.coerceAtLeast(1f)
        val scale = .89f * Short.MAX_VALUE / peak
        val fade = (rate / 10).coerceAtMost(out.size)
        return ShortArray(out.size) { i ->
            val left = out.size - i
            (out[i] * scale * if (left <= fade) left.toFloat() / fade else 1f).roundToInt().toShort()
        }
    }

    /** Samples and rate of a 16-bit mono WAV. */
    fun readWav(b: ByteArray): Pair<ShortArray, Int> {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        var o = 12; var rate = 22050
        while (o + 8 <= b.size) {
            val id = String(b, o, 4, Charsets.ISO_8859_1); val size = bb.getInt(o + 4)
            if (id == "fmt ") rate = bb.getInt(o + 12)
            if (id == "data") return ShortArray(minOf(size, b.size - o - 8) / 2) { bb.getShort(o + 8 + it * 2) } to rate
            o += 8 + size + (size and 1)
        }
        error("No sound data")
    }

    fun writeWav(x: ShortArray, rate: Int): ByteArray {
        val bb = ByteBuffer.allocate(44 + x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + x.size * 2).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(x.size * 2)
        x.forEach { bb.putShort(it) }
        return bb.array()
    }
}

/**
 * Gives Android the built-in tones at the chosen length: content://<app>.tones/bell/10.
 * Exported because the system, not nudge, plays notification sounds. Read-only, and serves nothing but these tones.
 */
class ToneProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri) = "audio/x-wav"

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        if (mode != "r") throw SecurityException("Read only")
        val parts = uri.pathSegments
        val tone = Tones.BUILT_IN.firstOrNull { it.key == parts.getOrNull(0) }
        val secs = parts.getOrNull(1)?.toIntOrNull()
        if (parts.size != 2 || tone == null || secs == null || secs !in Tones.SECS) throw FileNotFoundException("No such tone")
        return try {
            synchronized(LOCK) { AssetFileDescriptor(ParcelFileDescriptor.open(file(context!!, tone, secs), ParcelFileDescriptor.MODE_READ_ONLY), 0, AssetFileDescriptor.UNKNOWN_LENGTH) }
        } catch (e: IOException) {
            // For example the phone's storage is full: the short original is better than a silent reminder.
            context!!.resources.openRawResourceFd(tone.res)
        }
    }

    /** Made when first needed; Android may clear the cache at any time, then it is simply made again. */
    private fun file(ctx: Context, t: Tones.Tone, secs: Int): File {
        val dir = File(ctx.cacheDir, "tones").apply { mkdirs() }
        val f = File(dir, "${t.key}_${secs}_v$VERSION.wav")
        if (!f.exists()) {
            val (x, rate) = ToneMix.readWav(ctx.resources.openRawResource(t.res).use { it.readBytes() })
            val tmp = File(dir, "new.tmp")
            tmp.writeBytes(ToneMix.writeWav(ToneMix.mix(x, rate, secs, t.every, t.tail, t.rising), rate))
            if (!tmp.renameTo(f)) throw FileNotFoundException("Could not make the tone")
            // Trying many lengths shouldn't fill the phone.
            dir.listFiles()?.filter { it != f }?.sortedByDescending { it.lastModified() }?.drop(7)?.forEach { it.delete() }
        }
        return f
    }

    // Lets Android keep the link when it saves notification settings.
    override fun canonicalize(url: Uri) = url
    override fun uncanonicalize(url: Uri) = url

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        val LOCK = Any()
        /** Raise when a recording or the mixing changes, so files made before are not used again. */
        const val VERSION = 1
    }
}
