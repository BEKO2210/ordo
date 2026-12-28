/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.webdav.client

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.property.webdav.GetContentLength
import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.EMPTY
import me.zhanghai.android.files.provider.common.consumeToArray
import me.zhanghai.android.files.provider.common.readFully
import me.zhanghai.android.files.provider.webdav.toFileSystemException
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer

// https://blog.sphere.chronosempire.org.uk/2012/11/21/webdav-and-the-http-patch-nightmare
class FileByteChannel(
    private val resource: DavResource,
    private val patchSupport: PatchSupport,
    isAppend: Boolean,
    private val truncate: Boolean = false
) : AbstractFileByteChannel(isAppend) {
    private var nextSequentialWritePosition = 0L
    private var sequentialWriteOutputStream: OutputStream? = null
    private var isWriteTried = false

    @Throws(IOException::class)
    override fun onRead(position: Long, size: Int): ByteBuffer = withIOException {
        val inputStream = try {
            resource.getRangeCompat("*/*", position, size, null)
        } catch (e: HttpException) {
            if (e.code == HTTP_RANGE_NOT_SATISFIABLE) {
                // We were reading at/past end of file
                return@withIOException ByteBuffer::class.EMPTY
            }
            throw e
        }
        val destination = ByteBuffer.allocate(size)
        val limit = inputStream.use {
            it.readFully(destination.array(), destination.arrayOffset(), size)
        }
        destination.limit(limit)
        destination
    }

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer): Unit = withIOException {
        isWriteTried = true
        when (patchSupport) {
            PatchSupport.APACHE ->
                resource.putRangeCompat(source, position) {}
            PatchSupport.SABRE ->
                resource.patchCompat(source, position) {}
            PatchSupport.NONE -> {
                if (position != nextSequentialWritePosition) {
                    throw IOException("Unsupported non-sequential write")
                }
                val outputStream = sequentialWriteOutputStream
                    ?: resource.putCompat().also { sequentialWriteOutputStream = it }
                val remaining = source.remaining()
                val (array, offset) = source.consumeToArray()
                outputStream.write(array, offset, remaining)
                nextSequentialWritePosition += remaining
            }
        }
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long): Unit = withIOException {
        if (size == 0L) {
            resource.put(byteArrayOf().toRequestBody()) {}
        } else {
            throw IOException("Unsupported truncate to non-zero size")
        }
    }

    @Throws(IOException::class)
    override fun onSize(): Long = withIOException {
        val getContentLength =
            Client.findProperties(resource, GetContentLength.NAME)[GetContentLength::class.java]
                ?: throw IOException("Missing GetContentLength")
        getContentLength.contentLength ?: throw IOException("Invalid GetContentLength")
    }

    @Throws(IOException::class)
    override fun onClose(): Unit = withIOException {
        val outputStream = sequentialWriteOutputStream
        when {
            outputStream != null -> outputStream.close()
            // Opened to be replaced, and nothing was written: the file is empty now.
            truncate && !isWriteTried && patchSupport == PatchSupport.NONE -> onTruncate(0)
        }
    }

    /** Whoever uses a channel expects an IOException, also when the server refuses. */
    @Throws(IOException::class)
    private inline fun <T> withIOException(block: () -> T): T =
        try {
            block()
        } catch (e: DavException) {
            throw e.toFileSystemException(resource.location.toString())
        }

    companion object {
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    }
}
