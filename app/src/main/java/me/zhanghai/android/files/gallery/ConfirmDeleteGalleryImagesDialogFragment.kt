/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.trash.DeleteOffer
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.LargeListParceler
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show

/** The file list's trash choices, with an explicit permanent-delete warning for URI-only images. */
class ConfirmDeleteGalleryImagesDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    override fun onStart() {
        super.onStart()

        // The pictures were too many to survive the end of the process.
        if (args.paths.isEmpty()) {
            dismiss()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val paths = args.paths
        val trashCount = if (Trash.isEnabled) paths.count(Trash::canTrash) else 0
        val permanentCount = paths.size - trashCount
        val message = buildList {
            if (trashCount > 0) add(getQuantityString(
                R.plurals.trash_move_message_multiple_format, trashCount, trashCount
            ))
            if (permanentCount > 0) {
                add(getQuantityString(R.plurals.trash_delete_message_format, permanentCount, permanentCount))
                if (Trash.isEnabled) add(getString(R.string.trash_not_supported_message))
            }
        }.joinToString("\n\n")
        var handled = false
        fun delete(permanently: Boolean) {
            if (handled) return
            handled = true
            (requireParentFragment() as Listener).deleteGalleryImages(paths, permanently)
        }
        val action = when {
            permanentCount == 0 -> R.string.trash_move_action
            trashCount == 0 -> R.string.trash_delete_permanently_action
            else -> R.string.delete
        }
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
            .setMessage(message)
            .setPositiveButton(action) { _, _ -> delete(trashCount == 0) }
            .setNegativeButton(android.R.string.cancel, null)
        if (permanentCount == 0 && Trash.deleteOffer(paths) == DeleteOffer.TRASH_OR_PERMANENT) {
            builder.setNeutralButton(R.string.trash_delete_permanently_action) { _, _ -> delete(true) }
        }
        return builder.create()
    }

    companion object {
        fun show(paths: List<Path>, fragment: Fragment) {
            if (paths.isNotEmpty()) ConfirmDeleteGalleryImagesDialogFragment().putArgs(Args(paths)).show(fragment)
        }
    }

    @Parcelize
    class Args(val paths: @WriteWith<LargeListParceler> List<Path>) : ParcelableArgs

    interface Listener {
        fun deleteGalleryImages(paths: List<Path>, permanently: Boolean)
    }
}
