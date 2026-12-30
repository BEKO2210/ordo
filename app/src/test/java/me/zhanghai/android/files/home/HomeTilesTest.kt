/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTilesTest {
    @Test
    fun keysAreTheCategoriesThenTheToolsInTheOrderOfTheHomeScreen() {
        assertEquals(
            HomeCategory.entries.map { it.name } +
                listOf("SCREENSHOTS", "APPS", "TRASH", "FTP", "ANALYSIS", "VAULT", "CLOUD", "TEXT", "PDF"),
            HomeTiles.KEYS
        )
    }

    @Test
    fun aCategoryIsListedWithItsOwnSignAndName() {
        for (category in HomeCategory.entries) {
            val sign = HomeTiles.sign(category.name)
            assertEquals(
                listOf(category.iconRes, category.titleRes, category.colorRes),
                listOf(sign.iconRes, sign.titleRes, sign.colorRes)
            )
        }
    }

    @Test
    fun hidingIsFineWhileOneTileStays() {
        assertTrue(HomeTiles.canHide(emptySet()))
        assertTrue(HomeTiles.canHide(setOf("VIDEOS", "AUDIO", "APKS", "ARCHIVES", "APPS", "TRASH")))
        assertTrue(HomeTiles.canHide((HomeTiles.KEYS - "TRASH").toSet()))
    }

    @Test
    fun theLastTileCannotBeHidden() {
        assertFalse(HomeTiles.canHide(HomeTiles.KEYS.toSet()))
        // A stale key from an older version hides nothing, so it cannot keep a tile "visible" either.
        assertFalse(HomeTiles.canHide(HomeTiles.KEYS.toSet() + "OLD"))
        assertFalse(HomeTiles.canHide(HomeTiles.KEYS.toSet(), setOf("OLD")))
    }

    @Test
    fun aChosenToolIsATileThatStays() {
        assertEquals(listOf("FTP", "ANALYSIS", "TEXT", "PDF"), HomeTiles.EXTRA_KEYS)
        assertTrue(HomeTiles.canHide(HomeTiles.KEYS.toSet(), setOf("FTP")))
    }

    @Test
    fun toolsShowOnceChosenTheOtherTilesUntilHidden() {
        assertFalse(HomeTiles.isShown("FTP", emptySet(), emptySet()))
        assertTrue(HomeTiles.isShown("FTP", setOf("FTP"), setOf("FTP")))
        assertTrue(HomeTiles.isShown("IMAGES", emptySet(), setOf("IMAGES")))
        assertFalse(HomeTiles.isShown("IMAGES", setOf("IMAGES"), emptySet()))
        // Screenshots, vault and cloud were always there: shown until hidden, like the categories.
        for (key in listOf("SCREENSHOTS", "VAULT", "CLOUD")) {
            assertTrue(key, HomeTiles.isShown(key, emptySet(), emptySet()))
            assertFalse(key, HomeTiles.isShown(key, setOf(key), emptySet()))
        }
    }

    @Test
    fun screenshotsAloneDoNotKeepTheGridAlive() {
        // Without a screenshot folder that tile is not drawn, so it cannot be the one that stays.
        assertFalse(HomeTiles.canHide((HomeTiles.KEYS - "SCREENSHOTS").toSet()))
        assertTrue(HomeTiles.canHide((HomeTiles.KEYS - "SCREENSHOTS").toSet(), setOf("ANALYSIS")))
    }

    @Test
    fun theBarAndItsLegendShowTheSameParts() {
        val four = listOf(
            HomeCategory.VIDEOS to 400L, HomeCategory.IMAGES to 300L, HomeCategory.AUDIO to 200L,
            HomeCategory.DOCUMENTS to 100L, null to 0L
        )
        assertEquals(
            listOf(HomeCategory.VIDEOS to 400L, HomeCategory.IMAGES to 300L, HomeCategory.AUDIO to 200L, null to 100L),
            legendParts(four)
        )
        // Three kinds or fewer stay as they are, and nothing grey appears where nothing is left over.
        assertEquals(four.take(2), legendParts(four.take(2)))
        assertEquals(four.take(2) + (null to 50L), legendParts(four.take(2) + (null to 50L)))
    }
}
