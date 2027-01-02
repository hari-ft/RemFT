package com.ftapps.remft.ui.files

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.backup.mirror.MirrorPaths
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestFiles
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1800dp")
class FilesScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val downloads = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val rig = TestFiles(downloaded = downloads)

    private var showing by mutableStateOf(true)

    @After
    fun tearDown() {
        showing = false
        runCatching { compose.waitForIdle() }
        rig.close()
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    if (showing) content()
                }
            }
        }
    }

    private fun showFiles(onOpenTask: (String) -> Unit = {}) = show { FilesScreen(rig.environment, 0.dp, {}, onOpenTask, {}) }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aFolderOpensWithItsCrumbAndUploadLandsInIt() {
        showFiles()
        waitFor { exists("files-empty") }
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        waitFor { exists("folder-row-$folder") }
        compose.onNodeWithTag("folder-row-$folder").performClick()
        waitFor { exists("crumb-$folder") }

        rig.picks = listOf(PickedFile("bill.txt", 4, "text/plain", { "abcd".byteInputStream() }))
        compose.onNodeWithTag("files-upload").performClick()
        waitFor { exists("attach-source-files") }
        compose.onNodeWithTag("attach-source-files").performClick()
        waitFor { rig.query("SELECT id FROM file_rows").isNotEmpty() }
        val row = rig.query("SELECT id, folder_id, name FROM file_rows").single()
        assertEquals(folder, row["folder_id"])
        assertEquals("bill.txt", row["name"])
        waitFor { exists("file-row-${row["id"]}") }
    }

    @Test
    fun sourcesListAttachmentsWithTheirSourceAndGoToSource() {
        val task = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Passport")) }
        val file = rig.add("scan.pdf", targetType = "task", targetId = task, mime = "application/pdf")
        var opened: String? = null
        showFiles(onOpenTask = { opened = it })
        compose.onNodeWithTag("layer-sources").performClick()
        waitFor { exists("file-row-$file") }
        compose.onNodeWithTag("file-badge-$file", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Task · Passport", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("file-menu-$file").performClick()
        waitFor { exists("file-action-source") }
        compose.onNodeWithTag("file-action-source").performClick()
        waitFor { opened != null }
        assertEquals(task, opened)
    }

    @Test
    fun swipeRevealsDeleteAndConfirmSendsTheFileToTheBin() {
        val file = rig.add("old.txt")
        showFiles()
        waitFor { exists("file-row-$file") }
        compose.onNodeWithTag("swipe-$file").performTouchInput { swipeLeft() }
        assertEquals(1, rig.query("SELECT id FROM file_rows").size)
        waitFor { exists("swipe-delete-$file") }
        compose.onNodeWithTag("swipe-delete-$file").performClick()
        waitFor { exists("file-delete-confirm") }
        compose.onNodeWithTag("file-delete-confirm").performClick()
        waitFor { rig.query("SELECT id FROM file_rows").isEmpty() }
        assertEquals("file", rig.query("SELECT kind FROM trash_items").single()["kind"])
    }

    @Test
    fun aFileLinkOpensItsFolderAndHighlightsIt() {
        val folder = runBlocking { rig.files.createFolder("Deep", null) }
        val file = rig.add("target.txt", folderId = folder)
        showFiles()
        waitFor { exists("folder-row-$folder") }
        rig.environment.requests.open(FileLinks.idOf("remft://file/$file"))
        waitFor { exists("crumb-$folder") && exists("file-row-$file") }
        assertEquals(null, rig.environment.requests.requests.value)
    }

    @Test
    fun aRestoreUnderTheOpenScreenShowsTheRestoredFoldersAndKeepsAFileLinkWaiting() {
        val file = rig.add("target.txt")
        showFiles()
        waitFor { exists("file-row-$file") }
        rig.holder.detachForRestore()?.close()
        rig.environment.requests.open(FileLinks.idOf("remft://file/$file"))
        compose.waitForIdle()
        assertEquals(file, rig.environment.requests.requests.value)

        SQLiteDatabase.openDatabase(rig.holder.file.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("INSERT INTO folders (id, workspace_id, name) VALUES ('RESTORED', '${rig.workspace}', 'Receipts')")
        }
        rig.holder.reopenAfterRestore()
        rig.holder.db
        waitFor { exists("folder-row-RESTORED") }
        waitFor { rig.environment.requests.requests.value == null }
        assertTrue(exists("file-row-$file"))
    }

    private fun top(tag: String): Float = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    @Test
    fun theSortAppliesToFoldersAndFilesInsideAFolder() {
        runBlocking { rig.settings.set("remft_files_sort", "name:asc") }
        val box = runBlocking { rig.files.createFolder("Box", null) }
        val zeta = runBlocking { rig.files.createFolder("Zeta", box) }
        val alpha = runBlocking { rig.files.createFolder("Alpha", box) }
        val charlie = rig.add("charlie.txt", folderId = box)
        val able = rig.add("able.txt", folderId = box)
        val baker = rig.add("baker.txt", folderId = box)
        showFiles()
        waitFor { exists("folder-row-$box") }
        compose.onNodeWithTag("folder-row-$box").performClick()
        waitFor { exists("folder-row-$zeta") && exists("folder-row-$alpha") && exists("file-row-$charlie") && exists("file-row-$able") && exists("file-row-$baker") }
        assert(top("folder-row-$alpha") < top("folder-row-$zeta"))
        assert(top("file-row-$able") < top("file-row-$baker"))
        assert(top("file-row-$baker") < top("file-row-$charlie"))

        runBlocking { rig.settings.set("remft_files_sort", "name:desc") }
        waitFor { top("folder-row-$zeta") < top("folder-row-$alpha") }
        waitFor { top("file-row-$charlie") < top("file-row-$baker") && top("file-row-$baker") < top("file-row-$able") }
    }

    @Test
    fun theSortMenuStoresTheChoice() {
        showFiles()
        compose.onNodeWithTag("files-sort").performClick()
        compose.onNodeWithTag("files-sort-name").performClick()
        waitFor { runBlocking { rig.settings.get("remft_files_sort") } == "name:asc" }
    }

    private fun textShown(text: String): Boolean = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theSortMenuMarksOnlyTheChosenOptionAsSelected() {
        runBlocking { rig.settings.set("remft_files_sort", "name:asc") }
        showFiles()
        compose.onNodeWithTag("files-sort").performClick()
        waitFor { exists("files-sort-name") }
        waitFor { compose.onNodeWithTag("files-sort-name").fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true }
        compose.onNodeWithTag("files-sort-name").assertIsSelected()
        compose.onNodeWithTag("files-sort-date").assertIsNotSelected()
        compose.onNodeWithTag("files-sort-size").assertIsNotSelected()
    }

    @Test
    fun folderCountsUseRealPlurals() {
        val solo = runBlocking { rig.files.createFolder("Solo", null) }
        rig.add("only.txt", folderId = solo)
        val pair = runBlocking { rig.files.createFolder("Pair", null) }
        rig.add("a.txt", folderId = pair)
        rig.add("b.txt", folderId = pair)
        showFiles()
        waitFor { exists("folder-row-$solo") && exists("folder-row-$pair") }
        waitFor { textShown("1 item") && textShown("2 items") }
        assertFalse(compose.onAllNodesWithText("item(s)", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun deletingAnEmptyFolderNamesTheRealRecycleBinPathAndAFullOneIsBlocked() {
        val empty = runBlocking { rig.files.createFolder("Empty", null) }
        val full = runBlocking { rig.files.createFolder("Full", null) }
        rig.add("one.txt", folderId = full)
        showFiles()
        waitFor { exists("folder-row-$empty") && exists("folder-row-$full") }
        compose.onNodeWithTag("folder-menu-$empty").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { textShown("It goes to the recycle bin — you can restore it from Settings → Your data → Recycle bin.") }
        compose.onNodeWithText("Cancel").performClick()
        waitFor { !textShown("It goes to the recycle bin — you can restore it from Settings → Your data → Recycle bin.") }
        compose.onNodeWithTag("folder-menu-$full").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { textShown("Only folders with no files in them can be deleted. Move or delete its 1 file first.") }
        assertFalse(exists("folder-delete-confirm"))
    }

    @Test
    fun aFolderWithFilesShowsOnlyAnOkAndNothingIsDeleted() {
        val full = runBlocking { rig.files.createFolder("Taxes", null) }
        runBlocking { rig.files.createFolder("Old", full) }
        rig.add("a.txt", folderId = full)
        rig.add("b.txt", folderId = full)
        rig.add("c.txt", folderId = full)
        val before = listOf("folders", "file_rows", "trash_items").map { rig.query("SELECT * FROM $it ORDER BY id") }
        showFiles()
        waitFor { exists("folder-row-$full") }
        compose.onNodeWithTag("folder-menu-$full").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { exists("folder-delete-blocked") }
        assertTrue(textShown("Can’t delete “Taxes”"))
        assertTrue(textShown("Only folders with no files in them can be deleted. Move or delete its 3 files first."))
        assertFalse(exists("folder-delete-confirm"))
        assertFalse(textShown("Cancel"))
        compose.onNodeWithTag("folder-delete-blocked-ok").performClick()
        waitFor { !exists("folder-delete-blocked") }
        assertEquals(before, listOf("folders", "file_rows", "trash_items").map { rig.query("SELECT * FROM $it ORDER BY id") })
    }

    @Test
    fun aFileDeepInASubfolderIsCountedInTheBlockedDialog() {
        val top = runBlocking { rig.files.createFolder("Archive", null) }
        val deep = runBlocking { rig.files.createFolder("2025", rig.files.createFolder("Bills", top)) }
        rig.add("x.txt", folderId = deep)
        rig.add("y.txt", folderId = top)
        showFiles()
        waitFor { exists("folder-row-$top") }
        compose.onNodeWithTag("folder-menu-$top").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { exists("folder-delete-blocked") }
        assertTrue(textShown("Only folders with no files in them can be deleted. Move or delete the 2 files in it and its subfolders first."))
    }

    @Test
    fun aFolderHoldingOnlyEmptySubfoldersGetsTheNormalConfirmAndDeletes() {
        val top = runBlocking { rig.files.createFolder("Shell", null) }
        runBlocking { rig.files.createFolder("Inner", top) }
        showFiles()
        waitFor { exists("folder-row-$top") }
        compose.onNodeWithTag("folder-menu-$top").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { exists("folder-delete-confirm") }
        assertFalse(exists("folder-delete-blocked"))
        compose.onNodeWithTag("folder-delete-confirm").performClick()
        waitFor { rig.query("SELECT id FROM folders").isEmpty() }
        assertEquals(1, rig.query("SELECT id FROM trash_items").size)
    }

    @Test
    fun aFolderThatFillsUpBeforeTheConfirmIsRefusedWithARuleMessage() {
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        val entity = runBlocking { rig.holder.db.filesDao().folder(folder)!! }
        val ui = FileUiState()
        val messages = ArrayList<String>()
        var deleted = false
        ui.dialog = FileDialog.DeleteFolder(entity, toBin = true) { deleted = true }
        show { FileDialogsHost(ui, rig.environment, emptyList()) { messages.add(it) } }
        waitFor { exists("folder-delete-confirm") }
        rig.add("late.txt", folderId = folder)
        compose.onNodeWithTag("folder-delete-confirm").performClick()
        waitFor { messages.isNotEmpty() }
        assertEquals(listOf("Only folders with no files in them can be deleted."), messages)
        assertFalse(deleted)
        assertEquals(1, rig.query("SELECT id FROM folders").size)
        assertTrue(rig.query("SELECT id FROM trash_items").isEmpty())
    }

    @Test
    fun anOpenFolderSurvivesStateRestoration() {
        val bills = runBlocking { rig.files.createFolder("Bills", null) }
        val year = runBlocking { rig.files.createFolder("2026", bills) }
        val restorer = StateRestorationTester(compose)
        restorer.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    if (showing) FilesScreen(rig.environment, 0.dp, {}, {}, {})
                }
            }
        }
        waitFor { exists("folder-row-$bills") }
        compose.onNodeWithTag("folder-row-$bills").performClick()
        waitFor { exists("folder-row-$year") }
        compose.onNodeWithTag("folder-row-$year").performClick()
        waitFor { exists("crumb-$year") }

        restorer.emulateSavedInstanceStateRestore()

        waitFor { exists("crumb-$year") }
        compose.onNodeWithTag("crumb-$bills").assertExists()
    }

    @Test
    fun aSavedFolderThatIsGoneFallsBackToTheRoot() {
        val gone = runBlocking { rig.files.createFolder("Gone", null) }
        val restorer = StateRestorationTester(compose)
        restorer.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    if (showing) FilesScreen(rig.environment, 0.dp, {}, {}, {})
                }
            }
        }
        waitFor { exists("folder-row-$gone") }
        compose.onNodeWithTag("folder-row-$gone").performClick()
        waitFor { exists("crumb-$gone") }
        rig.exec("DELETE FROM folders WHERE id = '$gone'")
        restorer.emulateSavedInstanceStateRestore()
        waitFor { !exists("crumb-$gone") && exists("files-empty") }
    }

    @Test
    fun backClosesSearchThenGoesUpOneFolderAtATimeThenLeaves() {
        val bills = runBlocking { rig.files.createFolder("Bills", null) }
        val year = runBlocking { rig.files.createFolder("2026", bills) }
        var left = 0
        var dispatcher: OnBackPressedDispatcher? = null
        show {
            dispatcher = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            BackHandler { left++ }
            FilesScreen(rig.environment, 0.dp, {}, {}, {})
        }
        waitFor { exists("folder-row-$bills") }
        compose.onNodeWithTag("folder-row-$bills").performClick()
        waitFor { exists("folder-row-$year") }
        compose.onNodeWithTag("folder-row-$year").performClick()
        waitFor { exists("crumb-$year") }
        compose.onNodeWithTag("files-search-open").performClick()
        waitFor { exists("files-search") }

        val back = { compose.runOnUiThread { dispatcher!!.onBackPressed() } }
        back()
        waitFor { !exists("files-search") }
        assertTrue(exists("crumb-$year"))
        back()
        waitFor { !exists("crumb-$year") && exists("crumb-$bills") }
        back()
        waitFor { !exists("crumb-$bills") && exists("folder-row-$bills") }
        assertEquals(0, left)
        back()
        waitFor { left == 1 }
    }

    private fun searchFor(text: String) {
        compose.onNodeWithTag("files-search-open").performClick()
        waitFor { exists("files-search") }
        compose.onNodeWithTag("files-search").performTextInput(text)
    }

    @Test
    fun searchLooksThroughEveryFolderBelowTheOpenOneAndSaysWhereThingsAre() {
        val bills = runBlocking { rig.files.createFolder("Bills", null) }
        val year = runBlocking { rig.files.createFolder("2026", bills) }
        val rentals = runBlocking { rig.files.createFolder("Rentals", year) }
        val deep = rig.add("rent-march.txt", folderId = year)
        val here = rig.add("rent-notes.txt", folderId = bills)
        val outside = rig.add("rent-other.txt")
        showFiles()
        waitFor { exists("folder-row-$bills") }
        compose.onNodeWithTag("folder-row-$bills").performClick()
        waitFor { exists("file-row-$here") }
        assertFalse(exists("file-row-$deep"))
        searchFor("rent")
        waitFor { exists("file-row-$deep") && exists("folder-row-$rentals") && exists("file-row-$here") }
        assertFalse(exists("file-row-$outside"))
        compose.onNodeWithTag("file-path-$deep", useUnmergedTree = true).assertTextEquals("Files › Bills › 2026")
        compose.onNodeWithTag("file-path-$here", useUnmergedTree = true).assertTextEquals("Files › Bills")
        compose.onNodeWithTag("folder-path-$rentals", useUnmergedTree = true).assertTextEquals("Files › Bills › 2026")
    }

    @Test
    fun openingAFolderFoundBySearchClearsTheSearchAndShowsTheFolder() {
        val bills = runBlocking { rig.files.createFolder("Bills", null) }
        val year = runBlocking { rig.files.createFolder("2026", bills) }
        val inside = rig.add("water.txt", folderId = year)
        showFiles()
        waitFor { exists("folder-row-$bills") }
        searchFor("2026")
        waitFor { exists("folder-row-$year") }
        compose.onNodeWithTag("folder-row-$year").performClick()
        waitFor { exists("file-row-$inside") && !exists("files-search") }
        assertTrue(exists("crumb-$bills"))
        assertTrue(exists("crumb-$year"))
        assertEquals(0, compose.onAllNodesWithTag("file-path-$inside", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun theOpenSearchTakesTheWholeBarAndCanBeCleared() {
        val file = rig.add("bill.txt")
        showFiles()
        waitFor { exists("file-row-$file") }
        assertTrue(compose.onNodeWithTag("files-sort").getUnclippedBoundsInRoot().bottom <= Sizes.topBar)
        searchFor("zebra")
        waitFor { exists("files-search-clear") && !exists("file-row-$file") }
        assertFalse(exists("files-sort"))
        assertFalse(exists("open-settings"))
        compose.onNodeWithTag("files-search-clear").performClick()
        waitFor { exists("file-row-$file") && !exists("files-search-clear") }
        assertTrue(exists("files-search"))
        compose.onNodeWithTag("files-search-close").performClick()
        waitFor { !exists("files-search") && exists("files-sort") }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun theOpenFolderNameIsInViewEvenWhenItIsDeep() {
        var parent: String? = null
        repeat(8) { level -> parent = runBlocking { rig.files.createFolder("Level $level", parent) } }
        val file = rig.add("deep.txt", folderId = parent)
        showFiles()
        rig.environment.requests.open(file)
        waitFor { exists("file-row-$file") && exists("crumb-$parent") }
        compose.waitForIdle()
        compose.onNodeWithTag("crumb-$parent").assertIsDisplayed()
    }

    @Test
    fun anOpenNameDialogComesBackAfterRecreation() {
        listOf(FileDialog.Rename("F1", "draft.txt"), FileDialog.RenameFolder("D1", "Bills"), FileDialog.NewFolder(null), FileDialog.NewFolder("D1")).forEach { open ->
            val saved = with(FileUiState.Saver) { SaverScope { true }.save(FileUiState().apply { dialog = open }) }
            assertEquals(open, FileUiState.Saver.restore(saved!!)!!.dialog)
        }
        assertNull(with(FileUiState.Saver) { SaverScope { true }.save(FileUiState()) })
    }

    private fun saved(state: FileUiState): Any? = with(FileUiState.Saver) { SaverScope { true }.save(state) }

    @Test
    fun theOpenImageIsSavedAsItIsShownNow() {
        val state = FileUiState().apply { viewer = ViewerRequest(listOf("F1", "F2", "F3"), 0) }
        state.viewerShows(ViewerRequest(listOf("F1", "F3"), 1))
        assertEquals(ViewerRequest(listOf("F1", "F3"), 1), FileUiState.Saver.restore(saved(state)!!)!!.viewer)
        state.viewer = null
        state.viewerShows(ViewerRequest(listOf("F1", "F3"), 1))
        assertNull(saved(state))
    }

    @Test
    fun aVeryLongRowOfImagesIsSavedOnlyAroundTheOpenOne() {
        val ids = (1..5_000).map { "F$it" }
        listOf(0, 4_000, 4_999).forEach { index ->
            val state = FileUiState().apply { viewer = ViewerRequest(ids, index) }
            val restored = FileUiState.Saver.restore(saved(state)!!)!!.viewer!!
            assertEquals(FileUiState.MOST_SAVED_IMAGES, restored.ids.size)
            assertEquals(ids[index], restored.ids[restored.index])
        }
    }

    private fun restorable(content: @Composable () -> Unit): StateRestorationTester {
        val restorer = StateRestorationTester(compose)
        restorer.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides rig.tasks.environment, LocalFilesEnvironment provides rig.environment) {
                    if (showing) content()
                }
            }
        }
        return restorer
    }

    private fun textOf(tag: String): String? = compose.onAllNodesWithTag(tag).fetchSemanticsNodes()
        .firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    private fun assertTheViewerSurvivesRotation(targetType: String, targetId: String, content: @Composable () -> Unit) {
        val first = rig.add("one.png", targetType = targetType, targetId = targetId, mime = "image/png")
        rig.add("two.png", targetType = targetType, targetId = targetId, mime = "image/png")
        val restorer = restorable(content)
        waitFor { textShown("one.png") && textShown("two.png") }
        compose.onNodeWithText("one.png").performClick()
        waitFor { textOf("viewer-title") == "one.png" }
        val firstComesFirst = textOf("viewer-counter") == "1 / 2"
        compose.onNodeWithTag("viewer-page-$first").performTouchInput { if (firstComesFirst) swipeLeft() else swipeRight() }
        waitFor { textOf("viewer-title") == "two.png" }
        val position = textOf("viewer-counter")

        restorer.emulateSavedInstanceStateRestore()
        waitFor { textOf("viewer-title") == "two.png" }
        assertEquals(position, textOf("viewer-counter"))

        compose.onNodeWithTag("viewer-close").performClick()
        waitFor { !exists("image-viewer") }
        restorer.emulateSavedInstanceStateRestore()
        waitFor { textShown("one.png") }
        assertFalse(exists("image-viewer"))
    }

    @Test
    fun anOpenImageInFilesStaysOpenAfterRotation() =
        assertTheViewerSurvivesRotation("workspace", rig.workspace) { FilesScreen(rig.environment, 0.dp, {}, {}, {}) }

    @Test
    fun anOpenImageOfATaskStaysOpenAfterRotation() {
        val task = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Trip")) }
        assertTheViewerSurvivesRotation("task", task) { AttachmentsSection("task", task, {}) }
    }

    @Test
    fun anOpenImageOfANoteStaysOpenAfterRotation() {
        val note = runBlocking { rig.notes.create("Trip", "body") }
        assertTheViewerSurvivesRotation("note", note) { NoteAttachmentsSheet(note, onDismiss = {}, onMessage = {}) }
    }

    @Test
    fun searchTakesTheCursorWhenItOpensButNotAgainAfterRotation() {
        val restorer = restorable { FilesScreen(rig.environment, 0.dp, {}, {}, {}) }
        waitFor { exists("files-search-open") }
        compose.onNodeWithTag("files-search-open").performClick()
        waitFor { exists("files-search") }
        compose.onNodeWithTag("files-search").assertIsFocused()
        restorer.emulateSavedInstanceStateRestore()
        waitFor { exists("files-search") }
        compose.onNodeWithTag("files-search").assertIsNotFocused()
        compose.onNodeWithTag("files-search-close").performClick()
        waitFor { exists("files-search-open") }
        compose.onNodeWithTag("files-search-open").performClick()
        waitFor { exists("files-search") }
        compose.onNodeWithTag("files-search").assertIsFocused()
    }

    private fun showActionsFor(name: String) {
        val file = rig.add(name)
        val ui = FileUiState()
        ui.dialog = FileDialog.Actions(runBlocking { rig.files.file(file)!! })
        show { FileDialogsHost(ui, rig.environment, emptyList()) {} }
        waitFor { exists("file-actions") }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w360dp-h804dp")
    fun theFileSheetOpensFarEnoughToShowEveryAction() {
        showActionsFor("bill.txt")
        listOf("file-action-open", "file-action-share", "file-action-save", "file-action-rename", "file-action-delete").forEach {
            compose.onNodeWithTag(it).assertIsDisplayed()
        }
        assertTrue(textShown("Open with…"))
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land")
    fun theFileSheetScrollsToItsLastActionInLandscape() {
        showActionsFor("bill.txt")
        compose.onNodeWithTag("file-action-delete").performScrollTo().assertIsDisplayed()
    }

    private fun thumb(id: String): Boolean = compose.onAllNodesWithTag("file-thumb-$id", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aThumbnailAppearsWhenTheBackgroundDownloadLands() {
        val image = rig.add("photo.png", mime = "image/png")
        val stored = rig.query("SELECT local_path FROM file_rows WHERE id = '$image'").single()["local_path"]!!
        val bytes = File(rig.dir, stored).readBytes()
        File(rig.dir, stored).delete()
        showFiles()
        waitFor { exists("file-row-$image") }
        assertFalse(thumb(image))
        File(rig.dir, stored).writeBytes(bytes)
        compose.waitForIdle()
        assertFalse(thumb(image))
        runBlocking { downloads.emit(stored) }
        waitFor { thumb(image) }
    }

    @Test
    fun aFolderSubtitleUsesASingularOrPluralItemCount() {
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        rig.add("bill.txt", folderId = folder)
        showFiles()
        waitFor { exists("folder-row-$folder") && textShown("1 item") }
        assertEquals(1, compose.onAllNodesWithText("1 item", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun aFolderDeleteThatFailsSaysSoAndDoesNotReportItDeleted() {
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        val entity = runBlocking { rig.holder.db.filesDao().folder(folder)!! }
        val ui = FileUiState()
        val messages = ArrayList<String>()
        var deleted = false
        ui.dialog = FileDialog.DeleteFolder(entity, toBin = true) { deleted = true }
        show { FileDialogsHost(ui, rig.environment, emptyList()) { messages.add(it) } }
        waitFor { exists("folder-delete-confirm") }
        rig.failDatabase = true
        compose.onNodeWithTag("folder-delete-confirm").performClick()
        waitFor { messages.isNotEmpty() }
        rig.failDatabase = false
        assertEquals(listOf("Could not delete the folder"), messages)
        assertFalse(deleted)
        assertEquals(1, rig.query("SELECT id FROM folders").size)
    }

    private fun openSheet(fileId: String) {
        waitFor { exists("file-menu-$fileId") }
        compose.onNodeWithTag("file-menu-$fileId").performClick()
        waitFor { exists("file-actions") }
    }

    private fun nameLine(): String? = compose.onAllNodesWithTag("file-onedrive-name", useUnmergedTree = true).fetchSemanticsNodes()
        .firstOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    @Test
    fun theFileSheetShowsTheOneDriveSavedNameAndFollowsTheMirror() {
        val folder = runBlocking { rig.files.createFolder("Bills", null) }
        val file = rig.add("invoice.pdf", folderId = folder, mime = "application/pdf")
        val stored = rig.storedName(file)
        showFiles()
        waitFor { exists("folder-row-$folder") }
        compose.onNodeWithTag("folder-row-$folder").performClick()
        openSheet(file)
        waitFor { nameLine() == "Not in OneDrive yet" }
        rig.mirror(stored, "mirrored", "Files/Bills/2025/invoice (ab12cd).pdf")
        waitFor { nameLine() == "OneDrive: Files › Bills › 2025 › invoice (ab12cd).pdf" }
        rig.oneDriveOn.value = false
        waitFor { nameLine() == "OneDrive is off" }
        assertFalse(exists("file-onedrive-item"))
    }

    @Test
    fun aMissingFileShowsWhereItWasLastSavedItsItemIdAndWhenItWasLastSeen() {
        runBlocking { rig.settings.set("remft_date_format", "iso") }
        val file = rig.add("invoice.pdf", mime = "application/pdf")
        val stored = rig.storedName(file)
        rig.mirror(stored, "remote-missing", "Files/Bills/2025/invoice (ab12cd).pdf")
        rig.exec("UPDATE file_mirrors SET item_id = 'ITEM-42', mirrored_at = '2026-11-01T10:00:00.000Z', listed_at = '2026-11-12T08:00:00.000Z' WHERE local_path = '$stored'")
        showFiles()
        openSheet(file)
        waitFor { nameLine() == "Missing in OneDrive. Last saved at: Files › Bills › 2025 › invoice (ab12cd).pdf · last seen 2026-11-12" }
        assertTrue(textShown("OneDrive item id: ITEM-42"))
    }

    @Test
    fun aMissingFileWithNoRecordedLocationShowsWhereItBelongs() {
        val file = rig.add("invoice.pdf", mime = "application/pdf")
        val stored = rig.storedName(file)
        rig.mirror(stored, "missing", null)
        showFiles()
        openSheet(file)
        val name = MirrorPaths.fileName(file, "invoice.pdf", stored)
        waitFor { nameLine() == "Missing in OneDrive. It belongs at: Files › $name" }
    }

    @Test
    fun aTaskAttachmentSheetShowsTheOneDriveName() {
        val task = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Trip")) }
        val file = rig.add("ticket.pdf", targetType = "task", targetId = task, mime = "application/pdf")
        rig.mirror(rig.storedName(file), "mirrored", "Files/Tasks/Trip/ticket.pdf")
        show { AttachmentsSection("task", task, {}) }
        openSheet(file)
        waitFor { nameLine() == "OneDrive: Files › Tasks › Trip › ticket.pdf" }
    }

    @Test
    fun aNoteAttachmentSheetShowsTheOneDriveName() {
        val note = runBlocking { rig.notes.create("Trip", "body") }
        val file = rig.add("map.pdf", targetType = "note", targetId = note, mime = "application/pdf")
        rig.mirror(rig.storedName(file), "mirrored", "Files/Notes/Trip/map.pdf")
        show { AttachmentsSection("note", note, {}) }
        openSheet(file)
        waitFor { nameLine() == "OneDrive: Files › Notes › Trip › map.pdf" }
    }
    private fun selectable(tag: String): Boolean = compose.onAllNodes(hasTestTag(tag) and hasAnyAncestor(hasTestTag("onedrive-selectable")), useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    private fun openFolderDelete(folder: String) {
        compose.onNodeWithTag("folder-menu-$folder").performClick()
        waitFor { exists("folder-action-delete") }
        compose.onNodeWithTag("folder-action-delete").performClick()
    }

    @Test
    fun deletingAFolderWithEmptySubfoldersSaysTheyGoWithIt() {
        val top = runBlocking { rig.files.createFolder("Shell", null) }
        runBlocking { rig.files.createFolder("Inner", top) }
        runBlocking { rig.files.createFolder("Deep", rig.files.createFolder("Middle", top)) }
        val single = runBlocking { rig.files.createFolder("Single", null) }
        runBlocking { rig.files.createFolder("Only", single) }
        showFiles()
        waitFor { exists("folder-row-$top") && exists("folder-row-$single") }
        openFolderDelete(top)
        waitFor { textShown("The folder and its 3 empty subfolders go to the recycle bin together — you can restore them from Settings → Your data → Recycle bin.") }
        compose.onNodeWithText("Cancel").performClick()
        waitFor { !exists("folder-delete-confirm") }
        runBlocking { rig.settings.set("remft_bin_enabled", "false") }
        openFolderDelete(top)
        waitFor { textShown("The folder and its 3 empty subfolders are deleted. This cannot be undone.") }
        compose.onNodeWithText("Cancel").performClick()
        waitFor { !exists("folder-delete-confirm") }
        openFolderDelete(single)
        waitFor { textShown("The folder and its 1 empty subfolder are deleted. This cannot be undone.") }
        compose.onNodeWithText("Cancel").performClick()
        waitFor { !exists("folder-delete-confirm") }
        val empty = runBlocking { rig.files.createFolder("Empty", null) }
        waitFor { exists("folder-row-$empty") }
        openFolderDelete(empty)
        waitFor { textShown("The folder is empty. This cannot be undone.") }
    }

    @Test
    fun aFolderDeleteCheckThatFailsSaysSoInsteadOfCrashing() {
        val folder = runBlocking { rig.files.createFolder("Receipts", null) }
        val entity = runBlocking { rig.holder.db.filesDao().folder(folder)!! }
        val ui = FileUiState()
        val messages = ArrayList<String>()
        ui.dialog = FileDialog.FolderActions(entity)
        show { FileDialogsHost(ui, rig.environment, emptyList()) { messages.add(it) } }
        waitFor { exists("folder-action-delete") }
        rig.failDatabase = true
        compose.onNodeWithTag("folder-action-delete").performClick()
        waitFor { messages.isNotEmpty() }
        rig.failDatabase = false
        assertEquals(listOf("Could not delete the folder"), messages)
        assertFalse(exists("folder-delete-confirm"))
        assertFalse(exists("folder-delete-blocked"))
        assertEquals(1, rig.query("SELECT id FROM folders").size)
    }

    @Test
    fun aFileBeingUploadedAgainShowsItsRecordedPathAsUpdating() {
        val file = rig.add("invoice.pdf", mime = "application/pdf")
        val stored = rig.storedName(file)
        rig.mirror(stored, "failed", "Files/Bills/invoice.pdf")
        showFiles()
        openSheet(file)
        waitFor { nameLine() == "OneDrive: Files › Bills › invoice.pdf (updating)" }
        rig.mirror(stored, "uploading", null)
        waitFor { nameLine() == "Not in OneDrive yet" }
        rig.mirror(stored, "uploading", "Files/Bills/invoice.pdf")
        waitFor { nameLine() == "OneDrive: Files › Bills › invoice.pdf (updating)" }
    }

    @Test
    fun aFolderHoldingOnlyAnAttachmentIsNotCountedAsEmpty() {
        val folder = runBlocking { rig.files.createFolder("Trips", null) }
        val task = runBlocking { rig.tasks.repository.create(TaskDraft(title = "Trip")) }
        rig.add("ticket.pdf", targetType = "task", targetId = task, folderId = folder, mime = "application/pdf")
        assertEquals(folder, rig.query("SELECT folder_id FROM file_rows").single()["folder_id"])
        showFiles()
        waitFor { exists("folder-row-$folder") }
        waitFor { textShown("1 item") }
        assertFalse(textShown("0 items"))
        openFolderDelete(folder)
        waitFor { exists("folder-delete-blocked") }
    }

    @Test
    fun theOneDriveLineIsSelectable() {
        val file = rig.add("invoice.pdf", mime = "application/pdf")
        val stored = rig.storedName(file)
        rig.mirror(stored, "missing", "Files/invoice.pdf")
        rig.exec("UPDATE file_mirrors SET item_id = 'ITEM-7' WHERE local_path = '$stored'")
        showFiles()
        openSheet(file)
        waitFor { exists("file-onedrive-item") }
        assertTrue(selectable("file-onedrive-name"))
        assertTrue(selectable("file-onedrive-item"))
    }

    @Test
    fun aMissingFileWithNoLocationAtAllSaysNoneIsRecorded() {
        val file = rig.add("invoice.pdf", mime = "application/pdf")
        val row = runBlocking { rig.holder.db.filesDao().file(file)!! }.copy(localPath = "ghost.pdf")
        rig.mirror("ghost.pdf", "missing", null)
        val ui = FileUiState()
        ui.dialog = FileDialog.Actions(row)
        show { FileDialogsHost(ui, rig.environment, emptyList()) {} }
        waitFor { exists("file-actions") }
        waitFor { nameLine() == "Missing in OneDrive. No OneDrive location recorded." }
        assertFalse(exists("file-onedrive-item"))
        assertTrue(selectable("file-onedrive-name"))
    }
}
