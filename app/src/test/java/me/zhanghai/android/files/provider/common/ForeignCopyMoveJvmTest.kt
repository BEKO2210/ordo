/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.io.InterruptedIOException
import java.util.Random
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.StandardCopyOption
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ForeignCopyMoveJvmTest {
    @get:Rule val folder = TemporaryFolder()

    // The journal lives in app storage, which a plain JVM test does not have.
    @Before
    fun noJournal() {
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns null
        every { replaceJournal } returns null
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private val sourceFileSystem = JvmTestFileSystems.newFileSystem()
    private val targetFileSystem = JvmTestFileSystems.newFileSystem()
    private fun source(file: java.io.File) = sourceFileSystem.getPath(file.absolutePath)
    private fun target(file: java.io.File) = targetFileSystem.getPath(file.absolutePath)

    @Test fun copiesEmptyAndMultiMegabyteFilesWithProgressAndNoPartFiles() {
        for (size in listOf(0, 3 * 1024 * 1024 + 17)) {
            val bytes = ByteArray(size).also { Random(42).nextBytes(it) }
            val sourceFile = folder.root.resolve("source-$size.bin").apply { writeBytes(bytes) }
            val targetFile = folder.root.resolve("target-$size.bin")
            val progress = mutableListOf<Long>()
            source(sourceFile).copyTo(target(targetFile), ProgressCopyOption(0) { progress += it })
            assertArrayEquals(bytes, targetFile.readBytes())
            assertEquals(size.toLong(), progress.sum())
            assertTrue(folder.root.listFiles()!!.none { ForeignCopyMove.isPartFileName(it.name) })
        }
    }

    @Test fun aFileMovedOverItselfByAnotherWayIsKept() {
        val file = folder.newFile("only.txt").apply { writeText("the only copy") }

        assertThrows(java.io.IOException::class.java) {
            source(file).moveTo(target(file), StandardCopyOption.REPLACE_EXISTING)
        }

        assertEquals("the only copy", file.readText())
        assertEquals(listOf("only.txt"), folder.root.list()!!.toList())
    }

    @Test fun aCollidingProbeDoesNotHideThatAMoveIsOntoItself() {
        val file = folder.newFile("only.txt").apply { writeText("the only copy") }
        var collisions = 0
        targetFileSystem.testProvider.beforeCreate = {
            if (collisions++ == 0) throw java.nio.file.FileAlreadyExistsException("taken")
        }

        val error = assertThrows(FileSystemException::class.java) {
            source(file).moveTo(target(file), StandardCopyOption.REPLACE_EXISTING)
        }

        assertFalse(error is NoSuchFileException)
        assertEquals("Source and target are the same file", error.reason)
        assertEquals("the only copy", file.readText())
        assertEquals(listOf("only.txt"), folder.root.list()!!.toList())
    }

    @Test fun movingWithoutReplaceDoesNotCreateAProbe() {
        val file = folder.newFile("only.txt").apply { writeText("the only copy") }
        var created = false
        targetFileSystem.testProvider.beforeCreate = { created = true }

        assertThrows(FileAlreadyExistsException::class.java) {
            source(file).moveTo(target(file))
        }

        assertFalse(created)
        assertEquals("the only copy", file.readText())
        assertEquals(listOf("only.txt"), folder.root.list()!!.toList())
    }

    @Test fun existingTargetIsRejectedWithoutChangingEitherFile() {
        val sourceFile = folder.newFile("source.txt").apply { writeText("source") }
        val targetFile = folder.newFile("target.txt").apply { writeText("target") }
        assertThrows(FileAlreadyExistsException::class.java) {
            source(sourceFile).copyTo(target(targetFile))
        }
        assertEquals("source", sourceFile.readText())
        assertEquals("target", targetFile.readText())
    }

    @Test fun copiesDirectoryAndSymbolicLinkWithoutFollowingLink() {
        val sourceDirectory = folder.newFolder("source-dir")
        val targetDirectory = folder.root.resolve("target-dir")
        source(sourceDirectory).copyTo(target(targetDirectory))
        assertTrue(targetDirectory.isDirectory)
        val targetFile = folder.newFile("link-target.txt")
        val linkFile = folder.root.resolve("source-link")
        java.nio.file.Files.createSymbolicLink(linkFile.toPath(), java.nio.file.Paths.get(targetFile.name))
        val copiedLink = folder.root.resolve("copied-link")
        source(linkFile).copyTo(target(copiedLink), LinkOption.NOFOLLOW_LINKS)
        assertTrue(java.nio.file.Files.isSymbolicLink(copiedLink.toPath()))
        assertEquals(targetFile.name, java.nio.file.Files.readSymbolicLink(copiedLink.toPath()).toString())
    }

    @Test fun copyingASymlinkDoesNotChangeTheLinkTargetsTimes() {
        val targetFile = folder.newFile("photo.jpg").apply {
            writeText("picture")
            setLastModified(1_500_000_000_000L)
        }
        val before = targetFile.lastModified()
        val linkFile = folder.root.resolve("alias")
        java.nio.file.Files.createSymbolicLink(linkFile.toPath(), java.nio.file.Paths.get(targetFile.name))
        val copiedLink = folder.root.resolve("copied-alias")
        source(linkFile).copyTo(target(copiedLink), LinkOption.NOFOLLOW_LINKS, StandardCopyOption.COPY_ATTRIBUTES)
        assertEquals(before, targetFile.lastModified())
        assertTrue(java.nio.file.Files.isSymbolicLink(copiedLink.toPath()))
    }

    @Test fun moveCopiesThenDeletesSource() {
        val sourceFile = folder.newFile("move-source.txt").apply { writeText("move") }
        val targetFile = folder.root.resolve("move-target.txt")
        source(sourceFile).moveTo(target(targetFile))
        assertFalse(sourceFile.exists())
        assertEquals("move", targetFile.readText())
    }

    @Test fun copyAttributesPreservesLastModifiedTime() {
        val sourceFile = folder.newFile("attribute-source.txt").apply {
            writeText("attributes")
            setLastModified(1_600_000_000_000L)
        }
        val targetFile = folder.root.resolve("attribute-target.txt")
        source(sourceFile).copyTo(target(targetFile), StandardCopyOption.COPY_ATTRIBUTES)
        assertEquals(sourceFile.lastModified(), targetFile.lastModified())
    }

    @Test fun missingTargetParentFailsWithoutLeavingPartFile() {
        val sourceFile = folder.newFile("orphan-source.txt").apply { writeText("data") }
        val targetFile = folder.root.resolve("missing/target.txt")
        assertThrows(NoSuchFileException::class.java) { source(sourceFile).copyTo(target(targetFile)) }
        assertTrue(folder.root.walk().none { ForeignCopyMove.isPartFileName(it.name) })
    }

    @Test fun interruptedCopyDeletesIncompleteTargetAndClearsInterrupt() {
        val sourceFile = folder.newFile("interrupt-source.bin").apply { writeBytes(ByteArray(20_000)) }
        val targetFile = folder.root.resolve("interrupt-target.bin")
        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedIOException::class.java) { source(sourceFile).copyTo(target(targetFile)) }
            assertFalse(targetFile.exists())
            assertFalse(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }
}
