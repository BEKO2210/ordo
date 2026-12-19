/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.testing

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import me.zhanghai.android.files.filejob.FileJob
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.PendingDeletes
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Robolectric records startService but does not run it. Always destroy it, even when waiting/asserting fails. */
fun runStartedFileJobs(checkFinished: () -> Unit = {}) {
    val controller = Robolectric.buildService(FileJobService::class.java).create()
    try {
        idleMainUntil { FileJobService.runningJobCount == 0 }
        // The worker posts PendingDeletes and Undo callbacks before removing its last running job.
        shadowOf(Looper.getMainLooper()).idle()
        checkFinished()
    } finally {
        controller.destroy()
        drainFileJobWorker(controller.get())
    }
}

/** Clear both the live service and jobs queued by a test that failed before it could drive the service. */
fun resetFileJobService() {
    val instance = FileJobService::class.java.getDeclaredField("instance").apply { isAccessible = true }
        .get(null) as FileJobService?
    if (instance != null) {
        instance.onDestroy()
        drainFileJobWorker(instance)
    }
    @Suppress("UNCHECKED_CAST")
    val pending = FileJobService::class.java.getDeclaredField("pendingJobs").apply { isAccessible = true }
        .get(null) as MutableList<FileJob>
    // Dropping pendingJobs alone leaves PendingDeletes holding the job and its ViewModel callback.
    pending.forEach { PendingDeletes.finish(it) }
    pending.clear()
    shadowOf(Looper.getMainLooper()).idle()
}

private fun drainFileJobWorker(service: FileJobService) {
    val executor = FileJobService::class.java.getDeclaredField("executorService").apply { isAccessible = true }
        .get(service) as ExecutorService
    executor.shutdownNow()
    idleMainUntil { executor.isTerminated }
    shadowOf(Looper.getMainLooper()).idle()
}

/** The journal belongs to a ViewModel, but Material's current/next snackbar and timeout handler are global. */
fun resetSnackbarManager() {
    val type = Class.forName("com.google.android.material.snackbar.SnackbarManager")
    val field = type.getDeclaredField("snackbarManager").apply { isAccessible = true }
    val manager = field.get(null) ?: return
    val handler = type.getDeclaredField("handler").apply { isAccessible = true }.get(manager) as Handler
    handler.removeCallbacksAndMessages(null)
    field.set(null, null)
}
