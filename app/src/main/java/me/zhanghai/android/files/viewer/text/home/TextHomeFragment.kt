/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.io.File
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextHomeFragmentBinding
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.design.roundLauncherIcon
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.gallery.GalleryStorageAccess
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.home.goHome
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.document.bindDocumentSearch
import me.zhanghai.android.files.viewer.document.setUpDocuments
import me.zhanghai.android.files.viewer.document.showDocumentSort
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.shareFiles
import me.zhanghai.android.files.viewer.pdf.PdfChoice
import me.zhanghai.android.files.viewer.pdf.PdfExample
import me.zhanghai.android.files.viewer.text.NewText
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextEditorViewModel
import me.zhanghai.android.files.viewer.text.TextExample
import me.zhanghai.android.files.viewer.text.TextPalette
import me.zhanghai.android.files.viewer.text.TextPaper
import me.zhanghai.android.files.viewer.text.textGrid

/** The first page of Ordo Text: what is not saved, what was written on last, every text of the phone by kind or folder, and a search in them. */
class TextHomeFragment : Fragment(), HomeNavigationGuard, ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener {
    private val viewModel by viewModels<TextHomeViewModel>()
    private lateinit var binding: TextHomeFragmentBinding
    private lateinit var adapter: TextHomeAdapter
    private var searchItem: MenuItem? = null
    private val storageAccess = GalleryStorageAccess(this) { viewModel.load() }

    private var hideNewOnScroll = false
    private val accessibility get() = requireContext().getSystemService(AccessibilityManager::class.java)
    private val explorationListener = AccessibilityManager.TouchExplorationStateChangeListener { updateNewButton() }

    private fun updateNewButton() {
        binding.newButton.isVisible = storageAccess.hasAccess() && !viewModel.selecting &&
            (!hideNewOnScroll || accessibility.isTouchExplorationEnabled)
    }

    private var newKind = NewText.NOTE
    private lateinit var selectionBar: View

    private val createFileLauncher = registerForActivityResult(FileListActivity.CreateFileContract()) { it?.let(::create) }

