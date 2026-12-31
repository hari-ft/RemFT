package com.ftapps.remft.domain.repeat

import com.ftapps.remft.domain.alarm.AlarmSelection
import com.ftapps.remft.domain.alarm.AlarmTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneOffset

class SeriesCountTest {
    private val today = "2026-12-31"
    private val db = SeriesTestDb(Instant.parse("2026-12-31T08:00:00Z"))
    private val daily = RepeatRule(RepeatFreq.Daily)
    private val afterDay = RepeatRule(RepeatFreq.Daily, basis = RepeatBasis.Completion)

    private fun at(day: String, hour: Int = 11): Instant = LocalDate.parse(day).atTime(hour, 0).toInstant(ZoneOffset.UTC)

    private fun old(rule: RepeatRule, from: String): String =
        db.start(rule, anchorAt = at(from), at = at(from, 8)).also { db.roll() }

    private fun coming(id: String): List<String> = db.rowsOf(id).map { it.occurrenceDate!! }.filter { it >= today }

    private fun countOf(id: String): Int = (db.series(id)!!.rule.end as RepeatEnd.Count).count

    private fun RepeatRule.times(n: Int): RepeatRule = copy(end = RepeatEnd.Count(n))

    @Test
    fun `an old series given 10 times gets ten days from today`() {
        val id = old(daily, "2026-09-01")
        val before = db.rowsOf(id).count { it.occurrenceDate!! < today }
        db.updateRule(id, daily.times(10))
        assertEquals((0..9).map { RepeatDays.addDays(today, it) }, coming(id))
        assertEquals(before, db.rowsOf(id).count { it.occurrenceDate!! < today })
        assertEquals(10, countOf(id))
        assertEquals(at(today), db.series(id)!!.anchorAt)
        db.roll(db.now.plus(Duration.ofDays(5)))
        assertEquals(10, coming(id).size)
    }

    @Test
    fun `a day counts once however many times it rings`() {
        val task = db.createTask(title = "Take pills", dueAt = at("2026-12-01"), remindAt = at("2026-12-01", 10), isUrgent = true)
        val id = db.start(daily, anchorAt = at("2026-12-01"), template = null, fromTaskId = task, at = at("2026-12-01", 8))
        db.updateRule(id, daily.times(10))
        val rows = db.rowsOf(id).filter { it.occurrenceDate!! >= today }
        assertEquals(10, rows.size)
        val rings = rows.flatMap { row ->
            AlarmSelection.taskAlarmInstants(
                AlarmTask(
                    id = row.id,
                    title = row.title,
                    status = row.status,
                    isUrgent = row.isUrgent,
                    requiresAcknowledgement = row.requiresAcknowledgement,
                    dueAt = row.dueAt,
                    remindAt = row.remindAt,
                ),
            )
        }
        assertEquals(20, rings.size)
    }

    @Test
    fun `today counts even when it is already done`() {
        val id = old(daily, "2026-12-01")
        db.setStatus(db.onDay(id, today).id, "completed")
        db.updateRule(id, daily.times(3))
        assertEquals(listOf("2026-12-31", "2027-01-01", "2027-01-02"), coming(id))
        assertEquals("completed", db.onDay(id, today).status)
    }

    @Test
    fun `counting again keeps the rhythm of the series`() {
        val everyOther = daily.copy(interval = 2)
        val id = old(everyOther, "2026-12-28")
        db.updateRule(id, everyOther.times(3))
        assertEquals(listOf("2027-01-01", "2027-01-03", "2027-01-05"), coming(id))

        val fortnightly = RepeatRule(RepeatFreq.Weekly, interval = 2, byWeekday = listOf(WeekdayPick("MO"), WeekdayPick("TH")))
        val weeks = old(fortnightly, "2026-12-21")
        db.updateRule(weeks, fortnightly.times(3))
        assertEquals(listOf("2027-01-04", "2027-01-07", "2027-01-18"), coming(weeks))
    }

