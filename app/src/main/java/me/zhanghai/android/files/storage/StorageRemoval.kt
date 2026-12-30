/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.FileActionSheet
import me.zhanghai.android.files.file.releasePersistablePermission
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.UNDO_DURATION_MILLIS
import me.zhanghai.android.files.util.getColorByAttr

/**
 * Taking a storage out of Ordo, and putting it back for undo. The last one removed is kept here, not in a screen: the
 * edit screen closes with the removal, and the list or side menu behind it offers the undo. Main thread only.
 */
object StorageRemoval {
    class Offer(val storage: Storage, val index: Int)

    private val _offer = MutableLiveData<Offer?>()
    val offer: LiveData<Offer?> = _offer

    fun remove(storage: Storage) {
        val storages = Settings.STORAGES.loaded()
        val index = storages.indexOfFirst { it.id == storage.id }
        // Removed meanwhile (an edit screen opened twice).
        if (index == -1) return
        _offer.value?.let { finish(it) }
        // The saved one, with its password; the caller's may be older.
        val offer = Offer(storages[index], index)
        Storages.remove(offer.storage)
        _offer.value = offer
    }

    fun undo(offer: Offer) {
        if (_offer.value !== offer) return
        _offer.value = null
        Storages.restore(offer.storage, offer.index)
    }

    /** The time for undo is over. Only now is the access to a folder given back: Android would not return it. */
    // shortcut: a process killed while undo is offered keeps the unused permission; release orphans at start if it matters.
    fun finish(offer: Offer) {
        if (_offer.value !== offer) return
        _offer.value = null
        val tree = offer.storage as? DocumentTree ?: return
        // Added again meanwhile.
        if (Settings.STORAGES.loaded().none { it is DocumentTree && it.uri == tree.uri }) {
            tree.uri.releasePersistablePermission()
        }
    }
}

/** Offers undo for the storage just removed until the time is over or the page is left; turning the device keeps it. */
fun Fragment.bindStorageRemoval(root: View, above: View? = null) {
    var snackbar: Snackbar? = null

    fun hide() {
        val previous = snackbar
        snackbar = null
        previous?.dismiss()
    }

    StorageRemoval.offer.observe(viewLifecycleOwner) { offer ->
        hide()
        if (offer == null) return@observe
        snackbar = Snackbar.make(
            root, getString(R.string.storage_removed_format, offer.storage.getName(requireContext())), UNDO_DURATION_MILLIS
        ).setTextMaxLines(3).setAction(R.string.trash_undo_action) { StorageRemoval.undo(offer) }
            .addCallback(object : Snackbar.Callback() {
                override fun onDismissed(bar: Snackbar?, event: Int) {
                    if (snackbar !== bar) return
                    snackbar = null
                    StorageRemoval.finish(offer)
                }
            }).apply { if (above?.isShown == true) anchorView = above }
            .also { it.show() }
    }
    viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            val wasShowing = snackbar != null
            hide()
            if (wasShowing && !requireActivity().isChangingConfigurations) {
                StorageRemoval.offer.value?.let { StorageRemoval.finish(it) }
            }
        }
    })
}

/** What can be done with [storage] in a list: a sheet in the new design, a popup at [anchor] in the classic one. */
fun Fragment.showStorageMenu(anchor: View, storage: Storage, onEdit: () -> Unit) {
    val context = requireContext()
    PopupMenu(context, anchor, Gravity.END).apply {
        inflate(R.menu.storage_item)
        // The device's own storage cannot be removed, only hidden.
        val deviceStorage = storage as? DeviceStorage
        menu.findItem(R.id.action_toggle_storage_visibility).apply {
            isVisible = deviceStorage != null
            setTitle(if (storage.isVisible) R.string.hide else R.string.show)
        }
        menu.findItem(R.id.action_remove_storage).isVisible = deviceStorage == null
        setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_edit_storage -> onEdit()
                R.id.action_toggle_storage_visibility ->
                    Storages.replace(deviceStorage!!.copy_(isVisible = !storage.isVisible))
                R.id.action_remove_storage -> ConfirmRemoveStorageDialogFragment.show(storage, false, this@showStorageMenu)
            }
            true
        }
        if (Settings.isNewDesign) {
            FileActionSheet.show(
                context, storage.getName(context), storage.description, menu,
                bindPreview = {
                    it.setImageResource(storage.iconRes)
                    it.imageTintList = ColorStateList.valueOf(
                        context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant)
                    )
                },
                actionIcon = {
                    when (it.itemId) {
                        R.id.action_edit_storage -> R.drawable.edit_line_icon_24dp
                        R.id.action_remove_storage -> R.drawable.close_icon_white_24dp
                        else -> if (storage.isVisible) {
                            R.drawable.image_editor_visibility_off_icon_24dp
                        } else {
                            R.drawable.image_editor_visibility_icon_24dp
                        }
                    }
                }
            ) { menu.performIdentifierAction(it, 0) }
        } else {
            show()
        }
    }
}
