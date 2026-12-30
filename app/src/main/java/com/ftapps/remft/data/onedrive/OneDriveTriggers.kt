package com.ftapps.remft.data.onedrive

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.db.DatabaseHolder
import com.ftapps.remft.data.mirror.MirrorDownloads
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.time.UtcText
import com.ftapps.remft.domain.backup.auto.BackupSchedule
import com.ftapps.remft.domain.backup.lock.WorkLocks
import com.ftapps.remft.domain.backup.restore.ScratchSweep
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant

class OneDriveTriggers(
    private val store: SettingsStore,
    private val auth: OneDriveAuth,
    private val turn: AutoBackupTurn,
    private val downloads: MirrorDownloads,
    private val holder: DatabaseHolder,
    private val locks: () -> WorkLocks,
    private val cacheDir: File,
    private val mirrorDelay: Duration = MIRROR_DELAY,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observing = false
    private var pending: Job? = null
    private var mirrorPending: Job? = null
    private var mirrorRunning = false
    private var mirrorAgain = false
    private var slotTimer: Job? = null

    private val changes = MirrorChangeWatch { scope.launch { if (store.get(SettingKeys.OneDriveOn.name) == OneDriveAuth.TRUE) mirrorSoon() } }

    fun onReady() {
        scope.launch {
            runCatching { auth.isConnected() }.onFailure { if (it !is CancellationException) AndroidBackupLog.warn("autobackup.onedrive_state_failed", it) }
            withContext(Dispatchers.IO) {
                runCatching { ScratchSweep.autoBackupScratch(cacheDir, locks(), AndroidBackupLog) }
                    .onFailure { AndroidBackupLog.warn("autobackup.scratch_sweep_failed", it) }
            }
            watchChanges()
            check()
            mirrorSoon()
            downloads.startIfPending()
        }
        if (!observing) {
            observing = true
            scope.launch(Dispatchers.Main) {
                ProcessLifecycleOwner.get().lifecycle.addObserver(
                    object : DefaultLifecycleObserver {
                        override fun onStart(owner: LifecycleOwner) {
                            scope.launch {
                                check()
                                mirrorSoon()
                                downloads.startIfPending()
                            }
                        }
                    },
                )
            }
        }
    }

    private fun watchChanges() {
        val db = runCatching { holder.db }.getOrNull() ?: return
        runCatching { changes.watch(db) }.onFailure { AndroidBackupLog.warn("mirror.watch_failed", it) }
    }

    fun afterSettingsChanged() {
        scope.launch {
            runCatching { if (!turn.mirrorUploadsOn()) turn.stopRunning() }
                .onFailure { if (it !is CancellationException) AndroidBackupLog.warn("autobackup.onedrive_state_failed", it) }
            turn.planWake()
            armSlotTimer()
        }
    }

    private suspend fun check() {
        turn.planWake()
        armSlotTimer()
        synchronized(this) { if (pending?.isActive == true) return }
        val due = runCatching { turn.isDue() }.onFailure { if (it !is CancellationException) AndroidBackupLog.warn("autobackup.due_check_failed", it) }
        if (!due.getOrDefault(false)) return
        synchronized(this) {
            if (pending?.isActive == true) return
            pending = scope.launch {
                delay(DUE_DELAY.toMillis())
                runCatching { turn.run(force = false) }.onFailure { if (it !is CancellationException) AndroidBackupLog.error("autobackup.run_failed", it) }
                armSlotTimer()
            }
        }
    }

    private suspend fun armSlotTimer() {
        synchronized(this) { slotTimer?.cancel() }
        if (store.get(SettingKeys.OneDriveOn.name) != OneDriveAuth.TRUE) return
        val schedule = BackupSchedule.parse(store.get(SettingKeys.AutoBackupSchedule.name))
        val last = UtcText.parse(store.get(SettingKeys.AutoBackupLastOk.name)) ?: return
        val now = Instant.now()
        if (schedule.isDue(now, last)) return
        var wait = Duration.between(now, schedule.nextRunAfter(last)).plusSeconds(5)
        if (wait > MAX_SLOT_WAIT) wait = MAX_SLOT_WAIT
        synchronized(this) {
            slotTimer = scope.launch {
                delay(wait.toMillis())
                check()
            }
        }
    }

    fun mirrorSoon() {
        synchronized(this) {
            if (mirrorRunning) {
                mirrorAgain = true
                return
            }
            mirrorPending?.cancel()
            mirrorPending = scope.launch {
                delay(mirrorDelay.toMillis())
                synchronized(this@OneDriveTriggers) {
                    if (!isActive) return@launch
                    mirrorRunning = true
                }
                var lockWasBusy = false
                try {
                    lockWasBusy = !holder.isRestoring && turn.catchUpMirror() == MirrorSyncOutcome.Busy
                } catch (e: Exception) {
                    if (e !is CancellationException) AndroidBackupLog.warn("mirror.catch_up_failed", e)
                } finally {
                    if (mirrorFinished() || lockWasBusy) mirrorSoon()
                }
            }
        }
    }

    private fun mirrorFinished(): Boolean = synchronized(this) {
        val again = mirrorAgain
        mirrorRunning = false
        mirrorAgain = false
        mirrorPending = null
        again
    }

    companion object {
        val DUE_DELAY: Duration = Duration.ofSeconds(20)
        val MIRROR_DELAY: Duration = Duration.ofSeconds(15)
        val MAX_SLOT_WAIT: Duration = Duration.ofHours(6)
    }
}