    // Back closes the search first, then the folder.
    private val closeOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (viewModel.selecting) clearSelection() else if (searchItem?.isActionViewExpanded == true) searchItem!!.collapseActionView() else openFolder(null)
        }
    }

    override fun onHomeNavigation(): Boolean {
        if (viewModel.selecting) clearSelection()
        searchItem?.collapseActionView()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
        if (savedInstanceState != null) viewModel.run {
            newKind = NewText.entries.firstOrNull { it.name == savedInstanceState.getString(STATE_NEW_KIND) } ?: NewText.NOTE
            query = savedInstanceState.getString(STATE_QUERY).orEmpty()
            folder = savedInstanceState.getString(STATE_FOLDER)
            @Suppress("DEPRECATION")
            sort = savedInstanceState.getParcelable<FileSortOptions>(STATE_SORT) ?: sort
            expanded = savedInstanceState.getIntArray(STATE_EXPANDED)?.toSet().orEmpty()
            filter = savedInstanceState.getString(STATE_FILTER)?.let { name ->
                if (name == "LOGS") TextKind.CODE else TextKind.entries.find { it.name == name } ?: TextHomeViewModel.FOLDERS
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_NEW_KIND, newKind.name)
        outState.putString(STATE_QUERY, viewModel.query)
        outState.putString(STATE_FOLDER, viewModel.folder)
        outState.putParcelable(STATE_SORT, viewModel.sort)
        outState.putIntArray(STATE_EXPANDED, viewModel.expanded.toIntArray())
        outState.putString(STATE_FILTER, viewModel.filter?.toString())
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        TextHomeFragmentBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeOnBack)
        bindFileSharing()
        val palette = TextPalette(activity, activity.getColorByAttr(android.R.attr.colorBackground))
        val choices: List<Pair<Any?, Int>> = listOf(null to R.string.text_home_all) + TextKind.entries.map { it to it.labelRes } +
            (TextHomeViewModel.FOLDERS to R.string.text_home_folders)
        adapter = TextHomeAdapter(
            palette, viewLifecycleOwner.lifecycleScope, viewModel,
            onOpen = { if (viewModel.selecting) select(it) else TextEditorActivity.openDocument(requireContext(), it.file, it.draft) },
            onSelect = ::select, onOpenFolder = ::openFolder, onSort = ::showSort, onExpand = { title ->
                val expanded = viewModel.expanded
                viewModel.expanded = if (title in expanded) expanded - title else expanded + title
                show()
            }
        )
        binding.setUpDocuments(activity, BuiltInApp.TEXT, palette, adapter, adapter::isRow, choices, viewModel.filter) {
            viewModel.filter = it
            openFolder(null)
        }
        binding.recyclerView.addItemDecoration(adapter.spacing())
        layoutInflater.inflate(R.layout.file_list_fragment_selection_bar_include, binding.root, true)
        selectionBar = binding.root.findViewById(R.id.selectionBar)
        selectionBar.findViewById<View>(R.id.selectionDeleteButton).isVisible = false
        selectionBar.findViewById<View>(R.id.selectionCopyButton).isVisible = false
        var hiddenVersion = HiddenFromView.changes.value
        HiddenFromView.changes.observe(viewLifecycleOwner) { version ->
            if (version != hiddenVersion) {
                hiddenVersion = version
                viewModel.invalidateLibrary()
            }
        }
        binding.newButton.backgroundTintList = ColorStateList.valueOf(palette.accent)
        binding.newButton.setTextColor(palette.onAccent)
        binding.newButton.iconTint = ColorStateList.valueOf(palette.onAccent)
        hideNewOnScroll = false
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(list: RecyclerView, dx: Int, dy: Int) {
                val hide = list.canScrollVertically(-1) && (dy > 0 || dy == 0 && hideNewOnScroll)
                if (hideNewOnScroll == hide) return
                hideNewOnScroll = hide
                updateNewButton()
            }
        })
        binding.accessButton.setOnClickListener { storageAccess.request() }
        binding.newButton.setOnClickListener {
            val sheet = LibrarySheet(activity, R.string.text_tool_new, R.drawable.add_icon_white_24dp)
            sheet.choices(wide = true) {
                pictures(NewText.entries, null, NewText::label, { TextExample(activity, it) }, 122, change = ::chooseNew)
            }
            sheet.show()
        }
        viewModel.library.observe(viewLifecycleOwner) { show() }
        viewModel.results.observe(viewLifecycleOwner) { show() }
        show()
    }

    // Again on every return: a text may have been written meanwhile.
    override fun onStart() {
        super.onStart()
        accessibility.addTouchExplorationStateChangeListener(explorationListener)
        updateNewButton()
        viewModel.load()
    }

    override fun onStop() {
        accessibility.removeTouchExplorationStateChangeListener(explorationListener)
        super.onStop()
        showJob?.cancel()
        adapter.submit(emptyList())
        binding.recyclerView.recycledViewPool.clear()
    }

    private var showJob: Job? = null

    private fun show(fromTop: Boolean = false) {
        showJob?.cancel()
        val library = viewModel.library.value
        if (library == null) {
            adapter.submit(emptyList())
            binding.recyclerView.recycledViewPool.clear()
        }
        val (results, query) = viewModel.results.value to viewModel.query
        val (folder, filter) = viewModel.folder to viewModel.filter
        val (sort, expanded) = viewModel.sort to viewModel.expanded
        showJob = viewLifecycleOwner.lifecycleScope.launch {
            val rows = withContext(Dispatchers.Default) { buildRows(library, results, query, folder, filter, sort, expanded) }
            show(rows, library, folder)
            if (fromTop) binding.recyclerView.scrollToPosition(0)
        }
    }

    private fun show(rows: List<TextHomeRow>, library: TextHomeViewModel.Library?, folder: String?) {
        binding.kinds.isVisible = viewModel.query.isBlank() && library?.texts != null && storageAccess.hasAccess()
        adapter.grid = textGrid
        val layout = binding.recyclerView.layoutManager as GridLayoutManager
        layout.spanCount = if (adapter.grid) (resources.configuration.screenWidthDp / 180).coerceIn(2, 6) else 1
        adapter.submit(rows)
        closeOnBack.isEnabled = folder != null || searchItem?.isActionViewExpanded == true
        val activity = requireActivity() as AppCompatActivity
        activity.title = folder?.let { File(it).name } ?: getString(R.string.ordo_text_title)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(folder != null)
        val isLoading = library?.texts == null || viewModel.query.isNotBlank() && viewModel.results.value?.isDone != true
        binding.progress.isVisible = isLoading
        val hasAccess = storageAccess.hasAccess()
        binding.emptyGroup.isVisible = !isLoading && rows.none { it is TextHomeRow.Text || it is TextHomeRow.Folder }
        binding.accessButton.isVisible = !hasAccess
        updateSelection()
        binding.emptyText.setText(when {
            !hasAccess -> R.string.text_home_access
            viewModel.query.isNotBlank() -> R.string.text_editor_no_match
            folder != null -> R.string.file_list_empty
            viewModel.filter == TextKind.NOTES -> R.string.text_home_no_notes
            viewModel.filter == TextKind.CODE -> R.string.text_home_no_code
            viewModel.filter == TextHomeViewModel.FOLDERS -> R.string.text_home_no_folders
            else -> R.string.text_home_empty
        })
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestAllFilesAccessRationaleResult(shouldRequest)

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestStoragePermissionRationaleResult(shouldRequest)

    private fun showSort(anchor: View) = showDocumentSort(anchor, viewModel.sort) {
        viewModel.sort = it
        show()
    }

    private fun openFolder(folder: String?) {
        viewModel.selected.clear()
        viewModel.selecting = false
        viewModel.folder = folder
        show(fromTop = true)
    }

    private fun showInFolder(text: TextFile) {
        startActivitySafe(FileListActivity.createShowInFolderIntent(text.file))
    }

    private fun discard(text: TextFile) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(text.title).setMessage(R.string.text_home_discard_message)
            .setPositiveButton(R.string.discard) { _, _ ->
                TextDrafts.forget(text.draft!!)
                viewModel.load()
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** The list of files asks for folder and name, as when a text is saved under another one. */
    private fun chooseNew(kind: NewText) {
        @Suppress("DEPRECATION")
        val folder = viewModel.folder?.let(::File)
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).takeIf { it.isDirectory }
            ?: Environment.getExternalStorageDirectory()
        newKind = kind
        val title = if (kind == NewText.NOTE) R.string.text_home_new_name else kind.label
        createFileLauncher.launchSafe(
            Triple(MimeType.TEXT_PLAIN, getString(title) + kind.suffix, Paths.get(folder.path)), this
        )
    }

    private fun create(file: Path) {
        val kind = newKind
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { kind.createIfMissing(file) }
            } catch (e: Exception) {
                context.showToast(e.toUserMessage(context))
                return@launch
            }
            TextEditorActivity.openDocument(context, file)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.pdf_home, menu)
        menu.findItem(R.id.action_home)?.isVisible = false
        val item = menu.findItem(R.id.action_search)
        searchItem = item
        bindDocumentSearch(item, getString(R.string.text_home_search_hint), { viewModel.query }, { closeOnBack.isEnabled = true }) {
            viewModel.selected.clear()
            viewModel.selecting = false
            viewModel.query = it
            binding.root.post { if (view != null) show() }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> { closeOnBack.handleOnBackPressed(); true }
        R.id.pdf_more -> { showLibrary(); true }
        else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
    }

    private fun select(file: TextFile) {
        if (file.draft != null) {
            PopupMenu(requireContext(), binding.toolbar).apply {
                menu.add(R.string.file_action_show_in_folder).setOnMenuItemClickListener { showInFolder(file); true }
                if (!TextEditorViewModel.isOpen(file.draft)) menu.add(R.string.discard).setOnMenuItemClickListener { discard(file); true }
                show()
            }
            return
        }
        viewModel.selecting = true
        if (!viewModel.selected.add(file.path)) viewModel.selected.remove(file.path)
        updateSelection()
    }

    private fun clearSelection() {
        viewModel.selecting = false
        viewModel.selected.clear()
        updateSelection()
    }

    private fun updateSelection() {
        val selected = viewModel.selected
        val activity = requireActivity() as AppCompatActivity
        val picking = viewModel.selecting
        closeOnBack.isEnabled = viewModel.folder != null || searchItem?.isActionViewExpanded == true || picking
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(viewModel.folder != null || picking)
        activity.title = when {
            selected.isNotEmpty() -> getString(R.string.trash_selected_format, selected.size)
            picking -> getString(R.string.select)
            else -> viewModel.folder?.let { File(it).name } ?: getString(R.string.ordo_text_title)
        }
        searchItem?.let { it.isVisible = !picking || it.isActionViewExpanded }
        updateNewButton()
        selectionBar.isVisible = selected.isNotEmpty()
        adapter.notifyDataSetChanged()
        if (selected.isEmpty()) return
        val pin = selected.any { viewModel.library.value?.pins?.contains(it) != true }
        fun button(id: Int, label: Int, sign: Int, action: (List<String>) -> Unit) =
            selectionBar.findViewById<MaterialButton>(id).apply {
                setText(label)
                setIconResource(sign)
                setOnClickListener {
                    val paths = selected.toList()
                    clearSelection()
                    viewLifecycleOwner.lifecycleScope.launch {
                        if (withContext(Dispatchers.IO) { paths.all { File(it).isPublicText() } }) action(paths)
                        else showToast(R.string.file_open_unavailable)
                    }
                }
            }
        button(R.id.selectionMoveButton, if (pin) R.string.pdf_pin else R.string.pdf_unpin, R.drawable.pdf_pin_24dp) {
            val model = viewModel
            TextPins().set(it, pin) { model.load() }
        }
        button(R.id.selectionShareButton, R.string.share, R.drawable.share_line_icon_24dp) { paths ->
            shareFiles(paths.map { Paths.get(it) }, paths.map { MimeType.guessFromPath(it) })
        }
        button(R.id.selectionMoreButton, R.string.pdf_tool_folder, R.drawable.video_folder_line_icon_24dp) {
            startActivitySafe(FileListActivity.createShowInFolderIntent(Paths.get(it.single())))
        }.isVisible = selected.size == 1
    }

    private fun showLibrary() {
        val activity = requireActivity()
        val sheet = LibrarySheet(activity)
        val grid = textGrid
        val picking = viewModel.selecting
        sheet.group(R.string.pdf_tool_library, R.drawable.text_file_icon_white_24dp, buildList {
            if (adapter.rows.any { it is TextHomeRow.Text && it.file.draft == null }) {
                add(Action(if (picking) R.string.select_all else R.string.select, R.drawable.select_all_line_icon_24dp) {
                    if (picking) adapter.rows.filterIsInstance<TextHomeRow.Text>().filter { it.file.draft == null }
                        .mapTo(viewModel.selected) { it.file.path }
                    viewModel.selecting = true
                    updateSelection()
                })
            }
            add(Action(R.string.pdf_tool_sort, R.drawable.sort_icon_control_normal_24dp) { showSort(binding.toolbar) })
        }) {
            pictures(listOf(false, true), grid, PdfChoice.VIEW::label,
                { PdfExample(activity, PdfChoice.VIEW, it, getString(R.string.ordo_text_title)) }, height = 65) {
                textGrid = it
                show(fromTop = true)
            }
        }
        sheet.group(R.string.settings_section_appearance, R.drawable.palette_line_icon_24dp) {
            val sample = PdfExample(activity, PdfChoice.VIEW, grid, getString(R.string.ordo_text_title)).apply {
                layoutParams = LinearLayout.LayoutParams(activity.dpToDimensionPixelSize(100), activity.dpToDimensionPixelSize(52))
            }
            row(R.string.pdf_tool_colour, R.drawable.palette_line_icon_24dp, sample) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_TEXT, getString(R.string.pref_key_text_accent)))
            }
            val prefix = BuiltInApp.TEXT.aliasPrefix!!
            val sign = ImageView(activity).apply {
                val side = activity.dpToDimensionPixelSize(42)
                layoutParams = LinearLayout.LayoutParams(side, side).apply {
                    marginEnd = activity.dpToDimensionPixelSize(29)
                }
                roundLauncherIcon()
                setImageDrawable(LauncherIcons.icon(activity, prefix, LauncherIcons.chosenColor(activity, prefix)))
            }
            row(R.string.pdf_tool_icon, R.drawable.apps_icon_white_24dp, sign) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_LAUNCHER_ICONS, "launcher_text"))
            }
            val selectedPaper = TextPaper.current(activity)
            row(R.string.text_tool_paper, R.drawable.document_icon_white_24dp, paperPreview(activity, selectedPaper)) {
                val choices = LibrarySheet(activity, R.string.text_tool_paper, R.drawable.document_icon_white_24dp)
                choices.choices(wide = true) {
                    pictures(TextPaper.entries, selectedPaper, TextPaper::label, { TextExample(activity, NewText.NOTE).apply { this.paper = it } }) {
                        it.select()
                        show()
                    }
                }
                choices.show()
            }
        }
        sheet.group(R.string.ordo_text_title, R.drawable.text_file_icon_white_24dp, listOf(
            Action(R.string.settings_title, R.drawable.settings_line_icon_24dp) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_TEXT))
            },
            Action(R.string.text_open_ordo, R.mipmap.launcher_icon) { goHome(activity) }
        ))
        sheet.show()
    }

    private companion object {
        const val STATE_NEW_KIND = "newKind"
        const val STATE_SORT = "sort"
        const val STATE_EXPANDED = "expanded"
        const val STATE_QUERY = "query"
        const val STATE_FOLDER = "folder"
        const val STATE_FILTER = "filter"
    }
}

