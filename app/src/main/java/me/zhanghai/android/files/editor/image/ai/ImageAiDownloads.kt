/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import android.content.Context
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
fun Fragment.withImageAiModel(
    model: ImageAiModel, title: Int, studio: ModelDownloadStudio? = null, action: () -> Unit
) {
    val context = requireContext().applicationContext
    viewLifecycleOwner.lifecycleScope.launch {
        // The model files, the download service and the free space are all disk reads: off the main thread.
        val (state, missing, free) = withContext(Dispatchers.IO) {
            Triple(ImageAiModels.state(context, model), ImageAiModels.missingBytes(context, model),
                ImageAiModels.freeBytes(context))
        }
        when (state) {
            State.Ready -> action()
            State.Missing, is State.Failed -> askToDownload(model, title, state as? State.Failed, missing, free, studio, action)
            else -> followDownload(model, title, studio, action)
        }
    }
}

private fun Fragment.askToDownload(
    model: ImageAiModel, title: Int, failed: State.Failed?, missing: Long, free: Long,
    studio: ModelDownloadStudio?, action: () -> Unit
) {
    val size = Formatter.formatShortFileSize(requireContext(), missing)
    // Download and the private copy both sit on disk until the copy is checked, so room for both is needed.
    if (free < spaceForDownloadAndCopy(missing)) {
        studio?.run { return downloadView(title) {}.fail(getString(R.string.ai_download_no_space)) }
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
    studio?.run { return askToDownload(title, message, size) { mobileData -> start(model, title, mobileData, studio, action) } }
    MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(message)
        .setPositiveButton(getString(R.string.image_editor_ai_download, size)) { _, _ -> start(model, title, false, null, action) }
        .setNeutralButton(R.string.ai_mobile_data) { _, _ -> start(model, title, true, null, action) }
        .setNegativeButton(R.string.image_editor_cancel, null)
        .show()
}

private fun Fragment.start(
    model: ImageAiModel, title: Int, mobileData: Boolean, studio: ModelDownloadStudio?, action: () -> Unit
) {
    if (!isAdded) return
    val context = requireContext().applicationContext
    viewLifecycleOwner.lifecycleScope.launch {
        if (ImageAiModels.startDownload(context, model, mobileData)) {
            followDownload(model, title, studio, action)
        } else if (studio != null) {
            studio.downloadView(title) {}.fail(getString(R.string.ai_download_failed))
        } else {
            MaterialAlertDialogBuilder(requireContext()).setTitle(title).setMessage(R.string.ai_download_failed)
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }
}

/** Polls the download while the editor is open; the download itself runs on without it, like the command model's. */
private fun Fragment.followDownload(
    model: ImageAiModel, title: Int, studio: ModelDownloadStudio?, action: () -> Unit
) {
    val context = requireContext().applicationContext
    var cancelled = false
    val onCancel = {
        cancelled = true
        viewLifecycleOwner.lifecycleScope.launch { ImageAiModels.cancel(context, model) }
        Unit
    }
    // Hidden, the download goes on, but the step it was for does not start by itself any more.
    val shown = studio?.downloadView(title, onCancel)
        ?: DownloadDialog(requireContext(), title, onHide = { cancelled = true }, onCancel = onCancel)
    viewLifecycleOwner.lifecycleScope.launch {
        // Leaving the editor (or turning it) ends only this view of the download, never the download.
        try {
            while (!cancelled) {
                when (val state = withContext(Dispatchers.IO) { ImageAiModels.state(context, model) }) {
                    is State.Downloading -> {
                        shown.show(when {
                            state.waitingForWifi -> getString(R.string.ai_download_waiting_wifi)
                            state.paused -> getString(R.string.ai_download_paused)
                            else -> getString(R.string.image_editor_ai_download_progress,
                                Formatter.formatShortFileSize(context, state.bytes),
                                Formatter.formatShortFileSize(context, state.total))
                        }, state.bytes / state.total.toFloat())
                    }
                    State.Verifying -> {
                        shown.show(getString(R.string.ai_verifying), null)
                        if (!ImageAiModels.verify(context, model)) {
                            shown.fail(getString(R.string.ai_verify_failed))
                            return@launch
                        }
                    }
                    State.Ready -> {
                        shown.close()
                        action()
                        return@launch
                    }
                    is State.Failed -> {
                        shown.fail(getString(when {
                            state.noSpace -> R.string.ai_download_no_space
                            state.notFound -> R.string.image_editor_ai_download_not_found
                            else -> R.string.ai_download_failed
                        }))
                        return@launch
                    }
                    State.Missing -> {
                        shown.fail(getString(R.string.ai_download_failed))
                        return@launch
                    }
                }
                delay(500)
            }
        } catch (e: CancellationException) {
            shown.close() // a dialog outlives its window on rotation (WindowLeaked)
            throw e
        }
    }
}

/** The new design's own way to ask for a download and to show it; without it both are dialogs. */
interface ModelDownloadStudio {
    fun askToDownload(title: Int, message: CharSequence, size: String, onStart: (mobileData: Boolean) -> Unit)
    fun downloadView(title: Int, onCancel: () -> Unit): ModelDownloadView
}

/** Where a download is shown: the dialog of the classic design, or the card of the picture studio. */
interface ModelDownloadView {
    /** [share] from 0 to 1, null while the file is checked. */
    fun show(text: CharSequence, share: Float?)
    /** The download ended without a model; the user can close the view now. */
    fun fail(text: CharSequence)
    fun close()
}

private class DownloadDialog(
    context: Context, title: Int, onHide: () -> Unit, onCancel: () -> Unit
) : ModelDownloadView {
    private val bar = LinearProgressIndicator(context).apply { max = 1000 }
    private val text = TextView(context)
    private val dialog = MaterialAlertDialogBuilder(context).setTitle(title)
        .setView(LinearLayout(context).apply {
            val padding = (24 * resources.displayMetrics.density).toInt()
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding / 2, padding, 0)
            addView(bar)
            addView(text)
        })
        // Hide leaves the download running; Cancel stops it. Back is the same as Hide.
        .setPositiveButton(R.string.hide) { _, _ -> onHide() }
        .setNegativeButton(R.string.image_editor_cancel) { _, _ -> onCancel() }
        .setOnCancelListener { onHide() }
        .setCancelable(true)
        .show()

    override fun show(text: CharSequence, share: Float?) {
        if (!dialog.isShowing) return
        bar.isIndeterminate = share == null
        if (share != null) bar.setProgressCompat((share * 1000).toInt(), true)
        this.text.text = text
    }

    override fun fail(text: CharSequence) {
        if (!dialog.isShowing) return
        this.text.text = text
        dialog.setCancelable(true)
    }

    override fun close() {
        if (dialog.isShowing) dialog.dismiss()
    }
}

/** Room left over after a download, as for the command model. */
private const val SPARE_SPACE = 50_000_000L

/** Bytes free needed before starting: the download plus its private copy, and [SPARE_SPACE]. */
internal fun spaceForDownloadAndCopy(missing: Long): Long = 2 * missing + SPARE_SPACE
