package com.ftapps.remft.domain.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class HeldRingTest {
    private val nine = utc(2030, 6, 1, 9)
    private val quarterPast = nine.plus(Duration.ofMinutes(15))
    private val twoPast = nine.plus(Duration.ofMinutes(2))
    private val planner = EnglishAlarmTexts.planner

    private fun alarm(id: String) = AlarmInput(
        reminderId = pad26(id),
        taskId = pad26("T$id"),
        taskTitle = "Task $id",
        remindAt = nine,
        status = "scheduled",
        urgent = false,
        requiresAcknowledgement = false,
    )

    private val r1 = alarm("R1")
    private val r2 = alarm("R2")

    @Test
    fun aMovedRingKeepsItsTimeWhenTheOtherAlarmIsAnsweredFirst() {
        val before = planner.planNotifications(listOf(r1, r2), nine.minus(Duration.ofHours(1)), privacyMode = false)
        val moved = before.single { it.fireAt == quarterPast }
        assertEquals(r2.reminderId, moved.reminderId)

        assertTrue(planner.planNotifications(listOf(r2), twoPast, privacyMode = false).isEmpty())

        val held = AlarmPlanner.heldRingsFromPayloads(before.map { it.payload }, twoPast)
        val after = planner.planNotifications(listOf(r2), twoPast, privacyMode = false, held = held)
        assertEquals(moved.id, after.single().id)
        assertEquals(quarterPast, after.single().fireAt)
        assertEquals(listOf(quarterPast), AlarmPlanner.plannedRingTimes(listOf(r2), held = held)[r2])
    }

    @Test
    fun aKeptTimeIsOnlyForTheSameAlarmInstant() {
        val before = planner.planNotifications(listOf(r1, r2), nine.minus(Duration.ofHours(1)), privacyMode = false)
        val held = AlarmPlanner.heldRingsFromPayloads(before.map { it.payload }, twoPast)
        val retimed = r2.copy(remindAt = nine.plus(Duration.ofHours(1)))
        assertEquals(
            nine.plus(Duration.ofHours(1)),
            planner.planNotifications(listOf(retimed), twoPast, privacyMode = false, held = held).single().fireAt,
        )
    }

    @Test
    fun heldRingsIgnoreJunkPastAndNonIntegerPayloads() {
        val future = nine.plus(Duration.ofHours(1)).toEpochMilli()
        val past = nine.minus(Duration.ofHours(1)).toEpochMilli()
        val held = AlarmPlanner.heldRingsFromPayloads(
            listOf(
                null,
                "not json",
                "[1]",
                "{\"reminderId\":\"A\",\"chainIndex\":0,\"planned\":1,\"fireAt\":$future}",
                "{\"reminderId\":\"B\",\"chainIndex\":0,\"planned\":1,\"fireAt\":$past}",
                "{\"reminderId\":\"C\",\"chainIndex\":0.0,\"planned\":1,\"fireAt\":$future}",
                "{\"reminderId\":\"D\",\"chainIndex\":\"0\",\"planned\":1,\"fireAt\":$future}",
                "{\"test\":true}",
            ),
            nine,
        )
        assertEquals(mapOf(HeldRing("A", 0, 1) to java.time.Instant.ofEpochMilli(future)), held)
    }

    @Test
    fun aMovedRingReturnsToItsOwnTimeWhenTheOtherAlarmIsGoneBeforeThatTime() {
        val halfHourBefore = nine.minus(Duration.ofMinutes(30))
        val payloads = planner.planNotifications(listOf(r1, r2), nine.minus(Duration.ofHours(1)), privacyMode = false).map { it.payload }

        val early = AlarmPlanner.heldRingsFromPayloads(payloads, halfHourBefore)
        assertEquals(nine, planner.planNotifications(listOf(r2), halfHourBefore, privacyMode = false, held = early).single().fireAt)

        val atTheTime = AlarmPlanner.heldRingsFromPayloads(payloads, nine)
        assertEquals(quarterPast, planner.planNotifications(listOf(r2), nine, privacyMode = false, held = atTheTime).single().fireAt)
    }

    private fun urgent(id: String) = alarm(id).copy(urgent = true, requiresAcknowledgement = true)

    private fun heldAt(payloads: List<String>, now: Instant): Map<HeldRing, Instant> =
        AlarmPlanner.heldRingsFromPayloads(payloads, now) + AlarmPlanner.firedRingsFromPayloads(payloads, now)

    @Test
    fun aMovedRingThatRangIsRingingAtItsRealTimeAfterTheOtherAlarmWasAnswered() {
        val first = urgent("U1")
        val second = urgent("U2")
        val before = planner.planNotifications(listOf(first, second), nine.minus(Duration.ofHours(1)), privacyMode = false)
        val rang = before.first { it.reminderId == second.reminderId }
        assertEquals(quarterPast, rang.fireAt)
        val now = quarterPast.plusSeconds(1)
        val held = heldAt(before.map { it.payload }, now)

        val times = AlarmPlanner.plannedRingTimes(listOf(second), held = held)
        assertEquals(listOf(0L, 30L, 60L).map { quarterPast.plus(Duration.ofMinutes(it)) }, times[second])
        assertEquals(second, AlarmRinging.ringingAlarm(listOf(second), now, times = times))
        assertTrue(AlarmRinging.missedAlarms(listOf(second), now, held = held).isEmpty())
        assertEquals(rang, planner.currentRing(listOf(second), second, now, privacyMode = false, held = held))
    }

    @Test
    fun aRingThatRangIsNeverBookedAgain() {
        val before = planner.planNotifications(listOf(r1, r2), nine.minus(Duration.ofHours(1)), privacyMode = false)
        val now = quarterPast.plusSeconds(1)
        val held = heldAt(before.map { it.payload }, now)
        assertTrue(planner.planNotifications(listOf(r1, r2), now, privacyMode = false, held = held).isEmpty())
        assertTrue(planner.planNotifications(listOf(r2), now, privacyMode = false, held = held).isEmpty())
    }

    @Test
    fun aRingThatRangAtItsOwnTimeStaysThereWhenAnotherAlarmJoinsTheSameMinute() {
        val alone = planner.planNotifications(listOf(r2), nine.minus(Duration.ofHours(1)), privacyMode = false)
        val held = AlarmPlanner.firedRingsFromPayloads(alone.map { it.payload }, twoPast)
        val times = AlarmPlanner.plannedRingTimes(listOf(r1, r2), held = held)
        assertEquals(listOf(nine), times[r2])
    }

    @Test
    fun firedRingsLastADayAndIgnoreJunkAndRingsStillToCome() {
        fun raw(id: String, at: Instant) = "{\"reminderId\":\"$id\",\"chainIndex\":0,\"planned\":1,\"fireAt\":${at.toEpochMilli()}}"
        val dayBefore = nine.minus(Duration.ofHours(24))
        val fired = AlarmPlanner.firedRingsFromPayloads(
            listOf(null, "not json", "{\"test\":true}", raw("A", nine), raw("B", dayBefore.plusSeconds(1)), raw("C", dayBefore), raw("D", nine.plusSeconds(1))),
            nine,
        )
        assertEquals(
            mapOf(HeldRing("A", 0, 1, fired = true) to nine, HeldRing("B", 0, 1, fired = true) to dayBefore.plusSeconds(1)),
            fired,
        )
    }
}
