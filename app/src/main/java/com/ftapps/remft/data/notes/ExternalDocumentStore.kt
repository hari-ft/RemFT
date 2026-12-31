package com.ftapps.remft.data.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.notes.ExternalDecoded
import com.ftapps.remft.domain.notes.ExternalDocHandle
import com.ftapps.remft.domain.notes.ExternalDocuments
import com.ftapps.remft.domain.notes.ExternalDraft
import com.ftapps.remft.domain.notes.ExternalEncoding
import com.ftapps.remft.domain.notes.LineEndings
import com.ftapps.remft.domain.notes.NoteText
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

data class ImportedMarkdown(val name: String, val markdown: String)

sealed interface ImportResult {
    data class Ok(val document: ImportedMarkdown) : ImportResult
    data class TooLarge(val megabytes: String) : ImportResult
    data object Failed : ImportResult
}

data class ExternalSession(
    val handle: ExternalDocHandle,
    val markdown: String,
    val encoding: ExternalEncoding,
    val sha256: String,
    val writable: Boolean,
    val endings: LineEndings = LineEndings(),
    val unsaved: String? = null,
)

enum class ExternalOpenRefusal { Gone, Denied, TooLarge, LostAccess }

sealed interface ExternalOpenResult {
    data class Opened(val session: ExternalSession) : ExternalOpenResult
    data class Refused(val reason: ExternalOpenRefusal) : ExternalOpenResult
}

sealed interface ExternalSaveOutcome {
    data class Saved(val session: ExternalSession) : ExternalSaveOutcome
    data object Conflict : ExternalSaveOutcome
    data object LostAccess : ExternalSaveOutcome
    data object Failed : ExternalSaveOutcome
}

class TooLargeException(val size: Long) : Exception()

