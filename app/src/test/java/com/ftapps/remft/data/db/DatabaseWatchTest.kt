package com.ftapps.remft.data.db

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.alarm.AppLog
import com.ftapps.remft.data.alarm.AppLogCategory
import com.ftapps.remft.data.alarm.AppLogEntry
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.data.backup.BackupRig
import com.ftapps.remft.data.bin.RecycleBin
import com.ftapps.remft.data.files.FilesRepository
import com.ftapps.remft.data.identity.LocalIdentityRepository
import com.ftapps.remft.data.tasks.TasksRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.Clock
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DatabaseWatchTest {
    private val rig = BackupRig()
    private val previousLog = AppLogs.current
    private val log = AppLog(File(rig.root, AppLogs.FOLDER))
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> failures += error })
    private val tasks = TasksRepository(
        rig.holder,
        LocalIdentityRepository({ rig.holder.db.identityDao() }, rig.store),
        rig.store,
        Clock.systemUTC(),
    )
    private val files = FilesRepository(
        rig.holder,
        { BackupRig.WORKSPACE },
        RecycleBin(rig.holder, rig.store, rig.paths.filesDir, { BackupRig.WORKSPACE }),
    )

    private val queryStarted = CountDownLatch(1)
    private val letQueryFinish = CountDownLatch(1)
    private val blockNextQuery = AtomicBoolean(true)

    @Before
    fun setUp() {
        AppLogs.install(log)
        log.clear()
    }

    @After
    fun tearDown() {
        letQueryFinish.countDown()
        scope.cancel()
        AppLogs.install(previousLog)
        rig.close()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("timed out waiting for $what, failures: $failures")
            Thread.sleep(20)
        }
    }

    private fun <T> latest(flow: Flow<T>): AtomicReference<T?> {
        val seen = AtomicReference<T?>()
        scope.launch { flow.collect { seen.set(it) } }
        return seen
    }

    private fun waits(): List<AppLogEntry> = log.read().filter { it.event == "restore.watch_waits" }

    private fun editFile(sql: String) {
        val db = SQLiteDatabase.openDatabase(rig.paths.dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.execSQL(sql)
        } finally {
            db.close()
        }
    }

    private fun countTasksBlockingOnce(database: RemftDatabase): Flow<Int> {
        val connection = database.openHelper.readableDatabase
        return database.invalidationTracker.createFlow("tasks").map {
            withContext(Dispatchers.IO + Job()) {
                if (blockNextQuery.getAndSet(false)) {
                    queryStarted.countDown()
                    letQueryFinish.await(WAIT_SECONDS, TimeUnit.SECONDS)
                }
                connection.query("SELECT COUNT(*) FROM tasks").use { cursor ->
                    cursor.moveToFirst()
                    cursor.getInt(0)
                }
            }
        }
    }

    @Test
    fun aRestoreUnderOpenScreensMovesThemToTheRestoredData() {
        rig.seed { it.execSQL("INSERT INTO folders (id, workspace_id, name) VALUES ('$FOLDER', '${BackupRig.WORKSPACE}', 'Receipts')") }
        val service = rig.service()
        val built = runBlocking { service.build() }
        rig.holder.db.openHelper.writableDatabase.run {
            execSQL("UPDATE tasks SET title = 'Changed later' WHERE id = '$TASK'")
            execSQL("DELETE FROM folders")
        }
        val detail = latest(tasks.watchDetail(TASK))
        val folders = latest(files.watchFolders())
        waitFor("the task as it was before the restore") { detail.get()?.task?.title == "Changed later" }
        waitFor("no folders before the restore") { folders.get()?.isEmpty() == true }

        runBlocking { service.restore(service.validate(built.zip.inputStream())) }
        assertTrue(rig.holder.isRestoring)
        rig.holder.reopenAfterRestore()
        rig.holder.db

        waitFor("the restored task") { detail.get()?.task?.title == "Pay rent" }
        waitFor("the restored folder") { folders.get()?.map { it.name } == listOf("Receipts") }
        runBlocking { files.createFolder("Added after", null) }
        waitFor("a folder made after the restore") { folders.get()?.size == 2 }
        assertEquals(emptyList<Throwable>(), failures.toList())
    }

    @Test
    fun aScreenOpenedDuringARestoreWaitsForTheRestoredDatabase() {
        rig.seed()
        rig.holder.db.openHelper.writableDatabase
        rig.holder.detachForRestore()?.close()

        val detail = latest(tasks.watchDetail(TASK))
        val file = scope.async { files.file(FILE) }
        waitFor("both reads to wait") { waits().size == 2 }
        assertEquals(listOf("DatabaseRestoring", "DatabaseRestoring"), waits().map { it.errorType })
        assertEquals(listOf(AppLogCategory.RESTORE, AppLogCategory.RESTORE), waits().map { it.category })
        assertFalse(rig.holder.isOpen)
        assertFalse(file.isCompleted)

        editFile("UPDATE tasks SET title = 'Restored rent' WHERE id = '$TASK'")
        rig.holder.reopenAfterRestore()
        rig.holder.db

        waitFor("the restored task") { detail.get()?.task?.title == "Restored rent" }
        assertEquals("receipt.png", runBlocking { withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) { file.await() } }?.name)
        assertEquals(emptyList<Throwable>(), failures.toList())
    }

    @Test
    fun aQueryRunningWhileTheDatabaseClosesEndsQuietlyAndStartsOverOnTheNextOne() {
        rig.seed()
        val count = latest(rig.holder.watch { countTasksBlockingOnce(it) })
        assertTrue(queryStarted.await(WAIT_SECONDS, TimeUnit.SECONDS))

        rig.holder.detachForRestore()?.close()
        letQueryFinish.countDown()
        waitFor("the interrupted query to be logged") { waits().size == 1 }
        assertNull(count.get())

        editFile("DELETE FROM tasks WHERE id <> '$TASK'")
        rig.holder.reopenAfterRestore()
        rig.holder.db
        waitFor("the count from the next database") { count.get() == 1 }
        assertEquals(emptyList<Throwable>(), failures.toList())
    }

    @Test
    fun aScreenThatClosesWithAQueryStillRunningDoesNotFailWhenTheDatabaseClosesUnderIt() {
        rig.seed()
        val screen = scope.launch { rig.holder.watch { countTasksBlockingOnce(it) }.collect { } }
        assertTrue(queryStarted.await(WAIT_SECONDS, TimeUnit.SECONDS))

        screen.cancel()
        rig.holder.close()
        letQueryFinish.countDown()
        runBlocking { withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) { screen.join() } }
        assertEquals(1, waits().size)
        assertEquals(emptyList<Throwable>(), failures.toList())
    }

    @Test
    fun aQueryThatFailsOnTheOpenDatabaseStillReportsItsError() {
        rig.seed()
        try {
            runBlocking {
                withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) { rig.holder.watch { flow<Int> { throw IOException("disk") } }.first() }
            }
            fail("the error should reach the collector")
        } catch (e: IOException) {
            assertEquals("disk", e.message)
        }
        assertEquals(emptyList<AppLogEntry>(), waits())
    }

    private companion object {
        const val WAIT_SECONDS = 15L
        const val TASK = "01JC00000000000000000000T1"
        const val FILE = "01JC00000000000000000000F1"
        const val FOLDER = "01JC00000000000000000000D1"
    }
}
