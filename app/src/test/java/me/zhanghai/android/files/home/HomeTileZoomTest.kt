/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.view.ContextThemeWrapper
import android.view.View
import android.widget.TextView
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.ui.WordBreaks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A small phone with large text (320 dp wide, font scale 1.3, German) cut the tiles to "Doku…", "Scree…" and
 * "29 · 21,…". Titles are single words that must not break, so the grid goes to two columns there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w320dp-h640dp")
class HomeTileZoomTest {
    private val titles = HomeCategory.entries.map { it.titleRes } +
        listOf(
            R.string.home_screenshots, R.string.navigation_apps, R.string.navigation_trash,
            R.string.navigation_ftp_server, R.string.home_tile_analysis_short
        )

    private fun tileTexts(
        columns: Int,
        count: Int = titles.size,
        fontScale: Float = 1.3f,
        names: List<Int> = titles
    ): List<TextView> {
        useRobolectricApplication()
        RuntimeEnvironment.setFontScale(fontScale)
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles)
        val adapter = TileAdapter()
        adapter.columns = columns
        adapter.items = names.take(count).map {
            HomeTile(R.drawable.delete_icon_white_24dp, it, R.color.home_trash, "1120 · 999,99 MB") {}
        }
        val padding = context.resources.getDimensionPixelSize(R.dimen.phi_8)
        val list = RecyclerView(context).apply {
            setPadding(padding, 0, padding, 0)
            layoutManager = adapter.createLayoutManager(context)
            this.adapter = adapter
        }
        val width = context.resources.displayMetrics.widthPixels
        list.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        list.layout(0, 0, width, list.measuredHeight)
        assertEquals(count, list.childCount)
        return list.children.flatMap {
            sequenceOf(it.findViewById<TextView>(R.id.nameText), it.findViewById(R.id.descriptionText))
        }.toList()
    }

    private fun isCut(text: TextView): Boolean =
        (0 until text.lineCount).any { text.layout.getEllipsisCount(it) > 0 } ||
            WordBreaks.midWord(text.layout.text, IntArray(text.lineCount) { text.layout.getLineEnd(it) }).isNotEmpty()

    @Test
    fun titlesAndSummariesAreShownInFull() {
        assertEquals(320, RuntimeEnvironment.getApplication().resources.configuration.screenWidthDp)
        // Twelve tiles fill the rows; eleven leave a strip across the whole width.
        for (count in listOf(titles.size, titles.size - 1)) {
            for (text in tileTexts(homeCategoryColumns(320, 1.3f), count)) {
                assertTrue("\"${text.text}\" is cut", !isCut(text))
                if (text.id == R.id.nameText) assertEquals("\"${text.text}\" wraps", 1, text.layout.lineCount)
            }
        }
    }

    /** The short name keeps the regular type size even where the full name would need to shrink. */
    @Test
    @Config(qualifiers = "de-w360dp-h640dp")
    fun theShortAnalysisTitleKeepsItsSize() {
        assertEquals(3, homeCategoryColumns(360))
        fun names(title: Int) = tileTexts(3, 3, 1f, List(3) { title }).filter { it.id == R.id.nameText }
        val short = names(R.string.home_tile_analysis_short)
        val full = names(R.string.home_tile_analysis)
        assertTrue(short.none(::isCut))
        assertTrue(full.zip(short).all { (longName, shortName) ->
            shortName.paint.measureText(longName.text.toString()) > longName.width &&
                longName.textSize < shortName.textSize
        })
    }

    @Test
    fun threeColumnsWouldCutThem() {
        // Guards the test itself: the text is really measured, and three columns are too narrow here.
        assertTrue(tileTexts(3).any(::isCut))
    }
}
