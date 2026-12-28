/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.time.Duration
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FileListRevealTest {
    private lateinit var list: RecyclerView
    private lateinit var reveal: FileListReveal
    private val travelled = mutableListOf<Int>()
    private val bound = mutableSetOf<Int>()

    @Before fun setUp() {
        useRobolectricApplication()
        // Otherwise Robolectric draws the frames of an animation all at once, without the time between them.
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
    }

    /** Rows of different heights, as names over two lines make them. */
    private fun show(count: Int, columns: Int = 1) {
        val controller = Robolectric.buildActivity(Activity::class.java)
        controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
        val activity = controller.setup().get()
        list = RecyclerView(activity).apply {
            layoutManager = GridLayoutManager(activity, columns)
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
                    object : RecyclerView.ViewHolder(View(activity)) {}

                override fun getItemCount() = count
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    bound += position
                    holder.itemView.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20 + position / columns % 3 * 10)
                }
            }
        }
        activity.setContentView(list, ViewGroup.LayoutParams(300, 400))
        shadowOf(Looper.getMainLooper()).idle()
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) { travelled += dy }
        })
        reveal = FileListReveal(list) { 8f }
        bound.clear()
    }

    private fun row(position: Int): View? = list.layoutManager!!.findViewByPosition(position)

    private fun offCentre(position: Int) = row(position)!!.let { abs((it.top + it.bottom) / 2 - list.height / 2) }

    /** Frame by frame, as a screen draws them. */
    private fun pass(millis: Long) = repeat((millis / 16 + 1).toInt()) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
    }

    /** The rows that carry colour now. */
    private fun coloured(): List<Int> {
        val picture = Bitmap.createBitmap(list.width, list.height, Bitmap.Config.ARGB_8888)
        list.draw(Canvas(picture))
        return (0 until list.childCount).map { list.getChildAt(it) }.filter {
            Color.alpha(picture.getPixel(it.left + it.width / 2, ((it.top + it.bottom) / 2).coerceIn(0, list.height - 1))) > 40
        }.map { list.getChildAdapterPosition(it) }
    }

    @Test fun theBlinkFadesInHoldsFadesOutAndComesOnceMore() {
        assertEquals(2100L, REVEAL_BLINKS_MILLIS)
        val marks = mapOf(0f to 0f, 175f to .5f, 400f to 1f, 725f to .5f, 1000f to 0f, 1149f to 0f, 1325f to .5f, 1600f to 1f, 2100f to 0f)
        for ((time, strength) in marks) assertEquals("$time", strength, revealStrength(time), .01f)
    }

    @Test fun aFileOneScreenAwayIsScrolledToTheMiddleAndBlinks() {
        show(200)
        reveal.reveal(22)
        pass(50)
        assertTrue("The list must start where it was", row(0) != null)
        pass(850)
        assertTrue(offCentre(22) <= 2)
        pass(300)
        assertEquals(listOf(22), coloured())
        pass(3000)
        assertEquals(emptyList<Int>(), coloured())
        assertFalse(reveal.isRunning)
    }

    @Test fun aFileThousandsOfRowsAwayDoesNotRaceThroughTheList() {
        for (columns in listOf(1, 3)) {
            show(9000, columns)
            reveal.reveal(6000)
            pass(1200)
            assertTrue(offCentre(6000) <= 2)
            assertTrue("${bound.size} rows were bound", bound.size < 200 * columns)
            pass(3000)
            reveal.reveal(300)
            pass(1200)
            assertTrue(offCentre(300) <= 2)
        }
    }

    @Test fun aVisibleFileDoesNotMoveTheList() {
        show(200)
        travelled.clear()
        reveal.reveal(3)
        pass(400)
        assertEquals(0, travelled.sum())
        assertEquals(listOf(3), coloured())
    }

    @Test fun theLastFileEndsAtTheBottom() {
        show(200)
        reveal.reveal(199)
        pass(1200)
        assertTrue(row(199)!!.bottom <= list.height)
        assertEquals(listOf(199), coloured())
    }

    @Test fun aTouchStopsAtOnce() {
        show(200)
        reveal.reveal(22)
        pass(300)
        val now = SystemClock.uptimeMillis()
        list.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 50f, 50f, 0))
        pass(20)
        assertFalse(reveal.isRunning)
        travelled.clear()
        pass(2000)
        assertEquals(0, travelled.sum())
        assertEquals(emptyList<Int>(), coloured())
    }

    @Test fun theBlinkFollowsItsFileWhenTheListIsSortedAnew() {
        show(200)
        reveal.reveal(3)
        pass(400)
        reveal.onListChanged(5)
        assertEquals(listOf(5), coloured())
        reveal.onListChanged(-1)
        assertFalse(reveal.isRunning)
    }

    @Test fun withoutAnimationsItJumpsThereAndStaysColouredForAWhile() {
        show(200)
        me.zhanghai.android.files.settings.Settings.MOTION.putValue("off")
        try {
            reveal.reveal(100)
            pass(60)
            assertTrue(offCentre(100) <= 2)
            assertEquals(listOf(100), coloured())
            pass(1600)
            assertEquals(emptyList<Int>(), coloured())
        } finally {
            me.zhanghai.android.files.settings.Settings.MOTION.putValue("full")
        }
    }
}
