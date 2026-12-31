package com.ftapps.remft.ui.notes

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.provider.DocumentsContract
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.notes.ExternalOpenResult
import com.ftapps.remft.testing.FakeDocumentProvider
import com.ftapps.remft.ui.notes.editor.ExternalMessage
import com.ftapps.remft.ui.notes.editor.NoteEditorScreen
import com.ftapps.remft.ui.notes.editor.NoteEditorViewModel
import com.ftapps.remft.ui.theme.RemftTheme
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
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h900dp")
class ExternalReadOnlyTest {
    @get:Rule
    val compose = createComposeRule()

    private val env = NotesTestEnvironment()
    private val file = File(env.dir, "plan.md").apply { writeText("start") }
    private val copy = File(env.dir, "copy.md").apply { writeText("") }
    private val registry = RecordingRegistry()

    @After
    fun tearDown() = env.close()

    private class RecordingRegistry : ActivityResultRegistry() {
        var requestCode: Int? = null
        var input: Any? = null

        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            this.requestCode = requestCode
            this.input = input
        }
    }

    private fun show(flags: Int): NoteEditorViewModel {
        FakeDocumentProvider.install(AUTHORITY, file, flags)
        assertTrue(runBlocking { env.external.open(FakeDocumentProvider.uri(AUTHORITY), fresh = true) } is ExternalOpenResult.Opened)
        val viewModel = NoteEditorViewModel(SavedStateHandle(mapOf("id" to null, "external" to true)), env.repository, env.external, env.settings, env.tasks.environment)
        val export = env.exportViewModel()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                RemftTheme { NoteEditorScreen(viewModel, export, onBack = {}) }
            }
        }
        compose.waitForIdle()
        return viewModel
    }

    private fun exists(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    @Test
    fun aReadOnlyFileSaysSoAndOffersANoteOrACopy() {
        val viewModel = show(DocumentsContract.Document.FLAG_SUPPORTS_DELETE)
        compose.onNodeWithText("Read-only — this file cannot be changed from here").assertIsDisplayed()
        compose.onNodeWithTag("external-read-only-help").assertIsDisplayed()
        compose.onNodeWithTag("external-save-as-note").assertIsDisplayed()
        assertFalse(exists("external-save"))
        compose.onNodeWithTag("note-source").performTextInput("more ")
        compose.waitForIdle()
        assertTrue(viewModel.dirty)
        val typed = viewModel.source.text
        compose.onNodeWithTag("external-save-copy").performClick()
        waitFor { registry.requestCode != null }
        assertEquals("plan.md", registry.input)
        compose.runOnIdle { registry.dispatchResult(registry.requestCode!!, Activity.RESULT_OK, Intent().setData(Uri.fromFile(copy))) }
        waitFor { !viewModel.dirty }
        assertEquals(typed, copy.readText())
        assertEquals("start", file.readText())
        assertEquals(typed, viewModel.source.text)
    }

    @Test
    fun aWritableFileOffersToSaveAndACopyOfItLeavesTheChangesUnsaved() {
        val viewModel = show(DocumentsContract.Document.FLAG_SUPPORTS_WRITE)
        assertTrue(exists("external-save"))
        assertFalse(exists("external-read-only-help"))
        assertFalse(exists("external-save-copy"))
        compose.onNodeWithTag("note-source").performTextInput("more ")
        compose.waitForIdle()
        compose.runOnIdle { viewModel.saveExternalCopy(Uri.fromFile(copy)) }
        waitFor { copy.readText() == viewModel.source.text }
        waitFor { viewModel.externalMessage == ExternalMessage.CopySaved }
        assertTrue(viewModel.dirty)
        assertEquals("start", file.readText())
    }

    private companion object {
        const val AUTHORITY = "com.ftapps.remft.test.documents"
    }
}
