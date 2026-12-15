/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.picture

import android.view.View
import androidx.media3.common.util.Size
import androidx.media3.effect.Presentation
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(1080 to 607, shape(AspectRatioFrameLayout.RESIZE_MODE_FIT))
        // Fill: the frame covers the screen, the sides are cut.
        assertEquals(4160 to 2340, shape(AspectRatioFrameLayout.RESIZE_MODE_ZOOM))
        // Stretch: the frame is the screen and the pass stretches the picture over it (below).
        assertEquals(1080 to 2340, shape(AspectRatioFrameLayout.RESIZE_MODE_FILL))
        assertEquals(1080 to 607, shape(AspectRatioFrameLayout.RESIZE_MODE_FIT))
    }

    @Test
    fun onlyStretchStretchesInThePass() {
        val stretch = VideoPicture.stretchEffect(AspectRatioFrameLayout.RESIZE_MODE_FILL, 1080, 2340) as Presentation
        // Media3's last copy fits this into the 1080 × 2340 surface one to one: no black bars left.
        assertEquals(Size(1080, 2340), stretch.configure(1280, 720))
        assertNull(VideoPicture.stretchEffect(AspectRatioFrameLayout.RESIZE_MODE_FIT, 1080, 607))
        assertNull(VideoPicture.stretchEffect(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, 1080, 2340))
    }

    private fun shape(mode: Int): Pair<Int, Int> {
        view.resizeMode = mode
        layout()
        VideoPicture.shapeFrame(view, 1280, 720)
        layout()
        return content.measuredWidth to content.measuredHeight
    }

    private fun layout() {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 2340)
    }
}
