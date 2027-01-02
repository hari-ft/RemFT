package com.ftapps.remft.ui.alarm

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowMediaPlayer.MediaInfo
import org.robolectric.shadows.util.DataSource

@RunWith(AndroidJUnit4::class)
class AlarmSoundReleaseTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val broken: Uri = Uri.parse("content://sounds/broken")
    private val good: Uri = Uri.parse("content://sounds/good")
    private val players = mutableListOf<ShadowMediaPlayer>()

    @Before
    fun setUp() {
        ShadowMediaPlayer.setCreateListener { _: MediaPlayer, shadow: ShadowMediaPlayer -> players += shadow }
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(context, good), MediaInfo(5_000, 0))
        ShadowMediaPlayer.addException(DataSource.toDataSource(context, broken), java.io.IOException("cannot open"))
    }

    @After
    fun tearDown() = ShadowMediaPlayer.resetStaticState()

    @Test
    fun aSoundThatCannotBeOpenedIsReleasedBeforeTheOtherOnePlays() {
        val feedback = MediaAlarmFeedback(context, { broken }, { good })
        feedback.start()
        assertTrue(feedback.state.value.playing)
        assertTrue(feedback.state.value.fallback)
        assertEquals(listOf(ShadowMediaPlayer.State.END, ShadowMediaPlayer.State.STARTED), players.map { it.state })
        feedback.stop()
        assertEquals(listOf(ShadowMediaPlayer.State.END, ShadowMediaPlayer.State.END), players.map { it.state })
    }

    @Test
    fun twoSoundsThatCannotBeOpenedLeaveNoPlayerBehind() {
        val feedback = MediaAlarmFeedback(context, { broken }, { broken })
        feedback.start()
        assertTrue(feedback.state.value.blocked)
        assertFalse(feedback.state.value.playing)
        assertEquals(listOf(ShadowMediaPlayer.State.END, ShadowMediaPlayer.State.END), players.map { it.state })
    }
}
