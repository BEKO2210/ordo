/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import java.text.NumberFormat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextEditorFindBarBinding
import me.zhanghai.android.files.util.getColorStateListByAttr
import me.zhanghai.android.files.util.showSoftInput
import org.json.JSONObject

/** Find and replace above the text. The page does the searching; here is what is asked and what came of it. */
internal class TextEditorFindBar(
    private val binding: TextEditorFindBarBinding, readOnly: Boolean, wide: Boolean, private val page: () -> TextEditorPage?,
    private val onClose: () -> Unit
) {
    var isOpen = false
        private set

    init {
        binding.run {
            if (wide) for (row in listOf(findRow, replaceRow)) {
                row.orientation = LinearLayout.HORIZONTAL
                row.children.forEach { it.updateLayoutParams<LinearLayout.LayoutParams> { width = 0; weight = 1f } }
            }
            findReplaceButton.isVisible = !readOnly
            for (edit in listOf(findEdit, replaceEdit)) {
                edit.doAfterTextChanged { if (isOpen) search(jump = edit === findEdit) }
                edit.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_UP) close()
                    keyCode == KeyEvent.KEYCODE_ESCAPE
                }
            }
            for (toggle in listOf(findCaseButton, findWordButton, findExpressionButton)) {
                toggle.setOnClickListener { search(jump = true) }
            }
            findEdit.setOnEditorActionListener { _, _, event ->
                // A keyboard sends its key down and up, the one on the screen neither.
                if (event == null || event.action == KeyEvent.ACTION_DOWN) page()?.act("next")
                true
            }
            findNextButton.setOnClickListener { page()?.act("next") }
            findPreviousButton.setOnClickListener { page()?.act("previous") }
            findCloseButton.setOnClickListener { close() }
            findReplaceButton.setOnClickListener {
                replaceRow.isVisible = !replaceRow.isVisible
                (if (replaceRow.isVisible) replaceEdit else findEdit).requestFocus()
            }
            replaceButton.setOnClickListener { page()?.act("replace") }
            replaceAllButton.setOnClickListener { page()?.act("replaceAll") }
        }
    }

    /** Opens the bar; one line that is [selected] in the text is what to look for. */
    fun open(selected: String) {
        isOpen = true
        binding.root.isVisible = true
        if (selected.isNotEmpty() && selected.length <= MAX_PREFILLED && selected.none { it == '\n' || it == '\r' }) {
            binding.findEdit.setText(selected)
        } else {
            search(jump = false)
        }
        binding.findEdit.run {
            requestFocus()
            selectAll()
            showSoftInput()
        }
    }

    /** The page has been opened, or opened anew: it knows nothing of a search. */
    fun resume() {
        binding.root.isVisible = isOpen
        if (isOpen) search(jump = false)
    }

    fun restore() {
        isOpen = true
    }

    fun close() {
        isOpen = false
        binding.root.isVisible = false
        page()?.find(null, jump = false)
        page()?.act("focus")
        onClose()
    }

    private fun search(jump: Boolean) {
        val query = JSONObject().put("search", binding.findEdit.text.toString()).put("replace", binding.replaceEdit.text.toString())
            .put("caseSensitive", binding.findCaseButton.isChecked).put("wholeWord", binding.findWordButton.isChecked)
            .put("regexp", binding.findExpressionButton.isChecked)
        page()?.find(query, jump)
    }

    fun show(found: TextEditorPage.Found) {
        val context = binding.root.context
        val number = NumberFormat.getIntegerInstance()
        binding.findCountText.text = when {
            binding.findEdit.text.isEmpty() -> ""
            !found.valid -> context.getString(R.string.text_editor_bad_expression)
            found.count == 0 -> context.getString(R.string.text_editor_no_match)
            else -> {
                val count = number.format(found.count) + if (found.more) "+" else ""
                if (found.index == 0) count else "${number.format(found.index)}/$count"
            }
        }
        for (button in binding.run { listOf(findNextButton, findPreviousButton, replaceButton, replaceAllButton) }) {
            button.setUsable(found.count > 0)
        }
    }
}

