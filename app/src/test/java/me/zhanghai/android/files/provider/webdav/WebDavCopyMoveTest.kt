/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.webdav

import at.bitfire.dav4jvm.property.webdav.GetContentLength
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.exception.HttpException
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.Path
import java8.nio.file.LinkOption
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.webdav.client.Client
import me.zhanghai.android.files.provider.webdav.client.creationTime
import me.zhanghai.android.files.provider.webdav.client.isDirectory
import me.zhanghai.android.files.provider.webdav.client.isSymbolicLink
import me.zhanghai.android.files.provider.webdav.client.lastModifiedTime
import me.zhanghai.android.files.provider.webdav.client.size
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** The server refuses MOVE, so the file is copied and its source deleted. */
class WebDavCopyMoveTest {
    private val source = mockk<WebDavPath>(relaxed = true)
    private val target = mockk<WebDavPath>(relaxed = true)
    private val part = mockk<WebDavPath>(relaxed = true)
    private val options = CopyOptions(false, false, false, true, 0, null)

    @Before
    fun setUp() {
        mockkObject(Client, ForeignCopyMove)
        // What a copy writes first; it gets the name of the target once it is complete.
        every { ForeignCopyMove.createThroughPart(target, any()) } answers { secondArg<(Path) -> Unit>()(part) }
        mockkStatic("me.zhanghai.android.files.provider.webdav.client.ResponseExtensionsKt")
        val response = mockk<Response>()
        every { response.isSuccess() } returns true
        every { response.creationTime } returns null
        val length = mockk<GetContentLength>()
        every { length.contentLength } answers { response.size }
        every { response[GetContentLength::class.java] } returns length
        every { response.isDirectory } returns false
        every { response.isSymbolicLink } returns false
        every { response.lastModifiedTime } returns null
        every { response.size } returns 3
        every { Client.findProperties(source, any()) } returns response
        every { Client.findProperties(target, true) } returns response
        every { Client.findPropertiesOrNull(any(), any()) } returns null
        every { Client.move(source, target) } throws HttpException(502, "Bad Gateway")
        every { Client.put(part) } answers { ByteArrayOutputStream() }
        every { Client.delete(any()) } just runs
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /** The server finds the same file under both names. */
    @Test(timeout = 10_000)
    fun aNameThatOnlyChangesInCaseIsNotTakenForASecondFile() {
        every { Client.findPropertiesOrNull(target, any()) } returns Client.findProperties(source, true)
        every { ForeignCopyMove.renameInOtherCase(source, target) } returns true
        WebDavCopyMove.move(source, target, CopyOptions(false, false, true, true, 0, null))
        verify { ForeignCopyMove.renameInOtherCase(source, target) }
    }

    /** A proxy's timeout says nothing about whether the server deleted the source. */
    @Test(timeout = 10_000)
    fun moveKeepsTheCopyWhenTheSourceMayBeGone() {
        every { Client.get(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        every { Client.delete(source) } throws HttpException(504, "Gateway Timeout")
        every {
            source.fileSystem.provider().readAttributes(source, any<Class<BasicFileAttributes>>(), any())
        } throws IOException("Connection lost")
        assertThrows(IOException::class.java) { WebDavCopyMove.move(source, target, options) }
        verify { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        verify(exactly = 0) { target.fileSystem }
    }

    @Test(timeout = 10_000)
    fun moveKeepsTheSourceWhenTheCopyIsShort() {
        every { Client.get(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2)) }
        assertThrows(IOException::class.java) { WebDavCopyMove.move(source, target, options) }
        verify(exactly = 0) { Client.delete(source) }
        verify { Client.delete(part) }
    }

    @Test(timeout = 10_000)
    fun moveReadsFreshServerMetadataAndKeepsAChangedSource() {
        val server = target.fileSystem.provider()
        val response = Client.findProperties(source, true)
        var size = 3L
        every { response.size } answers { size }
        every { Client.findProperties(source, any()) } answers {
            if (size != 3L) org.junit.Assert.assertTrue(FreshFileAttributes.required)
            response
        }
        every { Client.get(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        // The shared response now reports four bytes for the target as well. Only the source grew.
        every { server.newInputStream(target) } returns byteArrayOf(1, 2, 3).inputStream()
        every { Client.put(part) } answers {
            object : ByteArrayOutputStream() {
                override fun close() { size = 4L }
            }
        }

        every { source.fileSystem.provider().newInputStream(source, LinkOption.NOFOLLOW_LINKS) } answers {
            byteArrayOf(1, 2, 3, 4).inputStream()
        }
        assertThrows(FileInUseException::class.java) { WebDavCopyMove.move(source, target, options) }

        verify(exactly = 0) { Client.delete(source) }
        verify(exactly = 0) { Client.delete(target) }
        // The path is all the server knows: this may be another file, and the copy the last one of the first.
        verify(exactly = 0) { server.delete(target) }
    }
    @Test(timeout = 10_000)
    fun aStaleListingDoesNotRefuseAnUnchangedMove() {
        val response = Client.findProperties(source, true)
        every { response.size } answers { if (FreshFileAttributes.required) 3L else 2L }
        every { Client.get(source) } answers { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }

        WebDavCopyMove.move(source, target, options)

        verify(exactly = 1) { Client.delete(source) }
        verify(exactly = 0) { target.fileSystem.provider().delete(target) }
    }

}
