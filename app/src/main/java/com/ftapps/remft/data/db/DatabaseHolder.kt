package com.ftapps.remft.data.db

import android.content.Context
import com.ftapps.remft.data.alarm.AppLogLevel
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.domain.backup.restore.BackupRestore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import java.io.File

class DatabaseRestoring : IllegalStateException("The database is being replaced by a restore")

class DatabaseRecoveryPending : IllegalStateException("An interrupted restore must be finished before the database opens")

class DatabaseHolder(private val context: Context, private val fileOverride: File? = null) : DatabaseSource {
    private val current = MutableStateFlow<RemftDatabase?>(null)

    @Volatile
    private var restoring = false

    val file: File get() = fileOverride ?: DatabaseFactory.databaseFile(context)

    val db: RemftDatabase
        get() = current.value ?: synchronized(this) {
            if (restoring) throw DatabaseRestoring()
            current.value ?: run {
                if (BackupRestore.openBlocked(file)) throw DatabaseRecoveryPending()
                DatabaseFactory.open(context, file).also { current.value = it }
            }
        }

    val isOpen: Boolean get() = current.value != null

    val isRestoring: Boolean get() = restoring

    override fun invoke(): RemftDatabase = db

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun <T> watch(query: (RemftDatabase) -> Flow<T>): Flow<T> = flow {
        openUnlessReplacing()
        emitAll(current.flatMapLatest { database -> if (database == null) emptyFlow() else watchOne(database, query) })
    }

    private fun openUnlessReplacing() {
        try {
            invoke()
        } catch (e: DatabaseRestoring) {
            waitForReplacement(e)
        } catch (e: DatabaseRecoveryPending) {
            waitForReplacement(e)
        }
    }

    private fun <T> watchOne(database: RemftDatabase, query: (RemftDatabase) -> Flow<T>): Flow<T> =
        flow { emitAll(query(database)) }.catch { error ->
            if (current.value === database) throw error
            waitForReplacement(error)
        }

    private fun waitForReplacement(reason: Throwable) =
        AppLogs.record(AppLogLevel.INFO, "restore.watch_waits", emptyMap(), reason)

    fun close() {
        synchronized(this) {
            val closing = current.value
            current.value = null
            closing?.close()
        }
    }

    fun detachForRestore(): RemftDatabase? = synchronized(this) {
        restoring = true
        current.value.also { current.value = null }
    }

    fun reopenAfterRestore() {
        synchronized(this) {
            restoring = false
        }
    }
}
