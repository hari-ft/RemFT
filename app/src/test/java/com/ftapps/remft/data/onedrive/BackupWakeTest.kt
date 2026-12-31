package com.ftapps.remft.data.onedrive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.auto.DestinationStatus
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.domain.time.UtcText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class BackupWakeTest {
    private lateinit var rig: OneDriveRig
    private val booked = ArrayList<Duration?>()
    private val untilNextSlot = Duration.ofHours(16)

    @Before
    fun setUp() {
        rig = OneDriveRig()
        runBlocking { rig.store.set(SettingKeys.OneDriveOn.name, "true") }
    }

    @After
    fun tearDown() = rig.close()

    private suspend fun bookedWake(): Duration? {
        BackupWake(rig.store, WakeBooker { booked.add(it) }, clock = { rig.now }, zone = { ZoneOffset.UTC }, log = BackupLog.None).plan()
        return booked.last()
    }

    private suspend fun lastBackup(at: Instant, status: DestinationStatus) {
        rig.store.set(SettingKeys.AutoBackupLastOk.name, UtcText.format(at))
        rig.store.set(DestinationStatus.key(OneDriveConfig.DESTINATION_ID), status.encode())
    }

    @Test
    fun aBackupMissedWithoutInternetIsTriedAgainWithinTheHour() = runBlocking {
        lastBackup(rig.now.minus(Duration.ofDays(2)), DestinationStatus(rig.now, false, OneDriveErrors.OFFLINE))
        assertEquals(BackupWake.MISSED_WAIT, bookedWake())
    }

    @Test
    fun aSlotThatPassedWithoutATryIsCaughtUpWithinTheHour() = runBlocking {
        val last = rig.now.minus(Duration.ofDays(2))
        lastBackup(last, DestinationStatus(last, true))
        assertEquals(BackupWake.MISSED_WAIT, bookedWake())
        rig.store.remove(SettingKeys.AutoBackupLastOk.name)
        rig.store.remove(DestinationStatus.key(OneDriveConfig.DESTINATION_ID))
        assertEquals(BackupWake.MISSED_WAIT, bookedWake())
    }

    @Test
    fun aSlotSoonerThanTheHourIsKept() = runBlocking {
        rig.now = Instant.parse("2026-11-20T01:30:00Z")
        assertEquals(Duration.ofMinutes(30), bookedWake())
    }

    @Test
    fun afterABackupTheNextSlotIsBooked() = runBlocking {
        val last = rig.now.minus(Duration.ofHours(1))
        lastBackup(last, DestinationStatus(last, true))
        assertEquals(untilNextSlot, bookedWake())
    }

    @Test
    fun aBackupWaitingForTheUserOrFailingOtherwiseKeepsItsSlots() = runBlocking {
        val last = rig.now.minus(Duration.ofDays(2))
        lastBackup(last, DestinationStatus(rig.now, false, OneDriveErrors.FULL))
        assertEquals(untilNextSlot, bookedWake())
        lastBackup(last, DestinationStatus(rig.now, false, OneDriveErrors.PHONE_FULL))
        assertEquals(untilNextSlot, bookedWake())

        lastBackup(last, DestinationStatus(rig.now, false, OneDriveErrors.OFFLINE))
        rig.store.set(SettingKeys.OneDriveReconnect.name, "true")
        assertEquals(untilNextSlot, bookedWake())
        rig.store.remove(SettingKeys.OneDriveReconnect.name)

        rig.store.set(SettingKeys.AutoBackupPaused.name, "paused")
        assertEquals(untilNextSlot, bookedWake())
    }

    @Test
    fun nothingIsBookedWhileOneDriveIsOff() = runBlocking {
        rig.store.remove(SettingKeys.OneDriveOn.name)
        assertNull(bookedWake())
    }
}
