/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.exifinterface.media.ExifInterface
import coil.Coil
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.NoJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The path "Export a copy" and the viewer's Share of the edit both take: every dialog choice reaches the file. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class ExportEditedPictureTest {
    @get:Rule val noJournal = NoJournal()
    @get:Rule val folder = TemporaryFolder()

    private val application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setImageLoader() {
        Coil.setImageLoader(ImageLoader.Builder(application).allowHardware(false).build())
    }

    /** A 1200 × 800 camera JPEG with location, camera and date. */
    private fun photo(name: String) = File(folder.root, name).also { file ->
        val colors = IntArray(1200 * 800) { (0xff shl 24) or ((it % 251) shl 16) or ((it % 241) shl 8) or (it % 239) }
        file.outputStream().use { Bitmap.createBitmap(colors, 1200, 800, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_MAKE, "Ordo Camera")
            setAttribute(ExifInterface.TAG_MODEL, "A15")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:15 10:00:00")
            setLatLong(52.52, 13.405)
            saveAttributes()
        }
    }

    private fun export(
        source: File,
        options: ImageExportOptions,
        recipe: EditRecipe = EditRecipe(listOf(ExposureOperation(.2f))),
        onProgress: (Float) -> Unit = {}
    ): File {
        // Coil hands back on the main thread: run off it and turn the looper until the export is done.
        val result = GlobalScope.async(Dispatchers.Default) {
            exportEditedPicture(
                application, source, recipe, LutStore(File(folder.root, "luts")),
                options, output = { extension -> exportFiles(folder.root, source.nameWithoutExtension, extension) },
                onProgress = onProgress
            )
        }
        idleMainUntil { result.isCompleted }
        return runBlocking { result.await() }
    }

    @Test
    fun formatSizeAndMetadataChoicesReachTheWrittenFile() {
        data class Case(val options: ImageExportOptions, val name: String, val mimeType: String, val size: Pair<Int, Int>)
        listOf(
            Case(ImageExportOptions(ImageExportFormat.WEBP, ImageExportSize.EDGE_1080, true), "webp-bearbeitet.webp", "image/webp", 1080 to 720),
            Case(ImageExportOptions(ImageExportFormat.JPEG, ImageExportSize.ORIGINAL, false), "jpeg-bearbeitet.jpg", "image/jpeg", 1200 to 800),
            // Never upscaled: 4096 leaves the 1200 px picture as it is.
            Case(ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.EDGE_4096, true), "png-bearbeitet.png", "image/png", 1200 to 800),
            // Automatic makes a JPEG of a JPEG.
            Case(ImageExportOptions(null, ImageExportSize.EDGE_2048, false), "auto-bearbeitet.jpg", "image/jpeg", 1200 to 800)
        ).forEach { case ->
            val written = export(photo("${case.name.substringBefore('-')}.jpg"), case.options)
            assertEquals(case.name, written.name)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeFile(written.path, this) }
            assertEquals(case.name, case.mimeType, bounds.outMimeType)
            assertEquals(case.name, case.size, bounds.outWidth to bounds.outHeight)
            val exif = ExifInterface(written)
            if (case.options.stripMetadata) {
                assertNull(case.name, exif.latLong)
                assertNull(case.name, exif.getAttribute(ExifInterface.TAG_MAKE))
                assertNull(case.name, exif.getAttribute(ExifInterface.TAG_MODEL))
            } else {
                assertEquals(case.name, 52.52, exif.latLong!![0], .001)
                assertEquals(case.name, "Ordo Camera", exif.getAttribute(ExifInterface.TAG_MAKE))
            }
            // The date stays either way.
            assertEquals(case.name, "2026:12:15 10:00:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        }
    }

    @Test
    fun aFullSizeExportOfAHugePictureIsRefusedBeforeDecodingAndWritesNoFile() {
        // A small PNG claiming 12000 × 9000 (108 MP) in its header: only that size is read before the refusal.
        val huge = File(folder.root, "huge.png").apply {
            val bytes = java.io.ByteArrayOutputStream().also {
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
            }.toByteArray()
            java.nio.ByteBuffer.wrap(bytes).putInt(16, 12000).putInt(20, 9000)
                .putInt(29, java.util.zip.CRC32().apply { update(bytes, 12, 17) }.value.toInt())
            writeBytes(bytes)
        }

        val refused = runCatching { export(huge, ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.ORIGINAL, true)) }

        assertEquals(ExportTooLargeException::class.java, refused.exceptionOrNull()?.javaClass)
        assertEquals(listOf("huge.png"), folder.root.list()!!.filter { it.startsWith("huge") })
    }

    @Test
    fun anOriginalExportOfAHugeFallbackPictureIsRefusedAndWritesNoFile() {
        val huge = File(folder.root, "huge.jxl").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0x0A, 0x01))
        }
        val decoded = Bitmap.createBitmap(4096, 1, Bitmap.Config.ARGB_8888)
        Coil.setImageLoader(
            ImageLoader.Builder(application).allowHardware(false).components {
                add(object : Decoder.Factory {
                    override fun create(
                        result: SourceResult,
                        options: Options,
                        imageLoader: ImageLoader
                    ): Decoder = object : Decoder {
                        override suspend fun decode(): DecodeResult =
                            DecodeResult(BitmapDrawable(options.context.resources, decoded), true)
                    }
                })
            }.build()
        )

        val refused = runCatching { export(huge, ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.ORIGINAL, true)) }

        assertEquals(ExportTooLargeException::class.java, refused.exceptionOrNull()?.javaClass)
        assertEquals(listOf("huge.jxl"), folder.root.list()!!.filter { it.startsWith("huge") })
    }

    /** Whatever somebody has put under the name meanwhile, an empty file too, is not the export's to delete. */
    @Test
    fun aFailedExportDeletesNobodyElsesFile() {
        val target = File(folder.root, "photo-bearbeitet.jpg")
        for (content in listOf("somebody else's", "")) {
            assertThrows(IllegalStateException::class.java) {
                export(photo("photo.jpg"), ImageExportOptions()) {
                    target.writeText(content)
                    throw IllegalStateException("stopped")
                }
            }
            assertEquals(content, target.readText())
        }
    }

    @Test
    fun croppedExportsContainNeitherTheOriginalThumbnailNorTheRecipe() {
        val source = File(folder.root, "thumbnail.jpg")
        val bitmap = Bitmap.createBitmap(32, 16, Bitmap.Config.ARGB_8888)
        val jpeg = java.io.ByteArrayOutputStream().also {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        bitmap.recycle()
        val tiff = java.nio.ByteBuffer.allocate(68 + jpeg.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put('I'.code.toByte()); put('I'.code.toByte()); putShort(42); putInt(8)
            // An empty first directory would end the reading before the one with the thumbnail.
            putShort(1); putShort(0x112); putShort(3); putInt(1); putInt(1); putInt(26)
            putShort(3)
            putShort(0x103); putShort(3); putInt(1); putInt(6)
            putShort(0x201); putShort(4); putInt(1); putInt(68)
            putShort(0x202); putShort(4); putInt(1); putInt(jpeg.size)
            putInt(0); put(jpeg)
        }.array()
        val exif = byteArrayOf(69, 120, 105, 102, 0, 0) + tiff
        source.outputStream().use { output ->
            output.write(jpeg, 0, 2)
            output.write(byteArrayOf(0xff.toByte(), 0xe1.toByte(), ((exif.size + 2) shr 8).toByte(), (exif.size + 2).toByte()))
            output.write(exif)
            output.write(jpeg, 2, jpeg.size - 2)
        }
        val recipe = EditRecipe(listOf(CropOperation(0f, 0f, .5f, 1f)))
        EditRecipeStore(File(folder.root, "recipes").toPath()).save(source.toPath(), recipe)
        ExifInterface(source).apply {
            setAttribute(ExifInterface.TAG_XMP, "<recipe>private original preview</recipe>")
            saveAttributes()
        }
        assertTrue(ExifInterface(source).hasThumbnail())
        assertTrue(ExifInterface(source).thumbnail!!.isNotEmpty())
        for (format in ImageExportFormat.entries) for (strip in listOf(false, true)) {
            val written = export(source, ImageExportOptions(format, stripMetadata = strip), recipe)
            val exportedExif = ExifInterface(written)
            assertFalse(exportedExif.hasThumbnail())
            assertNull(exportedExif.thumbnail)
            assertNull(exportedExif.getAttribute(ExifInterface.TAG_XMP))
            assertFalse(File(written.path + EditRecipeStore.SUFFIX).exists())
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeFile(written.path, this) }
            assertEquals(16 to 16, bounds.outWidth to bounds.outHeight)
        }
        assertTrue(ExifInterface(source).hasThumbnail())
        assertEquals(recipe, EditRecipeStore(File(folder.root, "recipes").toPath()).load(source.toPath())!!.recipe)
    }
}
