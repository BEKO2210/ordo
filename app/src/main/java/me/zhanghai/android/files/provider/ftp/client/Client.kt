/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.ftp.client

import java8.nio.file.Path as Java8Path
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.DelegateInputStream
import me.zhanghai.android.files.provider.common.DelegateOutputStream
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedOutputStream
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedSeekableByteChannel
import me.zhanghai.android.files.provider.common.isSafeRemoteEntryName
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPClientConfig
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient

object Client {
    private val TIMESTAMP_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
            .withChronology(IsoChronology.INSTANCE)
            .withZone(ZoneOffset.UTC)

    @Volatile
    lateinit var authenticator: Authenticator

    private val clientPool = mutableMapOf<Authority, MutableList<FTPClient>>()

    private val directoryFilesCache = Collections.synchronizedMap(WeakHashMap<Path, FTPFile>())

    // LIST is also the only stat on older servers. Share positive rows within a
    // job, but never let a cached absence authorize creating or replacing a file.
    private class Listing(files: Array<FTPFile>, val fresh: Boolean, val mlst: Boolean = false) {
        val rows = files.associateByTo(mutableMapOf()) { it.name }
    }
    private val listings = ThreadLocal<MutableMap<Path, Listing>>()

    internal fun <T> withListings(action: () -> T): T {
        val previous = listings.get()
        listings.set(mutableMapOf())
        try { return action() } finally { listings.set(previous) }
    }

    private fun listing(parent: Path) = listings.get()?.get(parent)?.takeIf {
        !FreshFileAttributes.required || it.fresh
    }

    internal fun listedSiblings(parent: Path): Set<String>? {
        if (listings.get() == null) return null
        if (listing(parent) == null) listDirectory(parent)
        return listing(parent)?.rows?.keys
    }

    private fun forget(path: Path) {
        directoryFilesCache -= path
        val file = path as? Java8Path ?: return
        val parent = file.parent as? Path ?: return
        listings.get()?.get(parent)?.rows?.remove(file.fileName.toString())
    }

    @Throws(IOException::class)
    private fun acquireClient(authority: Authority): FTPClient {
        while (true) {
            val client = acquireClientUnchecked(authority) ?: break
            if (!client.isConnected) {
                client.disconnect()
                continue
            }
            // Exactly 200: any other good answer is one left over from an earlier command, and all later ones would be too.
            val isAlive = try {
                client.noop() == FTPReply.COMMAND_OK
            } catch (e: IOException) {
                e.printStackTrace()
                false
            }
            if (!isAlive) {
                closeQuietly(client)
                continue
            }
            return client
        }
        return createClient(authority)
    }

    private fun acquireClientUnchecked(authority: Authority): FTPClient? =
        synchronized(clientPool) {
            val pooledClients = clientPool[authority] ?: return null
            pooledClients.removeLastOrNull().also {
                if (pooledClients.isEmpty()) {
                    clientPool -= authority
                }
            }
        }

    @Throws(IOException::class)
    private fun createClient(authority: Authority): FTPClient {
        val password = authenticator.getPassword(authority)
            ?: throw IOException("No password found for $authority")
        return authority.protocol.createClient().apply {
            configure(FTPClientConfig(""))
            // This has to be set before connect().
            controlEncoding = authority.encoding
            listHiddenFiles = true
            setConnectTimeout(15_000)
            setDefaultTimeout(60_000)
            setDataTimeout(60_000)
            connect(authority.host, authority.port)
            try {
                if (!FTPReply.isPositiveCompletion(replyCode)) {
                    throwNegativeReplyCodeException()
                }
                if (!login(authority.username, password)) {
                    throwNegativeReplyCodeException()
                }
            } catch (t: Throwable) {
                disconnect()
                throw t
            }
            // This has to be called after connect() despite being entirely local.
            if (authority.mode == Mode.PASSIVE) {
                enterLocalPassiveMode()
            }
            try {
                if (this is FTPSClient) {
                    // @see https://datatracker.ietf.org/doc/html/rfc4217#section-9
                    execPBSZ(0)
                    execPROT("P")
                }
                if (!setFileType(FTPClient.BINARY_FILE_TYPE)) {
                    throwNegativeReplyCodeException()
                }
            } catch (t: Throwable) {
                closeClient(this)
                throw t
            }
        }
    }

    private fun releaseClient(authority: Authority, client: FTPClient) {
        if (!client.isConnected) {
            client.disconnect()
            return
        }
        // FIXME: Disconnect clients based on time.
        // In use while its server was removed: kept, it would open the server without a password.
        if (authenticator.getPassword(authority) == null) {
            closeClient(client)
            return
        }
        synchronized(clientPool) {
            clientPool.getOrPut(authority) { mutableListOf() } += client
        }
    }

