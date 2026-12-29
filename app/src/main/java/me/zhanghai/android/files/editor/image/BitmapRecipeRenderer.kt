/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import kotlin.math.abs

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
        // Full size: leading quarter turns and flips become one native transform, otherwise every output pixel of a
        // turned picture would read another source row through the small row cache below.
        val baked = if (requestedSize == null) bakeLeadingOrientation(bitmap, recipe.operations) else null
        val sourceBitmap = baked?.first ?: bitmap
        val renderRecipe = baked?.let { EditRecipe(it.second) } ?: recipe
        try {
            return renderPixels(BitmapSource(sourceBitmap, cacheAllPixels = requestedSize != null), renderRecipe,
                requestedSize, tileHeight, shouldCancel, onProgress, lutResolver, onMissingLut)
        } finally {
            if (sourceBitmap !== bitmap) sourceBitmap.recycle()
        }
    }

    /** Ends with its coroutine: what was swiped away is not worth seconds of computing, and holds its screen that long. */
    suspend fun renderWhileActive(bitmap: Bitmap, recipe: EditRecipe, lutResolver: LutResolver?): Bitmap {
        val context = currentCoroutineContext()
        return render(bitmap, recipe, shouldCancel = { !context.isActive }, lutResolver = lutResolver)
    }

    internal fun renderPixels(
        source: LinearPixelSource,
        recipe: EditRecipe,
        requestedSize: ImageSize? = null,
        tileHeight: Int = 64,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ): Bitmap {
        val outputSize = RecipeRenderer.outputSize(source.size, recipe, requestedSize)
        var output: Bitmap? = null
        var success = false
        try {
            val result = Bitmap.createBitmap(outputSize.width, outputSize.height, Bitmap.Config.ARGB_8888)
            output = result
            RecipeRenderer.renderTo(source, recipe, requestedSize, tileHeight, shouldCancel, onProgress,
                lutResolver, onMissingLut) { y, height, linear ->
                val colors = IntArray(outputSize.width * height)
                for (index in colors.indices) {
                    val offset = index * 4
                    colors[index] = ((linear[offset + 3].coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or
                        (linearToSrgbByte(linear[offset]) shl 16) or
                        (linearToSrgbByte(linear[offset + 1]) shl 8) or
                        linearToSrgbByte(linear[offset + 2])
                }
                result.setPixels(colors, 0, outputSize.width, 0, y, outputSize.width, height)
            }
            success = true
            return result
        } finally {
            if (!success) output?.recycle()
        }
    }

    /** Bakes EXIF orientation, writes deterministic pixels, copies common metadata, and resets orientation. */
    fun export(
        bitmap: Bitmap,
        recipe: EditRecipe,
        sourceFile: File,
        outputFiles: Sequence<File>,
        format: ImageExportFormat,
        sourceIsOriented: Boolean = false,
        jpegQuality: Int = 95,
        maxEdge: Int? = null,
        stripMetadata: Boolean = false,
        tileHeight: Int = 64,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ): File {
        require(jpegQuality in 0..100)
        val sourceExif = runCatching { ExifInterface(sourceFile) }.getOrNull()
        val orientationOperations = if (sourceIsOriented || sourceExif == null) emptyList() else {
            exifOrientationOperations(sourceExif.rotationDegrees, sourceExif.isFlipped)
        }
        val orientedRecipe = EditRecipe(orientationOperations + recipe.operations)
        // Full size first, as for Original: a requested size would cache the whole source and sample it bilinearly.
        val rendered = scaleToLongEdge(render(bitmap, orientedRecipe, tileHeight = tileHeight, shouldCancel = shouldCancel,
            onProgress = onProgress, lutResolver = lutResolver, onMissingLut = onMissingLut), maxEdge)
        try {
            return write(rendered, sourceExif, outputFiles, format, jpegQuality, stripMetadata)
        } finally {
            rendered.recycle()
        }
    }

    /**
     * Writes a finished, upright [bitmap] (an AI result) as a copy of [sourceFile], applying [stripMetadata] as in
     * [export], without rendering the pixels again.
     */
    fun write(
        bitmap: Bitmap, sourceFile: File, outputFiles: Sequence<File>, format: ImageExportFormat,
        stripMetadata: Boolean, jpegQuality: Int = 95, beforePublish: ((File, File) -> Unit)? = null
    ): File = write(bitmap, runCatching { ExifInterface(sourceFile) }.getOrNull(), outputFiles, format,
        jpegQuality, stripMetadata, beforePublish)

    /**
     * Until the picture is whole it has a name of its own. Returns the file it is in then: the first of [outputFiles] (see
     * [exportFiles]) whose name is free at that moment, so it never takes the place of another file, not of the original
     * either.
     */
    private fun write(
        rendered: Bitmap,
        sourceExif: ExifInterface?,
        outputFiles: Sequence<File>,
        format: ImageExportFormat,
        jpegQuality: Int,
        stripMetadata: Boolean,
        beforePublish: ((File, File) -> Unit)? = null
    ): File = withPartFile(outputFiles.first().absoluteFile.parentFile!!, format.extension) { part ->
        writeTo(part, rendered, sourceExif, format, jpegQuality, stripMetadata)
        part.sync()
        // Takes the name in one step, which only one can do, then gives it to the picture. A kill exactly in between leaves
        // an empty file: a smaller harm than a picture of another app that has the name since the last look.
        val file = outputFiles.first { it.createNewFile() }
        try {
            beforePublish?.invoke(part, file)
        } catch (e: Throwable) {
            if (file.isFile && file.length() == 0L && !file.delete()) e.addSuppressed(IOException("Cannot release $file"))
            throw e
        }
        if (!part.renameTo(file)) {
            // Some drivers for cards refuse to rename over a file, an empty one too: then the name is free for a moment.
            if (!file.isFile || file.length() != 0L || !file.delete() || !part.renameTo(file)) {
                throw IOException("Cannot write $file")
            }
        }
        // Before the record of the part name goes: after a power cut the picture may have that name again.
        LinuxCopyMove.syncDirectoryOf(file.path)
        file
    }

    private fun writeTo(
        outputFile: File,
        rendered: Bitmap,
        sourceExif: ExifInterface?,
        format: ImageExportFormat,
        jpegQuality: Int,
        stripMetadata: Boolean
    ) {
        val renderedWidth = rendered.width
        val renderedHeight = rendered.height
        FileOutputStream(outputFile).use { output ->
            val compressFormat = when (format) {
                ImageExportFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageExportFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageExportFormat.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    // Before Android 11 WEBP is lossy below quality 100.
                    @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                }
            }
            val quality = if (format == ImageExportFormat.PNG) 100 else jpegQuality
            check(rendered.compress(compressFormat, quality, output))
        }
        val outputExif = ExifInterface(outputFile)
        sourceExif?.let { exif ->
            EXIF_TAGS.filterNot { stripMetadata && it in LOCATION_AND_CAMERA_TAGS }
                .forEach { tag -> exif.getAttribute(tag)?.let { outputExif.setAttribute(tag, it) } }
        }
        outputExif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        outputExif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, renderedWidth.toString())
        outputExif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, renderedHeight.toString())
        outputExif.saveAttributes()
    }
}

