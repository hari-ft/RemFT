package com.ftapps.remft.ui.share

import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestFiles
import com.ftapps.remft.ui.files.LocalFilesEnvironment
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.onAllNodesWithTagCount
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1800dp")
class ShareInSheetTest {
    @get:Rule(order = 0)
    val compose = createComposeRule()

    private val rig = TestFiles()
    private val messages = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private var showing by mutableStateOf(true)
    private var ready by mutableStateOf(true)
    private val incoming = File(rig.dir.parentFile, "incoming-${System.nanoTime()}")
    private var copies = emptyList<File>()

    private val inbox = ShareInbox(
        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        copy = { share -> Intake(copies.map { SharedItem(it, it.name, mimeOf(it.name), it.length()) }, problems, share.text) },
        discardFiles = { intake -> intake.items.forEach { it.file.parentFile?.deleteRecursively() } },
    )
    private var problems = emptyList<IntakeProblem>()
    private val restorer by lazy { StateRestorationTester(compose) }

    @After
    fun tearDown() {
        showing = false
        runCatching { compose.waitForIdle() }
        rig.close()
    }

    private fun mimeOf(name: String) = if (name.endsWith(".png")) "image/png" else "text/plain"

    private fun copied(vararg names: String): List<File> = names.mapIndexed { index, name ->
        File(File(incoming, index.toString()).apply { mkdirs() }, name).apply { writeText("data-$name") }
    }

