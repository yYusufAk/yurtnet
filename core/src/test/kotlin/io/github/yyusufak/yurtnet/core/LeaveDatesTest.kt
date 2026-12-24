package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaveDatesTest {
    private fun d(day: Int) = LocalDate.of(2026, 12, day) // 24 December 2026 is a Thursday

    private fun range(from: Int, to: Int) = LeaveRange(d(from), d(to))

    @Test fun weekendIsTheComingFridayToSunday() {
        for (day in 21..25) assertEquals(range(25, 27), LeaveDates.weekend(d(day)))
    }

    @Test fun weekendOnSaturdayIsWhatIsLeftOfIt() = assertEquals(range(26, 27), LeaveDates.weekend(d(26)))

    @Test fun weekendOnSundayIsNextWeeks() =
        assertEquals(LeaveRange(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 3)), LeaveDates.weekend(d(27)))

    @Test fun twoDaysAreTodayAndTomorrow() {
        val r = LeaveDates.fromToday(d(24), 2)
        assertEquals(range(24, 25), r)
        assertEquals(1, r.nights)
        assertEquals(2, r.days)
    }

    @Test fun dayCountStaysInItsLimits() {
        assertEquals(2, LeaveDates.fromToday(d(24), 0).days)
        assertEquals(60, LeaveDates.fromToday(d(24), 99).days)
    }

    @Test fun calendarTaps() {
        val first = LeavePick().tap(d(24))
        assertEquals(LeavePick(d(24)), first)
        assertEquals(null, first.range)
        assertEquals(LeavePick(d(24)), first.tap(d(24)))
        assertEquals(LeavePick(d(22)), first.tap(d(22)))
        val both = first.tap(d(26))
        assertEquals(range(24, 26), both.range)
        assertEquals(LeavePick(d(30)), both.tap(d(30)))
    }

    @Test fun overlapCountsSharedDays() {
        assertTrue(range(20, 24).overlaps(range(24, 26)))
        assertFalse(range(20, 23).overlaps(range(24, 26)))
    }
}
