/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Long words of other languages on the new home screen: smaller, but whole (seen on a 411 dp phone, 26.12.2026). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CutOffTextTest {
    private fun shown(layout: Int, id: Int, width: Int, text: (android.content.Context) -> String): Pair<String, String> {
        useRobolectricApplication()
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.Theme_MaterialFiles)
        val root = LayoutInflater.from(activity.setup().get()).inflate(layout, null)
        val view = root.findViewById<TextView>(id)
        val wanted = text(activity.get())
        view.text = wanted
        val density = activity.get().resources.displayMetrics.density
        repeat(2) {
            root.measure(
                View.MeasureSpec.makeMeasureSpec((width * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        }
        val line = view.layout
        return wanted to wanted.substring(0, line.getLineEnd(0) - line.getEllipsisCount(0))
    }

    @Test
    @Config(qualifiers = "ru-w411dp-h891dp-xxhdpi")
    fun theFreeSpaceKeepsItsUnit() {
        val (wanted, line) = shown(R.layout.home_golden_storage, R.id.storageFree, 377) { it.getString(R.string.home_storage_free, "30,10 ГБ") }
        assertEquals(wanted, line)
    }

    @Test
    @Config(qualifiers = "fr-w411dp-h891dp-xxhdpi")
    fun aTileKeepsItsWholeName() {
        val (wanted, line) = shown(R.layout.home_golden_tile, R.id.nameText, 118) { it.getString(R.string.home_category_downloads) }
        assertEquals(wanted, line)
    }
}
