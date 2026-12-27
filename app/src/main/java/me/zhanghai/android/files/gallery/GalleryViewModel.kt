/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.home.AutoReload
import me.zhanghai.android.files.home.RecentDeleteFilter
import me.zhanghai.android.files.trash.TrashUndo

data class GalleryState(
    val images: List<GalleryImage> = emptyList(),
    val sections: List<GallerySection> = emptyList(),
    val albums: List<GalleryAlbum> = emptyList(),
    val isLoading: Boolean = true,
    val error: Boolean = false
)

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = GalleryRepository(application)
    private val _state = MutableLiveData(GalleryState())
    val state: LiveData<GalleryState> = _state
    val trashUndo = TrashUndo { reload() }
    var query: String = ""
    var tabPosition: Int = galleryStartTab()
    /** By URI, in the order chosen; here so that a rotation keeps it. Only what the grid shows is ever in it. */
    val selectedImages = linkedMapOf<String, GalleryImage>()

    /** The new design only: "Select" was tapped and a tap on a picture chooses it, also before the first one is chosen. */
    var isSelecting = false
    private val auto = AutoReload(
        viewModelScope, QUIET_MS, MAX_WAIT_MS, MIN_PAUSE_MS, SystemClock::elapsedRealtime
    ) { load() }
    private var watching = false
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = auto.signal()
        override fun onChange(selfChange: Boolean, uri: android.net.Uri?) = auto.signal()
    }
    private val deletes = RecentDeleteFilter<GalleryImage> { it.path }
    private val pendingDeletesListener = PendingDeletes.Listener { finished ->
        val visible = if (finished) deletes.onFinished(PendingDeletes.paths) else deletes.onPending(PendingDeletes.paths)
        _state.value = _state.value!!.withVisibleImages(visible)
    }
    private val jobFinishedListener = PendingDeletes.FinishListener { mayChangeFiles ->
        if (mayChangeFiles) {
            deletes.noteJobFinished()
            reload()
        }
    }

    init {
        PendingDeletes.addListener(pendingDeletesListener)
        PendingDeletes.addFinishListener(jobFinishedListener)
        reload()
    }

    fun reload() = auto.reloadNow()

    fun watchChanges(watch: Boolean) {
        if (watch == watching) return
        watching = watch
        val resolver = getApplication<Application>().contentResolver
        if (watch) {
            val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            resolver.registerContentObserver(uri, true, observer)
        } else {
            resolver.unregisterContentObserver(observer)
            auto.stop()
        }
    }

    private suspend fun load() {
        val generation = deletes.generation
        // A change in the photo library reloads quietly; the circle only shows while there is nothing to show yet
        // (a pull to refresh shows its own).
        if (_state.value?.images.isNullOrEmpty()) _state.value = _state.value?.copy(isLoading = true, error = false)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val images = repository.load()
                val zone = ZoneId.systemDefault()
                // Grouping tens of thousands of photos stays off the main thread too.
                GalleryState(
                    images,
                    groupGalleryImages(images, LocalDate.now(zone), zone),
                    groupGalleryAlbums(images),
                    isLoading = false
                )
            }
        }
        if (generation != deletes.generation) return
        val loaded = result.getOrElse { GalleryState(isLoading = false, error = true) }
        val visible = deletes.onLoaded(loaded.images, PendingDeletes.paths, generation) ?: return
        _state.value = loaded.withVisibleImages(visible)
    }

    override fun onCleared() {
        PendingDeletes.removeListener(pendingDeletesListener)
        PendingDeletes.removeFinishListener(jobFinishedListener)
        watchChanges(false)
    }

    companion object {
        private const val QUIET_MS = 800L
        private const val MAX_WAIT_MS = 3000L
        private const val MIN_PAUSE_MS = 3000L
    }
}
