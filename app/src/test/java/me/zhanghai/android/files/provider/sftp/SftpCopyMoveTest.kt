/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp

import java8.nio.channels.SeekableByteChannel
import java.nio.ByteBuffer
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
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.sftp.client.Client
import me.zhanghai.android.files.provider.sftp.client.ClientException
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SftpCopyMoveTest {
    private val source = mockk<SftpPath>(relaxed = true)
    private val target = mockk<SftpPath>(relaxed = true)
    private val part = mockk<SftpPath>(relaxed = true)
    private val replace = CopyOptions(true, false, false, true, 0, null)

    private fun attributes(type: FileMode.Type) =
        FileAttributes.Builder().withType(type).withPermissions(0x1a4).build()

    private fun error(code: Response.StatusCode) = ClientException(SFTPException(code, code.name))

    @Before
    fun setUp() {
        mockkObject(Client, ForeignCopyMove)
        // What a copy writes first; it gets the name of the target once it is complete.
        every { ForeignCopyMove.createThroughPart(target, any()) } answers {
            secondArg<(Path) -> Unit>()(part)
            every { Client.lstat(target) } returns FileAttributes.Builder()
                .withType(FileMode.Type.REGULAR).withPermissions(0x1a4).withSize(3L).build()
        }
        every { Client.remove(any()) } just runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /** The link appeared after the check: once it is replaced, the copy has succeeded. */
    @Test(timeout = 10_000)
    fun replacingALinkThatAppearedMeanwhileSucceeds() {
        every { Client.lstat(source) } returns attributes(FileMode.Type.SYMLINK)
        every { Client.lstat(target) } throws error(Response.StatusCode.NO_SUCH_FILE)
        every { Client.readlink(source) } returns "destination"
        var calls = 0
        every { Client.symlink(target, "destination") } answers {
            if (calls++ == 0) throw error(Response.StatusCode.FILE_ALREADY_EXISTS)
        }
        SftpCopyMove.copy(source, target, replace)
        verify(exactly = 2) { Client.symlink(target, "destination") }
    }

    @Test(timeout = 10_000)
    fun replacingAFileGoesThroughAPartFile() {
        every { Client.lstat(source) } returns attributes(FileMode.Type.REGULAR)
        every { Client.lstat(target) } returns attributes(FileMode.Type.REGULAR)
        every { ForeignCopyMove.copyReplacing(target, replace, any()) } just runs
        SftpCopyMove.copy(source, target, replace)
        verify { ForeignCopyMove.copyReplacing(target, replace, any()) }
        verify(exactly = 0) { Client.remove(target) }
    }

    /** The data ends early, and the server says all is well. */
    @Test(timeout = 10_000)
    fun aShortCopyIsRemovedAndReported() {
        every { Client.lstat(source) } returns
            FileAttributes.Builder().withType(FileMode.Type.REGULAR).withPermissions(0x1a4).withSize(3).build()
        every { Client.lstat(target) } throws error(Response.StatusCode.NO_SUCH_FILE)
        every { Client.lstat(part) } throws error(Response.StatusCode.NO_SUCH_FILE)
        val input = mockk<SeekableByteChannel>(relaxed = true)
        var reads = 0
        every { input.isOpen } returns true
        every { input.read(any()) } answers {
            if (reads++ == 0) 2.also { firstArg<ByteBuffer>().put(byteArrayOf(1, 2)) } else -1
        }
        val output = mockk<SeekableByteChannel>(relaxed = true)
        every { output.isOpen } returns true
        every { output.write(any()) } answers {
            firstArg<ByteBuffer>().let { buffer -> buffer.remaining().also { buffer.position(buffer.limit()) } }
        }
        every { Client.openByteChannel(source, any(), any()) } returns input
        every { Client.openByteChannel(part, any(), any()) } returns output
        assertThrows(IOException::class.java) { SftpCopyMove.copy(source, target, replace) }
        verify { Client.remove(part) }
    }

    /** The server finds the same file under both names. */
    @Test(timeout = 10_000)
    fun aNameThatOnlyChangesInCaseIsNotTakenForASecondFile() {
        every { Client.lstat(any()) } returns attributes(FileMode.Type.REGULAR)
        every { ForeignCopyMove.renameInOtherCase(source, target) } returns true
        SftpCopyMove.move(source, target, CopyOptions(false, false, true, true, 0, null))
        verify { ForeignCopyMove.renameInOtherCase(source, target) }
    }

    /** The server may have deleted the source although its answer never came. */
    @Test(timeout = 10_000)
    fun moveKeepsTheCopyWhenTheSourceMayBeGone() {
        every { Client.lstat(source) } returns attributes(FileMode.Type.SYMLINK)
        every { Client.lstat(target) } throws error(Response.StatusCode.NO_SUCH_FILE)
        every { Client.rename(source, target) } throws error(Response.StatusCode.FAILURE)
        every { Client.readlink(source) } returns "destination"
        every { Client.symlink(target, "destination") } answers {
            every { Client.lstat(target) } returns attributes(FileMode.Type.SYMLINK)
        }
        every { Client.remove(source) } throws error(Response.StatusCode.CONNECITON_LOST)
        every {
            source.fileSystem.provider().readAttributes(source, any<Class<BasicFileAttributes>>(), any())
        } throws IOException("Connection lost")
        assertThrows(IOException::class.java) { SftpCopyMove.move(source, target, replace) }
        verify { Client.remove(source) }
        verify(exactly = 0) { Client.remove(target) }
        verify(exactly = 0) { target.fileSystem }
    }

    @Test(timeout = 10_000)
    fun moveOverAFileDoesNotDeleteItFirst() {
        every { Client.lstat(source) } returns attributes(FileMode.Type.REGULAR)
        every { Client.lstat(target) } returns attributes(FileMode.Type.REGULAR)
        every { ForeignCopyMove.moveReplacing(source, target, any(), replace) } just runs
        SftpCopyMove.move(source, target, replace)
        verify { ForeignCopyMove.moveReplacing(source, target, any(), replace) }
        verify(exactly = 0) { Client.remove(target) }
        verify(exactly = 0) { Client.rename(any(), any()) }
    }

    @Test(timeout = 10_000)
    fun aChangedSourceIsKeptAndSoIsItsCopy() {
        var size = 3L
        every { Client.lstat(source) } answers {
            FileAttributes.Builder().withType(FileMode.Type.REGULAR).withPermissions(0x1a4).withSize(size).build()
        }
        every { Client.lstat(target) } throws error(Response.StatusCode.NO_SUCH_FILE)
        every { Client.lstat(part) } throws error(Response.StatusCode.NO_SUCH_FILE)
        every { Client.rename(source, target) } throws error(Response.StatusCode.FAILURE)
        every { Client.setstat(any(), any()) } just runs
        val input = mockk<SeekableByteChannel>(relaxed = true)
        var reads = 0
        every { input.isOpen } returns true
        every { input.read(any()) } answers {
            if (reads++ == 0) 3.also { firstArg<ByteBuffer>().put(byteArrayOf(1, 2, 3)) } else -1
        }
        val output = mockk<SeekableByteChannel>(relaxed = true)
        every { output.isOpen } returns true
        every { output.write(any()) } answers {
            firstArg<ByteBuffer>().let { buffer -> buffer.remaining().also { buffer.position(buffer.limit()) } }
        }
        every { output.close() } answers { size = 4L }
        every { Client.openByteChannel(source, any(), any()) } returns input
        every { Client.openByteChannel(part, any(), any()) } returns output

        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } answers {
            byteArrayOf(1, 2, 3, 4).inputStream()
        }
        assertThrows(FileInUseException::class.java) { SftpCopyMove.move(source, target, replace) }

        verify(exactly = 0) { Client.remove(source) }
        // The path is all the server knows: this may be another file, and the copy the last one of the first.
        verify(exactly = 0) { target.fileSystem.provider().delete(target) }
    }
}
