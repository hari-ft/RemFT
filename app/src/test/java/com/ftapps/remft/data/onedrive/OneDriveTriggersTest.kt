package com.ftapps.remft.data.onedrive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.db.DatabaseHolder
import com.ftapps.remft.data.mirror.FakeRemote
import com.ftapps.remft.data.mirror.FileMirror
import com.ftapps.remft.data.mirror.MirrorDownloads
import com.ftapps.remft.data.mirror.SupportMirrorSql
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.lock.WorkLockNames
import com.ftapps.remft.domain.backup.lock.WorkLocks
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class OneDriveTriggersTest {
    private lateinit var rig: OneDriveRig
    private lateinit var locks: WorkLocks
    private lateinit var triggers: OneDriveTriggers
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mirror = HeldMirror()

    @Before
    fun setUp() {
        rig = OneDriveRig()
        locks = WorkLocks(File(rig.root, "locks"), 4242L)
        rig.tokens.write("R")
        runBlocking { rig.store.set(SettingKeys.OneDriveOn.name, "true") }
        val auth = rig.auth()
        val files = FileMirror(SupportMirrorSql { throw IllegalStateException("no database here") }, FakeRemote(), File(rig.root, "files"), rig.store)
        val turn = AutoBackupTurn(
            store = rig.store,
            auth = auth,
            mirror = mirror,
            runner = { throw IllegalStateException("no backup here") },
            wake = BackupWake(rig.store, WakeBooker { }, log = BackupLog.None),
            locks = { locks },
            restoring = { false },
            clock = { rig.now },
            log = BackupLog.None,
        )
        triggers = OneDriveTriggers(
            store = rig.store,
            auth = auth,
            turn = turn,
            downloads = MirrorDownloads(files, auth, rig.store, { locks }, scope, log = BackupLog.None),
            holder = DatabaseHolder(ApplicationProvider.getApplicationContext<Context>(), File(rig.root, "remft.sqlite")),
            locks = { locks },
            cacheDir = File(rig.root, "cache"),
            mirrorDelay = Duration.ofMillis(150),
        )
    }

    @After
    fun tearDown() {
        mirror.letGo()
        scope.cancel()
        rig.close()
    }

    private suspend fun eventually(condition: () -> Boolean) = withTimeout(10_000) {
        while (!condition()) delay(20)
    }

    @Test
    fun changesDuringASyncLetItFinishAndLeadToOneMore() = runBlocking {
        triggers.mirrorSoon()
        mirror.awaitStart()
        repeat(5) {
            triggers.mirrorSoon()
            delay(100)
        }
        assertEquals(1, mirror.started.get())
        assertEquals(0, mirror.cancelled.get())
        mirror.letGo()
        eventually { mirror.finished.get() == 2 }
        delay(500)
        assertEquals(2, mirror.started.get())
        assertEquals(0, mirror.cancelled.get())
        assertFalse(locks.isHeld(WorkLockNames.ONEDRIVE_WORK))
    }

    @Test
    fun aSyncWithoutNewChangesIsNotRepeated() = runBlocking {
        mirror.letGo()
        repeat(3) { triggers.mirrorSoon() }
        eventually { mirror.finished.get() == 1 }
        delay(500)
        assertEquals(1, mirror.started.get())
    }

    @Test
    fun aChangeWhileAnotherJobHoldsTheLockIsSyncedAfterIt() = runBlocking {
        mirror.letGo()
        val work = locks.tryAcquire(WorkLockNames.ONEDRIVE_WORK)!!
        triggers.mirrorSoon()
        delay(400)
        assertEquals(0, mirror.started.get())
        work.release()
        eventually { mirror.finished.get() == 1 }
        delay(500)
        assertEquals(1, mirror.started.get())
    }

    @Test
    fun turningOneDriveOffStopsTheRunningSyncAndFreesTheLock() = runBlocking {
        triggers.mirrorSoon()
        mirror.awaitStart()
        rig.store.remove(SettingKeys.OneDriveOn.name)
        triggers.afterSettingsChanged()
        eventually { mirror.cancelled.get() == 1 && !locks.isHeld(WorkLockNames.ONEDRIVE_WORK) }
        delay(300)
        assertEquals(1, mirror.started.get())
    }

    @Test
    fun signingOutStopsTheRunningSync() = runBlocking {
        triggers.mirrorSoon()
        mirror.awaitStart()
        rig.tokens.remove()
        triggers.afterSettingsChanged()
        eventually { mirror.cancelled.get() == 1 && !locks.isHeld(WorkLockNames.ONEDRIVE_WORK) }
    }

    @Test
    fun aSettingsChangeThatKeepsOneDriveOnLeavesTheSyncRunning() = runBlocking {
        triggers.mirrorSoon()
        mirror.awaitStart()
        triggers.afterSettingsChanged()
        delay(400)
        assertEquals(0, mirror.cancelled.get())
        assertTrue(locks.isHeld(WorkLockNames.ONEDRIVE_WORK))
        mirror.letGo()
        eventually { mirror.finished.get() == 1 }
    }
}
