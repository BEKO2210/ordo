/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import java.io.File
import java.io.IOException
import java8.nio.channels.SeekableByteChannel
import me.zhanghai.android.files.provider.archive.archiver.BytesChannel
import me.zhanghai.android.files.provider.common.JvmTestFileSystems
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Another app wrote into a file of Ordo's and closed it. For a file on a server the close is where the upload fails,
 * and the other app cannot be told any more: the user is.
 */
@RunWith(RobolectricTestRunner::class)
class FileProviderWriteBackTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    private class FailingClose(private val channel: BytesChannel = BytesChannel()) : SeekableByteChannel by channel {
        override fun close() = throw IOException("Connection reset")
    }

    @Test
    fun aCloseThatFailsIsReportedOnce() {
        val failures = mutableListOf<IOException>()
        val callback = FileProvider.ChannelCallback(FailingClose()) { failures += it }
        callback.onRelease()
        callback.onRelease()
        assertEquals(listOf("Connection reset"), failures.map { it.message })
    }

    /** The WebDAV client reports a refused upload with an exception that is no IOException. */
    @Test
    fun aCloseThatFailsInAnotherWayIsReportedToo() {
        val failures = mutableListOf<IOException>()
        val channel = object : SeekableByteChannel by BytesChannel() {
            override fun close() = throw IllegalStateException("HTTP 507 Insufficient Storage")
        }
        FileProvider.ChannelCallback(channel) { failures += it }.onRelease()
        assertEquals(listOf("HTTP 507 Insufficient Storage"), failures.map { it.message })
    }

    @Test
    fun aCloseThatWorksReportsNothing() {
        val failures = mutableListOf<IOException>()
        FileProvider.ChannelCallback(BytesChannel()) { failures += it }.onRelease()
        assertEquals(emptyList<IOException>(), failures)
    }

    @Test
    fun theNoticeNamesTheFile() {
        val path = JvmTestFileSystems.path(File("/storage/server/report.odt"))
        FileProvider().notifyWriteBackFailed(context, path, IOException("Connection reset"))
        val manager = context.getSystemService(NotificationManager::class.java)
        val posted = manager.activeNotifications.single().notification
        val text = posted.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertTrue(text, "report.odt" in text)
        assertEquals(0, posted.flags and Notification.FLAG_ONGOING_EVENT)
    }
}
