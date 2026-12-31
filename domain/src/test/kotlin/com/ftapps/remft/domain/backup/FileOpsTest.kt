package com.ftapps.remft.domain.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileOpsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun file(name: String, text: String): File =
        File(temp.root, name).apply { parentFile.mkdirs(); writeText(text) }

    private fun names(): List<String> = temp.root.list().orEmpty().sorted()

    private fun expectIoFailure(block: () -> Unit) {
        try {
            block()
        } catch (_: IOException) {
            return
        }
        fail("expected an IOException")
    }

    @Test
    fun renamingOverAFileLeavesOnlyTheNewContent() {
        val from = file("journal.tmp", "new")
        val to = file("journal", "old")
        FileOps.rename(from, to)
        assertEquals("new", to.readText())
        assertEquals(listOf("journal"), names())
    }

    @Test
    fun aRenameThatFailsKeepsBothSides() {
        val to = file("journal", "old")
        expectIoFailure { FileOps.rename(File(temp.root, "journal.tmp"), to) }
        assertEquals("old", to.readText())

        val from = file("journal.tmp", "new")
        val folder = File(temp.root, "folder")
        file("folder/inside.txt", "kept")
        expectIoFailure { FileOps.rename(from, folder) }
        assertEquals("new", from.readText())
        assertEquals("kept", File(folder, "inside.txt").readText())
        assertEquals(listOf("folder", "journal", "journal.tmp"), names())
    }

    @Test
    fun aFileMovesOverAnotherAndIntoANewName() {
        val to = file("b.bin", "old")
        FileOps.move(file("a.bin", "new"), to)
        assertEquals("new", to.readText())
        FileOps.move(to, File(temp.root, "c.bin"))
        assertEquals("new", File(temp.root, "c.bin").readText())
        assertEquals(listOf("c.bin"), names())
    }

    @Test
    fun aFolderMovesWithEverythingInIt() {
        file("in/one.txt", "1")
        file("in/deep/two.txt", "2")
        FileOps.move(File(temp.root, "in"), File(temp.root, "out"))
        assertEquals("1", File(temp.root, "out/one.txt").readText())
        assertEquals("2", File(temp.root, "out/deep/two.txt").readText())
        assertEquals(listOf("out"), names())
    }

    @Test
    fun aFolderMovesIntoOneThatAlreadyHoldsFiles() {
        file("in/one.txt", "new")
        file("out/one.txt", "old")
        file("out/other.txt", "kept")
        FileOps.move(File(temp.root, "in"), File(temp.root, "out"))
        assertEquals("new", File(temp.root, "out/one.txt").readText())
        assertEquals("kept", File(temp.root, "out/other.txt").readText())
        assertEquals(listOf("one.txt", "other.txt"), File(temp.root, "out").list().orEmpty().sorted())
        assertEquals(listOf("out"), names())
    }

    @Test
    fun movingWhatIsNotThereFailsAndKeepsTheTarget() {
        val to = file("b.bin", "old")
        expectIoFailure { FileOps.move(File(temp.root, "a.bin"), to) }
        assertEquals("old", to.readText())
        expectIoFailure { FileOps.move(File(temp.root, "gone"), File(temp.root, "new")) }
        assertEquals(listOf("b.bin"), names())
    }

    @Test
    fun aFolderIsMadeOnceAndNeverOverAFile() {
        val deep = File(temp.root, "x/y/z")
        FileOps.ensureDir(deep)
        FileOps.ensureDir(deep)
        assertTrue(deep.isDirectory)
        val plain = file("plain", "text")
        expectIoFailure { FileOps.ensureDir(plain) }
        assertEquals("text", plain.readText())
    }

    @Test
    fun aFullPhoneIsToldFromOtherFailures() {
        val full = IOException("write failed: ENOSPC (No space left on device)")
        assertTrue(FileOps.outOfSpace(full))
        assertTrue(FileOps.outOfSpace(IllegalStateException("could not build", full)))
        assertTrue(FileOps.outOfSpace(RuntimeException("database or disk is full (code 13 SQLITE_FULL)")))
        assertFalse(FileOps.outOfSpace(IOException("unexpected end of stream")))
        assertFalse(FileOps.outOfSpace(IOException()))
    }

    @Test
    fun deletingReportsOnlyWhatIsStillThere() {
        val plain = file("plain", "text")
        FileOps.deleteFile(plain)
        assertFalse(plain.exists())
        FileOps.deleteFile(plain)
        file("folder/inside.txt", "kept")
        expectIoFailure { FileOps.deleteFile(File(temp.root, "folder")) }
        assertArrayEquals("kept".toByteArray(), File(temp.root, "folder/inside.txt").readBytes())
        FileOps.deleteTree(File(temp.root, "folder"))
        assertTrue(names().isEmpty())
    }
}
