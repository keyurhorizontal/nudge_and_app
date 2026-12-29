package app.nudge.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

/* ---------- Notes: something that happened on a date. Never rings. ---------- */

private fun LocalDate.monthName() = month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)

/**
 * Heading on the Notes list: Today, Yesterday, the rest of this month, one per month for a year back, then one per year.
 * Mirrors [dateGroup]. A day after today only happens if the phone's date was moved back.
 */
fun noteGroup(d: LocalDate, today: LocalDate): DateGroup {
    val days = today.toEpochDay() - d.toEpochDay()
    val firstMonth = YearMonth.from(today).minusMonths(12)
    return when {
        days < 0 -> DateGroup(GroupKind.MONTH, "Coming up")
        days == 0L -> DateGroup(GroupKind.TODAY, "Today")
        days == 1L -> DateGroup(GroupKind.WEEK, "Yesterday")
        YearMonth.from(d) == YearMonth.from(today) -> DateGroup(GroupKind.MONTH, "Earlier in ${d.monthName()}")
        YearMonth.from(d) >= firstMonth -> DateGroup(GroupKind.MONTH, "${d.monthName()} ${d.year}")
        d.year == firstMonth.year -> DateGroup(GroupKind.YEAR, "Earlier in ${d.year}")
        else -> DateGroup(GroupKind.YEAR, "${d.year}")
    }
}

/** "Yesterday" / "3 days ago" / "7 months ago"; the full date once the year differs. */
fun agoText(d: LocalDate, today: LocalDate): String {
    val days = today.toEpochDay() - d.toEpochDay()
    return when {
        days in 0L..1L -> relDay(d, today)
        days < 0 || d.year != today.year && days > 60 -> fullDate(d)
        else -> inText(today, d).removePrefix("In ") + " ago"
    }
}

/**
 * What to store. An empty title takes the first line of the details; a very long one is shortened and kept whole in the details.
 * Nothing typed is dropped.
 */
fun noteText(title: String, body: String): Pair<String, String> {
    val t = title.trim(); val b = body.trim()
    if (t.length > 200) return t.take(80).trimEnd() + "…" to if (b.isEmpty()) t else "$t\n$b"
    if (t.isNotEmpty() || b.isEmpty()) return t to b
    val first = b.lineSequence().first().trim()
    return if (first.length <= 100) first to b.substringAfter('\n', "").trim() else first.take(80).trimEnd() + "…" to b
}

/** A note's words, split once so typing in search stays quick. */
class NoteWords(title: String, body: String, private val day: LocalDate) {
    private val text = norm("$title\n$body")
    private val title = words(title)
    private val body = words(body).distinct()
    private val month = norm(day.monthName())
    private val weekday = norm(day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH))

    private fun dateScore(t: String, today: LocalDate): Double = when {
        t.all(Char::isDigit) -> if (t == "${day.dayOfMonth}" || t == "0${day.dayOfMonth}" || t == "${day.year}") 1.9 else 0.0
        t.length < 3 -> 0.0
        month.startsWith(t) || weekday.startsWith(t) || month == "september" && t == "sept" -> 1.8
        t == "today" && day == today || t == "yesterday" && day == today.minusDays(1) -> 1.8
        t.length > 3 && t.dropLast(2).all(Char::isDigit) || t.length == 3 && t[0].isDigit() -> if (t == ordinal(day.dayOfMonth)) 1.9 else 0.0
        else -> 0.0
    }

    /** Every query word must be in the title (typos allowed), the details or the date. "28 dec", "28/12/2026" and "2 days ago" work too. */
    fun match(query: String, today: LocalDate): Match {
        dateQuery(query, today)?.let {
            // "12.50" or "24/7" may just as well be in the text.
            return if (it(day)) Match(3.0, emptySet()) else if (norm(query).trim() in text) Match(1.0, words(query).toSet()) else Match(0.0, emptySet())
        }
        val toks = words(query)
        if (toks.isEmpty()) return Match(1.0, emptySet())
        val hits = mutableSetOf<String>()
        var total = 0.0
        for (t in toks) {
            var best = dateScore(t, today)
            for (w in title) { val v = tokenScore(t, w); if (v > 0) hits += w; if (v > best) best = v }
            for (w in body) {
                val v = if (w == t) 1.8 else if (w.startsWith(t)) 1.5 else if (t.length >= 3 && w.contains(t)) .9 else 0.0
                if (v > 0) hits += w
                if (v > best) best = v
            }
            if (best == 0.0) return Match(0.0, emptySet())
            total += best
        }
        return Match(total, hits)
    }
}

/** A query that is only a date in numbers ("28/12", "28-12-2026") or "N days ago". */
private fun dateQuery(q: String, today: LocalDate): ((LocalDate) -> Boolean)? {
    val s = q.trim().lowercase()
    Regex("(\\d{1,4}) days? ago").matchEntire(s)?.let { m -> val d = today.minusDays(m.groupValues[1].toLong()); return { it == d } }
    val m = Regex("(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{4}|\\d{2}))?").matchEntire(s) ?: return null
    val (d, mo, y) = m.destructured
    val year = y.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
    return { it.dayOfMonth == d.toInt() && it.monthValue == mo.toInt() && (year == null || it.year == year) }
}

/** One-line preview of the details, starting near the first matched word so the match is visible. */
fun snippet(body: String, hits: Set<String>): String {
    val flat = body.replace(Regex("\\s+"), " ").trim()
    if (hits.isEmpty()) return flat
    val at = Regex("\\S+").findAll(flat).firstOrNull { m -> words(m.value).any { it in hits } }?.range?.first ?: return flat
    if (at < 60) return flat
    val from = flat.indexOf(' ', at - 30) + 1
    return "…" + flat.substring(from.coerceIn(0, at))
}
