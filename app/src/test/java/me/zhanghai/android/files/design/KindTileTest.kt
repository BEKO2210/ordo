/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.MimeTypeIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class KindTileTest {
    @Test
    fun whiteIsReadableOnEveryKindByDay() = assertWhiteOnEveryKind()

    @Test
    @Config(qualifiers = "night")
    fun whiteIsReadableOnEveryKindByNight() = assertWhiteOnEveryKind()

    private fun assertWhiteOnEveryKind() {
        val context = RuntimeEnvironment.getApplication()
        for (icon in MimeTypeIcon.entries) {
            val tile = ContextCompat.getColor(context, icon.tileColorRes)
            assertEquals(icon.name, Color.WHITE, onTile(tile))
        }
    }

    /** Folders wear the colour their owner chose, pale ones at night. */
    @Test
    fun theIconIsReadableOnEveryFolderColour() {
        for (color in FolderColor.entries) for (night in listOf(false, true)) {
            val tile = color.tint(night) ?: continue
            assertTrue("$color night=$night", ColorUtils.calculateContrast(onTile(tile), tile) >= 4.5)
        }
    }
}
