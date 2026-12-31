package com.ftapps.remft.data.onedrive

import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.mirror.BackupMirror
import com.ftapps.remft.data.mirror.MirrorCatchUp
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.data.prefs.SettingsUnavailable
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.MirrorRef
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

class OneDriveAccountCheck(
    private val store: SettingsStore,
    private val accountName: suspend () -> String?,
    private val adopt: suspend (account: String) -> Unit,
    private val log: BackupLog = AndroidBackupLog,
) {
    private val lock = Mutex()
    private val naming = Mutex()
    private var timesForgotten = 0

    suspend fun signIn(connect: suspend () -> Unit) = lock.withLock {
        if (!forget()) throw OneDriveException(OneDriveErrors.SIGN_IN_FAILED)
        connect()
    }

    suspend fun forget(): Boolean = naming.withLock {
        timesForgotten++
        clearName()
    }

    suspend fun confirm() {
        if (isKnown()) return
        lock.withLock {
            if (isKnown()) return
            val before = naming.withLock {
                if (!clearName()) throw OneDriveException(OneDriveErrors.UNKNOWN)
                timesForgotten
            }
            val account = ask()
            adopt(account)
            naming.withLock {
                if (timesForgotten != before) throw OneDriveException(OneDriveErrors.SIGNED_OUT)
                store.setAll(mapOf(SettingKeys.OneDriveAccount.name to account, SettingKeys.OneDriveAccountChecked.name to account))
            }
        }
    }

    private suspend fun clearName(): Boolean {
        val saved = try {
            store.snapshot()
        } catch (_: SettingsUnavailable) {
            return false
        }
        val named = listOf(SettingKeys.OneDriveAccount.name, SettingKeys.OneDriveAccountChecked.name).filter { it in saved }
        if (named.isEmpty()) return true
        val account = saved[SettingKeys.OneDriveAccount.name]
        val owner = if (account != null && SettingKeys.MirrorAccount.name !in saved) mapOf(SettingKeys.MirrorAccount.name to account) else emptyMap()
        return store.setAll(owner, removing = named)
    }

    private suspend fun isKnown(): Boolean =
        checkedName(store.get(SettingKeys.OneDriveAccount.name), store.get(SettingKeys.OneDriveAccountChecked.name)) != null

    private suspend fun ask(): String = try {
        accountName() ?: throw OneDriveException(OneDriveErrors.ERROR)
    } catch (e: OneDriveException) {
        log.warn("autobackup.onedrive_account_failed", fields = mapOf("code" to e.code))
        throw e
    }

    companion object {
        fun checkedName(account: String?, checked: String?): String? = account?.takeIf { it.isNotBlank() && it == checked }
    }
}

class AccountCheckedMirror(
    private val account: OneDriveAccountCheck,
    private val mirror: BackupMirror,
) : BackupMirror {
    override suspend fun catchUp(deadline: Instant?, force: Boolean): MirrorCatchUp {
        account.confirm()
        return mirror.catchUp(deadline, force)
    }

    override suspend fun planForBackup(backupAt: Instant): Map<String, MirrorRef> {
        account.confirm()
        return mirror.planForBackup(backupAt)
    }
}
