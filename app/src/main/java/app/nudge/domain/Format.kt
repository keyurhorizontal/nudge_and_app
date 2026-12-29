package app.nudge.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** 12-hour clock only (product rule). */
fun fmtTime(min: Int): String {
    val h = (min / 60) % 24
    val m = min % 60
    return "${if (h % 12 == 0) 12 else h % 12}:${m.toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

fun fmtTimeShort(min: Int): String {
    val h = (min / 60) % 24
    val m = min % 60
    val hh = if (h % 12 == 0) 12 else h % 12
    return (if (m == 0) "$hh" else "$hh:${m.toString().padStart(2, '0')}") + if (h < 12) " AM" else " PM"
}

fun fmtTime(t: LocalDateTime) = fmtTime(t.hour * 60 + t.minute)

val DAY_SHORT = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
val DAY_2 = listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")

fun monthShort(m: Int): String = java.time.Month.of(m).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

fun fmtDate(d: LocalDate): String = "${DAY_SHORT[d.sunIdx()]} ${d.dayOfMonth} ${monthShort(d.monthValue)}" +
    if (d.year != LocalDate.now().year) " ${d.year}" else ""

/** Always with the year: "Mon 28 Dec 2026". */
fun fullDate(d: LocalDate): String = "${DAY_SHORT[d.sunIdx()]} ${d.dayOfMonth} ${monthShort(d.monthValue)} ${d.year}"

/** "Today" / "Tomorrow" / "Yesterday" / "Tue 22 Dec". */
fun relDay(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (d.toEpochDay() - today.toEpochDay()) {
    0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; else -> fmtDate(d)
}

fun relDayLower(d: LocalDate, today: LocalDate = LocalDate.now()): String =
    relDay(d, today).let { if (it == "Today" || it == "Tomorrow" || it == "Yesterday") it.lowercase() else it }

fun whenLabel(t: LocalDateTime, today: LocalDate = LocalDate.now()) = "${relDay(t.toLocalDate(), today)} ${fmtTime(t)}"

fun ordinal(n: Int) = n.toString() + when {
    n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th"
}

private fun dayList(mask: Int) = (0..6).filter { mask and (1 shl it) != 0 }.joinToString(", ") { DAY_SHORT[it] }

/** Short label for list rows and chips, e.g. "Sun–Thu", "Monthly · 15th", "Every 2 weeks · Tue, Thu". */
fun RepeatRule.shortLabel(workMask: Int = RepeatRule.SUN_THU, weekendMask: Int = RepeatRule.FRI_SAT): String {
    val n = every
    val base = when (unit) {
        RUnit.HOUR -> "Every ${if (n > 1) "$n hours" else "hour"} · ${fmtTimeShort(hourFrom * 60)}–${fmtTimeShort(hourTo * 60)}"
        RUnit.DAY -> if (n == 1) "Daily" else "Every $n days"
        RUnit.WEEK -> when {
            n == 1 && days == 0b1111111 -> "Daily"
            n == 1 && days == workMask -> maskName(workMask)
            n == 1 && days == weekendMask -> maskName(weekendMask)
            n == 1 && Integer.bitCount(days) == 1 -> "Weekly · ${dayList(days)}"
            n == 1 -> dayList(days)
            else -> "Every $n weeks · ${dayList(days)}"
        }
        RUnit.MONTH -> (if (n == 1) "Monthly" else "Every $n months") + " · " + when (monthMode) {
            MonthMode.DATE -> ordinal(monthDay)
            MonthMode.LAST -> "last day"
            MonthMode.NTH -> (if (nth >= 5) "last" else ordinal(nth)) + " " + DAY_SHORT[nthDay]
        }
        RUnit.YEAR -> (if (n == 1) "Yearly" else "Every $n years") + " · $yearDay ${monthShort(yearMonth)}"
    }
    val extraTimes = if (unit != RUnit.HOUR && times.size > 1) " · " + timesOn().joinToString(", ") { fmtTimeShort(it) } else ""
    val ends = when (end) {
        EndMode.NEVER -> ""
        EndMode.DATE -> " · until ${fmtDate(LocalDate.ofEpochDay(endDay))}"
        EndMode.COUNT -> " · $endCount times"
    }
    return base + extraTimes + ends
}

/** "Sun–Thu" for a consecutive run, otherwise a list. */
fun maskName(mask: Int): String {
    val on = (0..6).filter { mask and (1 shl it) != 0 }
    if (on.size >= 2 && on.last() - on.first() == on.size - 1) return "${DAY_SHORT[on.first()]}–${DAY_SHORT[on.last()]}"
    return on.joinToString(", ") { DAY_SHORT[it] }
}

/** Full sentence for the custom-repeat preview. */
fun RepeatRule.sentence(): String {
    val n = every
    val unitWord = when (unit) { RUnit.HOUR -> "hour"; RUnit.DAY -> "day"; RUnit.WEEK -> "week"; RUnit.MONTH -> "month"; RUnit.YEAR -> "year" }
    val every = "Every " + (if (n > 1) "$n ${unitWord}s" else unitWord)
    val on = when (unit) {
        RUnit.WEEK -> " on " + dayList(days).ifEmpty { "no days" }
        RUnit.MONTH -> when (monthMode) {
            MonthMode.DATE -> " on the ${ordinal(monthDay)}"
            MonthMode.LAST -> " on the last day"
            MonthMode.NTH -> " on the ${if (nth >= 5) "last" else ordinal(nth)} ${DAY_SHORT[nthDay]}"
        }
        RUnit.YEAR -> " on $yearDay ${monthShort(yearMonth)}"
        else -> ""
    }
    val at = if (unit == RUnit.HOUR) ", ${fmtTime(hourFrom * 60)} to ${fmtTime(hourTo * 60)}"
    else " at " + timesOn().joinToString(", ") { fmtTime(it) }
    val ends = when (end) {
        EndMode.NEVER -> ""
        EndMode.DATE -> ", until ${fmtDate(LocalDate.ofEpochDay(endDay))}"
        EndMode.COUNT -> ", $endCount times"
    }
    return every + on + at + ends
}

/** New reminder default: current time rounded up to the next 5 minutes (9:41 → 9:45), always in the future. */
fun defaultTime(n: java.time.LocalDateTime = java.time.LocalDateTime.now()): java.time.LocalDateTime {
    val t = n.withSecond(0).withNano(0)
    return t.plusMinutes((5 - t.minute % 5).toLong())
}
