package com.ftapps.remft.ui.tasks

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2400dp")
class TaskTitleRotationTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val tasks = TestTasks()
    private val due: Instant = Instant.parse("2026-11-21T04:30:00Z")
    private var shown by mutableStateOf(true)
    private lateinit var scenario: ActivityScenario<ComponentActivity>

    @Before
    fun setUp() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
    }

    @After
    fun tearDown() {
        scenario.close()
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

    private fun show(taskId: String) {
        scenario.onActivity { activity ->
            activity.setContent {
                RemftTheme(darkTheme = false) {
                    CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) {
                        if (shown) TaskDetailScreen(taskId = taskId, onBack = {})
                    }
                }
            }
        }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 1 }
    }

    private fun rotate(taskId: String) {
        scenario.recreate()
        show(taskId)
    }

    private fun type(title: String) {
        compose.onNodeWithTag("task-title").performClick()
        compose.onNodeWithTag("task-title").performTextReplacement(title)
    }

    private fun tapElsewhere() {
        compose.onNodeWithTag("task-add-description").performScrollTo().performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
    }

    private fun answer(scope: String) {
        compose.onNodeWithTag("scope-$scope").performClick()
        compose.onNodeWithTag("scope-apply").performClick()
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 0 }
    }

    private fun leave() {
        compose.runOnIdle { shown = false }
        waitFor { compose.onAllNodesWithTagCount("task-title") == 0 }
    }

    @Test
    fun rotatingWithAWaitingTitleKeepsItAndRenamesNoOther() {
        val target = startWeekly()[1]
        show(target)
        type("Water the ferns")
        rotate(target)
        compose.onNodeWithTag("task-title").assertTextContains("Water the ferns")
        leave()
        waitFor { titled("Water the ferns").isNotEmpty() }
        assertEquals(listOf(target), titled("Water the ferns"))
    }

    @Test
    fun aTitleCorrectedAfterOnlyThisOneStaysOnThisOneAcrossARotation() {
        val target = startWeekly()[1]
        show(target)
        type("Water the ferns")
        tapElsewhere()
        answer("this")
        waitFor { titled("Water the ferns") == listOf(target) }
        type("Water the roses")
        rotate(target)
        leave()
        waitFor { titled("Water the roses").isNotEmpty() }
        assertEquals(listOf(target), titled("Water the roses"))
    }

    @Test
    fun theQuestionSurvivesARotationAndItsAnswerIsApplied() {
        val ids = startWeekly()
        show(ids[1])
        type("Water the ferns")
        tapElsewhere()
        rotate(ids[1])
        waitFor { compose.onAllNodesWithTagCount("series-scope-dialog") == 1 }
        assertEquals(emptyList<String>(), titled("Water the ferns"))
        answer("future")
        waitFor { titled("Water the ferns").isNotEmpty() }
        assertEquals(ids.drop(1), titled("Water the ferns"))
    }
}
