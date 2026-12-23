/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.GraphicsMode

/** The picture under the fingers in a tool without an overlay of its own (Light): zoom, move, double tap. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditorPinchTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null
    private lateinit var container: View
    private lateinit var preview: ImageView

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSnackbarManager()
    }

    private fun launch() {
        useRobolectricApplication()
        resetSnackbarManager()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("pinch.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .also { controller = it }.setup().get()
        settleLayout(activity)
        container = activity.findViewById(R.id.previewContainer)
        preview = activity.findViewById(R.id.preview)
        // Does not wait for the renderer: any picture will do.
        preview.setImageBitmap(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888))
        settleLayout(activity)
    }

    private fun send(action: Int, vararg points: Pair<Float, Float>, time: Long = SystemClock.uptimeMillis()) {
        val properties = Array(points.size) { MotionEvent.PointerProperties().apply { id = it } }
        val coords = Array(points.size) {
            MotionEvent.PointerCoords().apply { x = points[it].first; y = points[it].second; pressure = 1f; size = 1f }
        }
        val event = MotionEvent.obtain(
            time, time, action, points.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
        container.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Two fingers go down around the middle [from] apart and end [to] apart. */
    private fun pinch(from: Float, to: Float) {
        val x = container.width / 2f
        val y = container.height / 2f
        val second = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        send(MotionEvent.ACTION_DOWN, x - from / 2 to y)
        send(second, x - from / 2 to y, x + from / 2 to y)
        for (step in 1..8) {
            val apart = from + (to - from) * step / 8
            send(MotionEvent.ACTION_MOVE, x - apart / 2 to y, x + apart / 2 to y)
        }
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), x - to / 2 to y, x + to / 2 to y)
        send(MotionEvent.ACTION_UP, x - to / 2 to y)
    }

    private fun shown(): RectF = RectF(0f, 0f, 400f, 300f).also { preview.imageMatrix.mapRect(it) }

    /** In the middle along a side it does not fill, and no empty band along one it does. */
    private fun assertPlaced(picture: RectF) {
        for ((start, end, view) in listOf(
            Triple(picture.left, picture.right, preview.width.toFloat()),
            Triple(picture.top, picture.bottom, preview.height.toFloat())
        )) {
            if (end - start <= view) {
                assertEquals("in the middle: $picture", (view - (end - start)) / 2, start, 0.5f)
            } else {
                assertTrue("no empty band: $picture in $view", start <= 0.5f && end >= view - 0.5f)
            }
        }
    }

    @Test
    fun twoFingersZoomAndThePictureNeverLeavesItsPlace() {
        launch()
        val fitted = shown()
        assertTrue("the picture is laid out: $fitted", fitted.width() > 10f)

        pinch(100f, 300f)
        val zoomed = shown()
        assertEquals(ImageView.ScaleType.MATRIX, preview.scaleType)
        assertTrue("zoomed in: ${zoomed.width()} > ${fitted.width()}", zoomed.width() > fitted.width() * 2)
        assertPlaced(zoomed)

        // Far beyond both ends: eight times fitted at most, never smaller than fitted.
        repeat(4) { pinch(40f, 400f) }
        assertEquals(fitted.width() * PREVIEW_MAX_ZOOM, shown().width(), fitted.width() * 0.01f)
        assertPlaced(shown())
        repeat(6) { pinch(400f, 40f) }
        val back = shown()
        assertEquals(fitted.width(), back.width(), 0.5f)
        assertEquals(fitted.left, back.left, 0.5f)
        assertEquals(fitted.top, back.top, 0.5f)
    }

    @Test
    fun oneFingerMovesAZoomedPictureOnlyAsFarAsItReaches() {
        launch()
        // Wider than its place, so that it can be moved sideways.
        repeat(4) { pinch(40f, 400f) }
        val before = shown()
        assertTrue("wider than its place: $before", before.width() > preview.width * 2)
        val x = container.width / 2f
        val y = container.height / 2f
        send(MotionEvent.ACTION_DOWN, x to y)
        for (step in 1..10) send(MotionEvent.ACTION_MOVE, x + step * 15f to y)
        send(MotionEvent.ACTION_UP, x + 150f to y)
        val after = shown()
        assertTrue("moved right: ${before.left} -> ${after.left}", after.left > before.left + 50f)
        assertEquals(before.width(), after.width(), 0.5f)

        send(MotionEvent.ACTION_DOWN, x to y)
        for (step in 1..40) send(MotionEvent.ACTION_MOVE, x + step * 100f to y)
        send(MotionEvent.ACTION_UP, x + 4000f to y)
        assertEquals("stops at its left edge", 0f, shown().left, 0.5f)
    }

    @Test
    fun aDoubleTapZoomsInAndShowsTheWholePictureAgain() {
        launch()
        val fitted = shown()
        val x = container.width / 2f
        val y = container.height / 2f
        fun doubleTap() {
            val start = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN, x to y, time = start)
            send(MotionEvent.ACTION_UP, x to y, time = start + 40)
            send(MotionEvent.ACTION_DOWN, x to y, time = start + 120)
            send(MotionEvent.ACTION_UP, x to y, time = start + 160)
            SystemClock.setCurrentTimeMillis(start + 1000)
        }
        doubleTap()
        assertTrue("zoomed in: ${shown().width()}", shown().width() > fitted.width() * 2)
        doubleTap()
        assertEquals(ImageView.ScaleType.FIT_CENTER, preview.scaleType)
    }
}
