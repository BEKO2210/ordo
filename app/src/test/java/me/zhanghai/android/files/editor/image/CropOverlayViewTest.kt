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
        assertTrue(view.gestureExclusion.isNotEmpty())
    }

    @Test
    fun oneDragProducesOneFinalCallback() {
        drag(300f, 300f, 270f, 270f)
        assertEquals(1, finals.size)
        assertTrue(interim.isNotEmpty())
    }

    @Test
    fun hidingClearsGestureExclusion() {
        view.crop = NormalizedCrop(0f, 0.25f, 0.5f, 0.75f)
        view.imageBounds = RectF(0f, 0f, 1000f, 1000f)
        // Only a view in a window hears that it was hidden.
        org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get().setContentView(view.parent as FrameLayout)
        view.layout(0, 0, 1000, 1000)
        assertTrue(view.gestureExclusion.isNotEmpty())
        view.visibility = android.view.View.GONE
        assertTrue(view.gestureExclusion.isEmpty())
    }

    @Test
    fun grabbingAHandleBesideItsMiddleDoesNotMakeItJump() {
        val before = view.crop
        drag(715f, 500f, 715f, 500f)
        assertEquals(before, finals.last())
        drag(690f, 712f, 690f, 712f)
        assertEquals(before, finals.last())
    }

    @Test
    fun aLockedRatioHoldsForEveryHandleWhateverTheFingerDoes() {
        val random = kotlin.random.Random(599)
        repeat(3000) {
            val aspect = listOf(1f, 4f / 3, 16f / 9, 9f / 16, 2.6f, 0.3f).random(random)
            var crop = moveCropCorner(NormalizedCrop(0.3f, 0.3f, 0.6f, 0.6f), 2, 0.6f, 0.6f, aspect)
            repeat(6) {
                val handle = random.nextInt(9)
                crop = movedCrop(crop, handle, random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1, aspect)
                val width = crop.right - crop.left
                val height = crop.bottom - crop.top
                val told = "$it: handle $handle, aspect $aspect: $crop"
                assertEquals(told, aspect, width / height, aspect * 0.001f)
                assertTrue(told, crop.left >= 0f && crop.top >= 0f && crop.right <= 1.0001f && crop.bottom <= 1.0001f)
                assertTrue(told, width >= MINIMUM_CROP_SIDE - 0.001f && height >= MINIMUM_CROP_SIDE - 0.001f)
            }
        }
    }

    @Test
    fun aSmallFrameCanStillBeMoved() {
        view.crop = NormalizedCrop(0.4f, 0.4f, 0.46f, 0.46f)
        drag(444f, 444f, 544f, 444f)
        assertEquals(0.525f, finals.last().left, 0.001f)
        assertEquals(0.06f, finals.last().right - finals.last().left, 0.001f)
    }

    @Test
    fun backLeavesAllThreeHandlesAtTheSideAndNoMoreThanAndroidGrants() {
        val density = 2.625f
        val rects = cropGestureExclusionRects(RectF(0f, 300f, 1080f, 1700f), 1080, 2000, density)
        for (side in listOf(rects.filter { it.left == 0 }, rects.filter { it.right == 1080 })) {
            assertEquals(3, side.size)
            assertTrue(side.sumOf { it.height() } <= 200 * density)
        }
    }

    @Test
    fun aScreenReaderFindsAllHandlesAndCanUseThem() {
        val provider = androidx.core.view.ViewCompat.getAccessibilityDelegate(view)!!.getAccessibilityNodeProvider(view)!!
        val host = provider.createAccessibilityNodeInfo(android.view.View.NO_ID)!!
        assertEquals(9, host.childCount)
        val labels = (0..8).map { provider.createAccessibilityNodeInfo(it)!!.contentDescription.toString() }
        assertEquals(9, labels.toSet().size)
        provider.performAction(7, android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        assertEquals(NormalizedCrop(0.23f, 0.25f, 0.75f, 0.75f), finals.last())
    }
}
