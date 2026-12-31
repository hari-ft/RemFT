package com.ftapps.remft.ui.notes

import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.notes.NotesRepository
import com.ftapps.remft.domain.notes.NoteText
import com.ftapps.remft.ui.notes.editor.ExternalMessage
import com.ftapps.remft.ui.notes.editor.LoadState
import com.ftapps.remft.ui.notes.editor.NoteEditorViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class NoteEditorViewModelTest {
    private val env = NotesTestEnvironment()

    @After
    fun tearDown() = env.close()

    private fun handle(id: String?) = SavedStateHandle(mapOf("id" to id, "external" to false))

    private fun open(id: String?, repository: NotesRepository = env.repository, saved: SavedStateHandle = handle(id)) =
        NoteEditorViewModel(saved, repository, env.external, env.settings, env.tasks.environment)

    private fun idleUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun notes() = runBlocking { env.repository.observeList().first().mapNotNull { env.repository.get(it.id) } }

    private fun opened(id: String): NoteEditorViewModel {
        val viewModel = open(id)
        idleUntil { viewModel.load == LoadState.Ready }
        Thread.sleep(5)
        return viewModel
    }

    private fun openedIn(store: ViewModelStore, id: String): NoteEditorViewModel {
        val viewModel = ViewModelProvider.create(store, viewModelFactory { initializer { open(id) } })[NoteEditorViewModel::class]
        idleUntil { viewModel.load == LoadState.Ready }
        return viewModel
    }

    private fun markdownOf(id: String) = runBlocking { env.repository.get(id)?.contentMarkdown }

    private fun restoreDatabase(change: (SQLiteDatabase) -> Unit) {
        env.holder.detachForRestore()?.close()
        SQLiteDatabase.openDatabase(env.holder.file.path, null, SQLiteDatabase.OPEN_READWRITE).use(change)
        env.holder.reopenAfterRestore()
    }

    private fun restoreThatFails(during: () -> Unit) {
        env.holder.detachForRestore()?.close()
        during()
        env.holder.keepAfterFailedRestore()
        env.holder.reopenAfterRestore()
        env.holder.db.openHelper.writableDatabase
    }

    private fun typeAtTheLastMoment(viewModel: NoteEditorViewModel) {
        viewModel.onSourceChange(TextFieldValue("typed at the last moment"))
        viewModel.flush()
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(200)
    }

    private fun restoreNote(id: String, markdown: String) = restoreDatabase { db ->
        db.execSQL(
            "UPDATE notes SET content_markdown = ?, updated_at = '2026-01-01T00:00:00.000Z' WHERE id = ?",
            arrayOf<Any>(markdown, id),
        )
    }

    @Test
    fun theTitleAutosaveEchoKeepsATrailingSpaceAndTheCursor() {
        val id = runBlocking { env.repository.create("Plan", "body") }
        val viewModel = opened(id)
        viewModel.onTitleChange(TextFieldValue("Meeting ", TextRange(8)))
        runBlocking { viewModel.save() }
        val stored = runBlocking { env.repository.get(id)!! }
        assertEquals("Meeting", stored.title)
        idleUntil { viewModel.updatedAt == stored.updatedAt }
        assertEquals("Meeting ", viewModel.title.text)
        assertEquals(TextRange(8), viewModel.title.selection)
    }

    @Test
    fun anEmptyTitleStaysEmptyAfterItIsSavedAsUntitled() {
        val id = runBlocking { env.repository.create("Plan", "body") }
        val viewModel = opened(id)
        viewModel.onTitleChange(TextFieldValue("", TextRange(0)))
        runBlocking { viewModel.save() }
        val stored = runBlocking { env.repository.get(id)!! }
        assertEquals("Untitled", stored.title)
        idleUntil { viewModel.updatedAt == stored.updatedAt }
        assertEquals("", viewModel.title.text)
    }

    @Test
    fun aTitleChangedElsewhereStillReachesTheField() {
        val id = runBlocking { env.repository.create("Plan", "body") }
        val viewModel = opened(id)
        runBlocking { env.repository.save(id, "Renamed", "body") }
        idleUntil { viewModel.title.text == "Renamed" }
    }

    @Test
    fun leavingWhileTheLastSaveIsRunningStillStoresTheEdits() {
        val gate = CompletableDeferred<String>()
        val slow = NotesRepository(env.holder, { gate.await() }, env.settings, env.attachments, { "Untitled" })
        val store = ViewModelStore()
        val viewModel = ViewModelProvider.create(store, viewModelFactory { initializer { open(null, slow) } })[NoteEditorViewModel::class]
        viewModel.onTitleChange(TextFieldValue("Trip"))
        viewModel.onSourceChange(TextFieldValue("- tickets"))
        viewModel.flush()
        shadowOf(Looper.getMainLooper()).idle()
        store.clear()
        gate.complete(NotesTestEnvironment.WORKSPACE)
        idleUntil { notes().isNotEmpty() }
        Thread.sleep(300)
        val all = notes()
        assertEquals(1, all.size)
        assertEquals("Trip", all[0].title)
        assertEquals("- tickets", all[0].contentMarkdown)
    }

    @Test
    fun editsMadeAfterAnInFlightSaveAreStoredWhenLeaving() {
        val id = runBlocking { env.repository.create("Plan", "one") }
        val store = ViewModelStore()
        val viewModel = ViewModelProvider.create(store, viewModelFactory { initializer { open(id) } })[NoteEditorViewModel::class]
        idleUntil { viewModel.load == LoadState.Ready }
        viewModel.onSourceChange(TextFieldValue("two"))
        viewModel.flush()
        viewModel.onSourceChange(TextFieldValue("three"))
        store.clear()
        idleUntil { runBlocking { env.repository.get(id)?.contentMarkdown } == "three" }
        Thread.sleep(300)
        assertEquals("three", runBlocking { env.repository.get(id)?.contentMarkdown })
    }

    @Test
    fun theCreatedIdIsKeptSoARestoredEditorDoesNotCreateASecondNote() {
        val saved = handle(null)
        val viewModel = open(null, saved = saved)
        viewModel.onSourceChange(TextFieldValue("first"))
        runBlocking { viewModel.save() }
        val created = saved.get<String>("id")
        assertNotNull(created)
        assertEquals(viewModel.noteId, created)
        val restored = open(created, saved = handle(created))
        idleUntil { restored.load == LoadState.Ready }
        restored.onSourceChange(TextFieldValue("second"))
        runBlocking { restored.save() }
        val all = notes()
        assertEquals(1, all.size)
        assertEquals("second", all[0].contentMarkdown)
    }

    @Test
    fun aNewNoteShowsChangesMadeElsewhereOnceItIsSaved() {
        val viewModel = open(null)
        viewModel.onSourceChange(TextFieldValue("first"))
        runBlocking { viewModel.save() }
        idleUntil { viewModel.updatedAt != null }
        assertEquals("first", viewModel.source.text)
        Thread.sleep(5)
        runBlocking { env.repository.save(viewModel.noteId!!, "Renamed", "changed elsewhere") }
        idleUntil { viewModel.source.text == "changed elsewhere" }
        assertEquals("Renamed", viewModel.title.text)
        assertFalse(viewModel.dirty)
    }

    @Test
    fun aFullNoteTakesNoMoreTextAndSaysSo() {
        val full = "a".repeat(NoteText.MARKDOWN_MAX_BYTES)
        val viewModel = opened(runBlocking { env.repository.create("Plan", full) })
        viewModel.onSourceChange(TextFieldValue(full + "b"))
        assertEquals(ExternalMessage.NoteFull, viewModel.externalMessage)
        assertTrue(viewModel.source.text == full)
        assertFalse(viewModel.dirty)
        viewModel.onSourceChange(TextFieldValue(full.dropLast(1)))
        assertTrue(viewModel.dirty)
    }

    @Test
    fun typingFromBeforeARestoreIsNeverSavedOverTheRestoredNote() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val store = ViewModelStore()
        val viewModel = openedIn(store, id)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        restoreNote(id, "restored")
        runBlocking { viewModel.save() }
        assertEquals("restored", markdownOf(id))
        store.clear()
        Thread.sleep(300)
        assertEquals("restored", markdownOf(id))
    }

    @Test
    fun leavingTheEditorAfterARestoreKeepsTheRestoredNote() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val store = ViewModelStore()
        val viewModel = openedIn(store, id)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        restoreNote(id, "restored")
        store.clear()
        Thread.sleep(300)
        assertEquals("restored", markdownOf(id))
    }

    @Test
    fun theEditorShowsTheRestoredTextAndSavesWhatIsTypedAfterwards() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val viewModel = opened(id)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        restoreNote(id, "restored")
        assertEquals("restored", markdownOf(id))
        idleUntil { viewModel.source.text == "restored" }
        assertFalse(viewModel.dirty)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        Thread.sleep(300)
        assertEquals("restored", markdownOf(id))
        viewModel.onSourceChange(TextFieldValue("typed after the restore"))
        runBlocking { viewModel.save() }
        assertEquals("typed after the restore", markdownOf(id))
    }

    @Test
    fun aNewNoteTypedBeforeARestoreIsNotCreatedInTheRestoredDatabase() {
        val viewModel = open(null)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        restoreDatabase { }
        runBlocking { viewModel.save() }
        assertTrue(notes().isEmpty())
        assertTrue(viewModel.closed)
    }

    @Test
    fun aNoteStillBeingCreatedDuringTheSwapIsNotCreatedInTheRestoredDatabase() {
        val gate = CompletableDeferred<String>()
        val slow = NotesRepository(env.holder, { gate.await() }, env.settings, env.attachments, { "Untitled" })
        val viewModel = open(null, slow)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        viewModel.flush()
        shadowOf(Looper.getMainLooper()).idle()
        restoreDatabase { }
        gate.complete(NotesTestEnvironment.WORKSPACE)
        idleUntil { viewModel.closed }
        assertTrue(notes().isEmpty())
    }

    @Test
    fun openTypingIsStoredInTheOldDatabaseBeforeTheRestoreReplacesIt() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val viewModel = opened(id)
        viewModel.onSourceChange(TextFieldValue("typed before the restore"))
        val fresh = open(null)
        fresh.onSourceChange(TextFieldValue("new note"))
        runBlocking { env.holder.saveOpenWork() }
        assertEquals(setOf("typed before the restore", "new note"), notes().map { it.contentMarkdown }.toSet())
        restoreNote(id, "restored")
        runBlocking { viewModel.save() }
        assertEquals("restored", markdownOf(id))
    }

    @Test
    fun typingDuringARestoreThatFailsIsStoredInTheOldNote() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val viewModel = opened(id)
        restoreThatFails { typeAtTheLastMoment(viewModel) }
        idleUntil { markdownOf(id) == "typed at the last moment" }
        assertEquals("typed at the last moment", viewModel.source.text)
        assertFalse(viewModel.closed)
    }

    @Test
    fun leavingTheEditorDuringARestoreThatFailsStillStoresTheTyping() {
        val id = runBlocking { env.repository.create("Plan", "old") }
        val store = ViewModelStore()
        val viewModel = openedIn(store, id)
        restoreThatFails {
            viewModel.onSourceChange(TextFieldValue("typed at the last moment"))
            store.clear()
        }
        idleUntil { markdownOf(id) == "typed at the last moment" }
    }

    @Test
    fun aNewNoteTypedDuringARestoreThatFailsIsCreatedOnce() {
        val viewModel = open(null)
        restoreThatFails { typeAtTheLastMoment(viewModel) }
        idleUntil { notes().isNotEmpty() }
        Thread.sleep(300)
        assertEquals(listOf("typed at the last moment"), notes().map { it.contentMarkdown })
        assertFalse(viewModel.closed)
    }
}
