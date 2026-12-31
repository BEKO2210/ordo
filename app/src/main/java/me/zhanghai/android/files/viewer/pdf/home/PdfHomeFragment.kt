/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf.home

import android.app.Dialog
import android.content.DialogInterface
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.databinding.TextHomeFragmentBinding
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.BatchRenameDialogFragment
import me.zhanghai.android.files.filelist.bindRenameUndo
import me.zhanghai.android.files.filelist.ConfirmDeleteFilesDialogFragment
import me.zhanghai.android.files.filelist.FileItemSet
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.RenameFileDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.fileproperties.FilePropertiesDialogFragment
import me.zhanghai.android.files.gallery.GalleryStorageAccess
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.home.goHome
import android.widget.LinearLayout
import android.widget.ImageView
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.roundLauncherIcon
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.viewer.pdf.PdfChoice
import me.zhanghai.android.files.viewer.pdf.PdfExample
import me.zhanghai.android.files.viewer.pdf.pdfChoice
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.trash.TrashUndo
import me.zhanghai.android.files.trash.UNDO_DURATION_MILLIS
import me.zhanghai.android.files.trash.bind
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.showOnce
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.document.bindDocumentSearch
import me.zhanghai.android.files.viewer.document.setUpDocuments
import me.zhanghai.android.files.viewer.document.showDocumentSort
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.shareFiles
import me.zhanghai.android.files.viewer.pdf.PdfFile
import me.zhanghai.android.files.viewer.pdf.PdfPreviews
import me.zhanghai.android.files.viewer.pdf.PdfShelf
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.pdf.isPublicPdfFile
import me.zhanghai.android.files.viewer.text.TextPalette

/** Keep selections and pending picker requests over rotation, never in the launch intent. */
internal class PdfHomeState : ViewModel() {
    var filter = PdfFilter.ALL
    var folder: String? = null
    var query = ""
    var sort = FileSortOptions(FileSortOptions.By.LAST_MODIFIED, FileSortOptions.Order.DESCENDING, false)
    var selecting = false
    val selected = linkedSetOf<String>()
    var transfer: Pair<Boolean, List<Path>>? = null
    var vaultMove = emptyList<Path>()
    var namesInFolder = emptyList<String>()
    val trashUndo = TrashUndo { PdfShelf.changed() }
}

