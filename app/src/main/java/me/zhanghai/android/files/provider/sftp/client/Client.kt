/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.sftp.client

import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedSeekableByteChannel
import me.zhanghai.android.files.util.closeSafe
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.keepalive.KeepAliveRunner
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java8.nio.file.Path as Java8Path

object Client {
    private const val CONNECT_TIMEOUT_MILLIS = 15_000
    private const val KEEP_ALIVE_INTERVAL_SECONDS = 15
    private const val KEEP_ALIVE_MAX_COUNT = 3
    private const val IDLE_TIMEOUT_NANOS = 5L * 60 * 1_000_000_000
    private const val IDLE_CHECK_INTERVAL_MILLIS = 60_000L

    @Volatile
    lateinit var authenticator: Authenticator

    private val clients = mutableMapOf<Authority, OpenedClient>()

    private val idleCleanupExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "SftpIdleConnectionCleanup").apply { isDaemon = true }
    }

    private var isIdleCleanupScheduled = false

    private val directoryFileAttributesCache =
        Collections.synchronizedMap(WeakHashMap<Path, FileAttributes>())

    @Throws(ClientException::class)
    fun access(path: Path, flags: Set<OpenMode>) {
        val opened = getOpenedClient(path.authority, isOpenFile = true)
        val file = try {
            open(opened.sftp, path, flags, FileAttributes.EMPTY)
        } catch (t: Throwable) {
            releaseOpenedClient(opened)
            throw t
        }
        try {
            file.close()
        } catch (e: IOException) {
            throw ClientException(e)
        } finally {
            releaseOpenedClient(opened)
        }
    }

    @Throws(ClientException::class)
    fun lstat(path: Path): FileAttributes {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.takeUnless { FreshFileAttributes.required }?.let {
                return it.also { directoryFileAttributesCache -= path }
            }
        }
        return try {
            client.lstat(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun mkdir(path: Path, attributes: FileAttributes) {
        val client = getClient(path.authority)
        try {
            client.sftpEngine.makeDir(path.remotePath, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun open(
        client: SFTPClient,
        path: Path,
        flags: Set<OpenMode>,
        attributes: FileAttributes
    ): RemoteFile {
        return try {
            client.open(path.remotePath, flags, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun openByteChannel(
        path: Path,
        flags: Set<OpenMode>,
        attributes: FileAttributes
    ): SeekableByteChannel {
        val opened = getOpenedClient(path.authority, isOpenFile = true)
        val file = try {
            open(opened.sftp, path, flags, attributes)
        } catch (t: Throwable) {
            releaseOpenedClient(opened)
            throw t
        }
        return NotifyEntryModifiedSeekableByteChannel(
            FileByteChannel(file, flags.contains(OpenMode.APPEND)) {
                releaseOpenedClient(opened)
            }, path as Java8Path
        )
    }

    @Throws(ClientException::class)
    fun readlink(path: Path): String {
        val client = getClient(path.authority)
        return try {
            client.readlink(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun realpath(path: Path): Path {
        val client = getClient(path.authority)
        val realPath = try {
            client.canonicalize(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        return path.resolve(realPath)
    }

    @Throws(ClientException::class)
    fun remove(path: Path) {
        val attributes = lstat(path)
        val isDirectory = attributes.type == FileMode.Type.DIRECTORY
        if (isDirectory) {
            rmdir(path)
        } else {
            unlink(path)
        }
    }

    // Note that unlike POSIX rename(), this won't overwrite an existing file.
    @Throws(ClientException::class)
    fun rename(path: Path, newPath: Path) {
        if (newPath.authority != path.authority) {
            throw ClientException(
                SFTPException(Response.StatusCode.FAILURE, "Paths aren't on the same authority")
            )
        }
        val client = getClient(path.authority)
        try {
            client.rename(path.remotePath, newPath.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        directoryFileAttributesCache -= newPath
        LocalWatchService.onEntryDeleted(path as Java8Path)
        LocalWatchService.onEntryCreated(newPath as Java8Path)
    }

    @Throws(ClientException::class)
    fun rmdir(path: Path) {
        // Also when it fails: its answer may be lost, and a listed entry would claim the file is still there.
        directoryFileAttributesCache -= path
        val client = getClient(path.authority)
        try {
            client.rmdir(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun scandir(path: Path): List<Path> {
        val client = getClient(path.authority)
        val files = try {
            client.ls(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        return files.mapNotNull { file ->
            // The attributes here are from lstat().
            // https://github.com/openssh/openssh-portable/blob/71241fc05db4bbb11bb29340b44b92e2575373d8/sftp-server.c#L1110
            val name = file.name
            if (!me.zhanghai.android.files.provider.common.isSafeRemoteEntryName(name)) {
                null
            } else {
                path.resolve(name).also { directoryFileAttributesCache[it] = file.attributes }
            }
        }
    }

    @Throws(ClientException::class)
    fun setstat(path: Path, attributes: FileAttributes) {
        val client = getClient(path.authority)
        try {
            client.setattr(path.remotePath, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun stat(path: Path): FileAttributes {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.takeUnless { FreshFileAttributes.required }?.let {
                if (it.type != FileMode.Type.SYMLINK) {
                    return it.also { directoryFileAttributesCache -= path }
                }
            }
        }
        return try {
            client.stat(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun symlink(link: Path, target: String) {
        val client = getClient(link.authority)
        try {
            client.symlink(link.remotePath, target)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        LocalWatchService.onEntryCreated(link as Java8Path)
    }

    @Throws(ClientException::class)
    fun unlink(path: Path) {
        directoryFileAttributesCache -= path
        val client = getClient(path.authority)
        try {
            client.rm(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun getClient(authority: Authority): SFTPClient =
        getOpenedClient(authority).sftp

    @Throws(ClientException::class)
    private fun getOpenedClient(authority: Authority, isOpenFile: Boolean = false): OpenedClient {
        synchronized(clients) {
            val opened = clients[authority]
            if (opened != null) {
                if (opened.sftp.sftpEngine.subsystem.isOpen) {
                    opened.lastUsedNanos = System.nanoTime()
                    if (isOpenFile) {
                        ++opened.openFileCount
                    }
                    scheduleIdleCleanupLocked()
                    return opened
                } else {
                    closeOpened(opened)
                    clients -= authority
                }
            }
            val authentication = authenticator.getAuthentication(authority)
                ?: throw ClientException("No authentication found for $authority")
            // Before connecting: an unreadable key must neither leak a socket nor escape unwrapped.
            val authMethod = try {
                authentication.toAuthMethod()
            } catch (e: IOException) {
                throw ClientException(e)
            }
            val sshClient = SSHClient(
                DefaultConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
            ).apply {
                addHostKeyVerifier(TofuHostKeyVerifier)
                connectTimeout = CONNECT_TIMEOUT_MILLIS
                // Bounds the server's greeting, read on this thread under the clients lock.
                timeout = CONNECT_TIMEOUT_MILLIS
                // A silently dropped connection would leave every pending request waiting forever.
                (connection.keepAlive as KeepAliveRunner).apply {
                    keepAliveInterval = KEEP_ALIVE_INTERVAL_SECONDS
                    maxAliveCount = KEEP_ALIVE_MAX_COUNT
                }
            }
            try {
                sshClient.connect(authority.host, authority.port)
                // Idle sessions stay open: keep-alive, not the socket, notices a dead connection.
                sshClient.socket.soTimeout = 0
                // Each block of an upload would wait for the server's delayed acknowledgement, 40 ms for 32 KiB.
                sshClient.socket.tcpNoDelay = true
            } catch (e: IOException) {
                sshClient.closeSafe()
                throw ClientException(e)
            }
            try {
                sshClient.auth(authority.username, authMethod)
            } catch (e: IOException) {
                sshClient.closeSafe()
                throw ClientException(e)
            }
            val sftp = try {
                sshClient.newSFTPClient()
            } catch (e: IOException) {
                sshClient.closeSafe()
                throw ClientException(e)
            }
            val connected = OpenedClient(sshClient, sftp).apply {
                lastUsedNanos = System.nanoTime()
                if (isOpenFile) {
                    openFileCount = 1
                }
            }
            clients[authority] = connected
            scheduleIdleCleanupLocked()
            return connected
        }
    }

    private fun releaseOpenedClient(opened: OpenedClient) {
        synchronized(clients) {
            --opened.openFileCount
            opened.lastUsedNanos = System.nanoTime()
        }
    }

    private fun scheduleIdleCleanupLocked() {
        if (isIdleCleanupScheduled || clients.isEmpty()) {
            return
        }
        isIdleCleanupScheduled = true
        idleCleanupExecutor.schedule({
            try {
                closeIdleClients()
            } finally {
                synchronized(clients) {
                    isIdleCleanupScheduled = false
                    scheduleIdleCleanupLocked()
                }
            }
        }, IDLE_CHECK_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)
    }

    internal fun closeIdleClients(nowNanos: Long = System.nanoTime()) {
        val idleClients = synchronized(clients) {
            val idleClients = mutableListOf<OpenedClient>()
            val iterator = clients.values.iterator()
            while (iterator.hasNext()) {
                val opened = iterator.next()
                if (opened.openFileCount == 0 && nowNanos - opened.lastUsedNanos >= IDLE_TIMEOUT_NANOS) {
                    iterator.remove()
                    idleClients += opened
                }
            }
            idleClients
        }
        idleClients.forEach(::closeOpened)
    }

    /** Closes the connection to [authority], e.g. after its server was edited or removed. */
    fun disconnect(authority: Authority) {
        synchronized(clients) { clients.remove(authority) }?.let { closeOpened(it) }
    }

    private fun closeOpened(opened: OpenedClient) {
        opened.sftp.closeSafe()
        try {
            opened.ssh.disconnect()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        opened.ssh.closeSafe()
    }

    internal class OpenedClient(val ssh: SSHClient, val sftp: SFTPClient) {
        var lastUsedNanos = System.nanoTime()
        var openFileCount = 0
    }

    interface Path {
        val authority: Authority
        val remotePath: String
        fun resolve(other: String): Path
    }
}
