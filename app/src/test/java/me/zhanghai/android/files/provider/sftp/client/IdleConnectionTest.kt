/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.sftp.client

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.nio.ByteBuffer
import java.nio.channels.AsynchronousCloseException
import java.util.concurrent.TimeUnit
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleConnectionTest {
    private class TestPath(override val authority: Authority) : Client.Path {
        override val remotePath: String = "/"
        override fun resolve(other: String): Client.Path = this
    }

    @Suppress("UNCHECKED_CAST")
    private val clients = Client::class.java.getDeclaredField("clients")
        .apply { isAccessible = true }.get(Client) as MutableMap<Authority, Client.OpenedClient>

    @After
    fun tearDown() {
        clients.clear()
    }

    private fun opened(lastUsedNanos: Long, openFileCount: Int): Client.OpenedClient =
        Client.OpenedClient(mockk<SSHClient>(relaxed = true), mockk<SFTPClient>(relaxed = true)).apply {
            this.lastUsedNanos = lastUsedNanos
            this.openFileCount = openFileCount
        }

    @Test(timeout = 10_000)
    fun closesOnlyConnectionsIdleForFiveMinutesWithoutAnOpenFile() {
        val timeoutNanos = TimeUnit.MINUTES.toNanos(5)
        val now = 100 * timeoutNanos
        val idleAuthority = Authority("idle", 22, "user")
        val activeAuthority = Authority("active", 22, "user")
        val freshAuthority = Authority("fresh", 22, "user")
        val idle = opened(now - timeoutNanos, 0)
        val active = opened(now - 2 * timeoutNanos, 1)
        val fresh = opened(now - timeoutNanos + 1, 0)
        clients[idleAuthority] = idle
        clients[activeAuthority] = active
        clients[freshAuthority] = fresh

        Client.closeIdleClients(now)

        assertFalse(clients.containsKey(idleAuthority))
        assertTrue(clients.containsKey(activeAuthority))
        assertTrue(clients.containsKey(freshAuthority))
        verify { idle.sftp.close() }
        verify { idle.ssh.disconnect() }
        verify { idle.ssh.close() }
        verify(exactly = 0) { active.sftp.close() }
    }

    @Test(timeout = 10_000)
    fun theNextUseConnectsInsteadOfUsingTheClosedConnection() {
        val timeoutNanos = TimeUnit.MINUTES.toNanos(5)
        val now = 100 * timeoutNanos
        val authority = Authority("reconnect", 22, "user")
        clients[authority] = opened(now - timeoutNanos, 0)
        Client.closeIdleClients(now)
        var attempts = 0
        Client.authenticator = object : Authenticator {
            override fun getAuthentication(authority: Authority): Authentication? {
                ++attempts
                return null
            }
        }

        assertThrows(ClientException::class.java) { Client.lstat(TestPath(authority)) }

        assertEquals(1, attempts)
    }

    @Test(timeout = 10_000)
    fun closingAChannelReleasesTheConnectionEvenWhenTheServerRefuses() {
        val file = mockk<RemoteFile>(relaxed = true)
        every { file.close() } throws SFTPException(Response.StatusCode.FAILURE, "close failed")
        var releases = 0
        val channel = FileByteChannel(file, false) { ++releases }

        assertThrows(SFTPException::class.java) { channel.close() }

        assertEquals(1, releases)
    }

    @Test(timeout = 10_000)
    fun anInvalidHandleReleasesTheConnection() {
        val file = mockk<RemoteFile>(relaxed = true)
        every {
            file.write(any<Long>(), any<ByteArray>(), any<Int>(), any<Int>())
        } throws SFTPException(Response.StatusCode.INVALID_HANDLE, "invalid")
        var releases = 0
        val channel = FileByteChannel(file, false) { ++releases }

        assertThrows(AsynchronousCloseException::class.java) {
            channel.write(ByteBuffer.wrap(byteArrayOf(1)))
        }
        channel.close()

        assertEquals(1, releases)
    }
}
