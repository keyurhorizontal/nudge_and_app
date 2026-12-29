package app.nudge.domain

import java.time.LocalDate
import java.time.Period
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

enum class GroupKind { TODAY, TOMORROW, WEEK, MONTH, YEAR }

/** One heading on the home list. Groups made from date-sorted reminders come out in date order. */
data class DateGroup(val kind: GroupKind, val label: String)

/**
 * Today, Tomorrow, the next 7 days, then one group per month for about a year, then one per year.
 * The month a year from now is kept whole, so a month is never split between two headings.
 */
fun dateGroup(d: LocalDate, today: LocalDate): DateGroup {
    val days = d.toEpochDay() - today.toEpochDay()
    val lastMonth = YearMonth.from(today).plusMonths(12)
    return when {
        days <= 0 -> DateGroup(GroupKind.TODAY, "Today")
        days == 1L -> DateGroup(GroupKind.TOMORROW, "Tomorrow")
        days <= 7 -> DateGroup(GroupKind.WEEK, "Next 7 days")
        YearMonth.from(d) <= lastMonth -> DateGroup(GroupKind.MONTH,
            d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + if (d.year != today.year) " ${d.year}" else "")
        d.year == lastMonth.year -> DateGroup(GroupKind.YEAR, "Later in ${d.year}")
        else -> DateGroup(GroupKind.YEAR, "${d.year}")
    }
}

/** "In 3 days" / "In 4 weeks" / "In 6 months" / "In 1 year 2 months". */
fun inText(d: LocalDate, today: LocalDate): String {
    val days = d.toEpochDay() - today.toEpochDay()
    if (days <= 0) return "Today"
    if (days == 1L) return "Tomorrow"
    if (days < 14) return "In $days days"
    if (days <= 56) return "In ${(days / 7.0).roundToInt()} weeks"
    val p = Period.between(today, d)
    val whole = p.toTotalMonths().toInt()
    val months = if (whole < 12 && p.days >= 15) whole + 1 else whole
    if (months < 12) return "In ${months.coerceAtLeast(2)} months"
    val y = months / 12
    val m = months % 12
    return "In $y ${if (y == 1) "year" else "years"}" + if (m == 0) "" else " $m ${if (m == 1) "month" else "months"}"
}
