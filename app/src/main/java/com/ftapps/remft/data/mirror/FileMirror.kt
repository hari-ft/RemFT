package com.ftapps.remft.data.mirror

import com.ftapps.remft.data.backup.AndroidBackupLog
import com.ftapps.remft.data.onedrive.LocalFileGone
import com.ftapps.remft.data.onedrive.MirrorRemote
import com.ftapps.remft.data.onedrive.OneDriveErrors
import com.ftapps.remft.data.onedrive.OneDriveException
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.backup.BackupLog
import com.ftapps.remft.domain.backup.PathText
import com.ftapps.remft.domain.time.UtcText
import com.ftapps.remft.domain.backup.FileOps
import com.ftapps.remft.domain.backup.MirrorRef
import com.ftapps.remft.domain.backup.mirror.MirrorFolder
import com.ftapps.remft.domain.backup.mirror.MirrorFolders
import com.ftapps.remft.domain.backup.mirror.MirrorPaths
import com.ftapps.remft.domain.backup.mirror.MirrorPlan
import com.ftapps.remft.domain.backup.mirror.MirrorRecord
import com.ftapps.remft.domain.backup.mirror.MirrorState
import com.ftapps.remft.domain.backup.mirror.QuickXorHash
import com.ftapps.remft.domain.backup.mirror.RemoteItem
import com.ftapps.remft.domain.settings.SettingKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class NeededFile(val storedName: String, val remotePath: String)

data class MirrorCatchUp(
    val uploaded: Int = 0,
    val failed: Int = 0,
    val remaining: Int = 0,
    val stoppedBy: String? = null,
    val movedToReview: Int = 0,
    val moved: Int = 0,
    val errors: Set<String> = emptySet(),
    val deleted: Int = 0,
    val stopped: Boolean = false,
)

enum class MirrorPhase { Folders, Moving, Uploading, Checking, Downloading }

data class MirrorProgress(
    val phase: MirrorPhase,
    val done: Int = 0,
    val total: Int = 0,
    val name: String? = null,
    val bytes: Long = 0,
    val size: Long = 0,
) {
    val fraction: Float?
        get() {
            if (total <= 0) return null
            val part = if (size > 0) bytes.coerceIn(0, size).toFloat() / size else 0f
            return ((done + part) / total).coerceIn(0f, 1f)
        }
}

data class MirrorCounts(val files: Int, val mirrored: Int, val toDownload: Int, val notFound: Int = 0)

data class PendingDownload(val row: MirrorRecord) {
    val storedName: String get() = row.localPath
}

data class FileHashes(val sha256: String, val quickXor: String, val size: Long)

interface BackupMirror {
    suspend fun catchUp(deadline: Instant? = null, force: Boolean = false): MirrorCatchUp
    suspend fun planForBackup(backupAt: Instant): Map<String, MirrorRef>
}

