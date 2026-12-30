/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.DialogInterface
import android.text.InputType
import android.view.LayoutInflater
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.NameDialogFragment
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show

/** Asks for a line of the text, counted from 1 like the numbers beside it. */
class GoToLineDialogFragment : NameDialogFragment() {
    private val args by args<Args>()

    override val listener: Listener
        get() = super.listener as Listener

    @StringRes
    override val titleRes: Int = R.string.text_editor_go_to_line

    override val initialName: String
        get() = args.line.toString()

    override fun onInflateBinding(inflater: LayoutInflater): Binding =
        super.onInflateBinding(inflater).also {
            it.nameEdit.inputType = InputType.TYPE_CLASS_NUMBER
            it.nameLayout.hint = getString(R.string.text_editor_line)
            it.nameLayout.suffixText = getString(R.string.pdf_viewer_page_count_format, args.count)
        }

    override fun isNameValid(name: String): Boolean = super.isNameValid(name) && name.isNotEmpty()

    override fun onOk(name: String) {
        // A number too large is the last line, also one that is no Int any more.
        listener.goToLine((name.toIntOrNull() ?: args.count).coerceIn(1, args.count))
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)

        listener.onGoToLineClosed()
    }

    companion object {
        fun show(line: Int, count: Int, fragment: Fragment) {
            GoToLineDialogFragment().putArgs(Args(line, count)).show(fragment)
        }
    }

    @Parcelize
    class Args(val line: Int, val count: Int) : ParcelableArgs

    interface Listener : NameDialogFragment.Listener {
        fun goToLine(line: Int)

        fun onGoToLineClosed()
    }
}

/** As the page counts them: a line ends with \n, \r\n or \r. */
internal fun lineCount(text: String): Int {
    var count = 1
    for (i in text.indices) if (text[i] == '\n' && (i == 0 || text[i - 1] != '\r') || text[i] == '\r') count++
    return count
}

/** Where the [line] starts, counted from 0 as [lineCount] counts from 1; the last one for a line that is not there any more. */
internal fun lineStart(text: String, line: Int): Int {
    var start = 0
    repeat(line) {
        val end = text.indexOfAny(charArrayOf('\n', '\r'), start)
        if (end < 0) return start
        start = if (text.startsWith("\r\n", end)) end + 2 else end + 1
    }
    return start
}
