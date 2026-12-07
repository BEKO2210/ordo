/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.trash

import android.app.Dialog
import android.os.Bundle
import androidx.annotation.PluralsRes
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show

class ConfirmDeleteTrashEntriesDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private val listener: Listener
        get() = requireParentFragment() as Listener

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        var handled = false
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setMessage(getQuantityString(args.messageRes, args.count, args.count))
            .setPositiveButton(R.string.trash_delete_permanently_action) { _, _ ->
                if (handled) {
                    return@setPositiveButton
                }
                handled = true
                listener.deleteTrashEntries(args.paths)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    companion object {
        fun show(entries: List<TrashEntry>, @PluralsRes messageRes: Int, fragment: Fragment) {
            val paths = ArrayList(entries.flatMap { listOf(it.file.path, it.infoFile.path) })
            ConfirmDeleteTrashEntriesDialogFragment()
                .putArgs(Args(paths, messageRes, entries.size))
                .show(fragment)
        }
    }

    @Parcelize
    class Args(
        val paths: ArrayList<String>,
        @PluralsRes val messageRes: Int,
        val count: Int
    ) : ParcelableArgs

    interface Listener {
        fun deleteTrashEntries(paths: List<String>)
    }
}
