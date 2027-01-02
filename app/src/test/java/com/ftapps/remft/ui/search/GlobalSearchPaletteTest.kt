package com.ftapps.remft.ui.search

import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.search.GlobalSearchKind
import com.ftapps.remft.domain.search.SearchRecent
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.testing.TestFiles
import com.ftapps.remft.testing.TestSearch
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.files.FilesEnvironment
import com.ftapps.remft.ui.files.LocalFilesEnvironment
import com.ftapps.remft.ui.shell.AppShell
import com.ftapps.remft.ui.shell.NoteRoute
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.onAllNodesWithTagCount
import com.ftapps.remft.ui.tasks.onAllNodesWithTextCount
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class GlobalSearchPaletteTest {
    @get:Rule
    val compose = createComposeRule()

    private val rig = TestFiles()
    private val tasks: TestTasks = rig.tasks
    private val search = TestSearch(tasks)
    private var showing by mutableStateOf(true)
    private lateinit var nav: NavHostController

    @After
    fun tearDown() {
        showing = false
        runCatching { compose.waitForIdle() }
        rig.close()
    }

    private fun create(draft: TaskDraft): String = runBlocking { tasks.repository.create(draft) }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun showShell(files: FilesEnvironment? = null) {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(
                    LocalTasksEnvironment provides tasks.environment,
                    LocalSearchEnvironment provides search.environment,
                    LocalFilesEnvironment provides files,
                ) {
                    nav = rememberNavController()
                    if (showing) AppShell(nav)
                }
            }
        }
    }

    private fun recents(): List<SearchRecent> = runBlocking { search.recents.recents().first() }

    @Test
    fun longPressOnTheSearchButtonShowsItsNameAndATapStillOpensThePalette() {
        showShell()
        waitFor { compose.onAllNodesWithTagCount("global-search-button") == 1 }
        assertEquals(0, compose.onAllNodesWithTextCount("Search everywhere"))
        compose.onNodeWithTag("global-search-button").performTouchInput { longClick() }
        waitFor { compose.onAllNodesWithTextCount("Search everywhere") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-fullscreen"))
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-fullscreen") == 1 }
    }

    @Test
    fun oneMatchIsCountedAsOneResult() {
        val id = create(TaskDraft(title = "Renew passport"))
        showShell()
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-fullscreen") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("passport")
        waitFor { compose.onAllNodesWithTagCount("global-search-task-$id") == 1 }
        assertEquals(1, compose.onAllNodesWithTextCount("1 result"))
    }

    @Test
    fun phoneButtonOpensFullScreenPaletteWithGroupedResultsAndOpensATask() {
        val id = create(TaskDraft(title = "Renew passport"))
        search.note("n1", "Trip plan", "Pack the passport and the tickets")
        search.file("f1", "passport-scan.pdf")
        showShell()
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-fullscreen") == 1 }
        assertEquals(1, compose.onAllNodesWithTagCount("global-search-intro"))
        compose.onNodeWithTag("global-search-field").performTextInput("passport")
        waitFor { compose.onAllNodesWithTagCount("global-search-task-$id") == 1 }
        assertEquals(1, compose.onAllNodesWithTagCount("global-search-note-n1"))
        assertEquals(1, compose.onAllNodesWithTagCount("global-search-file-f1"))
        assertEquals(1, compose.onAllNodesWithTextCount("Tasks"))
        assertEquals(1, compose.onAllNodesWithTextCount("Pack the passport and the tickets"))
        assertEquals(1, compose.onAllNodesWithTextCount("3 results"))
        compose.onNodeWithTag("global-search-results").performScrollToNode(hasTestTag("global-search-create"))
        compose.onNodeWithTag("global-search-create").assertTextContains("Create task “passport”")
        compose.onNodeWithTag("global-search-results").performScrollToNode(hasTestTag("global-search-task-$id"))

        compose.onNodeWithTag("global-search-task-$id").performClick()
        waitFor { compose.onAllNodesWithTagCount("screen-task") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-fullscreen"))
        waitFor { recents() == listOf(SearchRecent(GlobalSearchKind.Task, id)) }
    }

    @Test
    fun recentsShowWhenTheFieldIsEmpty() {
        val id = create(TaskDraft(title = "Renew passport"))
        search.note("n1", "Trip plan")
        runBlocking {
            search.recents.record(SearchRecent(GlobalSearchKind.Task, id))
            search.recents.record(SearchRecent(GlobalSearchKind.Note, "n1"))
        }
        showShell()
        search.environment.palette.open()
        waitFor { compose.onAllNodesWithTagCount("global-search-note-n1") == 1 }
        assertEquals(1, compose.onAllNodesWithTextCount("Recent"))
        assertEquals(1, compose.onAllNodesWithTagCount("global-search-task-$id"))
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-intro"))

        compose.onNodeWithTag("global-search-note-n1").performClick()
        waitFor { compose.onAllNodesWithTagCount("screen-note-editor") == 1 }
        assertEquals(SearchRecent(GlobalSearchKind.Note, "n1"), recents().first())
    }

    @Test
    fun createRowOpensTheSheetWithTheTitle() {
        showShell()
        search.environment.palette.open()
        waitFor { compose.onAllNodesWithTagCount("global-search-field") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("Buy stamps")
        waitFor { compose.onAllNodesWithTagCount("global-search-empty") == 1 }
        compose.onNodeWithTag("global-search-create").performClick()
        waitFor { compose.onAllNodesWithTagCount("task-sheet-title") == 1 }
        compose.onNodeWithTag("task-sheet-title").assertTextContains("Buy stamps")
        assertFalse(search.environment.palette.isOpen.value)
    }

    @Test
    @Config(qualifiers = "w1000dp-h800dp")
    fun railEntryOpensTheDialogOnWideScreens() {
        showShell()
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-button"))
        compose.onNodeWithTag("global-search-rail").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-dialog") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-fullscreen"))
        assertEquals(1, compose.onAllNodesWithTextCount("Tip: Ctrl+K opens this from anywhere."))
    }

    @Test
    fun tasksWithTheSameNameAreToldApartByTheirDueDates() {
        runBlocking { tasks.settings.set("remft_date_format", "iso") }
        val days = listOf("2026-11-25T05:00:00Z", "2026-11-26T05:00:00Z").map(Instant::parse)
        val ids = days.map { create(TaskDraft(title = "Water plants", dueAt = it)) }
        val undated = create(TaskDraft(title = "Water plants later"))
        val dates = days.map { DateFormats.short(it.atZone(tasks.clock.zone).toLocalDateTime(), DateFormatId.parse("iso")) }
        assertEquals(2, dates.toSet().size)
        showShell()
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-field") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("water")
        waitFor { ids.all { compose.onAllNodesWithTagCount("global-search-task-$it") == 1 } }
        ids.forEachIndexed { index, id -> compose.onNodeWithTag("global-search-task-$id").assertTextContains(dates[index]) }
        compose.onNodeWithTag("global-search-task-$undated").assertTextContains("Water plants later")
    }

    @Test
    fun choosingAFileShowsItInItsFolder() {
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        val file = rig.add("bill.txt", folderId = folder)
        showShell(rig.environment)
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-field") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("bill")
        waitFor { compose.onAllNodesWithTagCount("global-search-file-$file") == 1 }
        compose.onNodeWithTag("global-search-file-$file").performClick()
        waitFor { compose.onAllNodesWithTagCount("file-row-$file") == 1 }
        assertEquals(1, compose.onAllNodesWithTagCount("crumb-$folder"))
        assertFalse(search.environment.palette.isOpen.value)
    }

    @Test
    fun aNoteChosenWhileAnotherIsOpenGetsItsOwnScreen() {
        showShell()
        compose.waitForIdle()
        val open = { id: String ->
            compose.runOnUiThread { nav.openNoteFromSearch(id) }
            compose.waitForIdle()
        }
        val stack = {
            compose.runOnUiThread<List<String?>> {
                listOf(nav.previousBackStackEntry, nav.currentBackStackEntry).map { it?.toRoute<NoteRoute>()?.id }
            }
        }
        open("n1")
        open("n2")
        assertEquals(listOf("n1", "n2"), stack())
        open("n2")
        assertEquals(listOf("n1", "n2"), stack())
    }

    @Test
    fun theTypedSearchSurvivesRecreation() {
        val restorer = StateRestorationTester(compose)
        restorer.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) {
                    if (showing) GlobalSearchPalette(search.environment, wide = false, onDismiss = {}, onChoose = {})
                }
            }
        }
        waitFor { compose.onAllNodesWithTagCount("global-search-field") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("passport")
        compose.waitForIdle()
        restorer.emulateSavedInstanceStateRestore()
        waitFor { compose.onAllNodesWithTagCount("global-search-field") == 1 }
        compose.onNodeWithTag("global-search-field").assertTextContains("passport")
    }

    @Test
    @Config(qualifiers = "w804dp-h360dp-land")
    fun aPhoneOnItsSideGetsTheWholeScreenForResults() {
        showShell()
        compose.runOnUiThread { search.environment.palette.open() }
        waitFor { compose.onAllNodesWithTagCount("global-search-fullscreen") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-dialog"))
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-count"))
    }

    @Test
    fun ctrlKTogglesThePalette() {
        val requests = GlobalSearchRequests()
        assertTrue(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_K, KeyEvent.ACTION_DOWN, true, 0, requests))
        assertTrue(requests.isOpen.value)
        assertTrue(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_K, KeyEvent.ACTION_DOWN, true, 1, requests))
        assertTrue(requests.isOpen.value)
        assertTrue(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_K, KeyEvent.ACTION_UP, true, 0, requests))
        assertTrue(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_K, KeyEvent.ACTION_DOWN, true, 0, requests))
        assertFalse(requests.isOpen.value)
        assertFalse(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_K, KeyEvent.ACTION_DOWN, false, 0, requests))
        assertFalse(GlobalSearchShortcut.handle(KeyEvent.KEYCODE_J, KeyEvent.ACTION_DOWN, true, 0, requests))
        assertFalse(requests.isOpen.value)
    }

    @Test
    fun aTaskOrNoteWaitingForUndoIsLeftOutOfTheResultsUntilUndone() {
        val id = create(TaskDraft(title = "Renew passport"))
        search.note("n1", "Passport photos")
        tasks.pendingDeletes.schedule(id) {}
        tasks.pendingDeletes.schedule("n1") {}
        showShell()
        compose.onNodeWithTag("global-search-button").performClick()
        waitFor { compose.onAllNodesWithTagCount("global-search-fullscreen") == 1 }
        compose.onNodeWithTag("global-search-field").performTextInput("passport")
        waitFor { compose.onAllNodesWithTagCount("global-search-create") == 1 }
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-task-$id"))
        assertEquals(0, compose.onAllNodesWithTagCount("global-search-note-n1"))
        tasks.pendingDeletes.undo(id)
        tasks.pendingDeletes.undo("n1")
        waitFor { compose.onAllNodesWithTagCount("global-search-task-$id") == 1 }
        assertEquals(1, compose.onAllNodesWithTagCount("global-search-note-n1"))
    }
}
