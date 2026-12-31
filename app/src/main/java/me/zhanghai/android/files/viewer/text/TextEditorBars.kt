/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import java.text.NumberFormat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextEditorFindBarBinding
import me.zhanghai.android.files.design.keepWordsWhole
import me.zhanghai.android.files.util.showSoftInput
import me.zhanghai.android.files.util.hideSoftInput
import org.json.JSONObject

/** Find and replace above the text. The page does the searching; here is what is asked and what came of it. */
internal class TextEditorFindBar(
    private val binding: TextEditorFindBarBinding, private val readOnly: Boolean, wide: Boolean, private val page: () -> TextEditorPage?,
    private val onClose: () -> Unit
) {
    var reader: LargeTextReader? = null
        set(value) {
            field = value
            binding.findReplaceButton.isVisible = !readOnly && value == null
            binding.findExpressionButton.isVisible = value == null
            binding.findWordButton.isVisible = value == null
            if (value != null) binding.replaceRow.isVisible = false
        }

    private fun step(forward: Boolean) {
        reader?.step(forward) ?: page()?.act(if (forward) "next" else "previous")
    }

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
                if (event == null || event.action == KeyEvent.ACTION_DOWN) step(true)
                if (event == null) findEdit.hideSoftInput()
                true
            }
            findNextButton.setOnClickListener { step(true) }
            findPreviousButton.setOnClickListener { step(false) }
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
        reader?.find("", false)
        page()?.find(null, jump = false)
        page()?.act("focus")
        onClose()
    }

    private fun search(jump: Boolean) {
        reader?.let {
            it.find(binding.findEdit.text.toString(), binding.findCaseButton.isChecked)
            return
        }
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

/** One thing to do with the text: its command (main.js), its word and its sign. With [writesOn] the next thing is to type. */
private class Tool(val command: String, @StringRes val label: Int, @DrawableRes val icon: Int, val writesOn: Boolean = false)

/**
 * Below the text: five places at most that always fit, each a sign and a word, for what a file of this kind needs most. The last one, "More",
 * opens a quiet [panel] above with all the others; the text stays in sight and can be written on in between.
 */
internal class TextEditorToolBar(
    private val bar: LinearLayout, private val panel: NestedScrollView, private val isWide: Boolean, private val act: (String, String?) -> Unit,
    private val onPanel: (isOpen: Boolean) -> Unit, private val onWriteOn: () -> Unit
) {
    private val content = panel.getChildAt(0) as LinearLayout
    private var kind: TextEditorKind? = null
    private var hasComments = false
    private var canUndo = false
    private var canRedo = false
    private val undoButtons = mutableListOf<View>()
    private val redoButtons = mutableListOf<View>()
    private lateinit var brackets: View
    private lateinit var more: View

    /** Which of the two the panel shows: "brackets", "more" or nothing. */
    private var shown: String? = null
    val isPanelOpen get() = shown != null

    init {
        // On a large screen the places stand together in the middle.
        if (isWide) bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val room = (bar.width - bar.childCount * bar.resources.getDimensionPixelSize(R.dimen.text_editor_tool_most)).coerceAtLeast(0) / 2
            if (room != bar.paddingLeft) bar.post { bar.setPadding(room, 0, room, 0) }
        }
    }

    fun show(kind: TextEditorKind, hasComments: Boolean) {
        if (this.kind?.let { it.isMarkdown == kind.isMarkdown && it.isProse == kind.isProse } == true && this.hasComments == hasComments) return
        this.kind = kind
        this.hasComments = hasComments
        closePanel()
        bar.removeAllViews()
        undoButtons.clear()
        redoButtons.clear()
        if (isWide) HISTORY.forEach { bar.addPlace(it) }
        for (tool in when {
            kind.isMarkdown -> listOf(HEADING, BOLD, LIST, TASK)
            kind.isProse -> listOf(LIST, TASK, INDENT, OUTDENT)
            else -> listOf(INDENT, OUTDENT)
        }) bar.addPlace(tool)
        brackets = button(BRACKETS) { toggle(BRACKETS.command) }
        if (!kind.isProse) bar.addPlace(brackets)
        if (!kind.isProse && hasComments) bar.addPlace(COMMENT)
        more = button(MORE) { toggle(MORE.command) }
        bar.addPlace(more)
        setHistory(canUndo, canRedo)
    }

    private fun toggle(wanted: String) = if (shown == wanted) closePanel() else openPanel(wanted)

    private fun openPanel(wanted: String) {
        val kind = kind ?: return
        val wasOpen = isPanelOpen
        shown = wanted
        content.removeAllViews()
        undoButtons.retainAll { it.parent === bar }
        redoButtons.retainAll { it.parent === bar }
        if (wanted == MORE.command) {
            val tools = (if (isWide) emptyList() else HISTORY) +
                (if (kind.isMarkdown) listOf(ITALIC, QUOTE, LINK, TABLE, CODE_BLOCK, RULE, INDENT, OUTDENT) else emptyList()) + SIZES
            addGrid(tools.map { tool ->
                button(tool) {
                    act(tool.command, null)
                    if (tool.writesOn) {
                        closePanel()
                        onWriteOn()
                    }
                }
            }, R.dimen.text_editor_tool)
            content.addView(TextView(content.context, null, 0, R.style.Widget_Ordo_TextEditor_PanelHeading).apply {
                setText(R.string.text_editor_signs)
                ViewCompat.setAccessibilityHeading(this, true)
            })
        }
        // Code reads from left to right, and a bracket would turn around otherwise.
        addGrid(SIGNS.map { sign ->
            Button(content.context, null, 0, R.style.Widget_Ordo_TextEditor_Key).apply {
                text = sign.toString()
                setOnClickListener { act("insert", sign.toString()) }
            }
        }, R.dimen.text_editor_key, isLeftToRight = true)
        setHistory(canUndo, canRedo)
        markOpen()
        panel.scrollTo(0, 0)
        panel.isVisible = true
        if (!wasOpen) onPanel(true)
        fitPanel()
    }

    /** The panel is as high as it needs to be, but leaves the larger part to the text. */
    fun fitPanel() {
        if (!isPanelOpen) return
        val pane = panel.parent as View
        content.measure(View.MeasureSpec.makeMeasureSpec(pane.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        content.layout(0, 0, content.measuredWidth, content.measuredHeight)
        val most = pane.height * 45 / 100
        // Whole rows only; the bar at the side tells that there are more.
        val height = if (content.measuredHeight <= most) content.measuredHeight
        else content.children.map { it.bottom }.lastOrNull { it <= most } ?: most
        if (panel.layoutParams.height != height) panel.updateLayoutParams { this.height = height }
    }

    fun closePanel() {
        if (!isPanelOpen) return
        shown = null
        panel.isVisible = false
        markOpen()
        onPanel(false)
    }

    private fun markOpen() {
        for ((button, command) in listOf(brackets to BRACKETS.command, more to MORE.command)) {
            button.isSelected = shown == command
        }
    }

    private fun addGrid(cells: List<View>, @DimenRes least: Int, isLeftToRight: Boolean = false) {
        val scale = if (least == R.dimen.text_editor_tool) content.resources.configuration.fontScale.coerceIn(1f, 1.4f) else 1f
        val columns = (((panel.parent as View).width - content.paddingLeft - content.paddingRight) /
            (content.resources.getDimensionPixelSize(least) * scale)).toInt().coerceIn(3, maxOf(3, cells.size))
        for (row in cells.chunked(columns)) {
            content.addView(LinearLayout(content.context).apply {
                isBaselineAligned = false
                if (isLeftToRight) layoutDirection = View.LAYOUT_DIRECTION_LTR
                row.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
                // The last row keeps to the columns above it.
                repeat(columns - row.size) { addView(View(context), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
            })
        }
    }

    private fun LinearLayout.addPlace(tool: Tool) = addPlace(button(tool) { act(tool.command, null) })

    private fun LinearLayout.addPlace(button: View) = addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))

    private fun button(tool: Tool, onClick: () -> Unit): View =
        Button(bar.context, null, 0, R.style.Widget_Ordo_TextEditor_Tool).apply {
            setText(tool.label)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, tool.icon, 0, 0)
            TextViewCompat.setCompoundDrawableTintList(this, textColors)
            keepWordsWhole()
            setOnClickListener { onClick() }
            when (tool.command) {
                "undo" -> undoButtons += this
                "redo" -> redoButtons += this
            }
        }

    fun setHistory(canUndo: Boolean, canRedo: Boolean) {
        this.canUndo = canUndo
        this.canRedo = canRedo
        undoButtons.forEach { it.setUsable(canUndo) }
        redoButtons.forEach { it.setUsable(canRedo) }
    }

    companion object {
        private val HEADING = Tool("heading", R.string.text_editor_heading, R.drawable.text_editor_heading_icon_24dp)
        private val BOLD = Tool("bold", R.string.text_editor_bold, R.drawable.text_editor_bold_icon_24dp)
        private val LIST = Tool("bullets", R.string.text_editor_list, R.drawable.settings_list_motion_icon_white_24dp)
        private val TASK = Tool("tasks", R.string.text_editor_task, R.drawable.text_editor_task_icon_24dp)
        private val INDENT = Tool("indent", R.string.text_editor_indent, R.drawable.text_editor_indent_icon_24dp)
        private val OUTDENT = Tool("outdent", R.string.text_editor_outdent, R.drawable.text_editor_outdent_icon_24dp)
        private val BRACKETS = Tool("brackets", R.string.text_editor_brackets, R.drawable.text_editor_brackets_icon_24dp)
        private val COMMENT = Tool("comment", R.string.text_editor_comment, R.drawable.text_editor_comment_icon_24dp)
        private val MORE = Tool("more", R.string.page_form_more, R.drawable.more_line_icon_24dp)
        private val ITALIC = Tool("italic", R.string.text_editor_italic, R.drawable.text_editor_italic_icon_24dp, writesOn = true)
        private val QUOTE = Tool("quote", R.string.text_editor_quote, R.drawable.text_editor_quote_icon_24dp, writesOn = true)
        private val LINK = Tool("link", R.string.text_editor_link, R.drawable.link_line_icon_24dp, writesOn = true)
        private val TABLE = Tool("table", R.string.text_editor_table, R.drawable.text_editor_table_icon_24dp, writesOn = true)
        private val CODE_BLOCK = Tool("codeBlock", R.string.text_editor_code_block, R.drawable.text_editor_code_block_icon_24dp, writesOn = true)
        private val RULE = Tool("rule", R.string.text_editor_rule, R.drawable.text_editor_rule_icon_24dp, writesOn = true)
        private val HISTORY = listOf(
            Tool("undo", R.string.image_editor_undo, R.drawable.studio_undo_icon_24dp), Tool("redo", R.string.image_editor_redo, R.drawable.studio_redo_icon_24dp)
        )

        /** Of the app, not of the page. */
        const val LARGER = "larger"
        const val SMALLER = "smaller"
        private val SIZES = listOf(
            Tool(LARGER, R.string.text_editor_bigger, R.drawable.text_editor_bigger_icon_24dp),
            Tool(SMALLER, R.string.text_editor_smaller, R.drawable.text_editor_smaller_icon_24dp)
        )
        private const val SIGNS = "(){}[]<>\"'`;:=/\\|&#*_-+$@!?%~^"
    }
}

private fun View.setUsable(usable: Boolean) {
    isEnabled = usable
    alpha = if (usable) 1f else 0.38f
}

private const val MAX_PREFILLED = 100
