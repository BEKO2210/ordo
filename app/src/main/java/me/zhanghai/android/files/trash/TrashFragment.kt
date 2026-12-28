/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.trash

import androidx.activity.OnBackPressedCallback
import androidx.core.view.isInvisible
import androidx.recyclerview.widget.ConcatAdapter
import me.zhanghai.android.files.design.PageListHeader
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.file.bindFolderIcon

import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.Environment
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import coil.transform.RoundedCornersTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.coil.VideoFrameFetcher
import me.zhanghai.android.files.databinding.TrashFragmentBinding
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.design.asOneCard
import me.zhanghai.android.files.design.dressEmptySign
import me.zhanghai.android.files.design.dressRow
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.setUpRestoreDeleteBar
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.ui.showRestoreDeleteBar
import me.zhanghai.android.files.util.getColorByAttr

class TrashFragment : Fragment(), HomeNavigationGuard, ConfirmDeleteTrashEntriesDialogFragment.Listener {
    private val viewModel by viewModels<TrashViewModel>()

    private lateinit var binding: TrashFragmentBinding

    private val adapter = Adapter()

    /** The new design only: how long the files stay, and the way to empty the trash without the menu. */
    private val header = PageListHeader {
        it.headerText.text = binding.emptyDescription.text
        val size = adapter.items.sumOf { item -> item.size }.asFileSize().formatHumanReadable(it.root.context)
        it.headerTitle.text = "${resources.getQuantityString(R.plurals.file_list_item_count, adapter.items.size, adapter.items.size)} · $size"
        it.headerButton.setText(R.string.trash_empty_action)
        it.headerButton.setTextColor(it.root.context.getColorByAttr(androidx.appcompat.R.attr.colorError))
        // While files are being ticked, "Delete permanently" below is about those.
        it.headerButton.isInvisible = isSelecting
        it.headerButton.setOnClickListener { emptyTrash() }
    }

    private val isSelecting: Boolean
        get() = viewModel.isSelecting || viewModel.selectedIds.isNotEmpty()

