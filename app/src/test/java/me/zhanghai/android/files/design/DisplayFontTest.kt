/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Capitals stand in the middle of a button; they sat 5 px too low on "Speichern" (A15, 27.12.2026). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class DisplayFontTest {
    @Test
    fun capitalsAreCentredWithAndWithoutFontPadding() {
        useRobolectricApplication()
        val context = RuntimeEnvironment.getApplication()
        for (padding in listOf(true, false)) for (size in listOf(14f, 16f, 28f)) {
            val height = 200
            val view = TextView(context).apply {
                typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
                text = "SE"
                textSize = size
                includeFontPadding = padding
                gravity = Gravity.CENTER
                setTextColor(0xFF000000.toInt())
            }
            val exactly = View.MeasureSpec.EXACTLY
            view.measure(View.MeasureSpec.makeMeasureSpec(400, exactly), View.MeasureSpec.makeMeasureSpec(height, exactly))
            view.layout(0, 0, 400, height)
            val picture = Bitmap.createBitmap(400, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            val rows = (0 until height).filter { y -> (0 until 400).any { x -> picture.getPixel(x, y) ushr 24 > 0x80 } }
            assertEquals("padding $padding, $size sp", height / 2f, (rows.first() + rows.last() + 1) / 2f, 1.5f)
        }
    }
}
