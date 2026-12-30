package com.ftapps.remft.ui.alarm

import android.app.KeyguardManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.alarm.AlarmInput
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestAlarms
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1600dp")
class RingPrivacyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class QuietFeedback : AlarmFeedback {
        override val state = MutableStateFlow(RingFeedback())

        override fun start() = Unit

        override fun stop() = Unit

        override fun pulse() = Unit
    }

    private val t = TestAlarms()

    @After
    fun tearDown() {
        lockPhone(false)
        t.close()
    }

    private fun lockPhone(locked: Boolean) =
        shadowOf(t.context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(locked)

    private fun count(tag: String): Int = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    private fun waitUntil(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!what()) {
            compose.waitForIdle()
            check(System.currentTimeMillis() < end) { "timed out" }
            Thread.sleep(10)
        }
    }

    private fun showRing(hideTitles: Boolean, locked: Boolean) {
        val alarm: AlarmInput = runBlocking {
            t.tasks.settings.set(SettingKeys.NotificationPrivacy.name, hideTitles.toString())
            t.tasks.repository.create(TaskDraft(title = TITLE, remindAt = t.clock.instant().minus(Duration.ofMinutes(1)), isUrgent = true))
            t.env.workspaceFeed().single()
        }
        lockPhone(locked)
        InAppRing.install(t.env, InAppRing(t.env) { QuietFeedback() })
        compose.setContent { RemftTheme { AlarmRingOverlay(t.env, alarm, missed = false, onOpenTask = {}) } }
        waitUntil { count("alarm-title") == 1 }
    }

    private fun titleIs(text: String) {
        compose.onNodeWithTag("alarm-title").assertTextContains(text)
    }

    @Test
    fun aLockedPhoneWithHiddenTitlesShowsOnlyTheAppName() {
        showRing(hideTitles = true, locked = true)
        titleIs("RemFT")
        assertEquals(0, compose.onAllNodes(hasText(TITLE, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun aLockedPhoneShowsTheTitleWhenTitlesAreNotHidden() {
        showRing(hideTitles = false, locked = true)
        titleIs(TITLE)
    }

    @Test
    fun anUnlockedPhoneShowsTheTitleEvenWhenNotificationsHideIt() {
        showRing(hideTitles = true, locked = false)
        titleIs(TITLE)
    }

    @Test
    fun unlockingThePhoneBringsTheTitleBack() {
        showRing(hideTitles = true, locked = true)
        titleIs("RemFT")
        lockPhone(false)
        t.context.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        waitUntil { compose.onAllNodes(hasText(TITLE)).fetchSemanticsNodes().size == 1 }
        titleIs(TITLE)
    }

    private companion object {
        const val TITLE = "Call the plumber"
    }
}
