/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.home.tileTone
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
        val tones = MimeTypeIcon.entries.associate { it.name to it.tone(context) } +
            HomeCategory.entries.associate { "home ${it.name}" to tileTone(context, it.colorRes) }
        for ((name, tone) in tones) {
            assertEquals(name, Color.WHITE, onTile(tone.at(0.5f)))
            // The name on a home tile stands just below its middle.
            val contrast = ColorUtils.calculateContrast(Color.WHITE, tone.at(0.55f))
            assertTrue("$name: $contrast", contrast >= 4.5)
        }
    }

    /** Folders wear the colour their owner chose, pale ones at night. */
    @Test
    fun theIconStandsOutOnEveryFolderColour() {
        for (color in FolderColor.entries) for (night in listOf(false, true)) {
            val middle = KindTone.of(color.tint(night) ?: continue).at(0.5f)
            assertTrue("$color night=$night", ColorUtils.calculateContrast(onTile(middle), middle) >= 3)
        }
    }
}
