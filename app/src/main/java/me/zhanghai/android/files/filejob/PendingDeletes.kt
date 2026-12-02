/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import java8.nio.file.Path
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The files a delete job was asked to remove and has not finished with. Lists leave them out at once, so a delete is
 * visible the moment it is confirmed instead of after the job, the media scan and a reload. When the job ends,
 * however it ends, its files are no longer pending and the lists reload: whatever was skipped, failed or cancelled
 * is on disk and shows again.
 */
object PendingDeletes {
    private val handler = Handler(Looper.getMainLooper())
    private val jobs = HashMap<Any, Set<Path>>()
    private val listeners = CopyOnWriteArraySet<Listener>()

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

    /** May be called from any thread and more than once for a job. */
    internal fun finish(job: Any) {
        handler.post {
            if (jobs.remove(job) != null) {
                update()
                listeners.forEach { it.onPendingDeletesChanged(finished = true) }
            }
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

    fun interface Listener {
        /** On the main thread. [finished]: a job ended, so the list on disk is the truth again. */
        fun onPendingDeletesChanged(finished: Boolean)
    }
}

/** This list without the files a delete job is removing. */
fun <T> List<T>.withoutPendingDeletes(path: (T) -> Path): List<T> {
    val pending = PendingDeletes.paths
    return if (pending.isEmpty()) this else filterNot { path(it) in pending }
}
