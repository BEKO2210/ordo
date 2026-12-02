/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.AsyncTask
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItems
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.filejob.withoutPendingDeletes
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.valueCompat
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class FileListLiveData(private val path: Path) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null

    private val observer: PathObserver

    @Volatile
    private var isChangedWhileInactive = false

    // A confirmed delete leaves the list at once; when the job is done, the folder on disk decides what shows.
    private val pendingDeletesListener = PendingDeletes.Listener { finished ->
        if (finished) {
            loadValue(quiet = true)
        } else {
            val files = value?.value?.withoutPendingDeletes { it.path } ?: return@Listener
            value = when (val stateful = value!!) {
                is Loading -> Loading(files)
                is Failure -> Failure(files, stateful.throwable)
                is Success -> Success(files)
            }
        }
    }

    init {
        loadValue()
        observer = PathObserver(path) { onChangeObserved() }
        PendingDeletes.addListener(pendingDeletesListener)
    }

    /** [quiet]: reload behind the list that is showing, without a loading state: nobody asked for this reload. */
    fun loadValue(quiet: Boolean = false) {
        future?.cancel(true)
        if (!(quiet && value is Success)) {
            value = Loading(value?.value)
        }
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            val value = try {
                val paths = path.newDirectoryStream().use { directoryStream ->
                    val paths = mutableListOf<Path>()
                    try {
                        for (path in directoryStream) {
                            paths.add(path)
                        }
                    } catch (e: DirectoryIteratorException) {
                        // TODO: Ignoring such a file can be misleading and we need to support
                        //  files without information.
                        e.printStackTrace()
                    }
                    paths
                }
                Success(paths.loadFileItems { _, e -> e.printStackTrace() }.withoutPendingDeletes { it.path })
            } catch (e: InterruptedException) {
                // A newer load replaced this one.
                return@submit
            } catch (e: Exception) {
                Failure(valueCompat.value, e)
            }
            postValue(value)
        }
    }

    private fun onChangeObserved() {
        if (hasActiveObservers()) {
            loadValue(quiet = true)
        } else {
            isChangedWhileInactive = true
        }
    }

    override fun onActive() {
        if (isChangedWhileInactive) {
            loadValue(quiet = true)
            isChangedWhileInactive = false
        }
    }

    override fun close() {
        observer.close()
        PendingDeletes.removeListener(pendingDeletesListener)
        future?.cancel(true)
    }
}
