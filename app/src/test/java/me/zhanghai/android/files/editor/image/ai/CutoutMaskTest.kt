/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoutMaskTest {
    private val width = 32
    private val height = 24
    private val mask = FloatArray(width * height)
    private fun at(x: Int, y: Int) = y * width + x
    private fun tap(x: Int, y: Int) = (x + .5f) / width to (y + .5f) / height
    private fun draw(xs: IntRange, ys: IntRange, alpha: Float = 1f) {
        for (x in xs) for (y in ys) mask[at(x, y)] = alpha
    }

    @Test fun automaticKeepsLargestAndRemovesLeavesAndWeakHaze() {
        draw(1..3, 1..3)
        draw(8..20, 6..18)
        draw(22..30, 2..4, .45f)
        draw(21..31, 8..15, .12f)
        draw(26..30, 19..22, .9f)
        cleanCutoutMask(mask, width, height)
        assertEquals(1f, mask[at(12, 12)], 0f)
        assertEquals(.12f, mask[at(21, 12)], 0f)
        assertTrue(mask.indices.all { mask[it] == 0f || it % width in 8..22 && it / width in 6..18 })
    }

    @Test fun severalTapsKeepTheirSeparateSubjectsEvenWhenAnotherIsLarger() {
        draw(0..3, 0..3)
        draw(8..22, 6..17)
        draw(26..31, 20..23)
        cleanCutoutMask(mask, width, height, listOf(tap(0, 0), tap(1, 1), 1f to 1f))
        assertEquals(40, mask.count { it == 1f })
        assertEquals(1f, mask.first(), 0f)
        assertEquals(1f, mask.last(), 0f)
        assertEquals(0f, mask[at(10, 10)], 0f)
    }

    @Test fun aTapOnAPinholeKeepsTheTailAndClosesTheGrid() {
        draw(1..29, 8..16)
        for (x in 3..26 step 3) for (y in 9..15 step 3) mask[at(x, y)] = if (y == 9) .36f else 0f
        draw(27..28, 12..13, 0f)
        cleanCutoutMask(mask, width, height, listOf(tap(6, 12)))
        assertEquals(29 * 9, mask.count { it == 1f })
    }

    @Test fun softFurWhiskersAndDiagonalTailTipRetainTheirCoverage() {
        draw(3..12, 5..14)
        draw(2..2, 5..14, .33f)
        draw(1..1, 5..14, .08f)
        draw(13..30, 7..7, .28f)
        for (i in 1..9) mask[at(12 + i, 14 + i)] = .65f
        val expected = mask.copyOf()
        cleanCutoutMask(mask, width, height, listOf(tap(6, 12)))
        assertArrayEquals(expected, mask, 0f)
    }

    @Test fun ringAndSpokesKeepTheSpacesBetweenThem() {
        draw(4..24, 2..22)
        draw(5..23, 3..21, 0f)
        draw(14..14, 3..21)
        draw(5..23, 12..12)
        val expected = mask.copyOf()
        cleanCutoutMask(mask, width, height)
        assertArrayEquals(expected, mask, 0f)
    }

    @Test fun armOnHipNarrowGapAndNotchStayOpen() {
        draw(2..25, 1..22)
        draw(6..14, 6..17, 0f)
        draw(18..18, 8..15, 0f)
        draw(2..3, 4..4, 0f)
        val expected = mask.copyOf()
        cleanCutoutMask(mask, width, height, listOf(tap(3, 10)))
        assertArrayEquals(expected, mask, 0f)
    }

    @Test fun softBridgeCannotJoinAnotherSolidIsland() {
        draw(0..7, 0..10)
        draw(8..19, 2..8, .25f)
        draw(20..28, 0..10)
        cleanCutoutMask(mask, width, height, listOf(tap(4, 5)))
        assertEquals(0f, mask[at(25, 5)], 0f)
        assertEquals(0f, mask[at(14, 5)], 0f)
        assertEquals(.25f, mask[at(8, 5)], 0f)
    }

    @Test fun noSubjectDoesNotTurnHazeIntoASelection() {
        mask.fill(.09f)
        cleanCutoutMask(mask, width, height)
        assertTrue(mask.all { it == 0f })
    }
}
