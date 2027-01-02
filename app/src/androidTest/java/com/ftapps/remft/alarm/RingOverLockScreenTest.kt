package com.ftapps.remft.alarm

import android.app.KeyguardManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ftapps.remft.R
import com.ftapps.remft.data.alarm.AlarmEnvironment
import com.ftapps.remft.data.alarm.AlarmRuntime
import com.ftapps.remft.domain.tasks.TaskDraft
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class RingOverLockScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val env: AlarmEnvironment get() = AlarmRuntime.get(context)

    @Test
    fun anUrgentAlarmRingsOverTheLockedPhoneAndStopsWithoutUnlockingIt() {
        assumeTrue("the phone has to be locked for this test", keyguard.isKeyguardLocked)
        val taskId = runBlocking {
            env.tasks.create(TaskDraft(title = TITLE, remindAt = Instant.now().plus(RINGS_IN), isUrgent = true))
                .also { env.scheduler.pass() }
        }
        try {
            waitUntil("the alarm makes a sound") { alarmSounds() }
            waitUntil("the screen is on") { power.isInteractive }
            waitUntil("the ring screen is in front") { onScreen(acknowledgeLabel) != null }
            assertTrue("the phone is still locked while it rings", keyguard.isKeyguardLocked)
            assertTrue("the button can be pressed", press(onScreen(acknowledgeLabel)))
            waitUntil("the sound stops") { !alarmSounds() }
            waitUntil("the app leaves the lock screen") { instrumentation.uiAutomation.rootInActiveWindow?.packageName != context.packageName }
            assertTrue("the phone is still locked afterwards", keyguard.isKeyguardLocked)
        } finally {
            remove(taskId)
        }
    }

    private val acknowledgeLabel: String get() = context.getString(R.string.notif_action_acknowledge)

    private fun remove(taskId: String) = runBlocking {
        env.tasks.delete(taskId)
        env.database().openHelper.writableDatabase.execSQL("DELETE FROM trash_items WHERE entity_id = ?", arrayOf(taskId))
        env.scheduler.pass()
    }

    private fun alarmSounds(): Boolean =
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    private fun onScreen(text: String): AccessibilityNodeInfo? =
        instrumentation.uiAutomation.rootInActiveWindow
            ?.takeIf { it.packageName == context.packageName }
            ?.let(::withChildren)
            ?.firstOrNull { it.text?.toString() == text || it.contentDescription?.toString() == text }

    private fun withChildren(node: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(node)
        for (index in 0 until node.childCount) node.getChild(index)?.let { yieldAll(withChildren(it)) }
    }

    private fun press(node: AccessibilityNodeInfo?): Boolean {
        val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: return false
        return button.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + PATIENCE.toMillis()
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("waited in vain until $what")
            Thread.sleep(200)
        }
    }

    private companion object {
        const val TITLE = "Lock screen ring check"
        val RINGS_IN: Duration = Duration.ofSeconds(15)
        val PATIENCE: Duration = Duration.ofSeconds(45)
    }
}
