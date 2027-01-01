/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.RenameBatch.Plan
import me.zhanghai.android.files.trash.UNDO_DURATION_MILLIS

/** Only the latest successful group can be undone. Keep it across view recreation, including rotation. */
internal class RenameUndo : ViewModel() {
    private val pending = MutableLiveData<Pair<Plan, Int>?>()

    fun offer(plan: Plan, count: Int) { pending.value = plan to count }

    fun bind(owner: LifecycleOwner, anchor: View, above: View?, reload: () -> Unit) {
        var current: Snackbar? = null
        fun hide() {
            val previous = current
            current = null
            previous?.dismiss()
        }
        fun render() {
            val action = pending.value ?: return hide()
            if (current != null) return
            val context = anchor.context
            current = Snackbar.make(anchor, context.getString(R.string.batch_done, action.second), UNDO_DURATION_MILLIS)
                .setAction(R.string.trash_undo_action) {
                    if (pending.value === action) {
                        pending.value = null
                        FileJobService.renameBatch(action.first, context)
                    }
                }.addCallback(object : Snackbar.Callback() {
                    override fun onDismissed(bar: Snackbar?, event: Int) {
                        if (current === bar && pending.value === action) pending.value = null
                    }
                }).apply { if (above?.isShown == true) anchorView = above }
            current?.show()
        }
        pending.observe(owner) {
            hide()
            reload()
            render()
        }
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = render()
            override fun onStop(owner: LifecycleOwner) = hide()
        })
    }
}

internal fun Fragment.bindRenameUndo(anchor: View, above: View? = null, reload: () -> Unit) =
    ViewModelProvider(this)[RenameUndo::class.java].bind(viewLifecycleOwner, anchor, above, reload)
