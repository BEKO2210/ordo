/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap

enum class ImageExportFormat { JPEG, PNG, WEBP }

internal val ImageExportFormat.extension: String
    get() = when (this) {
        ImageExportFormat.JPEG -> "jpg"
        ImageExportFormat.PNG -> "png"
        ImageExportFormat.WEBP -> "webp"
    }

/** The chosen format, but PNG for a [transparent] picture instead of JPEG, which would turn its clear parts black. */
internal fun ImageExportFormat.forPicture(transparent: Boolean): ImageExportFormat =
    if (this == ImageExportFormat.JPEG && transparent) ImageExportFormat.PNG else this

/** Whether any pixel is not fully opaque; a bitmap without an alpha channel is not read. */
internal fun Bitmap.hasTransparentPixel(): Boolean {
    if (!hasAlpha()) return false
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { it ushr 24 != 0xff }) return true
    }
    return false
}
