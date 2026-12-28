package app.nudge.domain

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Quick-pick chips under Date/Time in the editor. Stored in settings as codes:
 *  mN = in N min · hN = in N hours · dN = N days ahead, same time · we = next weekend day ·
 *  M1 = next month · tHH = today at HH:00 (tomorrow if passed).
 */
object Quick {
    const val DEFAULT = "h1,d0,d1,we,d7"
    /** Presets offered in Settings, in display order. */
    val PRESETS = listOf("m30", "h1", "h3", "t9", "t21", "d0", "d1", "d2", "we", "d7", "M1")

    fun parse(s: String): List<String> = s.split(',').map { it.trim() }.filter(::valid).distinct()
    fun join(l: List<String>) = l.joinToString(",")

    fun valid(c: String): Boolean = when {
        c == "we" -> true
        c.length < 2 -> false
        else -> c.drop(1).toIntOrNull()?.let { n ->
            when (c[0]) { 'm' -> n in 1..720; 'h' -> n in 1..72; 'd' -> n in 0..365; 'M' -> n in 1..12; 't' -> n in 0..23; else -> false }
        } ?: false
    }

    fun label(c: String): String {
        if (c == "we") return "Weekend"
        val n = c.drop(1).toInt()
        return when (c[0]) {
            'm' -> "In $n min"
            'h' -> if (n == 1) "In 1 hour" else "In $n hours"
            'd' -> when (n) { 0 -> "Today"; 1 -> "Tomorrow"; 7 -> "Next week"; else -> "In $n days" }
            'M' -> if (n == 1) "Next month" else "In $n months"
            't' -> when (n) { in 17..23 -> "Tonight ${fmtTimeShort(n * 60)}"; in 5..11 -> "Morning ${fmtTimeShort(n * 60)}"; else -> "At ${fmtTimeShort(n * 60)}" }
            else -> c
        }
    }

    /** Only date chips keep the chosen time; they light up when the date matches. */
    fun isDateOnly(c: String) = c == "we" || c[0] == 'd' || c[0] == 'M'

    /** Target for a chip. [at] = currently chosen date-time. Never returns a time in the past. */
    fun resolve(c: String, at: LocalDateTime, weekendMask: Int, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        val today = now.toLocalDate()
        fun onDay(d: LocalDate) = at.with(d).let { if (it.isAfter(now)) it else now.plusHours(1) }
        if (c == "we") return (1..7).map { today.plusDays(it.toLong()) }.firstOrNull { weekendMask and (1 shl it.sunIdx()) != 0 }?.let(::onDay)
        val n = c.drop(1).toIntOrNull() ?: return null
        return when (c[0]) {
            'm' -> now.plusMinutes(n.toLong())
            'h' -> now.plusHours(n.toLong())
            'd' -> onDay(today.plusDays(n.toLong()))
            'M' -> onDay(today.plusMonths(n.toLong()))
            't' -> today.atTime(n, 0).let { if (it.isAfter(now)) it else it.plusDays(1) }
            else -> null
        }
    }
}