    @Test
    fun `a series of the 31st keeps the 31st when it is counted again in a short month`() {
        val monthly = RepeatRule(RepeatFreq.Monthly)
        val id = old(monthly, "2026-08-31")
        db.now = Instant.parse("2027-02-10T08:00:00Z")
        db.updateRule(id, monthly.times(3))
        assertEquals(listOf("2027-02-28", "2027-03-31", "2027-04-30"), db.rowsOf(id).map { it.occurrenceDate!! }.filter { it >= "2027-02-10" })
    }

    @Test
    fun `a day the new rule leaves out goes away and the count starts at the first planned day`() {
        val id = old(daily, "2026-12-01")
        val mondays = RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("MO")))
        db.updateRule(id, mondays.times(4))
        assertEquals(listOf("2027-01-04", "2027-01-11", "2027-01-18", "2027-01-25"), coming(id))
    }

    @Test
    fun `inside a season the count goes on into the next one`() {
        val winter = daily.copy(season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 2)))
        val id = old(winter, "2026-12-15")
        db.updateRule(id, winter.times(5))
        assertEquals(listOf("2026-12-31", "2027-01-01", "2027-01-02", "2027-12-15", "2027-12-16"), coming(id))
    }

    @Test
    fun `a series that has not started yet counts from its first day`() {
        val id = db.start(daily, anchorAt = at("2027-01-05"))
        db.updateRule(id, daily.times(2))
        assertEquals(listOf("2027-01-05", "2027-01-06"), coming(id))
        assertEquals(2, db.engine().timesLeft(db.state, id))
    }

    @Test
    fun `the times left shrink by one a day and a new time keeps them`() {
        val id = old(daily.times(10), "2026-12-27")
        assertEquals(6, db.engine().timesLeft(db.state, id))
        db.apply(db.engine().updateSchedule(db.state, id, time = LocalTime.of(18, 0)))
        assertEquals(6, db.engine().timesLeft(db.state, id))
        assertEquals(daily.times(10), db.series(id)!!.rule)
        assertEquals(at("2027-01-05", 18), db.rowsOf(id).last().dueAt)
        assertEquals(0, db.engine(at("2027-02-01")).timesLeft(db.state, id))
        val endless = old(daily, "2026-12-27")
        assertNull(db.engine().timesLeft(db.state, endless))
    }

    @Test
    fun `an after-completion series counts from now too`() {
        val head = db.createTask(title = "Clean filter", dueAt = at("2026-12-20"))
        val id = db.start(afterDay, anchorAt = at("2026-12-20"), template = null, fromTaskId = head, at = at("2026-12-20", 8))
        repeat(4) { finishOpen(id) }
        db.updateSchedule(id, afterDay.times(3))
        assertEquals(3, db.engine().timesLeft(db.state, id))
        val done = db.rowsOf(id).count { it.status == "completed" }
        while (db.rowsOf(id).any { it.status == "open" }) finishOpen(id)
        assertEquals(done + 3, db.rowsOf(id).size)
        assertEquals(0, db.engine().timesLeft(db.state, id))
        db.updateSchedule(id, afterDay.times(2))
        assertEquals(1, db.rowsOf(id).count { it.status == "open" })
        assertEquals(2, db.engine().timesLeft(db.state, id))
    }

    @Test
    fun `deleting a finished one does not add another after-completion task`() {
        val head = db.createTask(title = "Clean filter", dueAt = at("2026-12-20"))
        val id = db.start(afterDay.times(3), anchorAt = at("2026-12-20"), template = null, fromTaskId = head, at = at("2026-12-20", 8))
        finishOpen(id)
        db.deleteTask(head)
        assertEquals(2, db.engine().timesLeft(db.state, id))
        finishOpen(id)
        finishOpen(id)
        assertTrue(db.rowsOf(id).none { it.status == "open" })
        assertEquals(2, db.rowsOf(id).size)
    }

    private fun SeriesTestDb.updateSchedule(id: String, rule: RepeatRule) = apply(engine().updateSchedule(state, id, rule))

    private fun finishOpen(id: String) {
        db.setStatus(db.rowsOf(id).single { it.status == "open" }.id, "completed")
        db.now = db.now.plus(Duration.ofDays(1))
    }
}
