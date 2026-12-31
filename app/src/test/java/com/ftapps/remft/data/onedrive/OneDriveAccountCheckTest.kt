package com.ftapps.remft.data.onedrive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.settings.SettingKey
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.testing.UnreadableSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OneDriveAccountCheckTest {
    private val rig = OneDriveRig()
    private val adopted = ArrayList<String>()
    private val mirror = FakeBackupMirror()
    private var asked = 0
    private var answer: () -> String? = { "first@example.com" }
    private var adopt: (String) -> Unit = { adopted += it }

    private val account = OneDriveAccountCheck(
        store = rig.store,
        accountName = {
            asked++
            answer()
        },
        adopt = { adopt(it) },
        log = BackupLog.None,
    )
    private val checked = AccountCheckedMirror(account, mirror)

    @After
    fun tearDown() = rig.close()

    private suspend fun setting(key: SettingKey): String? = rig.store.get(key.name)

    private suspend fun shown(): String? = AutoBackupHealth.snapshots(rig.store, flowOf(true)).first().account

    private suspend fun confirmedAs(name: String) {
        rig.store.setAll(mapOf(SettingKeys.OneDriveAccount.name to name, SettingKeys.OneDriveAccountChecked.name to name))
    }

    private suspend fun codeOf(block: suspend () -> Unit): String {
        try {
            block()
        } catch (e: OneDriveException) {
            return e.code
        }
        fail("The mirror should wait for the account")
        return ""
    }

    @Test
    fun aKnownAccountIsNeverAskedForAgain() = runBlocking {
        confirmedAs("first@example.com")
        assertEquals("first@example.com", shown())
        checked.catchUp()
        checked.planForBackup(rig.now)
        assertEquals(1, mirror.catchUps)
        assertEquals(0, asked)
        assertTrue(adopted.isEmpty())
        assertNull(setting(SettingKeys.MirrorAccount))
    }

    @Test
    fun aNameSavedByAnOlderVersionIsNotShownUntilOneDriveConfirmsIt() = runBlocking {
        rig.store.set(SettingKeys.OneDriveAccount.name, "first@example.com")
        assertNull(shown())
        answer = { throw OneDriveException(OneDriveErrors.OFFLINE) }
        assertEquals(OneDriveErrors.OFFLINE, codeOf { checked.catchUp() })
        assertNull(shown())
        assertEquals("first@example.com", setting(SettingKeys.MirrorAccount))

        answer = { "second@example.com" }
        checked.catchUp()
        assertEquals("second@example.com", shown())
        assertEquals(listOf("second@example.com"), adopted)
        checked.catchUp()
        assertEquals(2, asked)
    }

    @Test
    fun aNameSavedByAnOlderVersionThatIsRightIsShownAgain() = runBlocking {
        rig.store.set(SettingKeys.OneDriveAccount.name, "first@example.com")
        rig.store.set(SettingKeys.MirrorAccount.name, "first@example.com")
        checked.catchUp()
        assertEquals("first@example.com", shown())
        assertEquals("first@example.com", setting(SettingKeys.MirrorAccount))
        assertEquals(1, asked)
    }

    @Test
    fun disconnectingWhileTheNameIsAskedForKeepsNoName() = runBlocking {
        answer = {
            runBlocking { account.forget() }
            "first@example.com"
        }
        assertEquals(OneDriveErrors.SIGNED_OUT, codeOf { checked.catchUp() })
        assertEquals(0, mirror.catchUps)
        assertNull(setting(SettingKeys.OneDriveAccount))
        assertNull(shown())
    }

    @Test
    fun aSignInThatCannotClearTheOldNameIsRefused() = runBlocking {
        val broken = OneDriveAccountCheck(UnreadableSettings.store(), { answer() }, { adopt(it) }, BackupLog.None)
        var connected = false
        assertEquals(OneDriveErrors.SIGN_IN_FAILED, codeOf { broken.signIn { connected = true } })
        assertFalse(connected)
        assertFalse(broken.forget())
    }

    @Test
    fun beingOfflineHoldsTheMirrorWithoutSigningOut() = runBlocking {
        rig.auth().connect(OneDriveGrant("ACCESS", "REFRESH", rig.now.plusSeconds(3_600)))
        answer = { throw OneDriveException(OneDriveErrors.OFFLINE) }
        assertEquals(OneDriveErrors.OFFLINE, codeOf { checked.catchUp() })
        assertEquals(OneDriveErrors.OFFLINE, codeOf { checked.planForBackup(rig.now) })
        assertEquals(0, mirror.catchUps)
        assertNull(setting(SettingKeys.OneDriveAccount))
        assertNull(setting(SettingKeys.OneDriveReconnect))
        assertEquals("REFRESH", rig.storedToken())
        answer = { "first@example.com" }
        checked.catchUp()
        assertEquals(1, mirror.catchUps)
        assertEquals(listOf("first@example.com"), adopted)
        assertEquals("first@example.com", setting(SettingKeys.OneDriveAccount))
    }

    @Test
    fun anAccountWithoutANameHoldsTheMirror() = runBlocking {
        answer = { null }
        assertEquals(OneDriveErrors.ERROR, codeOf { checked.catchUp() })
        assertEquals(0, mirror.catchUps)
        assertNull(setting(SettingKeys.OneDriveAccount))
    }

    @Test
    fun anAccountThatCouldNotBeAdoptedIsCheckedAgain() = runBlocking {
        adopt = { throw IllegalStateException("database is busy") }
        assertTrue(runCatching { checked.catchUp() }.isFailure)
        assertNull(setting(SettingKeys.OneDriveAccount))
        adopt = { adopted += it }
        checked.catchUp()
        assertEquals(2, asked)
        assertEquals(1, mirror.catchUps)
        assertEquals("first@example.com", setting(SettingKeys.OneDriveAccount))
    }

    @Test
    fun signingInAgainForgetsTheNameButKeepsWhoOwnsTheMirror() = runBlocking {
        confirmedAs("first@example.com")
        var namedWhileConnecting: String? = "not connected"
        account.signIn { namedWhileConnecting = setting(SettingKeys.OneDriveAccount) }
        assertNull(namedWhileConnecting)
        assertNull(setting(SettingKeys.OneDriveAccount))
        assertNull(setting(SettingKeys.OneDriveAccountChecked))
        assertNull(shown())
        assertEquals("first@example.com", setting(SettingKeys.MirrorAccount))
    }

    @Test
    fun forgettingTheNameNeverReplacesTheOwnerOfTheMirror() = runBlocking {
        rig.store.set(SettingKeys.OneDriveAccount.name, "second@example.com")
        rig.store.set(SettingKeys.MirrorAccount.name, "first@example.com")
        account.forget()
        assertNull(setting(SettingKeys.OneDriveAccount))
        assertEquals("first@example.com", setting(SettingKeys.MirrorAccount))
    }
}
