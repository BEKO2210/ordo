/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.provider.ftp.FtpPath
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConnectionPoolTest {
    private val accepted = AtomicInteger()
    @Volatile
    private var password: String? = "password"

    @Test(timeout = 30_000)
    fun aServerWithoutMfmtKeepsItsPooledConnection() = withServer { path ->
        assertThrows(IOException::class.java) {
            Client.setLastModifiedTime(path, Instant.EPOCH)
        }
        Client.createDirectory(path)
        assertEquals(1, accepted.get())
    }

    /** The connection was in use while its server was removed (#620): put back, it would open the server without a password. */
    @Test(timeout = 30_000)
    fun aConnectionOfARemovedServerIsNotUsedAgain() = withServer(onCommand = { if (it == "MKD") password = null }) { path ->
        Client.createDirectory(path)
        assertThrows(IOException::class.java) { Client.createDirectory(path) }
        assertEquals(1, accepted.get())
    }

    private fun withServer(onCommand: (String) -> Unit = {}, block: (FtpPath) -> Unit) {
        ServerSocket(0, 5, InetAddress.getLoopbackAddress()).use { server ->
            val acceptor = thread(isDaemon = true) {
                while (!server.isClosed) {
                    runCatching { server.accept() }.getOrNull()?.let { control ->
                        accepted.incrementAndGet()
                        thread(isDaemon = true) { serve(control, onCommand) }
                    }
                }
            }
            val authority = Authority(
                Protocol.FTP, "127.0.0.1", server.localPort, "user", Mode.PASSIVE, "UTF-8"
            )
            Client.authenticator = object : Authenticator {
                override fun getPassword(authority: Authority) = password
            }
            val path = FtpFileSystemProvider.getOrNewFileSystem(authority).getPath("/folder") as FtpPath
            try {
                block(path)
            } finally {
                Client.disconnect(authority)
                server.close()
                acceptor.join(1_000)
            }
        }
    }

    private fun serve(control: Socket, onCommand: (String) -> Unit) {
        control.use {
            val output = it.getOutputStream()
            fun send(line: String) = output.write("$line\r\n".toByteArray())
            send("220 Ready")
            for (line in it.getInputStream().bufferedReader().lineSequence()) {
                onCommand(line.substringBefore(' ').uppercase())
                when (line.substringBefore(' ').uppercase()) {
                    "USER" -> send("331 Password")
                    "PASS" -> send("230 Welcome")
                    "FEAT" -> send("211-Features\r\n REST STREAM\r\n211 End")
                    "MKD" -> send("257 Made")
                    "QUIT" -> {
                        send("221 Bye")
                        break
                    }
                    else -> send("200 OK")
                }
            }
        }
    }
}
