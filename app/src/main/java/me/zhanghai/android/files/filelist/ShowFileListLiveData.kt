/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.LinkOption
import java8.nio.file.Files
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.filejob.filterList
import me.zhanghai.android.files.filejob.withoutPendingDeletes
import android.content.Intent
import android.os.AsyncTask
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.os.Environment
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.composed
import me.zhanghai.android.files.util.valueCompat
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** The files an AI "show" plan finds, searched again on every load, so the list follows deletes and renames. */
class ShowFileListLiveData(
    private val request: Request,
    private val query: String
) : CloseableLiveData<Stateful<List<FileItem>>>() {
    /**
     * What the command sheet understood: the plan, the folders it searches, and in words a title and the filters.
     * It never travels in the intent: FileListActivity is exported, so the intent only carries a random token for a
     * request kept in this process. Another app cannot forge one, and after the process is gone the token is void.
     */
    class Request(val plan: CommandPlan, val sources: List<File>, val title: String, val detail: String) {
        companion object {
            private val pending = ConcurrentHashMap<String, Request>()

            /** Keeps [request] for the list about to open and returns its token. */
            fun register(request: Request): String =
                UUID.randomUUID().toString().also { pending[it] = request }

            /** The list is gone for good (its view model is cleared): its token is void. */
            fun release(intent: Intent) {
                intent.getStringExtra(FileListActivity.EXTRA_SHOW_TOKEN)?.let { pending.remove(it) }
            }

            fun from(intent: Intent): Request? =
                intent.getStringExtra(FileListActivity.EXTRA_SHOW_TOKEN)?.let { pending[it] }
                    ?.takeIf { it.plan.action == "show" }
        }
    }

    private var future: Future<Unit>? = null
    private val handler = Handler(Looper.getMainLooper())


    // A delete from this list, or from a viewer opened from it, takes the item away at once; when the job is done the
    // files on disk decide. The search itself is not run again for that.
    @Volatile
    private var loaded: Stateful<List<FileItem>>? = null
    private val gone = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Path, Boolean>())
    private val pendingDeletesListener = PendingDeletes.Listener { finished ->
        val loaded = loaded ?: return@Listener
        if (!finished) {
            value = loaded
            return@Listener
        }
        dropMissing()
    }

    // Back from a viewer that deleted directly (not through a file job): the list checks its items on disk.
    override fun onActive() {
        super.onActive()
        dropMissing()
    }

    private fun dropMissing() {
        val loaded = loaded ?: return
        AsyncTask.THREAD_POOL_EXECUTOR.execute {
            var dropped = false
            loaded.value?.forEach {
                if (it.path !in gone && !Files.exists(it.path, LinkOption.NOFOLLOW_LINKS)) dropped = gone.add(it.path) || dropped
            }
            if (dropped && this.loaded === loaded) postValue(loaded)
        }
    }

    override fun setValue(value: Stateful<List<FileItem>>?) {
        loaded = value
        super.setValue(value?.withoutPendingDeletes { it.path }?.filterList { it.path !in gone })
    }

    init {
        loadValue()
        PendingDeletes.addListener(pendingDeletesListener)
    }

    fun loadValue() {
        future?.cancel(true)
        gone.clear()
        value = Loading(value?.value)
        future = executor.submit<Unit> {
            val result = try {
                @Suppress("DEPRECATION")
                val root = Environment.getExternalStorageDirectory()
                val found = CommandFiles.show(request.plan, request.sources, root)
                if (found.capped) {
                    // Honest about a partial list: the walk stopped at the result or text limit.
                    handler.post { Toast.makeText(application, R.string.ai_show_capped, Toast.LENGTH_LONG).show() }
                }
                val files = found.files
                    .filter { query.isEmpty() || it.name.composed().contains(query.composed(), true) }
                    .mapNotNull {
                        if (Thread.currentThread().isInterrupted) return@submit
                        try { Paths.get(it.path).loadFileItem() } catch (_: Exception) { null }
                    }
                Success(files)
            } catch (exception: Exception) {
                Failure(valueCompat.value, exception)
            }
            postValue(result)
        }
    }

    override fun close() {
        future?.cancel(true)
        PendingDeletes.removeListener(pendingDeletesListener)
    }

    private companion object {
        val executor = Executors.newSingleThreadExecutor()
    }
}
