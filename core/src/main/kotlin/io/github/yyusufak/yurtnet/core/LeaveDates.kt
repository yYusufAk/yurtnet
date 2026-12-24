package io.github.yyusufak.yurtnet.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** First day of a leave and the day the student is back in the dorm (GSB counts [end] as the return day). */
data class LeaveRange(val start: LocalDate, val end: LocalDate) {
    /** Nights spent away from the dorm. */
    val nights: Int get() = ChronoUnit.DAYS.between(start, end).toInt()

    /** Calendar days, first and last included. */
    val days: Int get() = nights + 1

    operator fun contains(day: LocalDate): Boolean = day in start..end

    fun overlaps(other: LeaveRange): Boolean = start <= other.end && other.start <= end
}

/** Two taps on a calendar: the first day, then the return day. */
data class LeavePick(val start: LocalDate? = null, val end: LocalDate? = null) {
    val range: LeaveRange? get() = if (start != null && end != null) LeaveRange(start, end) else null

    /** A later day finishes the pick; an earlier one, or any tap on a finished pick, starts a new one. */
    fun tap(day: LocalDate): LeavePick = when {
        start != null && end == null && day > start -> LeavePick(start, day)
        else -> LeavePick(day)
    }
}

/** How a leave's dates are chosen. */
enum class LeaveMode { WEEKEND, DAYS, DATES }

object LeaveDates {
    /** One day would mean leaving and coming back on the same day, so there is no night to ask leave for. */
    const val MIN_DAYS = 2
    const val MAX_DAYS = 60

    /** Friday to Sunday of this week; the rest of it on a Saturday; on a Sunday next week's. */
    fun weekend(today: LocalDate): LeaveRange {
        val sunday = today.plusDays((DayOfWeek.SUNDAY.value - today.dayOfWeek.value).toLong())
        if (today == sunday) return LeaveRange(today.plusDays(5), today.plusDays(7))
        return LeaveRange(maxOf(today, sunday.minusDays(2)), sunday)
    }

    /** [days] calendar days with today as the first: 2 days are today and tomorrow. */
    fun fromToday(today: LocalDate, days: Int): LeaveRange =
        LeaveRange(today, today.plusDays(days.coerceIn(MIN_DAYS, MAX_DAYS) - 1L))
}
