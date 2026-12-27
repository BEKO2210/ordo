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
import me.zhanghai.android.files.file.FileSize
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Long words of other languages on the new home screen: smaller, but whole (seen on a 411 dp phone, 26.12.2026). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CutOffTextTest {
    private fun shown(layout: Int, id: Int, width: Int, text: (android.content.Context) -> String): Pair<String, String> {
        useRobolectricApplication()
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.get().setTheme(R.style.Theme_MaterialFiles_Material3)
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

    private val languages = listOf(
        "en", "de", "bn", "es", "fr", "hi", "in", "ja", "pt", "ru", "zh-rCN", "zh-rTW"
    )

    private fun inEveryLanguage(layout: Int, id: Int, width: Int, text: (android.content.Context) -> String) {
        val cut = languages.mapNotNull { language ->
            RuntimeEnvironment.setQualifiers("$language-w411dp-h891dp-xxhdpi")
            val (wanted, line) = shown(layout, id, width, text)
            "$language: $line of $wanted".takeIf { line != wanted }
        }
        assertEquals(emptyList<String>(), cut)
    }

    @Test
    fun theFreeSpaceKeepsItsUnit() = inEveryLanguage(R.layout.home_golden_storage, R.id.storageFree, 377) {
        it.getString(R.string.home_storage_free, FileSize(301_000_000_000).formatHumanReadable(it))
    }

    @Test
    fun aTileKeepsItsWholeName() = inEveryLanguage(R.layout.home_golden_tile, R.id.nameText, 118) {
        it.getString(R.string.home_category_downloads)
    }
}
