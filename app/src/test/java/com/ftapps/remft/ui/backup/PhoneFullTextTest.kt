package com.ftapps.remft.ui.backup

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.R
import com.ftapps.remft.data.mirror.MirrorDownloadPhase
import com.ftapps.remft.data.mirror.MirrorDownloadState
import com.ftapps.remft.data.onedrive.OneDriveErrors
import com.ftapps.remft.data.onedrive.OneDriveException
import com.ftapps.remft.domain.backup.BackupErrorCode
import com.ftapps.remft.domain.backup.BackupException
import com.ftapps.remft.ui.onedrive.AutoBackupText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class PhoneFullTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun aBackupOrRestoreThatDoesNotFitSaysSo() {
        val full = IOException("write failed: ENOSPC (No space left on device)")
        assertEquals(R.string.backup_error_no_space, backupFailureRes(full))
        assertEquals(R.string.backup_error_no_space, backupFailureRes(IllegalStateException("copy failed", full)))
        assertEquals(R.string.backup_error_no_space, backupFailureRes(OneDriveException(OneDriveErrors.PHONE_FULL)))
        assertEquals(R.string.error_unknown, backupFailureRes(IOException("read failed")))
        assertEquals(R.string.backup_error_damaged, backupFailureRes(BackupException(BackupErrorCode.DAMAGED)))
    }

    @Test
    fun theHomeDownloadCardDoesNotCallAFullPhoneOffline() {
        val state = MirrorDownloadState(MirrorDownloadPhase.Waiting, total = 3, done = 1, error = OneDriveErrors.PHONE_FULL)
        val line = AutoBackupText.downloadLine(context.resources, state).orEmpty()
        assertTrue(line, line.contains("not enough space on the phone"))
        assertFalse(line, line.contains("internet"))
    }
}
