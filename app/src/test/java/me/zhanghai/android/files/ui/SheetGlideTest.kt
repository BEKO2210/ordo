/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.animation.ValueAnimator
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A sheet of another height starts where it was and glides to its place; without motion it is simply there. */
@RunWith(RobolectricTestRunner::class)
class SheetGlideTest {
    private lateinit var sheet: View

    @Before
    fun setUp() {
        useRobolectricApplication()
        // Another test of the same process may have left either switch off.
        setDurationScale(1f)
        Settings.MOTION.putValue("full")
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.Theme_MaterialFiles)
        activity.setup()
        sheet = View(activity.get())
        activity.get().setContentView(FrameLayout(activity.get()).apply { addView(sheet) })
        shadowOf(Looper.getMainLooper()).idle()
        sheet.layout(0, 1000, 400, 2000)
        SheetGlide(sheet)
    }

    @After
    fun tearDown() = setDurationScale(1f)

    private fun setDurationScale(scale: Float) {
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, scale)
    }

    private fun rest() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))

    @Test
    fun aHigherSheetStartsAtItsOldEdge() {
        sheet.layout(0, 700, 400, 2000)
        assertEquals(300f, sheet.translationY)
        rest()
        assertEquals(0f, sheet.translationY)
    }

    @Test
    fun aSecondChangeOnTheWayAddsUp() {
        sheet.layout(0, 700, 400, 2000)
        sheet.layout(0, 1200, 400, 2000)
        assertEquals(-200f, sheet.translationY)
        rest()
        assertEquals(0f, sheet.translationY)
    }

    @Test
    fun turningTheScreenOrSwitchingMotionOffMovesNothing() {
        sheet.layout(0, 300, 900, 1000)
        assertEquals(0f, sheet.translationY)
        setDurationScale(0f)
        sheet.layout(0, 600, 900, 1000)
        assertEquals(0f, sheet.translationY)
    }
}
