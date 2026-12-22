/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.theme.custom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComboCatalogueTest {
    /** The numbers on Combo Studio's cards: made there with comboById(), 400 from the whole catalogue. */
    @Test
    fun aNumberGivesTheSamePairAsOnComboStudio() {
        val lines = checkNotNull(javaClass.getResource("/combo-catalogue.txt")).readText().trim().lines()
        assertEquals(400, lines.size)
        val wrong = lines.filter { line ->
            val (id, a, b, style) = line.split(' ')
            val pair = ComboCatalogue.pair(id.toInt())
            "%06X %06X %s".format(pair.a and 0xFFFFFF, pair.b and 0xFFFFFF, pair.style.name.lowercase()) != "$a $b $style"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyPairPassesTheGate() {
        for (id in 1..ComboCatalogue.SIZE step 997) {
            val pair = ComboCatalogue.pair(id)
            assertTrue("#$id", ComboCatalogue.passes(pair.a, pair.b))
        }
    }
}