/** A row of what a phone's keyboard hides or lacks. */
internal class TextEditorKeyBar(row: LinearLayout, wide: Boolean, private val act: (String, String?) -> Unit) {
    // The width of a large screen's bar, once it has one.
    private var room = 0
    private var hasFormats: Boolean? = null
    private val undo = icon(row, "undo", R.string.image_editor_undo, R.drawable.studio_undo_icon_24dp)
    private val redo = icon(row, "redo", R.string.image_editor_redo, R.drawable.studio_redo_icon_24dp)
    private val formats = FORMATS.map { (command, label, icon) -> icon(row, command, label, icon) }

    init {
        icon(row, "outdent", R.string.text_editor_outdent, R.drawable.text_editor_outdent_icon_24dp)
        icon(row, "indent", R.string.text_editor_indent, R.drawable.text_editor_indent_icon_24dp)
        for (key in KEYS) {
            val button = TextView(row.context, null, 0, R.style.Widget_Ordo_TextEditor_Key)
            button.text = key.toString()
            button.setOnClickListener { act("insert", key.toString()) }
            row.addView(button, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        setHistory(canUndo = false, canRedo = false)
        if (wide) {
            // In the middle, and only whole keys: the keyboard of a large screen has the others. On a phone the row scrolls.
            val bar = row.parent as View
            var shown = 0
            // The room also changes with the edges of the back gesture.
            bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                room = bar.width - bar.paddingLeft - bar.paddingRight
                if (room != shown) bar.post { showWholeKeys(row) }
                shown = room
            }
        }
        showFormats(false)
    }

    /** What Markdown is written with, before the other keys. */
    fun showFormats(shown: Boolean) {
        if (hasFormats == shown) return
        hasFormats = shown
        formats.forEach { it.isVisible = shown }
        if (room > 0) showWholeKeys(formats.first().parent as LinearLayout)
    }

    private fun showWholeKeys(row: LinearLayout) {
        var used = 0
        for (key in row.children) {
            if (hasFormats == false && key in formats) continue
            key.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            used += maxOf(key.measuredWidth, row.resources.getDimensionPixelSize(R.dimen.text_editor_key))
            key.isVisible = used <= room
        }
    }

    private fun icon(row: LinearLayout, command: String, @StringRes label: Int, @DrawableRes icon: Int): View {
        val size = row.resources.getDimensionPixelSize(R.dimen.text_editor_key)
        return ImageButton(row.context, null, 0, R.style.Widget_Ordo_TextEditor_Icon).also {
            it.setImageResource(icon)
            it.imageTintList = row.context.getColorStateListByAttr(androidx.appcompat.R.attr.colorControlNormal)
            it.contentDescription = row.context.getString(label)
            it.setOnClickListener { act(command, null) }
            row.addView(it, size, size)
        }
    }

    fun setHistory(canUndo: Boolean, canRedo: Boolean) {
        undo.setUsable(canUndo)
        redo.setUsable(canRedo)
    }
}

private fun View.setUsable(usable: Boolean) {
    isEnabled = usable
    alpha = if (usable) 1f else 0.38f
}

private const val MAX_PREFILLED = 100
private val FORMATS = listOf(
    Triple("bold", R.string.text_editor_bold, R.drawable.text_editor_bold_icon_24dp),
    Triple("heading", R.string.text_editor_heading, R.drawable.text_editor_heading_icon_24dp),
    Triple("bullets", R.string.text_editor_list, R.drawable.settings_list_motion_icon_white_24dp),
    Triple("tasks", R.string.text_editor_task, R.drawable.text_editor_task_icon_24dp),
    Triple("link", R.string.text_editor_link, R.drawable.link_line_icon_24dp),
    Triple("table", R.string.text_editor_table, R.drawable.text_editor_table_icon_24dp)
)
private const val KEYS = "{}()[]<>\"'`;:=/\\|&#*_-+$@!?%~^"
