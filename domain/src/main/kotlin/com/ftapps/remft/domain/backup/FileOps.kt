package com.ftapps.remft.domain.backup

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

object FileOps {
    private const val BUFFER = 64 * 1024
    private const val PART_SUFFIX = ".part"
    private const val PARKED_SUFFIX = ".replaced"
    private const val CAUSE_DEPTH = 8
    private val noSpaceTexts = listOf("ENOSPC", "EDQUOT", "No space left", "not enough space", "SQLITE_FULL", "disk is full")
    private val renameReplaces = File.separatorChar == '/'

    fun outOfSpace(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(CAUSE_DEPTH).any { e ->
            val text = e.message.orEmpty()
            noSpaceTexts.any { text.contains(it, ignoreCase = true) }
        }

    fun partOf(file: File): File = File(file.path + PART_SUFFIX)

    fun sha256Hex(file: File): String = file.inputStream().use { sha256Hex(it) }

    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return hex(digest.digest())
    }

    fun sha256Hex(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun crc32(file: File): Long {
        val crc = CRC32()
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                crc.update(buffer, 0, read)
            }
        }
        return crc.value
    }

    fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            out.append("0123456789abcdef"[v shr 4]).append("0123456789abcdef"[v and 0xf])
        }
        return out.toString()
    }

    fun copyToFile(input: InputStream, out: File) {
        FileOutputStream(out).use { sink -> input.copyTo(sink, BUFFER) }
    }

    fun rename(from: File, to: File) {
        if (from.renameTo(to)) return
        val replaced = !renameReplaces && from.isFile && to.isFile && replaceKeepingEither(from, to)
        if (!replaced) throw IOException("Cannot rename ${from.path} to ${to.path}")
    }

    private fun replaceKeepingEither(from: File, to: File): Boolean {
        val parked = File(to.path + PARKED_SUFFIX)
        deleteFileIfExists(parked)
        if (!to.renameTo(parked)) return false
        if (!from.renameTo(to)) {
            parked.renameTo(to)
            return false
        }
        parked.delete()
        return true
    }

    fun move(from: File, to: File) {
        if (!from.exists()) throw FileNotFoundException(from.path)
        try {
            rename(from, to)
            return
        } catch (_: IOException) {
        }
        if (from.isFile) {
            copyWhole(from, to)
            deleteFile(from)
            return
        }
        from.walkTopDown().filter { it.isFile }.forEach { entity ->
            val target = File(to, entity.relativeTo(from).path)
            target.parentFile?.let { ensureDir(it) }
            copyWhole(entity, target)
        }
        ensureDir(to)
        deleteTree(from)
    }

    private fun copyWhole(from: File, to: File) {
        val part = partOf(to)
        try {
            from.inputStream().use { input ->
                FileOutputStream(part).use { out ->
                    input.copyTo(out, BUFFER)
                    out.flush()
                    out.fd.sync()
                }
            }
            rename(part, to)
        } catch (e: IOException) {
            part.delete()
            throw e
        }
    }

    fun fileExists(file: File): Boolean = file.isFile

    fun dirExists(dir: File): Boolean = dir.isDirectory

    fun deleteFileIfExists(file: File) {
        if (file.isFile) deleteFile(file)
    }

    fun deleteDirIfExists(dir: File) {
        if (dir.isDirectory) deleteTree(dir)
    }

    fun deleteFile(file: File) {
        if (!file.delete() && file.exists()) throw IOException("Cannot delete ${file.path}")
    }

    fun deleteTree(entity: File) {
        if (!entity.exists()) return
        if (!entity.deleteRecursively() && entity.exists()) throw IOException("Cannot delete ${entity.path}")
    }

    fun writeDurably(file: File, text: String) {
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
    }

    fun ensureDir(dir: File) {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Cannot create ${dir.path}")
    }
}
