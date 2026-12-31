package com.ftapps.remft.domain.repeat

import com.ftapps.remft.domain.settings.DateFormatId
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay

class RepeatSeasonTest {
    private val winter = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10))
    private val daily = RepeatRule(RepeatFreq.Daily, season = winter)

    private fun days(rule: RepeatRule, anchor: String, from: String? = null, to: String? = null, max: Int = 1000) =
        Recurrence.expand(rule, anchor = anchor, from = from, to = to, max = max)

    @Test
    fun `every day from 15 December to 10 January rings 27 times each winter`() {
        val planned = days(daily, "2026-12-15", to = "2029-06-01")
        assertEquals(81, planned.size)
        assertEquals("2026-12-15", planned.first())
        assertEquals(listOf("2027-01-10", "2027-12-15"), planned.subList(26, 28))
        assertEquals("2029-01-10", planned.last())
        assertTrue(planned.none { it.substring(5) in "01-11".."12-14" })
    }

    @Test
    fun `starting inside the season keeps the rest of it and then returns next winter`() {
        val planned = days(daily, "2026-12-31", max = 12)
        assertEquals("2026-12-31", planned.first())
        assertEquals("2027-01-10", planned[10])
        assertEquals("2027-12-15", planned[11])
    }

    @Test
    fun `starting in January belongs to the season that began last year`() {
        assertEquals(listOf("2027-01-09", "2027-01-10", "2027-12-15"), days(daily, "2027-01-09", max = 3))
    }

    @Test
    fun `starting outside the season waits for its first day`() {
        assertEquals("2027-12-15", days(daily, "2027-01-11", max = 1).single())
        assertEquals(LocalDateTime.of(2027, 12, 15, 11, 0), RepeatEditor.firstRepeatDue(daily, LocalDateTime.of(2027, 6, 1, 11, 0)))
    }

    @Test
    fun `a season inside one year`() {
        val summer = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(4, 1), MonthDay.of(4, 3)))
        assertEquals(
            listOf("2026-04-02", "2026-04-03", "2027-04-01", "2027-04-02", "2027-04-03", "2028-04-01"),
            days(summer, "2026-04-02", max = 6),
        )
    }

    @Test
    fun `every second day starts again on the first day of each season`() {
        val planned = days(daily.copy(interval = 2), "2026-12-15", to = "2027-12-20")
        assertEquals(listOf("2026-12-15", "2026-12-17"), planned.take(2))
        assertEquals("2027-01-10", planned[13])
        assertEquals(listOf("2027-12-15", "2027-12-17", "2027-12-19"), planned.drop(14))
    }

    @Test
    fun `chosen weekdays only inside the season`() {
        val rule = RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("MO"), WeekdayPick("FR")), season = winter)
        assertEquals(
            listOf("2026-12-18", "2026-12-21", "2026-12-25", "2026-12-28", "2027-01-01", "2027-01-04", "2027-01-08", "2027-12-17"),
            days(rule, "2026-12-15", max = 8),
        )
    }

    @Test
    fun `29 February falls back to the 28th and no day is planned twice`() {
        val leap = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(2, 29), MonthDay.of(2, 28)))
        val planned = days(leap, "2026-02-01", to = "2029-03-05")
        assertEquals(planned.distinct(), planned)
        assertEquals(planned.sorted(), planned)
        val end = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(2, 27), MonthDay.of(2, 29)))
        assertEquals(listOf("2027-02-27", "2027-02-28", "2028-02-27", "2028-02-28", "2028-02-29"), days(end, "2027-01-01", max = 5))
    }

    @Test
    fun `an end date and a number of times still stop it`() {
        assertEquals("2027-12-20", days(daily.copy(end = RepeatEnd.Until("2027-12-20")), "2026-12-15").last())
        val counted = days(daily.copy(end = RepeatEnd.Count(30)), "2026-12-15")
        assertEquals(30, counted.size)
        assertEquals("2027-12-17", counted.last())
        assertEquals(listOf("2027-12-17"), days(daily.copy(end = RepeatEnd.Count(30)), "2026-12-15", from = "2027-12-17"))
    }

    @Test
    fun `it survives saving and older versions cannot mistake it for an all-year repeat`() {
        assertEquals(daily, RepeatRule.fromJsonString(daily.toJsonString()))
        assertEquals("season", daily.toJson().getValue("basis").jsonPrimitive.content)
        assertEquals(
            """{"freq":"daily","interval":1,"end":{"type":"never"},"basis":"season","season":{"from":"12-15","to":"01-10"}}""",
            daily.toJsonString(),
        )
        assertEquals("""{"freq":"daily","interval":1,"end":{"type":"never"}}""", RepeatRule(RepeatFreq.Daily).toJsonString())
    }

    @Test
    fun `a damaged season is unreadable, never an all-year repeat`() {
        for (season in listOf("null", "{}", """{"from":"12-15"}""", """{"from":"13-15","to":"01-10"}""", """{"from":"02-30","to":"01-10"}""")) {
            assertNull(season, RepeatRule.fromJsonString("""{"freq":"daily","interval":1,"basis":"season","season":$season}"""))
        }
        assertNull(RepeatRule.fromJsonString("""{"freq":"daily","interval":1,"basis":"season"}"""))
    }

    @Test
    fun `every kind of repeat takes a season and survives saving`() {
        val rules = listOf(
            daily,
            RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("MO")), season = winter),
            RepeatRule(RepeatFreq.Monthly, interval = 2, byMonthDay = listOf(20), season = winter),
            RepeatRule(RepeatFreq.Yearly, byMonthDay = listOf(5), byMonth = listOf(1), season = winter),
            daily.copy(interval = 3, basis = RepeatBasis.Completion),
        )
        for (rule in rules) {
            assertNull(rule.toString(), validateRepeatRule(rule))
            assertEquals(rule, RepeatRule.fromJsonString(rule.toJsonString()))
        }
    }

    @Test
    fun `days of the month only inside the season`() {
        val rule = RepeatRule(RepeatFreq.Monthly, byMonthDay = listOf(5, 20), season = winter)
        assertEquals(listOf("2026-12-20", "2027-01-05", "2027-12-20", "2028-01-05"), days(rule, "2026-11-21", max = 4))
        val firstMonday = RepeatRule(RepeatFreq.Monthly, byWeekday = listOf(WeekdayPick("MO", 1)), season = winter)
        assertEquals(listOf("2027-01-04", "2028-01-03"), days(firstMonday, "2026-11-21", max = 2))
    }

    @Test
    fun `every second month starts again with the first month of each season`() {
        val rule = RepeatRule(
            RepeatFreq.Monthly,
            interval = 2,
            byMonthDay = listOf(15),
            season = RepeatSeason(MonthDay.of(11, 1), MonthDay.of(4, 30)),
        )
        assertEquals(
            listOf("2026-11-15", "2027-01-15", "2027-03-15", "2027-11-15", "2028-01-15", "2028-03-15"),
            days(rule, "2026-11-10", max = 6),
        )
    }

    @Test
    fun `days of the year only inside the season, every year or every second one`() {
        val rule = RepeatRule(RepeatFreq.Yearly, byMonthDay = listOf(5), byMonth = listOf(1, 7), season = winter)
        assertEquals(listOf("2027-01-05", "2028-01-05", "2029-01-05"), days(rule, "2026-11-21", max = 3))
        assertEquals(listOf("2028-01-05", "2030-01-05"), days(rule.copy(interval = 2), "2026-11-21", max = 2))
    }

    @Test
    fun `days that never fall inside the season plan nothing and cannot be saved`() {
        val rule = RepeatRule(RepeatFreq.Yearly, byMonthDay = listOf(5), byMonth = listOf(7), season = winter)
        assertTrue(days(rule, "2026-11-21").isEmpty())
        assertFalse(RepeatEditor.open(LocalDate.of(2026, 11, 21), rule).isValid())
    }

    @Test
    fun `after completion waits for the next season`() {
        val rule = daily.copy(interval = 3, basis = RepeatBasis.Completion)
        assertEquals("2027-01-08", Recurrence.nextAfterCompletion(rule, "2027-01-05"))
        assertEquals("2027-12-15", Recurrence.nextAfterCompletion(rule, "2027-01-09"))
        assertNull(Recurrence.nextAfterCompletion(rule.copy(end = RepeatEnd.Until("2027-06-01")), "2027-01-09"))
        assertEquals(LocalDateTime.of(2026, 12, 15, 11, 0), RepeatEditor.firstRepeatDue(rule, LocalDateTime.of(2026, 11, 21, 11, 0)))
        assertEquals(LocalDateTime.of(2027, 1, 2, 11, 0), RepeatEditor.firstRepeatDue(rule, LocalDateTime.of(2027, 1, 2, 11, 0)))
        assertEquals("3 days after completion, 15 Dec to 10 Jan · no end", RepeatSentence(EnglishRepeatStrings).sentence(rule, DateFormatId.DmyDot))
        assertEquals(
            """{"freq":"daily","interval":3,"end":{"type":"never"},"basis":"completionSeason","season":{"from":"12-15","to":"01-10"}}""",
            rule.toJsonString(),
        )
        assertNull(RepeatRule.fromJsonString("""{"freq":"daily","interval":3,"basis":"completionSeason"}"""))
    }

    @Test
    fun `the editor builds, describes, previews and reopens it`() {
        val editor = RepeatEditor.open(LocalDate.of(2026, 12, 31))
            .withUnit(RepeatFreq.Daily)
            .withSeasonFrom(MonthDay.of(12, 15))
            .withSeasonTo(MonthDay.of(1, 10))
        assertEquals(daily, editor.rule)
        assertEquals("Every day, 15 Dec to 10 Jan · no end", RepeatSentence(EnglishRepeatStrings).sentence(editor.rule, DateFormatId.DmyDot))
        assertEquals(
            listOf(Recurrence.SeasonRun("2026-12-31", "2027-01-10", 11), Recurrence.SeasonRun("2027-12-15", "2028-01-10", 27)),
            editor.seasonPreview(),
        )
        assertEquals(Recurrence.SeasonRun("2027-01-05", "2027-01-10", 6), editor.seasonPreview(LocalDate.of(2027, 1, 5), max = 1).single())
        val reopened = RepeatEditor.open(LocalDate.of(2026, 12, 31), daily)
        assertTrue(reopened.inSeason)
        assertEquals(winter, reopened.season)
        assertEquals(daily, reopened.rule)
    }

    @Test
    fun `the season stays whatever else changes`() {
        val editor = RepeatEditor.open(LocalDate.of(2026, 12, 31), daily)
        for (unit in RepeatFreq.entries) assertEquals(winter, editor.withUnit(unit).rule.season)
        assertEquals(winter, editor.withBasis(RepeatBasis.Completion).rule.season)
        assertNull(editor.copy(inSeason = false).rule.season)
        assertTrue(editor.copy(inSeason = false).seasonPreview().isEmpty())
    }

    @Test
    fun `every third month counts from the start of the season instead of fixed months`() {
        val quarterly = RepeatEditor.open(LocalDate.of(2026, 12, 20)).withEvery(3)
        assertTrue(quarterly.picksCycle)
        val seasonal = quarterly.copy(inSeason = true, season = RepeatSeason(MonthDay.of(12, 1), MonthDay.of(6, 30)))
        assertFalse(seasonal.picksCycle)
        assertEquals(RepeatRule(RepeatFreq.Monthly, interval = 3, byMonthDay = listOf(20), season = seasonal.season), seasonal.rule)
        assertEquals(listOf("2026-12-20", "2027-03-20", "2027-06-20", "2027-12-20"), seasonal.preview(max = 4))
        assertEquals("Quarterly on the 20th, 1 Dec to 30 Jun · no end", RepeatSentence(EnglishRepeatStrings).sentence(seasonal.rule, DateFormatId.DmyDot, "2026-12-20"))
        val reopened = RepeatEditor.open(LocalDate.of(2026, 12, 20), seasonal.rule)
        assertEquals(seasonal.rule, reopened.rule)
        assertEquals(3, reopened.every)
    }

    @Test
    fun `several days of the month and several months of the year`() {
        val monthly = RepeatEditor.open(LocalDate.of(2026, 1, 10)).toggleMonthDay(25).toggleMonthDay(1).toggleMonthDay(-1)
        assertEquals(RepeatRule(RepeatFreq.Monthly, byMonthDay = listOf(1, 10, 25, -1)), monthly.rule)
        assertEquals(monthly.rule, RepeatEditor.open(LocalDate.of(2026, 1, 10), monthly.rule).rule)
        assertEquals(listOf("2026-01-10", "2026-01-25", "2026-01-31", "2026-02-01"), monthly.preview(max = 4))
        val yearly = RepeatEditor.open(LocalDate.of(2026, 1, 10)).withUnit(RepeatFreq.Yearly).toggleMonth(7).toggleMonth(3)
        assertEquals(RepeatRule(RepeatFreq.Yearly, byMonthDay = listOf(10), byMonth = listOf(1, 3, 7)), yearly.rule)
        assertEquals(yearly.rule, RepeatEditor.open(LocalDate.of(2026, 1, 10), yearly.rule).rule)
    }

    @Test
    fun `the last chosen day, month or weekday cannot be removed`() {
        val editor = RepeatEditor.open(LocalDate.of(2026, 1, 10))
        assertEquals(setOf(10), editor.toggleMonthDay(10).monthDays)
        assertEquals(setOf(1), editor.toggleMonth(1).months)
        assertEquals(setOf("SA"), editor.toggleWeekday("SA").weekdays)
        assertFalse(10 in editor.toggleMonthDay(11).toggleMonthDay(10).monthDays)
    }

    @Test
    fun `a monthly rule limited to some months keeps those months when reopened`() {
        val rule = RepeatRule(RepeatFreq.Monthly, byMonthDay = listOf(5), byMonth = listOf(1, 3))
        val reopened = RepeatEditor.open(LocalDate.of(2026, 1, 5), rule).rule
        assertEquals(days(rule, "2026-01-05", max = 8), days(reopened, "2026-01-05", max = 8))
    }
}
