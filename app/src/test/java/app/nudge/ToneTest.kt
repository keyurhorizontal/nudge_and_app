package app.nudge

import app.nudge.notify.ToneMix
import app.nudge.notify.Tones
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

class ToneTest {
    @Test fun everyToneAndLength() {
        for (t in Tones.BUILT_IN) {
            val (x, rate) = ToneMix.readWav(File("src/main/res/raw/tone_${t.key}.wav").readBytes())
            for (s in Tones.SECS) {
                val y = ToneMix.mix(x, rate, s, t.every, t.tail, t.rising)
                val len = y.size.toDouble() / rate
                assertTrue("${t.key} $s: $len", len <= s + .001 && len > s - t.every - .001)
                assertTrue("${t.key} $s peak", y.maxOf { abs(it.toInt()) } in 28000..30000)
                assertTrue("${t.key} $s ends quietly", abs(y.last().toInt()) < 300)
            }
        }
    }

    @Test fun risingGetsLouder() {
        val t = Tones.BUILT_IN.first { it.rising }
        val (x, rate) = ToneMix.readWav(File("src/main/res/raw/tone_${t.key}.wav").readBytes())
        val y = ToneMix.mix(x, rate, 30, t.every, t.tail, true)
        fun peak(h: Int) = y.drop((h * t.every * rate).toInt()).take((t.every * rate).toInt()).maxOf { abs(it.toInt()) }
        assertTrue(peak(0) < peak(4) && peak(4) < peak(9))
    }

    @Test fun wavRoundTrip() {
        val x = shortArrayOf(0, 100, -100, Short.MAX_VALUE, Short.MIN_VALUE)
        val (y, r) = ToneMix.readWav(ToneMix.writeWav(x, 22050)); assertArrayEquals(x, y); assertEquals(22050, r)
    }

    @Test fun keys() {
        assertEquals("bell@10", Tones.withSecs("bell", 10)); assertEquals("bell@12", Tones.withSecs("bell@10", 12))
        assertEquals("bell", Tones.base("bell@10")); assertEquals("bell", Tones.base("bell"))
        assertEquals(10, Tones.secs("bell@10")); assertNull(Tones.secs("bell")); assertNull(Tones.secs("bell@99")); assertNull(Tones.secs("silent"))
        val phone = "uri:content://media/5@10"
        assertEquals(phone, Tones.base(phone)); assertNull(Tones.secs(phone))
    }
}