class ExternalDocumentStore(private val context: Context, private val settings: SettingsStore) {
    private val resolver get() = context.contentResolver
    private val draftsDir by lazy { File(context.noBackupFilesDir, DRAFTS_FOLDER) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val draftWork = Dispatchers.IO.limitedParallelism(1)
    private val draftScope = CoroutineScope(SupervisorJob() + draftWork)
    private val fileWork = Mutex()
    private val mutableSession = MutableStateFlow<ExternalSession?>(null)
    val session: StateFlow<ExternalSession?> = mutableSession.asStateFlow()
    private val mutableImport = MutableStateFlow<ImportedMarkdown?>(null)
    val pendingImport: StateFlow<ImportedMarkdown?> = mutableImport.asStateFlow()

    val recents: Flow<List<ExternalDocHandle>> = settings.flow(SettingKeys.ExternalRecents.name).map { ExternalDocuments.parseRecents(it) }

    fun setPendingImport(document: ImportedMarkdown?) {
        mutableImport.value = document
    }

    fun closeSession() {
        mutableSession.value = null
    }

    private fun draftFile(token: String): File = File(draftsDir, "${ExternalDocuments.sha256(token.toByteArray())}.json")

    private fun readDraft(token: String): ExternalDraft? {
        val file = draftFile(token)
        if (!file.isFile) return null
        return runCatching { ExternalDocuments.parseDraft(file.readText()) }
            .onFailure { AppLogs.warn("notes.draft_unreadable", it) }
            .getOrNull()
            ?.takeIf { it.handle.token == token }
    }

    private fun writeDraft(draft: ExternalDraft) {
        draftsDir.mkdirs()
        val file = draftFile(draft.handle.token)
        val part = File(draftsDir, "${file.name}.part")
        part.writeText(ExternalDocuments.encodeDraft(draft))
        if (part.renameTo(file)) return
        file.delete()
        if (!part.renameTo(file)) error("rename failed")
    }

    fun keepDraft(token: String, text: String) {
        val current = mutableSession.value?.takeIf { it.handle.token == token } ?: return
        draftScope.launch {
            runCatching {
                val original = current.endings.restore(current.markdown, current.markdown)
                writeDraft(ExternalDraft(current.handle, current.encoding, current.sha256, original, text))
            }.onFailure { AppLogs.warn("notes.draft_failed", it) }
        }
    }

    fun dropDraft(token: String) {
        draftScope.launch { draftFile(token).delete() }
    }

    suspend fun dropOldDrafts(now: Long = System.currentTimeMillis()): Int = withContext(draftWork) {
        val open = mutableSession.value?.let { draftFile(it.handle.token).name }
        val keptFrom = now - DRAFT_KEPT_MS
        val removed = draftsDir.listFiles().orEmpty().count { file ->
            file.name != open && file.lastModified() in 1 until keptFrom && isReadable(file) && file.delete()
        }
        if (removed > 0) AppLogs.info("notes.old_drafts_removed", mapOf("files" to removed))
        removed
    }

    private fun isReadable(file: File): Boolean = runCatching { file.readBytes() }.isSuccess

    private fun displayName(uri: Uri): String {
        val fallback = uri.lastPathSegment?.substringAfterLast('/') ?: "document.md"
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
            }
        }.getOrNull() ?: fallback
    }

    private fun declaredSize(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    }.getOrNull()

    private fun documentFlags(uri: Uri): Int? = runCatching {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else null
        }
    }.getOrNull()

    private fun opensForWriting(uri: Uri): Boolean = runCatching {
        resolver.openFileDescriptor(uri, OPEN_WITHOUT_CHANGING)?.use { true } ?: false
    }.getOrDefault(false)

    private fun providerAllowsWrite(uri: Uri): Boolean {
        val flags = documentFlags(uri) ?: return opensForWriting(uri)
        if (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0) return true
        return uri.authority == MEDIA_DOCUMENTS && opensForWriting(uri)
    }

    private fun onDiskSha256(uri: Uri): String {
        val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        return stream.use { ExternalDocuments.sha256(it) }
    }

    private fun readBytes(uri: Uri, limit: Int): ByteArray {
        val declared = declaredSize(uri)
        if (declared != null && declared > limit) throw TooLargeException(declared)
        val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw TooLargeException(total)
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    suspend fun readImport(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        try {
            val bytes = readBytes(uri, NoteText.MARKDOWN_MAX_BYTES)
            val decoded = ExternalDocuments.decode(bytes)
            AppLogs.info("notes.import_read", mapOf("bytes" to bytes.size))
            ImportResult.Ok(ImportedMarkdown(displayName(uri), decoded.text))
        } catch (e: TooLargeException) {
            AppLogs.warn("notes.import_too_large", fields = mapOf("bytes" to e.size))
            ImportResult.TooLarge(String.format(java.util.Locale.ENGLISH, "%.1f", e.size / (1024.0 * 1024.0)))
        } catch (e: Exception) {
            AppLogs.warn("notes.import_failed", e)
            ImportResult.Failed
        }
    }

    private fun persist(uri: Uri): Boolean {
        val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            resolver.takePersistableUriPermission(uri, both)
            true
        } catch (_: SecurityException) {
            runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            false
        }
    }

    private fun hasWriteGrant(uri: Uri): Boolean =
        resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }

    suspend fun open(uri: Uri, fresh: Boolean): ExternalOpenResult = withContext(Dispatchers.IO) {
        val writeGranted = if (fresh) persist(uri) else hasWriteGrant(uri)
        val draft = withContext(draftWork) { readDraft(uri.toString()) }
        if (draft != null) opened(sessionFrom(draft, uri, writeGranted)) else openFile(uri, fresh, writeGranted)
    }

    private fun sessionFrom(draft: ExternalDraft, uri: Uri, writeGranted: Boolean) = ExternalSession(
        handle = draft.handle,
        markdown = LineEndings.normalised(draft.original),
        encoding = draft.encoding,
        sha256 = draft.sha256,
        writable = writeGranted && providerAllowsWrite(uri) && draft.encoding != ExternalEncoding.NotText,
        endings = LineEndings.of(draft.original),
        unsaved = draft.text,
    )

    private suspend fun opened(session: ExternalSession): ExternalOpenResult {
        remember(session.handle)
        mutableSession.value = session
        return ExternalOpenResult.Opened(session)
    }

    private suspend fun openFile(uri: Uri, fresh: Boolean, writeGranted: Boolean): ExternalOpenResult {
        val bytes = try {
            readBytes(uri, ExternalDocuments.MAX_BYTES)
        } catch (e: TooLargeException) {
            AppLogs.warn("notes.external_open_refused", fields = mapOf("reason" to "too_large", "bytes" to e.size))
            return ExternalOpenResult.Refused(ExternalOpenRefusal.TooLarge)
        } catch (e: SecurityException) {
            AppLogs.warn("notes.external_open_refused", e, mapOf("reason" to if (fresh) "denied" else "lost_access"))
            return ExternalOpenResult.Refused(if (fresh) ExternalOpenRefusal.Denied else ExternalOpenRefusal.LostAccess)
        } catch (e: FileNotFoundException) {
            AppLogs.warn("notes.external_open_refused", e, mapOf("reason" to "gone"))
            return ExternalOpenResult.Refused(ExternalOpenRefusal.Gone)
        } catch (e: Exception) {
            AppLogs.warn("notes.external_open_failed", e)
            return ExternalOpenResult.Refused(ExternalOpenRefusal.Denied)
        }
        val decoded: ExternalDecoded = ExternalDocuments.decode(bytes)
        val handle = ExternalDocHandle(uri.toString(), ExternalDocuments.KIND_ANDROID_URI, displayName(uri))
        val session = ExternalSession(
            handle = handle,
            markdown = decoded.text,
            encoding = decoded.encoding,
            sha256 = ExternalDocuments.sha256(bytes),
            writable = writeGranted && providerAllowsWrite(uri) && decoded.encoding != ExternalEncoding.NotText,
            endings = decoded.endings,
        )
        return opened(session)
    }

    suspend fun reopen(handle: ExternalDocHandle): ExternalOpenResult {
        val result = open(handle.token.toUri(), fresh = false)
        if (result is ExternalOpenResult.Refused && result.reason != ExternalOpenRefusal.TooLarge) forget(handle.token)
        return result
    }

    suspend fun save(markdown: String, force: Boolean): ExternalSaveOutcome {
        val token = mutableSession.value?.handle?.token ?: return ExternalSaveOutcome.Failed
        return fileWork.withLock { withContext(Dispatchers.IO) { saveNow(token, markdown, force) } }
    }

    private fun saveNow(token: String, markdown: String, force: Boolean): ExternalSaveOutcome {
        val current = mutableSession.value?.takeIf { it.handle.token == token && it.writable } ?: return ExternalSaveOutcome.Failed
        val uri = token.toUri()
        return try {
            if (!force && onDiskSha256(uri) != current.sha256) return ExternalSaveOutcome.Conflict
            val raw = current.endings.restore(markdown, current.markdown)
            val bytes = ExternalDocuments.encode(raw, current.encoding)
            val stream = resolver.openOutputStream(uri, "wt") ?: return ExternalSaveOutcome.Failed
            stream.use { it.write(bytes) }
            val saved = current.copy(
                markdown = LineEndings.normalised(raw),
                sha256 = ExternalDocuments.sha256(bytes),
                endings = LineEndings.of(raw),
                unsaved = null,
            )
            mutableSession.update { if (it?.handle?.token == token) saved else it }
            ExternalSaveOutcome.Saved(saved)
        } catch (e: SecurityException) {
            AppLogs.warn("notes.external_save_failed", e, mapOf("reason" to "lost_access"))
            ExternalSaveOutcome.LostAccess
        } catch (e: FileNotFoundException) {
            AppLogs.warn("notes.external_save_failed", e, mapOf("reason" to "gone"))
            ExternalSaveOutcome.LostAccess
        } catch (e: Exception) {
            AppLogs.error("notes.external_save_failed", e)
            ExternalSaveOutcome.Failed
        }
    }

    suspend fun reload(): ExternalOpenResult? {
        val current = mutableSession.value ?: return null
        val uri = current.handle.token.toUri()
        val result = fileWork.withLock {
            withContext(Dispatchers.IO) { openFile(uri, fresh = false, writeGranted = hasWriteGrant(uri)) }
        }
        if (result is ExternalOpenResult.Opened) dropDraft(current.handle.token)
        return result
    }

    suspend fun saveCopy(target: Uri, markdown: String): Boolean = withContext(Dispatchers.IO) {
        val current = mutableSession.value
        val raw = current?.endings?.restore(markdown, current.markdown) ?: markdown
        val encoding = current?.encoding ?: ExternalEncoding.Utf8
        runCatching {
            resolver.openOutputStream(target, "wt")?.use { it.write(ExternalDocuments.encode(raw, encoding)) } != null
        }.onFailure { AppLogs.warn("notes.save_copy_failed", it) }.getOrDefault(false)
    }

    private suspend fun remember(handle: ExternalDocHandle) {
        val current = ExternalDocuments.parseRecents(settings.get(SettingKeys.ExternalRecents.name))
        settings.set(SettingKeys.ExternalRecents.name, ExternalDocuments.encodeRecents(ExternalDocuments.push(current, handle)))
    }

    suspend fun forget(token: String) {
        val current = ExternalDocuments.parseRecents(settings.get(SettingKeys.ExternalRecents.name))
        settings.set(SettingKeys.ExternalRecents.name, ExternalDocuments.encodeRecents(ExternalDocuments.drop(current, token)))
    }

    companion object {
        const val DRAFTS_FOLDER = "external-drafts"
        const val DRAFT_KEPT_MS = 60L * 24 * 60 * 60 * 1_000
        const val MEDIA_DOCUMENTS = "com.android.providers.media.documents"
        private const val OPEN_WITHOUT_CHANGING = "rw"
    }
}
