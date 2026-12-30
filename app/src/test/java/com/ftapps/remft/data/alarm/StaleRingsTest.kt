package com.ftapps.remft.data.alarm

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.alarm.AlarmPlanner
import com.ftapps.remft.domain.tasks.Change
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.domain.tasks.TaskPatch
import com.ftapps.remft.testing.TestAlarms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class StaleRingsTest {
    private val t = TestAlarms()

    @After
    fun tearDown() = t.close()

    private fun shown(): Set<Int> =
        t.context.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }.toSet()

    private fun post(ring: BookedAlarm) {
        t.clock.now = ring.fireAt.plusSeconds(5)
        t.env.gateway.show(ring.toPlanned())
        t.env.pending.markFired(listOf(ring))
    }

    private suspend fun ringing(urgent: Boolean = true): BookedAlarm {
        val taskId = t.tasks.repository.create(
            TaskDraft(title = "Call the plumber", remindAt = t.clock.instant().plus(Duration.ofMinutes(10)), isUrgent = urgent),
        )
        t.env.scheduler.pass()
        val ring = t.env.pending.read().values.filter { it.taskId == taskId }.minBy { it.fireAtMillis }
        post(ring)
        return ring
    }

    private suspend fun assertClearedAfter(urgent: Boolean = true, change: suspend (String) -> Unit) {
        val ring = ringing(urgent)
        t.env.scheduler.pass()
        assertTrue(ring.id in shown())
        change(ring.taskId!!)
        t.env.scheduler.pass()
        assertFalse(ring.id in shown())
    }

    @Test
    fun aCompletedTaskStopsRinging() = runBlocking {
        assertClearedAfter { t.tasks.repository.setCompleted(it, true) }
    }

    @Test
    fun aDeletedTaskStopsRinging() = runBlocking {
        assertClearedAfter { t.tasks.repository.delete(it) }
    }

    @Test
    fun aMovedAlarmStopsRinging() = runBlocking {
        assertClearedAfter { t.tasks.repository.update(it, TaskPatch(remindAt = Change(t.clock.instant().plus(Duration.ofHours(3))))) }
    }

    @Test
    fun aMutedTaskStopsRinging() = runBlocking {
        assertClearedAfter { t.env.store.mute(it) }
    }

    @Test
    fun anOrdinaryReminderIsClearedToo() = runBlocking {
        assertClearedAfter(urgent = false) { t.tasks.repository.setCompleted(it, true) }
    }

    @Test
    fun aRenamedTaskKeepsRinging() = runBlocking {
        val ring = ringing()
        t.tasks.repository.update(ring.taskId!!, TaskPatch(title = "Call the electrician"))
        t.env.scheduler.pass()
        assertTrue(ring.id in shown())
    }

    @Test
    fun aSnoozedAlarmLosesItsOldRingAndKeepsItsNewOne() = runBlocking {
        val old = ringing()
        assertEquals(ActionResult.APPLIED, t.env.actions.handle(old.id, "snooze:5_min", old.payload))
        val next = t.env.pending.read().values.minBy { it.fireAtMillis }
        post(next)
        t.env.scheduler.pass()
        assertEquals(setOf(next.id), shown())
    }

    @Test
    fun theTestAlarmIsLeftAlone() = runBlocking {
        t.env.gateway.show(t.env.planner.testAlarm(t.clock.instant()))
        t.env.scheduler.pass()
        assertEquals(setOf(AlarmPlanner.TEST_NOTIFICATION_ID), shown())
    }

    @Test
    fun aMissedAlarmNoticeIsLeftAlone() = runBlocking {
        val ring = ringing()
        t.env.gateway.cancelShown(ring.id)
        t.env.gateway.showMissed(ring.toPlanned())
        t.tasks.repository.setCompleted(ring.taskId!!, true)
        t.env.scheduler.pass()
        assertEquals(setOf(ring.id), shown())
    }
}
