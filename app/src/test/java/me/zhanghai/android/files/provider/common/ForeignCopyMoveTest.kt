/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class ForeignCopyMoveTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun fileSystem() {
            runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
        }
    }

    @Test
    fun partFileSitsNextToTheTarget() {
        val target = Paths.get("/storage/emulated/0/Download/clip.mp4")
        assertEquals(
            Paths.get("/storage/emulated/0/Download/.clip.mp4.ordo-part"),
            ForeignCopyMove.partFile(target)
        )
    }

    @Test
    fun uniquePartFileDoesNotReuseTheDeterministicName() {
        val target = Paths.get("/storage/emulated/0/Download/clip.mp4")
        val unique = ForeignCopyMove.uniquePartFile(target)
        assertEquals(target.parent, unique.parent)
        assertNotEquals(ForeignCopyMove.partFile(target), unique)
        val name = unique.fileName.toString()
        assertTrue(name.startsWith(".clip.mp4.ordo-part-") || name.startsWith(".ordo-part-"))
        assertTrue("the cleanup knows it", ForeignCopyMove.isPartFileName(name))
    }

    @Test
    fun partFileShortensNamesThatWouldExceedNameMax() {
        val name = "a".repeat(245)
        val part = ForeignCopyMove.partFile(Paths.get("/storage/emulated/0/Download/$name"))
        val fileName = part.fileName.toString()
        assertTrue(fileName.toByteArray(Charsets.UTF_8).size <= 255)
        assertTrue(fileName.startsWith(".ordo-part-"))
        assertTrue(ForeignCopyMove.isPartFileName(fileName))
    }

    @Test
    fun isPartFileNameMatchesHiddenPartFiles() {
        assertTrue(ForeignCopyMove.isPartFileName(".ordo-restore-1b2c.part"))
        assertFalse(ForeignCopyMove.isPartFileName(".ordo-restore-notes.txt"))
        assertTrue(ForeignCopyMove.isPartFileName(".clip.mp4.ordo-part"))
        assertTrue(ForeignCopyMove.isPartFileName(".ordo-part-deadbeef"))
        assertTrue(ForeignCopyMove.isPartFileName(".clip.mp4.ordo-part-1b2c3d4e"))
        assertFalse(ForeignCopyMove.isPartFileName(".clip.mp4.ordo-part-of my film"))
        assertFalse(ForeignCopyMove.isPartFileName("clip.mp4.ordo-part-1b2c3d4e"))
        assertFalse(ForeignCopyMove.isPartFileName("clip.mp4"))
        assertFalse(ForeignCopyMove.isPartFileName("notes.ordo-part"))
    }

    @Test
    fun backupFileSitsNextToTheTarget() {
        val target = Paths.get("/storage/emulated/0/Download/clip.mp4")
        assertEquals(
            Paths.get("/storage/emulated/0/Download/.clip.mp4.ordo-bak"),
            ForeignCopyMove.backupFile(target)
        )
        val unique = ForeignCopyMove.uniqueBackupFile(target)
        assertNotEquals(ForeignCopyMove.backupFile(target), unique)
        assertTrue(unique.fileName.toString().startsWith(".clip.mp4.ordo-bak-"))
    }

    @Test
    fun uniquePartFilesDoNotReuseANameAnotherCopyWouldDelete() {
        val target = Paths.get("/nas/share/clip.mp4")
        val names = (1..32).map { ForeignCopyMove.uniquePartFile(target).toString() }.toSet()
        assertEquals(32, names.size)
        assertFalse(names.contains(ForeignCopyMove.partFile(target).toString()))
        val other = ForeignCopyMove.partFile(Paths.get("/nas/share/other.mp4")).toString()
        assertFalse(names.contains(other))
        assertNotEquals(ForeignCopyMove.partFile(target).toString(), other)
    }
}
