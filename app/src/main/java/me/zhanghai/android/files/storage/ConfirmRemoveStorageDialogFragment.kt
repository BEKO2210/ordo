/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.app.Activity
import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.setResult
import me.zhanghai.android.files.util.showOnce

class ConfirmRemoveStorageDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val storage = args.storage
        val isFolder = storage is DocumentTree || storage is ExternalStorageShortcut
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(getString(R.string.storage_remove_title_format, storage.getName(requireContext())))
            .setMessage(if (isFolder) R.string.storage_remove_folder_message else R.string.storage_remove_server_message)
            .setPositiveButton(R.string.remove) { _, _ ->
                StorageRemoval.remove(storage)
                if (args.closesScreen) {
                    setResult(Activity.RESULT_OK)
                    finish()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    companion object {
        /** [closesScreen]: asked from the storage's own edit screen, which has nothing left to edit then. */
        fun show(storage: Storage, closesScreen: Boolean, fragment: Fragment) {
            ConfirmRemoveStorageDialogFragment().putArgs(Args(storage, closesScreen)).showOnce(fragment)
        }
    }

    @Parcelize
    class Args(val storage: Storage, val closesScreen: Boolean) : ParcelableArgs
}
