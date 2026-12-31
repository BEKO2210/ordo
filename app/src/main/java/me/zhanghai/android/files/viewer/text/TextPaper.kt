/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Context
import androidx.core.content.edit
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.getColorByAttr

internal enum class TextPaper(val label: Int, val color: Int) {
    LIGHT(R.string.pdf_tool_light, 0xFFFFFFFF.toInt()),
    CREAM(R.string.text_tool_cream, 0xFFFFF3D9.toInt()),
    DARK(R.string.pdf_viewer_dark, 0xFF191D25.toInt());

    companion object {
        private fun selected(): TextPaper? {
            val name = defaultSharedPreferences.getString("text_paper", null)
            return entries.find { it.name == name }
        }

        fun editorColor(context: Context) = selected()?.color ?:
            context.getColorByAttr(if (Settings.isNewDesign) R.attr.ordoCardColor else android.R.attr.colorBackground)

        fun current(context: Context) = selected() ?:
            if (androidx.core.graphics.ColorUtils.calculateLuminance(editorColor(context)) < .18) DARK else LIGHT
    }

    fun select() = defaultSharedPreferences.edit { putString("text_paper", name) }
}

internal enum class TextSpacing(val label: Int, val factor: Float) {
    TIGHT(R.string.text_tool_tight, 1.25f), NORMAL(R.string.text_tool_normal, 1.5f), WIDE(R.string.text_tool_wide, 1.9f);

    companion object {
        var current: TextSpacing
            get() = entries.find { it.name == defaultSharedPreferences.getString("text_line_spacing", null) } ?: NORMAL
            set(value) = defaultSharedPreferences.edit { putString("text_line_spacing", value.name) }
    }
}

internal var textGrid: Boolean
    get() = defaultSharedPreferences.getBoolean("text_grid", true)
    set(value) = defaultSharedPreferences.edit { putBoolean("text_grid", value) }

/** In menus only fixed examples are used, including when a vault file is open. */
internal enum class NewText(val label: Int, val suffix: String) {
    NOTE(R.string.text_tool_note, ".md"), LIST(R.string.text_editor_list, ".md"), CODE(R.string.text_home_code, ".kt")
}

internal class TextExample(context: Context, private val kind: NewText, private val plain: Boolean = false, private val miniature: Boolean = false) : android.view.View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    var paper = TextPaper.current(context)
    var size = 16f
    var spacing = TextSpacing.current
    private val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: android.graphics.Canvas) = with(canvas) {
        val code = kind == NewText.CODE
        val sheet = if (code) me.zhanghai.android.files.viewer.text.home.TextPreviews.CODE_PAPER else paper.color
        val ink = readableOn(0xff202431.toInt(), sheet)
        val hue = readableOn(accent, sheet)
        val unit = resources.displayMetrics.density
        scale(unit, unit)
        val w = width / unit
        val h = height / unit
        paint.color = sheet
        val radius = if (miniature) 4f else 10f
        drawRoundRect(2f, 2f, w - 2, h - 2, radius, radius, paint)
        paint.color = if (isSelected) accent else androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 42)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = if (isSelected) 2f else .7f
        drawRoundRect(2f, 2f, w - 2, h - 2, radius, radius, paint)
        paint.style = android.graphics.Paint.Style.FILL
        if (miniature) {
            paint.color = hue
            drawRoundRect(7f, 9f, w * .49f, 12f, 1f, 1f, paint)
            paint.color = ink
            for (n in 0..3) {
                val y = 16f + n * 4 * spacing.factor
                drawRoundRect(7f, y, w - if (n == 3) 15 else 7, y + 1.6f, 1f, 1f, paint)
            }
            if (isSelected) {
                paint.color = accent
                drawCircle(w - 9, h - 9, 8f, paint)
                paint.color = readableOn(-1, accent)
                paint.strokeWidth = 1.7f
                drawLine(w - 13, h - 9, w - 10, h - 6, paint)
                drawLine(w - 10, h - 6, w - 5, h - 12, paint)
            }
            return@with
        }
        clipRect(7f, 5f, w - 6, h - 6)
        paint.typeface = if (code || plain) android.graphics.Typeface.MONOSPACE else android.graphics.Typeface.DEFAULT
        val font = if (code) minOf(11.5f, (w - 17f) / 5.5f) else size * .72f
        var y = 11 + font
        paint.textSize = font
        if (code) {
            val colors = codeColors(sheet, hue, sheet)
            for ((word, tag) in listOf("fun f() {" to "keyword", "  val x=2" to "type", "  log(x)" to "string", "}" to "name")) {
                if (y + font * .2f > h - 6) break
                paint.color = colors.getValue(tag)
                drawText(word, 9f, y, paint)
                y += font * spacing.factor
            }
        } else {
            paint.color = hue
            paint.isFakeBoldText = !plain
            drawText(if (plain) "# Ordo" else "Ordo", 10f, y, paint)
            paint.isFakeBoldText = false
            y += font * spacing.factor
            repeat(5) { n ->
                if (y + font * .2f > h - 6) return@repeat
                val x = when {
                    plain -> { drawText(if (n == 0) "- [x]" else "- [ ]", 10f, y, paint); 10 + font * 3.5f }
                    kind == NewText.LIST -> { drawText(if (n == 0) "☑" else "☐", 10f, y, paint); 12 + font }
                    else -> 10f
                }
                paint.color = ink
                drawRoundRect(x, y - font * .55f, w - 11 - (n % 3) * w * .1f, y - font * .32f, 1f, 1f, paint)
                y += font * spacing.factor
            }
        }
    }
}