/**
 * [bitmap] (recycled when replaced) with its long edge brought down to [maxEdge]. Halving with filtering first
 * averages every source pixel; one bilinear step from 8000 to 1080 px would skip most of them and alias.
 */
internal fun scaleToLongEdge(bitmap: Bitmap, maxEdge: Int?): Bitmap {
    val target = exportSizeFor(ImageSize(bitmap.width, bitmap.height), maxEdge) ?: return bitmap
    var current = bitmap
    while (current.width / 2 >= target.width && current.height / 2 >= target.height) {
        current = replaceScaled(current, current.width / 2, current.height / 2)
    }
    return replaceScaled(current, target.width, target.height)
}

private fun replaceScaled(bitmap: Bitmap, width: Int, height: Int): Bitmap {
    if (bitmap.width == width && bitmap.height == height) return bitmap
    return try {
        Bitmap.createScaledBitmap(bitmap, width, height, true)
    } finally {
        bitmap.recycle()
    }
}

private class BitmapSource(private val bitmap: Bitmap, cacheAllPixels: Boolean) : LinearPixelSource {
    override val size = ImageSize(bitmap.width, bitmap.height)
    private val pixels = if (cacheAllPixels) IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    } else null
    // A few rows, so bilinear straighten, which alternates between two rows per pixel, is not one JNI call per read.
    private val rows = Array(CACHED_ROWS) { IntArray(bitmap.width) }
    private val rowYs = IntArray(CACHED_ROWS) { -1 }
    private var nextRow = 0

    override fun read(x: Int, y: Int, destination: FloatArray) {
        val color = pixels?.get(y * bitmap.width + x) ?: run {
            var slot = rowYs.indexOf(y)
            if (slot < 0) {
                slot = nextRow
                nextRow = (nextRow + 1) % CACHED_ROWS
                bitmap.getPixels(rows[slot], 0, bitmap.width, 0, y, bitmap.width, 1)
                rowYs[slot] = y
            }
            rows[slot][x]
        }
        readColor(color, destination)
    }
}

internal fun readColor(color: Int, destination: FloatArray) {
    destination[0] = srgbByteToLinear((color ushr 16) and 0xff)
    destination[1] = srgbByteToLinear((color ushr 8) and 0xff)
    destination[2] = srgbByteToLinear(color and 0xff)
    destination[3] = ((color ushr 24) and 0xff) / 255f
}

private const val CACHED_ROWS = 4

/**
 * [bitmap] with the leading flips and quarter turns of [operations] applied, and the operations still to render.
 * Matches RecipeRenderer: a quarter turn is clockwise, a straighten angle runs after the turns of its operation.
 */
private fun bakeLeadingOrientation(
    bitmap: Bitmap,
    operations: List<EditOperation>
): Pair<Bitmap, List<EditOperation>>? {
    val matrix = Matrix()
    var count = 0
    var straighten: EditOperation? = null
    for (operation in operations) {
        when (operation) {
            is FlipOperation ->
                matrix.postScale(if (operation.horizontal) -1f else 1f, if (operation.vertical) -1f else 1f)
            is RotateOperation -> {
                matrix.postRotate(90f * Math.floorMod(operation.quarterTurns, 4))
                if (abs(operation.angleDegrees % 360f) > 0.000001f) straighten = operation.copy(quarterTurns = 0)
            }
            else -> break
        }
        count++
        if (straighten != null) break
    }
    if (count == 0) return null
    // Without filtering a right-angle transform copies pixels exactly; createBitmap moves the result to the origin.
    // The copy needs the picture's memory once more: without it, the slower per-pixel path still gives the result.
    val baked = if (matrix.isIdentity) bitmap else try {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, false)
    } catch (_: OutOfMemoryError) {
        return null
    }
    return baked to (listOfNotNull(straighten) + operations.drop(count))
}

internal fun exifOrientationOperations(rotationDegrees: Int, flipped: Boolean): List<EditOperation> = buildList {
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

/** What the "remove location and camera details" switch keeps out of the copy. */
private val LOCATION_AND_CAMERA_TAGS = EXIF_TAGS.filter { it.startsWith("GPS") } + listOf(
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_LENS_MAKE,
    ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH,
    ExifInterface.TAG_WHITE_BALANCE
)
