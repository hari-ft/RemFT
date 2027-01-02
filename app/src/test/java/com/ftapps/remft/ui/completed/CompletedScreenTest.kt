package com.ftapps.remft.ui.completed

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestFiles
import com.ftapps.remft.ui.files.LocalFilesEnvironment
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.onAllNodesWithTagCount
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1800dp")
class CompletedScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val rig = TestFiles()

    @After
    fun tearDown() {
        rig.close()
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun completed(title: String, status: String = "open"): String = runBlocking {
        rig.tasks.repository.create(TaskDraft(title = title, status = status)).also { rig.tasks.repository.setCompleted(it, true) }
    }

    private fun show() {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    CompletedScreen(onBack = {}, onOpenTask = {})
                }
            }
        }
    }

    @Test
    fun aTaskBeingDeletedLeavesTheListDuringTheUndoTimeAndUndoBringsItBack() {
        val rent = completed("Pay rent")
        val plants = completed("Water plants")
        show()
        waitFor { listOf(rent, plants).all { compose.onAllNodesWithTagCount("completed-$it") == 1 } }
        val undo = rig.tasks.environment.undo

        undo.post(rent, "“Pay rent” deleted") {}
        waitFor { compose.onAllNodesWithTagCount("completed-$rent") == 0 }
        assertEquals(1, compose.onAllNodesWithTagCount("completed-$plants"))

        undo.resolve(undo.current.value!!, undo = true)
        waitFor { compose.onAllNodesWithTagCount("completed-$rent") == 1 }
    }

    @Test
    fun deletingTheOnlyOneShowsTheEmptyState() {
        val rent = completed("Pay rent")
        show()
        waitFor { compose.onAllNodesWithTagCount("completed-$rent") == 1 }
        rig.tasks.environment.undo.post(rent, "“Pay rent” deleted") {}
        waitFor { compose.onAllNodesWithTagCount("completed-empty") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("completed-$rent"))
    }

    @Test
    fun reopeningPutsBackTheStatusTheTaskHadBefore() {
        val id = completed("Paint the fence", status = "in_progress")
        show()
        waitFor { compose.onAllNodesWithTagCount("reopen-$id") == 1 }
        compose.onNodeWithTag("reopen-$id").performClick()
        waitFor { rig.query("SELECT status FROM tasks").single()["status"] != "completed" }
        assertEquals("in_progress", rig.query("SELECT status FROM tasks").single()["status"])
    }
}
