package com.ftapps.remft.data.alarm

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.tasks.Change
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.domain.tasks.TaskPatch
import com.ftapps.remft.testing.TestAlarms
import com.ftapps.remft.ui.alarm.AlarmOverLock
import com.ftapps.remft.ui.alarm.UrgentLookAhead
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration

@RunWith(AndroidJUnit4::class)
class SameMinuteAlarmsTest {
    private val t = TestAlarms()
    private val both = t.clock.instant().plus(Duration.ofHours(1))

    @Before
    fun setUp() {
        AlarmRuntime.install(t.env)
    }

    @After
    fun tearDown() {
        AlarmRuntime.install(null)
        t.close()
    }

    private fun booked(): List<BookedAlarm> = t.env.pending.read().values.sortedBy { it.fireAtMillis }

    private fun shown(): Set<Int> =
        t.context.getSystemService(NotificationManager::class.java).activeNotifications.map { it.id }.toSet()

    private suspend fun create(title: String) {
        t.tasks.repository.create(TaskDraft(title = title, remindAt = both, isUrgent = true))
    }

    private suspend fun fire(ring: BookedAlarm) {
        t.env.snoozeOrder.awaitReady(5_000)
        t.clock.now = ring.fireAt.plusSeconds(1)
        val passes = t.env.scheduler.passes.value
        val intent = AndroidAlarmGateway.fireIntent(t.context, ring.id)
            .putExtra(AndroidAlarmGateway.EXTRA_ALARM, AndroidAlarmGateway.encode(ring.toPlanned()))
        AlarmFireReceiver().onReceive(t.context, intent)
        withTimeout(10_000) {
            while (t.env.scheduler.passes.value == passes) delay(10)
        }
        t.env.ring.reload()
    }

    private suspend fun ringsLeftAfterAnsweringTheFirst(): List<BookedAlarm> {
        create("Take pills")
        create("Call the plumber")
        t.env.scheduler.pass()
        val first = booked().first()
        assertEquals(both, first.fireAt)
        fire(first)
        assertEquals(first.reminderId, t.env.ring.state.value.ringing?.reminderId)
        assertEquals(ActionResult.APPLIED, t.env.actions.handle(first.id, "acknowledge", first.payload))
        t.env.ring.reload()
        assertNull(t.env.ring.state.value.ringing)
        val left = booked()
        assertTrue(left.none { it.reminderId == first.reminderId })
        assertEquals(listOf(15L, 45L, 75L).map { both.plus(Duration.ofMinutes(it)) }, left.map { it.fireAt })
        return left
    }

    private fun newProcess() = AlarmEnvironment(
        context = t.context,
        database = t.tasks.holder,
        identity = t.tasks.identity,
        settings = t.tasks.settings,
        tasks = t.tasks.repository,
        clock = t.clock,
        filesDir = t.tasks.dir,
        scope = t.tasks.scope,
        health = t.health,
    )

    @Test
    fun theSecondAlarmRingsEveryTimeAfterTheFirstWasAnswered() = runBlocking {
        val rings = ringsLeftAfterAnsweringTheFirst()
        var overLock = false
        val gate = AlarmOverLock { overLock = it }
        for (ring in rings) {
            gate.alarmLaunched(t.env.ring.state.value.loaded)
            fire(ring)
            val state = t.env.ring.state.value
            gate.onState(state)
            assertEquals(ring.reminderId, state.ringing?.reminderId)
            assertTrue(state.missed.isEmpty())
            assertTrue(overLock)
            assertTrue(ring.id in shown())
            assertEquals(ring.id, t.env.scheduler.ringingNotification(state.ringing!!)?.id)
            assertTrue(booked().all { it.fireAt.isAfter(t.clock.instant()) })
        }
        assertTrue(booked().isEmpty())
    }

    @Test
    fun theNextAlarmIsReportedAtItsRealTimeAfterTheFirstWasAnswered() = runBlocking {
        val rings = ringsLeftAfterAnsweringTheFirst()
        val state = t.env.ring.state.value
        val next = UrgentLookAhead.next(state.feed, t.clock.instant(), state.profile, held = state.held)
        assertEquals(rings.first().fireAt, next?.at)
    }

    @Test
    fun aNewProcessShowsTheSecondAlarmBeforeItsFirstPass() = runBlocking {
        val ring = ringsLeftAfterAnsweringTheFirst().first()
        fire(ring)
        val restarted = newProcess()
        restarted.ring.reload()
        assertEquals(ring.reminderId, restarted.ring.state.value.ringing?.reminderId)
        assertTrue(restarted.ring.state.value.missed.isEmpty())
    }

    @Test
    fun aProcessStartedByTheRingItselfShowsItBeforeItIsRecorded() = runBlocking {
        val ring = ringsLeftAfterAnsweringTheFirst().first()
        t.clock.now = ring.fireAt.plusSeconds(1)
        val restarted = newProcess()
        restarted.ring.reload()
        assertEquals(ring.reminderId, restarted.ring.state.value.ringing?.reminderId)
    }

    private suspend fun ringOnce(): BookedAlarm {
        create("Take pills")
        t.env.scheduler.pass()
        val ring = booked().first()
        fire(ring)
        assertEquals(listOf(ring.id), t.env.pending.readFired().map { it.id })
        return ring
    }

    @Test
    fun theRealRingTimeIsForgottenOnceTheAlarmIsAnswered() = runBlocking {
        val ring = ringOnce()
        t.env.actions.handle(ring.id, "acknowledge", ring.payload)
        assertTrue(t.env.pending.readFired().isEmpty())
    }

    @Test
    fun theRealRingTimeIsForgottenOnceTheAlarmIsMoved() = runBlocking {
        val ring = ringOnce()
        t.tasks.repository.update(ring.taskId!!, TaskPatch(remindAt = Change(both.plus(Duration.ofHours(5)))))
        t.env.scheduler.pass()
        assertTrue(t.env.pending.readFired().isEmpty())
    }

    @Test
    fun theRealRingTimeIsForgottenAfterADay() = runBlocking {
        ringOnce()
        t.clock.advance(Duration.ofHours(27))
        t.env.scheduler.pass()
        assertTrue(t.env.pending.readFired().isEmpty())
    }
}
