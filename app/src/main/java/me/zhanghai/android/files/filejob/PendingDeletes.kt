/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import java8.nio.file.Path
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The files a delete job was asked to remove and has not finished with. Lists leave them out at once, so a delete is
 * visible the moment it is confirmed instead of after the job, the media scan and a reload. When the job ends,
 * however it ends, its files are no longer pending and the lists reload: whatever was skipped, failed or cancelled
 * is on disk and shows again.
 */
object PendingDeletes {
    // Tests run without a main looper and replace this.
    internal var postToMain: (Runnable) -> Unit = { runnable -> Handler(Looper.getMainLooper()).post(runnable) }
    private val jobs = HashMap<Any, Set<Path>>()
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val finishListeners = CopyOnWriteArraySet<FinishListener>()

    /** Safe to read from any thread. */
    @Volatile
    var paths: Set<Path> = emptySet()
        private set

    @MainThread
    internal fun start(job: Any, jobPaths: List<Path>) {
        jobs[job] = jobPaths.toSet()
        update()
        listeners.forEach { it.onPendingDeletesChanged(finished = false) }
    }

    /**
     * May be called from any thread and more than once for a job. Delete listeners run only when this job was
     * removing files. [FinishListener]s run for every file job, so a restore (which is not a delete) can put a row back.
     */
    internal fun finish(job: Any) {
        postToMain {
            if (jobs.remove(job) != null) {
                update()
                listeners.forEach { it.onPendingDeletesChanged(finished = true) }
            }
            finishListeners.forEach { it.onFileJobFinished() }
        }
    }

    private fun update() {
        paths = jobs.values.flatMapTo(HashSet()) { it }
    }

    fun addListener(listener: Listener) {
        listeners += listener
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    fun addFinishListener(listener: FinishListener) {
        finishListeners += listener
    }

    fun removeFinishListener(listener: FinishListener) {
        finishListeners -= listener
    }

    fun interface Listener {
        /** On the main thread. [finished]: a delete job ended, so the list on disk is the truth again. */
        fun onPendingDeletesChanged(finished: Boolean)
    }

    fun interface FinishListener {
        /** On the main thread. Any file job ended, whether or not it was a delete. */
        fun onFileJobFinished()
    }
}

/** This list without the files a delete job is removing; the same list if none of them is in it. */
fun <T> List<T>.withoutPendingDeletes(path: (T) -> Path): List<T> {
    val pending = PendingDeletes.paths
    if (pending.isEmpty()) return this
    val kept = filterNot { path(it) in pending }
    return if (kept.size == size) this else kept
}

/** The same state without the files a delete job is removing; the same object if none of them is in it. */
fun <T> Stateful<List<T>>.withoutPendingDeletes(path: (T) -> Path): Stateful<List<T>> {
    val list = value ?: return this
    val kept = list.withoutPendingDeletes(path)
    return when {
        kept === list -> this
        this is Loading -> Loading(kept)
        this is Failure -> Failure(kept, throwable)
        else -> Success(kept)
    }
}