    /** Closes the idle connections to [authority], e.g. after its server was edited or removed. */
    fun disconnect(authority: Authority) {
        synchronized(clientPool) { clientPool.remove(authority) }?.forEach { closeClient(it) }
    }

    private fun closeClient(client: FTPClient) {
        try {
            client.logout()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        try {
            client.disconnect()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    /** For a connection that lost its place: without the farewell, whose answer could take another minute. */
    private fun closeQuietly(client: FTPClient) {
        try {
            client.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private inline fun <R> useClient(authority: Authority, block: (FTPClient) -> R): R {
        val client = acquireClient(authority)
        var keep = false
        try {
            return block(client).also { keep = true }
        } catch (e: NegativeReplyCodeException) {
            // The reply was fully consumed, so the control connection is still in sync.
            keep = true
            throw e
        } finally {
            if (keep) releaseClient(authority, client) else closeQuietly(client)
        }
    }

    @Throws(IOException::class)
    fun createDirectory(path: Path) {
        useClient(path.authority) { client ->
            if (!client.makeDirectory(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(IOException::class)
    fun createFile(path: Path) {
        storeFile(path).close()
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(IOException::class)
    fun delete(path: Path) {
        val file = listFile(path, true)
        delete(path, file.isDirectory)
    }

    @Throws(IOException::class)
    fun delete(path: Path, isDirectory: Boolean) {
        if (isDirectory) {
            deleteDirectory(path)
        } else {
            deleteFile(path)
        }
    }

    @Throws(IOException::class)
    fun deleteFile(path: Path) {
        // Also when it fails: its answer may be lost, and a listed entry would claim the file is still there.
        forget(path)
        useClient(path.authority) { client ->
            if (!client.deleteFile(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        directoryFilesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(IOException::class)
    fun deleteDirectory(path: Path) {
        forget(path)
        useClient(path.authority) { client ->
            if (!client.removeDirectory(path.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        directoryFilesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(IOException::class)
    fun renameFile(source: Path, target: Path) {
        if (source.authority != target.authority) {
            throw IOException("Paths aren't on the same authority")
        }
        useClient(source.authority) { client ->
            if (!client.rename(source.remotePath, target.remotePath)) {
                client.throwNegativeReplyCodeException()
            }
        }
        forget(source)
        forget(target)
        LocalWatchService.onEntryDeleted(source as Java8Path)
        LocalWatchService.onEntryCreated(target as Java8Path)
    }

    @Throws(IOException::class)
    fun retrieveFile(path: Path): InputStream {
        val authority = path.authority
        val client = acquireClient(authority)
        val inputStream = try {
            client.retrieveFileStream(path.remotePath) ?: client.throwNegativeReplyCodeException()
        } catch (e: NegativeReplyCodeException) {
            releaseClient(authority, client)
            throw e
        } catch (t: Throwable) {
            // An answer may still be on its way; the next command would take it for its own.
            closeQuietly(client)
            throw t
        }
        return CompletePendingCommandInputStream(inputStream, authority, client)
    }

    @Throws(IOException::class)
    fun listDirectory(path: Path): List<Path> =
        useClient(path.authority) { client ->
            val files = client.mlistDirCompat(path.remotePath)
                ?: client.throwNegativeReplyCodeException()
            listings.get()?.set(path, Listing(files, FreshFileAttributes.required, client.hasFeature(FTPCmd.MLST)))
            files.mapNotNull { file ->
                val name = file.name
                if (!isSafeRemoteEntryName(name)) {
                    null
                } else {
                    path.resolve(name).also { directoryFilesCache[it] = file }
                }
            }
        }

    @Throws(IOException::class)
    fun listFileOrNull(path: Path, noFollowLinks: Boolean): FTPFile? =
        try {
            listFile(path, noFollowLinks)
        } catch (e: NegativeReplyCodeException) {
            // A failed LIST (425, 450, …) must not look like absence.
            if (e.isAbsent) null else throw e
        }

    @Throws(IOException::class)
    fun listFile(path: Path, noFollowLinks: Boolean): FTPFile {
        val file = listFileNoFollowLinks(path, noFollowLinks)
        if (!file.isSymbolicLink || noFollowLinks) {
            return file
        }
        val targetString = file.link ?: throw IOException("FTPFile.getLink() returned null: $file")
        // Relative to the link's folder, not the link path itself (/a/link + foo → /a/foo).
        val target = (path as Java8Path).resolveSibling(targetString) as Path
        return listFileNoFollowLinks(target, false)
    }

    @Throws(IOException::class)
    private fun listFileNoFollowLinks(path: Path, preserveCacheForSymbolicLink: Boolean): FTPFile {
        val file = path as? Java8Path
        val parent = file?.parent as? Path
        if (file != null && parent != null) listing(parent)?.takeUnless { it.mlst && FreshFileAttributes.required }
            ?.rows?.get(file.fileName.toString())?.let { return it }
        synchronized(directoryFilesCache) {
            directoryFilesCache[path]?.takeUnless { FreshFileAttributes.required }?.let {
                if (!(it.isSymbolicLink && preserveCacheForSymbolicLink)) {
                    directoryFilesCache -= path
                }
                return it
            }
        }
        return useClient(path.authority) { client ->
            client.mlistFileCompat(path.remotePath) { files ->
                if (parent != null) listings.get()?.set(parent, Listing(files, FreshFileAttributes.required))
            } ?: client.throwNegativeReplyCodeException()
        }
    }

    @Throws(IOException::class)
    fun openByteChannel(path: Path, isAppend: Boolean, truncate: Boolean = false): SeekableByteChannel {
        val authority = path.authority
        val client = acquireClient(authority)
        try {
            if (!client.hasFeature(FTPCmd.REST)) {
                throw IOException("Missing feature ${FTPCmd.REST.command}")
            }
        } catch (t: Throwable) {
            closeClient(client)
            throw t
        }
        return NotifyEntryModifiedSeekableByteChannel(
            FileByteChannel(
                client, { isInSync -> if (isInSync) releaseClient(authority, client) else closeQuietly(client) },
                path.remotePath, isAppend, truncate
            ), path as Java8Path
        )
    }

    @Throws(IOException::class)
    fun setLastModifiedTime(path: Path, lastModifiedTime: Instant) {
        val lastModifiedTimeString = TIMESTAMP_FORMATTER.format(lastModifiedTime)
        val isSupported = useClient(path.authority) { client ->
            if (!client.hasFeature(FTPCmd.MFMT)) {
                false
            } else {
                if (!client.setModificationTimeCompat(path.remotePath, lastModifiedTimeString)) {
                    client.throwNegativeReplyCodeException()
                }
                true
            }
        }
        if (!isSupported) {
            throw IOException("Missing feature ${FTPCmd.MFMT.command}")
        }
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    @Throws(IOException::class)
    fun storeFile(path: Path): OutputStream {
        forget(path)
        val authority = path.authority
        val client = acquireClient(authority)
        val outputStream = try {
            client.storeFileStream(path.remotePath) ?: client.throwNegativeReplyCodeException()
        } catch (e: NegativeReplyCodeException) {
            releaseClient(authority, client)
            throw e
        } catch (t: Throwable) {
            // An answer may still be on its way; the next command would take it for its own.
            closeQuietly(client)
            throw t
        }
        return NotifyEntryModifiedOutputStream(
            CompletePendingCommandOutputStream(outputStream, authority, client), path as Java8Path
        )
    }

    interface Path {
        val authority: Authority
        val remotePath: String
        fun resolve(other: String): Path
    }

    private class CompletePendingCommandInputStream(
        inputStream: InputStream,
        private val authority: Authority,
        private val client: FTPClient
    ) : DelegateInputStream(inputStream) {
        private var isClosed = false
        private var isAtEnd = false

        @Throws(IOException::class)
        override fun read(): Int = super.read().also { if (it == -1) isAtEnd = true }

        @Throws(IOException::class)
        override fun read(b: ByteArray): Int = read(b, 0, b.size)

        @Throws(IOException::class)
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it == -1) isAtEnd = true }

        @Throws(IOException::class)
        override fun close() {
            if (isClosed) return
            isClosed = true
            var keep = false
            try {
                super.close()
                if (!client.completePendingCommand()) {
                    // An aborted transfer looks like the end of the file; only this reply tells them apart.
                    if (isAtEnd) client.throwNegativeReplyCodeException()
                    // We may close the input stream before the file is fully read (may happen when
                    // decoding images) and it will result in an error reported here, but that's
                    // totally fine.
                    client.createNegativeReplyCodeException().printStackTrace()
                } else {
                    keep = true
                }
            } finally {
                if (keep) releaseClient(authority, client)
                else closeQuietly(client)
            }
        }
    }

    private class CompletePendingCommandOutputStream(
        outputStream: OutputStream,
        private val authority: Authority,
        private val client: FTPClient
    ) : DelegateOutputStream(outputStream) {
        private var isClosed = false

        @Throws(IOException::class)
        override fun close() {
            if (isClosed) return
            isClosed = true
            var keep = false
            try {
                super.close()
                if (!client.completePendingCommand()) {
                    client.throwNegativeReplyCodeException()
                }
                keep = true
            } finally {
                if (keep) releaseClient(authority, client)
                else closeQuietly(client)
            }
        }
    }
}
