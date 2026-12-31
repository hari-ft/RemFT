package com.ftapps.remft.data.notes

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.backup.BackupDatabases
import com.ftapps.remft.data.backup.BackupRig
import com.ftapps.remft.data.backup.StagedDatabaseInvalid
import com.ftapps.remft.data.db.DatabaseReplaced
import com.ftapps.remft.data.tasks.PendingDeletes
import com.ftapps.remft.di.TasksModule
import com.ftapps.remft.domain.backup.ValidatedBackup
import com.ftapps.remft.ui.tasks.UndoCenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotesRestoreTest {
    private val rig = BackupRig()
    private val service = rig.service()
    private val notes = NotesRepository(
        holder = rig.holder,
        workspaceId = { BackupRig.WORKSPACE },
        settings = rig.store,
        attachmentsDir = rig.paths.filesDir,
        untitled = { "Untitled" },
    )
    private val pending = TasksModule.pendingDeletes(rig.holder)
    private val undo = UndoCenter(pending)

    @After
    fun tearDown() = rig.close()

    private suspend fun backup(): ValidatedBackup = service.validate(service.build().zip.inputStream())

    private suspend fun restoreThatFails() {
        val backup = backup()
        BackupDatabases.withDatabase(backup.dbFile) { it.version = 4 }
        try {
            service.restore(backup)
            fail("a database with the wrong version was swapped in")
        } catch (_: StagedDatabaseInvalid) {
        }
    }

    private fun openAgain() {
        rig.holder.reopenAfterRestore()
        rig.holder.db.openHelper.writableDatabase
    }

    @Test
    fun aNoteWaitingToBeDeletedComesBackWithTheRestoreAndStays() = runBlocking {
        rig.seed()
        val backup = backup()
        undo.post(NOTE, "deleted") { notes.delete(NOTE) }
        service.restore(backup)
        openAgain()
        assertNotNull(notes.get(NOTE))
        assertNull(undo.current.value)
        delay(PendingDeletes.UNDO_WINDOW_MS + 500)
        assertNotNull(notes.get(NOTE))
        assertTrue(pending.ids.value.isEmpty())
    }

    @Test
    fun aNoteWaitingToBeDeletedIsStillDeletedWhenTheRestoreFails() = runBlocking {
        rig.seed()
        undo.post(NOTE, "deleted") { notes.delete(NOTE) }
        restoreThatFails()
        openAgain()
        assertNull(notes.get(NOTE))
    }

    @Test
    fun typingStillOnItsWayWhenARestoreFailsIsStored() = runBlocking {
        rig.seed()
        assertNotNull(notes.get(NOTE))
        val from = notes.generation
        restoreThatFails()
        val late = async(Dispatchers.IO) { notes.save(NOTE, "Groceries", "typed at the last moment", from) }
        delay(300)
        assertFalse(late.isCompleted)
        openAgain()
        assertTrue(withTimeout(10_000) { late.await() })
        assertEquals("typed at the last moment", notes.get(NOTE)?.contentMarkdown)
    }

    @Test
    fun typingStillOnItsWayIsNotWrittenOverTheRestoredNote() = runBlocking {
        rig.seed()
        val backup = backup()
        val from = notes.generation
        service.restore(backup)
        val late = async(Dispatchers.IO) { runCatching { notes.save(NOTE, "Groceries", "typed at the last moment", from) } }
        delay(300)
        openAgain()
        assertTrue(withTimeout(10_000) { late.await() }.exceptionOrNull() is DatabaseReplaced)
        assertEquals("# List", notes.get(NOTE)?.contentMarkdown)
    }

    private companion object {
        const val NOTE = "01JC00000000000000000000N1"
    }
}
