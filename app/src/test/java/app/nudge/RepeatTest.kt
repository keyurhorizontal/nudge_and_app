package app.nudge

import app.nudge.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RepeatTest {
    private val start = LocalDate.of(2026, 12, 15) // Tuesday
    private fun at(y: Int, m: Int, d: Int, h: Int = 10, mi: Int = 0) = LocalDateTime.of(y, m, d, h, mi)
    private fun chain(r: RepeatRule, from: LocalDateTime, n: Int): List<LocalDateTime> {
        val out = mutableListOf<LocalDateTime>(); var t = from; var f = 0
        repeat(n) { val x = r.next(t, f) ?: return out; out += x; t = x; f++ }
        return out
    }

    @Test fun monthly31FallsBackToLastDay() {
        val r = RepeatRule(RUnit.MONTH, every = 2, monthDay = 31, times = listOf(600), startDay = start.withDayOfMonth(1).toEpochDay())
        assertEquals(listOf(at(2026, 12, 31), at(2027, 2, 28), at(2027, 4, 30)), chain(r, at(2026, 12, 15, 11, 20), 3))
    }

    @Test fun everyTwoWeeksTueThuSkipsOffWeek() {
        val r = RepeatRule(RUnit.WEEK, every = 2, days = (1 shl 2) or (1 shl 4), times = listOf(600), startDay = start.toEpochDay())
        assertEquals(listOf(at(2026, 12, 17), at(2026, 12, 29), at(2026, 12, 31)), chain(r, at(2026, 12, 15, 11, 20), 3))
    }

    @Test fun secondTuesdayAndLastFriday() {
        val r = RepeatRule(RUnit.MONTH, monthMode = MonthMode.NTH, nth = 2, nthDay = 2, times = listOf(540), startDay = start.withDayOfMonth(1).toEpochDay())
        assertEquals(at(2027, 1, 12, 9), r.next(at(2026, 12, 15, 11, 0)))
        val last = r.copy(nth = 5, nthDay = 5)
        assertEquals(at(2026, 12, 25, 9), last.next(at(2026, 12, 15, 11, 0)))
    }

    @Test fun yearlyFeb29UsesFeb28() {
        val r = RepeatRule(RUnit.YEAR, yearMonth = 2, yearDay = 29, times = listOf(540), startDay = LocalDate.of(2026, 1, 1).toEpochDay())
        assertEquals(at(2027, 2, 28, 9), r.next(at(2026, 12, 15)))
        assertEquals(at(2028, 2, 29, 9), r.next(at(2027, 3, 1)))
    }

    @Test fun hourlyWindowAndMultipleTimes() {
        val h = RepeatRule(RUnit.HOUR, every = 2, hourFrom = 9, hourTo = 21, startDay = start.toEpochDay())
        assertEquals(listOf(at(2026, 12, 15, 13), at(2026, 12, 15, 15), at(2026, 12, 15, 17)), chain(h, at(2026, 12, 15, 11, 20), 3))
        val med = RepeatRule(RUnit.DAY, times = listOf(21 * 60, 9 * 60), startDay = start.toEpochDay())
        assertEquals(listOf(at(2026, 12, 15, 21), at(2026, 12, 16, 9), at(2026, 12, 16, 21)), chain(med, at(2026, 12, 15, 11, 20), 3))
    }

    @Test fun endsAfterCountAndDate() {
        val r = RepeatRule(RUnit.DAY, times = listOf(600), end = EndMode.COUNT, endCount = 2, startDay = start.toEpochDay())
        assertEquals(2, chain(r, at(2026, 12, 15, 9), 5).size)
        val d = r.copy(end = EndMode.DATE, endDay = LocalDate.of(2026, 12, 17).toEpochDay())
        assertEquals(3, chain(d, at(2026, 12, 15, 9), 5).size)
    }

    @Test fun weekWithNoDaysHasNoNext() {
        assertNull(RepeatRule(RUnit.WEEK, days = 0, startDay = start.toEpochDay()).next(at(2026, 12, 15)))
    }

    @Test fun jsonRoundTrip() {
        val r = RepeatRule(RUnit.MONTH, every = 3, monthMode = MonthMode.NTH, nth = 5, nthDay = 4, times = listOf(60, 1200),
            end = EndMode.COUNT, endCount = 7, startDay = 20000, preset = "custom")
        assertEquals(r, RepeatRule.fromJson(r.toJson()))
    }

    @Test fun labels12Hour() {
        assertEquals("12:00 AM", fmtTime(0)); assertEquals("12:30 PM", fmtTime(750)); assertEquals("7:30 PM", fmtTime(19 * 60 + 30))
        assertEquals("Sun–Thu", RepeatRule(RUnit.WEEK, days = RepeatRule.SUN_THU, startDay = 0).shortLabel())
        assertEquals("Monthly · 2nd Tue", RepeatRule(RUnit.MONTH, monthMode = MonthMode.NTH, nth = 2, nthDay = 2, startDay = 0).shortLabel())
    }
}

class TextTest {
    @Test fun fuzzySearch() {
        assertTrue(fuzzy("car insurence", "Renew car insurance").score > 0)
        assertTrue(fuzzy("moms medcine", "Mom's medicine").score > 0)
        assertTrue(fuzzy("rent pay", "Pay rent").score > 0)
        assertEquals(0.0, fuzzy("insurance gym", "Renew car insurance").score, 0.0)
        assertTrue(fuzzy("4512", "Call Ahmed", "966501234512").score > 0)
        assertEquals(0.0, fuzzy("cat", "Call Ahmed").score, 0.0)
    }

    @Test fun phones() {
        assertEquals("+966501234567", normalizePhone("050 123 4567", "+966"))
        assertEquals("+966501234567", normalizePhone("501234567", "+966"))
        assertEquals("+919876543210", normalizePhone("+91 98765 43210", "+966"))
        assertEquals("+919876543210", normalizePhone("0091 98765 43210", "+966"))
        assertNull(normalizePhone("123", "+966"))
    }

    @Test fun template() {
        assertEquals("Hi, quick reminder: Pay rent on tomorrow at 1:00 PM.", fillTemplate(DEFAULT_TEMPLATE, null, "Pay rent", "tomorrow", "1:00 PM"))
        assertEquals("Hi Ahmed, quick reminder: X on today at 9:00 AM.", fillTemplate(DEFAULT_TEMPLATE, "Ahmed", "X", "today", "9:00 AM"))
    }

    @Test fun firstRingIsNeverInThePast() {
        val now = java.time.LocalDateTime.of(2026, 12, 28, 15, 0)
        val r = RepeatRule(unit = RUnit.DAY, times = listOf(8 * 60), startDay = now.toLocalDate().toEpochDay())
        assertEquals(now.toLocalDate().plusDays(1).atTime(8, 0), r.firstFrom(now.toLocalDate().atTime(8, 0), now))
        val evening = r.copy(times = listOf(20 * 60))
        assertEquals(now.toLocalDate().atTime(20, 0), evening.firstFrom(now.toLocalDate().atTime(20, 0), now))
    }
}
