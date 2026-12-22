/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.concurrent.thread
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.JvmTestFileSystems
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.ftp.FtpPath
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A server that stops in the middle of a file closes the data connection, which reads like the end of the file. */
class AbortedTransferTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(300_000) { it.toByte() }

    // The journal lives in app storage, which a plain JVM test does not have.
    @Before
    fun setUp() {
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns null
        every { replaceJournal } returns null
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority) = "password"
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /** Serves one client; RETR sends the first [sentSize] bytes of [content] and then answers [reply]. */
    private fun withServer(sentSize: Int, reply: String, block: (Client.Path) -> Unit) {
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            ServerSocket(0, 1, loopback).use { dataServer ->
                val session = thread {
                    runCatching {
                        server.accept().use { control ->
                            val output = control.getOutputStream()
                            fun send(line: String) = output.write("$line\r\n".toByteArray())
                            send("220 Ready")
                            for (line in control.getInputStream().bufferedReader().lineSequence()) {
                                when (line.substringBefore(' ').uppercase()) {
                                    "USER" -> send("331 Password")
                                    "PASS" -> send("230 Welcome")
                                    "FEAT" -> send("211-Features\r\n REST STREAM\r\n211 End")
                                    "PASV" -> dataServer.localPort.let {
                                        send("227 Passive (127,0,0,1,${it / 256},${it % 256})")
                                    }
                                    "RETR" -> {
                                        send("150 Here it comes")
                                        // A client that has seen enough closes its end; the session goes on.
                                        runCatching {
                                            dataServer.accept().use { it.getOutputStream().write(content, 0, sentSize) }
                                        }
                                        send(reply)
                                    }
                                    else -> send("200 OK")
                                }
                            }
                        }
                    }
                }
                val path = mockk<FtpPath>(relaxed = true)
                every { path.authority } returns
                    Authority(Protocol.FTP, "127.0.0.1", server.localPort, "user", Mode.PASSIVE, "UTF-8")
                every { path.remotePath } returns "/file"
                block(path)
                server.close()
                session.interrupt()
            }
        }
    }

    /** Moves a file whose bytes come from the server to another file system. */
    private fun move(sentSize: Int, reply: String): Pair<File, File> {
        val source = folder.newFile().apply { writeBytes(content) }
        val target = File(folder.newFolder(), "file")
        withServer(sentSize, reply) { path ->
            val sourceFileSystem = JvmTestFileSystems.newFileSystem()
            sourceFileSystem.testProvider.openInput = { Client.retrieveFile(path) }
            val move = {
                ForeignCopyMove.move(
                    sourceFileSystem.getPath(source.path), JvmTestFileSystems.newFileSystem().getPath(target.path)
                )
            }
            if (sentSize == content.size && reply.startsWith("2")) {
                move()
            } else {
                assertThrows(IOException::class.java) { move() }
            }
        }
        return source to target
    }

    @Test(timeout = 20_000)
    fun aMoveWithAnAbortedDownloadKeepsTheSourceAndLeavesNoHalfFile() {
        for (reply in listOf("426 Transfer aborted", "451 Local error", "226 Done")) {
            val (source, target) = move(100_000, reply)
            assertArrayEquals(reply, content, source.readBytes())
            assertEquals(reply, emptyList<String>(), target.parentFile!!.list()!!.toList())
        }
    }

    @Test(timeout = 20_000)
    fun aCompleteDownloadIsMoved() {
        val (source, target) = move(content.size, "226 Done")
        assertFalse(source.exists())
        assertArrayEquals(content, target.readBytes())
    }

    /** Pictures are often closed before their end; the server then reports an abort that means nothing. */
    @Test(timeout = 20_000)
    fun closingADownloadEarlyIsNoError() {
        withServer(content.size, "426 Transfer aborted") { path ->
            Client.retrieveFile(path).use { assertEquals(0, it.read()) }
        }
    }

    /** Else the text editor would load half a file and save it as the whole. */
    @Test(timeout = 20_000)
    fun aChannelDoesNotTakeAnAbortForTheEndOfTheFile() {
        withServer(100, "426 Transfer aborted") { path ->
            Client.openByteChannel(path, false).use { channel ->
                assertThrows(IOException::class.java) { channel.read(ByteBuffer.allocate(1_000)) }
            }
        }
        withServer(100, "226 Done") { path ->
            Client.openByteChannel(path, false).use { channel ->
                assertTrue(channel.read(ByteBuffer.allocate(1_000)) > 0)
            }
        }
    }
}
