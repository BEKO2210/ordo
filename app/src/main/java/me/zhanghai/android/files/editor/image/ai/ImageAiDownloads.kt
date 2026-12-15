/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import android.text.format.Formatter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandModel.State

/**
 * Runs [action] once [model] is on the device. Before that it asks to download it (size, Wi-Fi or mobile data), shows
 * the download with its progress and a cancel button, and checks the file, as the command model's setup does.
 */
fun Fragment.withImageAiModel(model: ImageAiModel, title: Int, action: () -> Unit) {
    val context = requireContext().applicationContext
    viewLifecycleOwner.lifecycleScope.launch {
        // The model files, the download service and the free space are all disk reads: off the main thread.
        val (state, missing, free) = withContext(Dispatchers.IO) {
            Triple(ImageAiModels.state(context, model), ImageAiModels.missingBytes(context, model),
                ImageAiModels.freeBytes(context))
        }
        when (state) {
            State.Ready -> action()
            State.Missing, is State.Failed -> askToDownload(model, title, state as? State.Failed, missing, free, action)
            else -> followDownload(model, title, action)
        }
    }
}

private fun Fragment.askToDownload(
    model: ImageAiModel, title: Int, failed: State.Failed?, missing: Long, free: Long, action: () -> Unit
) {
    val size = Formatter.formatShortFileSize(requireContext(), missing)
    if (free < missing + SPARE_SPACE) {
        MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(R.string.ai_download_no_space)
            .setPositiveButton(android.R.string.ok, null).show()
        return
    }
    val message = buildString {
        failed?.let {
            append(getString(when {
                it.noSpace -> R.string.ai_download_no_space
                it.notFound -> R.string.image_editor_ai_download_not_found
                else -> R.string.ai_download_failed
            }))
            append("\n\n")
        }
        append(getString(R.string.image_editor_ai_download_text, size))
    }
    MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(message)
        .setPositiveButton(getString(R.string.image_editor_ai_download, size)) { _, _ -> start(model, title, false, action) }
        .setNeutralButton(R.string.ai_mobile_data) { _, _ -> start(model, title, true, action) }
        .setNegativeButton(R.string.image_editor_cancel, null)
        .show()
}

private fun Fragment.start(model: ImageAiModel, title: Int, mobileData: Boolean, action: () -> Unit) {
    if (!isAdded) return
    val context = requireContext().applicationContext
    viewLifecycleOwner.lifecycleScope.launch {
        if (ImageAiModels.startDownload(context, model, mobileData)) {
            followDownload(model, title, action)
        } else {
            MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(R.string.ai_download_failed)
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }
}

/** Polls the download while the editor is open; the download itself runs on without it, like the command model's. */
private fun Fragment.followDownload(model: ImageAiModel, title: Int, action: () -> Unit) {
    val context = requireContext().applicationContext
    val bar = LinearProgressIndicator(requireContext()).apply { max = 1000 }
    val text = TextView(requireContext())
    val padding = (24 * resources.displayMetrics.density).toInt()
    val content = LinearLayout(requireContext()).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding / 2, padding, 0)
        addView(bar)
        addView(text)
    }
    var cancelled = false
    val dialog = MaterialAlertDialogBuilder(requireContext()).setTitle(title).setView(content)
        .setNegativeButton(R.string.image_editor_cancel) { _, _ ->
            cancelled = true
            viewLifecycleOwner.lifecycleScope.launch { ImageAiModels.cancel(context, model) }
        }
        .setCancelable(false)
        .show()
    viewLifecycleOwner.lifecycleScope.launch {
        // Leaving the editor (or turning it) ends only this view of the download, never the download.
        try {
            while (!cancelled) {
                when (val state = withContext(Dispatchers.IO) { ImageAiModels.state(context, model) }) {
                    is State.Downloading -> {
                        bar.isIndeterminate = false
                        bar.setProgressCompat((state.bytes * 1000 / state.total).toInt(), true)
                        text.text = when {
                            state.waitingForWifi -> getString(R.string.ai_download_waiting_wifi)
                            state.paused -> getString(R.string.ai_download_paused)
                            else -> getString(R.string.image_editor_ai_download_progress,
                                Formatter.formatShortFileSize(context, state.bytes),
                                Formatter.formatShortFileSize(context, state.total))
                        }
                    }
                    State.Verifying -> {
                        bar.isIndeterminate = true
                        text.setText(R.string.ai_verifying)
                        if (!ImageAiModels.verify(context, model)) {
                            text.setText(R.string.ai_verify_failed)
                            dialog.setCancelable(true)
                            return@launch
                        }
                    }
                    State.Ready -> {
                        dialog.dismiss()
                        action()
                        return@launch
                    }
                    is State.Failed -> {
                        text.setText(when {
                            state.noSpace -> R.string.ai_download_no_space
                            state.notFound -> R.string.image_editor_ai_download_not_found
                            else -> R.string.ai_download_failed
                        })
                        dialog.setCancelable(true)
                        return@launch
                    }
                    State.Missing -> {
                        text.setText(R.string.ai_download_failed)
                        dialog.setCancelable(true)
                        return@launch
                    }
                }
                delay(500)
            }
        } catch (e: CancellationException) {
            dialog.dismiss() // a dialog outlives its window on rotation (WindowLeaked)
            throw e
        }
    }
}

/** Room left over after a download, as for the command model. */
private const val SPARE_SPACE = 50_000_000L
