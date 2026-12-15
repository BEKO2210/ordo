/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.picture

import android.util.Size
import android.view.View
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * The picture format button while Ordo's picture pass runs: Media3 then reports no video size, so PlayerView alone kept
 * its frame at the whole view in all three formats (A15, Tab S9, 15.12.2026). A 1280 × 720 film, a 1080 × 2340 screen.
 */
@RunWith(RobolectricTestRunner::class)
class VideoPictureFrameTest {
    private val view = PlayerView(RuntimeEnvironment.getApplication())
    private val content: View = view.findViewById(androidx.media3.ui.R.id.exo_content_frame)

    @Test
    fun fitFillAndStretchShapeThePictureDifferently() {
        // Fit: the frame takes the film's shape, the surface follows it.
        assertEquals(Triple(1080, 607, null), shape(AspectRatioFrameLayout.RESIZE_MODE_FIT))
        // Fill: the frame covers the screen, the sides are cut.
        assertEquals(Triple(4160, 2340, null), shape(AspectRatioFrameLayout.RESIZE_MODE_ZOOM))
        // Stretch: the frame is the screen, the surface's buffer keeps the film's shape and the screen stretches it.
        assertEquals(Triple(1080, 2340, Size(1080, 608)), shape(AspectRatioFrameLayout.RESIZE_MODE_FILL))
        // And back to Fit: the buffer follows the layout again.
        assertEquals(Triple(1080, 607, null), shape(AspectRatioFrameLayout.RESIZE_MODE_FIT))
    }

    private fun shape(mode: Int): Triple<Int, Int, Size?> {
        view.resizeMode = mode
        layout()
        val buffer = VideoPicture.shapeFrame(view, 1280, 720)
        layout()
        return Triple(content.measuredWidth, content.measuredHeight, buffer)
    }

    private fun layout() {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 2340)
    }
}
