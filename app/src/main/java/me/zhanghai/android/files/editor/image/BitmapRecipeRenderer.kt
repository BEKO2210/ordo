/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/** Thin Android boundary around the platform-independent renderer. */
object BitmapRecipeRenderer {
    fun renderOriented(
        bitmap: Bitmap,
        recipe: EditRecipe,
        exif: ExifInterface,
        requestedSize: ImageSize? = null,
        shouldCancel: () -> Boolean = { false },
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ): Bitmap = render(
        bitmap,
        EditRecipe(exifOrientationOperations(exif.rotationDegrees, exif.isFlipped) + recipe.operations),
        requestedSize,
        shouldCancel = shouldCancel,
        lutResolver = lutResolver,
        onMissingLut = onMissingLut
    )

    fun render(
        bitmap: Bitmap,
        recipe: EditRecipe,
        requestedSize: ImageSize? = null,
        tileHeight: Int = 64,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ): Bitmap {
        // Preview geometry can traverse source rows out of order, so retain its screen-sized pixel block.
        // Full export keeps only one source row to avoid another 4096 x 4096 allocation.
        val source = BitmapSource(bitmap, cacheAllPixels = requestedSize != null)
        val outputSize = RecipeRenderer.outputSize(source.size, recipe, requestedSize)
        val output = Bitmap.createBitmap(outputSize.width, outputSize.height, Bitmap.Config.ARGB_8888)
        var success = false
        try {
            RecipeRenderer.renderTo(source, recipe, requestedSize, tileHeight, shouldCancel, onProgress,
                lutResolver, onMissingLut) { y, height, linear ->
                val colors = IntArray(outputSize.width * height)
                for (index in colors.indices) {
                    val offset = index * 4
                    colors[index] = ((linear[offset + 3].coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or
                        ((linearToSrgb(linear[offset]).coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 16) or
                        ((linearToSrgb(linear[offset + 1]).coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 8) or
                        (linearToSrgb(linear[offset + 2]).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                }
                output.setPixels(colors, 0, outputSize.width, 0, y, outputSize.width, height)
            }
            success = true
            return output
        } finally {
            if (!success) output.recycle()
        }
    }

    /** Bakes EXIF orientation, writes deterministic pixels, copies common metadata, and resets orientation. */
    fun export(
        bitmap: Bitmap,
        recipe: EditRecipe,
        sourceFile: File,
        outputFile: File,
        format: ImageExportFormat,
        sourceIsOriented: Boolean = false,
        jpegQuality: Int = 95,
        tileHeight: Int = 64,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ) {
        require(jpegQuality in 0..100)
        require(sourceFile.canonicalFile != outputFile.canonicalFile) { "Export must not replace the original" }
        val sourceExif = runCatching { ExifInterface(sourceFile) }.getOrNull()
        val orientationOperations = if (sourceIsOriented || sourceExif == null) emptyList() else {
            exifOrientationOperations(sourceExif.rotationDegrees, sourceExif.isFlipped)
        }
        val orientedRecipe = EditRecipe(orientationOperations + recipe.operations)
        val rendered = render(bitmap, orientedRecipe, tileHeight = tileHeight, shouldCancel = shouldCancel,
            onProgress = onProgress, lutResolver = lutResolver, onMissingLut = onMissingLut)
        val renderedWidth = rendered.width
        val renderedHeight = rendered.height
        try {
            FileOutputStream(outputFile).use { output ->
                val compressFormat = if (format == ImageExportFormat.JPEG) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
                check(rendered.compress(compressFormat, if (format == ImageExportFormat.JPEG) jpegQuality else 100, output))
            }
        } finally {
            rendered.recycle()
        }
        val outputExif = ExifInterface(outputFile)
        sourceExif?.let { exif ->
            EXIF_TAGS.forEach { tag -> exif.getAttribute(tag)?.let { outputExif.setAttribute(tag, it) } }
        }
        outputExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        outputExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, renderedWidth.toString())
        outputExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, renderedHeight.toString())
        outputExif.saveAttributes()
    }
}

private class BitmapSource(private val bitmap: Bitmap, cacheAllPixels: Boolean) : LinearPixelSource {
    override val size = ImageSize(bitmap.width, bitmap.height)
    private val pixels = if (cacheAllPixels) IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    } else null
    private val row = IntArray(bitmap.width)
    private var rowY = -1

    override fun read(x: Int, y: Int, destination: FloatArray) {
        val color = pixels?.get(y * bitmap.width + x) ?: run {
            if (y != rowY) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                rowY = y
            }
            row[x]
        }
        destination[0] = srgbToLinear(((color ushr 16) and 0xff) / 255f)
        destination[1] = srgbToLinear(((color ushr 8) and 0xff) / 255f)
        destination[2] = srgbToLinear((color and 0xff) / 255f)
        destination[3] = ((color ushr 24) and 0xff) / 255f
    }
}

private fun exifOrientationOperations(rotationDegrees: Int, flipped: Boolean): List<EditOperation> = buildList {
    if (flipped) add(FlipOperation(horizontal = true))
    val quarterTurns = ((rotationDegrees / 90) % 4 + 4) % 4
    if (quarterTurns != 0) add(RotateOperation(quarterTurns = quarterTurns))
}

private val EXIF_TAGS = listOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST,
    ExifInterface.TAG_COPYRIGHT, ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_USER_COMMENT,
    ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE,
    ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_LENS_MAKE,
    ExifInterface.TAG_LENS_MODEL
)
