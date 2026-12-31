/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.text.InputFilter
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.BitSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.databinding.TextEditorFragmentBinding

/** Only visible blocks have a TextView or a layout. The text itself stays in the view model on rotation. */
internal class LargeTextReader(
    private val source: LargeText, private val binding: TextEditorFragmentBinding,
    private val scope: CoroutineScope, private val show: (TextEditorPage.Found) -> Unit
) : RecyclerView.Adapter<LargeTextReader.Row>() {
    class Row(val label: TextView) : RecyclerView.ViewHolder(label)

    private val field = binding.textEdit
    private val manager = LinearLayoutManager(field.context)
    private val list = RecyclerView(field.context).apply {
        isSaveEnabled = false
        layoutManager = manager
        isVerticalScrollBarEnabled = true
        itemAnimator = null
        adapter = this@LargeTextReader
        setPadding(field.paddingLeft, 0, field.paddingRight, field.paddingBottom)
    }
    private var searchJob: Job? = null
    private var results = BitSet()
    private var total = 0
    private var current = -1
    private var number = 0
    private var length = 0

    init {
        binding.pageFrame.addView(list)
        binding.readOnlyHint.isVisible = true
        binding.findBar.findEdit.filters = arrayOf(InputFilter.LengthFilter(LargeText.BLOCK))
    }

    override fun getItemCount() = source.blocks.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Row(TextView(parent.context).apply {
        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        isSaveEnabled = false
        includeFontPadding = false
        breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        setTextIsSelectable(true)
    })

    override fun onBindViewHolder(holder: Row, position: Int) = with(holder.label) {
        val block = source.blocks[position]
        // A row boundary already starts a new line.
        val value = when {
            position == itemCount - 1 -> block.text
            block.text.endsWith("\r\n") -> block.text.dropLast(2)
            else -> block.text.removeSuffix("\n")
        }
        typeface = field.typeface
        setTextSize(TypedValue.COMPLEX_UNIT_PX, field.textSize)
        setLineSpacing(field.lineSpacingExtra, field.lineSpacingMultiplier)
        setTextColor(field.currentTextColor)
        highlightColor = field.highlightColor
        val start = (current - block.start).coerceAtLeast(0)
        val end = (current + length - block.start).coerceAtMost(value.length)
        text = if (current >= 0 && start < end) SpannableString(value).apply {
            setSpan(BackgroundColorSpan(field.highlightColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else value
    }

    fun offset(): Int? {
        val position = manager.findFirstVisibleItemPosition()
        val row = manager.findViewByPosition(position) as? TextView ?: return null
        val layout = row.layout ?: return null
        return source.blocks[position].start + layout.getLineStart(layout.getLineForVertical(-row.top))
    }

    fun jump(offset: Int) {
        val position = source.blockAt(offset)
        manager.scrollToPositionWithOffset(position, 0)
        list.doOnNextLayout {
            val row = manager.findViewByPosition(position) as? TextView ?: return@doOnNextLayout
            val layout = row.layout ?: return@doOnNextLayout
            val start = (offset - source.blocks[position].start).coerceIn(0, row.length())
            val top = row.top + layout.getLineTop(layout.getLineForOffset(start))
            if (top > 0) list.post { list.scrollBy(0, top) }
        }
    }

    fun find(query: String, matchCase: Boolean) {
        searchJob?.cancel()
        results = BitSet()
        total = 0
        current = -1
        length = query.length
        notifyDataSetChanged()
        binding.findBar.findCountText.text = ""
        if (query.isEmpty()) return
        searchJob = scope.launch {
            delay(180)
            results = runInterruptible(Dispatchers.Default) { source.find(query, matchCase) }
            total = results.cardinality()
            current = results.nextSetBit(0)
            number = if (current < 0) 0 else 1
            showCurrent()
        }
    }

    fun step(forward: Boolean) {
        if (current < 0) return
        if (forward) {
            number = if (number == total) 1 else number + 1
            current = results.nextSetBit(if (number == 1) 0 else current + 1)
        } else {
            number = if (number == 1) total else number - 1
            current = results.previousSetBit(if (number == total) results.length() - 1 else current - 1)
        }
        showCurrent()
    }

    private fun showCurrent() {
        show(TextEditorPage.Found(true, number, total, false))
        if (current < 0) return
        notifyDataSetChanged()
        jump(current)
    }

    fun close() {
        searchJob?.cancel()
        list.adapter = null
        binding.pageFrame.removeView(list)
        binding.readOnlyHint.isVisible = false
        binding.findBar.findEdit.filters = emptyArray()
    }
}
