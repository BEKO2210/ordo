/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import java.io.IOException
import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** How long a song or film waits for its server; RealServerPlaybackTest plays through a real break. */
@RunWith(RobolectricTestRunner::class)
class ServerRetryPolicyTest {
    private var retries = 60
    private val policy = ServerRetryPolicy { retries }

    private fun delay(uri: String, error: IOException, count: Int): Long = policy.getRetryDelayMsFor(
        LoadErrorInfo(LoadEventInfo(1, DataSpec(Uri.parse(uri)), 0), MediaLoadData(C.DATA_TYPE_MEDIA), error, count)
    )

    @Test
    fun aServerIsAskedForMinutesOnceTheMusicWasHeard() {
        assertEquals(60, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
        assertEquals(5_000, delay("smb://nas/a.mp3", IOException("Connection reset"), 60))
        retries = 0
        assertEquals(3, policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }

    @Test
    fun aLocalFileKeepsMedia3sTries() {
        assertNotEquals(C.TIME_UNSET, delay("file:///sdcard/a.mp3", IOException("I/O error"), 3))
        assertEquals(C.TIME_UNSET, delay("file:///sdcard/a.mp3", IOException("I/O error"), 4))
    }

    @Test
    fun whatIsGoneOrRefusedIsNotAskedForAgain() {
        for (error in listOf(NoSuchFileException("a.mp3"), AccessDeniedException("a.mp3"))) {
            for (uri in listOf("sftp://nas/a.mp3", "file:///sdcard/a.mp3")) {
                assertEquals(C.TIME_UNSET, delay(uri, error, 1))
                val wrapped = DataSourceException(error, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
                assertEquals(C.TIME_UNSET, delay(uri, wrapped, 1))
            }
        }
    }
}
