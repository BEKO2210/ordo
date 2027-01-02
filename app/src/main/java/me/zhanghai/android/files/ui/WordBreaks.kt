/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.icu.text.BreakIterator
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.widget.TextView

/**
 * The owner's rule that a word never breaks in the middle ("Absp-ielen", "Zufäll-ig"). Debug builds check every
 * visible text on screen with it (e2e/no-midword-breaks.sh reads what they log).
 */
object WordBreaks {
    /**
     * The line breaks of [text] that cut a word: a break whose characters on both sides are letters or digits of a
     * script that separates words with spaces. [lineEnds] are the layout's line ends (exclusive), the last one
     * included or not; lines that end in an ellipsis are left out by the caller.
     */
    fun midWord(text: CharSequence, lineEnds: IntArray): List<Int> =
        lineEnds.filter { end -> insideWord(text, end) }

    internal fun insideWord(text: CharSequence, end: Int): Boolean =
        end > 0 && end < text.length && isWordChar(text[end - 1]) && isWordChar(text[end])

    /**
     * A file name for a label of two lines: it may wrap after its dots, dashes and underscores ("01-first-light.|mp3")
     * instead of inside a word. With hyphenation off, Android's line breaker does not break after '-' either and cut
     * such names anywhere ("01-first-light.m|p3"); a zero-width space after each separator gives it the chance.
     */
    fun breakableName(name: String): String =
        CAMEL.replace(SEPARATOR.replace(name, "$1$ZERO_WIDTH_SPACE"), ZERO_WIDTH_SPACE)

    private const val ZERO_WIDTH_SPACE = "\u200B"
    private val SEPARATOR = Regex("(?<=.)([._-])(?=\\S)")
    // "featureGraphic.png" may wrap at its inner capital: "feature" / "Graphic.png".
    private val CAMEL = Regex("(?<=\\p{Ll})(?=\\p{Lu})")

    /**
     * For a label of a few lines: once laid out, a text that still breaks inside a word (one long word without any
     * place to wrap) becomes a single line shortened [where], so the word is cut by "…" and never wrapped.
     */
    fun keepWordsWhole(view: TextView, where: TextUtils.TruncateAt = TextUtils.TruncateAt.MIDDLE) {
        view.post {
            val layout = view.layout ?: return@post
            val ends = IntArray((layout.lineCount - 1).coerceAtLeast(0)) { layout.getLineEnd(it) }
            if (midWord(layout.text, ends).isNotEmpty()) {
                view.maxLines = 1
                view.ellipsize = where
            }
        }
    }

    /**
     * Shows a file name on up to two lines, shortened [where] the user chose. Android itself shortens more than one
     * line only at the end, so the beginning and the middle are cut here, once the width is known.
     */
    fun showName(view: TextView, name: String, where: TextUtils.TruncateAt) {
        // A marquee needs a single line.
        val cut = if (where == TextUtils.TruncateAt.MARQUEE) TextUtils.TruncateAt.END else where
        val full = breakableName(name)
        view.maxLines = 2
        view.ellipsize = TextUtils.TruncateAt.END
        view.text = full
        if (cut != TextUtils.TruncateAt.END) {
            view.post {
                val width = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
                // The row may show another file by now.
                if (width <= 0 || view.text.toString() != full) return@post
                val shortened = shortened(name, cut) { lines(view, it, width) } ?: return@post
                view.text = shortened
                // A screen reader gets the whole name; a folder already has its own description.
                if (view.contentDescription == null) view.contentDescription = name
            }
        }
        keepWordsWhole(view, cut)
    }

    /** The longest shortened [name] that fits two lines without breaking a word; null to leave it as it is. */
    internal fun shortened(name: String, where: TextUtils.TruncateAt, lines: (String) -> Layout): String? {
        fun midWord(layout: Layout) =
            midWord(layout.text, IntArray(layout.lineCount - 1) { layout.getLineEnd(it) }).isNotEmpty()
        val whole = lines(breakableName(name))
        // One long word: keepWordsWhole makes it a single line.
        if (whole.lineCount <= 2 || insideWord(whole.text, whole.getLineEnd(0))) return null
        // Index graphemes once so every probe can look up both cuts directly.
        val breaks = BreakIterator.getCharacterInstance().apply { setText(name) }
        val offsets = IntArray(name.length + 1)
        var size = 0
        while (true) {
            val end = breaks.next()
            if (end == BreakIterator.DONE) break
            // Older ICU versions split emoji at joiners and skin tone modifiers.
            if (end < name.length && (name[end - 1] == '\u200D' || name[end] == '\u200D' ||
                    name.codePointAt(end) in 0x1F3FB..0x1F3FF)) continue
            offsets[++size] = end
        }
        if (size < 2) return null
        fun keep(count: Int): String {
            var head = if (where == TextUtils.TruncateAt.MIDDLE) (count + 1) / 2 else 0
            var tail = size - (count - head)
            while (head > 0 && name[offsets[head] - 1].isWhitespace()) --head
            while (tail < size && name[offsets[tail]].isWhitespace()) ++tail
            return breakableName(name.substring(0, offsets[head])) + "…" + ZERO_WIDTH_SPACE +
                breakableName(name.substring(offsets[tail]))
        }
        var low = 1
        var high = size - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (lines(keep(middle)).lineCount <= 2) low = middle else high = middle - 1
        }
        return (low downTo (low / 2).coerceAtLeast(1)).asSequence().map(::keep)
            .firstOrNull { text -> lines(text).let { it.lineCount <= 2 && !midWord(it) } }
    }

    private fun lines(view: TextView, text: String, width: Int): Layout =
        StaticLayout.Builder.obtain(text, 0, text.length, view.paint, width)
            .setBreakStrategy(view.breakStrategy)
            .setHyphenationFrequency(view.hyphenationFrequency)
            .build()

    private fun isWordChar(char: Char): Boolean {
        if (!char.isLetterOrDigit()) return false
        // Chinese, Japanese and Thai break between letters by design.
        return when (Character.UnicodeScript.of(char.code)) {
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER,
            Character.UnicodeScript.MYANMAR -> false
            else -> true
        }
    }
}
