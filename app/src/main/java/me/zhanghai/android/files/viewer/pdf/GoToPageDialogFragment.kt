/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.text.InputType
import android.view.LayoutInflater
import androidx.annotation.StringRes
import androidx.fragment.app.FragmentActivity
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.NameDialogFragment
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs

/** Asks for a page of the open PDF, counted from 1 as the page line shows it. */
class GoToPageDialogFragment : NameDialogFragment() {
    private val args by args<Args>()

    override val listener: Listener
        get() = requireActivity() as Listener

    @StringRes
    override val titleRes: Int = R.string.pdf_viewer_go_to_page

    override val initialName: String
        get() = args.page.toString()

    override fun onInflateBinding(inflater: LayoutInflater): Binding =
        super.onInflateBinding(inflater).also {
            it.nameEdit.inputType = InputType.TYPE_CLASS_NUMBER
            it.nameLayout.hint = getString(R.string.pdf_viewer_page_label)
            it.nameLayout.suffixText = getString(R.string.pdf_viewer_page_count_format, args.count)
        }

    override fun isNameValid(name: String): Boolean {
        if (!super.isNameValid(name)) {
            return false
        }
        if (name.toIntOrNull() !in 1..args.count) {
            binding.nameLayout.error = getString(R.string.pdf_viewer_page_range_error_format, args.count)
            // The next digit replaces the number, also after the OK button had the focus.
            binding.nameEdit.requestFocus()
            binding.nameEdit.selectAll()
            return false
        }
        return true
    }

    override fun onOk(name: String) {
        listener.goToPage(name.toInt())
    }

    companion object {
        fun show(page: Int, count: Int, activity: FragmentActivity) {
            val manager = activity.supportFragmentManager
            // After onSaveInstanceState showNow would crash; same guard as ImageViewerFragment.showDetails.
            if (manager.isStateSaved) return
            // A double tap must not open two.
            if (manager.findFragmentByTag(TAG) == null) {
                GoToPageDialogFragment().putArgs(Args(page, count)).showNow(manager, TAG)
            }
        }

        private const val TAG = "go_to_page"
    }

    @Parcelize
    class Args(val page: Int, val count: Int) : ParcelableArgs

    interface Listener : NameDialogFragment.Listener {
        fun goToPage(page: Int)
    }
}
