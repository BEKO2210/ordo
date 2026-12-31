/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.app.Activity
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnAttach
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.WordLabel
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.neutralRaised
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.checkedColors

/** Only fixed examples go into the sheet, even when the editor holds a private text. */
internal fun LibrarySheet.writing(
    activity: Activity, kind: TextEditorKind, hasPage: Boolean, view: String,
    chooseView: (String) -> Unit, size: () -> Int, step: (Boolean) -> Unit, refresh: () -> Unit
) {
    fun dp(value: Int) = activity.dpToDimensionPixelSize(value)
    val ink = activity.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    if (hasPage) group(R.string.text_tool_write, R.drawable.edit_line_icon_24dp) {
        if (kind.hasFormat) {
            pictures(listOf(false, true), view == "read",
                { if (it) R.string.text_editor_formatted else R.string.text_editor_plain },
                { TextExample(activity, NewText.LIST, plain = !it) }, 52
            ) { chooseView(if (it) "read" else "write") }
        }
        if (view != "read") {
            for ((label, setting) in listOf(R.string.text_editor_wrap to kind.wrap, R.string.text_editor_line_numbers to kind.lineNumbers)) {
                add(MaterialSwitch(activity).apply {
                    setText(label)
                    setTextColor(ink)
                    textSize = 14f
                    isChecked = setting.valueCompat
                    minHeight = dp(48)
                    setPaddingRelative(dp(8), 0, dp(8), 0)
                    // Video styles the sheet before showing it. Match Text's paper and size controls.
                    doOnAttach {
                        val accent = activity.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
                        trackTintList = checkedColors(accent, ColorUtils.setAlphaComponent(ink, 0x2E))
                        thumbTintList = checkedColors(onTile(accent), ColorUtils.setAlphaComponent(ink, 0xB3))
                    }
                    setOnCheckedChangeListener { _, on -> setting.putValue(on); refresh() }
                })
            }
        }
    }

    group(R.string.settings_section_appearance, R.drawable.palette_line_icon_24dp) {
        val sample = TextExample(activity, NewText.LIST).apply {
            layoutParams = LinearLayout.LayoutParams(-1, dp(76))
        }
        add(sample)
        val number = TextView(activity).apply {
            gravity = Gravity.CENTER
            setTextColor(ink)
            textSize = 16f
        }
        fun update() {
            sample.paper = TextPaper.current(activity)
            sample.spacing = TextSpacing.current
            sample.size = size().toFloat()
            sample.invalidate()
            number.text = java.text.NumberFormat.getIntegerInstance().format(size())
            number.contentDescription = activity.getString(R.string.text_editor_text_size) + " " + number.text
        }
        update()
        val sizing = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(10), 0, dp(9)) }
            addView(WordLabel(activity).apply {
                setText(R.string.text_editor_text_size)
                setTextColor(ink)
                textSize = 14f
                setPaddingRelative(dp(8), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        add(sizing)
        for (larger in listOf(false, true)) {
            if (larger) sizing.addView(number, LinearLayout.LayoutParams(dp(42), -2))
            val button = activity.layoutInflater.inflate(R.layout.pdf_tool, sizing, false) as MaterialButton
            button.apply {
                text = if (larger) "+" else "−"
                minWidth = 0
                minHeight = dp(48)
                setPadding(0, 0, 0, 0)
                cornerRadius = dp(24)
                backgroundTintList = ColorStateList.valueOf(neutralRaised(activity))
                textSize = 22f
                contentDescription = activity.getString(if (larger) R.string.text_editor_bigger else R.string.text_editor_smaller)
                setOnClickListener { step(larger); update() }
            }
            sizing.addView(button, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        pictures(TextSpacing.entries, sample.spacing, TextSpacing::label, {
            TextExample(activity, NewText.NOTE, miniature = true).apply { spacing = it }
        }, height = 45, stayOpen = true, description = R.string.text_tool_spacing) {
            TextSpacing.current = it
            update()
            refresh()
        }
        add(android.widget.Space(activity).apply { layoutParams = LinearLayout.LayoutParams(-1, dp(5)) })
        pictures(TextPaper.entries, sample.paper, TextPaper::label, {
            TextExample(activity, NewText.NOTE, miniature = true).apply { paper = it }
        }, height = 45, stayOpen = true, description = R.string.text_tool_paper) {
            it.select()
            update()
            refresh()
        }
    }
}
