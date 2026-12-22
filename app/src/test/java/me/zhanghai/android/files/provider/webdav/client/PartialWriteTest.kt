/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.webdav.client

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.testing.useRobolectricApplication
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Apache takes a PUT as a piece only with "Content-Range", and writes a piece into the file as it is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PartialWriteTest {
    private var content = "old content, longer than the new one".toByteArray()

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange -> exchange.use { answer(it) } }
        start()
    }

    private fun HttpExchange.use(block: (HttpExchange) -> Unit) = try {
        block(this)
    } finally {
        close()
    }

    private fun answer(exchange: HttpExchange) {
        val body = exchange.requestBody.readBytes()
        exchange.responseHeaders["Server"] = "Apache/2.4"
        when (exchange.requestMethod) {
            "OPTIONS" -> {
                exchange.responseHeaders["DAV"] = listOf("1,2", "<http://apache.org/dav/propset/fs/1>")
                exchange.sendResponseHeaders(200, -1)
            }
            "PUT" -> {
                val range = exchange.requestHeaders.getFirst("Content-Range")
                if (range == null) {
                    content = body
                } else {
                    val start = range.removePrefix("bytes ").substringBefore('-').toInt()
                    content = content.copyOf(maxOf(content.size, start + body.size))
                    body.copyInto(content, start)
                }
                exchange.sendResponseHeaders(204, -1)
            }
            "PROPFIND" -> {
                val xml = """<?xml version="1.0"?><D:multistatus xmlns:D="DAV:"><D:response><D:href>/file</D:href>
                    <D:propstat><D:prop><D:getcontentlength>${content.size}</D:getcontentlength></D:prop>
                    <D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>""".toByteArray()
                exchange.responseHeaders["Content-Type"] = "application/xml; charset=utf-8"
                exchange.sendResponseHeaders(207, xml.size.toLong())
                exchange.responseBody.write(xml)
            }
            else -> exchange.sendResponseHeaders(405, -1)
        }
    }

    @After
    fun tearDown() = server.stop(0)

    @Test(timeout = 30_000)
    fun everyPieceArrivesAndNothingOfTheOldFileStays() {
        useRobolectricApplication()
        Client.authenticator = object : Authenticator {
            override fun getAuthentication(authority: Authority): Authentication = NoneAuthentication
        }
        val path = mockk<WebDavPath>(relaxed = true)
        every { path.authority } returns Authority(Protocol.DAV, "127.0.0.1", server.address.port, "")
        every { path.url } returns "http://127.0.0.1:${server.address.port}/file".toHttpUrl()
        Client.openByteChannel(path, false, truncate = true).use { channel ->
            channel.write(ByteBuffer.wrap("first ".toByteArray()))
            channel.write(ByteBuffer.wrap("second ".toByteArray()))
            channel.write(ByteBuffer.wrap("third".toByteArray()))
        }
        assertEquals("first second third", content.decodeToString())
    }
}
