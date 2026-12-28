/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.bindFilePreview
import me.zhanghai.android.files.design.shortDescription
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.showOnce

/** What a tap on an archive asks: look inside, or put its files into a folder. */
class OpenArchiveDialogFragment : BottomSheetDialogFragment() {
    private val args by args<Args>()
    private var acted = false

    private val listener: Listener
        get() = (parentFragment ?: requireActivity()) as Listener

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val file = args.file
        if (!Settings.isNewDesign) {
            return MaterialAlertDialogBuilder(context)
                .setTitle(file.name)
                .setMessage(file.shortDescription(context))
                .setView(
                    NestedScrollView(context).apply {
                        addView(LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            addChoices(this)
                        })
                    }
                )
                .setNegativeButton(android.R.string.cancel, null)
                .create()
        }
        val dialog = BottomSheetDialog(context, theme)
        val view = dialog.context.layoutInflater.inflate(R.layout.file_action_sheet, null)
        view.findViewById<TextView>(R.id.sheetName).text = file.name
        view.findViewById<TextView>(R.id.sheetDescription).text = file.shortDescription(context)
        view.findViewById<ImageView>(R.id.sheetPreview).bindFilePreview(file)
        view.findViewById<View>(R.id.sheetPrimary).isVisible = false
        val list = view.findViewById<LinearLayout>(R.id.sheetList)
        val group = dialog.layoutInflater.inflate(R.layout.file_action_sheet_group, list, false) as LinearLayout
        group.clipToOutline = true
        addChoices(group)
        list.addView(group)
        dialog.setContentView(view)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        return dialog
    }

    private fun addChoices(parent: ViewGroup) {
        addChoice(
            parent, R.drawable.directory_line_icon_24dp, R.string.apps_open, R.string.archive_open_text
        ) { listener.openArchive(args.file) }
        addChoice(
            parent, R.drawable.extract_line_icon_24dp, R.string.archive_extract, R.string.archive_extract_text
        ) { listener.extractArchive(args.file) }
    }

    private fun addChoice(parent: ViewGroup, icon: Int, title: Int, text: Int, action: () -> Unit) {
        val row = parent.context.layoutInflater.inflate(R.layout.archive_choice_row, parent, false)
        // On a card like the actions of every other sheet of that design.
        if (Settings.isNewDesign) row.setBackgroundResource(R.drawable.design_row)
        row.findViewById<ImageView>(R.id.actionIcon).setImageResource(icon)
        row.findViewById<TextView>(R.id.actionTitle).setText(title)
        row.findViewById<TextView>(R.id.actionText).setText(text)
        ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
        row.setOnClickListener {
            if (acted) return@setOnClickListener
            acted = true
            // First closed: the action may open another screen.
            dismiss()
            action()
        }
        parent.addView(row)
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!acted) ((parentFragment ?: activity) as? Listener)?.archiveDialogDismissed()
    }

    companion object {
        fun show(file: FileItem, fragment: Fragment) {
            OpenArchiveDialogFragment().putArgs(Args(file)).showOnce(fragment)
        }

        fun show(file: FileItem, activity: FragmentActivity) {
            val manager = activity.supportFragmentManager
            if (manager.findFragmentByTag(OpenArchiveDialogFragment::class.java.name) == null) {
                OpenArchiveDialogFragment().putArgs(Args(file))
                    .showNow(manager, OpenArchiveDialogFragment::class.java.name)
            }
        }
    }

    @Parcelize
    class Args(val file: FileItem) : ParcelableArgs

    interface Listener {
        fun openArchive(file: FileItem)
        fun extractArchive(file: FileItem)
        fun archiveDialogDismissed() {}
    }
}
