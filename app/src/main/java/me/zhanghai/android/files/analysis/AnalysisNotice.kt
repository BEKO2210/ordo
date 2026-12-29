/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.app.Activity
import android.content.Context
import android.view.View
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.AnalysisFileJob
import me.zhanghai.android.files.filejob.DuplicateFileJob
import me.zhanghai.android.files.util.ScreenInFront
import me.zhanghai.android.files.util.UNDO_MILLIS
import me.zhanghai.android.files.util.getQuantityString

internal fun analysisMessage(activity: Context, job: AnalysisFileJob): String = buildList {
    val deleted = job.removed.size - job.entries.size
    if (deleted > 0) add(activity.getString(R.string.analysis_removed, deleted))
    val skipped = job.skipped
    if (job.cancelled) {
        add(activity.getString(R.string.analysis_cancelled))
    } else {
        if (skipped.any { it in job.copyPaths }) add(activity.getString(R.string.duplicate_unsafe))
        if (skipped.any { it !in job.copyPaths }) add(activity.getString(R.string.analysis_skipped))
    }
    if (job.failures > 0) add(activity.getString(R.string.duplicate_failed))
    if (job is DuplicateFileJob) {
        val kept = job.selection.keptFor(job.removed)
        if (kept.isNotEmpty()) add(activity.getString(R.string.duplicate_stays, DuplicateText.list(activity, job.root, kept)))
    }
    if (job.entries.isNotEmpty()) {
        add(activity.getQuantityString(R.plurals.trash_undo_message, job.entries.size, job.entries.size))
        add(activity.getString(R.string.analysis_trash_space))
    }
}.joinToString("\n")

/** The fragment may have been destroyed before the service finishes. */
internal fun ScreenInFront.showAnalysisResult(job: AnalysisFileJob, undo: (Activity) -> Unit) {
    show { activity ->
        val message = analysisMessage(activity, job)
        val anchor = activity.findViewById<View>(android.R.id.content)
        Snackbar.make(anchor, message, UNDO_MILLIS).setTextMaxLines(8).apply {
            if (job.removed.size > job.entries.size) addCallback(object : Snackbar.Callback() {
                override fun onShown(sb: Snackbar) {
                    CoroutineScope(Dispatchers.IO).launch { job.resultShown() }
                }
            })
            if (job.undoCount > 0) setAction(R.string.trash_undo_action) {
                undo(activity)
                end()
            }
            show()
        }
    }
}

internal fun ScreenInFront.showUndoFailure() {
    show { activity ->
        val anchor = activity.findViewById<View>(android.R.id.content)
        Snackbar.make(anchor, R.string.duplicate_undo_failed, Snackbar.LENGTH_LONG).apply { show() }
    }
}
