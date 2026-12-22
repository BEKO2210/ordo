/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Application
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import coil.Coil
import coil.ImageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import coil.request.CachePolicy
import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GalleryThumbnailTest {
    private val context by lazy {
        ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Material3)
    }

    @Before
    fun setImageLoader() {
        Coil.setImageLoader(
            ImageLoader.Builder(RuntimeEnvironment.getApplication())
                .allowHardware(false)
                .build()
        )
    }

    @Test
    fun loadingAndErrorDrawablesAreDistinct() {
        val loading = galleryThumbnailLoadingDrawable(context)
        val failed = galleryThumbnailErrorDrawable(context)
        assertTrue(loading is ColorDrawable)
        assertTrue(failed is GalleryThumbnailErrorDrawable)
        assertEquals((loading as ColorDrawable).color, galleryThumbnailSurfaceColor(context))
        assertFalse(loading === failed)
    }

    @Test
    fun errorDrawableCentresTheBrokenImageGlyph() {
        val drawable = galleryThumbnailErrorDrawable(context) as GalleryThumbnailErrorDrawable
        drawable.setBounds(0, 0, 200, 200)
        val glyph = drawable.glyph.bounds
        assertEquals(100, glyph.centerX())
        assertEquals(100, glyph.centerY())
        assertTrue(glyph.width() in 1..200)
    }

    @Test
    fun missingFileEndsInAnErrorResultWithTheErrorDrawable() {
        // Robolectric's BitmapFactory decodes any bytes, so a corrupt file cannot fail here; a missing file does.
        val file = File("/nonexistent/gallery-missing.jpg")
        val error = galleryThumbnailErrorDrawable(context)
        val request = ImageRequest.Builder(context)
            .data(file)
            .size(64, 64)
            .error(error)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = GlobalScope.async(Dispatchers.Default) { Coil.imageLoader(context).execute(request) }
        idleMainUntil { result.isCompleted }
        val errorResult = runBlocking { result.await() } as ErrorResult
        assertTrue(errorResult.drawable === error)
    }

    // A content URI as in the gallery, not "media": Robolectric fakes that provider (Coil turns a file URI into a File, which the tile's fetcher is not asked for).
    private fun execute(file: File?, load: (Int, Int) -> android.graphics.Bitmap?): coil.request.ImageResult {
        val uri = android.net.Uri.parse("content://ordo.test/images/${nextId++}")
        if (file != null) {
            org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().contentResolver)
                .registerInputStream(uri, file.inputStream())
        }
        val request = ImageRequest.Builder(context)
            .data(uri)
            .size(64, 64)
            .fetcherFactory(coil.fetch.Fetcher.Factory<android.net.Uri> { _, options, _ ->
                GalleryThumbnailFetcher(options) { width, height, _ -> load(width, height) }
            })
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = GlobalScope.async(Dispatchers.Default) { Coil.imageLoader(context).execute(request) }
        idleMainUntil { result.isCompleted }
        return runBlocking { result.await() }
    }

    private var nextId = 1

    private fun pngFile(): File = File.createTempFile("gallery", ".png").apply {
        deleteOnExit()
        outputStream().use {
            android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun aTileTakesTheSystemThumbnailInsteadOfDecodingTheFile() {
        val thumbnail = android.graphics.Bitmap.createBitmap(128, 96, android.graphics.Bitmap.Config.ARGB_8888)
        var asked: Pair<Int, Int>? = null
        // Nothing behind the URI: only the thumbnail can have made this picture.
        val result = execute(null) { width, height ->
            asked = width to height
            thumbnail
        } as coil.request.SuccessResult

        assertTrue((result.drawable as android.graphics.drawable.BitmapDrawable).bitmap === thumbnail)
        // Twice the tile: Android fits the picture into the box, the tile is filled.
        assertEquals(128 to 128, asked)
    }

    @Test
    fun withoutASystemThumbnailTheFileIsDecodedAsBefore() {
        val result = execute(pngFile()) { _, _ -> null }

        assertTrue((result as? ErrorResult)?.throwable?.stackTraceToString(), result is coil.request.SuccessResult)
    }

    @Test
    fun aThumbnailTooSmallForTheTileGivesWayToTheFile() {
        val small = android.graphics.Bitmap.createBitmap(128, 40, android.graphics.Bitmap.Config.ARGB_8888)
        val result = execute(pngFile()) { _, _ -> small } as coil.request.SuccessResult

        assertFalse((result.drawable as android.graphics.drawable.BitmapDrawable).bitmap === small)
    }

    @Test
    fun aChangedFileGetsANewThumbnailKey() {
        val image = GalleryImage("content://media/external/images/media/7", "a.jpg", "image/jpeg", 1000, 50, sizeBytes = 300)

        assertEquals(galleryThumbnailBaseKey(image), galleryThumbnailBaseKey(image.copy()))
        // Overwritten in place: the date taken stays, time or size change.
        assertFalse(galleryThumbnailBaseKey(image) == galleryThumbnailBaseKey(image.copy(dateModifiedSeconds = 51)))
        assertFalse(galleryThumbnailBaseKey(image) == galleryThumbnailBaseKey(image.copy(sizeBytes = 301)))
    }

    @Test
    fun unavailableDescriptionIsLocalised() {
        assertEquals(
            context.getString(R.string.gallery_thumbnail_unavailable),
            galleryThumbnailUnavailableDescription(context)
        )
        assertTrue(galleryThumbnailUnavailableDescription(context).isNotBlank())
        assertEquals(
            "Photo, ${galleryThumbnailUnavailableDescription(context)}",
            galleryThumbnailUnavailableContentDescription(context, "Photo")
        )
    }
}
