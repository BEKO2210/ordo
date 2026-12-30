/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Environment
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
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
import me.zhanghai.android.files.design.ViewSortSheet
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.pageColumns
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.gallery.GalleryStorageAccess
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.ui.FixQueryChangeSearchView
import me.zhanghai.android.files.ui.IconLabelButton
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.launchSafe
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextPalette

/** The first page of Ordo Text: what is not saved, what was written on last, every text of the phone by kind or folder, and a search in them. */
class TextHomeFragment : Fragment(), HomeNavigationGuard, ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener {
    private val viewModel by viewModels<TextHomeViewModel>()
    private lateinit var binding: TextHomeFragmentBinding
    private lateinit var adapter: TextHomeAdapter
    private var searchItem: MenuItem? = null
    private val storageAccess = GalleryStorageAccess(this) { viewModel.load() }

    private val createFileLauncher = registerForActivityResult(FileListActivity.CreateFileContract()) { it?.let(::create) }

    // Back closes the search first, then the folder.
    private val closeOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (searchItem?.isActionViewExpanded == true) searchItem!!.collapseActionView() else openFolder(null)
        }
    }

    override fun onHomeNavigation(): Boolean {
        searchItem?.collapseActionView()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
        if (savedInstanceState != null) viewModel.run {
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
        activity.setSupportActionBar(binding.toolbar)
        activity.dressPage(binding.toolbar)
        activity.onBackPressedDispatcher.addCallback(viewLifecycleOwner, closeOnBack)
        val palette = TextPalette(activity, activity.getColorByAttr(android.R.attr.colorBackground))
        val choices: List<Pair<Any?, Int>> = listOf(null to R.string.text_home_all) + TextKind.entries.map { it to it.labelRes } +
            (TextHomeViewModel.FOLDERS to R.string.text_home_folders)
        for ((kind, label) in choices) {
            binding.kinds.addView(Chip(activity, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                setText(label)
                isCheckable = true
                isCheckedIconVisible = false
                chipBackgroundColor = palette.fills
                setTextColor(palette.ink)
                if (kind == TextKind.CODE) contentDescription = getString(R.string.text_home_code_contents)
                textStartPadding = 0f
                textEndPadding = 0f
                chipStartPadding = activity.dpToDimensionPixelSize(10).toFloat()
                chipEndPadding = chipStartPadding
                setEnsureMinTouchTargetSize(true)
                ensureAccessibleTouchTarget(activity.dpToDimensionPixelSize(48))
                isChecked = kind == viewModel.filter
                setOnClickListener {
                    viewModel.filter = kind
                    openFolder(null)
                }
            })
        }
        fitFilters()
        adapter = TextHomeAdapter(
            palette,
            onOpen = { TextEditorActivity.openDocument(requireContext(), it.file, it.draft) }, onShowInFolder = ::showInFolder,
            onDiscard = ::discard, onOpenFolder = ::openFolder, onSort = ::showSort, onExpand = { title ->
                val expanded = viewModel.expanded
                viewModel.expanded = if (title in expanded) expanded - title else expanded + title
                show()
            }
        )
        val columns = pageColumns(activity)
        binding.recyclerView.adapter = adapter
        binding.recyclerView.layoutManager = GridLayoutManager(activity, columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (adapter.isRow(position)) 1 else columns
            }
        }
        if (Settings.isNewDesign) {
            binding.recyclerView.addItemDecoration(TextHomeLines(activity, columns, adapter::isRow))
            binding.listFrame.foreground = null
            binding.root.findViewById<View>(R.id.pageBottomFade).isVisible = false
        }
        binding.newButton.backgroundTintList = ColorStateList.valueOf(palette.accent)
        binding.newButton.setTextColor(palette.onAccent)
        binding.newButton.iconTint = ColorStateList.valueOf(palette.onAccent)
        val create = IconLabelButton(binding.newButton)
        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(list: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0 || !list.canScrollVertically(-1)) create.showLabel(dy < 0 || !list.canScrollVertically(-1))
            }
        })
        binding.accessButton.setOnClickListener { storageAccess.request() }
        binding.newButton.setOnClickListener { chooseNew() }
        viewModel.library.observe(viewLifecycleOwner) { show() }
        viewModel.results.observe(viewLifecycleOwner) { show() }
        show()
    }

    /** Measure all labels at the same size, keeping the 48 dp touch targets even for short words. */
    private fun fitFilters() = with(binding.kinds) {
        val chips = children.filterIsInstance<Chip>().toList()
        val preferred = chips.first().textSize
        val density = resources.displayMetrics.density
        addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
            val room = right - left - chipSpacingHorizontal * (chips.size - 1)
            chips.forEach { it.maxWidth = room.coerceAtLeast(0) }
            var size = preferred
            while (true) {
                chips.forEach {
                    it.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                    it.ensureAccessibleTouchTarget(context.dpToDimensionPixelSize(48))
                    it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                }
                val needed = chips.sumOf { it.measuredWidth }
                if (needed <= room) break
                if (size <= 12 * density) {
                    val limit = maxOf(context.dpToDimensionPixelSize(48), room / chips.size)
                    chips.forEach { it.maxWidth = limit }
                    break
                }
                size = maxOf(12 * density, size - 1)
            }
        }
    }

    // Again on every return: a text may have been written meanwhile.
    override fun onStart() {
        super.onStart()
        viewModel.load()
    }

    private var showJob: Job? = null

    private fun show(fromTop: Boolean = false) {
        showJob?.cancel()
        val library = viewModel.library.value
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
        binding.newButton.isVisible = hasAccess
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

    private fun showSort(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        val menu = popup.menu
        val choices = SORT_ITEMS.mapValues { (_, item) ->
            menu.add(R.id.group_sort, item.first, Menu.NONE, item.second)
        }
        menu.setGroupCheckable(R.id.group_sort, true, true)
        val ascending = menu.add(Menu.NONE, R.id.action_sort_order_ascending, Menu.NONE, R.string.file_list_action_sort_order_ascending)
        ascending.isCheckable = true
        fun bind() {
            choices.getValue(viewModel.sort.by).isChecked = true
            ascending.isChecked = viewModel.sort.order == Order.ASCENDING
        }
        fun choose(item: MenuItem) {
            viewModel.sort = if (item.itemId == ascending.itemId) {
                viewModel.sort.copy(order = if (ascending.isChecked) Order.DESCENDING else Order.ASCENDING)
            } else viewModel.sort.copy(by = choices.entries.first { it.value.itemId == item.itemId }.key)
            bind()
            show()
        }
        bind()
        if (Settings.isNewDesign) ViewSortSheet.show(requireContext(), menu, ::choose)
        else {
            popup.setOnMenuItemClickListener { choose(it); true }
            popup.show()
        }
    }

    private fun openFolder(folder: String?) {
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
    private fun chooseNew() {
        @Suppress("DEPRECATION")
        val folder = viewModel.folder?.let(::File)
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).takeIf { it.isDirectory }
            ?: Environment.getExternalStorageDirectory()
        createFileLauncher.launchSafe(
            Triple(MimeType.TEXT_PLAIN, getString(R.string.text_home_new_name) + ".txt", Paths.get(folder.path)), this
        )
    }

    private fun create(file: Path) {
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { Files.createFile(file) }
            } catch (_: FileAlreadyExistsException) {
                // It is opened as it is: nothing is replaced by an empty text.
            } catch (e: Exception) {
                context.showToast(e.toUserMessage(context))
                return@launch
            }
            TextEditorActivity.openDocument(context, file)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.text_home, menu)
        menu.findItem(R.id.action_home)?.setTitle(R.string.text_open_ordo)
        val item = menu.findItem(R.id.action_search)
        searchItem = item
        val searchView = item.actionView as FixQueryChangeSearchView
        searchView.queryHint = getString(R.string.text_home_search_hint)
        searchView.maxWidth = Int.MAX_VALUE
        item.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                closeOnBack.isEnabled = true
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                viewModel.query = ""
                binding.root.post { if (view != null) show() }
                return true
            }
        })
        // After a rotation (or a rebuilt menu) the search comes back with its text.
        if (viewModel.query.isNotEmpty()) {
            val query = viewModel.query
            item.expandActionView()
            searchView.setQuery(query, false)
            searchView.clearFocus()
        }
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(text: String): Boolean {
                searchView.clearFocus()
                return true
            }

            override fun onQueryTextChange(text: String): Boolean {
                // The view clears its text while it expands or collapses; that is not the user typing.
                if (!searchView.shouldIgnoreQueryChange && text != viewModel.query) {
                    viewModel.query = text
                    show()
                }
                return true
            }
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            openFolder(null)
            true
        }
        R.id.action_settings -> {
            startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_TEXT))
            true
        }
        else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
    }

    private companion object {
        const val STATE_SORT = "sort"
        const val STATE_EXPANDED = "expanded"
        const val STATE_QUERY = "query"
        const val STATE_FOLDER = "folder"
        const val STATE_FILTER = "filter"
    }
}
