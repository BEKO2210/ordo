/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ftpserver

import android.app.NotificationManager
import java.net.ServerSocket
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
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
