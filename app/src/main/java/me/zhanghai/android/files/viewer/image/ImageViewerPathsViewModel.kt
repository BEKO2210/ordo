/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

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
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.trash.TrashUndo
import me.zhanghai.android.files.ai.CommandRunner
import java.io.File

/**
 * The open image list. A rotation destroys the view before a delete on that view can update it;
 * this scope outlives the view, so the new fragment reads the list after the file is gone.
 */
class ImageViewerPathsViewModel : ViewModel() {
    private val _paths = MutableStateFlow<List<Path>?>(null)
    val paths: StateFlow<List<Path>?> = _paths
    val trashUndo = TrashUndo { restored ->
        _paths.value = (_paths.value.orEmpty() + restored).distinct()
    }

    /** [trashMove]: the move to the trash failed, so the permanent delete is still open as the way out. */
    class DeleteError(val path: Path, val message: String, val trashMove: Boolean)

    private val _deleteError = MutableSharedFlow<DeleteError>(extraBufferCapacity = 1)
    val deleteError: SharedFlow<DeleteError> = _deleteError

    /** [exists]: another file already has the name, else [message] says what went wrong. */
    class RenameError(val path: Path, val message: String, val exists: Boolean)

    private val _renameError = MutableSharedFlow<RenameError>(extraBufferCapacity = 1)
    val renameError: SharedFlow<RenameError> = _renameError

    fun ensure(initial: List<Path>) {
        if (_paths.value == null) _paths.value = initial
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
                        trashed = Trash.moveToTrashEntry(path)
                    } else {
                        path.delete()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _deleteError.tryEmit(DeleteError(path, e.toString(), trashMove))
                return@launch
            }
            withContext(NonCancellable) {
                trashed?.let { entry ->
                    trashUndo.offer(CommandRunner.Journal(
                        "delete", emptyList(), listOf(CommandRunner.Trashed(File(entry.originalPath), entry)), 0
                    ))
                }
                _paths.value = _paths.value?.filter { it != path }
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
                    path.resolveSibling(newName).also {
                        path.moveTo(it, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                _renameError.tryEmit(RenameError(path, e.toString(), e is FileAlreadyExistsException))
                return@launch
            }
            withContext(NonCancellable) {
                _paths.value = _paths.value?.map { if (it == path) newPath else it }
            }
        }
    }
}
