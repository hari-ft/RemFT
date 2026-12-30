package com.ftapps.remft.domain.quickadd

import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.MonthDay

class QuickRangeTest {
    private val now = LocalDateTime.of(2026, 12, 30, 12, 27)
    private val winter = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10))

    private fun parse(text: String, at: LocalDateTime = now, monthFirst: Boolean = false) =
        QuickAdd.parse(text, QuickParseOptions(now = at, monthFirstSlash = monthFirst))

    private fun assertWinter(text: String, title: String = "Water plants") {
        val parsed = parse(text)
        assertEquals(text, winter, parsed.repeat?.season)
        assertEquals(text, QuickRepeatFreq.Daily, parsed.repeat?.freq)
        assertEquals(text, title, parsed.title)
        assertEquals(text, LocalDateTime.of(2026, 12, 31, 11, 0), parsed.dueAt)
        assertEquals(text, 1, parsed.chips.size)
    }

    @Test
    fun `every way of saying it`() {
        listOf(
            "Water plants every day 11am from 15 dec to 10 jan",
            "Water plants everyday from December 15 to Jan 10 in every year 11.00 am",
            "Water plants every day at 11am between 15 dec and 10 jan",
            "Water plants daily 15th december till 10th january 11am",
            "Water plants daily 11am 15 dec - 10 jan",
            "Water plants from 15/12 to 10/01 every day 11am",
            "Water plants from 15 dec to 10 jan every year every day 11 a.m.",
            "from 15 dec to 10 jan Water plants every day 11am",
        ).forEach(::assertWinter)
    }

    @Test
    fun `it becomes the same rule the Repeat screen saves`() {
        val rule = RepeatRule.fromJson(parse("Water plants every day 11am from 15 dec to 10 jan").repeat!!.toJson())
        assertEquals(RepeatRule(RepeatFreq.Daily, season = winter), rule)
    }

    @Test
    fun `month first dates follow the date format setting`() {
        assertEquals(winter, parse("Plants daily from 12/15 to 01/10", monthFirst = true).repeat?.season)
        assertEquals(RepeatSeason(MonthDay.of(3, 4), MonthDay.of(5, 6)), parse("Plants daily from 03/04 to 05/06", monthFirst = true).repeat?.season)
    }

    @Test
    fun `weekdays inside a date range`() {
        val parsed = parse("Practice every monday and friday 6pm from 1 june to 31 august")
        assertEquals(RepeatSeason(MonthDay.of(6, 1), MonthDay.of(8, 31)), parsed.repeat?.season)
        assertEquals(LocalDateTime.of(2027, 6, 4, 18, 0), parsed.dueAt)
        assertEquals("Practice", parsed.title)
    }

    @Test
    fun `dates with a year are a one-time range`() {
        val parsed = parse("Medicine every day 8pm from 5 jan 2027 to 12 jan 2027")
        assertNull(parsed.repeat?.season)
        assertEquals(QuickRepeatEnd.Until("2027-01-12"), parsed.repeat?.end)
        assertEquals(LocalDateTime.of(2027, 1, 5, 20, 0), parsed.dueAt)
        val oneYear = parse("Medicine every day 8pm from 28 dec to 3 jan 2027")
        assertEquals(QuickRepeatEnd.Until("2027-01-03"), oneYear.repeat?.end)
        assertEquals(LocalDateTime.of(2026, 12, 30, 20, 0), oneYear.dueAt)
    }

    @Test
    fun `29 February is accepted in any year`() {
        assertEquals(RepeatSeason(MonthDay.of(2, 20), MonthDay.of(2, 29)), parse("Plants daily from 20 feb to 29 feb").repeat?.season)
    }

    @Test
    fun `without a daily or weekly repeat nothing changes`() {
        val trip = parse("Trip from 15 jan to 20 jan")
        assertNull(trip.repeat)
        assertEquals(LocalDateTime.of(2027, 1, 15, 0, 0).toLocalDate(), trip.dueAt?.toLocalDate())
        val monthly = parse("Rent every month from 15 jan to 20 mar")
        assertNull(monthly.repeat?.season)
        assertEquals(QuickRepeatFreq.Monthly, monthly.repeat?.freq)
    }

    @Test
    fun `an impossible or finished range is left as text`() {
        assertNull(parse("Plants daily from 31 feb to 10 mar").repeat?.season)
        assertNull(parse("Plants daily from 1 jan 2020 to 5 jan 2020").repeat?.end.let { it as? QuickRepeatEnd.Until })
    }

    @Test
    fun `keeping the chip as text brings all its words back`() {
        val text = "Water plants every day 11am from 15 dec to 10 jan"
        val options = QuickParseOptions(now = now)
        val kept = QuickAdd.ignoring(text, options, QuickAdd.parse(text, options).chips.single())
        assertNull(kept.repeat)
        assertEquals(text, kept.title)
    }
}
