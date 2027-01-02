package com.ftapps.remft.data.onedrive

import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.db.DatabaseRestoring
import com.ftapps.remft.data.mirror.BackupMirror
import com.ftapps.remft.data.mirror.MirrorCatchUp
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.lock.WorkLockHold
import com.ftapps.remft.domain.backup.lock.WorkLockNames
import com.ftapps.remft.domain.backup.lock.WorkLocks
import com.ftapps.remft.domain.backup.restore.ScratchSweep
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant

sealed interface MirrorSyncOutcome {
    data class Ran(val result: MirrorCatchUp) : MirrorSyncOutcome
    data object Off : MirrorSyncOutcome
    data object SignedOut : MirrorSyncOutcome
    data object RestoreBusy : MirrorSyncOutcome
    data object Busy : MirrorSyncOutcome
    data class Failed(val code: String) : MirrorSyncOutcome
}

class AutoBackupTurn(
    private val store: SettingsStore,
    private val auth: OneDriveAuth,
    private val mirror: BackupMirror,
    private val runner: (deadline: Instant?) -> AutoBackupRunner,
    private val wake: BackupWake,
    private val locks: () -> WorkLocks,
    private val restoring: () -> Boolean,
    private val clock: () -> Instant = Instant::now,
    private val log: BackupLog = AndroidBackupLog,
    private val lockWait: Duration = LOCK_WAIT,
) {
    private val running = Mutex()
    private val finished = MutableSharedFlow<AutoBackupOutcome>(extraBufferCapacity = 8)
    val outcomes: SharedFlow<AutoBackupOutcome> = finished.asSharedFlow()

    @Volatile
    private var working: Job? = null

    fun stopRunning() {
        working?.cancel()
    }

    private suspend fun isOn(): Boolean = store.get(SettingKeys.OneDriveOn.name) == OneDriveAuth.TRUE

    suspend fun mirrorUploadsOn(): Boolean = isOn() && auth.canWork()

    suspend fun isDue(): Boolean = !restoring() && runner(null).let { it.isReady() && it.isDue() }

    suspend fun run(force: Boolean = false, budget: Duration = BUDGET): AutoBackupOutcome {
        if (restoring()) return AutoBackupOutcome.Busy
        if (!running.tryLock()) return AutoBackupOutcome.Busy
        try {
            val outcome = exclusive(lockWait) {
                val deadline = clock().plus(budget)
                if (!force && mirrorUploadsOn()) catchUpQuietly(deadline)
                runner(deadline).run(force)
            } ?: if (isOn()) AutoBackupOutcome.Busy else AutoBackupOutcome.NothingOn
            if (outcome != AutoBackupOutcome.NotDue && outcome != AutoBackupOutcome.NothingOn) {
                log.info("autobackup.run_finished", mapOf("outcome" to outcome, "force" to force))
            }
            finished.tryEmit(outcome)
            return outcome
        } catch (_: DatabaseRestoring) {
            log.info("autobackup.run_finished", mapOf("outcome" to AutoBackupOutcome.Busy, "force" to force))
            return AutoBackupOutcome.Busy
        } finally {
            running.unlock()
            withContext(NonCancellable) { planWake() }
        }
    }

    suspend fun catchUpMirror(deadline: Instant? = null): MirrorSyncOutcome =
        sync("mirror.catch_up_failed", Duration.ZERO) { mirror.catchUp(deadline) }

    suspend fun syncMirrorNow(budget: Duration = BUDGET): MirrorSyncOutcome =
        sync("mirror.sync_now_failed", lockWait) { mirror.catchUp(clock().plus(budget), force = true) }

    private suspend fun notReady(): MirrorSyncOutcome? = when {
        !auth.isConnected() -> MirrorSyncOutcome.SignedOut
        !isOn() -> MirrorSyncOutcome.Off
        !auth.canWork() -> MirrorSyncOutcome.SignedOut
        restoreRunning() -> MirrorSyncOutcome.RestoreBusy
        else -> null
    }

    private suspend fun sync(failureName: String, wait: Duration, pass: suspend () -> MirrorCatchUp): MirrorSyncOutcome {
        notReady()?.let { return it }
        return try {
            val result = exclusive(wait) { if (mirrorUploadsOn()) pass() else null }
            if (result != null) MirrorSyncOutcome.Ran(result) else notReady() ?: MirrorSyncOutcome.Busy
        } catch (_: DatabaseRestoring) {
            MirrorSyncOutcome.RestoreBusy
        } catch (e: CancellationException) {
            throw e
        } catch (e: OneDriveException) {
            log.warn(failureName, fields = mapOf("code" to e.code))
            MirrorSyncOutcome.Failed(e.code)
        } catch (e: Exception) {
            log.warn(failureName, e)
            MirrorSyncOutcome.Failed(OneDriveErrors.codeOf(e, OneDriveErrors.UNKNOWN))
        }
    }

    private suspend fun restoreRunning(): Boolean =
        restoring() || withContext(Dispatchers.IO) { locks().isHeld(WorkLockNames.RESTORE) }

    suspend fun planWake() {
        wake.plan(book = true)
    }

    private suspend fun catchUpQuietly(deadline: Instant) {
        try {
            mirror.catchUp(deadline)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("mirror.catch_up_failed", e)
        }
    }

    private suspend fun <T : Any> exclusive(wait: Duration, block: suspend () -> T?): T? {
        val set = locks()
        val until = System.nanoTime() + wait.toNanos()
        var hold: WorkLockHold? = null
        try {
            while (hold == null) {
                if (withContext(Dispatchers.IO) { set.isHeld(WorkLockNames.RESTORE) }) return null
                withContext(NonCancellable + Dispatchers.IO) { hold = set.tryAcquire(WorkLockNames.ONEDRIVE_WORK) }
                if (hold == null) {
                    if (System.nanoTime() - until >= 0) return null
                    delay(LOCK_POLL.toMillis())
                }
            }
            return stoppable {
                if (withContext(Dispatchers.IO) { set.isHeld(WorkLockNames.RESTORE) }) null else block()
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { hold?.release() }
        }
    }

    private suspend fun <T : Any> stoppable(block: suspend () -> T?): T? = coroutineScope {
        val job = async(start = CoroutineStart.LAZY) { block() }
        working = job
        try {
            job.await()
        } catch (_: CancellationException) {
            ensureActive()
            null
        } finally {
            working = null
        }
    }

    companion object {
        val BUDGET: Duration = Duration.ofMinutes(4)
        val LOCK_WAIT: Duration = Duration.ofSeconds(30)
        private val LOCK_POLL: Duration = Duration.ofMillis(250)

        fun scratch(cacheDir: File): File = File(cacheDir, ScratchSweep.AUTO_BACKUP_SCRATCH_FOLDER)
    }
}
