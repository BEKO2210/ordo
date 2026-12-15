/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.picture

import android.graphics.Matrix
import androidx.media3.common.util.Size
import androidx.media3.effect.Presentation
import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The picture format button while Ordo's picture pass runs: Media3 then reports no video size and the surface fills the
 * view, so the pass draws the format itself (A15, Tab S9, 15.12.2026). A 1280 × 720 film on a 1080 × 2340 surface.
 */
@RunWith(RobolectricTestRunner::class)
class VideoPictureFrameTest {
    @Test
    fun fitLeavesThePictureToMedia3sLastCopy() {
        assertNull(VideoPicture.formatEffect(AspectRatioFrameLayout.RESIZE_MODE_FIT, 1080, 2340))
    }

    @Test
    fun fillCropsTheSides() {
        // 16:9 into 1080:2340: the picture is drawn 3.85 times its width-fitted size across, the sides fall away.
        assertEquals(3.85f, scaleX(AspectRatioFrameLayout.RESIZE_MODE_ZOOM), 0.01f)
    }

    @Test
    fun stretchFillsTheSurfaceUnscaled() {
        assertEquals(1f, scaleX(AspectRatioFrameLayout.RESIZE_MODE_FILL), 0.001f)
    }

    /** Fills the whole surface (nothing left for Media3's fitting copy) with this horizontal scale. */
    private fun scaleX(mode: Int): Float {
        val effect = VideoPicture.formatEffect(mode, 1080, 2340) as Presentation
        assertEquals(Size(1080, 2340), effect.configure(1280, 720))
        val values = FloatArray(9).also(effect.getMatrix(0)::getValues)
        assertEquals(1f, values[Matrix.MSCALE_Y], 0.001f)
        return values[Matrix.MSCALE_X]
    }
}
