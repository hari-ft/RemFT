package com.ftapps.remft.ui.repeat

import androidx.compose.runtime.saveable.SaverScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSeason
import com.ftapps.remft.domain.repeat.WeekdayPick
import com.ftapps.remft.ui.tasks.TaskSheetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay

@RunWith(AndroidJUnit4::class)
class RepeatDraftTest {
    private val now = LocalDateTime.of(2026, 11, 20, 10, 0)
    private val eleven = LocalTime.of(11, 0)
    private val daily = RepeatRule(RepeatFreq.Daily)
    private val mondays = RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("MO")))
    private val givenDue = LocalDateTime.of(2026, 11, 25, 15, 0)

    private fun sheet(due: LocalDateTime? = null) = TaskSheetState.forCreate(due, now)

    private fun roundTrip(draft: RepeatDraft): RepeatDraft {
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(RepeatDraft.Saver) { scope.save(draft) }
        return RepeatDraft.Saver.restore(saved!!)!!
    }

    @Test
    fun aNewRepeatRingsAtItsTimeWithoutAnAutomaticReminder() {
        val state = sheet()
        val draft = RepeatDraft()
        assertEquals(RepeatTiming(null, eleven, 0, true), draft.timing(state, now))
        draft.choose(state, RepeatChoice(daily, eleven, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 20, 11, 0), state.dueAt)
        assertEquals(state.dueAt, state.remindAt)
        assertFalse(state.remindAuto)
        assertEquals(state.dueAt, draft.settle(state, now))
    }

    @Test
    fun aTimeThatHasPassedTodayStartsTomorrow() {
        val state = sheet()
        RepeatDraft().choose(state, RepeatChoice(daily, LocalTime.of(9, 0), 60), now)
        assertEquals(LocalDateTime.of(2026, 11, 21, 9, 0), state.dueAt)
        assertEquals(LocalDateTime.of(2026, 11, 21, 8, 0), state.remindAt)
    }

    @Test
    fun aSeasonStartsOnItsFirstDay() {
        val state = sheet()
        val winter = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10)))
        RepeatDraft().choose(state, RepeatChoice(winter, eleven, 0), now)
        assertEquals(LocalDateTime.of(2026, 12, 15, 11, 0), state.dueAt)
        assertEquals(state.dueAt, state.remindAt)
    }

    @Test
    fun aGivenDateStaysAndItsAutomaticReminderBecomesAtThisTime() {
        val state = sheet(givenDue)
        val draft = RepeatDraft()
        assertTrue(state.remindAuto)
        assertEquals(RepeatTiming(LocalDate.of(2026, 11, 25), LocalTime.of(15, 0), 0, true), draft.timing(state, now))
        draft.choose(state, RepeatChoice(daily, LocalTime.of(9, 0), 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 25, 9, 0), state.dueAt)
        assertEquals(state.dueAt, state.remindAt)
    }

    @Test
    fun aReminderSetByHandKeepsItsOffset() {
        val state = sheet(givenDue)
        val draft = RepeatDraft()
        draft.changeRemind(state, givenDue.minusMinutes(30))
        assertEquals(30, draft.timing(state, now).remindMinutesBefore)
        draft.choose(state, RepeatChoice(mondays, eleven, 30), now)
        assertEquals(LocalDateTime.of(2026, 11, 30, 11, 0), state.dueAt)
        assertEquals(LocalDateTime.of(2026, 11, 30, 10, 30), state.remindAt)
        draft.clear(state, now)
        assertEquals(LocalDateTime.of(2026, 11, 30, 10, 30), state.remindAt)
    }

    @Test
    fun theReminderFollowsALaterDueWithTheSameOffset() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(daily, eleven, 0), now)
        draft.changeDue(state, LocalDateTime.of(2026, 11, 28, 18, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 28, 18, 0), state.remindAt)
        draft.choose(state, RepeatChoice(daily, LocalTime.of(18, 0), 60), now)
        assertEquals(LocalDateTime.of(2026, 11, 28, 18, 0), state.dueAt)
        draft.changeDue(state, LocalDateTime.of(2026, 11, 29, 7, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 29, 6, 0), state.remindAt)
        assertFalse(state.remindAuto)
    }

    @Test
    fun aReminderClearedOrChangedByHandStaysThatWay() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(daily, eleven, 0), now)
        draft.changeRemind(state, null)
        draft.changeDue(state, LocalDateTime.of(2026, 11, 28, 18, 0), now)
        assertNull(state.remindAt)
        assertNull(draft.timing(state, now).remindMinutesBefore)
    }

    @Test
    fun aClearedDueComesBackAtTheChosenTimeWhenSaving() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(mondays, eleven, 60), now)
        draft.changeDue(state, null, now)
        assertNull(state.dueAt)
        assertNull(state.remindAt)
        val restored = roundTrip(draft)
        assertEquals(LocalDateTime.of(2026, 11, 23, 11, 0), restored.settle(state, now))
        assertEquals(LocalDateTime.of(2026, 11, 23, 11, 0), state.dueAt)
        assertEquals(LocalDateTime.of(2026, 11, 23, 10, 0), state.remindAt)
    }

    @Test
    fun changingTheRuleStartsAgainFromTodayWhenNoDateWasGiven() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(mondays, eleven, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 23, 11, 0), state.dueAt)
        assertNull(draft.timing(state, now).day)
        draft.choose(state, RepeatChoice(daily, eleven, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 20, 11, 0), state.dueAt)
    }

    @Test
    fun turningItOffRemovesWhatOnlyCameFromTheRepeat() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(daily, eleven, 60), now)
        draft.clear(state, now)
        assertNull(draft.rule)
        assertNull(state.dueAt)
        assertNull(state.remindAt)
        assertFalse(state.remindAuto)
        assertNull(draft.settle(state, now))
    }

    @Test
    fun turningItOffKeepsAGivenDueAndGivesItsAutomaticReminderBack() {
        val state = sheet(givenDue)
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(daily, LocalTime.of(15, 0), 0), now)
        draft.clear(state, now)
        assertEquals(givenDue, state.dueAt)
        assertEquals(givenDue.minusHours(1), state.remindAt)
        assertTrue(state.remindAuto)
    }

    @Test
    fun aReminderWithoutADueGetsOneAndKeepsItsDay() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.changeRemind(state, givenDue)
        assertEquals(RepeatTiming(LocalDate.of(2026, 11, 25), LocalTime.of(15, 0), 0, true), draft.timing(state, now))
        draft.choose(state, RepeatChoice(daily, LocalTime.of(15, 0), 0), now)
        assertEquals(givenDue, state.dueAt)
        assertEquals(givenDue, state.remindAt)
        draft.clear(state, now)
        assertNull(state.dueAt)
        assertEquals(givenDue, state.remindAt)
    }

    @Test
    fun theLateTodayDefaultStartsTomorrowMorning() {
        val late = LocalDateTime.of(2026, 11, 20, 23, 30)
        val state = TaskSheetState.forCreate(LocalDateTime.of(2026, 11, 20, 23, 59), late)
        val draft = RepeatDraft()
        val timing = draft.timing(state, late)
        assertEquals(LocalTime.of(9, 0), timing.time)
        draft.choose(state, RepeatChoice(daily, timing.time, timing.remindMinutesBefore), late)
        assertEquals(LocalDateTime.of(2026, 11, 21, 9, 0), state.dueAt)
        assertEquals(state.dueAt, draft.settle(state, late))
    }

    @Test
    fun recreationKeepsTheRuleAndWhereTheDatesCameFrom() {
        val state = sheet()
        val draft = RepeatDraft()
        draft.choose(state, RepeatChoice(mondays, eleven, 60), now)
        val restored = roundTrip(draft)
        assertEquals(mondays, restored.rule)
        assertEquals(RepeatTiming(null, eleven, 60, true), restored.timing(state, now))
        restored.changeDue(state, LocalDateTime.of(2026, 11, 30, 8, 0), now)
        assertEquals(LocalDateTime.of(2026, 11, 30, 7, 0), state.remindAt)

        val other = sheet()
        val second = RepeatDraft()
        second.choose(other, RepeatChoice(daily, eleven, 0), now)
        roundTrip(second).clear(other, now)
        assertNull(other.dueAt)
        assertNull(other.remindAt)
        assertNull(roundTrip(RepeatDraft()).rule)
    }
}
