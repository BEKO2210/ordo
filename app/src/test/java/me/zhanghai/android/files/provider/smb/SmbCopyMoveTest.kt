/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.smb

import com.hierynomus.msdtyp.FileTime
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.IOException
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.Path
import java8.nio.file.LinkOption
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.smb.client.Authority
import me.zhanghai.android.files.provider.smb.client.Client
import me.zhanghai.android.files.provider.smb.client.ClientException
import me.zhanghai.android.files.provider.smb.client.FileInformation
import me.zhanghai.android.files.provider.smb.client.SymbolicLinkReparseData
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class SmbCopyMoveTest {
    private val source = mockk<SmbPath>(relaxed = true)
    private val target = mockk<SmbPath>(relaxed = true)
    private val part = mockk<SmbPath>(relaxed = true)
    private val replace = CopyOptions(true, false, false, true, 0, null)

    private fun information(attributes: FileAttributes, id: Long) =
        FileInformation(FileTime(0), FileTime(0), FileTime(0), FileTime(0), 3, attributes.value, id)

    private fun error(status: NtStatus) =
        ClientException(SMBApiException(status.value, SMB2MessageCommandCode.SMB2_CREATE, null))

    @Before
    fun setUp() {
        mockkObject(Client, ForeignCopyMove)
        // What a copy writes first; it gets the name of the target once it is complete.
        every { ForeignCopyMove.createThroughPart(target, any()) } answers {
            secondArg<(Path) -> Unit>()(part)
            every { Client.getPathInformation(target, true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 2)
        }
        every { Client.delete(any()) } just runs
        every { Client.setFileInformation(any(), any(), any()) } just runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /** Both names lie on one share of one server, as the file IDs of two names are only compared there. */
    private fun sameShare(sourceName: String, targetName: String) {
        val authority = mockk<Authority>()
        val sharePath = Client.Path.SharePath("share", "")
        for ((path, name) in listOf(source to sourceName, target to targetName)) {
            every { path.authority } returns authority
            every { path.sharePath } returns sharePath
            every { path.toString() } returns name
        }
    }

    /** The server finds "Photo.JPG" under "photo.jpg" as well and names the same file: the rename is still to do. */
    @Test(timeout = 10_000)
    fun aRenameThatOnlyChangesTheCaseIsDone() {
        sameShare("smb://server/share/Photo.JPG", "smb://server/share/photo.jpg")
        every { Client.getPathInformation(any(), true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 7)
        every { Client.rename(source, target, true) } just runs
        SmbCopyMove.move(source, target, replace)
        verify(exactly = 1) { Client.rename(source, target, true) }
        verify(exactly = 0) { Client.delete(any()) }
    }

    /** A file that took the name since it was looked at must not be replaced: the server refuses. */
    @Test(timeout = 10_000)
    fun aRenameToAFreeNameNeverReplaces() {
        every { Client.getPathInformation(source, true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(any(), any(), any()) } just runs
        SmbCopyMove.move(source, target, replace)
        verify(exactly = 1) { Client.rename(source, target, false) }
    }

    /** Two names of one file that differ in more than the case (a linked folder): nothing is renamed or deleted. */
    @Test(timeout = 10_000)
    fun aMoveOntoTheSameFileUnderAnotherPathChangesNothing() {
        sameShare("smb://server/share/a/photo.jpg", "smb://server/share/link/photo.jpg")
        every { Client.getPathInformation(any(), true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 7)
        SmbCopyMove.move(source, target, replace)
        verify(exactly = 0) { Client.rename(any(), any(), any()) }
        verify(exactly = 0) { Client.delete(any()) }
    }

    /** The link appeared after the check: once it is replaced, the copy has succeeded. */
    @Test(timeout = 10_000)
    fun replacingALinkThatAppearedMeanwhileSucceeds() {
        val link = SymbolicLinkReparseData("destination", "destination", true)
        every { Client.getPathInformation(source, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT, 1)
        every { Client.getPathInformation(target, true) } throws
            error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.readSymbolicLink(source) } returns link
        var calls = 0
        every { Client.createSymbolicLink(target, link, any()) } answers {
            if (calls++ == 0) throw error(NtStatus.STATUS_OBJECT_NAME_COLLISION)
        }
        SmbCopyMove.copy(source, target, replace)
        verify(exactly = 2) { Client.createSymbolicLink(target, link, any()) }
    }

    /** The server may have deleted the source although its answer never came. */
    @Test(timeout = 10_000)
    fun moveKeepsTheCopyWhenTheSourceMayBeGone() {
        every { Client.getPathInformation(source, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(target, true) } throws
            error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers { lastArg<(Long) -> Unit>()(3) }
        every { Client.delete(source) } throws error(NtStatus.STATUS_IO_TIMEOUT)
        every {
            source.fileSystem.provider().readAttributes(source, any<Class<BasicFileAttributes>>(), any())
        } throws IOException("Connection lost")
        assertThrows(IOException::class.java) { SmbCopyMove.move(source, target, replace) }
        verify { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        verify(exactly = 0) { target.fileSystem }
    }

    @Test(timeout = 10_000)
    fun initiallyZeroSourceSizeUsesTheTransferredBytesAndRechecksTheId() {
        val server = target.fileSystem.provider()
        sameShare("smb://server/share/a", "smb://server/share/b")
        var length = 0L
        var id = 1L
        every { Client.getPathInformation(source, true) } answers {
            FileInformation(FileTime(0), FileTime(0), FileTime(0), FileTime(0),
                length, FileAttributes.FILE_ATTRIBUTE_NORMAL.value, id)
        }
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers {
            lastArg<(Long) -> Unit>()(1)
            lastArg<(Long) -> Unit>()(2)
            length = 3
        }
        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } answers {
            "abc".byteInputStream()
        }
        for (swap in listOf(false, true)) {
            length = 0
            every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
            every { server.newInputStream(target) } answers {
                if (swap) id = 9
                "abc".byteInputStream()
            }
            if (swap) assertThrows(IOException::class.java) { SmbCopyMove.move(source, target, replace) }
            else SmbCopyMove.move(source, target, replace)
        }
        verify(exactly = 1) { Client.delete(source) }
        verify(exactly = 0) { server.delete(target) }
    }

    @Test(timeout = 10_000)
    fun lateServerSizeAllowsMovingAfterOneCompleteRead() {
        val server = target.fileSystem.provider()
        every { Client.getPathInformation(source, true) } returns
            FileInformation(FileTime(0), FileTime(0), FileTime(0), FileTime(0),
                4, FileAttributes.FILE_ATTRIBUTE_NORMAL.value, 1)
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers { lastArg<(Long) -> Unit>()(4) }
        every { server.newInputStream(target) } returns ByteArray(4).inputStream()

        SmbCopyMove.move(source, target, replace)

        verify(exactly = 1) { server.newInputStream(target) }
        verify(exactly = 1) { Client.delete(source) }
    }

    @Test(timeout = 10_000)
    fun aShortPublishedServerCopyKeepsTheSource() {
        val server = target.fileSystem.provider()
        every { Client.getPathInformation(source, true) } returns
            FileInformation(FileTime(0), FileTime(0), FileTime(0), FileTime(0),
                4, FileAttributes.FILE_ATTRIBUTE_NORMAL.value, 1)
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers { lastArg<(Long) -> Unit>()(4) }
        every { server.newInputStream(target) } returns ByteArray(3).inputStream()

        assertThrows(IOException::class.java) { SmbCopyMove.move(source, target, replace) }
        verify(exactly = 1) { server.newInputStream(target) }
        verify(exactly = 0) { Client.delete(source) }
    }

    @Test(timeout = 10_000)
    fun rollbackDoesNotDeleteAnotherFileWithTheSameSizeAndTime() {
        val server = target.fileSystem.provider()
        sameShare("smb://server/share/a", "smb://server/share/b")
        every { Client.getPathInformation(source, true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers { lastArg<(Long) -> Unit>()(3) }
        every { Client.delete(source) } answers {
            every { Client.getPathInformation(target, true) } returns information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 3)
            throw error(NtStatus.STATUS_ACCESS_DENIED)
        }

        assertThrows(IOException::class.java) { SmbCopyMove.move(source, target, replace) }
        verify(exactly = 1) { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        verify(exactly = 0) { server.delete(target) }
    }

    @Test(timeout = 10_000)
    fun moveReadsFreshServerMetadataAndKeepsAChangedSource() {
        val server = target.fileSystem.provider()
        var metadata = information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(source, true) } answers {
            if (metadata.endOfFile != 3L) org.junit.Assert.assertTrue(FreshFileAttributes.required)
            metadata
        }
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers {
            lastArg<(Long) -> Unit>()(3)
            metadata = FileInformation(FileTime(0), FileTime(0), FileTime(0), FileTime(0),
                4, FileAttributes.FILE_ATTRIBUTE_NORMAL.value, 1)
        }

        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } answers {
            byteArrayOf(1, 2, 3, 4).inputStream()
        }
        assertThrows(FileInUseException::class.java) { SmbCopyMove.move(source, target, replace) }

        verify(exactly = 0) { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        verify(exactly = 1) { server.delete(target) }
    }

    @Test(timeout = 10_000)
    fun aNewSourceIdWithTheSameSizeAndTimePreventsDelete() = checkSourceSwap(false)

    @Test(timeout = 10_000)
    fun aNewSourceIdAfterALostDeleteReplyPreventsRollback() = checkSourceSwap(true)

    private fun checkSourceSwap(afterDelete: Boolean) {
        sameShare("smb://server/share/a", "smb://server/share/b")
        var id = 1L
        every { Client.getPathInformation(source, true) } answers {
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, id)
        }
        every { Client.getPathInformation(target, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.getPathInformation(part, true) } throws error(NtStatus.STATUS_OBJECT_NAME_NOT_FOUND)
        every { Client.rename(source, target) } throws error(NtStatus.STATUS_NOT_SAME_DEVICE)
        every { Client.copyFile(source, part, any(), any(), any(), any()) } answers {
            lastArg<(Long) -> Unit>()(3)
            if (!afterDelete) id = 3L
        }
        every { Client.delete(source) } answers {
            id = 3L
            throw error(NtStatus.STATUS_IO_TIMEOUT)
        }

        assertThrows(IOException::class.java) { SmbCopyMove.move(source, target, replace) }
        verify(exactly = if (afterDelete) 1 else 0) { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        verify(exactly = 0) { target.fileSystem.provider().delete(target) }
    }

    @Test(timeout = 10_000)
    fun moveOverAFileDoesNotDeleteItFirst() {
        every { Client.getPathInformation(source, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(target, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 2)
        every { ForeignCopyMove.moveReplacing(source, target, 3, replace) } just runs
        SmbCopyMove.move(source, target, replace)
        verify { ForeignCopyMove.moveReplacing(source, target, 3, replace) }
        verify(exactly = 0) { Client.delete(target) }
    }

    @Test(timeout = 10_000)
    fun copyOverAFileDoesNotDeleteItFirst() {
        every { Client.getPathInformation(source, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 1)
        every { Client.getPathInformation(target, true) } returns
            information(FileAttributes.FILE_ATTRIBUTE_NORMAL, 2)
        every { ForeignCopyMove.copyReplacing(target, replace, any()) } just runs
        SmbCopyMove.copy(source, target, replace)
        verify { ForeignCopyMove.copyReplacing(target, replace, any()) }
        verify(exactly = 0) { Client.delete(target) }
    }
}
