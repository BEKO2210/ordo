/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.IOException
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

enum class ImageExportSize(val maxEdge: Int?) {
    ORIGINAL(null), EDGE_4096(4096), EDGE_2048(2048), EDGE_1080(1080)
}

data class ImageExportOptions(
    /** null: Automatic, see [forPicture]. */
    val format: ImageExportFormat? = null,
    val size: ImageExportSize = ImageExportSize.ORIGINAL,
    /** Location and camera details leave the copy; date, author and description stay. */
    val stripMetadata: Boolean = true
)

object ImageExportOptionsStore {
    fun read(): ImageExportOptions = decodeImageExportOptions(
        Settings.IMAGE_EXPORT_FORMAT.valueCompat,
        Settings.IMAGE_EXPORT_SIZE.valueCompat,
        Settings.IMAGE_EXPORT_STRIP_METADATA.valueCompat
    )

    fun write(options: ImageExportOptions) {
        Settings.IMAGE_EXPORT_FORMAT.putValue(options.format?.name ?: AUTOMATIC)
        Settings.IMAGE_EXPORT_SIZE.putValue(options.size.name)
        Settings.IMAGE_EXPORT_STRIP_METADATA.putValue(options.stripMetadata)
    }
}

private const val AUTOMATIC = "AUTO"

internal fun decodeImageExportOptions(format: String, size: String, stripMetadata: Boolean) = ImageExportOptions(
    enumValues<ImageExportFormat>().firstOrNull { it.name == format },
    enumValues<ImageExportSize>().firstOrNull { it.name == size } ?: ImageExportSize.ORIGINAL,
    stripMetadata
)

/** [size] with its long edge brought down to [maxEdge], or null when it already fits: never upscaled. */
internal fun exportSizeFor(size: ImageSize, maxEdge: Int?): ImageSize? {
    val longEdge = maxOf(size.width, size.height)
    if (maxEdge == null || longEdge <= maxEdge) return null
    fun scaled(edge: Int) = if (edge == longEdge) maxEdge else maxOf(1, ((edge.toLong() * maxEdge + longEdge / 2) / longEdge).toInt())
    return ImageSize(scaled(size.width), scaled(size.height))
}

/** Above this a full-size export is refused: source and result would each take about 400 MB of memory. */
internal const val EXPORT_FULL_SIZE_MAX_PIXELS = 100_000_000L

/** A picture too large to export at full size: a smaller export size works. */
class ExportTooLargeException : IOException("Picture too large to export at full size")

/**
 * The power-of-two decode step for exporting [size] with [maxEdge]: the largest that keeps the long edge at least
 * [maxEdge], so the export still scales down with filtering. Full size above [EXPORT_FULL_SIZE_MAX_PIXELS] is refused.
 */
@Throws(ExportTooLargeException::class)
internal fun exportSampleSize(size: ImageSize, maxEdge: Int?): Int {
    if (maxEdge == null) {
        if (size.width.toLong() * size.height > EXPORT_FULL_SIZE_MAX_PIXELS) throw ExportTooLargeException()
        return 1
    }
    val longEdge = maxOf(size.width, size.height)
    var sample = 1
    while (longEdge / (sample * 2) >= maxEdge) sample *= 2
    return sample
}