/** A name chosen in the file list may already exist when we get here. Open it unchanged. */
internal fun NewText.createIfMissing(file: Path) {
    try {
        if (this == NewText.LIST) Files.write(file, "- [ ] ".toByteArray(), java8.nio.file.StandardOpenOption.CREATE_NEW)
        else Files.createFile(file)
    } catch (_: FileAlreadyExistsException) {
        // No overwrite, including for a list with its first empty task.
    }
}

internal fun paperPreview(activity: android.content.Context, selectedPaper: TextPaper) = LinearLayout(activity).apply {
    gravity = android.view.Gravity.CENTER_VERTICAL
    addView(me.zhanghai.android.files.ui.WordLabel(activity).apply {
        setText(selectedPaper.label)
        textSize = 13f
        maxWidth = activity.dpToDimensionPixelSize(76)
        setPaddingRelative(0, 0, activity.dpToDimensionPixelSize(8), 0)
    })
    val width = activity.dpToDimensionPixelSize(if (resources.configuration.screenWidthDp < 360) 24 else 37)
    for (choice in TextPaper.entries) {
        addView(TextExample(activity, NewText.NOTE, miniature = true).apply {
            this.paper = choice
            isSelected = choice == selectedPaper
        }, width, activity.dpToDimensionPixelSize(49))
    }
}