    private fun share(vararg names: String, text: String? = null, restorable: Boolean = false) {
        copies = copied(*names)
        inbox.receive(IncomingShare(copies.map { android.net.Uri.fromFile(it) }, text))
        val content: @Composable () -> Unit = {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    if (showing) {
                        ShareInHost(inbox, rig.environment, rig.tasks.environment, rig.notes, ready, onOpenTask = { opened += it }) { messages += it }
                    }
                }
            }
        }
        if (restorable) restorer.setContent(content) else compose.setContent(content)
    }

    private fun pressBack() {
        compose.runOnUiThread { ShadowDialog.getShownDialogs().last { it.isShowing }.onBackPressed() }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun textShown(text: String): Boolean = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun rows(): List<Map<String, String?>> = rig.query("SELECT name, target_type, target_id, folder_id FROM file_rows")

    private fun click(tag: String) {
        waitFor { exists(tag) }
        compose.onNodeWithTag(tag).performClick()
    }

    @Test
    fun theSheetListsTheSharedItemsAndWaitsUntilTheAppIsReady() {
        ready = false
        share("Beach.png", "notes.txt")
        compose.waitForIdle()
        assertFalse(exists("sharein-sheet"))
        ready = true
        waitFor { exists("sharein-sheet") }
        assertEquals(2, compose.onAllNodesWithTag("sharein-item").fetchSemanticsNodes().size)
        assertTrue(textShown("Beach.png"))
        assertTrue(exists("sharein-dest-files"))
        assertTrue(exists("sharein-dest-new-task"))
        assertTrue(exists("sharein-dest-task"))
        assertTrue(exists("sharein-dest-note"))
    }

    @Test
    fun itemsThatCouldNotBeTakenAreNamedAsProblems() {
        problems = listOf(IntakeProblem.Unreadable, IntakeProblem.TooLarge, IntakeProblem.TooLarge)
        share("a.txt")
        waitFor { exists("sharein-sheet") }
        assertTrue(textShown("1 item could not be read."))
        assertTrue(textShown("2 items are over the 100 MB limit."))
    }

    @Test
    fun nothingUsableSaysSo() {
        problems = listOf(IntakeProblem.Unsupported)
        share()
        waitFor { exists("sharein-nothing") }
        assertTrue(textShown("1 item is not a file RemFT can save."))
        assertFalse(exists("sharein-dest-files"))
    }

    @Test
    fun savingToTheFilesRootUploadsThereAndCleansTheCopy() {
        share("Beach.png")
        click("sharein-dest-files")
        click("sharein-folder-root")
        waitFor { rows().size == 1 }
        val row = rows().single()
        assertEquals("Beach.png", row["name"])
        assertEquals("workspace", row["target_type"])
        assertNull(row["folder_id"])
        waitFor { !copies.single().exists() }
        assertEquals(listOf("Saving 1 file in Files"), messages)
        assertNull(inbox.state.value)
    }

    @Test
    fun savingIntoAFolderUsesThatFolder() {
        val folder = runBlocking { rig.files.createFolder("Trips", null) }
        share("Beach.png", "notes.txt")
        click("sharein-dest-files")
        click("sharein-folder-$folder")
        waitFor { rows().size == 2 }
        assertTrue(rows().all { it["folder_id"] == folder })
        assertEquals(listOf("Saving 2 files in Files"), messages)
    }

    @Test
    fun aNewFolderCanBeMadeOnTheWay() {
        share("Beach.png")
        click("sharein-dest-files")
        click("sharein-folder-new")
        waitFor { exists("sharein-folder-name") }
        compose.onNodeWithTag("sharein-folder-name").performTextInput("Holiday")
        compose.onNodeWithTag("sharein-folder-create").performClick()
        waitFor { rows().size == 1 }
        val folder = rig.query("SELECT id, name FROM folders").single()
        assertEquals("Holiday", folder["name"])
        assertEquals(folder["id"], rows().single()["folder_id"])
    }

    @Test
    fun anExistingTaskCanBeSearchedAndGetsTheFiles() {
        val rent = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Pay rent")) }
        runBlocking { rig.tasks.repository.create(TaskDraft(title = "Water plants")) }
        share("receipt.png")
        click("sharein-dest-task")
        waitFor { exists("sharein-task-$rent") }
        compose.onNodeWithTag("sharein-task-search").performTextInput("rent")
        waitFor { !textShown("Water plants") }
        click("sharein-task-$rent")
        waitFor { rows().size == 1 }
        assertEquals("task", rows().single()["target_type"])
        assertEquals(rent, rows().single()["target_id"])
        assertEquals(listOf(rent), opened)
        assertEquals(listOf("Attaching 1 file to the task"), messages)
    }

    private fun startWeekly(): List<String> = runBlocking {
        val due = Instant.parse("2026-11-21T04:30:00Z")
        val id = rig.tasks.repository.create(TaskDraft(title = "Water the plants", dueAt = due))
        val seriesId = rig.tasks.series.start(id, RepeatRule(RepeatFreq.Weekly), due)!!
        rig.query("SELECT id FROM tasks WHERE series_id = '$seriesId' ORDER BY occurrence_date").map { it["id"]!! }
    }

    private fun dateLine(taskId: String) = compose.onNodeWithTag("sharein-task-$taskId-date", useUnmergedTree = true)

    @Test
    fun theTaskListShowsWhichDayEachRepeatOfATaskIsOnInOrder() {
        val ids = startWeekly()
        val undated = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Buy stamps")) }
        share("receipt.png")
        click("sharein-dest-task")
        waitFor { exists("sharein-task-${ids[1]}") }
        dateLine(ids[0]).assertTextEquals("21/11/2026 10:00 AM")
        dateLine(ids[1]).assertTextEquals("28/11/2026 10:00 AM")
        val tops = ids.take(2).map { compose.onNodeWithTag("sharein-task-$it").getBoundsInRoot().top.value }
        assertTrue(tops[0] < tops[1])
        assertTrue(exists("sharein-task-$undated"))
        assertEquals(0, compose.onAllNodesWithTagCount("sharein-task-$undated-date"))
    }

    @Test
    @Config(qualifiers = "w320dp-h1800dp", fontScale = 2f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theDayInTheTaskListFollowsTheDateFormatAndIsNotCutOffAtALargeFont() {
        runBlocking { rig.settings.set("remft_date_format", "iso") }
        val ids = startWeekly()
        share("receipt.png")
        click("sharein-dest-task")
        waitFor { exists("sharein-task-${ids[0]}") }
        waitFor { textShown("2026-11-21 10:00") }
        val results = mutableListOf<TextLayoutResult>()
        dateLine(ids[0]).fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val layout = results.single()
        assertEquals(2f, layout.layoutInput.density.fontScale)
        assertTrue(layout.multiParagraph.maxIntrinsicWidth <= layout.layoutInput.constraints.maxWidth)
        assertFalse(layout.didOverflowHeight)
        assertFalse((0 until layout.lineCount).any(layout::isLineEllipsized))
    }

    @Test
    fun aNewTaskStartsWithTheFilesPickedAndAttachesThemOnCreate() {
        share("receipt.png")
        click("sharein-dest-new-task")
        waitFor { exists("task-sheet-pick-0") }
        assertTrue(textShown("receipt.png"))
        assertNull(inbox.state.value)
        compose.onNodeWithTag("task-sheet-title").performTextInput("Claim expenses")
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { rows().size == 1 }
        val task = rig.query("SELECT id FROM tasks WHERE title = 'Claim expenses'").single()["id"]
        assertEquals("task", rows().single()["target_type"])
        assertEquals(task, rows().single()["target_id"])
    }

    @Test
    fun anExistingNoteGetsTheFiles() {
        val note = runBlocking { rig.notes.create("Ideas", null) }
        share("sketch.png")
        click("sharein-dest-note")
        click("sharein-note-$note")
        waitFor { rows().size == 1 }
        assertEquals("note", rows().single()["target_type"])
        assertEquals(note, rows().single()["target_id"])
        assertEquals(listOf("Attaching 1 file to the note"), messages)
    }

    @Test
    fun aNewNoteCanBeMadeForTheFiles() {
        share("sketch.png")
        click("sharein-dest-note")
        click("sharein-note-new")
        waitFor { rows().size == 1 }
        val note = rig.query("SELECT id FROM notes").single()["id"]
        assertEquals("note", rows().single()["target_type"])
        assertEquals(note, rows().single()["target_id"])
    }

    @Test
    fun sharedTextCanBecomeANote() {
        share(text = "Call the plumber\nabout the sink")
        waitFor { exists("sharein-text") }
        assertFalse(exists("sharein-dest-files"))
        click("sharein-text-note")
        waitFor { messages.isNotEmpty() }
        assertEquals("Call the plumber\nabout the sink", rig.query("SELECT content_markdown FROM notes").single()["content_markdown"])
        assertEquals(listOf("Saved as a new note"), messages)
    }

    @Test
    fun sharedTextCanBecomeATaskTitle() {
        share(text = "Call the plumber\nabout the sink")
        click("sharein-text-task")
        waitFor { exists("task-sheet-title") }
        assertTrue(textShown("Call the plumber about the sink"))
    }

    @Test
    fun backOnTheSecondStepReturnsToTheFirstAndKeepsTheFiles() {
        share("Beach.png")
        listOf("sharein-dest-files" to "sharein-folder-root", "sharein-dest-task" to "sharein-task-search", "sharein-dest-note" to "sharein-note-new").forEach { (destination, second) ->
            click(destination)
            waitFor { exists(second) }
            pressBack()
            waitFor { exists(destination) && !exists(second) }
            assertTrue(copies.single().exists())
        }
        click("sharein-dest-files")
        click("sharein-folder-root")
        waitFor { rows().size == 1 }
        assertEquals("Beach.png", rows().single()["name"])
    }

    @Test
    fun backOnTheFirstStepDiscardsTheFiles() {
        share("Beach.png")
        waitFor { exists("sharein-dest-files") }
        pressBack()
        waitFor { !exists("sharein-sheet") }
        waitFor { !copies.single().exists() }
        assertNull(inbox.state.value)
    }

    @Test
    fun theFilesOfANewTaskSurviveRecreation() {
        share("receipt.png", restorable = true)
        click("sharein-dest-new-task")
        waitFor { exists("task-sheet-pick-0") }
        compose.onNodeWithTag("task-sheet-title").performTextInput("Claim expenses")
        compose.waitForIdle()

        restorer.emulateSavedInstanceStateRestore()

        waitFor { exists("task-sheet-pick-0") }
        assertFalse(exists("task-sheet-pick-1"))
        compose.onNodeWithTag("task-sheet-title").assertTextContains("Claim expenses")
        compose.onNodeWithTag("task-sheet-create").performClick()
        waitFor { rows().size == 1 }
        val task = rig.query("SELECT id FROM tasks WHERE title = 'Claim expenses'").single()["id"]
        assertEquals(task, rows().single()["target_id"])
        waitFor { !exists("task-sheet") }
    }

    @Test
    fun sharedTextForANewTaskSurvivesRecreation() {
        share(text = "Call the plumber\nabout the sink", restorable = true)
        click("sharein-text-task")
        waitFor { exists("task-sheet-title") }
        restorer.emulateSavedInstanceStateRestore()
        waitFor { exists("task-sheet-title") }
        compose.onNodeWithTag("task-sheet-title").assertTextContains("Call the plumber about the sink")
    }

    @Test
    fun theChosenStepSurvivesRecreation() {
        runBlocking { rig.tasks.repository.create(TaskDraft(title = "Pay rent")) }
        share("receipt.png", restorable = true)
        click("sharein-dest-task")
        waitFor { exists("sharein-task-search") }
        restorer.emulateSavedInstanceStateRestore()
        waitFor { exists("sharein-task-search") }
        assertFalse(exists("sharein-dest-task"))
        assertTrue(copies.single().exists())
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun everyChoiceCanBeReachedInLandscape() {
        share("receipt.png")
        waitFor { exists("sharein-sheet") }
        compose.onNodeWithTag("sharein-dest-note").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("sharein-cancel").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun cancellingRemovesTheCopiesAndSavesNothing() {
        share("Beach.png")
        click("sharein-cancel")
        waitFor { !exists("sharein-sheet") }
        assertFalse(copies.single().exists())
        assertNull(inbox.state.value)
        assertTrue(rows().isEmpty())
    }
}
