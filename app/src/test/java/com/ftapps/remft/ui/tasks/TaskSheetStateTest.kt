package com.ftapps.remft.ui.tasks

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.SeriesTooDenseException
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2400dp")
class TaskSheetStateTest {
    @get:Rule
    val compose = createComposeRule()

    private val tasks = TestTasks()
    private val due: Instant = Instant.parse("2026-11-21T04:30:00Z")

    @After
    fun tearDown() {
        tasks.close()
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

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun settle(vm: TaskSheetViewModel) {
        val end = System.currentTimeMillis() + 10_000
        while (vm.state.value == SheetSave.Saving && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun theCreateSheetKeepsItsFieldsAndRepeatAcrossRecreation() {
        var closed = false
        val tester = restorable { TaskCreateSheet(onDismiss = { closed = true }, initialDue = LocalDateTime.of(2026, 11, 21, 10, 0)) }
        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").performTextReplacement("Pay rent")
        compose.onNodeWithTag("task-sheet-description").performTextReplacement("Before the 25th")
        compose.onNodeWithTag("task-sheet-urgent").performScrollTo().performClick()
        compose.onNodeWithTag("task-sheet-repeat").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("repeat-preset-monthly") == 1 }
        compose.onNodeWithTag("repeat-preset-monthly").performClick()
        compose.onNodeWithTag("repeat-save").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-repeat-summary") == 1 }

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").assertTextContains("Pay rent")
        compose.onNodeWithTag("task-sheet-repeat-summary", useUnmergedTree = true).performScrollTo().assertTextEquals("Every month on the 21st · no end")
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { closed && tasks.query("SELECT id FROM task_series").size == 1 }
        val first = tasks.query("SELECT * FROM tasks ORDER BY occurrence_date").first()
        assertEquals("Pay rent", first["title"])
        assertEquals("Before the 25th", first["description"])
        assertEquals("0", first["is_urgent"])
        assertEquals("2026-11-21T04:30:00.000Z", first["due_at"])
        assertEquals("2026-11-21T04:30:00.000Z", first["remind_at"])
    }

    @Test
    fun aClearedReminderStaysClearedWhenTheDueTimeChangesEvenAfterRecreation() {
        var closed = false
        val tester = restorable { TaskCreateSheet(onDismiss = { closed = true }, initialDue = LocalDateTime.of(2026, 11, 21, 10, 0)) }
        waitFor { compose.onAllNodesWithTagCount("task-sheet-remind-clear") == 1 }
        compose.onNodeWithTag("task-sheet-title").performTextReplacement("Pay rent")
        compose.onNodeWithTag("task-sheet-remind-clear").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-remind-clear") == 0 }

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("task-sheet-due-time") == 1 }
        compose.onNodeWithTag("task-sheet-due-time").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("time-picker-ok") == 1 }
        compose.onNodeWithText("PM").performClick()
        compose.onNodeWithTag("time-picker-ok").performClick()
        waitFor { compose.onAllNodesWithTagCount("time-picker-ok") == 0 }
        assertEquals(0, compose.onAllNodesWithTagCount("task-sheet-remind-clear"))
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { closed && tasks.query("SELECT id FROM tasks").size == 1 }
        val row = tasks.query("SELECT due_at, remind_at FROM tasks").single()
        assertEquals("2026-11-21T16:30:00.000Z", row["due_at"])
        assertNull(row["remind_at"])
    }

