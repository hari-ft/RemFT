package com.ftapps.remft.ui.shell

import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestFiles
import com.ftapps.remft.testing.TestSearch
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.files.FileLinks
import com.ftapps.remft.ui.files.LocalFilesEnvironment
import com.ftapps.remft.ui.search.LocalSearchEnvironment
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1800dp")
class TaskDeepLinkTest {
    @get:Rule
    val compose = createComposeRule()

    private val rig = TestFiles()
    private val tasks: TestTasks = rig.tasks
    private val search = TestSearch(tasks)
    private var link by mutableStateOf<String?>(null)
    private var showing by mutableStateOf(true)

    @After
    fun tearDown() {
        showing = false
        runCatching { compose.waitForIdle() }
        rig.close()
    }

    private fun showFollowingLinks() {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(
                    LocalTasksEnvironment provides tasks.environment,
                    LocalFilesEnvironment provides rig.environment,
                    LocalSearchEnvironment provides search.environment,
                ) {
                    if (showing) AppShell(deepLink = link, onDeepLinkHandled = { link = null })
                }
            }
        }
    }

    private fun follow(next: String) {
        compose.runOnUiThread { link = next }
    }

    private fun waitForNoTag(tag: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
    }

    private fun show(link: String) {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) { AppShell(deepLink = link) }
            }
        }
    }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun taskLinkOpensTheTaskView() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Linked task")) }
        show("remft://task/$id")
        waitForTag("screen-task")
        waitForTag("task-title")
    }

    @Test
    fun dayLinkSelectsThatDayOnHome() {
        runBlocking { tasks.repository.create(TaskDraft(title = "Dentist", dueAt = Instant.parse("2026-11-25T05:00:00Z"))) }
        show("remft://day/2026-11-25")
        waitForText("Selected day · 1")
    }

    @Test
    fun addLinkOpensTheCreateSheet() {
        show("remft://add")
        waitForTag("task-sheet-title")
    }

    @Test
    fun unknownLinksOpenHome() {
        show("remft://task/not-an-id")
        waitForTag("screen-home")
    }

    @Test
    fun addLinkOverAnOpenTaskShowsTheCreateSheetAtOnce() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Linked task")) }
        showFollowingLinks()
        follow("remft://task/$id")
        waitForTag("screen-task")
        follow("remft://add")
        waitForTag("task-sheet-title")
        waitForNoTag("screen-task")
    }

    @Test
    fun homeLinkLeavesTheOpenTaskAndClosesTheSearch() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Linked task")) }
        showFollowingLinks()
        compose.onNodeWithTag("nav-inbox").performClick()
        follow("remft://task/$id")
        waitForTag("screen-task")
        compose.runOnUiThread { search.environment.palette.open() }
        waitForTag("global-search-field")
        follow("remft://open")
        waitForTag("screen-home")
        waitForNoTag("screen-task")
        waitForNoTag("global-search-field")
        assertFalse(search.environment.palette.isOpen.value)
    }

    @Test
    fun fileLinkOverATaskOpenedFromFilesShowsTheFile() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Linked task")) }
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        val file = rig.add("bill.txt", folderId = folder)
        showFollowingLinks()
        compose.onNodeWithTag("nav-files").performClick()
        waitForTag("folder-row-$folder")
        follow("remft://task/$id")
        waitForTag("screen-task")
        follow(FileLinks.uri(file))
        waitForTag("file-row-$file")
        waitForNoTag("screen-task")
    }

    @Test
    @Config(qualifiers = "w1000dp-h900dp")
    fun wideHomeShowsTheSideCalendar() {
        show("remft://open")
        waitForTag("month-calendar")
        waitForTag("nav-rail")
    }
}
