/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.app.Dialog
import android.content.DialogInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.storage.StorageVolume
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.createOpenDocumentTreeIntentCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.file.asDocumentTreeUriOrNull
import me.zhanghai.android.files.file.documentTreeUri
import me.zhanghai.android.files.file.takePersistablePermission
import me.zhanghai.android.files.fileaction.ArchivePasswordDialogFragment.Args.ListenerParceler
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast

/** Says why the system asks next, asks, and keeps the permission for good; stays open until it has it or is cancelled. */
class VolumeAccessDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    private val systemLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onSystemAnswer(it.data?.data)
    }

    private var usesPicker = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private var isListenerNotified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        savedInstanceState?.let { usesPicker = it.getBoolean(STATE_USES_PICKER) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putBoolean(STATE_USES_PICKER, usesPicker)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.storage_access_title)
            .setMessage(getString(R.string.storage_access_message_format, args.volume.getDescriptionCompat(requireContext())))
            .setPositiveButton(R.string.storage_access_continue, null)
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.cancel() }
            .create()
            .apply {
                setCanceledOnTouchOutside(false)
                // Set here so that the dialog stays until the system's answer is there.
                setOnShowListener { getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { askSystem() } }
            }

    private fun askSystem() {
        // Android 7 to 9 have a plain question for a whole card. Once refused for good it only returns "cancelled", and
        // not every device has it: the next try takes the file picker.
        @Suppress("DEPRECATION")
        val question = if (usesPicker) null else args.volume.createAccessIntent(null)
        usesPicker = true
        systemLauncher.launchSafe(question ?: args.volume.createOpenDocumentTreeIntentCompat(), this)
    }

    private fun onSystemAnswer(uri: Uri?) {
        val treeUri = uri?.asDocumentTreeUriOrNull() ?: return
        if (treeUri != args.volume.documentTreeUri) {
            // The internal storage, another card or only a folder of this one.
            showToast(
                getString(R.string.storage_access_wrong_format, args.volume.getDescriptionCompat(requireContext())),
                Toast.LENGTH_LONG
            )
            return
        }
        if (!treeUri.takePersistablePermission()) {
            showToast(R.string.storage_add_document_tree_permission_failed)
            return
        }
        notifyListenerOnce(true)
        finish()
    }

    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)

        notifyListenerOnce(false)
        finish()
    }

    fun notifyListenerOnce(granted: Boolean) {
        if (isListenerNotified) {
            return
        }
        isListenerNotified = true
        args.listener(granted)
    }

    companion object {
        private const val STATE_USES_PICKER = "uses_picker"
    }

    @Parcelize
    class Args(
        val volume: StorageVolume,
        val listener: @WriteWith<ListenerParceler>() (Boolean) -> Unit
    ) : ParcelableArgs
}
