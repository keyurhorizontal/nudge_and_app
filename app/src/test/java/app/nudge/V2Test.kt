package app.nudge

import app.nudge.data.Reminder
import app.nudge.domain.defaultTime
import app.nudge.notify.Notifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class V2Test {
    @Test fun defaultTimeRoundsUp() {
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 45), defaultTime(LocalDateTime.of(2026, 12, 15, 9, 41, 30)))
        assertEquals(LocalDateTime.of(2026, 12, 15, 9, 50), defaultTime(LocalDateTime.of(2026, 12, 15, 9, 45, 0)))
        assertEquals(LocalDateTime.of(2026, 12, 16, 0, 0), defaultTime(LocalDateTime.of(2026, 12, 15, 23, 58)))
    }

    private fun r(title: String, phone: String? = null, rule: String? = null) = Reminder(title = title, at = 0, phone = phone, rule = rule)

    @Test fun slot3Order() {
        assertEquals("call", Notifier.slot3(r("Call mom", "+966500000000")))
        assertEquals("wa", Notifier.slot3(r("Send report", "+966500000000")))
        assertEquals("open", Notifier.slot3(r("Pay bill stc.com.sa")))
        assertEquals("tomorrow", Notifier.slot3(r("Buy milk")))
        assertEquals("call", Notifier.slot3(r("call Ali", "+966500000000")))
        assertEquals("tomorrow", Notifier.slot3(r("Call mom")))   // no number → can't call
    }

    @Test fun linkDetection() {
        assertEquals("https://stc.com.sa", Notifier.linkIn("Pay bill stc.com.sa"))
        assertEquals("https://x.io/a", Notifier.linkIn("Read https://x.io/a"))
        assertNull(Notifier.linkIn("Buy milk. Then eggs"))
    }
}
