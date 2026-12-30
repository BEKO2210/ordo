/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp

import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.Path
import java8.nio.file.LinkOption
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.ftp.client.Client
import org.apache.commons.net.ftp.FTPFile
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** Replace on FTP keeps the old file until the new one is complete. */
class FtpCopyMoveTest {
    private val source = mockk<FtpPath>(relaxed = true)
    private val target = mockk<FtpPath>(relaxed = true)
    private val part = mockk<FtpPath>(relaxed = true)
    private val replace = CopyOptions(true, false, false, true, 0, null)

    private fun file() = FTPFile().apply { type = FTPFile.FILE_TYPE; size = 3 }

    @Before
    fun setUp() {
        mockkObject(Client, ForeignCopyMove)
        // What a copy writes first; it gets the name of the target once it is complete.
        every { ForeignCopyMove.createThroughPart(target, any()) } answers {
            secondArg<(Path) -> Unit>()(part)
            every { Client.listFileOrNull(target, true) } returns file()
        }
        every { Client.listFile(source, any()) } returns file()
        every { Client.listFileOrNull(target, any()) } returns file()
        every { Client.listFileOrNull(part, any()) } returns null
        every { Client.delete(any(), any()) } just runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test(timeout = 10_000)
    fun copyWritesAPartFileAndNeverDeletesTheTargetFirst() {
        val copy = slot<(java8.nio.file.Path, CopyOptions) -> Unit>()
        every { ForeignCopyMove.copyReplacing(target, replace, capture(copy)) } just runs
        FtpCopyMove.copy(source, target, replace)
        verify(exactly = 0) { Client.delete(target, any()) }

        // The part file's upload fails on close: it is removed, and the error is reported.
        every { Client.retrieveFile(source) } returns ByteArrayInputStream(byteArrayOf(1, 2, 3))
        every { Client.storeFile(part) } returns object : OutputStream() {
            override fun write(b: Int) {}
            override fun close() = throw IOException("452 Insufficient storage")
        }
        assertThrows(IOException::class.java) {
            copy.captured(part, CopyOptions(false, false, false, true, 0, null))
        }
        verify { Client.delete(part, false) }
        verify(exactly = 0) { Client.delete(target, any()) }
    }

    /** The server finds the same file under both names. */
    @Test(timeout = 10_000)
    fun aNameThatOnlyChangesInCaseIsNotTakenForASecondFile() {
        every { ForeignCopyMove.renameInOtherCase(source, target) } returns true
        FtpCopyMove.move(source, target, CopyOptions(false, false, true, true, 0, null))
        verify { ForeignCopyMove.renameInOtherCase(source, target) }
    }

    @Test(timeout = 10_000)
    fun moveRenamesTheTargetAsideInsteadOfDeletingIt() {
        every { ForeignCopyMove.moveReplacing(source, target, 3, replace) } just runs
        FtpCopyMove.move(source, target, replace)
        verify { ForeignCopyMove.moveReplacing(source, target, 3, replace) }
        verify(exactly = 0) { Client.delete(target, any()) }
        verify(exactly = 0) { Client.renameFile(any(), any()) }
    }

    /** The server may have deleted the source although its answer never came. */
    @Test(timeout = 10_000)
    fun moveKeepsTheCopyWhenTheSourceMayBeGone() {
        every { Client.listFileOrNull(target, any()) } returns null
        every { Client.renameFile(source, target) } throws IOException("553 Cross-device link")
        every { Client.retrieveFile(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        every { Client.storeFile(part) } answers { ByteArrayOutputStream() }
        every { Client.delete(source, any()) } throws IOException("Connection lost")
        every {
            source.fileSystem.provider().readAttributes(source, any<Class<BasicFileAttributes>>(), any())
        } throws IOException("Connection lost")
        assertThrows(IOException::class.java) { FtpCopyMove.move(source, target, replace) }
        verify { Client.delete(source, any()) }
        verify(exactly = 0) { Client.delete(target, any()) }
        verify(exactly = 0) { target.fileSystem }
    }

    /** The data ends early, and the server still says all is well. */
    @Test(timeout = 10_000)
    fun moveKeepsTheSourceWhenTheCopyIsShort() {
        every { Client.listFileOrNull(target, any()) } returns null
        every { Client.renameFile(source, target) } throws IOException("553 Cross-device link")
        every { Client.retrieveFile(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2)) }
        every { Client.storeFile(part) } answers { ByteArrayOutputStream() }
        assertThrows(IOException::class.java) { FtpCopyMove.move(source, target, replace) }
        verify(exactly = 0) { Client.delete(source, any()) }
        verify { Client.delete(part, false) }
    }

    @Test(timeout = 10_000)
    fun lateSourceSizeUsesTheStreamCountForRollback() {
        val metadata = file().apply { size = 0 }
        every { Client.listFile(source, any()) } returns metadata
        every { Client.listFileOrNull(target, any()) } returns null
        every { Client.renameFile(source, target) } throws IOException("553 Cross-device link")
        every { Client.retrieveFile(source) } returns "abc".byteInputStream()
        every { Client.storeFile(part) } returns object : ByteArrayOutputStream() {
            override fun close() { metadata.size = 3 }
        }
        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } returns
            "abc".byteInputStream()
        every { target.fileSystem.provider().newInputStream(target) } returns "abc".byteInputStream()

        FtpCopyMove.move(source, target, replace)

        verify(exactly = 1) { Client.delete(source, false) }
        verify(exactly = 1) { target.fileSystem.provider().newInputStream(target) }
    }

    @Test(timeout = 10_000)
    fun moveReadsFreshServerMetadataAndKeepsAChangedSource() {
        val metadata = file()
        var copied = false
        every { Client.listFile(source, any()) } answers {
            if (copied) org.junit.Assert.assertTrue(FreshFileAttributes.required)
            metadata
        }
        every { Client.listFileOrNull(target, any()) } returns null
        every { Client.renameFile(source, target) } throws IOException("553 Cross-device link")
        every { Client.retrieveFile(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        every { Client.storeFile(part) } answers {
            object : ByteArrayOutputStream() {
                override fun close() {
                    copied = true
                    metadata.size = 4
                }
            }
        }

        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } answers {
            byteArrayOf(1, 2, 3, 4).inputStream()
        }
        assertThrows(FileInUseException::class.java) { FtpCopyMove.move(source, target, replace) }

        verify(exactly = 0) { Client.delete(source, any()) }
        verify(exactly = 0) { Client.delete(target, any()) }
        // The path is all the server knows: this may be another file, and the copy the last one of the first.
        verify(exactly = 0) { target.fileSystem.provider().delete(target) }
    }

    @Test(timeout = 10_000)
    fun anUnavailableSourceCheckAfterCopyNeverDeletesEitherFile() {
        every { Client.listFileOrNull(target, any()) } returns null
        every { Client.renameFile(source, target) } throws IOException("553 Cross-device link")
        every { Client.retrieveFile(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        every { Client.storeFile(part) } answers {
            object : ByteArrayOutputStream() {
                override fun close() {
                    every { Client.listFile(source, any()) } throws IOException("Connection lost")
                }
            }
        }

        assertThrows(IOException::class.java) { FtpCopyMove.move(source, target, replace) }

        verify(exactly = 0) { Client.delete(source, any()) }
        verify(exactly = 0) { Client.delete(target, any()) }
    }

    @Test(timeout = 10_000)
    fun aSymbolicLinkSourceLeavesTheTargetAlone() {
        every { Client.listFile(source, any()) } returns
            FTPFile().apply { type = FTPFile.SYMBOLIC_LINK_TYPE }
        val copy = slot<(java8.nio.file.Path, CopyOptions) -> Unit>()
        every { ForeignCopyMove.copyReplacing(target, replace, capture(copy)) } just runs
        FtpCopyMove.copy(source, target, replace)
        assertThrows(UnsupportedOperationException::class.java) {
            copy.captured(part, CopyOptions(false, false, false, true, 0, null))
        }
        verify(exactly = 0) { Client.delete(any(), any()) }
    }
}
