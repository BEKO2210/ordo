/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import androidx.core.content.ContextCompat
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.trash.TrashUndo
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.Renamed
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The open image list. A rotation destroys the view before a delete on that view can update it;
 * this scope outlives the view, so the new fragment reads the list after the file is gone.
 */
class ImageViewerPathsViewModel : ViewModel() {
    private val _paths = MutableStateFlow<List<Path>?>(null)
    val paths: StateFlow<List<Path>?> = _paths

    // File workers only touch the names. The model stays registered across rotation.
    private val aliases = mutableMapOf<String, Set<String>>()
    private var shown = emptyList<Path>()
    private val ids get() = shown.asSequence().map { it.toUri().toString() }

    @Volatile internal var vaulted = false
        private set

    internal fun watch() { open.add(this) }
    override fun onCleared() { open.remove(this) }

    internal companion object {
        private val open = CopyOnWriteArraySet<ImageViewerPathsViewModel>()

        @Synchronized fun follow(changes: PathChanges) {
            for (model in open) model.record(changes)
        }

        @Synchronized fun markVaulted(paths: Set<String>) {
            for (model in open) if (model.containsAny(paths)) model.vaulted = true
        }
    }

    @Synchronized internal fun containsAny(paths: Set<String>): Boolean =
        vaulted || ids.any { id -> id in paths || aliases[id]?.any { it in paths } == true }

    @Synchronized private fun record(changes: PathChanges) {
        fun next(id: String) = (changes(id) as? Renamed.To)?.name
        for (id in ids.distinct()) {
            // The decoder may still hold B while the page can reload a new A.
            val direct = next(id)
            val old = aliases[id].orEmpty()
            if (direct == null && old.isEmpty()) continue
            val moved = old.mapTo(mutableSetOf()) { next(it) ?: it }
            if (direct != null) moved.add(direct)
            aliases[id] = moved
        }
    }

    private fun publish(list: List<Path>, old: Path? = null, new: Path? = null) {
        synchronized(this) {
            if (old != null && new != null) {
                // A second move B -> C may already be recorded against A.
                val id = new.toUri().toString()
                aliases[id] = aliases[id].orEmpty() + aliases[old.toUri().toString()].orEmpty()
            }
            shown = list
            if (aliases.isNotEmpty()) aliases.keys.retainAll(ids.toHashSet())
        }
        _paths.value = list
    }

    /** Index of the path last moved to trash; consumed when undo inserts it back into the pager list. */
    private var pendingTrashIndex: Int? = null
    private var focusPageAfterPathsUpdate: Int? = null

    val trashUndo = TrashUndo { restored ->
        val current = _paths.value.orEmpty()
        // A reload may already have brought the file back: never show it twice.
        val missing = restored.filter { it !in current }
        val indices = missing.map { pendingTrashIndex ?: current.size }
        pendingTrashIndex = null
        if (missing.isEmpty()) return@TrashUndo
        val (merged, focus) = mergeRestoredImagePaths(current, missing, indices)
        focusPageAfterPathsUpdate = focus
        publish(merged)
    }

    fun takeFocusPage(): Int? = focusPageAfterPathsUpdate.also { focusPageAfterPathsUpdate = null }

    /** Pictures already counted for the rating hint; here, so that a rotation does not count them again. */
    val countedPaths = mutableSetOf<Path>()

    /** [trashMove]: the move to the trash failed, so the permanent delete is still open as the way out. */
    class DeleteError(val path: Path, val message: String, val trashMove: Boolean)

    // Before Android 13 the language chosen for Ordo reaches activities only.
    private val languageContext: Context
        get() = ContextCompat.getContextForLanguage(application)

    private val _deleteError = MutableSharedFlow<DeleteError>(extraBufferCapacity = 1)
    val deleteError: SharedFlow<DeleteError> = _deleteError

    /** [exists]: another file already has the name, else [message] says what went wrong. */
    class RenameError(val path: Path, val message: String, val exists: Boolean)

    private val _renameError = MutableSharedFlow<RenameError>(extraBufferCapacity = 1)
    val renameError: SharedFlow<RenameError> = _renameError

    fun ensure(initial: List<Path>) {
        if (_paths.value == null) publish(initial)
    }

    internal fun showCopy(original: Path, copy: Path) {
        val list = _paths.value.orEmpty().toMutableList()
        val index = (list.indexOf(original) + 1).coerceIn(0, list.size)
        list.add(index, copy)
        focusPageAfterPathsUpdate = index
        publish(list)
    }

    fun delete(path: Path, permanently: Boolean) {
        viewModelScope.launch {
            var trashMove = false
            var trashed: TrashEntry? = null
            try {
                // NonCancellable: a rotation used to cancel withContext after the file was already
                // gone, and the list update never ran.
                withContext(NonCancellable + Dispatchers.IO) {
                    trashMove = !permanently && Trash.isEnabled && Trash.canTrash(path)
                    if (trashMove) {
                        trashed = Trash.moveToTrashAndClean(path)
                    } else {
                        val video = hasVideoThumbnail(path)
                        VolumeAccess.awaitWritablePath(path).delete()
                        DeletedFiles().use { it.deleted(path, video) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _deleteError.tryEmit(DeleteError(path, e.toUserMessage(languageContext), trashMove))
                return@launch
            }
            withContext(NonCancellable) {
                val list = _paths.value.orEmpty()
                trashed?.let { entry ->
                    pendingTrashIndex = list.indexOf(path).takeIf { it >= 0 }
                    trashUndo.offer(CommandRunner.Journal(
                        "delete", emptyList(), listOf(CommandRunner.Trashed(File(entry.originalPath), entry)), 0
                    ))
                }
                publish(list.filter { it != path })
            }
        }
    }

    /**
     * The same move as the file list's rename (RenameFileJob): atomic, never over an existing file, and the provider
     * tells MediaStore. Off the main thread like [delete]; the list then names the new path in the same place.
     */
    fun rename(path: Path, newName: String) {
        viewModelScope.launch {
            val newPath = try {
                withContext(NonCancellable + Dispatchers.IO) {
                    if (!exactName(newName)) throw InvalidFileNameException(null)
                    val writable = VolumeAccess.awaitWritablePath(path)
                    writable.moveTo(
                        writable.resolveSibling(newName), LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE
                    )
                    path.resolveSibling(newName).also {
                        me.zhanghai.android.files.viewer.text.TextMemory.moved(path, it)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _renameError.tryEmit(RenameError(path, e.toUserMessage(languageContext),
                    e is FileAlreadyExistsException || e is java.nio.file.FileAlreadyExistsException))
                return@launch
            }
            withContext(NonCancellable) {
                publish(_paths.value.orEmpty().map { if (it == path) newPath else it }, path, newPath)
            }
        }
    }
}
