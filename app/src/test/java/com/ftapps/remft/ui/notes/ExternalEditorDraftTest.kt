package com.ftapps.remft.ui.notes

import android.net.Uri
import android.os.Looper
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.notes.ExternalDocumentStore
import com.ftapps.remft.data.notes.ExternalOpenResult
import com.ftapps.remft.domain.notes.NoteText
import com.ftapps.remft.ui.notes.editor.ExternalMessage
import com.ftapps.remft.ui.notes.editor.LoadState
import com.ftapps.remft.ui.notes.editor.NoteEditorViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.CountDownLatch

@RunWith(AndroidJUnit4::class)
class ExternalEditorDraftTest {
    private val env = NotesTestEnvironment()
    private val file = File(env.dir, "plan.md").apply { writeText("start") }
    private val uri = Uri.fromFile(file)
    private val draftsDir = File(env.context.noBackupFilesDir, ExternalDocumentStore.DRAFTS_FOLDER)

    @After
    fun tearDown() = env.close()

    private fun handle() = SavedStateHandle(mapOf("id" to null, "external" to true))

    private fun editor(saved: SavedStateHandle, store: ExternalDocumentStore = env.external) =
        NoteEditorViewModel(saved, env.repository, store, env.settings, env.tasks.environment)

    private fun openEditor(saved: SavedStateHandle = handle()): NoteEditorViewModel {
        assertTrue(runBlocking { env.external.open(uri, fresh = true) } is ExternalOpenResult.Opened)
        return editor(saved)
    }

    private fun editorAfterProcessDeath(saved: SavedStateHandle): NoteEditorViewModel {
        val viewModel = editor(saved, ExternalDocumentStore(env.context, env.settings))
        idleUntil { viewModel.load != LoadState.Loading }
        return viewModel
    }

    private fun drafts(): List<File> = draftsDir.listFiles().orEmpty().filter { it.extension == "json" }

    private fun idleUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun typeAndLeaveTheApp(viewModel: NoteEditorViewModel, text: String) {
        viewModel.onSourceChange(TextFieldValue(text))
        viewModel.flush()
        idleUntil { drafts().isNotEmpty() }
    }

    @Test
    fun typingInAFileSurvivesProcessDeathAndIsOnlyWrittenBySaving() {
        val saved = handle()
        val first = openEditor(saved)
        typeAndLeaveTheApp(first, "start and typed")
        val restored = editorAfterProcessDeath(saved)
        assertEquals(LoadState.Ready, restored.load)
        assertEquals("start and typed", restored.source.text)
        assertEquals(first.title.text, restored.title.text)
        assertTrue(restored.dirty)
        assertEquals("start", file.readText())
        restored.saveExternal(force = false)
        idleUntil { restored.externalMessage == ExternalMessage.Saved }
        assertEquals("start and typed", file.readText())
        assertFalse(restored.dirty)
        idleUntil { drafts().isEmpty() }
    }

    @Test
    fun aFileChangedWhileTheTypingWaitedStillAsksWhatToDo() {
        val saved = handle()
        typeAndLeaveTheApp(openEditor(saved), "start and typed")
        file.writeText("changed elsewhere")
        val restored = editorAfterProcessDeath(saved)
        assertEquals("start and typed", restored.source.text)
        restored.saveExternal(force = false)
        idleUntil { restored.conflict }
        assertEquals("changed elsewhere", file.readText())
        assertTrue(restored.dirty)
        assertEquals(1, drafts().size)
    }

    @Test
    fun aDocumentWithoutTypingIsOpenedAgainAfterProcessDeath() {
        val saved = handle()
        openEditor(saved)
        val restored = editorAfterProcessDeath(saved)
        assertEquals(LoadState.Ready, restored.load)
        assertEquals("start", restored.source.text)
        assertFalse(restored.dirty)
        assertTrue(drafts().isEmpty())
    }

    @Test
    fun discardingRemovesTheKeptTyping() {
        val viewModel = openEditor()
        typeAndLeaveTheApp(viewModel, "start and typed")
        viewModel.discardExternal()
        idleUntil { drafts().isEmpty() }
        assertFalse(viewModel.dirty)
        assertEquals("start", file.readText())
    }

    @Test
    fun typingDuringASaveIsStillUnsavedAfterwards() {
        val viewModel = openEditor()
        viewModel.onSourceChange(TextFieldValue("first"))
        val gate = CountDownLatch(1)
        shadowOf(env.context.contentResolver).registerInputStreamSupplier(uri) {
            gate.await()
            file.inputStream()
        }
        viewModel.saveExternalAndClose(asNote = false)
        shadowOf(Looper.getMainLooper()).idle()
        viewModel.onSourceChange(TextFieldValue("first and more"))
        gate.countDown()
        idleUntil { viewModel.externalMessage == ExternalMessage.Saved }
        assertEquals("first", file.readText())
        assertEquals("first and more", viewModel.source.text)
        assertTrue(viewModel.dirty)
        assertFalse(viewModel.closed)
        idleUntil { drafts().isNotEmpty() }
    }

    @Test
    fun aFileTooBigForANoteStaysOpenAndSaysSo() {
        file.writeText("a".repeat(NoteText.MARKDOWN_MAX_BYTES + 1))
        val viewModel = openEditor()
        viewModel.saveExternalAndClose(asNote = true)
        idleUntil { viewModel.externalMessage != null }
        assertEquals(ExternalMessage.TooBigForNote, viewModel.externalMessage)
        assertFalse(viewModel.closed)
        assertTrue(runBlocking { env.repository.observeList().first() }.isEmpty())
    }
}
