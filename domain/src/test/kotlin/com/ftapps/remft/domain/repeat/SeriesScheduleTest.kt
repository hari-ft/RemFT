package com.ftapps.remft.domain.repeat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId

class SeriesScheduleTest {
    private val zone = "Asia/Kolkata"
    private val winter = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10)))

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(ZoneId.of(zone)).toInstant()

    private fun SeriesTestDb.schedule(seriesId: String, rule: RepeatRule, time: LocalTime? = null, remind: Edit<Int?>? = null) =
        apply(engine().updateSchedule(state, seriesId, rule, time, remind))

    private fun winterSeries(db: SeriesTestDb): Pair<String, String> {
        val due = at("2026-12-31T11:00")
        val task = db.createTask(title = "Water the plants", dueAt = due, remindAt = due, isUrgent = true)
        return task to db.start(winter, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
    }

    @Test
    fun `a winter series rings once at 11 on each of its days`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (task, series) = winterSeries(db)
        val rows = db.rowsOf(series)
        assertEquals(series, db.row(task).seriesId)
        assertEquals("2026-12-31", rows.first().occurrenceDate)
        assertEquals(11, rows.count { it.occurrenceDate!! <= "2027-01-10" })
        assertTrue(rows.none { it.occurrenceDate!!.substring(5) in "01-11".."12-14" })
        assertEquals(at("2027-12-15T11:00"), db.onDay(series, "2027-12-15").dueAt)
        assertTrue(rows.all { it.remindAt == it.dueAt })
    }

    @Test
    fun `the next winters keep arriving without setting it up again`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (_, series) = winterSeries(db)
        for (day in listOf("2027-06-01T08:00", "2027-12-20T08:00", "2028-12-14T08:00")) db.roll(at(day))
        val planned = db.rowsOf(series).map { it.occurrenceDate!! }
        assertEquals(27, planned.count { it in "2027-12-15".."2028-01-10" })
        assertEquals(27, planned.count { it in "2028-12-15".."2029-01-10" })
        assertEquals(planned.distinct(), planned)
    }

    @Test
    fun `moving the time moves every coming one and leaves finished ones`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (task, series) = winterSeries(db)
        db.now = at("2027-01-02T09:00")
        db.setStatus(task, "completed")
        db.schedule(series, winter, time = LocalTime.of(18, 30))
        assertEquals(at("2026-12-31T11:00"), db.row(task).dueAt)
        assertEquals(at("2027-01-01T11:00"), db.onDay(series, "2027-01-01").dueAt)
        assertEquals(at("2027-01-02T18:30"), db.onDay(series, "2027-01-02").dueAt)
        assertEquals(at("2027-12-15T18:30"), db.onDay(series, "2027-12-15").dueAt)
        assertEquals(at("2027-12-15T18:30"), db.onDay(series, "2027-12-15").remindAt)
        db.roll(at("2027-12-20T08:00"))
        assertEquals(at("2028-12-15T18:30"), db.onDay(series, "2028-12-15").dueAt)
    }

    @Test
    fun `changing when it rings keeps the time`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (_, series) = winterSeries(db)
        db.schedule(series, winter, remind = Edit(60))
        assertTrue(db.rowsOf(series).all { it.dueAt == at("${it.occurrenceDate}T11:00") && it.remindAt == at("${it.occurrenceDate}T10:00") })
        db.schedule(series, winter, remind = Edit(null))
        assertTrue(db.rowsOf(series).all { it.remindAt == null })
        assertNull(db.series(series)!!.template.remindMinutesBefore)
    }

    @Test
    fun `a day moved by hand keeps its day and takes the new time`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (_, series) = winterSeries(db)
        val moved = db.onDay(series, "2027-01-05").id
        db.update(moved, TaskEdit(dueAt = Edit(at("2027-01-06T15:00"))), EditScope.This)
        db.schedule(series, winter, time = LocalTime.of(8, 0))
        assertEquals(at("2027-01-06T08:00"), db.row(moved).dueAt)
        assertEquals("2027-01-05", db.row(moved).occurrenceDate)
    }

    @Test
    fun `renaming this and future inside a winter keeps the season, its days and its time`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (_, series) = winterSeries(db)
        val planned = db.rowsOf(series).map { it.occurrenceDate!! }
        val target = db.onDay(series, "2027-01-05").id
        db.update(target, TaskEdit(dueAt = Edit(at("2027-01-05T15:00"))), EditScope.This)
        db.update(target, TaskEdit(title = Edit("Water the ferns")), EditScope.Future)
        val next = db.row(target).seriesId!!
        assertEquals(winter, db.series(next)!!.rule)
        assertEquals(at("2027-01-05T11:00"), db.series(next)!!.anchorAt)
        assertEquals(planned, (db.rowsOf(series) + db.rowsOf(next)).map { it.occurrenceDate!! })
        db.roll(at("2027-12-20T08:00"))
        assertEquals(at("2028-12-15T11:00"), db.onDay(next, "2028-12-15").dueAt)
    }

    @Test
    fun `the rule, the time and the reminder can change together`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val (_, series) = winterSeries(db)
        val shorter = winter.copy(season = RepeatSeason(MonthDay.of(12, 20), MonthDay.of(1, 5)))
        db.schedule(series, shorter, LocalTime.of(7, 0), Edit(30))
        val rows = db.rowsOf(series)
        assertEquals("2027-01-05", rows.last { it.occurrenceDate!! < "2027-06-01" }.occurrenceDate)
        assertEquals("2027-12-20", rows.first { it.occurrenceDate!! > "2027-06-01" }.occurrenceDate)
        assertTrue(rows.all { it.dueAt == at("${it.occurrenceDate}T07:00") && it.remindAt == at("${it.occurrenceDate}T06:30") })
    }

    @Test
    fun `an after-completion series takes the new time too`() {
        val db = SeriesTestDb(at("2026-12-30T08:00"))
        val due = at("2026-12-31T11:00")
        val rule = RepeatRule(RepeatFreq.Daily, interval = 3, basis = RepeatBasis.Completion)
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        db.schedule(series, rule, time = LocalTime.of(9, 15))
        assertEquals(at("2026-12-31T09:15"), db.row(task).dueAt)
        assertEquals(at("2026-12-31T09:15"), db.row(task).remindAt)
    }

    @Test
    fun `finishing an after-completion task near the end of its season waits for the next one`() {
        val db = SeriesTestDb(at("2027-01-05T08:00"))
        val due = at("2027-01-05T11:00")
        val rule = RepeatRule(RepeatFreq.Daily, interval = 3, basis = RepeatBasis.Completion, season = winter.season)
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        db.now = at("2027-01-05T12:00")
        db.setStatus(task, "completed")
        val second = db.rowsOf(series).single { it.status == "open" }
        assertEquals(at("2027-01-08T11:00"), second.dueAt)
        db.now = at("2027-01-08T12:00")
        db.setStatus(second.id, "completed")
        assertEquals(at("2027-12-15T11:00"), db.rowsOf(series).single { it.status == "open" }.dueAt)
    }

    @Test
    fun `giving an after-completion series a season moves its open task into it`() {
        val db = SeriesTestDb(at("2026-11-20T08:00"))
        val due = at("2026-11-21T11:00")
        val rule = RepeatRule(RepeatFreq.Daily, interval = 3, basis = RepeatBasis.Completion)
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        db.schedule(series, rule.copy(season = winter.season))
        val moved = db.rowsOf(series).single()
        assertEquals(at("2026-12-15T11:00"), moved.dueAt)
        assertEquals(at("2026-12-15T11:00"), moved.remindAt)
        assertEquals("2026-12-15", moved.occurrenceDate)
    }

    @Test
    fun `an after-completion task of the season moved by hand past its end stays there when the rule changes`() {
        val db = SeriesTestDb(at("2027-01-05T08:00"))
        val due = at("2027-01-09T11:00")
        val rule = RepeatRule(RepeatFreq.Daily, interval = 3, basis = RepeatBasis.Completion, season = winter.season)
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        db.update(task, TaskEdit(dueAt = Edit(at("2027-01-12T11:00"))), EditScope.This)
        db.schedule(series, rule.copy(interval = 5))
        assertEquals(at("2027-01-12T11:00"), db.row(task).dueAt)
        assertEquals("2027-01-09", db.row(task).occurrenceDate)
    }

    @Test
    fun `a monthly winter series keeps arriving only inside its season`() {
        val db = SeriesTestDb(at("2026-11-20T08:00"))
        val rule = RepeatRule(RepeatFreq.Monthly, byMonthDay = listOf(5, 20), season = winter.season)
        val due = at("2026-12-20T11:00")
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        for (day in listOf("2027-06-01T08:00", "2028-01-20T08:00")) db.roll(at(day))
        assertEquals(
            listOf("2026-12-20", "2027-01-05", "2027-12-20", "2028-01-05", "2028-12-20", "2029-01-05"),
            db.rowsOf(series).map { it.occurrenceDate!! },
        )
    }

    @Test
    fun `a task joins its series even when the first day is more than a year away`() {
        val db = SeriesTestDb(at("2026-12-30T12:27"))
        val rule = RepeatRule(
            RepeatFreq.Weekly,
            byWeekday = listOf(WeekdayPick("MO")),
            season = RepeatSeason(MonthDay.of(12, 24), MonthDay.of(12, 25)),
        )
        val due = at("2026-12-31T11:00")
        val task = db.createTask(title = "Church", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        assertEquals(series, db.row(task).seriesId)
        assertEquals("2028-12-25", db.row(task).occurrenceDate)
        assertEquals(at("2028-12-25T11:00"), db.row(task).dueAt)
    }

    @Test
    fun `days of a rule this version cannot read can still be finished and the repeat stopped`() {
        val source = SeriesTestDb(at("2026-12-30T12:27"))
        val (task, series) = winterSeries(source)
        val foreign = source.series(series)!!.copy(ruleJson = """{"freq":"daily","interval":1,"basis":"later-version"}""")
        val state = source.state.copy(series = listOf(foreign))
        val before = state.task(task)!!
        val done = before.copy(status = "completed", completedAt = source.now)
        assertTrue(source.engine().onStatusChange(state, before, done).isEmpty)
        assertNull(source.engine().rollAll(state).single().changes)
        assertEquals(listOf(series), source.engine().stop(state, series, keepTaskId = task).deleteSeriesIds)
    }

    @Test
    fun `an overdue after-completion task passes the new time on to the next one`() {
        val db = SeriesTestDb(at("2026-12-20T08:00"))
        val due = at("2026-12-21T11:00")
        val rule = RepeatRule(RepeatFreq.Daily, interval = 3, basis = RepeatBasis.Completion)
        val task = db.createTask(title = "Clean filter", dueAt = due, remindAt = due)
        val series = db.start(rule, anchorAt = due, timezone = zone, template = null, fromTaskId = task)
        db.now = at("2026-12-30T12:00")
        db.schedule(series, rule, LocalTime.of(9, 15), Edit(60))
        assertEquals(at("2026-12-21T09:15"), db.row(task).dueAt)
        db.setStatus(task, "completed")
        val next = db.rowsOf(series).single { it.id != task }
        assertEquals(at("2027-01-02T09:15"), next.dueAt)
        assertEquals(at("2027-01-02T08:15"), next.remindAt)
    }
}
