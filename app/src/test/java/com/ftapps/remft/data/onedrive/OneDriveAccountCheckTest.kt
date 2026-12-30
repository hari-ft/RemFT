package com.ftapps.remft.data.onedrive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.settings.SettingKey
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
        rig.store.set(SettingKeys.OneDriveAccount.name, "first@example.com")
        checked.catchUp()
        checked.planForBackup(rig.now)
        assertEquals(1, mirror.catchUps)
        assertEquals(0, asked)
        assertTrue(adopted.isEmpty())
        assertNull(setting(SettingKeys.MirrorAccount))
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
        rig.store.set(SettingKeys.OneDriveAccount.name, "first@example.com")
        var namedWhileConnecting: String? = "not connected"
        account.signIn { namedWhileConnecting = setting(SettingKeys.OneDriveAccount) }
        assertNull(namedWhileConnecting)
        assertNull(setting(SettingKeys.OneDriveAccount))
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
