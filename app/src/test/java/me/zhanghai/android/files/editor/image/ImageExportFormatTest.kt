/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageExportFormatTest {
    @Test fun extensionsMatchEverySelectableFormat() {
        assertEquals("jpg", ImageExportFormat.JPEG.extension)
        assertEquals("png", ImageExportFormat.PNG.extension)
        assertEquals("webp", ImageExportFormat.WEBP.extension)
    }

    @Test fun onlyJpegGivesWayToTransparency() {
        assertEquals(ImageExportFormat.PNG, ImageExportFormat.JPEG.forPicture(transparent = true))
        assertEquals(ImageExportFormat.JPEG, ImageExportFormat.JPEG.forPicture(transparent = false))
        assertEquals(ImageExportFormat.WEBP, ImageExportFormat.WEBP.forPicture(transparent = true))
        assertEquals(ImageExportFormat.PNG, ImageExportFormat.PNG.forPicture(transparent = false))
    }
}
