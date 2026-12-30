/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.RectF
import android.os.Parcelable
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import java.text.NumberFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PdfFindBarBinding
import me.zhanghai.android.files.util.hideSoftInput
import me.zhanghai.android.files.util.showSoftInput

/** A place that was found: its page from 0, where it starts in the text of the page, and its boxes there. */
internal class PdfHit(val page: Int, val start: Int, val rows: List<RectF>)

/** Finds a text in all pages, from the one that is read to the end and then from the beginning. */
internal class PdfSearch(
    private val binding: PdfFindBarBinding,
    private val scope: CoroutineScope,
    private val pages: PdfPages,
    private val pageNow: () -> Int,
    /** What is found on the pages has changed; with a place, that one is to be shown. */
    private val onFound: (PdfHit?) -> Unit,
    private val onOpenChange: (Boolean) -> Unit,
    private val textDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    @Parcelize
    class State(val query: String, val page: Int, val start: Int) : Parcelable

    var isOpen = false
        private set
    var current: PdfHit? = null
        private set
    private val hits = arrayOfNulls<List<PdfHit>>(pages.count)
    /** The boxes of all hits of a page, to draw them. */
    private val boxes = arrayOfNulls<PdfBoxes>(pages.count)
    private var count = 0
    private var job: Job? = null
    private var hasText = false
    private var hasGaps = false
    private var hasGivenUp = false
    /** "Next" was asked for at the last hit so far. */
    private var isNextWanted = false
    private val number = NumberFormat.getIntegerInstance()

    val state get() = if (isOpen) State(binding.findEdit.text.toString(), current?.page ?: pageNow(), current?.start ?: 0) else null

    fun boxesOn(page: Int): PdfBoxes? = boxes[page]

    init {
        binding.run {
            // A phone on its side has no height for a second line.
            if (root.resources.configuration.screenWidthDp >= 600) {
                root.orientation = LinearLayout.HORIZONTAL
                for (half in listOf(findRow, findCountText)) half.updateLayoutParams<LinearLayout.LayoutParams> { width = 0; weight = 1f }
            }
            findEdit.doAfterTextChanged { if (isOpen) search(pageNow(), 0, waitMs = TYPING_MS) }
            findEdit.setOnEditorActionListener { _, _, event ->
                // A keyboard sends its key down and up, the one on the screen neither.
                if (event == null || event.action == KeyEvent.ACTION_DOWN) {
                    step(1)
                    if (event == null) findEdit.hideSoftInput()
                }
                true
            }
            findEdit.setOnKeyListener { _, key, event ->
                if (key == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_UP) close()
                key == KeyEvent.KEYCODE_ESCAPE
            }
            findNextButton.setOnClickListener { step(1) }
            findPreviousButton.setOnClickListener { step(-1) }
            findCloseButton.setOnClickListener { close() }
        }
    }

    fun open() {
        val wasOpen = isOpen
        show()
        // What was looked for last is still there.
        if (!wasOpen) search(pageNow(), 0, waitMs = 0)
        binding.findEdit.run {
            requestFocus()
            selectAll()
            showSoftInput()
        }
    }

    /** After a rotation, and after Android had ended the app: from the place that was shown. */
    fun restore(state: State) {
        binding.findEdit.setText(state.query)
        show()
        search(state.page.coerceIn(0, pages.count - 1), state.start, waitMs = 0)
    }

    private fun show() {
        if (isOpen) return
        isOpen = true
        binding.root.isVisible = true
        onOpenChange(true)
        showCount()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        binding.findEdit.hideSoftInput()
        binding.root.isVisible = false
        reset()
        onFound(null)
        onOpenChange(false)
    }

    private fun reset() {
        job?.cancel()
        job = null
        hits.fill(null)
        boxes.fill(null)
        count = 0
        current = null
        hasText = false
        hasGaps = false
        hasGivenUp = false
        isNextWanted = false
    }

    private fun search(fromPage: Int, fromStart: Int, waitMs: Long) {
        reset()
        onFound(null)
        val query = binding.findEdit.text.toString()
        if (query.isBlank()) {
            showCount()
            return
        }
        // A restored search has no typing delay and can finish before launch returns.
        // Publish the job first so its completion cannot be overwritten with a finished job.
        val running = scope.launch(start = CoroutineStart.LAZY) {
            delay(waitMs)
            val stops = pages.stops
            for (step in 0 until pages.count) {
                if (pages.isReplaced) return@launch
                val page = (fromPage + step) % pages.count
                val found = withContext(textDispatcher) {
                    // Give a queued draw a head start, but don't wait for an empty queue while scrolling.
                    // PdfPages.text and draw still take the same lock.
                    if (pages.isDrawing) delay(DRAWING_MS)
                    pages.text(page)?.let { text ->
                        val found = text.find(query, MAX_HITS - count).map {
                            PdfHit(page, it.first, text.Part(it.first, it.last + 1).rows().take(MAX_ROWS))
                        }
                        Triple(text.isBlank, found, PdfBoxes.of(found.flatMap { it.rows }))
                    }
                }
                if (found == null) hasGaps = true else {
                    if (!found.first) hasText = true
                    boxes[page] = found.third
                    add(page, found.second, if (step == 0) fromStart else 0)
                }
                showCount()
                // Each one starts the isolated process anew: a document made for it would go on for hours.
                if (pages.stopsInARow >= MAX_STOPS_IN_A_ROW || pages.stops - stops >= MAX_STOPS) hasGivenUp = true
                if (count >= MAX_HITS || hasGivenUp) break
            }
            // Only before the place the search began at.
            if (current == null || isNextWanted) goTo(all().firstOrNull())
            job = null
            showCount()
        }
        job = running
        showCount()
        running.start()
    }

    private fun add(page: Int, found: List<PdfHit>, from: Int) {
        if (found.isEmpty()) return
        hits[page] = found
        count += found.size
        when {
            current == null -> found.firstOrNull { it.start >= from }?.let(::goTo) ?: onFound(null)
            isNextWanted -> goTo(found.first())
            else -> onFound(null)
        }
    }

    private fun all() = hits.asSequence().filterNotNull().flatten()

    private fun step(by: Int) {
        val now = current ?: return
        val all = all().toList()
        val at = all.indexOf(now) + by
        // Not back to the first one while later pages are still to come.
        if (by > 0 && job != null && all.getOrNull(at) == null) {
            isNextWanted = true
            return
        }
        goTo(all[at.mod(all.size)])
    }

    private fun goTo(hit: PdfHit?) {
        isNextWanted = false
        current = hit
        onFound(hit)
        showCount()
    }

    private fun showCount() {
        val context = binding.root.context
        val isRunning = job != null
        val now = current
        binding.findCountText.run {
            // TalkBack reads the result, not every step on the way.
            accessibilityLiveRegion = if (isRunning) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
            text = when {
                binding.findEdit.text.isBlank() -> ""
                isRunning -> if (count == 0) "…" else "${number.format(count)}…"
                now == null -> when {
                    hasGivenUp -> context.getString(R.string.pdf_viewer_find_gave_up)
                    hasGaps -> context.getString(R.string.pdf_viewer_find_gaps)
                    !hasText -> context.getString(R.string.pdf_viewer_find_no_text)
                    else -> context.getString(R.string.text_editor_no_match)
                }
                else -> "${number.format(all().indexOf(now) + 1)}/${number.format(count)}" + (if (hasGaps || count >= MAX_HITS) "+" else "") +
                    if (hasGivenUp) "\n" + context.getString(R.string.pdf_viewer_find_gave_up) else ""
            }
            contentDescription = when {
                count == 0 -> null
                isRunning || now == null -> context.resources.getQuantityString(R.plurals.pdf_viewer_matches_format, count, count)
                hasGivenUp -> null
                else -> context.getString(R.string.pdf_viewer_match_format, all().indexOf(now) + 1, count)
            }
        }
        for (button in listOf(binding.findNextButton, binding.findPreviousButton)) {
            button.isEnabled = now != null
            button.alpha = if (now != null) 1f else 0.38f
        }
    }

    private companion object {
        const val TYPING_MS = 300L
        const val DRAWING_MS = 20L
        const val MAX_HITS = 10_000
        /** Of one hit: its words can stand on many rows. */
        const val MAX_ROWS = 100
        const val MAX_STOPS_IN_A_ROW = 3
        const val MAX_STOPS = 10
    }
}
