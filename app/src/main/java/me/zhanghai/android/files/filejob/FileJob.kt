/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filejob

import java.io.IOException
import java.io.InterruptedIOException
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean
import java8.nio.file.Path
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.stackTraceWithoutMessages

abstract class FileJob {
    val id = Random().nextInt()

    /**
     * Runs once, after [run] returns or after a cancel that happens before the task starts.
     * [FileJobService] lets only the [claimCleanup] winner call it, so a cache file is not
     * deleted while the job is still reading it.
     */
    internal var onFinished: (() -> Unit)? = null

    // A queued job may never enter run(), or may be interrupted during preparation.
    internal var cancelled = false
        private set

    internal fun cancelBeforeRun() { cancelled = true }

    private val cleanupClaimed = AtomicBoolean()
    private val finishedNotified = AtomicBoolean()
    /** Set when the executor runnable has entered; cancel before that finishes PendingDeletes itself. */
    internal val entered = AtomicBoolean()

    /** Test seam: null in the app, where a dialog asks the user and the job waits for the answer. */
    internal var prompts: FileJobPrompts? = null

    internal lateinit var service: FileJobService
        private set

    /** First caller wins. A cancel and the job itself both try. */
    internal fun claimCleanup(): Boolean = cleanupClaimed.compareAndSet(false, true)

    internal fun notifyFinished() {
        if (!finishedNotified.compareAndSet(false, true)) return
        onFinished?.invoke()
    }

    fun runOn(service: FileJobService) {
        this.service = service
        // Null for jobs that leave nothing half done.
        val target = unfinishedTarget
        if (target != null) runningJobs.started(id, target)
        var recipeWarning = false
        try {
            try {
                inPlaceWrites.recover()
            } catch (e: Exception) {
                onPreparationFailed(e)
                throw e
            }
            ImageFileUnits.reporting({ _, error ->
                recipeWarning = true
                logFailure(error)
            }) { run() }
            me.zhanghai.android.files.about.RateOrdo.recordSuccess(service)
            if (!recipeWarning) summary()?.let { service.showFinished(id, it, false) }
        } catch (e: Exception) {
            // A cancel stays silent; a network timeout is an InterruptedIOException too and must be told.
            logFailure(e)
            cancelled = e is InterruptedIOException && e.isJobCancel()
            if (!cancelled) service.showFinished(id, failureMessage(e), true)
        } finally {
            if (target != null) runningJobs.ended(id)
            service.notificationManager.cancel(id)
            if (recipeWarning) service.showFinished(id, service.getString(R.string.image_unit_incomplete), true)
        }
    }

    @Throws(IOException::class)
    protected abstract fun run()

    protected open fun onPreparationFailed(exception: Exception) = Unit

    /** The folder that is incomplete when the process dies in the middle of this job. */
    internal open val unfinishedTarget: Path? = null

    /** Its questions name files of the vault, so their dialogs stay out of screenshots, see [hideVaultNames]. */
    internal open val namesVaultFiles: Boolean = false

    // Both the exception and its causes may contain a private path. Only a protected dialog can name it.
    internal fun logFailure(error: Exception) {
        if (namesVaultFiles) android.util.Log.w("FileJob", error.stackTraceWithoutMessages())
        else error.printStackTrace()
    }

    internal fun failureMessage(error: Exception): String =
        if (namesVaultFiles) service.getString(error.userMessageRes() ?: R.string.file_job_reason_unknown)
        else error.toUserMessage(service)

    /** What this job did, for the user who waited for it; null when the result is plain to see. */
    internal open fun summary(): String? = null
}
