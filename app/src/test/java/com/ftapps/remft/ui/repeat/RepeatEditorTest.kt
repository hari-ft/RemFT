package com.ftapps.remft.ui.repeat

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.EditScope
import com.ftapps.remft.domain.repeat.RepeatBasis
import com.ftapps.remft.domain.repeat.RepeatEnd
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSeason
import com.ftapps.remft.domain.repeat.WeekdayPick
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.TaskCreateSheet
import com.ftapps.remft.ui.tasks.TaskDetailScreen
import com.ftapps.remft.ui.tasks.onAllNodesWithTagCount
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2400dp")
class RepeatEditorTest {
    @get:org.junit.Rule
    val compose = createComposeRule()

    private val tasks = TestTasks()
    private val anchor: LocalDate = LocalDate.of(2026, 11, 21)
    private val due: Instant = Instant.parse("2026-11-21T04:30:00Z")

    @After
    fun tearDown() {
        tasks.close()
    }

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            RemftTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) { content() }
            }
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun editor(
        initial: RepeatRule? = null,
        timing: RepeatTiming = RepeatTiming(anchor, LocalTime.of(10, 0), 0, isUrgent = true),
        now: LocalDateTime = LocalDateTime.of(2026, 11, 20, 10, 0),
        onSave: (RepeatChoice) -> Unit = {},
    ) = show {
        RepeatEditorContent(
            timing = timing,
            initial = initial,
            format = DateFormatId.System,
            now = now,
            onCancel = {},
            onSave = onSave,
        )
    }

    private fun sentence(text: String) = compose.onNodeWithTag("repeat-sentence").assertTextEquals(text)

    private fun rings(text: String) = compose.onNodeWithTag("repeat-when").assertTextEquals(text)

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun clock(hour: Int, minute: Int = 0): String =
        DateFormats.time(LocalDateTime.of(2026, 11, 20, hour, minute), DateFormatId.System)

    private fun pickSeasonDay(tag: String, month: Int, day: Int) {
        tap(tag)
        waitFor { compose.onAllNodesWithTagCount("$tag-dialog") == 1 }
        tap("$tag-month-$month")
        tap("$tag-day-$day")
        compose.onNodeWithTag("$tag-ok").performClick()
        waitFor { compose.onAllNodesWithTagCount("$tag-dialog") == 0 }
    }

    private fun open(row: String) {
        tap("repeat-row-$row")
        compose.waitForIdle()
    }

    private fun value(row: String, text: String) =
        compose.onNodeWithTag("repeat-row-$row-value", useUnmergedTree = true).assertTextEquals(text)

    private fun next(text: String, line: Int = 0) = compose.onNodeWithTag("repeat-next-$line").assertTextEquals(text)

    private fun day(iso: String): String = LocalDate.parse(iso).let {
        "${it.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase)} ${DateFormats.date(it.atStartOfDay(), DateFormatId.System)}".replace(' ', '\u00A0')
    }

    private fun nextDays(vararg days: String) = next("Next: ${days.joinToString(" · ", transform = ::day)}")

    private fun pickWinter() {
        tap("repeat-preset-daily")
        open("dates")
        tap("repeat-season-on")
        pickSeasonDay("repeat-season-from", 12, 15)
        pickSeasonDay("repeat-season-to", 1, 10)
    }

    @Test
    fun presetsChangeTheSentence() {
        var saved: RepeatRule? = null
        editor { saved = it.rule }
        sentence("Every month on the 21st · no end")
        compose.onNodeWithTag("repeat-preset-weekly").performClick()
        sentence("Every week on Saturday · no end")
        compose.onNodeWithTag("repeat-preset-daily").performClick()
        sentence("Every day · no end")
        compose.onNodeWithTag("repeat-preset-yearly").performClick()
        sentence("Every year on 21 November · no end")
        compose.onNodeWithTag("repeat-preset-weekly").performClick()
        compose.onNodeWithTag("repeat-save").assertIsEnabled().performClick()
        assertEquals(RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SA"))), saved)
    }

    @Test
    fun everyThirdMonthNamesItsMonthsAndItsNextDates() {
        var saved: RepeatRule? = null
        editor { saved = it.rule }
        nextDays("2026-11-21", "2026-12-21", "2027-01-21")
        compose.onNodeWithTag("repeat-interval").performTextReplacement("3")
        sentence("Quarterly on the 21st (Feb, May, Aug, Nov) · no end")
        nextDays("2026-11-21", "2027-02-21", "2027-05-21")
        value("on", "The 21st · Feb, May, Aug, Nov")
        open("on")
        assertEquals(1, compose.onAllNodesWithTagCount("repeat-months"))
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(listOf(2, 5, 8, 11), saved?.byMonth)
        assertEquals(listOf(21), saved?.byMonthDay)
    }

    @Test
    fun theRowsShowTheirValuesAndOpenOneAtATime() {
        editor()
        value("on", "The 21st")
        value("dates", "All year")
        value("time", clock(10))
        value("ends", "Never")
        value("next", "On a schedule")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-day-21"))
        open("on")
        assertEquals(1, compose.onAllNodesWithTagCount("repeat-day-21"))
        open("ends")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-day-21"))
        tap("repeat-end-count")
        value("ends", "After 10 times")
        open("ends")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-end-count"))
        tap("repeat-preset-daily")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-row-on"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun aRowThatGrowsStaysInViewOnASmallScreen() {
        editor()
        open("ends")
        compose.onNodeWithTag("repeat-end-count").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("repeat-count").assertIsDisplayed()
        val field = compose.onNodeWithTag("repeat-count").fetchSemanticsNode()
        assertEquals(field.size.height.toFloat(), field.boundsInRoot.height, 1f)
    }

    @Test
    fun theNumberStaysWhenTheUnitChanges() {
        var saved: RepeatRule? = null
        editor { saved = it.rule }
        compose.onNodeWithTag("repeat-interval").performTextReplacement("2")
        tap("repeat-preset-weekly")
        compose.onNodeWithTag("repeat-interval").assertTextContains("2")
        sentence("Every 2 weeks on Saturday · no end")
        tap("repeat-preset-weekdays")
        sentence("Every 2 weeks on weekdays · no end")
        tap("repeat-preset-weekdays")
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(RepeatRule(RepeatFreq.Weekly, interval = 2, byWeekday = listOf(WeekdayPick("SA"))), saved)
    }

    @Test
    fun afterCompletionTakesDatesAnEndATimeAndARing() {
        var saved: RepeatChoice? = null
        editor { saved = it }
        open("next")
        tap("repeat-basis-completion")
        sentence("1 month after completion · no end")
        value("next", "After completion")
        next("If you complete it today: ${day("2026-12-20")}")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-preset-yearly"))
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-row-on"))
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("3")
        tap("repeat-preset-weekly")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-weekday-MO"))
        sentence("3 weeks after completion · no end")
        open("dates")
        tap("repeat-season-on")
        pickSeasonDay("repeat-season-from", 12, 15)
        pickSeasonDay("repeat-season-to", 1, 10)
        sentence("3 weeks after completion, 15 Dec to 10 Jan · no end")
        next("If you complete it today: ${day("2026-12-15")}")
        open("time")
        tap("repeat-ring-before")
        rings("Rings at ${clock(9)} and ${clock(10)}")
        open("ends")
        tap("repeat-end-count")
        compose.onNodeWithTag("repeat-count").performScrollTo().performTextReplacement("4")
        compose.onNodeWithTag("repeat-save").performClick()
        val rule = RepeatRule(
            RepeatFreq.Weekly,
            interval = 3,
            end = RepeatEnd.Count(4),
            basis = RepeatBasis.Completion,
            season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10)),
        )
        assertEquals(RepeatChoice(rule, LocalTime.of(10, 0), 60), saved)
    }

    @Test
    fun aMonthlyRepeatCanBeLimitedToDatesToo() {
        var saved: RepeatRule? = null
        editor { saved = it.rule }
        open("dates")
        tap("repeat-season-on")
        pickSeasonDay("repeat-season-from", 12, 1)
        pickSeasonDay("repeat-season-to", 2, 28)
        value("dates", "1 Dec to 28 Feb")
        sentence("Every month on the 21st, 1 Dec to 28 Feb · no end")
        nextDays("2026-12-21", "2027-01-21", "2027-02-21")
        tap("repeat-preset-yearly")
        next("No upcoming dates")
        compose.onNodeWithTag("repeat-save").assertIsNotEnabled()
        open("on")
        tap("repeat-month-1")
        nextDays("2027-01-21", "2028-01-21", "2029-01-21")
        compose.onNodeWithTag("repeat-save").assertIsEnabled().performClick()
        assertEquals(
            RepeatRule(
                RepeatFreq.Yearly,
                byMonthDay = listOf(21),
                byMonth = listOf(1, 11),
                season = RepeatSeason(MonthDay.of(12, 1), MonthDay.of(2, 28)),
            ),
            saved,
        )
    }

    @Test
    fun weekdayChipsAndIntervalAreAlwaysThere() {
        var saved: RepeatRule? = null
        editor(RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SA")))) { saved = it.rule }
        compose.onNodeWithTag("repeat-weekday-SA").assertIsSelected().assertContentDescriptionEquals("Saturday")
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("2")
        compose.onNodeWithTag("repeat-weekday-MO").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(RepeatRule(RepeatFreq.Weekly, interval = 2, byWeekday = listOf(WeekdayPick("MO"), WeekdayPick("SA"))), saved)
    }

    @Test
    fun everyDayBetweenTwoDaysOfTheYearAtEleven() {
        var saved: RepeatChoice? = null
        editor(
            timing = RepeatTiming(null, LocalTime.of(11, 0), 0, isUrgent = true),
            now = LocalDateTime.of(2026, 12, 30, 12, 27),
        ) { saved = it }
        pickWinter()
        compose.onNodeWithTag("repeat-season-from").assertTextContains("15 Dec")
        compose.onNodeWithTag("repeat-season-to").assertTextContains("10 Jan")
        compose.onNodeWithTag("repeat-season-hint").assertTextEquals("These days apply every year")
        value("dates", "15 Dec to 10 Jan")
        value("time", clock(11))
        sentence("Every day, 15 Dec to 10 Jan · no end")
        rings("Rings at ${clock(11)}")
        next("Next: 31 Dec 2026 to 10 Jan 2027 · 11 times")
        next("Then: 15 Dec 2027 to 10 Jan 2028 · 27 times", line = 1)
        compose.onNodeWithTag("repeat-save").performClick()
        val winter = RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10)))
        assertEquals(RepeatChoice(winter, LocalTime.of(11, 0), 0), saved)
    }

    @Test
    fun aSeasonOpensAsSavedAndAllYearRemovesIt() {
        var saved: RepeatRule? = null
        val season = RepeatSeason(MonthDay.of(6, 1), MonthDay.of(9, 30))
        editor(RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SA")), season = season)) { saved = it.rule }
        open("dates")
        compose.onNodeWithTag("repeat-season-on").assertIsSelected()
        sentence("Every week on Saturday, 1 Jun to 30 Sep · no end")
        tap("repeat-season-off")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-season-from"))
        sentence("Every week on Saturday · no end")
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SA"))), saved)
    }

    @Test
    fun aSeasonDayFollowsTheLengthOfItsMonth() {
        editor(RepeatRule(RepeatFreq.Daily, season = RepeatSeason(MonthDay.of(1, 31), MonthDay.of(4, 30))))
        open("dates")
        tap("repeat-season-from")
        waitFor { compose.onAllNodesWithTagCount("repeat-season-from-dialog") == 1 }
        compose.onNodeWithTag("repeat-season-from-day-31").assertIsSelected()
        tap("repeat-season-from-month-2")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-season-from-day-30"))
        compose.onNodeWithTag("repeat-season-from-day-29").assertIsSelected()
        compose.onNodeWithTag("repeat-season-from-ok").performClick()
        waitFor { compose.onAllNodesWithTagCount("repeat-season-from-dialog") == 0 }
        compose.onNodeWithTag("repeat-season-from").assertTextContains("29 Feb")
    }

    @Test
    fun severalDaysOfTheMonthAndSeveralMonths() {
        var saved: RepeatRule? = null
        editor { saved = it.rule }
        open("on")
        compose.onNodeWithTag("repeat-day-21").assertIsSelected().assertContentDescriptionEquals("Day 21")
        compose.onNodeWithTag("repeat-day-1").assertIsNotSelected()
        tap("repeat-day-1")
        tap("repeat-day-last")
        sentence("Every month on the 1st, the 21st, the last day · no end")
        tap("repeat-day-21")
        sentence("Every month on the 1st, the last day · no end")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-month-2"))
        compose.onNodeWithTag("repeat-preset-yearly").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-month-11").assertIsSelected().assertContentDescriptionEquals("November")
        tap("repeat-month-2")
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(RepeatRule(RepeatFreq.Yearly, byMonth = listOf(2, 11), byMonthDay = listOf(1, -1)), saved)
        tap("repeat-month-2")
        tap("repeat-month-11")
        compose.onNodeWithTag("repeat-month-11").assertIsSelected()
    }

    @Test
    fun theDay31SaysWhatShortMonthsDo() {
        editor()
        open("on")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-clamp-hint"))
        tap("repeat-day-31")
        compose.onNodeWithTag("repeat-clamp-hint").assertTextEquals("In short months this moves to the last day")
    }

    @Test
    fun anUrgentTaskCanAlsoRingAnHourBefore() {
        var saved: RepeatChoice? = null
        editor { saved = it }
        open("time")
        compose.onNodeWithTag("repeat-ring-at").assertIsSelected().assertTextEquals("At this time")
        rings("Rings at ${clock(10)}")
        assertEquals(0, compose.onAllNodesWithTagCount("repeat-ring-keep"))
        compose.onNodeWithTag("repeat-ring-before").assertTextEquals("Also 1 hour before")
        tap("repeat-ring-before")
        rings("Rings at ${clock(9)} and ${clock(10)}")
        compose.onNodeWithTag("repeat-save").performClick()
        value("time", "${clock(10)} · Also 1 hour before")
        assertEquals(60, saved?.remindMinutesBefore)
    }

    @Test
    fun aNormalTaskRingsOnceAndKeepsItsOwnReminder() {
        var saved: RepeatChoice? = null
        editor(timing = RepeatTiming(anchor, LocalTime.of(10, 0), 30, isUrgent = false)) { saved = it }
        value("time", "${clock(10)} · 30 min before")
        open("time")
        compose.onNodeWithTag("repeat-ring-keep").assertIsSelected().assertTextEquals("30 min before")
        rings("Rings at ${clock(9, 30)}")
        compose.onNodeWithTag("repeat-ring-before").assertTextEquals("1 hour before")
        tap("repeat-ring-before")
        rings("Rings at ${clock(9)}")
        tap("repeat-ring-at")
        rings("Rings at ${clock(10)}")
        tap("repeat-ring-keep")
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(30, saved?.remindMinutesBefore)
    }

    @Test
    fun aRingOnTheDayBeforeSaysSo() {
        editor(timing = RepeatTiming(anchor, LocalTime.of(0, 30), 60, isUrgent = true))
        rings("Rings at ${clock(23, 30)} the day before and ${clock(0, 30)}")
    }

    @Test
    fun scopeDialogPreselectsByEditKind() {
        var picked: EditScope? = null
        show(dark = true) { SeriesScopeDialog(isDateEdit = true, onDismiss = {}, onApply = { picked = it }) }
        compose.onNodeWithTag("scope-this").assertIsSelected()
        compose.onNodeWithTag("scope-apply").performClick()
        assertEquals(EditScope.This, picked)
    }

    private fun startSeries(): Pair<String, String> = runBlocking {
        val id = tasks.repository.create(TaskDraft(title = "Water the plants", dueAt = due, priority = "high"))
        id to tasks.series.start(id, RepeatRule(RepeatFreq.Weekly), due)!!
    }

    private fun occurrenceIds(seriesId: String): List<String> =
        tasks.query("SELECT id FROM tasks WHERE series_id = '$seriesId' ORDER BY occurrence_date").map { it["id"]!! }

    @Test
    fun detailEditOnAnOccurrenceAsksForTheScope() {
        val (_, seriesId) = startSeries()
        val target = occurrenceIds(seriesId)[2]
        show { TaskDetailScreen(taskId = target, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-summary") == 1 }
        compose.onNodeWithTag("repeat-summary", useUnmergedTree = true).assertTextEquals("Every week on Saturday · no end")
        compose.onNodeWithTag("priority-dropdown").performClick()
        compose.onNodeWithTag("priority-dropdown-low").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-future").assertIsSelected()
        compose.onNodeWithTag("scope-all").performClick()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE priority = 'low'").size == occurrenceIds(seriesId).size }
        assertEquals(1, tasks.query("SELECT id FROM task_series").size)
    }

    @Test
    fun deletingAnOccurrenceAsksAndThisAndFutureStopsTheSeries() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        var back = false
        show { TaskDetailScreen(taskId = ids[3], onBack = { back = true }) }
        waitFor { compose.onAllNodesWithTagCount("task-delete") == 1 }
        compose.onNodeWithTag("task-delete").performClick()
        waitFor { compose.onAllNodesWithTagCount("occurrence-delete-scope") == 1 }
        compose.onNodeWithTag("delete-scope-future").performClick()
        waitFor { back && tasks.query("SELECT id FROM task_series").isEmpty() }
        assertEquals(3, tasks.query("SELECT id FROM tasks").size)
    }

    @Test
    fun turningRepeatOnInDetailCreatesTheSeries() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Stretch", dueAt = due)) }
        show { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-switch") == 1 }
        compose.onNodeWithTag("repeat-switch").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-daily") == 1 }
        compose.onNodeWithTag("repeat-preset-daily").performClick()
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT id FROM task_series").size == 1 }
        waitFor { tasks.query("SELECT id FROM tasks").size == 365 }
        waitFor { compose.onAllNodesWithTagCount("repeat-summary") == 1 }
        val rows = tasks.query("SELECT due_at, remind_at FROM tasks")
        assertTrue(rows.all { it["due_at"]!!.endsWith("T04:30:00.000Z") && it["remind_at"] == null })
    }

    @Test
    fun turningRepeatOnForATaskWithoutADateStartsTodayWithoutAnExtraReminder() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Stretch")) }
        show { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-switch") == 1 }
        tap("repeat-switch")
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-daily") == 1 }
        tap("repeat-preset-daily")
        rings("Rings at ${clock(11)}")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT id FROM task_series").size == 1 }
        waitFor { tasks.query("SELECT id FROM tasks").size > 1 }
        val first = tasks.query("SELECT * FROM tasks WHERE id = '$id'").single()
        assertEquals("2026-11-20T05:30:00.000Z", first["due_at"])
        assertEquals(null, first["remind_at"])
    }

    @Test
    fun theChosenRingReplacesTheReminderOfTheTaskAndItsRepeats() {
        val id = runBlocking {
            tasks.repository.create(TaskDraft(title = "Stretch", dueAt = due, remindAt = due.minusSeconds(3600), isUrgent = true))
        }
        show { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-switch") == 1 }
        tap("repeat-switch")
        waitFor { compose.onAllNodesWithTagCount("repeat-row-time") == 1 }
        open("time")
        compose.onNodeWithTag("repeat-ring-before").assertIsSelected()
        tap("repeat-ring-at")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT id FROM task_series").size == 1 }
        waitFor { tasks.query("SELECT id FROM tasks").size > 1 }
        assertTrue(tasks.query("SELECT due_at, remind_at FROM tasks").all { it["due_at"] == it["remind_at"] })
    }

    @Test
    fun changingTheTimeOfASeriesMovesItsComingDaysAndKeepsTheRule() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        val rule = tasks.query("SELECT rule_json FROM task_series").single()["rule_json"]
        show { TaskDetailScreen(taskId = ids[1], onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-row-time") == 1 }
        open("time")
        compose.onNodeWithTag("repeat-time").assertTextEquals(clock(10))
        compose.onNodeWithTag("repeat-weekday-SA").assertIsSelected()
        tap("repeat-time")
        waitFor { compose.onAllNodesWithTagCount("time-picker-ok") == 1 }
        compose.onNodeWithText("PM").performClick()
        compose.onNodeWithTag("time-picker-ok").performClick()
        waitFor { compose.onAllNodesWithTagCount("time-picker-ok") == 0 }
        rings("Rings at ${clock(22)}")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT due_at FROM tasks").all { it["due_at"]!!.endsWith("T16:30:00.000Z") } }
        assertEquals(ids, occurrenceIds(seriesId))
        val series = tasks.query("SELECT rule_json, anchor_at FROM task_series").single()
        assertEquals(rule, series["rule_json"])
        assertEquals("2026-11-21T16:30:00.000Z", series["anchor_at"])
    }

    @Test
    fun whenTheNewRuleLeavesOutTheOpenDayThePageMovesToTheNextOne() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        show { TaskDetailScreen(taskId = ids[1], onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-weekday-SU") == 1 }
        tap("repeat-weekday-SU")
        tap("repeat-weekday-SA")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE id = '${ids[1]}'").isEmpty() }
        waitFor { compose.onAllNodesWithTagCount("repeat-summary") == 1 }
        compose.onNodeWithTag("repeat-summary", useUnmergedTree = true).assertTextEquals("Every week on Sunday · no end")
        assertEquals(0, compose.onAllNodesWithTagCount("task-not-found"))
        compose.onNodeWithTag("task-complete").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE status = 'completed'").size == 1 }
        assertEquals("2026-11-29", tasks.query("SELECT occurrence_date FROM tasks WHERE status = 'completed'").single()["occurrence_date"])
    }

    @Test
    fun whenTheNewRuleLeavesNothingOpenThePageCloses() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        var back = false
        show { TaskDetailScreen(taskId = ids[0], onBack = { back = true }) }
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-yearly") == 1 }
        tap("repeat-preset-yearly")
        compose.onNodeWithTag("repeat-interval").performTextReplacement("9")
        open("on")
        tap("repeat-month-3")
        tap("repeat-month-11")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { back }
        assertEquals(0, compose.onAllNodesWithTagCount("task-not-found"))
    }

    @Test
    fun anOldRepeatGivenTenTimesCountsTenDaysFromToday() {
        val start = Instant.parse("2026-09-01T04:30:00Z")
        val (id, seriesId) = runBlocking {
            val id = tasks.repository.create(TaskDraft(title = "Water the plants", dueAt = start))
            id to tasks.series.start(id, RepeatRule(RepeatFreq.Daily), start)!!
        }
        val open = tasks.query("SELECT id FROM tasks WHERE occurrence_date = '2026-11-25'").single()["id"]!!
        show { TaskDetailScreen(taskId = open, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-row-ends") == 1 }
        open("ends")
        tap("repeat-end-count")
        next("Next: ${day("2026-11-20")} · ${day("2026-11-21")} · ${day("2026-11-22")}")
        compose.onNodeWithTag("repeat-count-hint").assertTextEquals("Counted from today. Each day counts once, however often it rings")
        compose.onNodeWithTag("repeat-save").assertIsEnabled().performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE occurrence_date >= '2026-11-20'").size == 10 }
        assertEquals("2026-11-29", tasks.query("SELECT max(occurrence_date) AS last FROM tasks WHERE series_id = '$seriesId'").single()["last"])
        assertEquals(1, tasks.query("SELECT id FROM tasks WHERE id = '$id'").size)
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        compose.onNodeWithTag("repeat-summary", useUnmergedTree = true).assertTextEquals("Every day · 10 times")
    }

    @Test
    fun aCountedRepeatShowsAndKeepsItsDaysLeft() {
        val start = Instant.parse("2026-11-16T04:30:00Z")
        runBlocking {
            val id = tasks.repository.create(TaskDraft(title = "Stretch", dueAt = start))
            tasks.series.start(id, RepeatRule(RepeatFreq.Daily, end = RepeatEnd.Count(10)), start)!!
        }
        val open = tasks.query("SELECT id FROM tasks WHERE occurrence_date = '2026-11-22'").single()["id"]!!
        val rule = tasks.query("SELECT rule_json FROM task_series").single()["rule_json"]
        show { TaskDetailScreen(taskId = open, onBack = {}) }
        waitFor { compose.onAllNodes(hasText("Every day · 6 times left"), useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-row-ends") == 1 }
        value("ends", "After 6 times")
        open("time")
        tap("repeat-ring-before")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE remind_at IS NOT NULL").size == 6 }
        assertEquals(rule, tasks.query("SELECT rule_json FROM task_series").single()["rule_json"])
        assertEquals("2026-11-25", tasks.query("SELECT max(occurrence_date) AS last FROM tasks").single()["last"])
    }

    @Test
    fun aNewTaskCanRingEveryWinterMorning() {
        var closed = false
        show { TaskCreateSheet(onDismiss = { closed = true }) }
        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").performTextReplacement("Light the lamp")
        tap("task-sheet-repeat")
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-daily") == 1 }
        pickWinter()
        rings("Rings at ${clock(11)}")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat-summary") == 1 }
        compose.onNodeWithTag("task-sheet-repeat-summary", useUnmergedTree = true).assertTextEquals("Every day, 15 Dec to 10 Jan · no end")
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { closed && tasks.query("SELECT id FROM task_series").size == 1 }
        val rows = tasks.query("SELECT due_at, remind_at FROM tasks ORDER BY due_at")
        assertEquals(27, rows.size)
        assertEquals("2026-12-15T05:30:00.000Z", rows.first()["due_at"])
        assertEquals("2027-01-10T05:30:00.000Z", rows.last()["due_at"])
        assertTrue(rows.all { it["remind_at"] == it["due_at"] })
    }

    @Test
    fun turningRepeatOffInTheNewTaskSheetRemovesItsDateAndReminder() {
        show { TaskCreateSheet(onDismiss = {}) }
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat") == 1 }
        tap("task-sheet-repeat")
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-daily") == 1 }
        tap("repeat-preset-daily")
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat-summary") == 1 }
        assertEquals(1, compose.onAllNodesWithTagCount("task-sheet-due-clear"))
        assertEquals(1, compose.onAllNodesWithTagCount("task-sheet-remind-clear"))
        tap("task-sheet-repeat")
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat-summary") == 0 }
        assertEquals(0, compose.onAllNodesWithTagCount("task-sheet-due-clear"))
        assertEquals(0, compose.onAllNodesWithTagCount("task-sheet-remind-clear"))
    }

    @Test
    fun createSheetRepeatCreatesASeriesForTheNewTask() {
        var closed = false
        show { TaskCreateSheet(onDismiss = { closed = true }, initialDue = LocalDateTime.of(2026, 11, 21, 10, 0)) }
        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").performTextReplacement("Pay rent")
        compose.onNodeWithTag("task-sheet-repeat").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-monthly") == 1 }
        compose.onNodeWithTag("repeat-preset-monthly").performClick()
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat-summary") == 1 }
        compose.onNodeWithTag("task-sheet-repeat-summary", useUnmergedTree = true).assertTextEquals("Every month on the 21st · no end")
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { closed && tasks.query("SELECT id FROM task_series").size == 1 }
        val rows = tasks.query("SELECT * FROM tasks ORDER BY occurrence_date")
        assertTrue(rows.size in 12..13)
        assertTrue(rows.all { it["title"] == "Pay rent" && it["occurrence_date"]!!.endsWith("-21") })
    }

    @Test
    fun typingARepeatingTitleWaitsForFocusLossAndCancelKeepsTheEdit() {
        val (_, seriesId) = startSeries()
        val target = occurrenceIds(seriesId)[1]
        show { TaskDetailScreen(taskId = target, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 1 }
        compose.onNodeWithTag("task-title").performClick()
        compose.onNodeWithTag("task-title").performTextReplacement("Water the ferns")
        compose.mainClock.advanceTimeBy(3_000)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTagCount("series-scope-dialog"))
        assertEquals(0, tasks.query("SELECT id FROM tasks WHERE title = 'Water the ferns'").size)

        compose.onNodeWithTag("task-add-description").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-cancel").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 0 }
        compose.onNodeWithTag("task-title").assertTextEquals("Water the ferns")
        assertEquals(0, tasks.query("SELECT id FROM tasks WHERE title = 'Water the ferns'").size)

        compose.onNodeWithTag("task-title").performClick()
        compose.onNodeWithTag("task-description").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-all").performClick()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE title = 'Water the ferns'").size == occurrenceIds(seriesId).size }
    }

    @Test
    fun anInvalidIntervalOrCountDisablesSaveInsteadOfSavingTheOldNumber() {
        editor(RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SA"))))
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("0")
        compose.onNodeWithTag("repeat-save").assertIsNotEnabled()
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("")
        compose.onNodeWithTag("repeat-save").assertIsNotEnabled()
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("2")
        compose.onNodeWithTag("repeat-save").assertIsEnabled()
        open("ends")
        compose.onNodeWithTag("repeat-end-count").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-count").performScrollTo().performTextReplacement("0")
        compose.onNodeWithTag("repeat-save").assertIsNotEnabled()
        compose.onNodeWithTag("repeat-end-never").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-save").assertIsEnabled()
    }

    private fun restorable(content: @Composable () -> Unit): StateRestorationTester {
        val tester = StateRestorationTester(compose)
        tester.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) { content() }
            }
        }
        return tester
    }

    private fun restorableEditor(onSave: (RepeatChoice) -> Unit): StateRestorationTester {
        val timing = RepeatTiming(anchor, LocalTime.of(10, 0), 0, isUrgent = true)
        val now = LocalDateTime.of(2026, 11, 20, 10, 0)
        return restorable { RepeatEditorContent(timing, null, DateFormatId.System, now, onCancel = {}, onSave = onSave) }
    }

    @Test
    fun theEditedRepeatSurvivesRecreation() {
        var saved: RepeatChoice? = null
        val tester = restorableEditor { saved = it }
        pickWinter()
        compose.onNodeWithTag("repeat-interval").performScrollTo().performTextReplacement("3")
        open("time")
        tap("repeat-ring-before")
        open("ends")
        tap("repeat-end-count")

        tester.emulateSavedInstanceStateRestore()

        compose.onNodeWithTag("repeat-end-count").assertIsSelected()
        compose.onNodeWithTag("repeat-interval").performScrollTo().assertTextContains("3")
        compose.onNodeWithTag("repeat-save").performClick()
        val winter = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(1, 10))
        assertEquals(RepeatChoice(RepeatRule(RepeatFreq.Daily, interval = 3, end = RepeatEnd.Count(10), season = winter), LocalTime.of(10, 0), 60), saved)
    }

    @Test
    fun anOpenSeasonPickerSurvivesRecreation() {
        var saved: RepeatChoice? = null
        val tester = restorableEditor { saved = it }
        tap("repeat-preset-daily")
        open("dates")
        tap("repeat-season-on")
        tap("repeat-season-from")
        waitFor { compose.onAllNodesWithTagCount("repeat-season-from-dialog") == 1 }
        tap("repeat-season-from-month-12")
        tap("repeat-season-from-day-15")

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("repeat-season-from-dialog") == 1 }
        compose.onNodeWithTag("repeat-season-from-ok").performClick()
        waitFor { compose.onAllNodesWithTagCount("repeat-season-from-dialog") == 0 }
        compose.onNodeWithTag("repeat-save").performClick()
        assertEquals(MonthDay.of(12, 15), saved?.rule?.season?.from)
    }

    @Test
    fun theRepeatScreenOfASeriesReopensWithItsEditsAfterRecreation() {
        val (_, seriesId) = startSeries()
        val target = occurrenceIds(seriesId)[1]
        val tester = restorable { TaskDetailScreen(taskId = target, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("repeat-change") == 1 }
        tap("repeat-change")
        waitFor { compose.onAllNodesWithTagCount("repeat-weekday-MO") == 1 }
        tap("repeat-weekday-MO")

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("repeat-weekday-MO") == 1 }
        compose.onNodeWithTag("repeat-weekday-MO").assertIsSelected()
        compose.onNodeWithTag("repeat-weekday-SA").assertIsSelected()
        assertEquals(1, compose.onAllNodesWithTagCount("repeat-off"))
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { tasks.query("SELECT rule_json FROM task_series").single()["rule_json"]!!.contains("MO") }
    }

    @Test
    fun theQuestionAboutAnEditSurvivesRecreationAndStillApplies() {
        val (_, seriesId) = startSeries()
        val target = occurrenceIds(seriesId)[2]
        val tester = restorable { TaskDetailScreen(taskId = target, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("priority-dropdown") == 1 }
        compose.onNodeWithTag("priority-dropdown").performClick()
        compose.onNodeWithTag("priority-dropdown-low").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-all").performClick()

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-all").assertIsSelected()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE priority = 'low'").size == occurrenceIds(seriesId).size }
        assertEquals(0, compose.onAllNodesWithTagCount("series-scope-dialog"))
    }

    @Test
    fun aRenameQuestionAnsweredAfterRecreationStillRenamesTheComingOnes() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        val tester = restorable { TaskDetailScreen(taskId = ids[1], onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 1 }
        compose.onNodeWithTag("task-title").performClick()
        compose.onNodeWithTag("task-title").performTextReplacement("Water the ferns")
        compose.onNodeWithTag("task-add-description").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-future").assertIsSelected()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { tasks.query("SELECT id FROM tasks WHERE title = 'Water the ferns'").size == ids.size - 1 }
    }

    @Test
    fun theDeleteQuestionSurvivesRecreationAndStillLeavesThePage() {
        val (_, seriesId) = startSeries()
        val ids = occurrenceIds(seriesId)
        val backs = mutableListOf<Int>()
        var visit = 0
        val tester = restorable {
            val current = remember { ++visit }
            TaskDetailScreen(taskId = ids[3], onBack = { backs += current })
        }
        waitFor { compose.onAllNodesWithTagCount("task-delete") == 1 }
        compose.onNodeWithTag("task-delete").performClick()
        waitFor { compose.onAllNodesWithTagCount("occurrence-delete-scope") == 1 }

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("occurrence-delete-scope") == 1 }
        compose.onNodeWithTag("delete-scope-future").performClick()
        waitFor { backs.isNotEmpty() && tasks.query("SELECT id FROM task_series").isEmpty() }
        assertEquals(listOf(visit), backs)
        assertEquals(2, visit)
        assertEquals(3, tasks.query("SELECT id FROM tasks").size)
    }

    @Test
    @Config(qualifiers = "w804dp-h360dp-land")
    fun everyScopeChoiceCanBeReachedOnAShortScreen() {
        show { SeriesScopeDialog(isDateEdit = false, onDismiss = {}, onApply = {}) }
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        compose.onNodeWithTag("scope-all").performScrollTo().assertIsDisplayed()
    }
}
