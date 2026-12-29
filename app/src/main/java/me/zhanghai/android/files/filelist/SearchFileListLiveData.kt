/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import java8.nio.file.LinkOption
import java8.nio.file.Files
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.filejob.filterList
import me.zhanghai.android.files.filejob.withoutPendingDeletes
import android.os.AsyncTask
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.common.search
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.valueCompat
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class SearchFileListLiveData(
    private val path: Path,
    private val query: String
) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null
    // A cancelled search ends with an InterruptedIOException; only the newest run may post its result.
    @Volatile
    private var generation = 0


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
        val generation = ++this.generation
        value = Loading(emptyList())
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            val fileList = mutableListOf<FileItem>()
            try {
                val showHiddenFiles = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
                val searchContent = Settings.FILE_LIST_SEARCH_CONTENT.valueCompat
                val useRegex = Settings.FILE_LIST_SEARCH_REGEX.valueCompat
                val listener = listener@{ paths: List<Path> ->
                    if (generation != this.generation) {
                        return@listener
                    }
                    for (path in paths) {
                        val fileItem = try {
                            path.loadFileItem()
                        } catch (e: IOException) {
                            e.printStackTrace()
                            // TODO: Support file without information.
                            continue
                        }
                        fileList.add(fileItem)
                    }
                    if (generation == this.generation) {
                        postValue(Loading(fileList.toList()))
                    }
                }
                if (searchContent || useRegex) {
                    ContentSearch(query, useRegex, searchContent)
                        .search(path, INTERVAL_MILLIS, showHiddenFiles, listener)
                } else {
                    path.search(query, INTERVAL_MILLIS, showHiddenFiles, listener)
                }
                if (generation == this.generation) {
                    postValue(Success(fileList))
                }
            } catch (e: Exception) {
                if (generation != this.generation) {
                    return@submit
                }
                // TODO: Retrieval of previous value is racy.
                postValue(Failure(valueCompat.value, e))
            } catch (t: Throwable) {
                if (generation != this.generation) {
                    return@submit
                }
                // OutOfMemoryError and friends are not Exception; without this the list stays on Loading forever.
                postValue(Failure(valueCompat.value, Exception(t)))
            }
        }
    }

    override fun close() {
        ++generation
        future?.cancel(true)
        PendingDeletes.removeListener(pendingDeletesListener)
    }

    companion object {
        private const val INTERVAL_MILLIS = 500L
    }
}
