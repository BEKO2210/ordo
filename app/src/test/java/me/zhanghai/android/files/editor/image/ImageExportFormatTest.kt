/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageExportFormatTest {
    @Test
    fun pngStaysPng() {
        val header = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val format = imageExportFormat(header)
        assertEquals(ImageExportFormat.PNG, format)
        assertEquals("png", format.extension)
    }

    @Test
    fun otherInputFormatsBecomeJpeg() {
        listOf(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()),
            byteArrayOf(0, 0, 0, 12, 0x66, 0x74, 0x79, 0x70, 0x61, 0x76, 0x69, 0x66),
            byteArrayOf(0xFF.toByte(), 0x0A)
        ).forEach { header ->
            val format = imageExportFormat(header)
            assertEquals(ImageExportFormat.JPEG, format)
            assertEquals("jpg", format.extension)
        }
    }

    @Test(timeout = 10_000)
    fun aTransparentPictureBecomesPngWhateverItsFormat() {
        val webp = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50)
        assertEquals(ImageExportFormat.PNG, imageExportFormat(webp, transparent = true))
        assertEquals(ImageExportFormat.JPEG, imageExportFormat(webp, transparent = false))
    }
}
