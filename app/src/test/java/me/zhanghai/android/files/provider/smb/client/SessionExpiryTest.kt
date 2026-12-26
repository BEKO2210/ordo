/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.smb.client

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java8.nio.file.FileSystemException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** smbj does not sign in again after the server expires a session: Ordo drops it instead. */
class SessionExpiryTest {
    private val authority = Authority("nas", Authority.DEFAULT_PORT, "user", null)

    @Suppress("UNCHECKED_CAST")
    private val sessions = Client::class.java.getDeclaredField("sessions")
        .apply { isAccessible = true }.get(Client) as MutableMap<Authority, Session>

    @Suppress("UNCHECKED_CAST")
    private val currentAuthority = Client::class.java.getDeclaredField("currentAuthority")
        .apply { isAccessible = true }.get(Client) as ThreadLocal<Authority>

    private fun error(status: NtStatus) =
        ClientException(SMBApiException(status.value, SMB2MessageCommandCode.SMB2_CREATE, null))

    @After
    fun tearDown() {
        sessions.clear()
        currentAuthority.remove()
    }

    @Test(timeout = 10_000)
    fun anExpiredSessionIsDroppedAndClosed() {
        for (status in listOf(
            NtStatus.STATUS_NETWORK_SESSION_EXPIRED, NtStatus.STATUS_USER_SESSION_DELETED, NtStatus.STATUS_NETWORK_NAME_DELETED
        )) {
            val session = mockk<Session>(relaxed = true)
            sessions[authority] = session
            currentAuthority.set(authority)
            val error = error(status).toFileSystemException("a.txt")
            assertFalse(sessions.containsKey(authority))
            verify { session.close() }
            // Neither gone nor forbidden: a job would skip the file, a player go on to the next song.
            assertEquals(FileSystemException::class.java, error.javaClass)
        }
    }

    @Test(timeout = 10_000)
    fun otherErrorsKeepTheSession() {
        val session = mockk<Session>(relaxed = true)
        sessions[authority] = session
        currentAuthority.set(authority)
        error(NtStatus.STATUS_ACCESS_DENIED)
        assertTrue(sessions.containsKey(authority))
    }

    /** After a lost connection smbj closes the shares first and counts as connected for minutes. */
    @Test(timeout = 10_000)
    fun aSessionWithAClosedShareIsDroppedAtOnce() {
        val session = mockk<Session>(relaxed = true)
        every { session.connection.isConnected } returns true
        every { session.connectShare("data") } returns mockk<DiskShare> { every { isConnected } returns false }
        sessions[authority] = session
        var signIns = 0
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority): String? = null.also { ++signIns }
        }

        assertThrows(ClientException::class.java) { Client.findDirectoryMembers(TestPath(authority)) }

        assertEquals("signs in again", 1, signIns)
        assertFalse(sessions.containsKey(authority))
        // Without waiting for the server's goodbye.
        verify { session.connection.close(true) }
        verify(exactly = 0) { session.close() }
    }

    /** Dropped by another thread, e.g. because the server was edited: the connection may carry another session. */
    @Test(timeout = 10_000)
    fun aSessionDroppedElsewhereDoesNotTakeTheConnectionAlong() {
        val healthy = mockk<Connection>(relaxed = true) { every { isConnected } returns true }
        val session = mockk<Session>(relaxed = true) { every { connection } returns healthy }
        every { session.connectShare("data") } answers {
            sessions -= authority
            mockk<DiskShare> { every { isConnected } returns false }
        }
        sessions[authority] = session
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority): String? = null
        }

        assertThrows(ClientException::class.java) { Client.findDirectoryMembers(TestPath(authority)) }

        verify(exactly = 0) { healthy.close(any()) }
    }

    private class TestPath(override val authority: Authority) : Client.Path {
        override val sharePath = Client.Path.SharePath("data", "")
        override fun resolve(other: String): Client.Path = this
    }

    @Test(timeout = 10_000)
    fun disconnectClosesTheSession() {
        val session = mockk<Session>(relaxed = true)
        sessions[authority] = session
        Client.disconnect(authority)
        assertFalse(sessions.containsKey(authority))
        verify { session.close() }
    }
}
