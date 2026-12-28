/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.ftp.client

import me.zhanghai.android.files.compat.nullInputStream
import me.zhanghai.android.files.provider.common.AbstractFileByteChannel
import me.zhanghai.android.files.provider.common.ByteBufferInputStream
import me.zhanghai.android.files.provider.common.readFully
import org.apache.commons.net.ftp.FTPClient
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

class FileByteChannel(
    private val client: FTPClient,
    private val releaseClient: (isInSync: Boolean) -> Unit,
    private val path: String,
    isAppend: Boolean,
    // The first write replaces the old file anyway; only without one is it emptied, on close. Never before: a
    // connection that breaks right after opening must not cost what was there.
    private val truncate: Boolean = false
) : AbstractFileByteChannel(isAppend, joinCancelledRead = true) {
    private val clientLock = Any()

    // False once a command ended without its answer: that may still come, and the next command would take it for its own.
    private var isInSync = true

    // STOR at offset 0 truncates; after any write, a later write at 0 would destroy what was already stored.
    private var hasWritten = false

    // Also when it failed: closing then must not empty a file the server refused to replace.
    private var isWriteTried = false

    private inline fun <R> useClient(block: () -> R): R =
        synchronized(clientLock) {
            if (!isInSync) throw IOException("The connection was lost during an earlier transfer")
            isInSync = false
            try {
                block().also { isInSync = true }
            } catch (e: NegativeReplyCodeException) {
                isInSync = true
                throw e
            }
        }

    @Throws(IOException::class)
    override fun onRead(position: Long, size: Int): ByteBuffer {
        val destination = ByteBuffer.allocate(size)
        useClient {
            client.restartOffset = position
            val inputStream = client.retrieveFileStream(path)
                ?: client.throwNegativeReplyCodeException()
            var isComplete = false
            try {
                val limit = inputStream.use {
                    it.readFully(destination.array(), destination.arrayOffset(), size)
                }
                destination.limit(limit)
            } finally {
                // We will likely close the input stream before the file is fully
                // read and it will result in a false return value here, but that's
                // totally fine.
                isComplete = client.completePendingCommand()
            }
            // A short read is the end of the file only if the server says so; an aborted one looks the same.
            if (!isComplete && destination.limit() < size) {
                client.throwNegativeReplyCodeException()
            }
        }
        return destination
    }

    @Throws(IOException::class)
    override fun onWrite(position: Long, source: ByteBuffer) {
        if (position == 0L && hasWritten) {
            throw IOException("Unsupported non-sequential write")
        }
        isWriteTried = true
        useClient {
            client.restartOffset = position
            ByteBufferInputStream(source).use {
                if (!client.storeFile(path, it)) {
                    client.throwNegativeReplyCodeException()
                }
            }
        }
        hasWritten = true
    }

    @Throws(IOException::class)
    override fun onAppend(source: ByteBuffer) {
        isWriteTried = true
        useClient {
            ByteBufferInputStream(source).use {
                if (!client.appendFile(path, it)) {
                    client.throwNegativeReplyCodeException()
                }
            }
        }
    }

    @Throws(IOException::class)
    override fun onTruncate(size: Long) {
        if (size > 0) {
            // REST + empty STOR does not shrink the file on vsftpd/ProFTPD; do not pretend it worked.
            throw IOException("Unsupported truncate to non-zero size")
        }
        useClient {
            client.restartOffset = size
            InputStream::class.nullInputStream().use {
                if (!client.storeFile(path, it)) {
                    client.throwNegativeReplyCodeException()
                }
            }
        }
        hasWritten = false
        isWriteTried = true
    }

    @Throws(IOException::class)
    override fun onSize(): Long {
        val sizeString = useClient {
            client.getSize(path) ?: client.throwNegativeReplyCodeException()
        }
        return sizeString.toLongOrNull() ?: throw IOException("Invalid size $sizeString")
    }

    @Throws(IOException::class)
    override fun onClose() {
        synchronized(clientLock) {
            try {
                if (truncate && !isWriteTried && isInSync) onTruncate(0)
            } finally {
                releaseClient(isInSync)
            }
        }
    }
}
