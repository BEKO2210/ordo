/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import me.zhanghai.android.files.provider.ftp.FtpPath
import org.apache.commons.net.ftp.FTPClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/**
 * A server whose answer comes after the client gave up waiting. If that connection were used again, every later command
 * would read the answer of the one before it: a delete the server refused would count as done.
 */
class LateReplyTest {
    private val timeouts = mutableMapOf<String, Int>()

    /** Waits a fraction of a second where Ordo waits a minute. */
    private inner class ImpatientClient : FTPClient() {
        override fun setConnectTimeout(timeout: Int) {
            timeouts["connect"] = timeout
            super.setConnectTimeout(timeout)
        }

        override fun setDefaultTimeout(timeout: Int) {
            timeouts["default"] = timeout
            super.setDefaultTimeout(WAIT_MILLIS)
        }

        @Deprecated("Deprecated in Java")
        override fun setDataTimeout(timeout: Int) {
            timeouts["data"] = timeout
            @Suppress("DEPRECATION")
            super.setDataTimeout(WAIT_MILLIS)
        }
    }

    @Before
    fun setUp() {
        mockkObject(Protocol.FTP)
        every { Protocol.FTP.createClient } returns { ImpatientClient() }
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority) = "password"
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /** The first answer that starts with [lateReply] comes too late; deleting is always refused. */
    private fun withServer(lateReply: String, endOfDownload: String = "226 Done", block: (Client.Path) -> Unit) {
        val loopback = InetAddress.getLoopbackAddress()
        val wasLate = AtomicBoolean()
        ServerSocket(0, 5, loopback).use { server ->
            fun serve(control: Socket) = control.use {
                ServerSocket(0, 1, loopback).use { dataServer ->
                    val output = control.getOutputStream()
                    fun send(line: String) {
                        if (line.startsWith(lateReply) && wasLate.compareAndSet(false, true)) Thread.sleep(3L * WAIT_MILLIS)
                        output.write("$line\r\n".toByteArray())
                    }
                    send("220 Ready")
                    for (line in control.getInputStream().bufferedReader().lineSequence()) {
                        when (line.substringBefore(' ').uppercase()) {
                            "USER" -> send("331 Password")
                            "PASS" -> send("230 Welcome")
                            "FEAT" -> send("211-Features\r\n REST STREAM\r\n211 End")
                            "PASV" -> dataServer.localPort.let { send("227 Passive (127,0,0,1,${it / 256},${it % 256})") }
                            "RETR" -> {
                                send("150 Here it comes")
                                dataServer.accept().use { it.getOutputStream().write(ByteArray(10)) }
                                send(endOfDownload)
                            }
                            "STOR" -> {
                                send("150 Go on")
                                dataServer.accept().use { it.getInputStream().readBytes() }
                                send("226 Done")
                            }
                            "MKD" -> send("257 Made")
                            "DELE" -> send("550 Not allowed")
                            else -> send("200 OK")
                        }
                    }
                }
            }
            thread { runCatching { while (true) server.accept().let { thread { runCatching { serve(it) } } } } }
            val path = mockk<FtpPath>(relaxed = true)
            every { path.authority } returns
                Authority(Protocol.FTP, "127.0.0.1", server.localPort, "user", Mode.PASSIVE, "UTF-8")
            every { path.remotePath } returns "/file"
            block(path)
        }
    }

    private fun assertDeleteIsRefused(path: Client.Path) {
        Thread.sleep(4L * WAIT_MILLIS) // the late answer is there by now
        val refused = assertThrows(NegativeReplyCodeException::class.java) { Client.deleteFile(path) }
        assertEquals("550 Not allowed", refused.message!!.trim())
    }

    @Test(timeout = 30_000)
    fun afterALateEndOfAChannelReadTheNextCommandGetsItsOwnAnswer() {
        withServer("226") { path ->
            Client.openByteChannel(path, false).use { channel ->
                assertThrows(IOException::class.java) { channel.read(ByteBuffer.allocate(10)) }
            }
            assertDeleteIsRefused(path)
        }
    }

    /** Some servers answer a transfer that was closed early twice. */
    @Test(timeout = 30_000)
    fun afterTwoAnswersToOneDownloadTheNextCommandGetsItsOwnAnswer() {
        withServer("never", "426 Closed early\r\n226 Done") { path ->
            Client.openByteChannel(path, false).use { channel ->
                assertThrows(IOException::class.java) { channel.read(ByteBuffer.allocate(10)) }
            }
            assertDeleteIsRefused(path)
        }
    }

    @Test(timeout = 30_000)
    fun afterALateEndOfAChannelWriteTheNextCommandGetsItsOwnAnswer() {
        withServer("226") { path ->
            assertThrows(IOException::class.java) {
                Client.openByteChannel(path, false).use { it.write(ByteBuffer.wrap(ByteArray(10))) }
            }
            assertDeleteIsRefused(path)
        }
    }

    @Test(timeout = 30_000)
    fun afterALateStartOfADownloadTheNextCommandGetsItsOwnAnswer() {
        withServer("227") { path ->
            assertThrows(IOException::class.java) { Client.retrieveFile(path) }
            assertDeleteIsRefused(path)
        }
    }

    @Test(timeout = 30_000)
    fun afterALateStartOfAnUploadTheNextCommandGetsItsOwnAnswer() {
        withServer("227") { path ->
            assertThrows(IOException::class.java) { Client.storeFile(path) }
            assertDeleteIsRefused(path)
        }
    }

    @Test(timeout = 30_000)
    fun afterALateAnswerToACommandTheNextOneGetsItsOwn() {
        withServer("257") { path ->
            assertThrows(IOException::class.java) { Client.createDirectory(path) }
            assertDeleteIsRefused(path)
        }
    }

    @Test(timeout = 30_000)
    fun noWaitIsEndless() {
        withServer("never") { path ->
            assertThrows(NegativeReplyCodeException::class.java) { Client.deleteFile(path) }
        }
        assertEquals(mapOf("connect" to 15_000, "default" to 60_000, "data" to 60_000), timeouts)
    }

    private companion object {
        const val WAIT_MILLIS = 300
    }
}
