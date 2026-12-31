package com.ftapps.remft.ui.alarm

import android.app.Notification
import android.app.NotificationManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.alarm.AlarmFireReceiver
import com.ftapps.remft.data.alarm.AlarmRuntime
import com.ftapps.remft.data.alarm.AndroidAlarmGateway
import com.ftapps.remft.data.alarm.BookedAlarm
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestAlarms
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1600dp")
class SameMinuteRingScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakeFeedback : AlarmFeedback {
        override val state = MutableStateFlow(RingFeedback())

        override fun start() {
            state.value = RingFeedback(playing = true)
        }

        override fun stop() {
            state.value = state.value.copy(playing = false)
        }

        override fun pulse() = Unit
    }

    private val t = TestAlarms()
    private val made = mutableListOf<FakeFeedback>()

    @Before
    fun setUp() {
        AlarmRuntime.install(t.env)
        InAppRing.install(t.env, InAppRing(t.env, sweepMs = 50) { FakeFeedback().also { made += it } })
    }

    @After
    fun tearDown() {
        AlarmRuntime.install(null)
        t.close()
    }

    private fun booked(): List<BookedAlarm> = t.env.pending.read().values.sortedBy { it.fireAtMillis }

    private fun posted(id: Int): Notification? =
        t.context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.id == id }?.notification

    private fun count(tag: String): Int = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    private fun playing(): Boolean = made.lastOrNull()?.state?.value?.playing == true

    private fun waitUntil(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what()) {
            compose.waitForIdle()
            check(System.currentTimeMillis() < end) { "timed out" }
            Thread.sleep(10)
        }
    }

    private fun fire(ring: BookedAlarm) = runBlocking {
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

    @Test
    fun theSecondAlarmTakesTheScreenEveryTimeAndIsNeverLeftSilent() {
        val both = t.clock.instant().plus(Duration.ofHours(1))
        runBlocking {
            t.tasks.repository.create(TaskDraft(title = "Take pills", remindAt = both, isUrgent = true))
            t.tasks.repository.create(TaskDraft(title = "Call the plumber", remindAt = both, isUrgent = true))
            t.env.scheduler.pass()
        }
        compose.setContent { RemftTheme { AlarmRingHost(t.env, onOpenTask = {}) { Text("Home") } } }

        val first = booked().first()
        fire(first)
        waitUntil { count("alarm-acknowledge") == 1 && playing() && posted(first.id) == null }
        compose.waitForIdle()
        compose.onNodeWithTag("alarm-acknowledge").performClick()
        waitUntil { count("alarm-ring") == 0 }
        runBlocking { t.env.scheduler.pass() }

        val rings = booked()
        assertEquals(listOf(15L, 45L, 75L).map { both.plus(Duration.ofMinutes(it)) }, rings.map { it.fireAt })
        for (ring in rings) {
            fire(ring)
            waitUntil { count("alarm-ring") == 1 && playing() && posted(ring.id) == null }

            t.clock.advance(Duration.ofMinutes(6))
            runBlocking { t.env.ring.reload() }
            waitUntil { count("alarm-ring") == 0 && posted(ring.id) != null }
            assertTrue(posted(ring.id)!!.flags and Notification.FLAG_INSISTENT != 0)
            assertTrue(!playing())
        }
    }
}
