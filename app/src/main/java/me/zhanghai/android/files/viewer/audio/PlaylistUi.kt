/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ProcessMemory
import me.zhanghai.android.files.util.getDimensionPixelSizeByAttr

internal class PlaylistEdits : ViewModel() {
    data class Result(
        val dir: String, val oldName: String?, val name: String?, val message: Int,
        val undo: PlaylistStore.Undo? = null, val at: Long = SystemClock.uptimeMillis()
    )
    val result = MutableLiveData<Result>()
    private val gate = Mutex()

    fun change(store: PlaylistStore, action: () -> Result) {
        viewModelScope.launch(NonCancellable) {
            gate.withLock {
                result.value = withContext(Dispatchers.IO) {
                    try { action() } catch (e: Exception) {
                        e.printStackTrace()
                        Result(store.dir.path, null, null, R.string.music_playlist_failed)
                    }
                }
            }
        }
    }
}

internal class PlaylistUi(
    private val activity: FragmentActivity,
    private val root: View,
    store: () -> PlaylistStore,
    private val favorites: Boolean = true,
    private val changed: (String?, String?) -> Unit
) {
    private val edits = ViewModelProvider(activity)[PlaylistEdits::class.java]
    private val ready = CompletableDeferred<PlaylistStore>()
    private var dialog: AlertDialog? = null
    private var input: EditText? = null
    private var state: Bundle? = null

    init {
        activity.lifecycleScope.launch {
            val target = try {
                withContext(Dispatchers.IO) { store() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ready.completeExceptionally(e)
                failed(e)
                return@launch
            }
            ready.complete(target)
            edits.result.observe(activity) { result ->
                if (result.dir != target.dir.path) return@observe
                changed(result.oldName, result.name)
                val remaining = (10_000L - (SystemClock.uptimeMillis() - result.at)).coerceAtLeast(0).toInt()
                if (remaining <= 0) return@observe
                val message = if (result.message == R.string.music_playlist_added) {
                    activity.getString(result.message, PlaylistStore.title(result.name.orEmpty()))
                } else activity.getString(result.message)
                Snackbar.make(root, message, if (result.undo == null) Snackbar.LENGTH_LONG else remaining).apply {
                    result.undo?.let { undo ->
                        setAction(R.string.music_tag_undo) {
                            edits.result.value = result.copy(undo = null, at = -10_000L)
                            edits.change(target) {
                                undo.restore()
                                PlaylistEdits.Result(target.dir.path, null, null, R.string.playlist_saved)
                            }
                        }
                    }
                }.show()
            }
        }
    }

    private fun failed(error: Exception) {
        error.printStackTrace()
        Snackbar.make(root, R.string.music_playlist_failed, Snackbar.LENGTH_LONG).show()
    }

    private fun withStore(action: (PlaylistStore) -> Unit) {
        activity.lifecycleScope.launch {
            try {
                action(ready.await())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun save(): Bundle? = state?.takeIf { dialog?.isShowing == true }?.let {
        Bundle(it).apply { input?.let { putString("text", it.text.toString()) } }
    }

    fun restore(saved: Bundle?) {
        if (saved == null) return
        val paths = saved.getStringArrayList("paths") ?: run {
            @Suppress("UNCHECKED_CAST")
            (saved.getString("pathsToken")?.let(ProcessMemory::get) as? List<String>)
        } ?: run {
            Snackbar.make(root, R.string.music_playlist_failed, Snackbar.LENGTH_LONG).show()
            return
        }
        when (saved.getString("mode")) {
            "pick" -> pick(paths)
            "new" -> new(paths, saved.getString("text").orEmpty())
            "rename" -> rename(saved.getString("name") ?: return, saved.getString("text"))
            "delete" -> delete(saved.getString("name") ?: return)
        }
    }

    private fun remember(mode: String, paths: List<String> = emptyList(), name: String? = null) {
        state = Bundle().apply {
            putString("mode", mode)
            putString("name", name)
            if (paths.sumOf { it.length } <= 50_000) putStringArrayList("paths", ArrayList(paths))
            else putString("pathsToken", ProcessMemory.put(paths))
        }
        input = null
    }

    fun pick(paths: List<String>, names: List<String>? = null) {
        if (names == null) {
            activity.lifecycleScope.launch {
                try {
                    val target = ready.await()
                    val loaded = withContext(Dispatchers.IO) { target.names() }
                    if (!activity.isFinishing) pick(paths, loaded)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                    Snackbar.make(root, R.string.music_playlist_failed, Snackbar.LENGTH_LONG).show()
                }
            }
            return
        }
        remember("pick", paths)
        val choices = names.filter { !favorites || it != PlaylistStore.FAVORITES_FILE }
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.music_playlist_add)
            .setItems((listOf(activity.getString(R.string.music_playlist_new)) + choices.map(PlaylistStore::title)).toTypedArray()) { _, which ->
                if (which == 0) new(paths) else add(choices[which - 1], paths)
            }.show()
    }

    private fun add(name: String, paths: List<String>) = withStore { store ->
        edits.change(store) {
            store.add(name, paths, requireFiles = true)
            PlaylistEdits.Result(store.dir.path, null, name, R.string.music_playlist_added)
        }
    }

    fun new(paths: List<String> = emptyList(), initial: String = "") {
        remember("new", paths)
        nameDialog(R.string.music_playlist_new, initial) { title ->
            val name = PlaylistStore.fileName(title) ?: return@nameDialog false
            add(name, paths)
            true
        }
    }

    fun rename(name: String, initial: String? = null) {
        remember("rename", name = name)
        nameDialog(R.string.rename, initial ?: PlaylistStore.title(name)) { title ->
            if (PlaylistStore.fileName(title) == null) return@nameDialog false
            withStore { store ->
                edits.change(store) {
                    val renamed = store.rename(name, title)
                    PlaylistEdits.Result(store.dir.path, name, renamed, R.string.playlist_saved)
                }
            }
            true
        }
    }

    private fun nameDialog(title: Int, initial: String, save: (String) -> Boolean) {
        val field = TextInputEditText(activity).apply { setText(initial) }
        input = field
        val layout = TextInputLayout(activity).apply {
            hint = activity.getString(R.string.music_playlist_name)
            setStartIconDrawable(R.drawable.queue_music_icon_white_24dp)
            addView(field)
            val gutter = activity.getDimensionPixelSizeByAttr(R.attr.ordoGutter)
            setPadding(gutter, activity.resources.getDimensionPixelSize(R.dimen.phi_8), gutter, 0)
        }
        dialog = MaterialAlertDialogBuilder(activity).setTitle(title).setView(layout)
            .setPositiveButton(R.string.music_tag_save, null)
            .setNegativeButton(android.R.string.cancel, null).show().also { shown ->
                shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    if (save(field.text.toString())) shown.dismiss()
                    else layout.error = activity.getString(R.string.music_playlist_failed)
                }
            }
        field.requestFocus()
    }

    fun delete(name: String) {
        remember("delete", name = name)
        dialog = MaterialAlertDialogBuilder(activity)
            .setMessage(activity.getString(R.string.playlist_delete_confirm, PlaylistStore.title(name)))
            .setPositiveButton(R.string.music_playlist_delete) { _, _ ->
                withStore { store ->
                    edits.change(store) {
                        val undo = store.deleteWithUndo(name)
                        PlaylistEdits.Result(store.dir.path, name, null, R.string.playlist_deleted, undo)
                    }
                }
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    fun remove(name: String, paths: List<String>) = withStore { store ->
        edits.change(store) {
            val undo = store.removeWithUndo(name, paths)
            PlaylistEdits.Result(store.dir.path, null, null, R.string.playlist_removed, undo)
        }
    }

    fun reorder(name: String) = withStore { store ->
        if (activity.supportFragmentManager.isStateSaved) return@withStore
        PlaylistOrderSheet().apply {
            arguments = Bundle().apply { putString("dir", store.dir.path); putString("name", name) }
        }.show(activity.supportFragmentManager, "PlaylistOrder")
    }
}
