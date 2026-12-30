package com.ftapps.remft.data.alarm

import com.ftapps.remft.domain.alarm.PlannedNotification
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

@Serializable
data class BookedAlarm(
    val id: Int,
    val title: String,
    val body: String,
    val fireAtMillis: Long,
    val urgent: Boolean,
    val payload: String,
    val kind: String? = null,
    val slotIndex: Int? = null,
    val taskId: String? = null,
    val reminderId: String? = null,
    val soundName: String? = null,
) {
    val fireAt: Instant get() = Instant.ofEpochMilli(fireAtMillis)

    fun toPlanned(): PlannedNotification = PlannedNotification(
        id = id,
        title = title,
        body = body,
        fireAt = fireAt,
        urgent = urgent,
        payload = payload,
        kind = kind,
        slotIndex = slotIndex,
        taskId = taskId,
        reminderId = reminderId,
        soundName = soundName,
    )

    companion object {
        fun of(notification: PlannedNotification): BookedAlarm = BookedAlarm(
            id = notification.id,
            title = notification.title,
            body = notification.body,
            fireAtMillis = notification.fireAt.toEpochMilli(),
            urgent = notification.urgent,
            payload = notification.payload,
            kind = notification.kind,
            slotIndex = notification.slotIndex,
            taskId = notification.taskId,
            reminderId = notification.reminderId,
            soundName = notification.soundName,
        )
    }
}

@Serializable
private data class PendingFile(
    val version: Int = 1,
    val alarms: List<BookedAlarm> = emptyList(),
    val fired: List<BookedAlarm> = emptyList(),
)

class PendingUnreadable(cause: Throwable) : Exception(cause)

class PendingAlarms(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun read(): Map<Int, BookedAlarm> = synchronized(LOCK) { readLocked().alarms.associateBy { it.id } }

    fun readOrEmpty(): Map<Int, BookedAlarm> = try {
        read()
    } catch (_: PendingUnreadable) {
        emptyMap()
    }

    fun readFired(): List<BookedAlarm> = synchronized(LOCK) { readLockedOrEmpty().fired }

    fun ringPayloads(): List<String> = synchronized(LOCK) {
        val current = readLockedOrEmpty()
        (current.alarms + current.fired).map { it.payload }
    }

    fun put(alarm: BookedAlarm) = update { it[alarm.id] = alarm }

    fun remove(id: Int) = update { it.remove(id) }

    fun markFired(alarms: Collection<BookedAlarm>) = rewrite { current ->
        val ids = alarms.map { it.id }.toSet()
        current.copy(
            alarms = current.alarms.filterNot { it.id in ids },
            fired = current.fired.filterNot { it.id in ids } + alarms.filter { it.reminderId != null },
        )
    }

    fun retainFired(keep: (BookedAlarm) -> Boolean) {
        if (readFired().all(keep)) return
        rewrite { current -> current.copy(fired = current.fired.filter(keep)) }
    }

    fun replaceAll(alarms: Collection<BookedAlarm>) = rewrite { it.copy(alarms = alarms.toList()) }

    fun update(change: (MutableMap<Int, BookedAlarm>) -> Unit) = rewrite { current ->
        val alarms = current.alarms.associateByTo(LinkedHashMap<Int, BookedAlarm>()) { it.id }
        change(alarms)
        current.copy(alarms = alarms.values.toList())
    }

    private fun rewrite(change: (PendingFile) -> PendingFile): Unit = synchronized(LOCK) {
        writeLocked(change(readLockedOrEmpty()))
    }

    private fun readLockedOrEmpty(): PendingFile = try {
        readLocked()
    } catch (_: PendingUnreadable) {
        PendingFile()
    }

    private fun readLocked(): PendingFile {
        if (!file.exists()) return PendingFile()
        return try {
            json.decodeFromString<PendingFile>(file.readText())
        } catch (e: Exception) {
            throw PendingUnreadable(e)
        }
    }

    private fun writeLocked(content: PendingFile) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.part")
        temp.writeText(json.encodeToString(content.copy(alarms = content.alarms.sortedBy { it.fireAtMillis })))
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    companion object {
        private val LOCK = Any()
        const val FILE_NAME = "pending.json"
        const val DIRECTORY = "alarms"
    }
}
