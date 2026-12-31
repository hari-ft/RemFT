package com.ftapps.remft.ui.notes

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.remember
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.ui.notes.editor.NoteEditorScreen
import com.ftapps.remft.ui.notes.editor.NoteEditorViewModel
import com.ftapps.remft.ui.notes.export.NoteExportFormat
import com.ftapps.remft.ui.notes.export.NoteExportHost
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w804dp-h360dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteEditorLandscapeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val env = NotesTestEnvironment()

    @After
    fun tearDown() = env.close()

    private fun show(external: Boolean = false): NoteEditorViewModel {
        val viewModel = NoteEditorViewModel(SavedStateHandle(mapOf("id" to null, "external" to external)), env.repository, env.external, env.settings, env.tasks.environment)
        val export = env.exportViewModel()
        compose.setContent { RemftTheme { NoteEditorScreen(viewModel, export, onBack = {}) } }
        compose.waitForIdle()
        return viewModel
    }

    private fun insets(keyboardDp: Int, navigationDp: Int = 0) {
        val density = compose.activity.resources.displayMetrics.density
        val content = compose.activity.findViewById<ViewGroup>(android.R.id.content)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (navigationDp * density).toInt()))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboardDp * density).toInt()))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), navigationDp > 0)
            .setVisible(WindowInsetsCompat.Type.ime(), keyboardDp > 0)
            .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(content, insets) }
        compose.waitForIdle()
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun shown(tag: String) = exists(tag) && compose.onNodeWithTag(tag).isDisplayed()

    @Test
    fun theBarsMakeRoomForTheTextWhileTheKeyboardIsOpen() {
        show()
        compose.onNodeWithTag("note-source").performClick()
        insets(keyboardDp = 0)
        listOf("mode-bar", "note-toolbar", "note-title", "note-source").forEach { assertTrue(it, shown(it)) }
        insets(keyboardDp = 180)
        listOf("mode-bar", "note-toolbar", "note-title").forEach { assertFalse(it, shown(it)) }
        assertTrue(shown("note-source"))
        insets(keyboardDp = 0)
        listOf("mode-bar", "note-toolbar", "note-title", "note-source").forEach { assertTrue(it, shown(it)) }
    }

    @Test
    fun theTitleStaysWhileItIsBeingTyped() {
        show()
        compose.onNodeWithTag("note-title").performClick()
        insets(keyboardDp = 180)
        assertTrue(shown("note-title"))
        assertFalse(shown("mode-bar"))
    }

    @Test
    fun theTextEndsWhereTheKeyboardStarts() {
        show()
        compose.onNodeWithTag("mode-reading").performClick()
        compose.waitUntil(5_000) { exists("markdown-view") }
        insets(keyboardDp = 180, navigationDp = 48)
        val root = compose.onRoot().getBoundsInRoot()
        val text = compose.onNodeWithTag("markdown-view").getBoundsInRoot()
        assertEquals((root.bottom - 180.dp).value, text.bottom.value, 1f)
    }

    @Test
    fun everyChoiceAboutAChangedFileCanBeReached() {
        val file = File(env.dir, "plan.md").apply { writeText("start") }
        runBlocking { env.external.open(Uri.fromFile(file), fresh = true) }
        val viewModel = show(external = true)
        file.writeText("changed elsewhere")
        compose.runOnIdle { viewModel.saveExternal(force = false) }
        compose.waitUntil(10_000) { exists("conflict-overwrite") }
        compose.onNodeWithTag("conflict-overwrite").performScrollTo().performClick()
        compose.waitUntil(10_000) { file.readText() == "start" }
    }

    @Test
    fun theExportChoicesScrollWhenTheyDoNotFit() {
        val export = env.exportViewModel()
        compose.setContent { RemftTheme { NoteExportHost(export, remember { SnackbarHostState() }) } }
        compose.runOnIdle { export.exportContent(NoteExportFormat.Markdown, "Packing list", "# Tent", null) }
        compose.waitUntil(10_000) { exists("export-save") }
        compose.onNodeWithTag("export-save").performScrollTo()
    }
}
