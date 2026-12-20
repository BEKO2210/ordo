/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MediaStoreThumbnailTest {
    private val megabyte = 1024 * 1024L

    @Test
    fun onlyLargePhotosOnAndroid10AndLaterTakeTheSystemThumbnail() {
        assertTrue(MediaStoreThumbnail.isImageThumbnailUsable(Build.VERSION_CODES.Q, "image/jpeg", megabyte))
        assertTrue(MediaStoreThumbnail.isImageThumbnailUsable(Build.VERSION_CODES.Q, "image/heic", 5 * megabyte))
        assertFalse(MediaStoreThumbnail.isImageThumbnailUsable(Build.VERSION_CODES.P, "image/jpeg", megabyte))
        // Android's thumbnails are JPEGs: a PNG would lose its transparency.
        assertFalse(MediaStoreThumbnail.isImageThumbnailUsable(Build.VERSION_CODES.Q, "image/png", megabyte))
        assertFalse(MediaStoreThumbnail.isImageThumbnailUsable(Build.VERSION_CODES.Q, "image/jpeg", megabyte - 1))
    }

    @Test
    fun aFileChangedSinceItWasIndexedIsDecodedItself() {
        val file = File.createTempFile("changed", ".jpg").apply { deleteOnExit() }
        val indexedSeconds = file.lastModified() / 1000 - 10

        assertNull(
            MediaStoreThumbnail.loadImage(
                RuntimeEnvironment.getApplication(), Uri.parse("content://media/external/images/media/1"),
                "image/jpeg", megabyte, indexedSeconds, file.path, 64, 64, CancellationSignal()
            )
        )
    }

    @Test
    fun aProviderWithoutAThumbnailMeansDecodeTheFile() {
        assertNull(
            MediaStoreThumbnail.loadImage(
                RuntimeEnvironment.getApplication(), Uri.parse("content://media/external/images/media/1"),
                "image/jpeg", megabyte, 0, null, 64, 64, CancellationSignal()
            )
        )
    }
}
