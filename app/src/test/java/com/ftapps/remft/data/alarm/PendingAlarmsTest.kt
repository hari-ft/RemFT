package com.ftapps.remft.data.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PendingAlarmsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file: File by lazy { File(folder.root, PendingAlarms.FILE_NAME) }
    private val pending: PendingAlarms by lazy { PendingAlarms(file) }

    private fun alarm(id: Int, reminderId: String? = "reminder-$id") = BookedAlarm(
        id = id,
        title = "Sample",
        body = "Reminder",
        fireAtMillis = id * 1_000L,
        urgent = true,
        payload = "payload-$id",
        reminderId = reminderId,
    )

    @Test
    fun aFileFromAnOlderVersionIsStillRead() {
        file.writeText(
            """{"version":1,"alarms":[{"id":7,"title":"Sample","body":"Reminder","fireAtMillis":7000,"urgent":true,"payload":"payload-7"}]}""",
        )
        assertEquals(setOf(7), pending.read().keys)
        assertTrue(pending.readFired().isEmpty())
    }

    @Test
    fun aRingThatFiredLeavesTheBookingsAndOutlivesLaterChanges() {
        pending.replaceAll(listOf(alarm(1), alarm(2), alarm(3)))
        pending.markFired(listOf(alarm(1)))
        assertEquals(setOf(2, 3), pending.read().keys)

        pending.put(alarm(4))
        pending.remove(2)
        pending.replaceAll(listOf(alarm(5)))
        assertEquals(setOf(5), pending.read().keys)
        assertEquals(listOf(1), pending.readFired().map { it.id })
        assertEquals(listOf("payload-5", "payload-1"), pending.ringPayloads())

        pending.retainFired { it.id != 1 }
        assertTrue(pending.readFired().isEmpty())
    }

    @Test
    fun theTestAlarmIsNotRememberedAsARing() {
        pending.put(alarm(9, reminderId = null))
        pending.markFired(listOf(alarm(9, reminderId = null)))
        assertTrue(pending.read().isEmpty())
        assertTrue(pending.readFired().isEmpty())
    }
}
