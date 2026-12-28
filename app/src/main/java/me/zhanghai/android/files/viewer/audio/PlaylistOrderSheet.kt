/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicQueueRowBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.ProcessMemory

class PlaylistOrderSheet : DialogFragment() {
    private data class Order(val paths: List<String>, val indices: List<Int>)
    private var paths: List<String>? = null
    private val order = mutableListOf<Int>()
    private val rows = Rows()
    private var loading = false
    private lateinit var drag: ItemTouchHelper
    private val store get() = PlaylistStore(File(requireArguments().getString("dir")!!))
    private val name get() = requireArguments().getString("name")!!

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val list = RecyclerView(requireContext()).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
        }
        drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = false
            override fun onMove(list: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean =
                move(from.bindingAdapterPosition, to.bindingAdapterPosition)
            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {}
        })
        drag.attachToRecyclerView(list)
        val restored = savedInstanceState?.getString("order")?.let(ProcessMemory::get) as? Order
        if (restored != null) {
            paths = restored.paths
            order += restored.indices
        }
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.playlist_reorder).setView(list)
            .setPositiveButton(R.string.music_tag_save) { _, _ ->
                val expected = paths ?: return@setPositiveButton
                val indices = order.toList()
                val target = store
                val name = name
                ViewModelProvider(requireActivity())[PlaylistEdits::class.java].change(target) {
                    target.reorder(name, expected, indices)
                    PlaylistEdits.Result(target.dir.path, null, null, R.string.playlist_saved)
                }
            }.setNegativeButton(android.R.string.cancel, null).create()
    }

    override fun onStart() {
        super.onStart()
        (dialog as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = paths != null
        if (paths != null || loading) return
        loading = true
        lifecycleScope.launch {
            try {
                val target = store
                val name = name
                val loaded = withContext(Dispatchers.IO) { target.read(name) }
                paths = loaded
                order += loaded.indices
                rows.notifyDataSetChanged()
                (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                android.widget.Toast.makeText(context, R.string.music_playlist_failed, android.widget.Toast.LENGTH_LONG).show()
                dismissAllowingStateLoss()
            } finally {
                loading = false
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        paths?.let { outState.putString("order", ProcessMemory.put(Order(it, order.toList()))) }
    }

    private fun move(from: Int, to: Int): Boolean {
        if (from !in order.indices || to !in order.indices) return false
        order.add(to, order.removeAt(from))
        rows.notifyItemMoved(from, to)
        rows.notifyItemRangeChanged(minOf(from, to), kotlin.math.abs(from - to) + 1)
        return true
    }

    private inner class Rows : RecyclerView.Adapter<Rows.Holder>() {
        inner class Holder(val row: MusicQueueRowBinding) : RecyclerView.ViewHolder(row.root)
        override fun getItemCount() = order.size
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val holder = Holder(MusicQueueRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))
            if (Settings.isNewDesign) QueueLook.dressRow(holder.row)
            holder.row.handle.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) drag.startDrag(holder)
                false
            }
            return holder
        }
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val path = paths!![order[position]]
            holder.row.title.text = File(path).nameWithoutExtension
            holder.row.subtitle.isVisible = false
            if (Settings.isNewDesign) QueueLook.showCover(holder.row, null, holder.row.title.text)
            ViewCompat.removeAccessibilityAction(holder.itemView, R.id.queue_move_up)
            ViewCompat.removeAccessibilityAction(holder.itemView, R.id.queue_move_down)
            if (position > 0) ViewCompat.replaceAccessibilityAction(holder.itemView,
                androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                    R.id.queue_move_up, getString(R.string.music_queue_move_up)), getString(R.string.music_queue_move_up)
            ) { _, _ -> move(holder.bindingAdapterPosition, holder.bindingAdapterPosition - 1) }
            if (position < order.lastIndex) ViewCompat.replaceAccessibilityAction(holder.itemView,
                androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                    R.id.queue_move_down, getString(R.string.music_queue_move_down)), getString(R.string.music_queue_move_down)
            ) { _, _ -> move(holder.bindingAdapterPosition, holder.bindingAdapterPosition + 1) }
        }
    }
}
