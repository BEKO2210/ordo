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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LocalMaskOverlayViewTest {
    private lateinit var view: LocalMaskOverlayView
    private val finals = mutableListOf<Mask>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Immersive)
        view = LocalMaskOverlayView(context)
        FrameLayout(context).addView(view)
        view.layout(0, 0, 1000, 1000)
        view.imageBounds = RectF(0f, 200f, 1000f, 800f)
        view.onMaskChanged = { mask, final -> if (final) finals += mask }
    }

    /** As a finger does it: down, and moving within a few milliseconds. */
    private fun quickDrag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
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
    fun aGradientEndFollowsAQuickDrag() {
        view.mask = LinearGradientMask(MaskPoint(.25f, .5f), MaskPoint(.75f, .5f))

        // The end, pulled up and to the left edge.
        quickDrag(750f, 500f, 100f, 260f)

        val moved = finals.single() as LinearGradientMask
        assertEquals(MaskPoint(.25f, .5f), moved.start)
        assertEquals(.1f, moved.end.x, .01f)
        assertEquals(.1f, moved.end.y, .01f)
    }

    @Test
    fun aRadialGradientMovesByItsCentreAndWidensByItsEdge() {
        view.mask = RadialGradientMask(MaskPoint(.5f, .5f), .2f, .2f)

        quickDrag(500f, 500f, 600f, 320f)
        val moved = finals.last() as RadialGradientMask
        assertEquals(.6f, moved.center.x, .01f)
        assertEquals(.2f, moved.center.y, .01f)

        // The handle of its width stands 0.2 of the picture's width right of the centre.
        quickDrag(800f, 320f, 700f, 320f)
        assertTrue((finals.last() as RadialGradientMask).radiusX < .15f)
    }

    @Test
    fun aTapMovesNothing() {
        val mask = LinearGradientMask(MaskPoint(.25f, .5f), MaskPoint(.75f, .5f))
        view.mask = mask

        quickDrag(750f, 500f, 752f, 501f)

        assertEquals(mask, view.mask)
    }

    /** One more, and the recipe is refused as a whole when the picture is opened again. */
    @Test
    fun noBrushStrokeBeyondTheLimitIsPainted() {
        val full = BrushMask(List(3) { BrushStroke(listOf(MaskPoint(.5f, .5f)), .1f, .5f) })
        view.maximumBrushStrokes = 3
        view.mask = full
        var reached = 0
        view.onBrushStrokeLimitReached = { ++reached }

        quickDrag(300f, 400f, 700f, 600f)

        assertEquals(1, reached)
        assertEquals(full, view.mask)
        assertTrue(finals.isEmpty())
    }
}