class FileMirror(
    private val sql: MirrorSql,
    private val remote: MirrorRemote,
    private val filesDir: File,
    private val store: SettingsStore,
    private val clock: () -> Instant = Instant::now,
    private val log: BackupLog = AndroidBackupLog,
    private val stopRequested: () -> Boolean = { false },
) : BackupMirror {
    private val catchUpLock = Mutex()
    private val downloadLocks = ConcurrentHashMap<String, Mutex>()
    private val progressState = MutableStateFlow<MirrorProgress?>(null)
    val progress: StateFlow<MirrorProgress?> = progressState.asStateFlow()

    suspend fun neededFiles(): Map<String, NeededFile> {
        val layout = io { MirrorLayout.read(sql) }
        val placed = MirrorFolders.decode(store.get(SettingKeys.MirrorFolders.name))
        return neededFrom(layout, placed).mapValues { (name, path) -> NeededFile(name, path) }
    }

    private fun neededFrom(layout: MirrorLayout, placed: Map<String, MirrorFolder>): Map<String, String> =
        layout.files.mapValues { layout.pathOf(it.value, placed) }

    suspend fun rows(): Map<String, MirrorRecord> = io {
        sql.query(
            "SELECT local_path, sha256, size_bytes, quick_xor_hash, state, remote_path, item_id, attempts, last_error, mirrored_at, listed_at, updated_at FROM file_mirrors",
        ) { c ->
            MirrorRecord(
                localPath = c.getString(0),
                sha256 = c.getString(1),
                sizeBytes = c.getLong(2),
                quickXorHash = c.stringOrNull(3),
                state = c.getString(4),
                remotePath = c.stringOrNull(5),
                itemId = c.stringOrNull(6),
                attempts = c.getInt(7),
                lastError = c.stringOrNull(8),
                mirroredAt = UtcText.parse(c.stringOrNull(9)),
                listedAt = UtcText.parse(c.stringOrNull(10)),
                updatedAt = UtcText.parse(c.stringOrNull(11)),
            )
        }.associateBy { it.localPath }
    }

    private suspend fun row(storedName: String): MirrorRecord? = rows()[storedName]

    fun local(storedName: String): File = File(filesDir, PathText.basename(storedName))

    private fun incoming(): File = File(filesDir.path + INCOMING_SUFFIX).also { it.mkdirs() }

    suspend fun counts(): MirrorCounts {
        val needed = neededFiles()
        val rows = rows()
        var mirrored = 0
        var toDownload = 0
        var notFound = 0
        for (name in needed.keys) {
            val isMirrored = rows[name]?.state == MirrorState.MIRRORED
            if (isMirrored) mirrored++
            if (local(name).isFile) continue
            if (isMirrored) toDownload++ else notFound++
        }
        return MirrorCounts(needed.size, mirrored, toDownload, notFound)
    }

    override suspend fun catchUp(deadline: Instant?, force: Boolean): MirrorCatchUp = catchUpLock.withLock {
        try {
            if (force) retryNow()
            runCatchUp(deadline, force)
        } finally {
            progressState.value = null
        }
    }

    private suspend fun retryNow() {
        val names = rows().values
            .filter { (it.state == MirrorState.FAILED || it.state == MirrorState.MISSING) && it.attempts > 0 && local(it.localPath).isFile }
            .map { it.localPath }
        if (names.isEmpty()) return
        io {
            sql.inTransaction {
                for (name in names) sql.exec("UPDATE file_mirrors SET attempts = 0 WHERE local_path = ?", arrayOf(name))
            }
        }
    }

    private fun pass(deadline: Instant?, force: Boolean = false) = MirrorPass(
        sql, remote, store, filesDir, clock, log,
        past = { stopRequested() || (deadline != null && clock().isAfter(deadline)) },
        force = force,
        onMoving = { done, total -> progressState.value = MirrorProgress(MirrorPhase.Moving, done, total) },
    )

    private suspend fun runCatchUp(deadline: Instant?, force: Boolean): MirrorCatchUp {
        val pass = pass(deadline, force)
        val errors = LinkedHashSet<String>()
        var uploaded = 0
        var uploadFailed = 0
        var todo: List<Pair<String, String>>? = null
        var done = 0
        val tried = HashSet<String>()
        fun result(stoppedBy: String? = null, remaining: Int = 0, stopped: Boolean = false) = MirrorCatchUp(
            uploaded = uploaded,
            failed = uploadFailed + pass.failed,
            remaining = remaining,
            stoppedBy = stoppedBy,
            movedToReview = pass.reviewed,
            moved = pass.foldersMoved + pass.filesMoved,
            errors = errors,
            deleted = pass.recycled,
            stopped = stopped,
        )
        fun placedLog() {
            if (pass.foldersMoved > 0 || pass.filesMoved > 0) {
                log.info("mirror.placed", mapOf("folders" to pass.foldersMoved, "files" to pass.filesMoved))
            }
            goneLog(pass)
        }
        suspend fun upload(needed: Map<String, String>) {
            val rows = rows()
            val pending = needed.filter { (name, _) -> name !in tried && rows[name]?.state != MirrorState.MIRRORED && local(name).isFile }
                .map { (name, want) -> name to (rows[name]?.remotePath?.takeIf { MirrorPaths.isMirrorPath(it) && !MirrorPaths.isReviewPath(it) } ?: want) }
            todo = pending
            done = 0
            for ((name, path) in pending) {
                if (stopRequested() || (deadline != null && clock().isAfter(deadline))) throw MirrorStop(null)
                tried.add(name)
                val step = MirrorProgress(MirrorPhase.Uploading, done, pending.size, MirrorPaths.leafName(path), 0, local(name).length())
                progressState.value = step
                try {
                    if (uploadOne(name, path) { sent -> progressState.value = step.copy(bytes = sent) }) uploaded++ else uploadFailed++
                } catch (e: OneDriveException) {
                    if (e.code in MirrorPlan.STOP_CODES) throw MirrorStop(e.code)
                    errors.add(e.code)
                    uploadFailed++
                }
                done++
            }
            if (uploaded > 0 || uploadFailed > 0) log.info("mirror.catch_up", mapOf("uploaded" to uploaded, "failed" to uploadFailed))
        }
        progressState.value = MirrorProgress(MirrorPhase.Folders)
        val layout = io { MirrorLayout.read(sql) }
        pass.load()
        try {
            pass.placeFolders(layout)
            val needed = neededFrom(layout, pass.placed())
            pass.placeFiles(needed, rows())
            upload(needed)
            progressState.value = MirrorProgress(MirrorPhase.Checking)
            try {
                pass.review(layout, needed, rows())
            } catch (e: CancellationException) {
                throw e
            } catch (e: MirrorStop) {
                throw e
            } catch (e: OneDriveException) {
                log.warn("mirror.review_failed", fields = mapOf("code" to e.code))
            } catch (e: Exception) {
                log.warn("mirror.review_failed", e)
            }
            if (pass.missingOnPhone > 0) upload(neededFrom(layout, pass.placed()))
            placedLog()
            synced()
            return result()
        } catch (stop: MirrorStop) {
            placedLog()
            val left = todo?.let { it.size - done } ?: pendingUploads()
            return result(stop.code, left, stopped = stop.code == null)
        } finally {
            withContext(NonCancellable) { pass.flush() }
        }
    }

    private suspend fun synced() {
        store.set(SettingKeys.MirrorLastSync.name, UtcText.format(clock()))
    }

    private suspend fun pendingUploads(): Int {
        val rows = rows()
        return neededFiles().keys.count { rows[it]?.state != MirrorState.MIRRORED && local(it).isFile }
    }

    suspend fun uploadOne(storedName: String, remotePath: String, onBytes: ((Long) -> Unit)? = null): Boolean {
        check(MirrorPaths.isMirrorPath(remotePath)) { "Not a mirror path" }
        val file = local(storedName)
        val hashes = try {
            io { hashFile(file) }
        } catch (e: IOException) {
            log.warn("mirror.upload_failed", e, mapOf("code" to OneDriveErrors.LOCAL_GONE))
            return false
        }
        val previous = row(storedName)
        val now = UtcText.format(clock())
        io {
            sql.exec(
                "INSERT OR REPLACE INTO file_mirrors (local_path, sha256, size_bytes, quick_xor_hash, state, remote_path, item_id, attempts, last_error, mirrored_at, listed_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?)",
                arrayOf<Any?>(
                    storedName, hashes.sha256, hashes.size, hashes.quickXor, MirrorState.UPLOADING, remotePath,
                    previous?.itemId, (previous?.attempts ?: 0) + 1,
                    previous?.mirroredAt?.let { UtcText.format(it) }, previous?.listedAt?.let { UtcText.format(it) }, now,
                ),
            )
        }
        val item: RemoteItem = try {
            remote.putFile(file, remotePath, onProgress = onBytes)
        } catch (e: OneDriveException) {
            log.warn("mirror.upload_failed", fields = mapOf("code" to e.code))
            fail(storedName, e.code)
            throw e
        } catch (e: LocalFileGone) {
            log.warn("mirror.upload_failed", e, mapOf("code" to OneDriveErrors.LOCAL_GONE))
            fail(storedName, OneDriveErrors.LOCAL_GONE)
            return false
        }
        val matches = MirrorPlan.confirms(item, hashes.size, hashes.quickXor)
        if (!matches && MirrorPlan.heldRewritten(item, item.id, remotePath)) {
            log.info("mirror.upload_rewritten", mapOf("size" to (item.size == hashes.size)))
        } else if (!matches) {
            log.warn("mirror.upload_mismatch", fields = mapOf("size" to (item.size == hashes.size)))
            fail(storedName, OneDriveErrors.MISMATCH)
            return false
        }
        val at = UtcText.format(clock())
        io {
            sql.exec(
                "UPDATE file_mirrors SET state = ?, item_id = ?, last_error = NULL, mirrored_at = ?, updated_at = ? WHERE local_path = ?",
                arrayOf(MirrorState.MIRRORED, item.id, at, at, storedName),
            )
        }
        return true
    }

    private suspend fun fail(storedName: String, code: String) = io {
        sql.exec(
            "UPDATE file_mirrors SET state = ?, last_error = ?, updated_at = ? WHERE local_path = ?",
            arrayOf(MirrorState.FAILED, code, UtcText.format(clock()), storedName),
        )
    }

    override suspend fun planForBackup(backupAt: Instant): Map<String, MirrorRef> {
        val needed = neededFiles()
        val rows = rows()
        val (candidates, hasLocal) = MirrorPlan.candidates(needed.keys, rows) { local(it).isFile }
        if (candidates.isEmpty()) return emptyMap()
        val items = remote.itemsById(candidates.mapNotNull { it.itemId })
        val found = LinkedHashMap<String, RemoteItem>()
        for ((k, v) in items) if (v != null) found[k] = v
        val plan = MirrorPlan.classify(candidates, hasLocal, found, backupAt) { row ->
            runCatching { local(row.localPath).length() == row.sizeBytes }.getOrDefault(false)
        }
        if (plan.otherAccount) {
            log.warn("mirror.other_account", fields = mapOf("files" to candidates.size))
            throw OneDriveException(OneDriveErrors.OTHER_ACCOUNT)
        }
        val now = UtcText.format(clock())
        val listedAt = MirrorPlan.listedStamp(backupAt)
        io {
            sql.inTransaction {
                for (name in plan.reupload) {
                    sql.exec(
                        "UPDATE file_mirrors SET state = ?, last_error = ?, updated_at = ? WHERE local_path = ?",
                        arrayOf(MirrorState.MISSING, MirrorPlan.MISSING_IN_ONEDRIVE, now, name),
                    )
                }
                for (name in plan.notThere) {
                    markRemoteMissingSync(name, (rows[name]?.attempts ?: 0) + 1, now)
                }
                for (name in plan.refound) {
                    sql.exec(
                        "UPDATE file_mirrors SET state = ?, attempts = 0, last_error = NULL, updated_at = ? WHERE local_path = ?",
                        arrayOf(MirrorState.MIRRORED, now, name),
                    )
                }
                stampListedSync(plan.plan.keys, listedAt, rows)
            }
        }
        if (plan.rewrittenHeld > 0) log.info("mirror.rewritten_held", mapOf("files" to plan.rewrittenHeld))
        if (plan.reupload.isNotEmpty() || plan.notThere.isNotEmpty()) {
            log.warn("mirror.missing_in_onedrive", fields = mapOf("files" to plan.reupload.size, "notOnPhone" to plan.notThere.size))
        }
        return plan.plan
    }

    private fun markRemoteMissingSync(name: String, attempts: Int, now: String) {
        sql.exec(
            "UPDATE file_mirrors SET state = ?, attempts = ?, last_error = ?, updated_at = ? WHERE local_path = ?",
            arrayOf<Any?>(MirrorState.REMOTE_MISSING, attempts, MirrorPlan.MISSING_IN_ONEDRIVE, now, name),
        )
    }

    private fun stampListedSync(names: Collection<String>, at: Instant, rows: Map<String, MirrorRecord>) {
        val text = UtcText.format(at)
        for (name in names) {
            if (!MirrorPlan.shouldStampListed(rows[name]?.listedAt, at)) continue
            sql.exec("UPDATE file_mirrors SET listed_at = ? WHERE local_path = ?", arrayOf(text, name))
        }
    }

    suspend fun refsForMissingLocal(): Map<String, MirrorRef> {
        val needed = neededFiles()
        val rows = rows()
        val out = MirrorPlan.refsForMissingLocal(needed.keys, rows) { local(it).isFile }
        if (out.isNotEmpty()) io { sql.inTransaction { stampListedSync(out.keys, MirrorPlan.manualListStamp(clock()), rows) } }
        return out
    }

    suspend fun reviewGone(deadline: Instant? = null): Int = catchUpLock.withLock {
        val pass = pass(deadline)
        try {
            val layout = io { MirrorLayout.read(sql) }
            pass.load()
            pass.review(layout, neededFrom(layout, pass.placed()), rows())
        } catch (_: MirrorStop) {
        } finally {
            withContext(NonCancellable) { pass.flush() }
        }
        goneLog(pass)
        pass.reviewed
    }

    private fun goneLog(pass: MirrorPass) {
        if (pass.reviewed > 0) log.info("mirror.moved_to_review", mapOf("items" to pass.reviewed))
        if (pass.recycled > 0) log.info("mirror.deleted_in_onedrive", mapOf("items" to pass.recycled))
    }

    suspend fun adoptAccount(account: String, previous: String?) = catchUpLock.withLock {
        val owner = store.get(SettingKeys.MirrorAccount.name) ?: previous
        if (owner != null && !owner.equals(account, ignoreCase = true)) startOver()
        store.set(SettingKeys.MirrorAccount.name, account)
        Unit
    }

    private suspend fun startOver() {
        val now = UtcText.format(clock())
        val names = rows().keys
        io {
            sql.inTransaction {
                for (name in names) {
                    val state = if (local(name).isFile) MirrorState.FAILED else MirrorState.REMOTE_MISSING
                    sql.exec(
                        "UPDATE file_mirrors SET item_id = NULL, state = ?, attempts = 0, last_error = ?, updated_at = ? WHERE local_path = ?",
                        arrayOf(state, MirrorPlan.MISSING_IN_ONEDRIVE, now, name),
                    )
                }
            }
        }
        store.set(SettingKeys.MirrorFolders.name, MirrorFolders.encode(emptyMap()))
        store.remove(SettingKeys.MirrorBinLeftovers.name)
        store.remove(SettingKeys.MirrorReviewSweptAt.name)
        store.remove(SettingKeys.MirrorLastSync.name)
        log.info("mirror.account_changed", mapOf("files" to names.size))
    }

    suspend fun pendingDownloads(): List<PendingDownload> {
        val needed = neededFiles()
        val rows = rows()
        return needed.keys.mapNotNull { name ->
            val row = rows[name] ?: return@mapNotNull null
            if (canFetch(row) && !local(name).isFile) PendingDownload(row) else null
        }
    }

    suspend fun pendingFor(fileId: String): PendingDownload? {
        val stored = io {
            sql.query("SELECT local_path FROM file_rows WHERE id = ?", arrayOf(fileId)) { it.stringOrNull(0) }.firstOrNull()
        }
        if (stored.isNullOrEmpty()) return null
        val name = PathText.basename(stored)
        if (local(name).isFile) return null
        val row = row(name) ?: return null
        return if (canFetch(row)) PendingDownload(row) else null
    }

    suspend fun download(d: PendingDownload, onProgress: ((Long) -> Unit)? = null): File {
        val lock = downloadLocks.getOrPut(d.storedName) { Mutex() }
        return lock.withLock { downloadLocked(d, onProgress) }
    }

    private suspend fun downloadLocked(d: PendingDownload, onProgress: ((Long) -> Unit)?): File {
        val target = local(d.storedName)
        if (target.isFile) return target
        val part = File(incoming(), "${d.storedName}.part")
        val flat = MirrorPaths.leafName(MirrorPaths.binnedPath(d.storedName))
        val found = remote.download(d.row.itemId, d.row.remotePath, d.row.sizeBytes, part, flatName = flat, onProgress = onProgress)
        if (found == null) {
            val current = row(d.storedName)
            io { markRemoteMissingSync(d.storedName, (current?.attempts ?: d.row.attempts) + 1, UtcText.format(clock())) }
            throw OneDriveException(OneDriveErrors.MIRROR_MISSING)
        }
        val got = io { hashFile(part) }
        if (got.size != d.row.sizeBytes || got.sha256 != d.row.sha256) {
            io { FileOps.deleteFileIfExists(part) }
            throw OneDriveException(OneDriveErrors.MIRROR_DAMAGED)
        }
        io { land(part, target) }
        val movedId = found.itemId?.takeIf { it != d.row.itemId }
        val movedPath = found.path?.takeIf { it != d.row.remotePath }
        if (movedId != null || movedPath != null) {
            io {
                sql.exec(
                    "UPDATE file_mirrors SET state = ?, item_id = COALESCE(?, item_id), remote_path = COALESCE(?, remote_path), attempts = 0, last_error = NULL, updated_at = ? WHERE local_path = ?",
                    arrayOf(MirrorState.MIRRORED, movedId, movedPath, UtcText.format(clock()), d.storedName),
                )
            }
        } else if (d.row.state != MirrorState.MIRRORED) {
            io {
                sql.exec(
                    "UPDATE file_mirrors SET state = ?, attempts = 0, last_error = NULL, updated_at = ? WHERE local_path = ?",
                    arrayOf(MirrorState.MIRRORED, UtcText.format(clock()), d.storedName),
                )
            }
        }
        return target
    }

    private fun land(part: File, target: File) {
        try {
            target.parentFile?.let { FileOps.ensureDir(it) }
            FileOps.move(part, target)
        } catch (e: IOException) {
            runCatching { FileOps.deleteFileIfExists(part) }
            val code = OneDriveErrors.codeOf(e, OneDriveErrors.PHONE_WRITE)
            log.warn("mirror.download_not_saved", e, mapOf("code" to code))
            throw OneDriveException(code)
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        const val INCOMING_SUFFIX = "-incoming"

        fun canFetch(row: MirrorRecord): Boolean =
            row.state in MirrorState.fetchable && (!row.itemId.isNullOrEmpty() || MirrorPaths.isMirrorPath(row.remotePath ?: ""))

        fun hashFile(file: File): FileHashes {
            val xor = QuickXorHash()
            val sha = MessageDigest.getInstance("SHA-256")
            var size = 0L
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    xor.add(buffer, 0, read)
                    sha.update(buffer, 0, read)
                    size += read
                }
            }
            return FileHashes(FileOps.hex(sha.digest()), xor.base64Digest(), size)
        }
    }
}
