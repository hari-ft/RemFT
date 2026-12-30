package com.ftapps.remft.data.onedrive

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.ftapps.remft.app.AppStartup
import com.ftapps.remft.app.StartupState
import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.time.UtcText
import com.ftapps.remft.domain.backup.auto.BackupSchedule
import com.ftapps.remft.domain.backup.auto.DestinationStatus
import com.ftapps.remft.domain.settings.SettingKeys
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

fun interface WakeBooker {
    fun book(delay: Duration?)
}

class WorkManagerWakeBooker(private val context: Context) : WakeBooker {
    override fun book(delay: Duration?) {
        val work = WorkManager.getInstance(context)
        val running = BackupWake.WORK_NAMES.filterTo(HashSet()) { name ->
            runCatching { work.getWorkInfosForUniqueWork(name).get().any { it.state == WorkInfo.State.RUNNING } }.getOrDefault(true)
        }
        val target = if (delay == null) null else BackupWake.slotName(running)
        for (name in BackupWake.WORK_NAMES) {
            if (name != target && name !in running) work.cancelUniqueWork(name)
        }
        if (delay == null || target == null) return
        val request = OneTimeWorkRequestBuilder<BackupWakeWorker>()
            .setInitialDelay(delay.toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(BackupWake.WORK_NAME)
            .build()
        work.enqueueUniqueWork(target, ExistingWorkPolicy.REPLACE, request)
    }
}

class BackupWake(
    private val store: SettingsStore,
    private val booker: WakeBooker,
    private val restoring: () -> Boolean = { false },
    private val clock: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val log: BackupLog = AndroidBackupLog,
) {
    suspend fun upcoming(): List<Instant> {
        val on = !restoring() && store.get(SettingKeys.OneDriveOn.name) == OneDriveAuth.TRUE
        if (!on) return emptyList()
        val schedule = BackupSchedule.parse(store.get(SettingKeys.AutoBackupSchedule.name))
        val last = UtcText.parse(store.get(SettingKeys.AutoBackupLastOk.name))
        return schedule.upcoming(clock(), last, SLOTS, zone())
    }

    suspend fun plan(book: Boolean = true) {
        try {
            val slots = upcoming()
            val encoded = slots.joinToString(",") { it.toEpochMilli().toString() }
            val before = store.get(SettingKeys.AutoBackupWakeSlots.name)
            store.set(SettingKeys.AutoBackupWakeSlots.name, encoded)
            if (book && before != encoded) {
                if (slots.isEmpty()) log.info("autobackup.unscheduled") else log.info("autobackup.scheduled", mapOf("next" to slots.first(), "slots" to slots.size))
            }
            if (!book) return
            val first = slots.firstOrNull()
            val slot = first?.let { Duration.between(clock(), it).coerceAtLeast(Duration.ZERO) }
            val delay = if (slot != null && missedForNow()) minOf(slot, MISSED_WAIT) else slot
            withContext(Dispatchers.IO) { booker.book(delay) }
        } catch (e: Exception) {
            log.warn("autobackup.wake_failed", e)
        }
    }

    private suspend fun missedForNow(): Boolean {
        val schedule = BackupSchedule.parse(store.get(SettingKeys.AutoBackupSchedule.name))
        if (!schedule.isDue(clock(), UtcText.parse(store.get(SettingKeys.AutoBackupLastOk.name)), zone())) return false
        val waitsForUser = store.get(SettingKeys.AutoBackupPaused.name) != null ||
            store.get(SettingKeys.OneDriveReconnect.name) == OneDriveAuth.TRUE
        if (waitsForUser) return false
        val status = DestinationStatus.parse(store.get(DestinationStatus.key(OneDriveConfig.DESTINATION_ID)))
        return status == null || status.ok || status.error == OneDriveErrors.OFFLINE
    }

    companion object {
        val MISSED_WAIT: Duration = Duration.ofHours(1)
        const val WORK_NAME = "remft-backup-wake"
        const val NEXT_WORK_NAME = "remft-backup-wake-next"
        const val SLOTS = 8
        val WORK_NAMES: List<String> = listOf(WORK_NAME, NEXT_WORK_NAME)

        fun slotName(running: Set<String>): String? = WORK_NAMES.firstOrNull { it !in running }
    }
}

@HiltWorker
class BackupWakeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val startup: AppStartup,
    private val turn: AutoBackupTurn,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        startup.start()
        val state = withTimeoutOrNull(STARTUP_WAIT.toMillis()) { startup.state.first { it !is StartupState.Starting } }
        if (state !is StartupState.Ready) AndroidBackupLog.warn("autobackup.wake_not_ready", fields = mapOf("starting" to (state == null)))
        if (state is StartupState.Ready) {
            try {
                turn.run(force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AndroidBackupLog.warn("autobackup.wake_run_failed", e)
                turn.planWake()
            }
        }
        return Result.success()
    }

    companion object {
        private val STARTUP_WAIT: Duration = Duration.ofSeconds(60)
    }
}
