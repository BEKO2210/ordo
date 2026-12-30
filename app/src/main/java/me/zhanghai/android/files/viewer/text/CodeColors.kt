/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors

/** What utils/text-editor/src/languages.js colours. A comment steps back, everything else has a hue of its own. */
private val CODE_COLORS = mapOf(
    "keyword" to 0xFF8E24AA.toInt(),
    "string" to 0xFF2E7D32.toInt(),
    "number" to 0xFFC24E00.toInt(),
    "comment" to 0xFF757575.toInt(),
    "type" to 0xFF00838F.toInt(),
    "name" to 0xFF2458C5.toInt()
)

/** The colours of code, drawn towards [accent] as Material does it, on [paper] and on what is marked there with [mark]. */
internal fun codeColors(@ColorInt paper: Int, @ColorInt accent: Int, @ColorInt mark: Int): Map<String, Int> =
    CODE_COLORS.mapValues { (_, color) ->
        readableOn(MaterialColors.harmonize(color, accent), paper, ColorUtils.compositeColors(mark, paper))
    }

/** [color] in its hue, as much lighter or darker as it takes to be read on each of [papers] (WCAG AA for text of any size). */
internal fun readableOn(@ColorInt color: Int, @ColorInt vararg papers: Int): Int {
    val (hue, chroma, tone) = FloatArray(3).also { ColorUtils.colorToM3HCT(color, it) }
    val isDark = ColorUtils.calculateLuminance(papers[0]) < 0.18
    return generateSequence(tone) { if (isDark) it + 1 else it - 1 }.takeWhile { it in 0f..100f }
        .map { if (it == tone) color else ColorUtils.M3HCTToColor(hue, chroma, it) }
        .firstOrNull { shade -> papers.all { ColorUtils.calculateContrast(shade, it) >= MIN_CONTRAST } }
        ?: if (isDark) Color.WHITE else Color.BLACK
}

private const val MIN_CONTRAST = 4.5
