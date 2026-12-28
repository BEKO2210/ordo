/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.graphics.Bitmap
import android.view.ContextThemeWrapper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.core.view.children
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
class AiStudioPageTest {
    @Before fun setUp() = useRobolectricApplication()

    /** The cards of a page of [width] x [height] dp (density 1) for a picture of the given shape. */
    private fun cards(width: Int, height: Int, pictureWidth: Int, pictureHeight: Int): Pair<View, List<AiCardView>> {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Immersive)
        val page = AiStudioPage(context) {}
        val picture = Bitmap.createBitmap(pictureWidth, pictureHeight, Bitmap.Config.ARGB_8888)
        page.showHints(AiCard.entries.associateWith { AiHint(picture, picture) })
        // Twice, as on a device: the first pass still has the old rows.
        repeat(2) {
            page.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
            page.layout(0, 0, width, height)
        }
        fun all(view: View): List<AiCardView> = when (view) {
            is AiCardView -> listOf(view)
            is ViewGroup -> view.children.flatMap { all(it) }.toList()
            else -> emptyList()
        }
        return page to all(page)
    }

    private fun columns(cards: List<AiCardView>) = cards.map { it.left }.distinct().size

    private fun AiCardView.pictureHeight() = children.last().paddingTop

    @Test fun everyToolIsThereAndAPortraitIsShownWhole() {
        val (_, phone) = cards(412, 760, 300, 400)
        assertEquals(AiCard.entries.size, phone.size)
        assertEquals(2, columns(phone))
        // 3 : 4 is seen whole or nearly so; the rest of the card's width is its soft ground.
        for (card in phone) assertTrue(card.pictureHeight() >= 1.19f * card.width)
    }

    @Test fun aTabletUsesItsRoom() {
        val (page, portrait) = cards(1232, 1750, 300, 400)
        assertEquals(3, columns(portrait))
        for (card in portrait) assertTrue(card.pictureHeight() >= 1.3f * card.width)
        assertTrue(!page.canScrollVertically(1))
        val (wide, landscape) = cards(1232, 1750, 400, 300)
        assertEquals(2, columns(landscape))
        assertTrue(!wide.canScrollVertically(1))
        for (card in landscape) assertTrue(card.pictureHeight() >= .74f * card.width)
    }

    @Test fun onALowScreenTheCardsStayUsable() {
        for ((width, height) in listOf(1232 to 640, 860 to 330, 320 to 480)) {
            val (_, cards) = cards(width, height, 300, 400)
            assertEquals(AiCard.entries.size, cards.size)
            for (card in cards) assertTrue(card.height >= 120)
        }
    }
}
