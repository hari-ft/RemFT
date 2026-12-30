package com.ftapps.remft.data.onedrive

import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.mirror.BackupMirror
import com.ftapps.remft.data.mirror.MirrorCatchUp
import com.ftapps.remft.data.prefs.SettingsStore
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

    suspend fun signIn(connect: suspend () -> Unit) = lock.withLock {
        forget()
        connect()
    }

    suspend fun forget() {
        val account = store.get(SettingKeys.OneDriveAccount.name) ?: return
        if (store.get(SettingKeys.MirrorAccount.name) == null) store.set(SettingKeys.MirrorAccount.name, account)
        store.remove(SettingKeys.OneDriveAccount.name)
    }

    suspend fun confirm() {
        if (isKnown()) return
        lock.withLock {
            if (isKnown()) return
            val account = ask()
            adopt(account)
            store.set(SettingKeys.OneDriveAccount.name, account)
        }
    }

    private suspend fun isKnown(): Boolean = store.get(SettingKeys.OneDriveAccount.name) != null

    private suspend fun ask(): String = try {
        accountName() ?: throw OneDriveException(OneDriveErrors.ERROR)
    } catch (e: OneDriveException) {
        log.warn("autobackup.onedrive_account_failed", fields = mapOf("code" to e.code))
        throw e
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
