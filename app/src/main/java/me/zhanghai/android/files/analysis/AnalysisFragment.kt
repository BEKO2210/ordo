/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.analysis

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.storage.StorageManager
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.getSystemService
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import coil.request.ImageRequest
import coil.size.Scale
import coil.size.ViewSizeResolver
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import dev.chrisbanes.insetter.applySystemWindowInsetsToPadding
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.R
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.databinding.AnalysisFragmentBinding
import me.zhanghai.android.files.databinding.AnalysisHeaderItemBinding
import me.zhanghai.android.files.databinding.AnalysisFileItemBinding
import me.zhanghai.android.files.design.CardGroups
import me.zhanghai.android.files.design.CardPlace
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.floatingBar
import me.zhanghai.android.files.design.markDeletion
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.tileRadius
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isMedia
import me.zhanghai.android.files.file.isPdf
import me.zhanghai.android.files.filejob.DuplicateFileJob
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.DeleteOffer
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.startActivitySafe

class AnalysisFragment : Fragment(), HomeNavigationGuard {
    private sealed class Row {
        class Header(val text: String) : Row()
        class FileRow(val file: ScannedFile, val group: DuplicateGroup? = null) : Row()
        /** [whole] is what the share bar is measured against: the page's total. */
        class FolderRow(val folder: FolderSize, val whole: Long) : Row()
    }

    private val viewModel by viewModels<AnalysisViewModel>()

    private lateinit var binding: AnalysisFragmentBinding

    private val adapter = Adapter()

    private var result: AnalysisResult? = null

    private var boundResult: AnalysisResult? = null

    /** The open page, or null for the overview. */
    private var notice: Snackbar? = null
    private val duplicatesPage get() = page == AnalysisPage.Cleanup("duplicates")

    private val page: AnalysisPage?
        get() = viewModel.pages.lastOrNull()

