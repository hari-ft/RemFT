package com.ftapps.remft.ui.repeat

import com.ftapps.remft.domain.alarm.AlarmSelection
import com.ftapps.remft.domain.alarm.AlarmTask
import com.ftapps.remft.domain.repeat.Edit
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatPreset
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSeason
import com.ftapps.remft.domain.repeat.SeriesRecord
import com.ftapps.remft.domain.repeat.SeriesTemplate
import com.ftapps.remft.domain.repeat.WeekdayPick
import com.ftapps.remft.domain.tasks.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZoneOffset

class RepeatChoiceTest {
    private val now = LocalDateTime.of(2026, 11, 20, 10, 0)
    private val eleven = LocalTime.of(11, 0)
    private val daily = RepeatRule(RepeatFreq.Daily)

    private fun timing(remind: Int? = 0, urgent: Boolean = true, day: LocalDate? = null, time: LocalTime = eleven) =
        RepeatTiming(day, time, remind, urgent)

    @Test
    fun withoutADateItStartsTodayUnlessTheTimeHasPassed() {
        assertEquals(LocalDateTime.of(2026, 11, 20, 11, 0), timing().startAt(eleven, now))
        assertEquals(LocalDateTime.of(2026, 11, 21, 9, 0), timing().startAt(LocalTime.of(9, 0), now))
        assertEquals(LocalDateTime.of(2026, 11, 21, 10, 0), timing().startAt(LocalTime.of(10, 0), now))
    }

    @Test
    fun aGivenDateIsKeptEvenWhenItsTimeHasPassed() {
        val given = timing(day = LocalDate.of(2026, 11, 20))
        assertEquals(LocalDateTime.of(2026, 11, 20, 9, 0), given.startAt(LocalTime.of(9, 0), now))
    }

