/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.os.AsyncTask
import java8.nio.file.Path
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItems
import me.zhanghai.android.files.file.showsSameAs
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.filejob.withoutPendingDeletes
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class FileListLiveData(private val path: Path) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null

    // Only the newest load may post; a cancelled I/O often surfaces as InterruptedIOException, not InterruptedException.
    @Volatile
    private var generation = 0

    private val observer: PathObserver

    @Volatile
    private var isChangedWhileInactive = false

    // What was loaded, before the files of running delete jobs are left out. Kept so that a file whose delete failed
    // can show again even if the reload after the job fails too.
    @Volatile
    private var loaded: Stateful<List<FileItem>>? = null

    // A confirmed delete leaves the list at once; when the job is done, the files on disk decide what shows.
    private val pendingDeletesListener = PendingDeletes.Listener { finished ->
        val loaded = loaded
        if (finished) {
            // Not the loaded list again: it still holds the deleted files and would flash them back in. The reload
            // must reach the list even if it finds nothing new: a file whose delete failed is hidden until then.
            mustPostNextLoad = true
            loadValue(quiet = true)
        } else if (loaded != null && loaded.withoutPendingDeletes { it.path }.value?.size != value?.value?.size) {
            value = loaded
        }
    }

    // What a job changed on an SD card through the system (VolumeAccess) reaches no watch on the direct path.
    private val jobFinishedListener = PendingDeletes.FinishListener { mayHaveChanged ->
        if (mayHaveChanged && VolumeAccess.volumeOf(path) != null) onChangeObserved()
    }

    @Volatile
    private var mustPostNextLoad = false

    // Every value passes here on the main thread, also a load that finished just before a delete was confirmed.
    override fun setValue(value: Stateful<List<FileItem>>?) {
        loaded = value
        if (value is Success) {
            mustPostNextLoad = false
        }
        super.setValue(value?.withoutPendingDeletes { it.path })
    }

    init {
        loadValue()
        observer = PathObserver(path) { onChangeObserved() }
        PendingDeletes.addListener(pendingDeletesListener)
        PendingDeletes.addFinishListener(jobFinishedListener)
    }

    /** [quiet]: reload behind the list that is showing, without a loading state: nobody asked for this reload. */
    fun loadValue(quiet: Boolean = false) {
        val generation = ++this.generation
        future?.cancel(true)
        if (!(quiet && value is Success)) {
            value = Loading(loaded?.value)
        }
        future = (AsyncTask.THREAD_POOL_EXECUTOR as ExecutorService).submit<Unit> {
            HiddenFromView.awaitLoadedOnWorkerThread()
            val value = try {
                val paths = path.newDirectoryStream().use { directoryStream ->
                    // A failure while reading the folder is not caught here: half a folder must not pass as all of it.
                    val paths = mutableListOf<Path>()
                    for (path in directoryStream) {
                        paths.add(path)
                    }
                    paths
                }
                me.zhanghai.android.files.settings.FolderColors.prune(
                    path, paths.map { it.fileName.toString() }
                )
                Success(paths.loadFileItems { _, e -> e.printStackTrace() })
            } catch (e: InterruptedException) {
                // A newer load replaced this one.
                return@submit
            } catch (e: Exception) {
                // Also what a cancelled load runs into, which the check below drops; a timeout is shown.
                Failure(loaded?.value, e)
            }
            if (generation != this.generation) {
                return@submit
            }
            // Most reloads find what is already showing (MediaStore and folders report changes that change no item):
            // then there is nothing to sort, compare and draw again.
            val showing = loaded
            if (value is Success && showing is Success && !mustPostNextLoad && value.value.showsSameAs(showing.value)) {
                return@submit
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
        PendingDeletes.removeFinishListener(jobFinishedListener)
        ++generation
        future?.cancel(true)
    }
}
