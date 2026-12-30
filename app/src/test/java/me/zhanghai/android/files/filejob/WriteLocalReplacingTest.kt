/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text editor's save of a local file: through a temporary file, but never at the cost of a link or a name. */
class WriteLocalReplacingTest : FileJobTestBase() {
    private fun save(file: File, text: String) =
        writeLocalReplacing(file.path(), text.toByteArray()) { path: Path -> path.newOutputStream().use { it.write(text.toByteArray()) } }

    @Test
    fun localAndForeignSavesRecheckTheNameAfterWritingWithoutTheLock() {
        for (local in listOf(true, false)) {
            val target = file("note-$local.txt", "old")
            val write: (Path) -> Unit = { part ->
                assertTrue(!LinuxCopyMove.nameLock.isHeldByCurrentThread)
                part.newOutputStream().use { it.write("new".toByteArray()) }
                target.writeText("a later version")
            }
            assertThrows(FileInUseException::class.java) {
                if (local) writeLocalReplacing(target.path(), "new".toByteArray(), writeTo = write)
                else writeForeignReplacing(target.path(), "new".toByteArray(), writeTo = write)
            }
            assertEquals("a later version", target.readText())
            assertEquals(listOf(target.name), target.parentFile!!.list()!!.filter { it.contains(target.name) })
        }
    }

    private fun leftovers(dir: File) = dir.list()!!.filter { it.startsWith(".ordo-") }

    @Test(timeout = 60_000)
    fun replacesTheFileAndLeavesNoTemporaryFile() {
        val target = file("a.txt", "old")
        save(target, "new")
        assertEquals("new", target.readText())
        assertEquals(emptyList<String>(), leftovers(folder.root))
    }

    @Test(timeout = 60_000)
    fun aLinkStaysALinkAndItsTargetGetsTheText() {
        val real = file("real/b.txt", "old")
        val link = File(folder.root, "a.txt")
        Files.createSymbolicLink(link.toPath(), File("real/b.txt").toPath())

        save(link, "new")

        assertTrue(Files.isSymbolicLink(link.toPath()))
        assertEquals("new", real.readText())
        assertEquals(emptyList<String>(), leftovers(folder.root) + leftovers(real.parentFile!!))
    }

    @Test(timeout = 60_000)
    fun aNameNearTheLimitStillSaves() {
        val target = file("n".repeat(250) + ".txt", "old")
        save(target, "new")
        assertEquals("new", target.readText())
    }

    @Test(timeout = 60_000)
    fun aWritableFileInAReadOnlyFolderIsWrittenInPlace() {
        val dir = dir("locked")
        val target = file("a.txt", "old", dir)
        dir.setWritable(false)
        assumeLocked(runCatching { File(dir, "probe").createNewFile() }.getOrDefault(false))

        save(target, "new")

        assertEquals("new", target.readText())
    }

    @Test(timeout = 60_000)
    fun aFailedWriteInPlacePutsTheOriginalBack() {
        val dir = dir("locked")
        val target = file("a.txt", "original content", dir)
        dir.setWritable(false)
        assumeLocked(runCatching { File(dir, "probe").createNewFile() }.getOrDefault(false))

        assertThrows(IOException::class.java) {
            writeLocalReplacing(target.path(), "new".toByteArray()) { path ->
                path.newOutputStream().use {
                    it.write("ne".toByteArray())
                    throw IOException("No space left on device")
                }
            }
        }

        assertEquals("original content", target.readText())
    }

    @Test(timeout = 60_000)
    fun aHugeFileIsNotWrittenInPlace() {
        val dir = dir("locked")
        val target = file("a.txt", "", dir)
        java.io.RandomAccessFile(target, "rw").use { it.setLength(17L * 1024 * 1024) }
        dir.setWritable(false)
        assumeLocked(runCatching { File(dir, "probe").createNewFile() }.getOrDefault(false))

        assertThrows(IOException::class.java) { save(target, "new") }

        assertEquals(17L * 1024 * 1024, target.length())
    }

    @Test
    fun theTemporaryFileIsSyncedBeforeItReplacesTheFile() {
        val dir = dir("saved")
        val target = file("a.txt", "old", dir)
        for (state in DiskSteps(listOf(dir), powerCut = true).record { save(target, "new") }) {
            state.putBack()
            assertTrue("power cut before ${state.before}", target.readText() in listOf("old", "new"))
        }
        assertEquals("new", target.readText())
    }
}
