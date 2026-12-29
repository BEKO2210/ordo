/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import android.widget.ImageView
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class FocusCropImageViewTest {
    private val context by lazy { ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Material3) }

    private fun picture(width: Int, height: Int) =
        BitmapDrawable(context.resources, Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))

    private fun mapped(view: FocusCropImageView, x: Float, y: Float): List<Float> =
        floatArrayOf(x, y).also { view.imageMatrix.mapPoints(it) }.toList()

    @Test
    fun placeholderThumbnailFullDecodeErrorAndNextPhotoDoNotKeepAnOldMatrix() {
        val view = FocusCropImageView(context)
        view.layout(0, 0, 100, 100)
        view.focusCropEnabled = true
        view.setImageDrawable(ColorDrawable(Color.GRAY))
        assertEquals(ImageView.ScaleType.FIT_XY, view.scaleType)
        assertTrue(view.imageMatrix.isIdentity)

        val thumbnail = picture(100, 300)
        view.setImageDrawable(thumbnail)
        assertEquals(ImageView.ScaleType.MATRIX, view.scaleType)
        assertEquals(listOf(50f, 50f), mapped(view, thumbnail.intrinsicWidth / 2f, thumbnail.intrinsicHeight / 3f))
        val full = picture(200, 600)
        view.setImageDrawable(full)
        assertEquals(listOf(50f, 50f), mapped(view, full.intrinsicWidth / 2f, full.intrinsicHeight / 3f))

        view.setImageDrawable(ColorDrawable(Color.RED))
        assertEquals(ImageView.ScaleType.FIT_XY, view.scaleType)
        assertTrue(view.imageMatrix.isIdentity)
        val landscape = picture(300, 100)
        view.setImageDrawable(landscape)
        assertEquals(listOf(50f, 50f), mapped(view, landscape.intrinsicWidth / 2f, landscape.intrinsicHeight / 2f))
        view.layout(0, 0, 200, 100)
        assertEquals(listOf(100f, 50f), mapped(view, landscape.intrinsicWidth / 2f, landscape.intrinsicHeight / 2f))
    }

    @Test
    fun drawableChangingSizeWithoutBeingReplacedUpdatesBeforeDrawing() {
        var imageWidth = 100
        var imageHeight = 300
        val drawable = object : ColorDrawable(Color.BLUE) {
            override fun getIntrinsicWidth() = imageWidth
            override fun getIntrinsicHeight() = imageHeight
        }
        val view = FocusCropImageView(context)
        view.layout(0, 0, 100, 100)
        view.focusCropEnabled = true
        view.setImageDrawable(drawable)
        imageWidth = 300
        imageHeight = 100
        view.draw(Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)))
        assertEquals(listOf(50f, 50f), mapped(view, 150f, 50f))
    }

    @Test
    fun crossfadeFromASizelessPlaceholderKeepsTheSameFocusThroughCompletion() {
        val view = FocusCropImageView(context)
        view.layout(0, 0, 100, 100)
        view.focusCropEnabled = true
        val photo = picture(100, 300)
        val fade = coil.drawable.CrossfadeDrawable(
            ColorDrawable(Color.GRAY), photo, preferExactIntrinsicSize = true
        )
        view.setImageDrawable(fade)
        assertEquals(listOf(50f, 50f), mapped(view, photo.intrinsicWidth / 2f, photo.intrinsicHeight / 3f))
        fade.start()
        fade.stop()
        view.draw(Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)))
        assertEquals(listOf(50f, 50f), mapped(view, photo.intrinsicWidth / 2f, photo.intrinsicHeight / 3f))
    }

    @Test
    fun disabledFocusLeavesClassicScaleTypesAlone() {
        val view = FocusCropImageView(context)
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.layout(0, 0, 100, 100)
        view.setImageDrawable(picture(100, 300))
        assertEquals(ImageView.ScaleType.CENTER_CROP, view.scaleType)
    }
}
