package com.ftapps.remft.data.notes

import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.testing.FakeDocumentProvider
import com.ftapps.remft.ui.notes.NotesTestEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ExternalDocumentStoreTest {
    private val env = NotesTestEnvironment()
    private val store get() = env.external
    private val file = File(env.dir, "plan.md")
    private val uri = Uri.fromFile(file)
    private val drafts = File(env.context.noBackupFilesDir, ExternalDocumentStore.DRAFTS_FOLDER)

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

    @Test
    fun twoQuickSavesRunOneAfterTheOtherAndDoNotAskAboutEachOther() = runBlocking {
        file.writeText("start")
        open()
        val reads = AtomicInteger()
        val gate = CountDownLatch(1)
        shadowOf(env.context.contentResolver).registerInputStreamSupplier(uri) {
            if (reads.incrementAndGet() == 1) gate.await()
            file.inputStream()
        }
        val first = async(Dispatchers.IO) { store.save("one", force = false) }
        while (reads.get() == 0) delay(10)
        val second = async(Dispatchers.IO) { store.save("two", force = false) }
        delay(300)
        gate.countDown()
        assertTrue(first.await() is ExternalSaveOutcome.Saved)
        assertTrue(second.await() is ExternalSaveOutcome.Saved)
        assertEquals("two", file.readText())
    }

    @Test
    fun aChangeMadeElsewhereBetweenTwoSavesStillAsks() = runBlocking {
        file.writeText("start")
        open()
        assertTrue(store.save("one", force = false) is ExternalSaveOutcome.Saved)
        file.writeText("changed elsewhere")
        assertEquals(ExternalSaveOutcome.Conflict, store.save("two", force = false))
        assertEquals("changed elsewhere", file.readText())
        assertTrue(store.save("two", force = true) is ExternalSaveOutcome.Saved)
        assertEquals("two", file.readText())
    }

    private suspend fun openFrom(authority: String): ExternalSession =
        (store.open(FakeDocumentProvider.uri(authority), fresh = true) as ExternalOpenResult.Opened).session

    @Test
    fun aFileFromRecentCanBeSavedWhenAndroidReallyLetsItBeWritten() = runBlocking {
        file.writeText("start")
        val provider = FakeDocumentProvider.install(ExternalDocumentStore.MEDIA_DOCUMENTS, file, DocumentsContract.Document.FLAG_SUPPORTS_DELETE)
        val session = openFrom(ExternalDocumentStore.MEDIA_DOCUMENTS)
        assertTrue(session.writable)
        assertEquals("start", session.markdown)
        assertEquals("start", file.readText())
        assertEquals(setOf("r", "rw"), provider.modes.toSet())
        assertTrue(store.save("start and more", force = false) is ExternalSaveOutcome.Saved)
        assertEquals("start and more", file.readText())
    }

    @Test
    fun aFileFromRecentThatAndroidKeepsReadOnlyIsShownReadOnly() = runBlocking {
        file.writeText("start")
        FakeDocumentProvider.install(ExternalDocumentStore.MEDIA_DOCUMENTS, file, DocumentsContract.Document.FLAG_SUPPORTS_DELETE, refusesWriting = true)
        assertFalse(openFrom(ExternalDocumentStore.MEDIA_DOCUMENTS).writable)
        assertEquals("start", file.readText())
    }

    @Test
    fun aProviderThatSaysItCannotWriteIsBelievedWithoutTryingIt() = runBlocking {
        file.writeText("start")
        val provider = FakeDocumentProvider.install(OTHER_PROVIDER, file, DocumentsContract.Document.FLAG_SUPPORTS_DELETE)
        assertFalse(openFrom(OTHER_PROVIDER).writable)
        assertEquals(setOf("r"), provider.modes.toSet())
    }

    @Test
    fun aProviderThatSaysItCanWriteIsWritable() = runBlocking {
        file.writeText("start")
        val provider = FakeDocumentProvider.install(OTHER_PROVIDER, file, DocumentsContract.Document.FLAG_SUPPORTS_WRITE)
        assertTrue(openFrom(OTHER_PROVIDER).writable)
        assertEquals(setOf("r"), provider.modes.toSet())
    }

    private fun File.madeDaysAgo(days: Long): File = apply { assertTrue(setLastModified(System.currentTimeMillis() - Duration.ofDays(days).toMillis())) }

    private fun draft(name: String, days: Long): File {
        drafts.mkdirs()
        return File(drafts, name).apply { writeText("{}") }.madeDaysAgo(days)
    }

    @Test
    fun onlyDraftsOlderThanSixtyDaysAreRemoved() = runBlocking {
        val old = draft("old.json", days = 61)
        val young = draft("young.json", days = 59)
        val unreadable = File(drafts, "unreadable.json").apply { mkdirs() }.madeDaysAgo(61)
        assertEquals(1, store.dropOldDrafts())
        assertFalse(old.exists())
        assertTrue(young.exists())
        assertTrue(unreadable.exists())
        assertEquals(0, store.dropOldDrafts())
    }

    @Test
    fun theOldDraftOfTheOpenFileStays() = runBlocking {
        file.writeText("start")
        open()
        store.keepDraft(uri.toString(), "start and typed")
        while (drafts.listFiles().orEmpty().none { it.extension == "json" }) delay(10)
        val kept = drafts.listFiles().orEmpty().single { it.extension == "json" }.madeDaysAgo(90)
        assertEquals(0, store.dropOldDrafts())
        assertTrue(kept.exists())
        store.closeSession()
        assertEquals(1, store.dropOldDrafts())
        assertFalse(kept.exists())
    }

    private companion object {
        const val OTHER_PROVIDER = "com.ftapps.remft.test.documents"
    }
}
