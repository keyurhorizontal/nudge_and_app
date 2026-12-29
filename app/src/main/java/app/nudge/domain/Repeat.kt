package app.nudge.domain

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class RUnit { HOUR, DAY, WEEK, MONTH, YEAR }
enum class MonthMode { DATE, NTH, LAST }
enum class EndMode { NEVER, DATE, COUNT }

/** Day index used everywhere: 0 = Sunday … 6 = Saturday (Saudi week starts on Sunday). */
fun LocalDate.sunIdx(): Int = dayOfWeek.value % 7

/**
 * One repeat rule. `startDay` anchors "every N" maths, so "every 2 weeks" keeps its rhythm.
 * Day/date values that don't exist in a month (31st, 29 Feb) fall back to that month's last day.
 */
data class RepeatRule(
    val unit: RUnit,
    val every: Int = 1,
    val days: Int = 0,
    val monthMode: MonthMode = MonthMode.DATE,
    val monthDay: Int = 1,
    val nth: Int = 1,
    val nthDay: Int = 0,
    val yearMonth: Int = 1,
    val yearDay: Int = 1,
    val times: List<Int> = listOf(9 * 60),
    val hourFrom: Int = 9,
    val hourTo: Int = 21,
    val end: EndMode = EndMode.NEVER,
    val endDay: Long = 0,
    val endCount: Int = 10,
    val startDay: Long,
    val preset: String = "custom",
) {
    fun hasDay(i: Int) = days and (1 shl i) != 0

    fun matches(d: LocalDate): Boolean {
        val start = LocalDate.ofEpochDay(startDay)
        val dd = d.toEpochDay() - startDay
        if (dd < 0) return false
        val n = every.coerceAtLeast(1)
        return when (unit) {
            RUnit.HOUR -> true
            RUnit.DAY -> dd % n == 0L
            RUnit.WEEK -> Math.floorDiv(dd + start.sunIdx(), 7L) % n == 0L && hasDay(d.sunIdx())
            RUnit.MONTH -> {
                val md = (d.year - start.year) * 12 + (d.monthValue - start.monthValue)
                if (md < 0 || md % n != 0) false else {
                    val last = d.lengthOfMonth()
                    when (monthMode) {
                        MonthMode.DATE -> d.dayOfMonth == minOf(monthDay, last)
                        MonthMode.LAST -> d.dayOfMonth == last
                        MonthMode.NTH -> d.sunIdx() == nthDay &&
                            (if (nth >= 5) d.dayOfMonth + 7 > last else (d.dayOfMonth - 1) / 7 + 1 == nth)
                    }
                }
            }
            RUnit.YEAR -> (d.year - start.year) % n == 0 && d.monthValue == yearMonth &&
                d.dayOfMonth == minOf(yearDay, d.lengthOfMonth())
        }
    }

    fun timesOn(): List<Int> =
        if (unit == RUnit.HOUR) (hourFrom..hourTo step every.coerceAtLeast(1)).map { it * 60 }
        else times.distinct().sorted()

    /** Next occurrence strictly after [after]; null when the rule has ended. [fired] = occurrences already used. */
    fun next(after: LocalDateTime, fired: Int = 0): LocalDateTime? {
        if (end == EndMode.COUNT && fired >= endCount) return null
        var d = maxOf(after.toLocalDate(), LocalDate.ofEpochDay(startDay))
        val ts = timesOn()
        if (ts.isEmpty() || (unit == RUnit.WEEK && days == 0)) return null
        repeat(4000) {
            if (end == EndMode.DATE && d.toEpochDay() > endDay) return null
            if (matches(d)) for (t in ts) {
                val dt = d.atTime(LocalTime.of(t / 60, t % 60))
                if (dt.isAfter(after)) return dt
            }
            d = d.plusDays(1)
        }
        return null
    }

    /** First time to ring for a series set to start at [at]: never in the past, or it would not ring at all. */
    fun firstFrom(at: LocalDateTime, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? = next(maxOf(at.minusSeconds(1), now))

    fun toJson(): String = JSONObject().apply {
        put("u", unit.name); put("e", every); put("d", days); put("mm", monthMode.name); put("md", monthDay)
        put("n", nth); put("nd", nthDay); put("ym", yearMonth); put("yd", yearDay)
        put("t", JSONArray(times)); put("hf", hourFrom); put("ht", hourTo)
        put("end", end.name); put("ed", endDay); put("ec", endCount); put("s", startDay); put("p", preset)
    }.toString()

    companion object {
        fun fromJson(s: String?): RepeatRule? = runCatching {
            if (s.isNullOrBlank()) return null
            val o = JSONObject(s)
            val t = o.getJSONArray("t")
            RepeatRule(
                unit = RUnit.valueOf(o.getString("u")), every = o.optInt("e", 1), days = o.optInt("d"),
                monthMode = MonthMode.valueOf(o.optString("mm", "DATE")), monthDay = o.optInt("md", 1),
                nth = o.optInt("n", 1), nthDay = o.optInt("nd"), yearMonth = o.optInt("ym", 1), yearDay = o.optInt("yd", 1),
                times = (0 until t.length()).map { t.getInt(it) }, hourFrom = o.optInt("hf", 9), hourTo = o.optInt("ht", 21),
                end = EndMode.valueOf(o.optString("end", "NEVER")), endDay = o.optLong("ed"), endCount = o.optInt("ec", 10),
                startDay = o.getLong("s"), preset = o.optString("p", "custom"),
            )
        }.getOrNull()

        const val SUN_THU = 0b0011111
        const val FRI_SAT = 0b1100000

        fun daily(at: LocalDateTime) = RepeatRule(RUnit.DAY, times = listOf(at.toLocalTime().mins()), startDay = at.toLocalDate().toEpochDay(), preset = "daily")
        fun weekDays(at: LocalDateTime, mask: Int, preset: String) =
            RepeatRule(RUnit.WEEK, days = mask, times = listOf(at.toLocalTime().mins()), startDay = at.toLocalDate().toEpochDay(), preset = preset)
        fun weekly(at: LocalDateTime) = weekDays(at, 1 shl at.toLocalDate().sunIdx(), "weekly")
        fun monthly(at: LocalDateTime) = RepeatRule(RUnit.MONTH, monthDay = at.dayOfMonth, times = listOf(at.toLocalTime().mins()),
            startDay = at.toLocalDate().withDayOfMonth(1).toEpochDay(), preset = "monthly")
        fun yearly(at: LocalDateTime) = RepeatRule(RUnit.YEAR, yearMonth = at.monthValue, yearDay = at.dayOfMonth,
            times = listOf(at.toLocalTime().mins()), startDay = at.toLocalDate().withDayOfYear(1).toEpochDay(), preset = "yearly")
    }
}

fun LocalTime.mins() = hour * 60 + minute

/** Re-time a preset rule when the user changes the reminder's date or time. Custom rules keep their own times. */
fun RepeatRule.retimed(at: LocalDateTime, workMask: Int, weekendMask: Int): RepeatRule = when (preset) {
    "daily" -> RepeatRule.daily(at)
    "work" -> RepeatRule.weekDays(at, workMask, "work")
    "weekend" -> RepeatRule.weekDays(at, weekendMask, "weekend")
    "weekly" -> RepeatRule.weekly(at)
    "monthly" -> RepeatRule.monthly(at)
    "yearly" -> RepeatRule.yearly(at)
    else -> this
}
