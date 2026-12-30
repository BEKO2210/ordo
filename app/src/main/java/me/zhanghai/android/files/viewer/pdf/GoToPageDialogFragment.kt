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
    private val savedArgs by args<Args>()
    private val privateArgs: Args? get() = (requireActivity() as PdfViewerActivity).memory.pageDialog
    private val pages: Args get() = if (arguments != null) savedArgs else privateArgs ?: Args(1, 1)

    override fun onStart() {
        super.onStart()
        if (arguments == null && privateArgs == null) dismiss()
    }

    override fun onCreateDialog(savedInstanceState: android.os.Bundle?) =
        super.onCreateDialog(if (arguments == null) null else savedInstanceState)

    override val listener: Listener
        get() = requireActivity() as Listener

    @StringRes
    override val titleRes: Int = R.string.pdf_viewer_go_to_page

    override val initialName: String
        get() = pages.page.toString()

    override fun onInflateBinding(inflater: LayoutInflater): Binding =
        super.onInflateBinding(inflater).also {
            // The input, its suffix and any range error would also save the page numbers.
            if (arguments == null) it.root.isSaveFromParentEnabled = false
            it.nameEdit.inputType = InputType.TYPE_CLASS_NUMBER
            it.nameLayout.hint = getString(R.string.pdf_viewer_page_label)
            it.nameLayout.suffixText = getString(R.string.pdf_viewer_page_count_format, pages.count)
        }

    override fun isNameValid(name: String): Boolean {
        if (!super.isNameValid(name)) {
            return false
        }
        if (name.toIntOrNull() !in 1..pages.count) {
            binding.nameLayout.error = getString(R.string.pdf_viewer_page_range_error_format, pages.count)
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
                val dialog = GoToPageDialogFragment()
                val numbers = Args(page, count)
                if (activity is PdfViewerActivity && activity.isVaultDocument()) activity.memory.pageDialog = numbers
                else dialog.putArgs(numbers)
                dialog.showNow(manager, TAG)
            }
        }

        private const val TAG = "go_to_page"
    }

    @Parcelize
    internal class Args(val page: Int, val count: Int) : ParcelableArgs

    interface Listener : NameDialogFragment.Listener {
        fun goToPage(page: Int)
    }
}
