/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.analysis

import android.view.ViewGroup
import android.widget.ImageView
import coil.request.ImageRequest
import coil.size.Scale
import coil.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * A row's thumbnail is asked for at the size of its tile. Coil alone asks for the whole picture when the view's
 * scale type is CENTER, and a 48 MP photo is then too large to draw (Play Vitals, RecordingCanvas.throwIfCannotDraw).
 */
@RunWith(RobolectricTestRunner::class)
class AnalysisThumbnailSizeTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun centeredTile() = ImageView(context).apply {
        layoutParams = ViewGroup.LayoutParams(120, 120)
        scaleType = ImageView.ScaleType.CENTER
    }

    private fun request(view: ImageView, configure: ImageRequest.Builder.() -> Unit = {}): ImageRequest =
        ImageRequest.Builder(context).data("photo.jpg").target(view).apply(configure).build()

    @Test
    fun thumbnailIsAskedForAtTheTileSize() = runBlocking {
        val view = centeredTile()
        val request = request(view) { tileSize(view) }
        assertEquals(Size(120, 120), request.sizeResolver.size())
        assertEquals(Scale.FILL, request.scale)
    }

    // Why tileSize is needed. If a newer Coil stops doing this, the test says so.
    @Test
    fun coilAloneAsksForTheWholePictureOnACenteredView() = runBlocking {
        assertEquals(Size.ORIGINAL, request(centeredTile()).sizeResolver.size())
    }
}
