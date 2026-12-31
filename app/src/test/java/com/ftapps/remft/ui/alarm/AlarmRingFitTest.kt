package com.ftapps.remft.ui.alarm

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.alarm.AlarmInput
import com.ftapps.remft.domain.alarm.AlarmKind
import com.ftapps.remft.domain.alarm.SnoozePresets
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.ui.theme.RemftTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlarmRingFitTest {
    @get:Rule
    val compose = createComposeRule()

    private object NoActions : AlarmRingActions {
        override suspend fun acknowledge() = RingAnswer.APPLIED

        override suspend fun snooze(until: Instant) = RingAnswer.APPLIED

        override suspend fun complete() = RingAnswer.APPLIED

        override suspend fun silence() = RingAnswer.APPLIED

        override fun open() = Unit

        override fun startSound() = Unit

        override fun dismissMissed() = Unit
    }

    private val everything = listOf("alarm-pulse", "alarm-time", "alarm-title", "alarm-acknowledge") +
        SnoozePresets.ids.map { "alarm-snooze-$it" } +
        listOf("alarm-snooze-custom", "alarm-silence", "alarm-complete", "alarm-open")

    private fun show(title: String = "Call the plumber") {
        val at = Instant.parse("2026-11-20T04:30:00Z")
        val alarm = AlarmInput(
            reminderId = "task:due:01JTESTTASK00000000000000",
            taskId = "01JTESTTASK00000000000000",
            taskTitle = title,
            remindAt = at,
            status = "scheduled",
            urgent = true,
            requiresAcknowledgement = true,
            kind = AlarmKind.DUE,
        )
        compose.setContent {
            RemftTheme(darkTheme = false) {
                AlarmRingScreen(
                    alarm = alarm,
                    missed = false,
                    now = at.plusSeconds(60),
                    zone = ZoneId.of("Asia/Kolkata"),
                    dateFormat = DateFormatId.System,
                    snoozeOrder = SnoozePresets.ids,
                    feedback = RingFeedback(playing = true),
                    volumeOff = false,
                    actions = NoActions,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun assertFitsWithoutScrolling() {
        val height = compose.onNodeWithTag("alarm-ring").fetchSemanticsNode().size.height
        for (tag in everything) {
            val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            assertTrue("$tag spans $top to $bottom on a screen $height high", top >= 0f && bottom <= height + 0.5f)
        }
    }

    private fun assertEverythingCanBeReached() {
        for (tag in everything) compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w384dp-h779dp-port")
    fun theWholeScreenFitsAboveTheButtonsOfAShortPhone() {
        show()
        assertFitsWithoutScrolling()
    }

    @Test
    @Config(qualifiers = "w384dp-h779dp-port")
    fun aTitleOnTwoLinesStillFitsAShortPhone() {
        show("Call the plumber about the kitchen sink tap")
        assertFitsWithoutScrolling()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-port")
    fun theWholeScreenFitsANarrowShortPhone() {
        show()
        assertFitsWithoutScrolling()
    }

    @Test
    @Config(qualifiers = "w360dp-h720dp-port", fontScale = 2.0f)
    fun theLargestTextStillScrollsToEveryButton() {
        show()
        assertEverythingCanBeReached()
    }

    @Test
    @Config(qualifiers = "w779dp-h360dp-land")
    fun landscapeStillReachesEveryButton() {
        show()
        assertEverythingCanBeReached()
    }
}
