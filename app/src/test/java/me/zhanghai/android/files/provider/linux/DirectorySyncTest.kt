/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java.io.IOException
import java8.nio.file.FileSystemException
import me.zhanghai.android.files.testing.DiskSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 28, 36])
class DirectorySyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun anExistingDirectoryCanBeOpenedAndSynced() {
        val file = folder.newFile("published.txt").apply { writeText("content") }
        LinuxCopyMove.syncDirectoryOf(file.path, requireSync = true)
        assertEquals("content", file.readText())
    }

    @Test
    fun aMissingDirectoryReportsAFileSystemError() {
        val path = File(folder.root, "missing/published.txt").path

        for (requireSync in listOf(false, true)) {
            val error = assertThrows(FileSystemException::class.java) {
                LinuxCopyMove.syncDirectoryOf(path, requireSync)
            }

            assertEquals(path, error.file)
            assertEquals(OsConstants.ENOENT, (error.cause as ErrnoException).errno)
        }
    }

    @Test
    fun aHostDirectorySyncFailureIsReported() {
        val path = File(folder.root, "published.txt").path
        DiskSteps.watch({ call ->
            if (call.method.endsWith(".force")) call.fail(IOException("I/O error"))
        }) {
            val error = assertThrows(FileSystemException::class.java) {
                LinuxCopyMove.syncDirectoryOf(path, requireSync = true)
            }

            assertEquals(path, error.file)
            assertEquals(OsConstants.EIO, (error.cause as ErrnoException).errno)
        }
    }

    @Test
    fun anOpenFailureIsStillReported() {
        val path = File(folder.root, "published.txt").path
        mockkStatic(Os::class)
        try {
            every { Os.open(folder.root.path, any(), any()) } throws ErrnoException("open", OsConstants.EIO)
            val error = assertThrows(FileSystemException::class.java) { LinuxCopyMove.syncDirectoryOf(path) }
            assertEquals(OsConstants.EIO, (error.cause as ErrnoException).errno)
        } finally {
            unmockkStatic(Os::class)
        }
    }

    @Test
    fun aSyncFailureIsReportedAndTheDirectoryIsClosed() {
        val path = File(folder.root, "published.txt").path
        mockkStatic(Os::class)
        try {
            every { Os.fsync(any()) } throws ErrnoException("fsync", OsConstants.EIO)
            val error = assertThrows(FileSystemException::class.java) { LinuxCopyMove.syncDirectoryOf(path) }
            assertEquals(OsConstants.EIO, (error.cause as ErrnoException).errno)
            verify(exactly = 1) { Os.close(any()) }
        } finally {
            unmockkStatic(Os::class)
        }
    }
}
