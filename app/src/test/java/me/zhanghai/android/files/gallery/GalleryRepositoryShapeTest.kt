/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import me.zhanghai.android.files.coil.RecipeThumbnailInfo
import me.zhanghai.android.files.coil.RecipeThumbnailRevision
import me.zhanghai.android.files.editor.image.CropOperation
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ImageSize
import me.zhanghai.android.files.editor.image.RotateOperation
import me.zhanghai.android.files.editor.image.UnknownOperation
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 28, 35])
class GalleryRepositoryShapeTest {
    class Media : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
            queries++
            requested = projection!!.toList()
            val columns = projection.filterNot { it in missing }.toTypedArray()
            return MatrixCursor(columns).apply {
                rows.forEachIndexed { index, shape ->
                    addRow(columns.map { column ->
                        when (column) {
                            "_id" -> index + 1
                            "_display_name" -> "$index.jpg"
                            "mime_type" -> "image/jpeg"
                            "datetaken", "date_modified", "_size" -> 1L
                            "width" -> shape[0]
                            "height" -> shape[1]
                            "orientation" -> shape[2]
                            else -> null
                        }
                    })
                }
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

        companion object {
            var rows = emptyList<List<Int?>>()
            var missing = emptySet<String>()
            var requested = emptyList<String>()
            var queries = 0
        }
    }

    @Before
    fun setUp() {
        useRobolectricApplication()
        Media.missing = emptySet()
        Media.queries = 0
        Robolectric.buildContentProvider(Media::class.java).create("media")
    }

    private fun load() = GalleryRepository(RuntimeEnvironment.getApplication()).load().map { ImageSize(it.width, it.height) }

    @Test
    fun dimensionsAndQuarterTurnsComeFromTheSingleExistingQuery() {
        Media.rows = listOf(0, 90, 180, 270).map { listOf(400, 300, it) }
        assertEquals(listOf(ImageSize(400, 300), ImageSize(300, 400), ImageSize(400, 300), ImageSize(300, 400)), load())
        assertEquals(1, Media.queries)
        assertTrue(Media.requested.containsAll(listOf(MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT, MediaStore.Images.Media.ORIENTATION)))
    }

    @Test
    fun nullZeroAndMissingDimensionsAreUnknown() {
        Media.rows = listOf(listOf(null, 300, 90), listOf(400, 0, 0), listOf(-1, 200, 0))
        assertEquals(List(3) { ImageSize(0, 0) }, load())
        Media.rows = listOf(listOf(400, 300, 90))
        Media.missing = setOf("width", "height", "orientation")
        assertEquals(listOf(ImageSize(0, 0)), load())
        Media.missing = setOf("orientation")
        assertEquals(listOf(ImageSize(400, 300)), load())
    }

    @Test
    fun savedCropAndRotationUseTheRenderersGeometry() {
        val revision = RecipeThumbnailRevision("shape", 1)
        val recipe = EditRecipe(listOf(CropOperation(0f, 0f, 0.5f, 1f), RotateOperation(quarterTurns = 1)))
        assertEquals(ImageSize(300, 200), galleryImageSize(400, 300, 0, RecipeThumbnailInfo(recipe, revision)))
        assertEquals(ImageSize(400, 150), galleryImageSize(400, 300, 90, RecipeThumbnailInfo(recipe, revision)))
        assertEquals(ImageSize(0, 0), galleryImageSize(0, 300, 90, RecipeThumbnailInfo(recipe, revision)))
        assertEquals(ImageSize(0, 0), galleryImageSize(400, 300, 0, RecipeThumbnailInfo(null, revision)))
        val future = EditRecipe(listOf(UnknownOperation("future", "{}")))
        assertEquals(ImageSize(0, 0), galleryImageSize(400, 300, 0, RecipeThumbnailInfo(future, revision)))
        val oversized = EditRecipe(listOf(RotateOperation(angleDegrees = 45f, cropToFit = false)))
        assertEquals(ImageSize(0, 0), galleryImageSize(Int.MAX_VALUE, Int.MAX_VALUE, 0, RecipeThumbnailInfo(oversized, revision)))
    }
}
