package com.ftapps.remft.data.alarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.MutableClock
import com.ftapps.remft.testing.TestAlarms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

@RunWith(AndroidJUnit4::class)
class DirectBootAlarmsTest {
    private lateinit var t: TestAlarms
    private var locked = false
    private var lockedDatabaseUse = 0

    @Before
    fun setUp() {
        t = TestAlarms(
            clock = MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS)),
            onDatabase = { if (locked) lockedDatabaseUse++ },
        )
        AlarmRuntime.install(t.env)
    }

    @After
    fun tearDown() {
        setLocked(false)
        AlarmRuntime.install(null)
        t.close()
    }

    private fun setLocked(value: Boolean) {
        locked = value
        shadowOf(t.context.getSystemService(UserManager::class.java)).setUserUnlocked(!value)
    }

    private val alarmManager: AlarmManager get() = t.context.getSystemService(AlarmManager::class.java)

    private val notifications: NotificationManager get() = t.context.getSystemService(NotificationManager::class.java)

    private fun scheduled() = shadowOf(alarmManager).scheduledAlarms

    private fun clearAlarmManager() {
        scheduled().toList().forEach { alarmManager.cancel(it.operation!!) }
        assertEquals(0, scheduled().size)
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) throw AssertionError("condition not met")
            Thread.sleep(20)
        }
    }

    private suspend fun book(title: String, urgent: Boolean = true) {
        t.tasks.repository.create(TaskDraft(title = title, remindAt = t.clock.instant().plus(Duration.ofHours(1)), isUrgent = urgent))
        t.env.scheduler.pass()
    }

    private fun mirrorFile(): File = File(File(DirectBoot.storage(t.context).filesDir, DirectBootMirror.DIRECTORY), DirectBootMirror.FILE_NAME)

    @Test
    fun aPassMirrorsWhatIsBookedIntoDeviceProtectedStorage() = runBlocking {
        book("Sample urgent task")
        val pending = t.env.pending.read()
        val mirrored = DirectBootMirror.of(t.context).read()
        assertTrue(mirrorFile().exists())
        assertEquals(pending.keys, mirrored.alarms.map { it.id }.toSet())
        assertEquals(pending.values.map { it.title }.toSet(), mirrored.alarms.map { it.title }.toSet())
        assertFalse(mirrored.privacy)
        assertTrue(mirrored.alarms.all { it.title.contains("Sample urgent task") })
    }

    @Test
    fun privacyModeMirrorsOnlyGenericText() = runBlocking {
        book("Sample secret task")
        assertTrue(mirrorFile().readText().contains("Sample secret task"))
        t.tasks.settings.set(SettingKeys.NotificationPrivacy.name, "true")
        t.env.scheduler.pass()
        val mirrored = DirectBootMirror.of(t.context).read()
        assertTrue(mirrored.privacy)
        assertTrue(mirrored.alarms.isNotEmpty())
        assertTrue(mirrored.alarms.all { it.title == t.env.texts.privacyTitle && it.body == t.env.texts.privateBody })
        assertFalse(mirrorFile().readText().contains("Sample secret task"))
    }

    @Test
    fun theMirrorHoldsOnlyTheNextFortyEightHoursAndIsCapped() {
        val now = Instant.parse("2026-11-20T04:30:00Z")
        val alarms = (0 until 60).map { hour ->
            BookedAlarm(id = hour + 1, title = "t", body = "b", fireAtMillis = now.plus(Duration.ofHours(hour.toLong())).toEpochMilli(), urgent = true, payload = "p")
        } + BookedAlarm(id = 999, title = "t", body = "b", fireAtMillis = now.minus(Duration.ofHours(1)).toEpochMilli(), urgent = true, payload = "p")
        val kept = DirectBootMirror.bounded(alarms, now)
        assertEquals(DirectBootMirror.MAX_ALARMS, kept.size)
        assertTrue(kept.none { it.id == 999 })
        assertTrue(kept.all { !it.fireAt.isAfter(now.plus(DirectBootMirror.WINDOW)) })
        assertEquals((1..DirectBootMirror.MAX_ALARMS).toList(), kept.map { it.id })
    }

    @Test
    fun uploadedSoundsAreNotMirroredBecauseTheirFilesAreLockedUntilUnlock() {
        val alarm = BookedAlarm(id = 7, title = "t", body = "b", fireAtMillis = 0, urgent = true, payload = "p", soundName = "content://sounds/file.1")
        val texts = t.env.texts
        assertEquals(null, DirectBootMirror.mirrored(alarm, false, texts).soundName)
        assertEquals("raw.remft_alarm", DirectBootMirror.mirrored(alarm.copy(soundName = "raw.remft_alarm"), false, texts).soundName)
    }

    @Test
    fun lockedBootRebooksFromTheMirrorWithoutTheDatabaseAndUnlockLeavesNoDuplicates() = runBlocking {
        book("Sample urgent task")
        val count = scheduled().size
        assertEquals(3, count)
        clearAlarmManager()

        setLocked(true)
        t.context.sendBroadcast(Intent(Intent.ACTION_LOCKED_BOOT_COMPLETED).setClass(t.context, AlarmSystemReceiver::class.java))
        waitFor { scheduled().size == count }
        assertEquals(0, lockedDatabaseUse)

        setLocked(false)
        val passes = t.env.scheduler.passes.value
        t.context.sendBroadcast(Intent(Intent.ACTION_BOOT_COMPLETED).setClass(t.context, AlarmSystemReceiver::class.java))
        waitFor { t.env.scheduler.passes.value > passes }
        assertEquals(count, scheduled().size)
        assertEquals(count, scheduled().map { it.operation }.toSet().size)
    }

    @Test
    fun aMirrorEntryThePlanNoLongerWantsIsCancelledAfterUnlock() = runBlocking {
        book("Sample urgent task")
        val count = scheduled().size
        clearAlarmManager()
        setLocked(true)
        DirectBootAlarms.rebook(t.context, t.clock.instant())
        assertEquals(count, scheduled().size)
        setLocked(false)
        t.env.pending.replaceAll(emptyList())
        t.tasks.query("SELECT id FROM tasks").forEach { row -> t.tasks.repository.setCompleted(row["id"]!!, true) }
        t.env.scheduler.pass()
        assertEquals(0, scheduled().size)
        assertTrue(DirectBootMirror.of(t.context).read().alarms.isEmpty())
    }

    @Test
    fun aLockedFirePostsTheRingingAlarmAndALockedAnswerIsAppliedAfterUnlock() = runBlocking {
        book("Sample urgent task")
        val ring = DirectBootMirror.of(t.context).read().alarms.minBy { it.fireAtMillis }.toPlanned()
        setLocked(true)
        t.clock.now = ring.fireAt.plusSeconds(1)
        val fire = AndroidAlarmGateway.fireIntent(t.context, ring.id).putExtra(AndroidAlarmGateway.EXTRA_ALARM, AndroidAlarmGateway.encode(ring))
        AlarmFireReceiver().onReceive(t.context, fire)
        val posted = notifications.activeNotifications.single { it.id == ring.id }.notification
        assertTrue(posted.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals(Notification.CATEGORY_ALARM, posted.category)
        assertNotNull(posted.fullScreenIntent)
        assertTrue(posted.extras.getString(Notification.EXTRA_TITLE)!!.contains("Sample urgent task"))
        assertEquals(listOf(ring.id), DirectBootMirror.of(t.context).read().delivered)

        val answer = Intent(t.context, AlarmActionReceiver::class.java)
            .setAction(AndroidAlarmGateway.ACTION_BUTTON)
            .putExtra(AndroidAlarmGateway.EXTRA_ID, ring.id)
            .putExtra(AndroidAlarmGateway.EXTRA_ACTION, "acknowledge")
            .putExtra(AndroidAlarmGateway.EXTRA_PAYLOAD, ring.payload)
        AlarmActionReceiver().onReceive(t.context, answer)
        assertTrue(notifications.activeNotifications.none { it.id == ring.id })
        assertEquals(1, DirectBootMirror.of(t.context).read().answers.size)
        assertEquals(0, lockedDatabaseUse)

        setLocked(false)
        DirectBootAlarms.settle(t.env)
        assertTrue(t.tasks.query("SELECT status FROM reminders").any { it["status"] == "acknowledged" })
        assertTrue(ring.id !in t.env.pending.read())
        val after = DirectBootMirror.of(t.context).read()
        assertTrue(after.answers.isEmpty())
        assertTrue(after.delivered.isEmpty())
    }

    private fun mirror(): MirrorState = DirectBootMirror.of(t.context).read()

    private fun shownIds(): Set<Int> = notifications.activeNotifications.map { it.id }.toSet()

    private fun fireLocked(ring: BookedAlarm) {
        t.clock.now = ring.fireAt.plusSeconds(5)
        val fire = AndroidAlarmGateway.fireIntent(t.context, ring.id)
            .putExtra(AndroidAlarmGateway.EXTRA_ALARM, AndroidAlarmGateway.encode(ring.toPlanned()))
        AlarmFireReceiver().onReceive(t.context, fire)
        assertTrue(ring.id in shownIds())
    }

    private fun answerLocked(ring: BookedAlarm, action: String) =
        DirectBootAlarms.answer(t.context, ring.id, action, ring.payload, t.clock.instant())

    private suspend fun ringWhileLocked(): BookedAlarm {
        book("Sample urgent task")
        setLocked(true)
        val ring = mirror().alarms.minBy { it.fireAtMillis }
        fireLocked(ring)
        return ring
    }

    @Test
    fun aLockedAcknowledgeCancelsTheLaterRingsAtOnceAndASecondLockedBootDoesNotBringThemBack() = runBlocking {
        val ring = ringWhileLocked()
        answerLocked(ring, "acknowledge")
        assertEquals(0, scheduled().size)
        assertTrue(shownIds().isEmpty())
        assertEquals(0, DirectBootAlarms.rebook(t.context, t.clock.instant()))
        assertEquals(0, scheduled().size)
        assertEquals(0, lockedDatabaseUse)

        setLocked(false)
        t.env.scheduler.pass()
        assertEquals(0, scheduled().size)
        assertTrue(t.env.pending.read().isEmpty())
        assertTrue(t.env.workspaceFeed().isEmpty())
        assertTrue(shownIds().isEmpty())
    }

    @Test
    fun aLockedAnswerForOneTaskLeavesTheOthersBooked() = runBlocking {
        book("Sample first task")
        t.clock.advance(Duration.ofMinutes(5))
        book("Sample second task")
        setLocked(true)
        val ring = mirror().alarms.minBy { it.fireAtMillis }
        fireLocked(ring)
        answerLocked(ring, "complete")
        assertEquals(3, scheduled().size)
        assertTrue(mirror().alarms.isNotEmpty())
        assertTrue(mirror().alarms.none { it.taskId == ring.taskId })
    }

    @Test
    fun aLockedSnoozeRingsOnceAtTheChosenTimeAndStaysThereAfterUnlock() = runBlocking {
        val ring = ringWhileLocked()
        val until = t.clock.instant().plus(Duration.ofMinutes(5))
        answerLocked(ring, "snooze:5_min")
        assertEquals(until.toEpochMilli(), scheduled().single().triggerAtMs)
        assertTrue(shownIds().isEmpty())
        assertEquals(0, lockedDatabaseUse)

        clearAlarmManager()
        assertEquals(1, DirectBootAlarms.rebook(t.context, t.clock.instant()))
        assertEquals(until.toEpochMilli(), scheduled().single().triggerAtMs)

        setLocked(false)
        t.clock.advance(Duration.ofMinutes(1))
        t.env.scheduler.pass()
        assertEquals(until, t.env.workspaceFeed().single().fireAt)
        assertEquals(1, scheduled().count { it.triggerAtMs == until.toEpochMilli() })
        assertEquals(t.env.pending.read().values.map { it.fireAtMillis }.sorted(), scheduled().map { it.triggerAtMs }.sorted())
        assertFalse(mirror().hasQueued)
    }

    @Test
    fun pressingTheSameLockedButtonTwiceCountsOnce() = runBlocking {
        val ring = ringWhileLocked()
        answerLocked(ring, "snooze:5_min")
        val first = scheduled().single().triggerAtMs
        t.clock.advance(Duration.ofSeconds(20))
        answerLocked(ring, "snooze:5_min")
        assertEquals(first, scheduled().single().triggerAtMs)
        assertEquals(1, mirror().answers.size)
    }

    @Test
    fun aSnoozedRingThatFiredBeforeUnlockKeepsRingingAndCanBeAnswered() = runBlocking {
        val ring = ringWhileLocked()
        answerLocked(ring, "snooze:5_min")
        val again = mirror().snoozes.single()
        fireLocked(again)

        setLocked(false)
        t.env.scheduler.pass()
        assertEquals(setOf(again.id), shownIds())
        t.env.ring.reload()
        assertEquals(again.reminderId, t.env.ring.state.value.ringing?.reminderId)
        assertEquals(ActionResult.APPLIED, t.env.actions.handle(again.id, "acknowledge", again.payload))
        assertTrue(t.env.workspaceFeed().isEmpty())
        assertTrue(shownIds().isEmpty())
    }

    @Test
    fun aRingSnoozedTwiceWhileLockedKeepsRingingAfterUnlock() = runBlocking {
        val ring = ringWhileLocked()
        answerLocked(ring, "snooze:5_min")
        val second = mirror().snoozes.single()
        fireLocked(second)
        answerLocked(second, "snooze:5_min")
        val third = mirror().snoozes.single()
        assertEquals(second.reminderId, third.reminderId)
        fireLocked(third)

        setLocked(false)
        t.env.scheduler.pass()
        assertEquals(setOf(third.id), shownIds())
        assertEquals(third.fireAt, t.env.workspaceFeed().single().fireAt)
    }

    @Test
    fun aLockedSnoozeThatPassedWhileThePhoneWasOffIsShownAsMissed() = runBlocking {
        val ring = ringWhileLocked()
        answerLocked(ring, "snooze:5_min")
        clearAlarmManager()
        t.clock.advance(Duration.ofMinutes(50))
        setLocked(false)
        t.env.scheduler.pass(rebook = true, reason = "system")
        val missed = notifications.activeNotifications.single().notification
        assertEquals("Missed while the phone was off", missed.extras.getString(Notification.EXTRA_SUB_TEXT))
        assertEquals(0, missed.flags and Notification.FLAG_INSISTENT)
    }
}
