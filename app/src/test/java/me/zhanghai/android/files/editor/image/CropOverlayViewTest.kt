/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.RectF
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.widget.FrameLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CropOverlayViewTest {
    private lateinit var view: CropOverlayView
    private val finals = mutableListOf<NormalizedCrop>()
    private val interim = mutableListOf<NormalizedCrop>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Immersive)
        view = CropOverlayView(context)
        FrameLayout(context).addView(view)
        view.layout(0, 0, 1000, 1000)
        view.imageBounds = RectF(100f, 100f, 900f, 900f)
        view.crop = NormalizedCrop(0.25f, 0.25f, 0.75f, 0.75f)
        view.onCropChanged = { crop, final ->
            if (final) finals += crop else interim += crop
        }
    }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float, after: Long) {
            val event = MotionEvent.obtain(down, down + after, action, x, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY, 0)
        for (step in 1..8) {
            send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / 8, fromY + (toY - fromY) * step / 8, step * 8L)
        }
        send(MotionEvent.ACTION_UP, toX, toY, 80)
    }

    @Test
    fun eachEdgeResizesTheFrame() {
        drag(500f, 300f, 500f, 260f)
        assertTrue(finals.last().top < 0.25f)

        drag(700f, 500f, 740f, 500f)
        assertTrue(finals.last().right > 0.75f)

        drag(500f, 700f, 500f, 740f)
        assertTrue(finals.last().bottom > 0.75f)

        drag(300f, 500f, 260f, 500f)
        assertTrue(finals.last().left < 0.25f)
    }

    @Test
    fun draggingInsideMovesTheFrameWithoutResizing() {
        val before = view.crop
        drag(500f, 500f, 560f, 560f)
        val after = finals.last()
        val widthBefore = before.right - before.left
        val heightBefore = before.bottom - before.top
        assertEquals(widthBefore, after.right - after.left, 0.001f)
        assertEquals(heightBefore, after.bottom - after.top, 0.001f)
        assertNotEquals(before.left, after.left)
    }

    @Test
    fun cornersCannotShrinkBelowMinimumSide() {
        drag(700f, 700f, 350f, 350f)
        val crop = finals.last()
        assertTrue(crop.right - crop.left >= MINIMUM_CROP_SIDE - 0.001f)
        assertTrue(crop.bottom - crop.top >= MINIMUM_CROP_SIDE - 0.001f)
    }

    @Test
    fun aLockedRatioEdgeKeepsAspect() {
        view.lockedAspect = 1f
        drag(500f, 700f, 500f, 660f)
        val crop = finals.last()
        val pixelRatio = (crop.right - crop.left) / (crop.bottom - crop.top)
        assertEquals(1f, pixelRatio, 0.05f)
    }

    @Test
    fun cornersWinOverEdgesWhereBothMatch() {
        drag(300f, 300f, 270f, 270f)
        val corner = finals.last()
        assertTrue(corner.left < 0.25f - 0.01f)
        assertTrue(corner.top < 0.25f - 0.01f)

        view.crop = NormalizedCrop(0.25f, 0.25f, 0.75f, 0.75f)
        finals.clear()
        drag(500f, 300f, 500f, 270f)
        val edge = finals.last()
        assertEquals(0.25f, edge.left, 0.02f)
        assertTrue(edge.top < 0.25f)
    }

    @Test
    fun aFrameAlongTheLeftEdgeGetsGestureExclusionRects() {
        view.crop = NormalizedCrop(0f, 0.25f, 0.5f, 0.75f)
        view.imageBounds = RectF(0f, 0f, 1000f, 1000f)
        view.layout(0, 0, 1000, 1000)
        assertTrue(view.systemGestureExclusionRectsForTest.isNotEmpty())
    }

    @Test
    fun oneDragProducesOneFinalCallback() {
        drag(250f, 250f, 220f, 220f)
        assertEquals(1, finals.size)
        assertTrue(interim.isNotEmpty())
    }

    @Test
    fun hidingClearsGestureExclusion() {
        view.crop = NormalizedCrop(0f, 0.25f, 0.5f, 0.75f)
        view.imageBounds = RectF(0f, 0f, 1000f, 1000f)
        assertTrue(view.systemGestureExclusionRectsForTest.isNotEmpty())
        view.visibility = android.view.View.GONE
        assertTrue(view.systemGestureExclusionRectsForTest.isEmpty())
    }
}