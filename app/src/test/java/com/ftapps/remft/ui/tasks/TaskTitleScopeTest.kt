package com.ftapps.remft.ui.tasks

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2400dp")
class TaskTitleScopeTest {
    @get:Rule
    val compose = createComposeRule()

    private val tasks = TestTasks()
    private val due: Instant = Instant.parse("2026-11-21T04:30:00Z")
    private var shown by mutableStateOf(true)

    @After
    fun tearDown() {
        tasks.close()
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun startWeekly(): List<String> = runBlocking {
        val id = tasks.repository.create(TaskDraft(title = "Water the plants", dueAt = due))
        val seriesId = tasks.series.start(id, RepeatRule(RepeatFreq.Weekly), due)!!
        tasks.query("SELECT id FROM tasks WHERE series_id = '$seriesId' ORDER BY occurrence_date").map { it["id"]!! }
    }

    private fun titled(title: String): List<String> =
        tasks.query("SELECT id FROM tasks WHERE title = '$title' ORDER BY occurrence_date").map { it["id"]!! }

    private fun type(title: String) {
        compose.onNodeWithTag("task-title").performClick()
        compose.onNodeWithTag("task-title").performTextReplacement(title)
    }

    private fun openAndType(taskId: String, title: String) {
        compose.setContent {
            RemftTheme(darkTheme = false) {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) {
                    if (shown) TaskDetailScreen(taskId = taskId, onBack = { shown = false })
                }
            }
        }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 1 }
        type(title)
    }

    private fun tapElsewhere() {
        compose.onNodeWithTag("task-add-description").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
    }

    private fun cancelQuestion() {
        compose.onNodeWithTag("scope-cancel").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 0 }
    }

    private fun answerOnlyThisOne() {
        compose.onNodeWithTag("scope-this").performClick()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 0 }
    }

    private fun delete(answer: String) {
        compose.onNodeWithTag("task-delete").performClick()
        waitFor { compose.onAllNodesWithTagCount("occurrence-delete-scope") == 1 }
        compose.onNodeWithTag(answer).performClick()
        waitFor { compose.onAllNodesWithTagCount("task-title") == 0 }
        val undo = tasks.environment.undo
        undo.resolve(undo.current.value!!, undo = true)
    }

    private fun leave() {
        compose.runOnIdle { shown = false }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 0 }
    }

    private fun expectOnly(taskId: String, title: String) {
        waitFor { titled(title).isNotEmpty() }
        assertEquals(listOf(taskId), titled(title))
        assertEquals(1, tasks.query("SELECT id FROM task_series").size)
    }

    @Test
    fun leavingAfterCancellingRenamesOnlyThisOne() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        tapElsewhere()
        cancelQuestion()
        leave()
        expectOnly(target, "Water the ferns")
    }

    @Test
    fun leavingWithTheQuestionStillOpenRenamesOnlyThisOne() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        tapElsewhere()
        leave()
        expectOnly(target, "Water the ferns")
    }

    @Test
    fun aTitleTypedAgainAfterCancellingStillRenamesOnlyThisOne() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        tapElsewhere()
        cancelQuestion()
        type("Water the roses")
        leave()
        expectOnly(target, "Water the roses")
        assertEquals(emptyList<String>(), titled("Water the ferns"))
    }

    @Test
    fun aTitleCorrectedAfterAnsweringOnlyThisOneStaysOnThisOne() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        tapElsewhere()
        answerOnlyThisOne()
        waitFor { titled("Water the ferns") == listOf(target) }
        type("Water the roses")
        leave()
        expectOnly(target, "Water the roses")
    }

    @Test
    fun deletingOnlyThisOneWithAWaitingTitleAndUndoingRenamesNoOther() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        delete("delete-scope-this")
        expectOnly(target, "Water the ferns")
    }

    @Test
    fun deletingTheComingOnesWithAWaitingTitleAndUndoingRenamesNoOther() {
        val target = startWeekly()[1]
        openAndType(target, "Water the ferns")
        delete("delete-scope-future")
        expectOnly(target, "Water the ferns")
    }

    @Test
    fun leavingWithoutBeingAskedStillRenamesTheComingOnes() {
        val ids = startWeekly()
        openAndType(ids[1], "Water the ferns")
        leave()
        waitFor { titled("Water the ferns").isNotEmpty() }
        assertEquals(ids.drop(1), titled("Water the ferns"))
    }
}
