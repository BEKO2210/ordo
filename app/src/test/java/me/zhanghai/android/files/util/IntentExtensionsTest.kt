/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class IntentExtensionsTest {
    private val contentUri = Uri.parse("content://test/files/a.jpg")

    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun sendStreamSetsReadGrantAndClipData() {
        val intent = contentUri.createSendStreamIntent(MimeType("image/jpeg"))

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(intent.clipData)
        assertEquals(contentUri, intent.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun sendMultipleStreamsSetReadGrantAndClipData() {
        val uris = listOf(contentUri, Uri.parse("content://test/files/b.jpg"))
        val intent = uris.createSendStreamIntent(listOf(MimeType("image/jpeg"), MimeType("image/jpeg")))

        assertEquals(Intent.ACTION_SEND_MULTIPLE, intent.action)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(2, intent.clipData!!.itemCount)
    }

    @Test
    fun captureImageSetsGrantsClipDataAndOutputExtra() {
        val intent = contentUri.createCaptureImage()

        assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, intent.action)
        @Suppress("DEPRECATION")
        assertEquals(contentUri, intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT))
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertNotNull(intent.clipData)
        assertEquals(contentUri, intent.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun chooserKeepsExplicitGrantsOnTheTargetSendIntent() {
        val send = contentUri.createSendStreamIntent(MimeType.ANY)
        val chooser = send.withChooser()

        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val target = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertTrue(target.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(target.clipData)
    }
}