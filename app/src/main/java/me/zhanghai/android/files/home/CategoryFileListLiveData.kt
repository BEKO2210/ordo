/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItems
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.filejob.withoutPendingDeletes
import me.zhanghai.android.files.util.CloseableLiveData
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.valueCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

class CategoryFileListLiveData(
    private val category: HomeCategory,
    private val query: String
) : CloseableLiveData<Stateful<List<FileItem>>>() {
    private var future: Future<Unit>? = null
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSince = 0L
    private val reload = Runnable {
        pendingSince = 0
        loadValue(quiet = true)
    }

    // A delete of thousands of files changes MediaStore thousands of times. Reload once things are quiet for a
    // moment instead of once per change (that ran reloads in parallel until memory ran out), but after
    // MAX_WAIT_MILLIS at the latest: MediaStore keeps changing long after the files are gone, and the list must
    // not show deleted files all that time.
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            val now = SystemClock.uptimeMillis()
            if (pendingSince == 0L) pendingSince = now
            handler.removeCallbacks(reload)
            handler.postDelayed(reload, if (now - pendingSince >= MAX_WAIT_MILLIS) 0 else RELOAD_DELAY_MILLIS)
        }
    }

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
        application.contentResolver.registerContentObserver(
            MediaStore.Files.getContentUri("external"), true, observer
        )
        PendingDeletes.addListener(pendingDeletesListener)
        loadValue()
    }

    /** [quiet]: reload behind the list that is showing, without a loading state: nobody asked for this reload. */
    fun loadValue(quiet: Boolean = false) {
        future?.cancel(true)
        if (!(quiet && value is Success)) {
            value = Loading(value?.value)
        }
        future = executor.submit<Unit> {
            val result = try {
                val files = HomeRepository(application).loadCategoryPaths(category, query).loadFileItems()
                    .withoutPendingDeletes { it.path }
                Success(files)
            } catch (_: InterruptedException) {
                // A newer load replaced this one: nobody will see this result.
                return@submit
            } catch (exception: Exception) {
                Failure(valueCompat.value, exception)
            }
            postValue(result)
        }
    }

    override fun close() {
        application.contentResolver.unregisterContentObserver(observer)
        PendingDeletes.removeListener(pendingDeletesListener)
        handler.removeCallbacks(reload)
        future?.cancel(true)
    }

    private companion object {
        const val RELOAD_DELAY_MILLIS = 800L
        const val MAX_WAIT_MILLIS = 2_000L

        // One load at a time for all category lists.
        val executor: ExecutorService = Executors.newSingleThreadExecutor()
    }
}