class PdfHomeFragment : Fragment(), HomeNavigationGuard, ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener, ConfirmDeleteFilesDialogFragment.Listener,
    RenameFileDialogFragment.Listener, BatchRenameDialogFragment.Listener {
    private val state by viewModels<PdfHomeState>()
    private val shelf by lazy { PdfShelf(application) }
    private val access = GalleryStorageAccess(this) { load() }
    private lateinit var binding: TextHomeFragmentBinding
    private lateinit var adapter: PdfHomeAdapter
    private lateinit var bar: View
    private var bottomInset = 0
    private var files = emptyList<PdfFile>()
    private var loadJob: Job? = null
    private var showJob: Job? = null
    private var search: MenuItem? = null
    private val target = registerForActivityResult(FileListActivity.OpenDirectoryContract()) { folder ->
        val (copy, paths) = state.transfer ?: return@registerForActivityResult
        state.transfer = null
        if (folder != null) checked(paths) {
            if (copy) FileJobService.copy(paths, folder, requireContext())
            else FileJobService.move(paths, folder, requireContext())
        }
    }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                state.selecting || state.selected.isNotEmpty() -> clearSelection()
                search?.isActionViewExpanded == true -> search?.collapseActionView()
                else -> openFolder(null)
            }
        }
    }

    override fun onHomeNavigation(): Boolean {
        clearSelection()
        search?.collapseActionView()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        TextHomeFragmentBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val activity = requireActivity() as AppCompatActivity
        activity.onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        val palette = TextPalette(activity, activity.getColorByAttr(android.R.attr.colorBackground))
        adapter = PdfHomeAdapter(palette, viewLifecycleOwner.lifecycleScope, state.selected, ::open, ::toggle, ::openFolder,
            onSort = { anchor -> showDocumentSort(anchor, state.sort, includeType = false) { state.sort = it; show() } }
        )
        binding.newButton.isVisible = false
        binding.accessButton.setOnClickListener { access.request() }
        binding.setUpDocuments(activity, BuiltInApp.PDF, palette, adapter, adapter::isRow, PdfFilter.entries.map { it to it.label }, state.filter) {
            state.filter = it
            openFolder(null)
        }
        binding.recyclerView.addItemDecoration(adapter.spacing())
        setUpSelectionBar()
        bindFileSharing()
        state.trashUndo.bind(viewLifecycleOwner, binding.root)
        bindRenameUndo(binding.root) { load() }
        HiddenFromView.changes.observe(viewLifecycleOwner) { load() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                PdfShelf.changes.collect { load() }
            }
        }
    }

    // Also refresh after a copy, a scan or an edit by another app while this window is visible.
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { if (view != null && isResumed) load() }
    private val mediaChanges = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(refresh)
            handler.postDelayed(refresh, 300)
        }
    }

    override fun onStart() {
        super.onStart()
        if (access.hasAccess()) {
            requireContext().contentResolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, mediaChanges)
        }
    }

    override fun onStop() {
        requireContext().contentResolver.unregisterContentObserver(mediaChanges)
        handler.removeCallbacks(refresh)
        super.onStop()
        resetRows()
    }

    private fun resetRows() {
        loadJob?.cancel()
        showJob?.cancel()
        files = emptyList()
        adapter.rows = emptyList()
        binding.recyclerView.recycledViewPool.clear()
    }

    private fun load() {
        resetRows()
        val allowed = access.hasAccess()
        binding.progress.isVisible = allowed
        binding.emptyGroup.isVisible = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            if (allowed) files = withContext(Dispatchers.IO) { shelf.files() }
            if (state.selected.isNotEmpty()) state.selected.retainAll(files.mapTo(hashSetOf()) { it.path })
            if (state.folder != null && files.none { it.folder == state.folder }) state.folder = null
            show()
        }
    }

    private fun show(fromTop: Boolean = false) {
        showJob?.cancel()
        val docs = files
        val filter = state.filter
        val folder = state.folder
        val query = state.query
        val sort = state.sort
        showJob = viewLifecycleOwner.lifecycleScope.launch {
            val rows = withContext(Dispatchers.Default) { pdfRows(docs, filter, folder, query, sort) }
            val allowed = access.hasAccess()
            binding.progress.isVisible = false
            binding.kinds.isVisible = allowed && query.isBlank()
            binding.emptyGroup.isVisible = rows.isEmpty()
            val empty = allowed && docs.isEmpty() && query.isBlank()
            binding.emptyIcon.isVisible = empty
            binding.emptyMessage.isVisible = empty
            binding.accessButton.isVisible = !allowed || empty
            binding.accessButton.setText(if (allowed) R.string.text_open_ordo else R.string.home_permission_action)
            binding.accessButton.setOnClickListener { if (allowed) goHome(requireActivity()) else access.request() }
            binding.emptyText.setText(when {
                !allowed -> R.string.pdf_access
                query.isNotBlank() -> R.string.text_editor_no_match
                filter == PdfFilter.PINNED -> R.string.pdf_no_pins
                filter == PdfFilter.RECENT -> R.string.pdf_no_recent
                else -> R.string.pdf_empty
            })
            adapter.grid = PdfPreviews.viewMode == "grid" && rows.none { it is PdfRow.Folder }
            val layout = binding.recyclerView.layoutManager as GridLayoutManager
            val width = resources.configuration.screenWidthDp
            layout.spanCount = if (!adapter.grid) 1 else (width / 180).coerceIn(2, 6)
            adapter.rows = rows
            updateSelection()
            if (fromTop) binding.recyclerView.scrollToPosition(0)
        }
    }

    private fun openFolder(folder: String?) {
        state.folder = folder
        state.selecting = false
        state.selected.clear()
        show(fromTop = true)
    }

    private fun open(file: PdfFile) {
        if (state.selecting) return toggle(file)
        val path = Paths.get(file.path)
        checked(listOf(path)) {
            startActivitySafe(path.createOpenIntent(MimeType.PDF).apply {
                setClass(requireContext(), PdfViewerActivity::class.java)
                extraPath = path
                FileListOrigin.stamp(this)
            })
        }
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) =
        access.onShowRequestAllFilesAccessRationaleResult(shouldRequest)
    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) =
        access.onShowRequestStoragePermissionRationaleResult(shouldRequest)

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.pdf_home, menu)
        menu.findItem(R.id.action_home)?.isVisible = false
        val item = menu.findItem(R.id.action_search)
        search = item
        bindDocumentSearch(item, getString(R.string.pdf_search), { state.query }, { back.isEnabled = true }) {
            state.query = it
            state.selecting = false
            state.selected.clear()
            binding.root.post { if (view != null) show(fromTop = true) }
        }
        updateSelection()
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> { back.handleOnBackPressed(); true }
        R.id.pdf_more -> { showLibrary(); true }
        else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
    }

    private fun showLibrary() {
        val activity = requireActivity()
        val sheet = LibrarySheet(activity)
        val grid = PdfPreviews.viewMode == "grid"
        val picking = state.selecting || state.selected.isNotEmpty()
        sheet.group(R.string.pdf_tool_library, R.drawable.pdf_app_icon_24dp, buildList {
            if (adapter.rows.any { it is PdfRow.Book }) {
                add(Action(if (picking) R.string.select_all else R.string.select, R.drawable.select_all_line_icon_24dp) {
                    if (picking) adapter.rows.filterIsInstance<PdfRow.Book>().mapTo(state.selected) { it.pdf.path }
                    state.selecting = true
                    updateSelection()
                })
            }
            add(Action(R.string.pdf_tool_sort, R.drawable.sort_icon_control_normal_24dp) {
                showDocumentSort(binding.toolbar, state.sort, includeType = false) { state.sort = it; show() }
            })
        }) {
            pdfChoice(activity, PdfChoice.VIEW, grid) {
                defaultSharedPreferences.edit().putString(getString(R.string.pref_key_pdf_view), if (it) "grid" else "list").apply()
                show(fromTop = true)
            }
        }
        sheet.group(R.string.settings_section_appearance, R.drawable.palette_line_icon_24dp) {
            val sample = PdfExample(activity, PdfChoice.VIEW, grid).apply {
                layoutParams = LinearLayout.LayoutParams(activity.dpToDimensionPixelSize(100), activity.dpToDimensionPixelSize(62))
            }
            row(R.string.pdf_tool_colour, R.drawable.palette_line_icon_24dp, sample) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_PDF, getString(R.string.pref_key_pdf_accent)))
            }
            val prefix = BuiltInApp.PDF.aliasPrefix!!
            val sign = ImageView(activity).apply {
                val side = activity.dpToDimensionPixelSize(42)
                layoutParams = LinearLayout.LayoutParams(side, side).apply {
                    marginEnd = activity.dpToDimensionPixelSize(29)
                }
                roundLauncherIcon()
                setImageDrawable(
                    LauncherIcons.icon(
                        activity, prefix, LauncherIcons.chosenColor(activity, prefix), LauncherIcons.chosenStyle(activity)
                    )
                )
            }
            row(R.string.pdf_tool_icon, R.drawable.apps_icon_white_24dp, sign) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_LAUNCHER_ICONS, "launcher_pdf"))
            }
        }
        sheet.group(R.string.launcher_pdf_label, R.drawable.pdf_app_icon_24dp, listOf(
            Action(R.string.settings_title, R.drawable.settings_line_icon_24dp) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_PDF))
            },
            Action(R.string.text_open_ordo, R.mipmap.launcher_icon) { goHome(activity) }
        ))
        sheet.show()
    }

    private fun toggle(pdf: PdfFile) {
        if (!state.selected.add(pdf.path)) state.selected.remove(pdf.path)
        updateSelection()
    }

    private fun clearSelection() {
        state.selecting = false
        state.selected.clear()
        updateSelection()
    }

    private fun updateSelection() {
        val count = state.selected.size
        val activity = requireActivity() as AppCompatActivity
        activity.title = when {
            count > 0 -> getString(R.string.trash_selected_format, count)
            state.selecting -> getString(R.string.select)
            state.folder != null -> File(state.folder!!).name
            else -> getString(R.string.launcher_pdf_label)
        }
        bar.isVisible = count > 0
        fitBottomBar()
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(count > 0 || state.selecting || state.folder != null)
        back.isEnabled = count > 0 || state.selecting || state.folder != null || search?.isActionViewExpanded == true
        search?.let { it.isVisible = count == 0 && !state.selecting || it.isActionViewExpanded }
        adapter.notifyDataSetChanged()
    }

    private fun fitBottomBar() {
        val covered = if (bar.isVisible) maxOf(bar.height, bottomInset) else bottomInset
        binding.recyclerView.updatePadding(bottom = covered + requireContext().dpToDimensionPixelSize(16))
    }

    private fun setUpSelectionBar() {
        layoutInflater.inflate(R.layout.file_list_fragment_selection_bar_include, binding.root, true)
        bar = binding.root.findViewById(R.id.selectionBar)
        bar.setBackgroundColor(requireContext().getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainer))
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitBottomBar() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.recyclerView) { _, insets ->
            bottomInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()).bottom
            fitBottomBar()
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(bar) { view, insets ->
            val system = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = system.left, bottom = system.bottom, right = system.right)
            insets
        }
        fun button(id: Int, label: Int, icon: Int, action: Int) = bar.findViewById<MaterialButton>(id).apply {
            setText(label)
            setIconResource(icon)
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                this, 9, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP
            )
            setOnClickListener { if (action == 0) more(it) else act(action) }
        }
        button(R.id.selectionMoveButton, R.string.home_recent_move, R.drawable.move_line_icon_24dp, R.id.action_move_to)
        button(R.id.selectionCopyButton, R.string.copy, R.drawable.copy_line_icon_24dp, R.id.action_copy_to)
        button(R.id.selectionShareButton, R.string.share, R.drawable.share_line_icon_24dp, R.id.action_share)
        button(R.id.selectionDeleteButton, R.string.delete, R.drawable.delete_line_icon_24dp, R.id.action_delete)
        button(R.id.selectionMoreButton, R.string.file_list_selection_more, R.drawable.more_line_icon_24dp, 0)
    }

    private fun more(anchor: View) = PopupMenu(requireContext(), anchor).apply {
        val chosen = files.filter { it.path in state.selected }
        val pin = chosen.any { !it.pinned }
        menu.add(if (pin) R.string.pdf_pin else R.string.pdf_unpin).setOnMenuItemClickListener {
            shelf.pin(chosen.map { it.uri }, pin)
            clearSelection()
            true
        }
        if (chosen.size == 1) {
            for ((action, title) in listOf(
                R.id.action_show_in_folder to R.string.file_action_show_in_folder, R.id.action_open_with to R.string.file_item_action_open_with,
                R.id.action_properties to R.string.file_item_action_properties
            )) menu.add(title).setOnMenuItemClickListener { act(action); true }
        }
        // BatchRename checks conflicts within one folder.
        if (chosen.map { it.folder }.distinct().size == 1) {
            menu.add(R.string.rename).setOnMenuItemClickListener { act(R.id.action_rename); true }
        }
        menu.add(R.string.file_list_action_hide_from_view).setOnMenuItemClickListener { act(R.id.action_hide_from_view); true }
        menu.add(R.string.vault_move_action).setOnMenuItemClickListener { act(R.id.action_move_to_vault); true }
        menu.add(R.string.close).setOnMenuItemClickListener { clearSelection(); true }
        show()
    }

    private fun checked(paths: List<Path>, block: () -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (paths.isNotEmpty() && withContext(Dispatchers.IO) { paths.all { File(it.toString()).isPublicPdfFile() } }) block()
            else {
                showToast(R.string.file_open_unavailable)
                load()
            }
        }
    }

    private fun act(action: Int) {
        // Number batch renames in list order, even when the file is in two sections.
        val paths = adapter.rows.filterIsInstance<PdfRow.Book>().map { it.pdf.path }
            .filter { it in state.selected }.distinct().map { Paths.get(it) }
        clearSelection()
        checked(paths) {
            when (action) {
                R.id.action_show_in_folder -> startActivitySafe(FileListActivity.createShowInFolderIntent(paths.single()))
                R.id.action_open_with -> startActivitySafe(OpenWith.chooser(paths.single(), MimeType.PDF))
                R.id.action_share -> shareFiles(paths, paths.map { MimeType.PDF })
                R.id.action_copy_to, R.id.action_move_to -> {
                    state.transfer = (action == R.id.action_copy_to) to paths
                    target.launch(paths.first().parent)
                }
                R.id.action_hide_from_view -> HiddenFromView.add(paths) { hidden ->
                    val root = view ?: return@add
                    if (!hidden) return@add showToast(R.string.file_list_hide_from_view_limit_message)
                    Snackbar.make(root, requireContext().getQuantityString(
                        R.plurals.file_list_hide_from_view_message_format, paths.size, paths.size
                    ), UNDO_DURATION_MILLIS).setAction(R.string.trash_undo_action) { HiddenFromView.remove(paths) }.show()
                }
                R.id.action_move_to_vault -> confirmVaultMove(paths)
                else -> withItems(action, paths)
            }
        }
    }

    internal val vaultMoveCount get() = state.vaultMove.size

    internal fun confirmVaultMove(paths: List<Path>) {
        // The file check can return after the activity saved its state.
        if (childFragmentManager.isStateSaved || state.vaultMove.isNotEmpty()) return
        state.vaultMove = paths
        PdfVaultMoveDialogFragment().showOnce(this)
    }

    internal fun finishVaultMove(confirmed: Boolean) {
        val paths = state.vaultMove
        state.vaultMove = emptyList()
        if (confirmed && paths.isNotEmpty()) checked(paths) { FileJobService.moveToVault(paths, requireContext()) }
    }

    private fun withItems(action: Int, paths: List<Path>) {
        viewLifecycleOwner.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { paths.mapTo(FileItemSet()) { it.loadFileItem() } }.getOrNull()
            } ?: return@launch showToast(R.string.file_open_unavailable)
            when (action) {
                R.id.action_delete -> ConfirmDeleteFilesDialogFragment.show(items, this@PdfHomeFragment)
                R.id.action_rename -> {
                    state.namesInFolder = withContext(Dispatchers.IO) {
                        File(paths.first().toString()).parentFile?.list()?.toList()
                    } ?: return@launch showToast(R.string.file_open_unavailable)
                    if (items.size == 1) RenameFileDialogFragment.show(items.single(), this@PdfHomeFragment)
                    else BatchRenameDialogFragment.show(items, this@PdfHomeFragment)
                }
                R.id.action_properties -> FilePropertiesDialogFragment.show(items.single(), this@PdfHomeFragment)
            }
        }
    }

    override fun deleteFiles(files: FileItemSet, permanently: Boolean) {
        val paths = files.map { it.path }
        checked(paths) { FileJobService.delete(paths, requireContext(), permanently, state.trashUndo::offer) }
    }

    override fun hasFileWithName(name: String) = name in state.namesInFolder
    override fun fileNames() = state.namesInFolder
    override fun renameFile(file: FileItem, newName: String) = renameFiles(listOf(file to newName))

    override fun renameFiles(renames: List<Pair<FileItem, String>>) {
        val changes = renames.filter { (file, name) -> name != file.name }
        if (changes.isEmpty()) return
        val paths = changes.map { it.first.path }
        checked(paths) {
            viewLifecycleOwner.lifecycleScope.launch {
                // A new file could have arrived while the dialog was open.
                val existing = withContext(Dispatchers.IO) { File(paths.first().toString()).parentFile?.list()?.toSet() }
                    ?: return@launch showToast(R.string.file_open_unavailable)
                if (changes.any { it.second in existing }) return@launch showToast(R.string.file_name_error_already_exists)
                for ((file, name) in changes) FileJobService.rename(file.path, name, requireContext())
            }
        }
    }
}

/** Only the count is shown. The paths stay in the home page's ViewModel across rotation. */
class PdfVaultMoveDialogFragment : AppCompatDialogFragment() {
    private val home get() = requireParentFragment() as PdfHomeFragment

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val count = home.vaultMoveCount
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.vault_move_title)
            .setMessage(requireContext().getQuantityString(R.plurals.vault_move_message_format, count, count))
            .setPositiveButton(R.string.vault_move_confirm_action) { _, _ -> home.finishVaultMove(true) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> home.finishVaultMove(false) }
            .create()
    }

    override fun onCancel(dialog: DialogInterface) {
        home.finishVaultMove(false)
        super.onCancel(dialog)
    }

    override fun onStart() {
        super.onStart()
        // The process was stopped and there is no selection to confirm.
        if (home.vaultMoveCount == 0) dismiss()
    }
}
