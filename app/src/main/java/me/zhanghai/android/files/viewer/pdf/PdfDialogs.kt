/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ArchivePasswordDialogBinding
import me.zhanghai.android.files.databinding.PdfOutlineItemBinding
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.hideTextInputLayoutErrorOnTextChange
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.undisguised

/** A dialog whose contents never show in a screenshot or among the recent apps, whatever the document is. */
internal interface SecretDialog

/**
 * A dialog has a window of its own, which the activity's FLAG_SECURE does not cover: each one gets it as the activity has
 * it, for a PDF of the vault. So every dialog of the viewer is a fragment. Popups (the menu, the bar over a selection) only
 * hold Ordo's own words.
 */
internal class PdfDialogSecrecy : FragmentManager.FragmentLifecycleCallbacks() {
    // The dialog is made by now and shown in onStart: it never is on the screen without.
    @Deprecated("There is no other call between making and showing it")
    override fun onFragmentActivityCreated(manager: FragmentManager, fragment: Fragment, state: Bundle?) {
        val window = (fragment as? DialogFragment)?.dialog?.window ?: return
        if (isSecret(fragment, fragment.requireActivity().window, BuildConfig.DEBUG)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    companion object {
        /** Debug builds leave the password open to the device tests, like the backup's (BackupFragment). */
        fun isSecret(dialog: Fragment, behind: Window, isDebug: Boolean) =
            behind.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 || dialog is SecretDialog && !isDebug
    }
}

/** The document may be a stranger's: nothing leaves Ordo before its address was shown. */
class PdfLinkDialogFragment : AppCompatDialogFragment() {
    // Not an argument, which Android would write down: the address is a part of the document.
    private val address get() = (requireActivity() as PdfViewerActivity).memory.link

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        // Checked by PdfPageLink.safeAddress, so that all of it is plain.
        val address = address.orEmpty()
        val uri = Uri.parse(address)
        val isMail = uri.scheme == "mailto"
        // The host always stands there whole, the longest has 253 letters.
        val message = if (isMail) getString(R.string.pdf_viewer_link_mail_format, uri.schemeSpecificPart.orEmpty().replace(",", ",\n"))
            else getString(R.string.pdf_viewer_link_message_format, uri.host.orEmpty(), address.undisguised(address.length))
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.pdf_viewer_link_title)
            .setMessage(message)
            .setPositiveButton(R.string.apps_open) { _, _ ->
                startActivitySafe(
                    if (isMail) Intent(Intent.ACTION_SENDTO, uri) else Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Android had ended the app meanwhile.
        if (address == null) dismiss()
    }

    companion object {
        /** [address] has passed [PdfPageLink.safeAddress]. */
        fun show(address: String, activity: PdfViewerActivity) {
            activity.memory.link = address
            PdfLinkDialogFragment().showOnce(activity, "pdf_link")
        }
    }
}

/** Asks for the password of a PDF, which only the open screen keeps. */
class PdfPasswordDialogFragment : AppCompatDialogFragment(), SecretDialog {
    private val args by args<Args>()
    private lateinit var binding: ArchivePasswordDialogBinding

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        binding = ArchivePasswordDialogBinding.inflate(context.layoutInflater)
        binding.passwordLayout.hint = getString(R.string.storage_edit_ftp_server_password)
        binding.passwordEdit.run {
            // Neither the saved state nor a keyboard may remember it, or fill the screen with it on its side.
            isSaveEnabled = false
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            hideTextInputLayoutErrorOnTextChange(binding.passwordLayout)
            setOnEditorConfirmActionListener { onOk() }
        }
        if (args.isWrong) binding.passwordLayout.error = getString(R.string.pdf_viewer_password_wrong)
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(R.string.file_action_archive_password_title)
            .setMessage(R.string.pdf_viewer_password_message)
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
            .create()
            .apply {
                setCanceledOnTouchOutside(false)
                // An empty field keeps the dialog.
                setOnShowListener { getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { onOk() } }
                window!!.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                )
            }
    }

    override fun onStart() {
        super.onStart()
        binding.passwordEdit.requestFocus()
    }

    private fun onOk() {
        val password = binding.passwordEdit.text!!.toString()
        if (password.isEmpty()) {
            binding.passwordLayout.error = getString(R.string.file_action_archive_password_error_empty)
            return
        }
        val listener = requireActivity() as Listener
        // At once: the answer may come before a dismissal that waits for its turn, and the next question would find this one.
        if (parentFragmentManager.isStateSaved) dismissAllowingStateLoss() else dismissNow()
        listener.onPassword(password)
    }

    /** Without the password there is nothing to see here. */
    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        activity?.finish()
    }

    @Parcelize
    class Args(val isWrong: Boolean) : ParcelableArgs

    interface Listener {
        fun onPassword(text: String)
    }

    companion object {
        fun show(isWrong: Boolean, activity: FragmentActivity) =
            PdfPasswordDialogFragment().putArgs(Args(isWrong)).showOnce(activity, "pdf_password")
    }
}

/** The contents of a PDF; a tap on a heading goes there. */
class PdfOutlineDialogFragment : AppCompatDialogFragment() {
    private lateinit var headings: Headings

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val activity = requireActivity() as PdfViewerActivity
        val entries = activity.outline.orEmpty()
        val now = activity.headingNow(entries)
        headings = Headings(entries, now)
        val dialog = MaterialAlertDialogBuilder(activity, theme)
            .setTitle(R.string.pdf_viewer_outline)
            .setAdapter(headings) { _, which -> headings.getItem(which).page?.let(activity::jumpTo) }
            .setNegativeButton(R.string.close, null)
            .create()
        dialog.setOnShowListener { dialog.listView.setSelection((now - 2).coerceAtLeast(0)) }
        return dialog
    }

    // Android recreates an open dialog before the new reader has loaded its outline.
    internal fun loaded(entries: List<PdfHeading>, now: Int) {
        if (entries.isEmpty()) {
            dismissAllowingStateLoss()
            return
        }
        headings = Headings(entries, now)
        (dialog as? AlertDialog)?.listView?.apply {
            adapter = headings
            setSelection((now - 2).coerceAtLeast(0))
        }
    }

    private class Headings(private val headings: List<PdfHeading>, private val now: Int) : BaseAdapter() {
        override fun getCount() = headings.size
        override fun getItem(position: Int) = headings[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = headings[position].page != null

        override fun getView(position: Int, view: View?, parent: ViewGroup): View {
            val binding = view?.let(PdfOutlineItemBinding::bind)
                ?: PdfOutlineItemBinding.inflate(parent.context.layoutInflater, parent, false)
            val heading = headings[position]
            binding.titleText.run {
                text = heading.title.undisguised(200)
                setTypeface(null, if (position == now) Typeface.BOLD else Typeface.NORMAL)
                // Deeper ones would leave no room for their words on a phone.
                updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = context.dpToDimensionPixelSize(16 * minOf(heading.level, 4)) }
            }
            binding.pageText.isVisible = heading.page != null
            binding.pageText.text = heading.page?.let { NumberFormat.getIntegerInstance().format(it + 1) }
            return binding.root
        }
    }

    companion object {
        fun show(activity: FragmentActivity) = PdfOutlineDialogFragment().showOnce(activity, "pdf_outline")
    }
}

private fun DialogFragment.showOnce(activity: FragmentActivity, tag: String) {
    val manager = activity.supportFragmentManager
    if (!manager.isStateSaved && manager.findFragmentByTag(tag) == null) showNow(manager, tag)
}
