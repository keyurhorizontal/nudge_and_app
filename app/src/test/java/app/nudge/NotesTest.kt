package app.nudge

import app.nudge.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class NotesTest {
    private val today = LocalDate.of(2026, 12, 29)
    private fun g(y: Int, m: Int, d: Int) = noteGroup(LocalDate.of(y, m, d), today).label
    private fun found(q: String, title: String, body: String = "", day: LocalDate = LocalDate.of(2026, 12, 28)) =
        NoteWords(title, body, day).match(q, today).score > 0

    @Test fun headings() {
        assertEquals("Today", g(2026, 12, 29)); assertEquals("Yesterday", g(2026, 12, 28))
        assertEquals("Earlier in December", g(2026, 12, 27)); assertEquals("November 2026", g(2026, 11, 30))
        assertEquals("December 2025", g(2025, 12, 1)); assertEquals("Earlier in 2025", g(2025, 11, 30))
        assertEquals("2024", g(2024, 12, 31)); assertEquals("Coming up", g(2026, 12, 30))
        assertEquals("Yesterday", noteGroup(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1)).label)
    }

    /** Sorted notes never return to a heading that has already ended, whatever today is. */
    @Test fun headingsNeverSplit() {
        for (t in listOf(today, LocalDate.of(2027, 1, 1), LocalDate.of(2028, 2, 29))) {
            val labels = (0L..1200).map { noteGroup(t.minusDays(it), t).label }
            val runs = labels.filterIndexed { i, l -> i == 0 || labels[i - 1] != l }
            assertEquals(runs.distinct(), runs)
        }
    }

    @Test fun howLongAgo() {
        assertEquals("Yesterday", agoText(LocalDate.of(2026, 12, 28), today))
        assertEquals("10 days ago", agoText(LocalDate.of(2026, 12, 19), today))
        assertEquals("7 months ago", agoText(LocalDate.of(2026, 5, 16), today))
        assertEquals("Thu 14 Aug 2025", agoText(LocalDate.of(2025, 8, 14), today))
        assertEquals("3 days ago", agoText(LocalDate.of(2026, 12, 30), LocalDate.of(2027, 1, 2)))
    }

    @Test fun findsByTitleDetailsAndTypos() {
        assertTrue(found("ac", "AC repaired")); assertTrue(found("repaird", "AC repaired"))
        assertTrue(found("imran", "AC repaired", "Technician Imran came")); assertTrue(found("ac imran", "AC repaired", "Technician Imran came"))
        assertFalse(found("ac plumber", "AC repaired", "Technician Imran came"))
    }

    @Test fun findsByDate() {
        for (q in listOf("28 dec", "dec 28", "28 December 2026", "december", "28/12", "28-12-2026", "28/12/26", "yesterday", "monday", "1 day ago", "28th dec", "repaired dec", "2026"))
            assertTrue(q, found(q, "AC repaired"))
        for (q in listOf("27 dec", "28 nov", "28/11", "28/12/2025", "today", "tuesday", "2 days ago", "8 dec", "2025"))
            assertFalse(q, found(q, "AC repaired"))
        assertTrue(found("today", "x", day = today)); assertTrue(found("1st jan", "x", day = LocalDate.of(2026, 1, 1)))
    }

    @Test fun emptyTitleUsesTheDetails() {
        assertEquals("a" to "b", noteText(" a ", " b ")); assertEquals("one" to "", noteText("", "one"))
        assertEquals("one" to "two\nthree", noteText(" ", "one\ntwo\nthree"))
        val long = "word ".repeat(60).trim()
        assertEquals(long, noteText("", long).second)
        assertEquals("" to "", noteText(" ", "\n"))
    }

    @Test fun longTitleIsKeptWhole() {
        val long = "word ".repeat(300).trim()
        val (t, b) = noteText(long, "more")
        assertTrue(t.length <= 81); assertEquals(long + "\nmore", b); assertEquals(long, noteText(long, "").second)
    }

    @Test fun numbersThatLookLikeDatesAlsoSearchTheText() {
        assertTrue(found("12.50", "Taxi", "Paid 12.50 to driver")); assertTrue(found("24/7", "Shop open 24/7"))
        assertFalse(found("12.50", "Taxi", "Paid 50 on 12th"))
    }

    @Test fun snippetShowsTheMatch() {
        val body = "filler text ".repeat(20) + "warranty until March"
        assertTrue(snippet(body, setOf("warranty")).indexOf("warranty") in 1..45)
        assertEquals("a b", snippet("a\n b", emptySet()))
    }
}
