/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

enum class ImageExportFormat { JPEG, PNG }

internal val ImageExportFormat.extension: String
    get() = if (this == ImageExportFormat.PNG) "png" else "jpg"

/** PNG stays lossless; every other decoded editor source is exported as broadly compatible JPEG. */
internal fun imageExportFormat(header: ByteArray): ImageExportFormat =
    if (header.size >= PNG_SIGNATURE.size && PNG_SIGNATURE.indices.all { header[it] == PNG_SIGNATURE[it] }) {
        ImageExportFormat.PNG
    } else {
        ImageExportFormat.JPEG
    }

private val PNG_SIGNATURE = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
)
