/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.app.Dialog
import android.widget.ProgressBar
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java8.nio.file.Path
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.imageDialog
import me.zhanghai.android.files.editor.image.imageExportOptions
import me.zhanghai.android.files.editor.image.showImageExportDialog
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe

internal val Fragment.editedShareModel: EditedShareViewModel
    get() = ViewModelProvider(this)[EditedShareViewModel::class.java]

internal fun Fragment.shareFiles(paths: List<Path>, mimeTypes: List<MimeType>) {
    require(paths.size == mimeTypes.size)
    editedShareModel.share(paths.indices.map { EditedShareViewModel.Item(paths[it], mimeTypes[it]) })
}

internal fun Fragment.bindFileSharing() {
    val model = editedShareModel
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var dialog: Dialog? = null
            var shown: EditedShareViewModel.State? = null
            fun dismiss() {
                if (shown == EditedShareViewModel.State.Options) {
                    (dialog as? AlertDialog)?.let { model.options = imageExportOptions(it) }
                }
                dialog?.dismiss()
                dialog = null
                shown = null
            }
            try {
                model.state.collect { state ->
                    if (state is EditedShareViewModel.State.Rendering && shown is EditedShareViewModel.State.Rendering) {
                        dialog?.findViewById<ProgressBar>(android.R.id.progress)?.progress = (state.progress * 100).toInt()
                        return@collect
                    }
                    dismiss()
                    shown = state
                    when (state) {
                        EditedShareViewModel.State.Choice -> {
                            dialog = imageDialog(requireContext())
                                .setTitle(R.string.image_viewer_share_which)
                                .setSingleChoiceItems(
                                    arrayOf(getString(R.string.image_editor_edited), getString(R.string.image_editor_original)),
                                    if (model.edited) 0 else 1
                                ) { _, which -> model.edited = which == 0 }
                                .setNegativeButton(android.R.string.cancel) { _, _ -> model.cancel() }
                                .setPositiveButton(R.string.share) { _, _ -> model.chooseVersion() }
                                .setOnCancelListener { model.cancel() }
                                .show()
                        }
                        EditedShareViewModel.State.Options -> {
                            dialog = showImageExportDialog(requireContext(), R.string.share, model.options, model::render)
                                .apply {
                                    getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { model.cancel() }
                                    setOnCancelListener { model.cancel() }
                                }
                        }
                        is EditedShareViewModel.State.Rendering -> {
                            val builder = imageDialog(requireContext())
                            val bar = ProgressBar(builder.context, null, android.R.attr.progressBarStyleHorizontal)
                                .apply { id = android.R.id.progress; max = 100; progress = (state.progress * 100).toInt() }
                            dialog = builder
                                .setTitle(R.string.image_viewer_share_preparing)
                                .setView(bar)
                                .setNegativeButton(R.string.image_editor_cancel) { _, _ -> model.cancel() }
                                .setCancelable(false)
                                .show()
                        }
                        is EditedShareViewModel.State.Ready -> {
                            if (state.intent != null) {
                                if (startActivitySafe(state.intent)) model.consume() else model.cancel()
                            } else {
                                FileJobService.share(state.items.map { it.path }, state.items.map { it.mimeType }, requireContext())
                                model.consume()
                            }
                        }
                        EditedShareViewModel.State.TooLarge -> {
                            model.consume()
                            showToast(R.string.image_export_too_large)
                        }
                        EditedShareViewModel.State.Failed -> {
                            model.consume()
                            showToast(R.string.image_viewer_share_edited_error)
                        }
                        else -> Unit
                    }
                }
            } finally {
                dismiss()
            }
        }
    }
}