    /** The new design only: back leaves the selection first. */
    private val selectionBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = endSelection()
    }

    override fun onHomeNavigation(): Boolean {
        if (!selectionBackCallback.isEnabled) return false
        selectionBackCallback.handleOnBackPressed()
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
        // After a process death the restored delete question has lost its files (they lived in the old view model):
        // confirming it would delete nothing, so it goes and the user asks again.
        if (viewModel.pendingDeletePaths.isEmpty()) {
            childFragmentManager.fragments.filterIsInstance<ConfirmDeleteTrashEntriesDialogFragment>()
                .forEach { it.dismiss() }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        TrashFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        binding.recyclerView.layoutManager = LinearLayoutManager(activity)
        binding.recyclerView.adapter = if (Settings.isNewDesign) ConcatAdapter(header, adapter) else adapter
        if (Settings.isNewDesign) {
            binding.recyclerView.asOneCard { header.itemCount }
            binding.emptyIcon.dressEmptySign()
        }
        activity.onBackPressedDispatcher.addCallback(viewLifecycleOwner, selectionBackCallback)
        adapter.showsBoxes = Settings.isNewDesign && isSelecting
        binding.swipeRefreshLayout.setOnRefreshListener { viewModel.reload() }
        view.findViewById<View>(R.id.restoreDeleteBar).setUpRestoreDeleteBar(
            onRestore = {
                FileJobService.restoreFromTrash(selectedEntries(), requireContext())
                clearSelectionAndReloadLater()
            },
            onDelete = { confirmDelete(selectedEntries(), R.plurals.trash_delete_message_format) }
        )
        viewModel.isLoading.observe(viewLifecycleOwner) {
            binding.swipeRefreshLayout.isRefreshing = it
        }
        viewModel.items.observe(viewLifecycleOwner) {
            adapter.items = it
            header.isVisible = it.isNotEmpty()
            if (it.isNotEmpty()) header.notifyItemChanged(0)
            binding.emptyView.isVisible = it.isEmpty()
            updateSelection()
        }
        Settings.TRASH_RETENTION_DAYS.observe(viewLifecycleOwner) { value ->
            val days = trashRetentionDays(value)
            binding.emptyDescription.text = if (days != null) {
                getString(R.string.trash_empty_retention_days, days)
            } else {
                getString(R.string.trash_empty_retention_never)
            }
            if (header.isVisible) header.notifyItemChanged(0)
        }
    }

    override fun onResume() {
        super.onResume()

        viewModel.reload()
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.trash, menu)
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        val hasItems = adapter.items.isNotEmpty()
        menu.findItem(R.id.action_select).isVisible = Settings.isNewDesign && hasItems && !isSelecting
        menu.findItem(R.id.action_select_all).isVisible = hasItems
        menu.findItem(R.id.action_empty).isVisible = hasItems || viewModel.hasOrphans
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                if (selectionBackCallback.isEnabled) endSelection() else requireActivity().finish()
                true
            }
            R.id.action_select -> {
                viewModel.isSelecting = true
                updateSelection()
                true
            }
            R.id.action_select_all -> {
                viewModel.selectedIds += adapter.items.map { it.entry.id }
                adapter.notifyDataSetChanged()
                updateSelection()
                true
            }
            R.id.action_empty -> {
                emptyTrash()
                true
            }
            else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
        }

    private fun emptyTrash() {
        val entries = adapter.items.map { it.entry }
        viewLifecycleOwner.lifecycleScope.launch {
            // Lists every volume's trash folders, up to thousands of entries on an SD card or USB drive.
            val orphans = withContext(Dispatchers.IO) { Trash.orphans().map { it.path } }
            viewLifecycleOwner.withStarted {
                confirmDelete(entries, R.plurals.trash_empty_message_format, orphans)
            }
        }
    }

    private fun placeName(path: String): String = path.substringBeforeLast('/').let { folder ->
        val root = Environment.getExternalStorageDirectory().path
        if (folder == root && Settings.isNewDesign) getString(R.string.home_storage_internal) else folder.removePrefix("$root/")
    }

    private fun selectedEntries(): List<TrashEntry> =
        adapter.items.map { it.entry }.filter { it.id in viewModel.selectedIds }

    private fun confirmDelete(entries: List<TrashEntry>, messageRes: Int, orphans: List<String> = emptyList()) {
        if (entries.isEmpty() && orphans.isEmpty()) {
            return
        }
        viewModel.pendingDeletePaths = entries.flatMap { listOf(it.file.path, it.infoFile.path) } + orphans
        // Orphans count too: the question names everything that is about to go.
        ConfirmDeleteTrashEntriesDialogFragment.show(entries.size + orphans.size, messageRes, this)
    }

    override fun deleteTrashEntries() {
        // Empty after the process was killed with the dialog open: nothing is deleted then.
        val paths = viewModel.pendingDeletePaths.also { viewModel.pendingDeletePaths = emptyList() }
        if (paths.isEmpty()) {
            return
        }
        FileJobService.delete(paths.map { Paths.get(it) }, requireContext(), true)
        clearSelectionAndReloadLater()
    }

    // shortcut: jobs run in FileJobService without a callback, so we reload after a short delay
    // and again on resume; upgrade to job completion events if large trashes feel stale.
    private fun clearSelectionAndReloadLater() {
        viewModel.isSelecting = false
        viewModel.selectedIds.clear()
        updateSelection()
        binding.recyclerView.postDelayed({ if (isAdded) viewModel.reload() }, 800)
    }

    private fun endSelection() {
        viewModel.isSelecting = false
        viewModel.selectedIds.clear()
        adapter.notifyDataSetChanged()
        updateSelection()
    }

    private fun updateSelection() {
        val count = viewModel.selectedIds.size
        val selecting = Settings.isNewDesign && isSelecting
        selectionBackCallback.isEnabled = selecting
        if (adapter.showsBoxes != selecting) {
            adapter.showsBoxes = selecting
            adapter.notifyDataSetChanged()
            if (header.isVisible) header.notifyItemChanged(0)
        }
        requireActivity().title = if (count > 0) {
            getString(R.string.trash_selected_format, count)
        } else if (selecting) {
            getString(R.string.select)
        } else {
            getString(R.string.trash_title)
        }
        requireView().findViewById<View>(R.id.restoreDeleteBar)
            .showRestoreDeleteBar(count > 0, binding.recyclerView)
        requireActivity().invalidateOptionsMenu()
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.ViewHolder>() {
        var items: List<TrashItem> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        /** New design only: the boxes are there while files are selected; the classic ones always. */
        var showsBoxes = false

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                CheckableFileItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
                    .apply { if (Settings.isNewDesign) dressRow() }
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            val context = holder.binding.root.context
            val entry = item.entry
            val mimeType = MimeType.guessFromPath(entry.name)
            holder.binding.iconImage.apply {
                dispose()
                setPadding(holder.iconPadding)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageResource(
                    if (item.isDirectory) R.drawable.directory_icon_white_24dp else mimeType.iconRes
                )
                val tile = if (item.isDirectory) MimeTypeIcon.DIRECTORY else mimeType.icon
                bindFolderIcon(
                    Paths.get(entry.file.path), item.isDirectory, holder.themeTint, tile.takeIf { Settings.isNewDesign }
                )
                // Photos and videos look alike by name; the picture itself tells them apart (#277, #296).
                if (!item.isDirectory && (mimeType.isImage || mimeType.isVideo)) {
                    val icon = if (Settings.isNewDesign) drawable else null
                    load(entry.file) {
                        // The trashed file has no extension, so the type comes from the original name.
                        if (mimeType.isVideo) fetcherFactory(TrashVideoFrameFactory)
                        // A trashed file never changes under its id: Coil's own File key would read the file's
                        // date on the main thread (StrictMode, #409).
                        memoryCacheKey("trash:${entry.root}/${entry.id}")
                        if (icon != null) placeholder(icon).error(icon) else placeholder(mimeType.iconRes).error(mimeType.iconRes)
                        transformations(RoundedCornersTransformation(context.dpToDimensionPixelSize(8f).toFloat()))
                        listener(onSuccess = { _, _ ->
                            setPadding(0)
                            scaleType = ImageView.ScaleType.CENTER_CROP
                            imageTintList = null
                        })
                    }
                }
            }
            holder.binding.nameText.text = entry.name
            val deletedAt = DateUtils.formatDateTime(
                context, entry.deletedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE
            )
            holder.binding.descriptionText.text = getString(
                R.string.trash_item_description_format, deletedAt,
                item.size.asFileSize().formatHumanReadable(context),
                // "Download/Urlaub" reads better than the full "/storage/emulated/0/…" path.
                placeName(entry.originalPath)
            )
            holder.binding.checkBox.isChecked = entry.id in viewModel.selectedIds
            if (Settings.isNewDesign) holder.binding.checkBox.isVisible = showsBoxes
            holder.binding.root.setOnClickListener {
                if (!viewModel.selectedIds.remove(entry.id)) {
                    viewModel.selectedIds += entry.id
                }
                notifyItemChanged(holder.bindingAdapterPosition)
                updateSelection()
            }
        }

        inner class ViewHolder(val binding: CheckableFileItemBinding) :
            RecyclerView.ViewHolder(binding.root) {
            val themeTint = binding.iconImage.imageTintList
            val iconPadding = binding.iconImage.paddingTop
        }
    }
}

internal fun trashRetentionDays(value: String): Int? = value.toIntOrNull()?.takeIf { it > 0 }

private object TrashVideoFrameFactory : VideoFrameFetcher.Factory<java.io.File>() {
    override fun MediaMetadataRetriever.setDataSource(data: java.io.File) = setDataSource(data.path)
}