    @Test
    fun theFirstDueIsTheFirstDayTheRulePlans() {
        val winter = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10)))
        assertEquals(LocalDateTime.of(2026, 12, 15, 11, 0), timing().firstDue(winter, eleven, now))
        val mondays = RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("MO")))
        assertEquals(LocalDateTime.of(2026, 11, 23, 11, 0), timing().firstDue(mondays, eleven, now))
    }

    @Test
    fun ringOptionsKeepWhatTheTaskHad() {
        assertEquals(listOf(RingOption(RingKind.At, null), RingOption(RingKind.Before, 60)), timing(remind = null).ringOptions)
        assertEquals(listOf(RingOption(RingKind.At, 0), RingOption(RingKind.Before, 60)), timing(remind = 0).ringOptions)
        assertEquals(listOf(RingOption(RingKind.At, 0), RingOption(RingKind.Before, 60)), timing(remind = 60).ringOptions)
        assertEquals(RingOption(RingKind.Keep, 30), timing(remind = 30).ringOptions.last())
    }

    @Test
    fun theRingTimesAreTheOnesTheAlarmsUse() {
        val day = LocalDate.of(2026, 11, 20)
        for (urgent in listOf(true, false)) {
            for (remind in listOf(null, 0, 30, 60, 1440, 2880, -30, -1440)) {
                for (time in listOf(LocalTime.of(0, 20), eleven, LocalTime.of(23, 45))) {
                    val due = day.atTime(time)
                    val alarms = AlarmSelection.taskAlarmInstants(
                        AlarmTask(
                            id = "t",
                            title = "Stretch",
                            status = "open",
                            isUrgent = urgent,
                            requiresAcknowledgement = false,
                            dueAt = due.toInstant(ZoneOffset.UTC),
                            remindAt = remind?.let { due.minusMinutes(it.toLong()).toInstant(ZoneOffset.UTC) },
                        ),
                    ).map { it.at }.sorted()
                    val shown = RepeatTiming.ringTimes(time, remind, urgent)
                        .map { day.minusDays(it.daysBefore.toLong()).atTime(it.time).toInstant(ZoneOffset.UTC) }
                    assertEquals("urgent=$urgent remind=$remind time=$time", alarms, shown)
                }
            }
        }
    }

    @Test
    fun onlyWhatChangedReachesTheSeries() {
        val saved = timing(remind = 30, day = LocalDate.of(2026, 11, 21))
        assertNull(saved.changeFrom(daily, RepeatChoice(daily, eleven, 30)))
        assertEquals(
            ScheduleChange(daily, LocalTime.of(18, 30), null),
            saved.changeFrom(daily, RepeatChoice(daily, LocalTime.of(18, 30), 30)),
        )
        assertEquals(ScheduleChange(daily, null, Edit(0)), saved.changeFrom(daily, RepeatChoice(daily, eleven, 0)))
        val everyOther = daily.copy(interval = 2)
        assertEquals(ScheduleChange(everyOther, null, null), saved.changeFrom(daily, RepeatChoice(everyOther, eleven, 30)))
    }

    @Test
    fun anUntouchedRuleIsNotRewrittenInAnotherForm() {
        val saved = timing(day = LocalDate.of(2026, 11, 21))
        val rule = RepeatRule(RepeatFreq.Monthly, interval = 3, byMonthDay = listOf(21))
        val opened = RepeatEditor.open(LocalDate.of(2026, 11, 21), rule).rule
        assertNull(saved.changeFrom(rule, RepeatChoice(opened, eleven, 0)))
        assertEquals(
            ScheduleChange(rule, LocalTime.of(8, 0), null),
            saved.changeFrom(rule, RepeatChoice(opened, LocalTime.of(8, 0), 0)),
        )
    }

    @Test
    fun aTaskGivesItsDayTimeAndReminder() {
        val zone = ZoneId.of("Asia/Kolkata")
        val due = Instant.parse("2026-11-21T04:30:00Z")
        val task = Task(id = "t", workspaceId = "w", title = "Stretch", dueAt = due, remindAt = due.minusSeconds(1800), isUrgent = true)
        assertEquals(RepeatTiming(LocalDate.of(2026, 11, 21), LocalTime.of(10, 0), 30, true), RepeatTiming.of(task, now, zone))
        assertEquals(RepeatTiming(null, eleven, null, false), RepeatTiming.of(Task("t", "w", "Stretch"), now, zone))
        val reminderOnly = Task(id = "t", workspaceId = "w", title = "Stretch", remindAt = due)
        assertEquals(RepeatTiming(LocalDate.of(2026, 11, 21), LocalTime.of(10, 0), 0, false), RepeatTiming.of(reminderOnly, now, zone))
    }

    @Test
    fun aSeriesGivesItsOwnTimeInItsOwnZone() {
        val record = SeriesRecord.create(
            id = "s",
            workspaceId = "w",
            rule = daily,
            template = SeriesTemplate.of(title = "Stretch", isUrgent = true, remindMinutesBefore = 45),
            timezone = "Asia/Kolkata",
            anchorAt = Instant.parse("2026-11-21T05:30:00Z"),
            now = Instant.parse("2026-11-20T04:30:00Z"),
        )
        assertEquals(RepeatTiming(LocalDate.of(2026, 11, 21), eleven, 45, true), RepeatTiming.of(record))
    }

    @Test
    fun theIntervalFieldAndTheShortcutsAgree() {
        val monthly = RepeatEditor.open(LocalDate.of(2026, 11, 21))
        val quarterly = monthly.withShownInterval(3)
        assertEquals(RepeatPreset.Quarterly, quarterly.activePreset)
        assertEquals(3, quarterly.shownInterval)
        assertEquals(listOf(2, 5, 8, 11), quarterly.rule.byMonth)
        assertEquals(6, monthly.tapShortcut(RepeatPreset.HalfYearly).shownInterval)
        val everyOther = quarterly.withShownInterval(2)
        assertEquals(RepeatRule(RepeatFreq.Monthly, interval = 2, byMonthDay = listOf(21)), everyOther.rule)
        assertEquals(3, monthly.tapFreq(RepeatFreq.Daily).withShownInterval(3).rule.interval)
    }

    @Test
    fun tappingAShortcutAgainGoesBackAndTappingTheSameFrequencyKeepsTheDays() {
        val monthly = RepeatEditor.open(LocalDate.of(2026, 11, 21))
        val weekdays = monthly.tapShortcut(RepeatPreset.Weekdays)
        assertEquals(RepeatPreset.Weekdays, weekdays.activePreset)
        assertEquals(setOf("SA"), weekdays.tapShortcut(RepeatPreset.Weekdays).weekdays)
        assertEquals(setOf("SA"), weekdays.tapFreq(RepeatFreq.Weekly).weekdays)
        val own = monthly.tapFreq(RepeatFreq.Weekly).tapWeekday("MO").withShownInterval(2)
        assertEquals(own, own.tapFreq(RepeatFreq.Weekly))
    }

    @Test
    fun aWeeklyRuleWithoutDaysShowsTheDayItFallsOn() {
        val editor = RepeatEditor.open(LocalDate.of(2026, 11, 21), RepeatRule(RepeatFreq.Weekly))
        assertEquals(setOf("SA"), editor.shownWeekdays)
        assertEquals(setOf("SA", "MO"), editor.tapWeekday("MO").weekdays)
        assertEquals(setOf("SA"), editor.tapWeekday("SA").weekdays)
    }
}
