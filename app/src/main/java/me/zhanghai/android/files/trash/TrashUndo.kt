/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.trash

import android.content.Context
import android.view.View
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.MutableLiveData
import com.google.android.material.snackbar.Snackbar
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.filejob.FileJobService

/** ViewModel-owned presentation state for the existing journal and trash restore job. Main thread only. */
class TrashUndo(private val onRestored: (List<Path>) -> Unit = {}) {
    data class State(val journal: CommandRunner.Journal? = null, val restoring: Int = 0) {
        val keepsViewerOpen: Boolean get() = journal != null || restoring > 0
    }

    val state = MutableLiveData(State())

    fun offer(journal: CommandRunner.Journal) {
        if (journal.trashed.isNotEmpty()) state.value = state.value!!.copy(journal = journal)
    }

    fun dismiss(journal: CommandRunner.Journal) {
        if (state.value!!.journal === journal) state.value = state.value!!.copy(journal = null)
    }

    fun undo(journal: CommandRunner.Journal, context: Context) {
        // A dismissed/replaced snackbar cannot restore twice or consume a newer action.
        if (state.value!!.journal !== journal) return
        val entries = journal.trashed.map { it.handle as TrashEntry }
        state.value = state.value!!.copy(journal = null, restoring = state.value!!.restoring + 1)
        FileJobService.restoreFromTrash(entries, context.applicationContext) { restored ->
            onRestored(restored)
            state.value = state.value!!.copy(restoring = state.value!!.restoring - 1)
        }
    }
}

/** Rebind after rotation; stopping a view dismisses its snackbar without discarding the journal. */
fun TrashUndo.bind(
    owner: LifecycleOwner,
    anchor: View,
    above: View? = null,
    onStateChanged: () -> Unit = {}
) {
    var snackbar: Snackbar? = null
    var showing: CommandRunner.Journal? = null

    fun hide() {
        showing = null
        val previous = snackbar
        snackbar = null
        previous?.dismiss()
    }

    fun render() {
        if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val journal = state.value!!.journal
        if (journal !== showing) {
            hide()
            if (journal != null) {
                showing = journal
                val count = journal.trashed.size
                snackbar = Snackbar.make(
                    anchor, anchor.resources.getQuantityString(R.plurals.trash_undo_message, count, count),
                    // Long enough to reach the action (Material: 4-10 s for a snackbar with an action).
                    UNDO_DURATION_MILLIS
                ).setTextMaxLines(3).setAction(R.string.trash_undo_action) {
                    undo(journal, anchor.context)
                }.addCallback(object : Snackbar.Callback() {
                    override fun onDismissed(bar: Snackbar?, event: Int) {
                        if (snackbar !== bar) return
                        snackbar = null
                        showing = null
                        dismiss(journal)
                    }
                }).apply {
                    // Keep the undo action clear of a floating button instead of sliding under it.
                    if (above?.isShown == true) anchorView = above
                }.also { it.show() }
            }
        }
        onStateChanged()
    }

    state.observe(owner) { render() }
    owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) = render()
        override fun onStop(owner: LifecycleOwner) = hide()
        override fun onDestroy(owner: LifecycleOwner) = hide()
    })
}

internal const val UNDO_DURATION_MILLIS = 6000
