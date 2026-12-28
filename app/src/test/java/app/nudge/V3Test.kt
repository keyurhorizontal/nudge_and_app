package app.nudge

import app.nudge.data.millis
import app.nudge.notify.Tones
import app.nudge.ui.countdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.LocalDateTime

class V3Test {
    private val now = LocalDateTime.of(2026, 12, 22, 17, 20)

    @Test fun countdownFormats() {
        assertEquals("40 min", countdown(now.plusMinutes(40).millis(), now))
        assertEquals("1 min", countdown(now.plusSeconds(10).millis(), now))
        assertEquals("2h", countdown(now.plusHours(2).millis(), now))
        assertEquals("3h 15m", countdown(now.plusMinutes(195).millis(), now))
    }

    @Test fun toneChannelsDifferByToneAndVibrate() {
        assertNotEquals(Tones.channelId("bell", 1), Tones.channelId("chime", 1))
        assertNotEquals(Tones.channelId("bell", 1), Tones.channelId("bell", 2))
        assertEquals(Tones.channelId("bell", 1), Tones.channelId("bell", 1))
    }

    @Test fun phoneToneKeys() {
        assertEquals(true, Tones.isPhone("uri:content://media/internal/audio/media/12"))
        assertEquals(false, Tones.isPhone(Tones.DEFAULT))
    }
}
