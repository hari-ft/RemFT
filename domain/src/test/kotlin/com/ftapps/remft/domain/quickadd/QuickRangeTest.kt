package com.ftapps.remft.domain.quickadd

import com.ftapps.remft.domain.repeat.Recurrence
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

    @Test
    fun `a repeat until a date starts now and ends that day`() {
        val untimed = parse("Take medicine every day until 10 jan")
        assertEquals(QuickRepeatRule(QuickRepeatFreq.Daily, end = QuickRepeatEnd.Until("2027-01-10")), untimed.repeat)
        assertEquals(LocalDateTime.of(2026, 12, 30, 13, 27), untimed.dueAt)
        assertEquals("Take medicine", untimed.title)
        assertEquals(listOf(QuickTokenKind.Repeat), untimed.chips.map { it.kind })

        val timePassed = parse("x every day 9am until 10 jan")
        assertEquals(LocalDateTime.of(2026, 12, 31, 9, 0), timePassed.dueAt)
        val days = Recurrence.expand(RepeatRule.fromJson(timePassed.repeat!!.toJson())!!, anchor = "2026-12-31")
        assertEquals(11, days.size)
        assertEquals("2027-01-10", days.last())
    }

    @Test
    fun `until works with every kind of repeat and in any order`() {
        val weekly = parse("Gym every monday till 31/01 6pm")
        assertEquals(QuickRepeatEnd.Until("2027-01-31"), weekly.repeat?.end)
        assertEquals(LocalDateTime.of(2027, 1, 4, 18, 0), weekly.dueAt)
        val monthly = parse("Pay rent every month until 10 jun")
        assertEquals(QuickRepeatRule(QuickRepeatFreq.Monthly, end = QuickRepeatEnd.Until("2027-06-10")), monthly.repeat)
        assertEquals(LocalDateTime.of(2026, 12, 30, 13, 27), monthly.dueAt)
        val first = parse("until 10 jan every day 2pm Take medicine")
        assertEquals(QuickRepeatEnd.Until("2027-01-10"), first.repeat?.end)
        assertEquals(LocalDateTime.of(2026, 12, 30, 14, 0), first.dueAt)
        assertEquals("Take medicine", first.title)
    }

    @Test
    fun `a typed start date is kept next to until`() {
        val tomorrow = parse("tomorrow 2pm Take medicine every day until 10 jan")
        assertEquals(LocalDateTime.of(2026, 12, 31, 14, 0), tomorrow.dueAt)
        assertEquals(QuickRepeatEnd.Until("2027-01-10"), tomorrow.repeat?.end)
        assertEquals("Take medicine", tomorrow.title)
        assertEquals(listOf(QuickTokenKind.Due, QuickTokenKind.Repeat), tomorrow.chips.map { it.kind })
        val monthly = parse("Rent every month 2pm from 15 jan until 20 mar")
        assertEquals(LocalDateTime.of(2027, 1, 15, 14, 0), monthly.dueAt)
        assertEquals(QuickRepeatEnd.Until("2027-03-20"), monthly.repeat?.end)
    }

    @Test
    fun `until todays weekday means next week once the time has passed`() {
        val passed = parse("Walk every day 9am until wednesday")
        assertEquals(LocalDateTime.of(2026, 12, 31, 9, 0), passed.dueAt)
        assertEquals(QuickRepeatEnd.Until("2027-01-06"), passed.repeat?.end)
        val ahead = parse("Walk every day 6pm until wednesday")
        assertEquals(LocalDateTime.of(2026, 12, 30, 18, 0), ahead.dueAt)
        assertEquals(QuickRepeatEnd.Until("2026-12-30"), ahead.repeat?.end)
    }

    @Test
    fun `until without a repeat stays a deadline`() {
        val parsed = parse("Send the form until 10 jan 9am")
        assertNull(parsed.repeat)
        assertEquals(LocalDateTime.of(2027, 1, 10, 9, 0), parsed.dueAt)
        assertEquals("Send the form", parsed.title)
        assertEquals(listOf(QuickTokenKind.Due), parsed.chips.map { it.kind })
    }

    @Test
    fun `keeping a repeat until a date as text brings all its words back`() {
        val text = "Take medicine every day 9am until 10 jan"
        val options = QuickParseOptions(now = now)
        val kept = QuickAdd.ignoring(text, options, QuickAdd.parse(text, options).chips.single())
        assertNull(kept.repeat)
        assertNull(kept.dueAt)
        assertEquals(text, kept.title)
    }

    @Test
    fun `a repeat with no day left before its end stays a repeat with one date`() {
        val friday = parse("Gym every monday until friday")
        assertEquals(QuickRepeatEnd.Until("2027-01-08"), friday.repeat?.end)
        assertEquals(LocalDateTime.of(2027, 1, 4, 13, 27), friday.dueAt)
        assertEquals("Gym", friday.title)
        assertEquals(listOf(QuickTokenKind.Repeat), friday.chips.map { it.kind })
        assertEquals(listOf("2027-01-04"), Recurrence.expand(RepeatRule.fromJson(friday.repeat!!.toJson())!!, anchor = "2027-01-04"))

        val calendarDay = parse("Gym every monday until 1 jan")
        assertEquals(QuickRepeatEnd.Until("2027-01-04"), calendarDay.repeat?.end)
        assertEquals(LocalDateTime.of(2027, 1, 4, 13, 27), calendarDay.dueAt)
    }

    @Test
    fun `an end that already has a day before it is not moved`() {
        val monday = LocalDateTime.of(2026, 12, 28, 8, 0)
        val ahead = parse("Gym every monday 9am until friday", at = monday)
        assertEquals(QuickRepeatEnd.Until("2027-01-01"), ahead.repeat?.end)
        assertEquals(LocalDateTime.of(2026, 12, 28, 9, 0), ahead.dueAt)
        val passed = parse("Gym every monday 9am until friday", at = monday.withHour(10))
        assertEquals(QuickRepeatEnd.Until("2027-01-08"), passed.repeat?.end)
        assertEquals(LocalDateTime.of(2027, 1, 4, 9, 0), passed.dueAt)
    }

    @Test
    fun `the word before a start date goes with it`() {
        assertEquals("Rent", parse("Rent every month 2pm from 15 jan until 20 mar").title)
        assertEquals("Water plants", parse("Water plants every day from 15 jan").title)
    }
}
