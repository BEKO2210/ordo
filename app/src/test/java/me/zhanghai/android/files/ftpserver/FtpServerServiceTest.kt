/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ftpserver

import android.app.NotificationManager
import android.app.Service
import android.os.Environment
import java.net.ServerSocket
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.apache.commons.net.ftp.FTPClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** The FTP notification exists exactly while the server starts or runs. */
@RunWith(RobolectricTestRunner::class)
class FtpServerServiceTest {
    private fun shownIds() =
        RuntimeEnvironment.getApplication().getSystemService(NotificationManager::class.java)
            .activeNotifications.map { it.id }

    private val state: FtpServerService.State?
        get() = FtpServerService.stateLiveData.value

    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun stoppingTheServerRemovesItsNotification() {
        Settings.FTP_SERVER_PORT.putValue(ServerSocket(0).use { it.localPort })
        val controller = Robolectric.buildService(FtpServerService::class.java).create()
        assertEquals(listOf(NotificationIds.FTP_SERVER), shownIds())
        idleMainUntil { state == FtpServerService.State.RUNNING }
        assertEquals(listOf(NotificationIds.FTP_SERVER), shownIds())

        controller.destroy()

        assertEquals(emptyList<Int>(), shownIds())
        idleMainUntil { state == FtpServerService.State.STOPPED }
        assertEquals(emptyList<Int>(), shownIds())
    }

    /** Whether the running server lets this user in. */
    private fun letsIn(username: String, password: String): Boolean =
        FTPClient().run {
            connect("127.0.0.1", Settings.FTP_SERVER_PORT.valueCompat)
            try {
                login(username, password)
            } finally {
                disconnect()
            }
        }

    private fun withRunningServer(block: () -> Unit) {
        Settings.FTP_SERVER_PORT.putValue(ServerSocket(0).use { it.localPort })
        val controller = Robolectric.buildService(FtpServerService::class.java).create()
        idleMainUntil { state == FtpServerService.State.RUNNING }
        try {
            block()
        } finally {
            controller.destroy()
            idleMainUntil { state == FtpServerService.State.STOPPED }
        }
    }

    @Test
    fun aFreshServerIsReadOnlyForDownloadAndMakesUpAPassword() {
        assertFalse(Settings.FTP_SERVER_ANONYMOUS_LOGIN.valueCompat)
        assertFalse(Settings.FTP_SERVER_WRITABLE.valueCompat)
        // Only the name: the storage in front of it is that of the test that touched Settings first.
        assertEquals(
            Environment.DIRECTORY_DOWNLOADS, Settings.FTP_SERVER_HOME_DIRECTORY.valueCompat.fileName.toString()
        )
        assertEquals("", Settings.FTP_SERVER_PASSWORD.valueCompat)

        withRunningServer {
            val username = Settings.FTP_SERVER_USERNAME.valueCompat
            val password = Settings.FTP_SERVER_PASSWORD.valueCompat
            assertEquals(12, password.length)
            assertTrue(letsIn(username, password))
            assertFalse(letsIn(username, ""))
            assertFalse(letsIn(FtpServerService.USERNAME_ANONYMOUS, ""))
        }
    }

    @Test
    fun aChosenPasswordStaysAndAnonymousLoginNeedsNone() {
        Settings.FTP_SERVER_PASSWORD.putValue("chosen")
        withRunningServer {
            assertEquals("chosen", Settings.FTP_SERVER_PASSWORD.valueCompat)
            assertTrue(letsIn(Settings.FTP_SERVER_USERNAME.valueCompat, "chosen"))
        }

        Settings.FTP_SERVER_ANONYMOUS_LOGIN.putValue(true)
        withRunningServer { assertTrue(letsIn(FtpServerService.USERNAME_ANONYMOUS, "")) }
    }

    @Test
    fun aServerWithAnEmptyPasswordDoesNotStart() {
        val server = FtpServer("ordo", "", 0, Settings.FTP_SERVER_HOME_DIRECTORY.valueCompat, false) { emptySet() }
        assertThrows(IllegalStateException::class.java) { server.start() }
    }

    /** Killed by the system, it stays off: nobody would know that the files are reachable again. */
    @Test
    fun aKilledServerDoesNotComeBackByItself() {
        val service = Robolectric.buildService(FtpServerService::class.java).get()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
    }

    @Test
    fun portInUseLeavesNoNotificationAndStopsTheService() {
        ServerSocket(0).use { taken ->
            Settings.FTP_SERVER_PORT.putValue(taken.localPort)
            val controller = Robolectric.buildService(FtpServerService::class.java).create()
            assertEquals(listOf(NotificationIds.FTP_SERVER), shownIds())

            idleMainUntil { shadowOf(controller.get()).isStoppedBySelf }

            assertEquals(FtpServerService.State.STOPPED, state)
            assertEquals(emptyList<Int>(), shownIds())
            // The system destroys it after stopSelf; the second removal must not throw.
            controller.destroy()
            assertEquals(emptyList<Int>(), shownIds())
        }
    }
}
