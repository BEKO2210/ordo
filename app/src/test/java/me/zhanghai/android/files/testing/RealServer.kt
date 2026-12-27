/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.Properties
import java.util.UUID
import java8.nio.file.Path
import kotlin.concurrent.thread
import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.smb.SmbFileSystemProvider
import me.zhanghai.android.files.provider.webdav.WebDavFileSystemProvider
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import me.zhanghai.android.files.provider.ftp.client.Authenticator as FtpAuthenticator
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.sftp.client.Authenticator as SftpAuthenticator
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPassword
import me.zhanghai.android.files.provider.smb.client.Authenticator as SmbAuthenticator
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.smb.client.Client as SmbClient
import me.zhanghai.android.files.provider.webdav.client.Authenticator as WebDavAuthenticator
import me.zhanghai.android.files.provider.webdav.client.Authority as WebDavAuthority
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPassword
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol

/**
 * A folder of its own on OpenSSH ("sftp"), Samba ("smb"), Apache ("webdav") or ProFTPD ("ftp"), reached through a plug
 * that can be pulled. The test is skipped unless ORDO_TEST_SERVERS names the folder e2e/servers/run.sh was started with.
 */
internal class RealServer(private val kind: String) : AutoCloseable {
    /** The server's folder as the test sees it on the disk. */
    val folder: File

    private val plug: Plug

    init {
        val servers = System.getenv("ORDO_TEST_SERVERS")
        assumeTrue("no test servers", servers != null)
        val properties = Properties().apply { File(servers, "servers.properties").inputStream().use { load(it) } }
        val password = properties.getProperty("password")
        SftpClient.authenticator = object : SftpAuthenticator {
            override fun getAuthentication(authority: SftpAuthority) = SftpPassword(password)
        }
        SmbClient.authenticator = object : SmbAuthenticator {
            override fun getPassword(authority: SmbAuthority) = password
        }
        WebDavClient.authenticator = object : WebDavAuthenticator {
            override fun getAuthentication(authority: WebDavAuthority) = WebDavPassword(password)
        }
        FtpClient.authenticator = object : FtpAuthenticator {
            override fun getPassword(authority: FtpAuthority) = password
        }
        folder = File(servers, "data/${UUID.randomUUID()}").apply { assertTrue(mkdir()) }
        plug = Plug(properties.getProperty(kind).toInt(), kind == "ftp")
    }

    fun path(name: String): Path = when (kind) {
        "sftp" -> SftpFileSystemProvider.getOrNewFileSystem(SftpAuthority(HOST, plug.port, "user"))
            .getPath("/srv/data/${folder.name}/$name")
        "smb" -> SmbFileSystemProvider.getOrNewFileSystem(SmbAuthority(HOST, plug.port, "user", null))
            .getPath("/data/${folder.name}/$name")
        "ftp" -> FtpFileSystemProvider.getOrNewFileSystem(
            FtpAuthority(
                FtpProtocol.FTP, HOST, plug.port, "user", FtpAuthority.DEFAULT_MODE, FtpAuthority.DEFAULT_ENCODING
            )
        ).getPath("/${folder.name}/$name")
        else -> WebDavFileSystemProvider
            .getOrNewFileSystem(WebDavAuthority(WebDavProtocol.DAV, HOST, plug.port, "user"))
            .getPath("/${folder.name}/$name")
    }

    /** Lets [bytes] more pass in both directions together, then drops every connection until it is called again. */
    fun cutAfter(bytes: Long) = plug.cutAfter(bytes)

    /** Drops every connection, as a server or a router does with one that was quiet for long. */
    fun drop() = plug.drop()

    /** Samba takes the share away from everyone who has it open, as after a change of its settings; it stays on offer. */
    fun closeShare() {
        val closing = ProcessBuilder("/usr/bin/docker", "exec", "ordo-test-servers", "smbcontrol", "all", "close-share", "data")
            .redirectErrorStream(true).start()
        val output = closing.inputStream.bufferedReader().readText()
        assertTrue(output, closing.waitFor() == 0)
        Thread.sleep(500)
    }

    override fun close() {
        plug.close()
        folder.deleteRecursively()
    }

    companion object {
        private const val HOST = "127.0.0.1"
        val KINDS = listOf("sftp", "smb", "webdav", "ftp")
    }

    /** Stands between the client and the server and can be pulled out in the middle of a transfer. */
    private class Plug(target: Int, private val isFtp: Boolean) {
        private val sockets = Collections.synchronizedList(mutableListOf<Socket>())
        private val server = listen(target, isFtp)
        val port = server.localPort

        @Volatile
        private var left = Long.MAX_VALUE

        private fun listen(target: Int, isFtpControl: Boolean): ServerSocket {
            val server = ServerSocket(0, 50, InetAddress.getByName(HOST))
            thread(isDaemon = true) {
                while (true) {
                    val near = try {
                        server.accept()
                    } catch (e: IOException) {
                        break
                    }
                    val far = Socket(HOST, target)
                    near.tcpNoDelay = true
                    far.tcpNoDelay = true
                    sockets += near
                    sockets += far
                    pump(near, far)
                    pump(far, near, isFtpControl)
                    // One transfer, one connection.
                    if (isFtp && !isFtpControl) server.close()
                }
            }
            return server
        }

        /** FTP sends every file through a connection of its own, to the port in this answer: that one gets a plug too. */
        private fun withPluggedDataPort(answer: String): String =
            PASSIVE_ANSWER.replace(answer) { match ->
                val (high, low) = match.destructured
                val port = listen(high.toInt() * 256 + low.toInt(), false).localPort
                "227 Entering Passive Mode (127,0,0,1,${port / 256},${port % 256})"
            }

        fun cutAfter(bytes: Long) {
            left = bytes
        }

        private fun pump(from: Socket, to: Socket, isFtpAnswers: Boolean = false) = thread(isDaemon = true) {
            val buffer = ByteArray(16 * 1024)
            try {
                while (true) {
                    val size = from.getInputStream().read(buffer)
                    if (size == -1) break
                    if (left != Long.MAX_VALUE) {
                        left -= size
                        if (left < 0) {
                            drop()
                            break
                        }
                    }
                    if (isFtpAnswers) {
                        val answer = withPluggedDataPort(String(buffer, 0, size, Charsets.ISO_8859_1))
                        to.getOutputStream().write(answer.toByteArray(Charsets.ISO_8859_1))
                    } else {
                        to.getOutputStream().write(buffer, 0, size)
                    }
                }
            } catch (e: IOException) {
                // The other side is gone.
            }
            runCatching { from.close() }
            runCatching { to.close() }
        }

        fun drop() {
            synchronized(sockets) {
                sockets.forEach { runCatching { it.close() } }
                sockets.clear()
            }
        }

        fun close() {
            server.close()
            drop()
        }

        private companion object {
            val PASSIVE_ANSWER = Regex("""227 [^(\r\n]*\(\d+,\d+,\d+,\d+,(\d+),(\d+)\)""")
        }
    }
}
