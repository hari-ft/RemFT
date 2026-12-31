package com.ftapps.remft.data.notes

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.ui.notes.NotesTestEnvironment
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExternalDocumentStoreTest {
    private val env = NotesTestEnvironment()
    private val store get() = env.external
    private val file = File(env.dir, "plan.md")
    private val uri = Uri.fromFile(file)

    @After
    fun tearDown() = env.close()

    private suspend fun open(): ExternalSession = (store.open(uri, fresh = true) as ExternalOpenResult.Opened).session

    @Test
    fun aWindowsFileKeepsItsLineEndingsWhenItIsSaved() = runBlocking {
        file.writeText("# Plan\r\n\r\none\r\ntwo\r\n")
        val session = open()
        assertEquals("# Plan\n\none\ntwo\n", session.markdown)
        assertTrue(store.save("# Plan\n\none\nand a half\ntwo\n", force = false) is ExternalSaveOutcome.Saved)
        assertEquals("# Plan\r\n\r\none\r\nand a half\r\ntwo\r\n", file.readText())
        assertTrue(store.save("one\ntwo\n", force = false) is ExternalSaveOutcome.Saved)
        assertEquals("one\r\ntwo\r\n", file.readText())
    }

    @Test
    fun aCopyOfAWindowsFileHasTheSameLineEndings() = runBlocking {
        file.writeText("one\r\ntwo\r\n")
        open()
        val copy = File(env.dir, "copy.md").apply { writeText("") }
        assertTrue(store.saveCopy(Uri.fromFile(copy), "one\nthree\n"))
        assertEquals("one\r\nthree\r\n", copy.readText())
        assertEquals("one\r\ntwo\r\n", file.readText())
    }

    @Test
    fun openingAFileAgainBringsBackTypingThatWasNotSaved() = runBlocking {
        file.writeText("start")
        assertNull(open().unsaved)
        store.keepDraft(uri.toString(), "start and typed")
        val again = open()
        assertEquals("start and typed", again.unsaved)
        assertEquals("start", again.markdown)
        assertEquals("start", file.readText())
    }

    @Test
    fun takingTheNewerFileDropsTheTypingThatWasNotSaved() = runBlocking {
        file.writeText("start")
        open()
        store.keepDraft(uri.toString(), "start and typed")
        file.writeText("changed elsewhere")
        val reloaded = (store.reload() as ExternalOpenResult.Opened).session
        assertEquals("changed elsewhere", reloaded.markdown)
        assertNull(reloaded.unsaved)
        assertNull(open().unsaved)
    }
}
