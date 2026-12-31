/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w360dp-xxhdpi")
class WordFitTest {
    @Test fun wrapBeforeShrinkingAndRestoreTheRowWhenItsWidthGrows() {
        useRobolectricApplication()
        val row = WordRow(RuntimeEnvironment.getApplication())
        fun label(word: String) = TextView(row.context).apply {
            text = word
            textSize = 16f
            maxLines = 1
            row.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val first = label("Work Work")
        val second = label("A")
        fun measure(cell: Int) {
            row.measure(View.MeasureSpec.makeMeasureSpec(cell * 2, View.MeasureSpec.EXACTLY), 0)
            row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        }
        val size = first.textSize
        val word = first.paint.measureText("Work").toInt() + 2
        measure(word)
        assertEquals(2, first.lineCount)
        assertEquals(first.height, second.height)
        assertEquals(size, first.textSize, 0f)
        measure(word * 4 / 5)
        assertTrue(first.textSize < size)
        assertTrue(first.labelFits())
        assertEquals(first.textSize, second.textSize, 0f)
        measure(word * 3)
        assertEquals(1, first.lineCount)
        assertEquals(size, first.textSize, 0f)
        assertEquals(first.height, second.height)
    }

    @Test fun evenAnImpossibleWidthKeepsTheReadableMinimum() {
        useRobolectricApplication()
        try {
            for ((scale, minimum) in listOf(1f to 11, 1.3f to 13)) {
                RuntimeEnvironment.setFontScale(scale)
                val label = WordLabel(RuntimeEnvironment.getApplication()).apply {
                    text = "Longword"
                    textSize = 16f
                }
                label.measure(View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY), 0)
                assertEquals(minimum * label.resources.displayMetrics.density, label.textSize, 0f)
            }
        } finally {
            RuntimeEnvironment.setFontScale(1f)
        }
    }
}
