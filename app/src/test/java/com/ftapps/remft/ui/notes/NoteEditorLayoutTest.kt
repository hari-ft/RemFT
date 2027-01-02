package com.ftapps.remft.ui.notes

import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.ui.notes.editor.NoteEditorScreen
import com.ftapps.remft.ui.notes.editor.NoteEditorViewModel
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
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
@Config(qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteEditorLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val env = NotesTestEnvironment()

    @After
    fun tearDown() = env.close()

    private var density = 1f

    private fun show(id: String?, fontScale: Float, external: Boolean = false) {
        val viewModel = NoteEditorViewModel(SavedStateHandle(mapOf("id" to id, "external" to external)), env.repository, env.external, env.settings, env.tasks.environment)
        val export = env.exportViewModel()
        compose.setContent {
            density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                RemftTheme { NoteEditorScreen(viewModel, export, onBack = {}) }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("note-toolbar").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.single()
    }

    private fun assertLabelInFull(text: String) {
        val layout = layoutOf(text)
        assertEquals(text, 1, layout.lineCount)
        assertFalse(text, layout.didOverflowHeight)
        assertFalse(text, layout.isLineEllipsized(0))
        assertTrue(text, layout.getLineRight(0) <= layout.size.width + 0.5f)
        val bounds = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(text, bounds.width >= layout.size.width - 1f)
    }

    @Test
    fun modeLabelsShowInFullAtNormalFontScale() {
        show(null, 1f)
        assertLabelInFull("Source")
        assertLabelInFull("Reading")
    }

    @Test
    fun modeLabelsStayReadableAtLargerFontScale() {
        show(null, 1.3f)
        assertLabelInFull("Source")
        assertLabelInFull("Reading")
    }

    @Test
    fun oneWordAndOneCharacterAreSaidInTheSingular() {
        val id = runBlocking { env.repository.create("Short", "w") }
        show(id, 1f)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("1 word · 1 character").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theWordCountDoesNotPushTheFormatButtonsOffAtDoubleFontScale() {
        val id = runBlocking { env.repository.create("Long", (1..1000).joinToString(" ") { "w" }) }
        show(id, 2f)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("1000 words", substring = true).fetchSemanticsNodes().isNotEmpty() }
        listOf("action-bold", "action-italic").forEach { tag ->
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag ${bounds.width}", bounds.width >= ICON_BUTTON_DP * density - 0.5f)
        }
    }

    private fun boundsOf(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun assertTheWordCountIsShownInFull(fontScale: Float) {
        val id = runBlocking { env.repository.create("Long", (1..1000).joinToString(" ") { "w" }) }
        show(id, fontScale)
        val text = "1000 words · 1999 characters"
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        assertLabelInFull(text)
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val counts = boundsOf("note-counts")
        assertTrue("$counts", counts.left >= screen.left && counts.right <= screen.right + 0.5f)
        listOf("mode-source", "mode-reading", "open-outline", "open-find", "note-toolbar").forEach { tag ->
            assertFalse("$tag ${boundsOf(tag)} $counts", counts.overlaps(boundsOf(tag)))
        }
    }

    @Test
    fun theWordCountIsShownInFullAtNormalFontScale() = assertTheWordCountIsShownInFull(1f)

    @Test
    fun theWordCountIsShownInFullAtLargerFontScale() = assertTheWordCountIsShownInFull(1.5f)

    private fun places(): Map<String, Offset> =
        listOf("mode-bar", "mode-source", "mode-reading", "open-outline", "open-find", "note-toolbar", "note-title").associateWith { boundsOf(it).topLeft }

    private fun assertNothingMovesWhenSavedAppears(fontScale: Float) {
        show(null, fontScale)
        val before = places()
        val counts = boundsOf("note-counts")
        compose.onNodeWithTag("note-title").performTextInput("Plan")
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
        assertLabelInFull("Saved")
        assertEquals(before, places())
        assertEquals(counts, boundsOf("note-counts"))
    }

    @Test
    fun nothingMovesWhenSavedAppearsAtNormalFontScale() = assertNothingMovesWhenSavedAppears(1f)

    @Test
    fun nothingMovesWhenSavedAppearsAtLargerFontScale() = assertNothingMovesWhenSavedAppears(1.5f)

    @Test
    @Config(qualifiers = "w320dp-h800dp")
    fun nothingMovesWhenAnOpenedFileGetsUnsavedChangesAtDoubleFontScale() {
        val file = File(env.dir, "plan.md").apply { writeText("start") }
        runBlocking { env.external.open(Uri.fromFile(file), fresh = true) }
        show(null, 2f, external = true)
        val before = places()
        compose.onNodeWithTag("note-source").performTextInput("more ")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Unsaved changes").fetchSemanticsNodes().isNotEmpty() }
        assertLabelInFull("Unsaved changes")
        assertEquals(before, places())
    }

    @Test
    fun findKeepsAFullTouchTargetAndTheSavedStateStaysVisibleAtDoubleFontScale() {
        show(null, 2f)
        compose.onNodeWithTag("note-title").performTextInput("Plan")
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val outline = compose.onNodeWithTag("open-outline").fetchSemanticsNode().boundsInRoot
        val find = compose.onNodeWithTag("open-find").fetchSemanticsNode().boundsInRoot
        listOf(outline, find).forEach { bounds ->
            assertTrue("$bounds", bounds.width >= ICON_BUTTON_DP * density - 0.5f)
            assertTrue("$bounds", bounds.height >= ICON_BUTTON_DP * density - 0.5f)
        }
        assertTrue("$outline $find", find.center.x - outline.center.x >= TOUCH_TARGET_DP * density - 0.5f)
        assertTrue("$find", find.right + (TOUCH_TARGET_DP - ICON_BUTTON_DP) / 2 * density <= screen.right + 0.5f)
        assertLabelInFull("Saved")
        val saved = compose.onNodeWithText("Saved", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(saved.width > 0f && saved.right <= screen.right + 0.5f)
        assertLabelInFull("Source")
        assertLabelInFull("Reading")
    }

    @Test
    fun theHeaderIsAsHighAsOnTheOtherScreens() {
        show(null, 1f)
        val back = compose.onNodeWithTag("back").fetchSemanticsNode().boundsInRoot
        val modes = compose.onNodeWithTag("mode-bar").fetchSemanticsNode().boundsInRoot
        assertEquals((Sizes.topBar / 2 + Space.x1).value * density, modes.top - back.center.y, 1f)
    }

    @Test
    fun findScrollsTheTextToTheMatch() {
        val id = runBlocking { env.repository.create("Long", (1..300).joinToString("\n") { "line $it" } + "\nneedle") }
        show(id, 1f)
        compose.onNodeWithTag("open-find").performClick()
        compose.waitForIdle()
        assertTrue(sourceTop() > 0f)
        compose.onNodeWithTag("find-field").performTextInput("needle")
        compose.waitUntil(5_000) { sourceTop() < -FAR_DOWN_DP * density }
    }

    private fun sourceTop(): Float = compose.onNodeWithTag("note-source").fetchSemanticsNode().positionInRoot.y

    private companion object {
        const val FAR_DOWN_DP = 3_000f
        const val TOUCH_TARGET_DP = 48f
        const val ICON_BUTTON_DP = 40f
    }
}
