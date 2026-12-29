package app.nudge

import app.nudge.domain.DateGroup
import app.nudge.domain.GroupKind
import app.nudge.domain.dateGroup
import app.nudge.domain.inText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GroupsTest {
    private val today = LocalDate.of(2026, 12, 28)
    private fun label(d: LocalDate, t: LocalDate = today) = dateGroup(d, t).label

    @Test fun nearGroups() {
        assertEquals(GroupKind.TODAY, dateGroup(today, today).kind)
        assertEquals(GroupKind.TOMORROW, dateGroup(today.plusDays(1), today).kind)
        assertEquals("Next 7 days", label(today.plusDays(2)))
        assertEquals("Next 7 days", label(today.plusDays(7)))
        assertEquals("January 2027", label(today.plusDays(8)))
    }

    @Test fun monthShowsYearOnlyWhenNotThisYear() {
        val june = LocalDate.of(2026, 6, 3)
        assertEquals("August", label(LocalDate.of(2026, 8, 1), june))
        assertEquals("June", label(LocalDate.of(2026, 6, 30), june))
        assertEquals("January 2027", label(LocalDate.of(2027, 1, 5), june))
    }

    @Test fun farAwayIsGroupedByYear() {
        assertEquals("December 2027", label(LocalDate.of(2027, 12, 31)))
        assertEquals(DateGroup(GroupKind.YEAR, "2028"), dateGroup(LocalDate.of(2028, 3, 15), today))
        assertEquals("Later in 2027", label(LocalDate.of(2027, 9, 1), LocalDate.of(2026, 6, 3)))
    }

    /** Same heading must never come back after another one, or the list would have duplicate keys. */
    @Test fun groupsStayTogetherInDateOrder() {
        for (t in listOf(today, LocalDate.of(2026, 1, 31), LocalDate.of(2028, 2, 29), LocalDate.of(2026, 6, 3))) {
            val runs = (0L..3700L).map { dateGroup(t.plusDays(it), t) }.fold(listOf<DateGroup>()) { a, g -> if (a.lastOrNull() == g) a else a + g }
            assertEquals(runs.size, runs.toSet().size)
            assertEquals(runs.size, runs.map { it.label }.toSet().size)
        }
    }

    @Test fun howFarAway() {
        assertEquals("In 3 days", inText(today.plusDays(3), today))
        assertEquals("In 13 days", inText(today.plusDays(13), today))
        assertEquals("In 2 weeks", inText(LocalDate.of(2027, 1, 12), today))
        assertEquals("In 4 weeks", inText(LocalDate.of(2027, 1, 22), today))
        assertEquals("In 8 weeks", inText(today.plusDays(56), today))
        assertEquals("In 2 months", inText(LocalDate.of(2027, 3, 9), today))
        assertEquals("In 6 months", inText(LocalDate.of(2027, 6, 20), today))
        assertEquals("In 1 year", inText(LocalDate.of(2027, 12, 28), today))
        assertEquals("In 1 year 2 months", inText(LocalDate.of(2028, 3, 15), today))
        assertEquals("In 3 years 6 months", inText(LocalDate.of(2030, 7, 3), today))
    }

    @Test fun howFarAwayNeverGoesBackwards() {
        fun size(s: String): Int {
            val n = Regex("\\d+").findAll(s).map { it.value.toInt() }.toList()
            return when { "year" in s -> 100_000 + n[0] * 12 + (n.getOrNull(1) ?: 0); "month" in s -> 10_000 + n[0]; "week" in s -> 1_000 + n[0]; else -> n[0] }
        }
        for (t in listOf(today, LocalDate.of(2026, 1, 31), LocalDate.of(2028, 2, 29)))
            (2L..3700L).map { size(inText(t.plusDays(it), t)) }.zipWithNext { a, b -> assertTrue(b >= a) }
    }
}
