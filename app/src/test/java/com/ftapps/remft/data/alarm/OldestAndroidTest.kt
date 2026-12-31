package com.ftapps.remft.data.alarm

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class OldestAndroidTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val health = AndroidAlarmHealth(context)

    private fun actions(kind: PermissionKind) = health.intentsFor(kind).map { it.action }

    @Test
    fun theAppNeedsAndroid13OrLater() {
        assertEquals(33, context.applicationInfo.minSdkVersion)
    }

    @Test
    fun android13HasNoFullScreenSwitchSoTheAppPageOpensInstead() {
        assertEquals(true, health.status().fullScreen)
        assertEquals(listOf(Settings.ACTION_APPLICATION_DETAILS_SETTINGS), actions(PermissionKind.FULL_SCREEN))
    }

    @Test
    fun notificationsAndExactAlarmsOpenTheirOwnPagesFirst() {
        assertEquals(
            listOf(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
            actions(PermissionKind.NOTIFICATIONS),
        )
        assertEquals(
            listOf(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Settings.ACTION_APPLICATION_DETAILS_SETTINGS),
            actions(PermissionKind.EXACT_ALARMS),
        )
    }

    @Test
    fun anAlarmChannelPlaysItsSoundAsAnAlarmAndVibrates() {
        val id = AndroidAlarmGateway.ensureChannel(context, urgent = true, soundName = "remft_alarm")
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(id)
        assertNotNull(channel.sound)
        assertEquals(AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
        assertTrue(channel.shouldVibrate())
    }
}