    @Test
    fun onlyAReminderClearedByHandStopsTheAutomaticOne() {
        val now = LocalDateTime.of(2026, 11, 20, 10, 0)
        val due = LocalDateTime.of(2026, 11, 21, 10, 0)
        val state = TaskSheetState.forCreate(due, now)
        assertEquals(due.minusHours(1), state.remindAt)
        state.changeDue(due.plusHours(2), now)
        assertEquals(due.plusHours(1), state.remindAt)
        state.changeDue(null, now)
        assertNull(state.remindAt)
        state.changeDue(due, now)
        assertEquals(due.minusHours(1), state.remindAt)

        state.changeRemindByHand(null)
        state.changeDue(due.plusHours(2), now)
        assertNull(state.remindAt)
        state.changeDue(null, now)
        state.changeDue(due, now)
        assertNull(state.remindAt)

        state.changeRemindByHand(due.minusMinutes(5))
        state.changeDue(due.plusHours(2), now)
        assertEquals(due.minusMinutes(5), state.remindAt)
        assertFalse(state.remindCleared)
    }

    @Test
    fun theInboxPlanSheetComesBackAfterRecreation() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Call the plumber", status = "inbox")) }
        val tester = restorable { InboxTasksScreen(bottomPadding = 0.dp, onOpenSettings = {}) }
        waitFor { compose.onAllNodesWithTagCount("capture-plan-$id") == 1 }
        compose.onNodeWithTag("capture-plan-$id").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").performTextReplacement("Call the plumber today")

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").assertTextContains("Call the plumber today")
    }

    @Test
    fun aHalfTypedChecklistItemSurvivesRecreation() {
        val id = runBlocking {
            tasks.repository.create(TaskDraft(title = "Trip")).also { tasks.repository.addChecklistItem(it, "Tickets") }
        }
        val item = tasks.query("SELECT id FROM checklist_items").single()["id"]!!
        val tester = restorable { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("checklist-menu-$item") == 1 }
        compose.onNodeWithTag("checklist-menu-$item").performScrollTo().performClick()
        compose.onNodeWithTag("checklist-edit-action-$item").performClick()
        compose.onNodeWithTag("checklist-edit-$item").performTextReplacement("Train tickets")

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("checklist-edit-$item") == 1 }
        compose.onNodeWithTag("checklist-edit-$item").assertTextContains("Train tickets")
        compose.onNodeWithTag("checklist-save-$item").performClick()
        waitFor { tasks.query("SELECT title FROM checklist_items").single()["title"] == "Train tickets" }
    }

    @Test
    fun anOpenDatePickerSurvivesRecreation() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Trip", dueAt = due)) }
        val tester = restorable { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("due-row-date") == 1 }
        compose.onNodeWithTag("due-row-date").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("date-picker-ok") == 1 }
        compose.onNode(hasText("28", substring = true) and hasText("November", substring = true)).performClick()

        tester.emulateSavedInstanceStateRestore()

        waitFor { compose.onAllNodesWithTagCount("date-picker-ok") == 1 }
        compose.onNodeWithTag("date-picker-ok").performClick()
        waitFor { tasks.query("SELECT due_at FROM tasks").single()["due_at"] == "2026-11-28T04:30:00.000Z" }
    }

    @Test
    fun aRepeatThatCannotBeBuiltSavesNothingAndSaysWhy() {
        val vm = TaskSheetViewModel(tasks.environment) { _, _, _ -> throw SeriesTooDenseException() }
        vm.create(TaskDraft(title = "Stretch", dueAt = due), RepeatRule(RepeatFreq.Daily), due)
        settle(vm)
        assertEquals(SheetSave.TooDense, vm.state.value)
        assertTrue(tasks.query("SELECT id FROM tasks").isEmpty())
        assertTrue(tasks.query("SELECT id FROM task_series").isEmpty())
    }

    @Test
    fun aRepeatingTaskIsCreatedTogetherWithItsSeries() {
        val vm = TaskSheetViewModel(tasks.environment)
        vm.create(TaskDraft(title = "Stretch", dueAt = due), RepeatRule(RepeatFreq.Weekly), due)
        settle(vm)
        assertEquals(SheetSave.Saved, vm.state.value)
        assertEquals(1, tasks.query("SELECT id FROM task_series").size)
        assertTrue(tasks.query("SELECT id FROM tasks WHERE series_id IS NOT NULL").size > 1)
    }
}