    // Back first clears a selection, then goes down one page, so the user lands where they were.
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                viewModel.selectedPaths.isNotEmpty() -> {
                    viewModel.selectedPaths.clear()
                    adapter.notifyDataSetChanged()
                    updateSelection()
                }
                page != null -> closePage()
                // On the overview a lifted slice or a marked tile comes down before the analysis is left.
                // Nothing to clear after all (the pick went with a rebind): back leaves as usual.
                else -> if (dashboard?.clearPick() != true) {
                    isEnabled = false
                    requireActivity().onBackPressedDispatcher.onBackPressed()
                }
            }
        }
    }

    private var dashboard: AnalysisDashboard? = null

    // Waits out the scan picture's shortest time, so a scan of a split second does not flash by.
    private var reveal: kotlinx.coroutines.Job? = null

    override fun onHomeNavigation(): Boolean {
        if (viewModel.selectedPaths.isNotEmpty()) back.handleOnBackPressed()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Opened by an AI command on one cleanup list ("large", "duplicates"): that page sits on the overview, so
        // back leads to the overview. Only on first creation; afterwards the view model keeps the pages.
        val startPage = arguments?.getString(AnalysisActivity.EXTRA_PAGE)
        if (savedInstanceState == null && startPage in setOf("large", "duplicates") && viewModel.pages.isEmpty()) {
            viewModel.pages += AnalysisPage.Cleanup(startPage!!)
        }

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        AnalysisFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        activity.setTitle(R.string.analysis_title)
        // Wide screens use their width: rows side by side, so name and size are not a screen apart.
        val metrics = resources.displayMetrics
        val columns = (metrics.widthPixels / metrics.density / ROW_MIN_WIDTH_DP).toInt().coerceIn(1, 3)
        binding.recyclerView.layoutManager = GridLayoutManager(activity, columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                // The heading of a group of duplicates runs across all columns.
                override fun getSpanSize(position: Int) = if (adapter.rows[position] is Row.Header) columns else 1
            }
        }
        binding.recyclerView.adapter = adapter
        if (Settings.isNewDesign) dressList(columns)
        binding.scanView.setKindColors(StorageInsights.KINDS.map {
            AnalysisDashboard.kindColorOf(activity, it)
        }.toIntArray())
        dashboard = dashboard()
        activity.onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        if (Settings.isNewDesign) dressActionBar() else binding.actionBar.applySystemWindowInsetsToPadding(bottom = true)
        binding.deleteButton.setOnClickListener { confirmDelete() }
        viewModel.state.observe(viewLifecycleOwner) { onStateChanged(it) }
        viewModel.duplicateBusy.observe(viewLifecycleOwner) { busy ->
            binding.deleteButton.isEnabled = !busy
            adapter.notifyDataSetChanged()
            updateSelection()
        }
        viewModel.duplicateResult.observe(viewLifecycleOwner) { job ->
            if (job != null) showDuplicateResult(job)
        }
        viewModel.undoFailed.observe(viewLifecycleOwner) {
            if (it) {
                Snackbar.make(binding.root, R.string.duplicate_undo_failed, Snackbar.LENGTH_LONG).show()
                viewModel.undoFailed.value = false
            }
        }
    }

    private fun dressList(columns: Int) {
        val context = requireContext()
        binding.recyclerView.addItemDecoration(CardGroups(context, columns) { position ->
            when {
                adapter.rows[position] is Row.Header -> CardPlace.NONE
                position == 0 || adapter.rows[position - 1] is Row.Header -> CardPlace.FIRST
                else -> CardPlace.NEXT
            }
        })
    }

    /** What was chosen and what to do with it, as one floating bar above the system's buttons. */
    private fun dressActionBar() {
        val context = requireContext()
        val margin = context.dpToDimensionPixelSize(13)
        binding.actionBar.background = floatingBar(context)
        binding.actionBar.setPaddingRelative(
            context.dpToDimensionPixelSize(21), context.dpToDimensionPixelSize(5), margin, context.dpToDimensionPixelSize(5)
        )
        binding.actionBar.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(margin, 0, margin, margin) }
        ViewCompat.setOnApplyWindowInsetsListener(binding.actionBar) { bar, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            bar.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = margin + bottom }
            insets
        }
        binding.deleteButton.backgroundTintList = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorErrorContainer))
        val onError = context.getColorByAttr(com.google.android.material.R.attr.colorOnErrorContainer)
        binding.deleteButton.setTextColor(onError)
        binding.deleteButton.iconTint = ColorStateList.valueOf(onError)
    }

    private fun onStateChanged(state: AnalysisState) {
        when (state) {
            is AnalysisState.Scanning -> {
                reveal?.cancel()
                val fresh = state.progress.files == 0 && state.progress.compared < 0
                if (result != null || !binding.scanView.isVisible || fresh) {
                    // A new scan (another storage, or again) starts at the top of its overview.
                    binding.overview.overviewScroll.scrollTo(0, 0)
                    binding.scanView.reset()
                    binding.scanView.isVisible = true
                }
                result = null
                binding.scanView.update(state.progress)
                updateRows()
            }
            is AnalysisState.Failed -> {
                reveal?.cancel()
                result = null
                binding.scanView.isVisible = false
                updateRows()
                android.widget.Toast.makeText(requireContext(), R.string.analysis_scan_failed, android.widget.Toast.LENGTH_LONG).show()
            }
            is AnalysisState.Done -> {
                // Straight to the result when the scan was not on screen (after a rotation) or motion is off.
                val wait = if (binding.scanView.isVisible && page == null) binding.scanView.remaining else -1
                if (wait <= 0) return showResult(state.result, fromScan = wait == 0L && Motion.any)
                reveal?.cancel()
                reveal = viewLifecycleOwner.lifecycleScope.launch {
                    kotlinx.coroutines.delay(wait)
                    showResult(state.result, fromScan = true)
                }
            }
        }
    }

    private fun showResult(result: AnalysisResult, fromScan: Boolean) {
        this.result = result
        val insights = result.insights
        if (!fromScan || insights == null || insights.own <= 0) {
            binding.scanView.isVisible = false
            return updateRows()
        }
        // The scan's ring becomes the ring of "your files": it flies to where that one is and stays as it.
        val ring = binding.overview.filesChart
        updateRows(fromScan = true)
        binding.overview.root.doOnPreDraw {
            val place = android.graphics.Rect()
            ring.getDrawingRect(place)
            binding.overview.overviewScroll.offsetDescendantRectToMyCoords(ring, place)
            val (sweeps, colors) = dashboard!!.ringSlots()
            val land = {
                ring.land()
                binding.scanView.isVisible = false
            }
            // Off screen (a small window) there is nowhere to fly to: the picture just makes room.
            if (place.top < 0 || place.bottom > binding.scanView.height || !ring.isShown) land()
            else binding.scanView.finishInto(place.left + ring.ringCenterX, place.top + ring.ringCenterY,
                ring.ringRadius, ring.ringStroke, sweeps, colors, land)
        }
    }

    private fun dashboard() = AnalysisDashboard(
        binding.overview,
        viewModel.chart,
        onChartChanged = { updateSelection() },
        onOpen = ::openPage,
        onShow = { target ->
            val activity = if (target == "trash") me.zhanghai.android.files.trash.TrashActivity::class.java
            else me.zhanghai.android.files.apps.AppsActivity::class.java
            startActivity(android.content.Intent(requireContext(), activity))
        },
        onPreview = { suggestion ->
            val textRes = if (suggestion.id == "old_downloads") R.string.analysis_suggestion_old_downloads_command
            else R.string.analysis_suggestion_download_apks_command
            val plan = me.zhanghai.android.files.ai.CommandPlan(
                "delete", "${boundResult?.root ?: viewModel.root.path}/${suggestion.folder}",
                extensions = suggestion.extensions,
                olderThan = suggestion.olderThanDays
            )
            me.zhanghai.android.files.ai.CommandSheetFragment.withPlan(getString(textRes), plan)
                .show(childFragmentManager, me.zhanghai.android.files.ai.CommandSheetFragment.TAG)
        }
    )

    private fun openPage(page: AnalysisPage) {
        if (this.page != null) viewModel.scrollStates += binding.recyclerView.layoutManager!!.onSaveInstanceState()
        viewModel.selectedPaths.clear()
        viewModel.pages += page
        updateRows()
        binding.recyclerView.scrollToPosition(0)
    }

    private fun closePage() {
        viewModel.pages.removeLastOrNull() ?: return
        viewModel.selectedPaths.clear()
        updateRows()
        if (page != null) {
            binding.recyclerView.layoutManager!!.onRestoreInstanceState(viewModel.scrollStates.removeLastOrNull())
        }
    }

    private fun updateRows(fromScan: Boolean = false) {
        val result = result
        val page = page
        binding.overview.root.isVisible = page == null && result != null
        binding.recyclerView.isVisible = page != null
        if (page == null && result != null && result !== boundResult && result.insights != null) {
            boundResult = result
            dashboard!!.bind(result.insights, result.folders, result.root, fromScan)
        }
        adapter.rows = if (result == null || page == null) emptyList() else rows(result, page)
        if (result != null && viewModel.selectedPaths.isNotEmpty()) {
            viewModel.pruneSelectionTo(visibleSelectionPaths())
            if (duplicatesPage) result.duplicates.forEach { group ->
                if (group.files.all { it.path in viewModel.selectedPaths }) {
                    viewModel.selectedPaths.remove(group.files.first().path)
                }
            }
        }
        updateTitle(result, page)
        binding.emptyText.isVisible = result != null && page != null && adapter.rows.isEmpty()
        updateSelection()
    }

    private fun rows(result: AnalysisResult, page: AnalysisPage): List<Row> {
        val context = requireContext()
        return when (page) {
            is AnalysisPage.Kind -> files(result, page).map { Row.FileRow(it) }
            is AnalysisPage.Folder -> {
                val (folders, files) = StorageAnalysis.children(page.path, result.files)
                val whole = folders.sumOf { it.size } + files.sumOf { it.size }
                (folders.map { Row.FolderRow(it, whole) to it.size } + files.map { Row.FileRow(it) to it.size })
                    .sortedByDescending { it.second }.map { it.first }
            }
            is AnalysisPage.Cleanup -> when (page.type) {
                "folders" -> result.folders.map { Row.FolderRow(it, result.insights?.own ?: result.folders.sumOf { f -> f.size }) }
                "duplicates" -> buildList {
                    if (result.duplicates.isEmpty()) return@buildList
                    add(Row.Header(getString(R.string.duplicate_rule) + "\n" + getString(R.string.duplicate_order)))
                    for (group in result.duplicates) {
                        val header = if (group.files.size == 1) getString(R.string.duplicate_only)
                        else context.getQuantityString(
                            R.plurals.analysis_duplicate_header_format, group.files.size,
                            group.files.size, group.wastedSize.asFileSize().formatHumanReadable(context)
                        )
                        add(Row.Header(header))
                        group.files.forEach { add(Row.FileRow(it, group)) }
                    }
                }
                else -> files(result, page).map { Row.FileRow(it) }
            }
        }
    }

    /** The files a file page lists; its title counts the same ones, so the numbers match the overview. */
    private fun files(result: AnalysisResult, page: AnalysisPage): List<ScannedFile> = when (page) {
        is AnalysisPage.Kind -> result.files.filter { StorageInsights.kindOf(it.path) == page.kind }
            .sortedByDescending { it.size }
        is AnalysisPage.Folder -> StorageAnalysis.children(page.path, result.files).second
        is AnalysisPage.Cleanup -> when (page.type) {
            "large" -> result.large
            "old" -> result.old
            "apks" -> result.apks
            "thumbnails" -> StorageAnalysis.thumbnailFiles(result.root, result.files)
            StorageInsights.SYSTEM_TRASH -> StorageAnalysis.systemTrashFiles(result.root, result.files)
            StorageInsights.EMPTY_FOLDERS -> result.emptyFolders
            "duplicates" -> StorageAnalysis.allButNewest(result.duplicates)
            else -> emptyList()
        }
    }

    private fun updateTitle(result: AnalysisResult?, page: AnalysisPage?) {
        val context = requireContext()
        val bar = (requireActivity() as AppCompatActivity).supportActionBar!!
        bar.title = when (page) {
            null -> getString(R.string.analysis_title)
            is AnalysisPage.Kind -> AnalysisDashboard.kindLabel(context, page.kind)
            // The storage itself, from the map's tile of loose files: all of it, by folder.
            is AnalysisPage.Folder -> if (page.path == result?.root) getString(R.string.analysis_treemap_title)
            else AnalysisDashboard.folderLabel(context, page.path.substringAfterLast('/'))
            is AnalysisPage.Cleanup -> getString(AnalysisDashboard.cleanupLabel(page.type))
        }
        // A type's page wears the type's icon and colour, the same as its slice and its row on the overview.
        binding.toolbar.logo = (page as? AnalysisPage.Kind)?.let { AnalysisDashboard.kindBadge(context, it.kind) }
        bar.subtitle = when {
            result == null || page == null -> null
            duplicatesPage && result.duplicates.none { it.files.size > 1 } -> null
            // A top folder: its size and what is in it ("195 MB · 1 folder"); deeper: where it is ("DCIM › Camera · 195 MB").
            page is AnalysisPage.Folder -> {
                val path = page.path.removePrefix(result.root).trim('/')
                val (folders, files) = StorageAnalysis.children(page.path, result.files)
                val size = (folders.sumOf { it.size } + files.sumOf { it.size }).asFileSize().formatHumanReadable(context)
                if ('/' in path) "${path.replace("/", " › ")} · $size"
                else listOfNotNull(
                    size,
                    folders.size.takeIf { it > 0 }?.let { context.getQuantityString(R.plurals.analysis_folder_count, it, it) },
                    files.size.takeIf { it > 0 }?.let { context.getQuantityString(R.plurals.analysis_file_count, it, it) }
                ).joinToString(" · ")
            }
            page is AnalysisPage.Cleanup && page.type == "folders" ->
                context.getQuantityString(R.plurals.analysis_folder_count, result.folders.size, result.folders.size)
            page == AnalysisPage.Cleanup(StorageInsights.EMPTY_FOLDERS) -> context.getQuantityString(
                R.plurals.analysis_folder_count, result.emptyFolders.size, result.emptyFolders.size)
            else -> files(result, page).let {
                context.getQuantityString(R.plurals.analysis_suggestion_detail, it.size, it.size,
                    it.sumOf { f -> f.size }.asFileSize().formatHumanReadable(context))
            }
        }
    }

    private fun visibleSelectionPaths(): Set<String> =
        adapter.rows.filterIsInstance<Row.FileRow>().map { it.file.path }.toSet()

    private fun selectedFiles(): List<ScannedFile> {
        if (viewModel.selectedPaths.isEmpty()) return emptyList()
        return adapter.rows.mapNotNull { row ->
            (row as? Row.FileRow)?.file?.takeIf { it.path in viewModel.selectedPaths }
        }
    }

    private fun updateSelection() {
        val files = selectedFiles()
        back.isEnabled = page != null || files.isNotEmpty() || (result != null && viewModel.chart.isSet)
        binding.actionBar.isVisible = files.isNotEmpty()
        binding.selectionText.text = getString(
            R.string.analysis_selection_format, files.size,
            files.sumOf { it.size }.asFileSize().formatHumanReadable(requireContext())
        )
        requireActivity().invalidateOptionsMenu()
    }

    @Deprecated("Deprecated in Java")
    override fun onStart() {
        super.onStart()
        viewModel.dropMissingInOpened()
    }

    override fun onStop() {
        // Coming back from another task is a fresh visit. A rotation keeps the visible selection.
        if (duplicatesPage && !requireActivity().isChangingConfigurations && viewModel.selectedPaths.isNotEmpty()) {
            viewModel.selectedPaths.clear()
            adapter.notifyDataSetChanged()
            updateSelection()
        }
        super.onStop()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.analysis, menu)
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        val page = if (result != null) page else null
        val duplicates = page == AnalysisPage.Cleanup("duplicates")
        menu.findItem(R.id.action_select_all_but_newest).isVisible =
            duplicates && result?.duplicates?.any { it.files.size > 1 } == true
        menu.findItem(R.id.action_select_all).isVisible =
            page != null && !duplicates && page != AnalysisPage.Cleanup("folders")
        menu.findItem(R.id.action_open_folder).isVisible = page is AnalysisPage.Folder
        val oneFile = selectedFiles().singleOrNull()?.takeUnless { page == AnalysisPage.Cleanup(StorageInsights.EMPTY_FOLDERS) }
        menu.findItem(R.id.action_show_in_folder).isVisible = oneFile != null
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                if (page != null) closePage() else requireActivity().finish()
                true
            }
            R.id.action_open_folder -> {
                (page as? AnalysisPage.Folder)?.let {
                    viewModel.openedFolder = it.path
                    startActivity(FileListActivity.createViewIntent(Paths.get(it.path)))
                }
                true
            }
            R.id.action_show_in_folder -> {
                selectedFiles().singleOrNull()?.let {
                    startActivitySafe(FileListActivity.createShowInFolderIntent(Paths.get(it.path)))
                }
                true
            }
            R.id.action_select_all_but_newest -> {
                if (duplicatesPage) selectExtras()
                adapter.notifyDataSetChanged()
                updateSelection()
                true
            }
            R.id.action_select_all -> {
                if (duplicatesPage) selectExtras() else viewModel.replaceSelection(visibleSelectionPaths())
                adapter.notifyDataSetChanged()
                updateSelection()
                true
            }
            R.id.action_storage -> {
                chooseStorage()
                true
            }
            R.id.action_rescan -> {
                viewModel.scan(viewModel.root)
                true
            }
            else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
        }

    private fun chooseStorage() {
        val context = requireContext()
        val volumes = context.getSystemService<StorageManager>()!!.storageVolumesCompat
            .mapNotNull { volume -> volume.directoryCompat?.let { volume.getDescriptionCompat(context) to it } }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.analysis_choose_storage)
            .setItems(volumes.map { it.first }.toTypedArray()) { _, which ->
                viewModel.scan(volumes[which].second)
            }
            .show()
    }

    private fun selectExtras() {
        viewModel.replaceSelection(StorageAnalysis.allButNewest(result?.duplicates.orEmpty()).map { it.path })
    }

    private fun confirmDuplicates(scan: AnalysisResult) {
        val selected = selectedFiles().map { it.path }.toSet()
        if (selected.isEmpty() || viewModel.duplicateBusy.value == true) return
        val selection = DuplicateSelection(scan.root, scan.duplicates, selected)
        val context = requireContext()
        val permanent = selected.filterTo(mutableSetOf()) { !Trash.isEnabled || !Trash.canTrash(Paths.get(it)) }
        val trash = selection.outgoing.filterNot { it.path in permanent }
        val question = listOfNotNull(
            if (trash.isNotEmpty()) context.getQuantityString(
                R.plurals.analysis_trash_message_format, trash.size, trash.size,
                trash.sumOf { it.size }.asFileSize().formatHumanReadable(context)
            ) else null,
            if (permanent.isNotEmpty()) getString(R.string.duplicate_permanent, permanent.size) else null
        ).joinToString("\n")
        val marked = if (trash.isEmpty()) emptySet() else permanent
        MaterialAlertDialogBuilder(context)
            .setMessage(question + "\n\n" + DuplicateText.question(context, selection, marked))
            .setPositiveButton(if (permanent.isEmpty()) R.string.trash_move_action else R.string.analysis_delete) { _, _ ->
                if (isAdded && duplicatesPage && result === scan && viewModel.selectedPaths == selected) {
                    viewModel.deleteCopies(DuplicateFileJob(selection, permanent), context)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show().apply { if (permanent.isNotEmpty()) markDeletion() }
    }

    private fun showDuplicateResult(job: DuplicateFileJob) {
        val context = requireContext()
        val message = DuplicateText.result(context, job.selection, job.removed, job.failures)
        notice = Snackbar.make(binding.root, message, 8000).setTextMaxLines(8).apply {
            if (job.removed.isNotEmpty()) setAction(R.string.trash_undo_action) { viewModel.undoCopies(job, context) }
            addCallback(object : Snackbar.Callback() {
                override fun onDismissed(bar: Snackbar?, event: Int) {
                    if (notice !== bar) return
                    notice = null
                    if (viewModel.duplicateResult.value === job) viewModel.duplicateResult.value = null
                }
            })
            show()
        }
    }

    override fun onDestroyView() {
        val bar = notice
        notice = null
        bar?.dismiss()
        super.onDestroyView()
    }

    private fun confirmDelete() {
        if (duplicatesPage) {
            result?.let(::confirmDuplicates)
            return
        }
        val emptyFolders = result?.emptyFolders.orEmpty()
        val origin = page
        val scan = result
        val selected = selectedFiles()
        // The emptiness check lists folders, possibly on slow removable storage: off the main thread.
        viewLifecycleOwner.lifecycleScope.launch {
            // A folder found empty at scan time may have filled since; never delete what is now inside.
            val (files, filled) = withContext(Dispatchers.IO) {
                selected.partition { it !in emptyFolders || StorageAnalysis.isStillEmpty(it.path) }
            }
            if (page == origin && result === scan && selected == selectedFiles()) {
                showDeleteDialog(files, filled, emptyFolders)
            }
        }
    }

    private fun showDeleteDialog(files: List<ScannedFile>, filled: List<ScannedFile>, emptyFolders: List<ScannedFile>) {
        if (filled.isNotEmpty()) {
            viewModel.removeDeleted(filled.map { it.path }.toSet())
        }
        if (files.isEmpty()) {
            return
        }
        val context = requireContext()
        val size = files.sumOf { it.size }.asFileSize().formatHumanReadable(context)
        val emptyPaths = files.filter { it in emptyFolders }.map { it.path }.toSet()
        val filePaths = files.map { it.path }.filter { it !in emptyPaths }
        val paths = filePaths.map { Paths.get(it) }
        // Empty folders alone are removed outright (nothing to restore). Beside files that go to the trash they go
        // there too: the question says "Move to trash", so nothing in the selection may be deleted for good.
        val toTrash = paths.isNotEmpty() &&
            Trash.deleteOffer(paths + emptyPaths.map { Paths.get(it) }) != DeleteOffer.PERMANENT
        // Empty folders have no size to tell; the message names them as folders.
        val folders = files.all { it in emptyFolders }
        MaterialAlertDialogBuilder(context)
            .setMessage(
                context.getQuantityString(
                    when {
                        folders && toTrash -> R.plurals.analysis_trash_folders_message_format
                        folders -> R.plurals.analysis_delete_folders_message_format
                        toTrash -> R.plurals.analysis_trash_message_format
                        else -> R.plurals.analysis_delete_message_format
                    }, files.size, files.size, size
                )
            )
            .setPositiveButton(
                if (toTrash) R.string.trash_move_action else R.string.trash_delete_permanently_action
            ) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    // Checked again right before the move: a folder filled meanwhile must not take new files along.
                    // The folders go first, so the window between check and move stays short.
                    val deletedEmpty = withContext(Dispatchers.IO) {
                        if (toTrash) emptyPaths.filterTo(mutableSetOf(), StorageAnalysis::isStillEmpty)
                        else emptyPaths.filterTo(mutableSetOf(), StorageAnalysis::deleteIfStillEmpty)
                    }
                    val jobPaths = if (toTrash) deletedEmpty.map { Paths.get(it) } + paths else paths
                    if (jobPaths.isNotEmpty()) FileJobService.delete(jobPaths, context)
                    viewModel.removeDeleted(deletedEmpty + filePaths)
                    // The lists follow once the view model has updated them; the selection bar goes at once.
                    updateSelection()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .apply { if (!toTrash) markDeletion() }
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Row> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getItemCount(): Int = rows.size

        override fun getItemViewType(position: Int): Int =
            if (rows[position] is Row.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == 0) {
                HeaderHolder(AnalysisHeaderItemBinding.inflate(inflater, parent, false).apply {
                    if (!Settings.isNewDesign) return@apply
                    val margin = pageMargin(root.context)
                    root.setPadding(margin, root.context.dpToDimensionPixelSize(21), margin, root.context.dpToDimensionPixelSize(8))
                    TextViewCompat.setTextAppearance(
                        root, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge
                    )
                    root.setTextColor(root.context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
                })
            } else {
                FileHolder(AnalysisFileItemBinding.inflate(inflater, parent, false).apply {
                    // The rounded tile clips the thumbnail.
                    iconImage.clipToOutline = true
                    if (Settings.isNewDesign) dressRow()
                })
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is FileHolder) holder.bindRow(rows[position])
            when (val row = rows[position]) {
                is Row.Header -> (holder as HeaderHolder).binding.headerText.text = row.text
                is Row.FileRow -> bindFile(holder as FileHolder, row)
                is Row.FolderRow -> bindFolder(holder as FileHolder, row.folder, row.whole)
            }
        }

        private fun bindFile(holder: FileHolder, row: Row.FileRow) {
            val file = row.file
            val only = row.group?.files?.size == 1
            val binding = holder.binding
            val context = binding.root.context
            val mimeType = MimeType.guessFromPath(file.path)
            // The empty folders page lists folders: a folder icon, and a tap opens it in the file list.
            val isFolder = page == AnalysisPage.Cleanup(StorageInsights.EMPTY_FOLDERS)
            if (isFolder) binding.iconImage.showFolderIcon(file.path) else binding.iconImage.showThumbnail(file, mimeType)
            binding.nameText.text = file.name
            binding.sizeText.text = file.size.asFileSize().formatHumanReadable(context)
            val modified = DateUtils.formatDateTime(context, file.lastModified, DateUtils.FORMAT_SHOW_DATE)
            // On a folder page every file is in that folder; elsewhere it says where, short: "DCIM › Camera".
            val folder = result?.root?.let {
                if (row.group != null) DuplicateText.place(context, it, file.path)
                else file.path.substringBeforeLast('/').removePrefix(it).trim('/')
            }
            binding.descriptionText.text = if (page is AnalysisPage.Folder || folder.isNullOrEmpty()) modified
            else "$modified · ${folder.replace("/", " › ")}"
            binding.shareBar.isVisible = false
            binding.keptText.isVisible = only
            binding.chevronImage.isVisible = only
            val selecting = !only && viewModel.selectedPaths.isNotEmpty()
            binding.checkBox.isVisible = selecting
            binding.checkBox.isChecked = file.path in viewModel.selectedPaths
            // Like the file list: a tap opens the file, a long press starts choosing files to delete.
            binding.root.setOnClickListener {
                if (rows.getOrNull(holder.bindingAdapterPosition) !== row) return@setOnClickListener
                if (only) {
                    viewModel.openedFolder = file.path.substringBeforeLast('/')
                    startActivitySafe(FileListActivity.createShowInFolderIntent(Paths.get(file.path)))
                } else if (viewModel.selectedPaths.isNotEmpty()) {
                    toggle(row, holder)
                } else {
                    viewModel.openedFolder = if (isFolder) file.path else file.path.substringBeforeLast('/')
                    startActivitySafe(if (isFolder) FileListActivity.createViewIntent(Paths.get(file.path))
                    else OpenFileActivity.createOwnIntent(Paths.get(file.path), mimeType))
                }
            }
            binding.root.setOnLongClickListener {
                if (!only) toggle(row, holder)
                !only
            }
        }

        private fun toggle(row: Row.FileRow, holder: FileHolder) {
            if (rows.getOrNull(holder.bindingAdapterPosition) !== row || viewModel.duplicateBusy.value == true) return
            val file = row.file
            val wasSelecting = viewModel.selectedPaths.isNotEmpty()
            if (!viewModel.selectedPaths.remove(file.path)) {
                if (row.group?.files?.all { it === file || it.path in viewModel.selectedPaths } == true) {
                    android.widget.Toast.makeText(requireContext(), R.string.duplicate_rule, android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                viewModel.selectedPaths += file.path
            }
            // Entering or leaving selection shows or hides every checkbox.
            if (wasSelecting != viewModel.selectedPaths.isNotEmpty()) notifyDataSetChanged()
            else notifyItemChanged(holder.bindingAdapterPosition)
            updateSelection()
        }

        private fun bindFolder(holder: FileHolder, folder: FolderSize, whole: Long) {
            val binding = holder.binding
            val context = binding.root.context
            binding.iconImage.showFolderIcon(folder.path)
            val name = folder.path.substringAfterLast('/')
            binding.nameText.text = AnalysisDashboard.folderLabel(context, name)
            binding.sizeText.text = folder.size.asFileSize().formatHumanReadable(context)
            // Its share of what the page shows: all your files, or the folder it is in.
            val share = StorageInsights.share(folder.size, whole)
            val parent = (page as? AnalysisPage.Folder)?.path?.substringAfterLast('/')
            binding.descriptionText.text = if (parent != null) getString(R.string.analysis_share_of_folder, share, parent)
            else getString(R.string.analysis_share_of_files, share)
            binding.checkBox.isVisible = false
            binding.keptText.isVisible = false
            binding.chevronImage.isVisible = true
            binding.shareBar.isVisible = true
            binding.shareBar.setParts(listOf(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary) to folder.size), whole)
            // Into the folder, inside the analysis; the toolbar opens it in the file list.
            binding.root.setOnClickListener { openPage(AnalysisPage.Folder(folder.path)) }
            binding.root.setOnLongClickListener(null)
            binding.root.isLongClickable = false
        }
    }

    /** The row on the measures of a page; its size takes what it needs and leaves the rest to the name. */
    private fun AnalysisFileItemBinding.dressRow() {
        val context = root.context
        root.updatePadding(left = context.dpToDimensionPixelSize(16), right = context.dpToDimensionPixelSize(16))
        iconImage.updateLayoutParams {
            width = context.dpToDimensionPixelSize(48)
            height = context.dpToDimensionPixelSize(48)
        }
        iconImage.background = null
        iconImage.clipToRoundRect(tileRadius(context.dpToDimension(48)))
        nameText.updateLayoutParams<LinearLayout.LayoutParams> { weight = 1f }
        sizeText.updateLayoutParams<LinearLayout.LayoutParams> { width = LinearLayout.LayoutParams.WRAP_CONTENT; weight = 0f }
        (nameText.parent as LinearLayout).weightSum = 0f
        TextViewCompat.setTextAppearance(nameText, R.style.TextAppearance_Ordo_Page_Row)
        TextViewCompat.setTextAppearance(sizeText, R.style.TextAppearance_Ordo_Page_Info)
        TextViewCompat.setTextAppearance(descriptionText, R.style.TextAppearance_Ordo_Page_Info)
        nameText.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
        sizeText.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
        descriptionText.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        sizeText.fontFeatureSettings = "tnum"
    }

    private fun ImageView.showFolderIcon(path: String) {
        dispose()
        if (Settings.isNewDesign) {
            scaleType = ImageView.ScaleType.FIT_CENTER
            bindFolderIcon(Paths.get(path), tile = MimeTypeIcon.DIRECTORY)
            return
        }
        scaleType = ImageView.ScaleType.CENTER
        setImageResource(R.drawable.directory_icon_white_24dp)
        bindFolderIcon(Paths.get(path), themeTint = android.content.res.ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)))
    }

    // The real picture for photos, videos, music covers, APKs and PDFs, as in the file list; the type icon otherwise.
    private fun ImageView.showThumbnail(file: ScannedFile, mimeType: MimeType) {
        val isNewDesign = Settings.isNewDesign
        scaleType = if (isNewDesign) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER
        bindFolderIcon(null, false, tile = mimeType.icon.takeIf { isNewDesign })
        val tile = if (isNewDesign) drawable else null
        if (mimeType.isImage || mimeType.isMedia || mimeType.isApk || mimeType.isPdf) {
            load(Paths.get(file.path) to ScannedAttributes(file)) {
                tileSize(this@showThumbnail)
                if (tile != null) placeholder(tile).error(tile) else placeholder(mimeType.iconRes).error(mimeType.iconRes)
                listener(onSuccess = { _, _ -> scaleType = ImageView.ScaleType.CENTER_CROP })
            }
        } else {
            dispose()
            if (tile == null) setImageResource(mimeType.iconRes)
        }
    }

    /** What the thumbnail loader needs about a file, from the scan instead of a second read per row. */
    private class ScannedAttributes(private val file: ScannedFile) : BasicFileAttributes {
        override fun lastModifiedTime(): FileTime = FileTime.fromMillis(file.lastModified)
        override fun lastAccessTime(): FileTime = lastModifiedTime()
        override fun creationTime(): FileTime = lastModifiedTime()
        override fun isRegularFile() = true
        override fun isDirectory() = false
        override fun isSymbolicLink() = false
        override fun isOther() = false
        override fun size() = file.size
        override fun fileKey(): Any? = null
    }

    private companion object {
        /** A row needs about this much to show name, date, folder and size without a gap in the middle. */
        const val ROW_MIN_WIDTH_DP = 440
    }

    private class HeaderHolder(val binding: AnalysisHeaderItemBinding) :
        RecyclerView.ViewHolder(binding.root)

    private class FileHolder(val binding: AnalysisFileItemBinding) : RecyclerView.ViewHolder(binding.root) {
        private var bound: Row? = null

        fun bindRow(row: Row) {
            // A press that began on another file must not click or long-press its replacement.
            if (bound != null && bound !== row) {
                itemView.cancelPendingInputEvents()
                val cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                itemView.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            bound = row
        }
    }
}

/**
 * Coil decodes at the picture's own size when the view's scale type is CENTER, as it is here for the type icon. A
 * 48 MP photo then is a 192 MB bitmap, more than a view may draw (Play Vitals: "trying to draw too large bitmap").
 * A row needs no more than its tile.
 */
internal fun ImageRequest.Builder.tileSize(view: ImageView) {
    size(ViewSizeResolver(view))
    scale(Scale.FILL)
}
