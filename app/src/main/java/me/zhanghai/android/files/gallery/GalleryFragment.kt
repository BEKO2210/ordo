/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.LayoutRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.google.android.material.tabs.TabLayout
import com.google.android.material.button.MaterialButton
import java.io.File
import java.net.URI
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.fastscroll.PopupTextProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.fitLibraryHeader
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.design.MediaLibrary
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.editedShareModel
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.coil.TileSizeResolver
import me.zhanghai.android.files.coil.RecipeThumbnailTransformation
import me.zhanghai.android.files.coil.recipeThumbnailCacheKey
import me.zhanghai.android.files.databinding.GalleryAlbumItemBinding
import me.zhanghai.android.files.databinding.GalleryFragmentBinding
import me.zhanghai.android.files.databinding.GalleryHeaderItemBinding
import me.zhanghai.android.files.databinding.GalleryImageItemBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.ui.FixQueryChangeSearchView
import me.zhanghai.android.files.ui.applyPillColors
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.editor.image.EditRecipeClipboard
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.showRecipePasteDialog
import me.zhanghai.android.files.filejob.RecipeBatchTarget
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.trash.bind
import me.zhanghai.android.files.util.startActivitySafe

class GalleryFragment : Fragment(), HomeNavigationGuard, ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener,
    ConfirmDeleteGalleryImagesDialogFragment.Listener {
    private val viewModel by activityViewModels<GalleryViewModel>()
    private var _binding: GalleryFragmentBinding? = null
    private val binding get() = _binding!!
    private val selectedImages get() = viewModel.selectedImages
    /** New design: back to the tab the gallery starts with, as in Ordo Music. */
    private val tabBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            galleryHomeTab()?.let { binding.tabs.getTabAt(it)!!.select() }
        }
    }
    private val selectionBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = clearSelection()
    }
    private val adapter = GalleryAdapter(::onImageClick, ::onImageLongClick) { memory ->
        openImage(memory.images.first(), memory.images)
    }
    private val albumAdapter = GalleryAlbumAdapter(::openAlbum)
    private lateinit var layoutManager: GridLayoutManager
    /** The views' looks in the new design; null in the classic one. */
    private var design: GalleryDesign? = null
    private var hasAccess = false
    private var latestState = GalleryState()
    private var displayedItemCount = 0
    private val albumKey: GalleryAlbumKey? by lazy {
        if (arguments?.getBoolean(ARG_IS_ALBUM) != true) null else GalleryAlbumKey(
            arguments?.getString(ARG_BUCKET_ID).orEmpty(),
            arguments?.getString(ARG_RELATIVE_PATH).orEmpty(),
            arguments?.getString(ARG_VOLUME_NAME).orEmpty()
        )
    }

    private val storageAccess = GalleryStorageAccess(this, ::updatePermissionAndReload)

    override fun onHomeNavigation(): Boolean {
        if (selectionBackCallback.isEnabled) selectionBackCallback.handleOnBackPressed()
        optionsMenu?.findItem(R.id.action_search)?.takeIf { it.isActionViewExpanded }?.collapseActionView()
        return false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = GalleryFragmentBinding.bind(
        inflater.inflate(
            if (Settings.isNewDesign) R.layout.gallery_fragment_design else R.layout.gallery_fragment, container, false
        )
    ).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        bindFileSharing()
        val activity = requireActivity() as AppCompatActivity
        binding.toolbar.fitLibraryHeader()
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.title = arguments?.getString(ARG_ALBUM_NAME) ?: getString(R.string.home_category_images)
        if (Settings.isNewDesign) {
            design = GalleryDesign(binding, activity, hasSwitch = albumKey == null, ::arrange)
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, tabBackCallback)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, selectionBackCallback)

        binding.tabs.isVisible = albumKey == null
        if (albumKey == null) {
            binding.tabs.addTab(binding.tabs.newTab().setText(R.string.gallery_timeline))
            binding.tabs.addTab(binding.tabs.newTab().setText(R.string.gallery_albums))
            design?.dressSwitch() ?: binding.tabs.applyPillColors()
            binding.tabs.getTabAt(viewModel.tabPosition)?.select()
            binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) {
                    viewModel.tabPosition = tab.position
                    onTabShown()
                    render(latestState, scrollToTop = true)
                }

                override fun onTabUnselected(tab: TabLayout.Tab) = Unit
                override fun onTabReselected(tab: TabLayout.Tab) = binding.recyclerView.scrollToPosition(0)
            })
        }

        if (design == null) {
            layoutManager = GridLayoutManager(activity, galleryColumnsOfSize(galleryColumns(resources.configuration.screenWidthDp))).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (binding.recyclerView.adapter === adapter && adapter.isHeader(position)) spanCount else 1
                }
            }
            binding.recyclerView.layoutManager = layoutManager
        }
        // The timeline fills a moment after the view (grouped off the main thread): keep the scroll position until then.
        adapter.stateRestorationPolicy = RecyclerView.Adapter.StateRestorationPolicy.PREVENT_WHEN_EMPTY
        adapter.isSelecting = viewModel.isSelecting
        binding.recyclerView.adapter = adapter
        setupSelectionBar()
        viewModel.trashUndo.bind(
            viewLifecycleOwner, binding.root, design?.messageAnchor ?: binding.root.findViewById(R.id.selectionBar)
        )
        if (design == null) {
            val fastScroller = ThemedFastScroller.create(binding.recyclerView)
            binding.recyclerView.setOnApplyWindowInsetsListener(
                ScrollingViewOnApplyWindowInsetsListener(binding.recyclerView, fastScroller, true)
            )
            binding.recyclerView.doOnLayout { recyclerView ->
                val widthDp = (recyclerView.width / recyclerView.resources.displayMetrics.density).toInt()
                val columns = if (binding.recyclerView.adapter === adapter) {
                    galleryColumnsOfSize(galleryColumns(widthDp))
                } else {
                    albumColumns(widthDp)
                }
                if (columns != layoutManager.spanCount) layoutManager.spanCount = columns
            }
        }
        binding.swipeRefreshLayout.setOnRefreshListener { viewModel.reload() }
        binding.permissionButton.setOnClickListener { storageAccess.request() }
        viewModel.state.observe(viewLifecycleOwner) { state ->
            latestState = state
            render(state)
            binding.swipeRefreshLayout.isRefreshing = state.isLoading && hasAccess
        }
        viewLifecycleOwner.lifecycleScope.launch {
            ImageRecipeChanges.updates.collect { viewModel.reload() }
        }
        updatePermission()
    }

    private fun arrange(width: Int): GalleryCells = design!!.run {
        if (binding.recyclerView.adapter === adapter) {
            timeline(adapter.sections.map { it.images.size }, adapter.timeline, width, adapter.memories.isNotEmpty())
        } else {
            albums(albumAdapter.itemCount, width)
        }
    }

    private fun onTabShown() {
        if (albumKey != null) return
        tabBackCallback.isEnabled = design != null && galleryHomeTab().let { it != null && it != viewModel.tabPosition }
        Settings.GALLERY_LEFT_AT_ALBUMS.putValue(viewModel.tabPosition == TAB_ALBUMS)
    }

    override fun onStart() {
        super.onStart()
        // Back from the settings the gallery may start with another tab.
        onTabShown()
        updatePermission()
        viewModel.watchChanges(hasAccess)
        if (hasAccess && viewModel.state.value?.isLoading == false) viewModel.reload()
    }

    override fun onStop() {
        viewModel.watchChanges(false)
        super.onStop()
    }

    private var optionsMenu: Menu? = null

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(if (design != null) R.menu.gallery_design else R.menu.gallery, menu)
        optionsMenu = menu
        menu.findItem(R.id.action_home)?.isVisible = false
        val item = menu.findItem(R.id.action_search)
        val searchView = item.actionView as FixQueryChangeSearchView
        design?.dressSearch(searchView)
        searchView.queryHint = getString(R.string.gallery_search_hint)
        searchView.maxWidth = Int.MAX_VALUE
        item.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean = true

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                viewModel.query = ""
                render(latestState)
                // The title bar of a selection comes back with the title.
                if (design != null && selectedImages.isNotEmpty()) binding.toolbar.post { if (_binding != null) updateSelectionBar() }
                return true
            }
        })
        if (viewModel.query.isNotEmpty()) {
            item.expandActionView()
            searchView.setQuery(viewModel.query, false)
            searchView.clearFocus()
        }
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                searchView.clearFocus()
                return true
            }

            override fun onQueryTextChange(query: String): Boolean {
                if (!searchView.shouldIgnoreQueryChange && query != viewModel.query) {
                    viewModel.query = query
                    render(latestState, scrollToTop = true)
                }
                return true
            }
        })
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        updateSelectionBar()
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            if (selectedImages.isNotEmpty() || viewModel.isSelecting) {
                clearSelection()
            } else if (albumKey != null) {
                parentFragmentManager.popBackStack()
            } else {
                requireActivity().finish()
            }
            true
        }
        R.id.action_show_in_folder -> {
            showSelectedInFolder()
            true
        }
        R.id.library_more -> {
            showLibrary()
            true
        }
        R.id.action_select_all -> {
            adapter.timeline.associateByTo(selectedImages) { it.uri }
            adapter.selectedUris = selectedImages.keys
            updateSelectionBar()
            true
        }
        R.id.action_show_as_list -> {
            startActivity(FileListActivity.createCategoryIntent(HomeCategory.IMAGES))
            true
        }
        R.id.action_settings -> {
            startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_PICTURES))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun showLibrary() {
        val activity = requireActivity()
        MediaLibrary.IMAGES.show(activity, buildList {
            if (design != null && binding.recyclerView.adapter === adapter && displayedItemCount > 0) {
                add(Action(R.id.action_select_pictures, R.string.select, R.drawable.select_all_line_icon_24dp) {
                    if (binding.recyclerView.adapter === adapter && displayedItemCount > 0) {
                        viewModel.isSelecting = true
                        adapter.isSelecting = true
                        updateSelectionBar()
                    }
                })
            }
            add(Action(R.id.action_show_as_list, R.string.gallery_show_as_list, R.drawable.design_list_icon_24dp) {
                startActivity(FileListActivity.createCategoryIntent(HomeCategory.IMAGES))
            })
        }) {
            galleryChoices(activity, Settings.GALLERY_START.valueCompat, Settings.GALLERY_PICTURE_SIZE.valueCompat,
                start = {
                    Settings.GALLERY_START.putValue(it)
                    onTabShown()
                },
                resize = {
                    Settings.GALLERY_PICTURE_SIZE.putValue(it)
                    render(latestState)
                })
        }
    }

    private fun updatePermission() {
        hasAccess = storageAccess.hasAccess()
        viewModel.state.value?.let { render(it) }
    }

    private fun updatePermissionAndReload() {
        val hadAccess = hasAccess
        updatePermission()
        if (hasAccess) {
            if (!hadAccess) viewModel.reload()
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                viewModel.watchChanges(true)
            }
        }
    }

    private fun updateEmptyState(state: GalleryState) {
        val showPermission = !hasAccess
        val showEmpty = !state.isLoading && displayedItemCount == 0
        binding.recyclerView.isVisible = hasAccess
        binding.emptyView.isVisible = showPermission || showEmpty || state.error
        binding.permissionButton.isVisible = showPermission
        binding.emptyText.setText(
            when {
                showPermission -> R.string.gallery_permission_message
                state.error -> R.string.gallery_load_error
                viewModel.query.isNotBlank() -> R.string.gallery_no_results
                albumKey == null && state.images.isNotEmpty() -> R.string.gallery_all_hidden
                else -> R.string.gallery_empty
            }
        )
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestAllFilesAccessRationaleResult(shouldRequest)

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestStoragePermissionRationaleResult(shouldRequest)

    private fun openImage(image: GalleryImage, images: List<GalleryImage> = adapter.timeline) {
        var position = images.indexOf(image)
        if (position < 0) return
        var window = images
        if (window.size > IMAGE_VIEWER_PATH_LIMIT) {
            val start = (position - IMAGE_VIEWER_PATH_LIMIT / 2)
                .coerceIn(0, window.size - IMAGE_VIEWER_PATH_LIMIT)
            window = window.subList(start, start + IMAGE_VIEWER_PATH_LIMIT)
            position -= start
        }
        val uri = Uri.parse(image.uri)
        // Our own viewer reads the path extras; a grant flag made Android 17 throw when the media row was gone
        // (just deleted or trashed elsewhere) and crashed the gallery.
        val intent = Intent(Intent.ACTION_VIEW, uri, requireContext(), ImageViewerActivity::class.java)
            .setDataAndType(uri, image.mimeType)
        val paths = window.map { it.filePath?.let { path -> Paths.get(path) } ?: Paths.get(URI.create(it.uri)) }
        ImageViewerActivity.putExtras(intent, paths, position)
        viewLifecycleOwner.lifecycleScope.launch {
            OwnWindow.launch(requireActivity(), paths[position], intent, image.name) {
                try {
                    startActivity(it)
                } catch (e: SecurityException) {
                    e.printStackTrace()
                    showToast(R.string.file_open_unavailable)
                    viewModel.reload()
                }
            }
        }
    }

    private fun onImageClick(image: GalleryImage) {
        if (selectedImages.isEmpty() && !viewModel.isSelecting) openImage(image) else toggleImageSelected(image)
    }

    private fun onImageLongClick(image: GalleryImage): Boolean {
        toggleImageSelected(image)
        return true
    }

    private fun toggleImageSelected(image: GalleryImage) {
        if (selectedImages.remove(image.uri) == null) selectedImages[image.uri] = image
        adapter.selectedUris = selectedImages.keys
        updateSelectionBar()
    }

    private fun setupSelectionBar() {
        val bar = binding.root.findViewById<View>(R.id.selectionBar)
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGalleryBottomPadding() }
        // As in the file list: no top inset. fitsSystemWindows alone adds the status bar's height above the buttons.
        ViewCompat.setOnApplyWindowInsetsListener(bar) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(left = insets.left, top = 0, right = insets.right, bottom = insets.bottom)
            windowInsets
        }
        bar.findViewById<MaterialButton>(R.id.selectionMoveButton).isVisible = false
        bar.findViewById<MaterialButton>(R.id.selectionShareButton).apply {
            setText(R.string.share)
            setIconResource(R.drawable.share_icon_control_normal_24dp)
            setOnClickListener { selectedImages.values.shareGalleryImages(editedShareModel) }
        }
        bar.findViewById<MaterialButton>(R.id.selectionDeleteButton).apply {
            setText(R.string.delete)
            setIconResource(R.drawable.delete_icon_control_normal_24dp)
            setOnClickListener {
                ConfirmDeleteGalleryImagesDialogFragment.show(selectedImages.values.map { it.path }, this@GalleryFragment)
            }
        }
        bar.findViewById<MaterialButton>(R.id.selectionCopyButton).apply {
            setText(R.string.image_recipe_paste)
            maxLines = 2
            setIconResource(R.drawable.edit_icon)
            setOnClickListener { pasteToSelection() }
            // Reorder only this instance of the shared file-list layout: share, delete, paste, cancel.
            (parent as ViewGroup).let { actions ->
                actions.removeView(this)
                actions.addView(this, actions.indexOfChild(actions.findViewById(R.id.selectionMoreButton)))
            }
        }
        bar.findViewById<MaterialButton>(R.id.selectionMoreButton).apply {
            setText(android.R.string.cancel)
            setIconResource(R.drawable.close_icon_white_24dp)
            setOnClickListener { clearSelection() }
        }
        for (id in listOf(R.id.selectionShareButton, R.id.selectionDeleteButton,
            R.id.selectionCopyButton, R.id.selectionMoreButton)) {
            bar.findViewById<MaterialButton>(id).apply { contentDescription = text }
        }
        design?.dressSelectionBar(::showSelectedInFolder)
        updateSelectionBar()
    }

    override fun deleteGalleryImages(paths: List<Path>, permanently: Boolean) {
        FileJobService.delete(paths, requireContext(), permanently, viewModel.trashUndo::offer)
        clearSelection()
    }

    private fun showSelectedInFolder() {
        selectedFilePath()?.let { startActivitySafe(FileListActivity.createShowInFolderIntent(it)) }
    }

    /** The file of the one selected picture, null for several or one that cannot be read as a file. */
    private fun selectedFilePath(): Path? =
        selectedImages.values.singleOrNull()?.filePath?.let { Paths.get(it) }

    private fun updateSelectionBar() {
        val bar = binding.root.findViewById<View>(R.id.selectionBar)
        val selected = selectedImages.isNotEmpty()
        selectionBackCallback.isEnabled = selected || viewModel.isSelecting
        optionsMenu?.findItem(R.id.library_more)?.isVisible = !selectionBackCallback.isEnabled
        if (design == null) {
            bar.isVisible = selected
            // The classic selection keeps its own overflow, including the single-file folder action.
            optionsMenu?.findItem(R.id.action_settings)?.isVisible = selected
            optionsMenu?.findItem(R.id.action_show_as_list)?.isVisible = selected
            optionsMenu?.findItem(R.id.action_show_in_folder)?.isVisible = selectedFilePath() != null
        }
        updateGalleryBottomPadding()
        val pasteButton = bar.findViewById<MaterialButton>(R.id.selectionCopyButton)
        pasteButton.isVisible = selected && EditRecipeClipboard.load() != null
        design?.showSelection(
            selected || viewModel.isSelecting, selectedImages.size, selectedFilePath() != null,
            optionsMenu
        )
        requireActivity().title = if (selected || viewModel.isSelecting) {
            getString(R.string.file_list_select_title_format, selectedImages.size)
        } else {
            arguments?.getString(ARG_ALBUM_NAME) ?: getString(R.string.home_category_images)
        }
    }

    private fun updateGalleryBottomPadding() {
        design?.let { return it.updateBottomPadding() }
        val bar = binding.root.findViewById<View>(R.id.selectionBar)
        val basePadding = resources.getDimensionPixelSize(R.dimen.list_vertical_padding)
        binding.recyclerView.updatePadding(bottom = basePadding + if (bar.isVisible) bar.height else 0)
    }

    private fun pasteToSelection() {
        val recipe = EditRecipeClipboard.load() ?: return
        val targets = selectedImages.values.map { image ->
            RecipeBatchTarget(image.name, image.filePath?.let { File(it) })
        }
        showRecipePasteDialog(targets, recipe, showExportChoice = true, onStarted = ::clearSelection)
    }

    private fun clearSelection() {
        selectedImages.clear()
        viewModel.isSelecting = false
        adapter.isSelecting = false
        adapter.selectedUris = emptySet()
        updateSelectionBar()
    }

    private var renderJob: Job? = null

    private fun openAlbum(album: GalleryAlbum) {
        viewModel.query = ""
        parentFragmentManager.commit {
            replace(android.R.id.content, newAlbumFragment(album, if (design != null) album.displayName(requireContext()) else album.name))
            addToBackStack(null)
        }
    }

    private fun render(state: GalleryState, scrollToTop: Boolean = false) {
        if (_binding == null) return
        val query = viewModel.query
        val showTimeline = albumKey != null || query.isNotBlank() || viewModel.tabPosition == TAB_TIMELINE
        renderJob?.cancel()
        if (!showTimeline) {
            // The albums show no single pictures: Delete and Share must not reach any out of sight.
            if (selectedImages.isNotEmpty() || viewModel.isSelecting) clearSelection()
            val albums = hiddenGalleryAlbums().let { hidden -> state.albums.filterNot { it.key in hidden } }
            albumAdapter.albums = if (design != null) albums.withFeaturedFirst() else albums
            if (binding.recyclerView.adapter !== albumAdapter) {
                binding.recyclerView.adapter = albumAdapter
                design?.onListChanged()
            }
            displayedItemCount = albums.size
            finishRender(state, showTimeline, scrollToTop)
            return
        }
        // Filtering and grouping tens of thousands of photos per keystroke would stutter on the main thread.
        renderJob = viewLifecycleOwner.lifecycleScope.launch {
            val hidden = hiddenGalleryAlbums()
            val showMemories = design != null && albumKey == null && query.isBlank()
            val (sections, count, memories) = withContext(Dispatchers.Default) {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val baseImages = albumKey?.let { key -> state.images.filter { it.albumKey == key } }
                    // A search finds the pictures of hidden albums too: nobody has to wonder where one went.
                    ?: if (hidden.isEmpty() || query.isNotBlank()) state.images else state.images.filterNot { it.albumKey in hidden }
                val filtered = filterGalleryImages(baseImages, query, today, zone)
                Triple(
                    groupGalleryImages(filtered, today, zone), filtered.size,
                    if (showMemories) galleryMemories(filtered, today, zone) else emptyList()
                )
            }
            if (_binding == null) return@launch
            adapter.memories = memories
            adapter.sections = sections
            // The same for pictures a search or a reload took out of the grid.
            if (selectedImages.isNotEmpty()) {
                val shown = adapter.timeline.mapTo(HashSet()) { it.uri }
                if (selectedImages.keys.retainAll(shown)) updateSelectionBar()
            }
            adapter.selectedUris = selectedImages.keys
            if (binding.recyclerView.adapter !== adapter) {
                binding.recyclerView.adapter = adapter
                design?.onListChanged()
            }
            displayedItemCount = count
            finishRender(state, showTimeline, scrollToTop)
        }
    }

    private fun finishRender(state: GalleryState, showTimeline: Boolean, scrollToTop: Boolean) {
        val widthDp = (binding.recyclerView.width / resources.displayMetrics.density).toInt()
            .takeIf { it > 0 } ?: resources.configuration.screenWidthDp
        if (design == null) {
            layoutManager.spanCount = if (showTimeline) galleryColumnsOfSize(galleryColumns(widthDp)) else albumColumns(widthDp)
        }
        updateEmptyState(state)
        // "Select" is offered where there are pictures to choose.
        if (design != null) updateSelectionBar()
        if (scrollToTop && displayedItemCount > 0) binding.recyclerView.scrollToPosition(0)
    }

    override fun onDestroyView() {
        if (!requireActivity().isChangingConfigurations) {
            selectedImages.clear()
            viewModel.isSelecting = false
        }
        binding.recyclerView.adapter = null
        design = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val IMAGE_VIEWER_PATH_LIMIT = 200
        private const val ARG_IS_ALBUM = "isAlbum"
        private const val ARG_BUCKET_ID = "bucketId"
        private const val ARG_RELATIVE_PATH = "relativePath"
        private const val ARG_VOLUME_NAME = "volumeName"
        private const val ARG_ALBUM_NAME = "albumName"

        private fun newAlbumFragment(album: GalleryAlbum, name: String) = GalleryFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_IS_ALBUM, true)
                putString(ARG_BUCKET_ID, album.key.bucketId)
                putString(ARG_RELATIVE_PATH, album.key.relativePath)
                putString(ARG_VOLUME_NAME, album.key.volumeName)
                putString(ARG_ALBUM_NAME, name)
            }
        }
    }
}

internal fun galleryColumns(widthDp: Int): Int = (widthDp / 112).coerceIn(3, 12)
internal fun albumColumns(widthDp: Int): Int = (widthDp / 160).coerceIn(2, 8)

private val GalleryImage.albumKey: GalleryAlbumKey
    get() = GalleryAlbumKey(bucketId, relativePath, volumeName)

private sealed class GalleryRow {
    abstract val monthText: String
    /** [word] and [date] are how the new design writes the [title]; a month has no date. */
    data class Header(
        val title: String, override val monthText: String, val count: Int, val word: String, val date: String?
    ) : GalleryRow()
    data class Image(
        val image: GalleryImage,
        val sectionTitle: String,
        override val monthText: String
    ) : GalleryRow()
    data class Memories(val memories: List<GalleryMemory>) : GalleryRow() {
        override val monthText = ""
    }
}

private class GalleryAdapter(
    private val onClick: (GalleryImage) -> Unit,
    private val onLongClick: (GalleryImage) -> Boolean,
    private val onMemoryClick: (GalleryMemory) -> Unit
) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>(), PopupTextProvider {
    /** The new design only: every picture shows that it can be chosen. */
    var isSelecting = false
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, SELECTION)
        }

    var selectedUris: Set<String> = emptySet()
        set(value) {
            field = value.toSet()
            // Only the marks change: with the pictures left alone these can move.
            if (Settings.isNewDesign) notifyItemRangeChanged(0, itemCount, SELECTION) else notifyDataSetChanged()
        }

    /** The row above the first section, only in the new design; shown with the next [sections]. */
    var memories: List<GalleryMemory> = emptyList()
    var sections: List<GallerySection> = emptyList()
        set(value) {
            field = value
            rows = value.flatMap { section ->
                val title = sectionTitle(section)
                val month = section.month.format(monthFormatter)
                val day = when (val key = section.key) {
                    GallerySectionKey.Today -> LocalDate.now()
                    GallerySectionKey.Yesterday -> LocalDate.now().minusDays(1)
                    is GallerySectionKey.Day -> key.date
                    is GallerySectionKey.Month -> null
                }
                val word = if (section.key is GallerySectionKey.Day) day!!.format(weekdayFormatter) else title
                listOf(GalleryRow.Header(title, month, section.images.size, word, day?.format(dateFormatter))) +
                    section.images.map { GalleryRow.Image(it, title, month) }
            }
            if (memories.isNotEmpty()) rows = listOf(GalleryRow.Memories(memories)) + rows
            timeline = value.flatMap { it.images }
            notifyDataSetChanged()
        }
    var timeline: List<GalleryImage> = emptyList()
        private set
    private var rows: List<GalleryRow> = emptyList()
    private val locale = application.resources.configuration.locales[0]
    // The locale's own order and punctuation ("Donnerstag, 10. Dezember", "Thursday, December 10").
    private val dayFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    private val weekdayFormatter = DateTimeFormatter.ofPattern("EEEE", locale)
    private val dateFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale)
    private val monthFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "LLLLyyyy"), locale)

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = when (val row = rows[position]) {
        is GalleryRow.Header -> -row.title.hashCode().toLong() - 1
        is GalleryRow.Image -> row.image.uri.hashCode().toLong()
        is GalleryRow.Memories -> Long.MIN_VALUE
    }

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is GalleryRow.Header -> HEADER
        is GalleryRow.Image -> IMAGE
        is GalleryRow.Memories -> MEMORIES
    }

    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is GalleryRow.Header
    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        when (viewType) {
            HEADER -> HeaderHolder(
                GalleryHeaderItemBinding.bind(parent.inflate(R.layout.gallery_header_item, R.layout.gallery_header_item_design))
            )
            IMAGE -> ImageHolder(
                GalleryImageItemBinding.bind(parent.inflate(R.layout.gallery_image_item, R.layout.gallery_image_item_design))
            )
            else -> GalleryMemoriesHolder(
                LayoutInflater.from(parent.context).inflate(R.layout.gallery_memories_design, parent, false)
            ) { view, image -> view.loadGalleryThumbnail(image) }
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty() || payloads.any { it !== SELECTION }) return onBindViewHolder(holder, position)
        val row = rows[position]
        if (row is GalleryRow.Image) (holder as ImageHolder).bindSelection(row, row.image.uri in selectedUris)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is GalleryRow.Header -> (holder as HeaderHolder).bind(row)
            is GalleryRow.Image -> (holder as ImageHolder).bind(row, row.image.uri in selectedUris)
            is GalleryRow.Memories -> (holder as GalleryMemoriesHolder).bind(row.memories, onMemoryClick)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is ImageHolder) holder.binding.imageView.dispose()
    }

    override fun getPopupText(view: View, position: Int): CharSequence =
        rows.getOrNull(position)?.monthText.orEmpty()

    private fun sectionTitle(section: GallerySection): String = when (val key = section.key) {
        GallerySectionKey.Today -> sectionTitleResource(R.string.gallery_today)
        GallerySectionKey.Yesterday -> sectionTitleResource(R.string.gallery_yesterday)
        is GallerySectionKey.Day -> key.date.format(dayFormatter)
        is GallerySectionKey.Month -> key.month.format(monthFormatter)
    }

    private fun sectionTitleResource(resId: Int): String =
        application.getString(resId)

    private class HeaderHolder(private val binding: GalleryHeaderItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: GalleryRow.Header) {
            if (Settings.isNewDesign) {
                binding.titleText.showGalleryDay(row.title, row.word, row.date, row.count)
            } else {
                binding.titleText.text = row.title
            }
        }
    }

    private inner class ImageHolder(val binding: GalleryImageItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        private var isUnavailable = false

        init {
            if (Settings.isNewDesign) binding.root.springOnTouch()
        }

        private fun describe(row: GalleryRow.Image, selected: Boolean): String {
            val edited = row.image.thumbnailRecipe?.isEdited == true
            val editedLabel = if (edited) binding.root.context.getString(R.string.image_editor_edited) else null
            val selectedLabel = if (selected) binding.root.context.getString(R.string.gallery_selected) else null
            return listOfNotNull(row.image.name, row.sectionTitle, editedLabel, selectedLabel).joinToString(", ")
        }

        /** The new design only: the picture stays as it is, its mark moves. */
        fun bindSelection(row: GalleryRow.Image, selected: Boolean) {
            val changed = binding.root.isSelected != selected
            val description = describe(row, selected)
            binding.root.contentDescription = if (isUnavailable) {
                galleryThumbnailUnavailableContentDescription(binding.root.context, description)
            } else {
                description
            }
            binding.root.isSelected = selected
            binding.selectionOverlay.isVisible = selected
            binding.showGallerySelection(selected, isSelecting || selectedUris.isNotEmpty(), animate = changed)
        }

        fun bind(row: GalleryRow.Image, selected: Boolean) {
            val edited = row.image.thumbnailRecipe?.isEdited == true
            val baseDescription = describe(row, selected)
            isUnavailable = false
            binding.root.contentDescription = baseDescription
            binding.root.setOnClickListener { onClick(row.image) }
            binding.root.setOnLongClickListener { onLongClick(row.image) }
            binding.root.isSelected = selected
            binding.selectionOverlay.isVisible = selected
            if (Settings.isNewDesign) binding.showGallerySelection(selected, isSelecting || selectedUris.isNotEmpty(), animate = false)
            binding.editedBadge.isVisible = edited
            binding.editedBadge.contentDescription = if (edited) binding.root.context.getString(R.string.image_editor_edited) else null
            binding.imageView.loadGalleryThumbnail(row.image) {
                isUnavailable = true
                binding.root.contentDescription = galleryThumbnailUnavailableContentDescription(
                    binding.root.context, baseDescription
                )
            }
        }
    }

    companion object {
        private const val HEADER = 0
        private const val IMAGE = 1
        private const val MEMORIES = 2
        private val SELECTION = Any()
    }
}

private class GalleryAlbumAdapter(private val onClick: (GalleryAlbum) -> Unit) :
    RecyclerView.Adapter<GalleryAlbumAdapter.Holder>() {
    var albums: List<GalleryAlbum> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = albums[position].key.hashCode().toLong()

    /** The first album of the new design is larger, and so is its name. */
    override fun getItemViewType(position: Int): Int = if (Settings.isNewDesign && position == 0) FEATURED else 0

    override fun getItemCount(): Int = albums.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        GalleryAlbumItemBinding.bind(parent.inflate(R.layout.gallery_album_item, R.layout.gallery_album_item_design))
    ).also { if (Settings.isNewDesign) it.binding.dressCard(radiusDp = 12, nameSp = if (viewType == FEATURED) 24f else 17f) }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(albums[position])

    override fun onViewRecycled(holder: Holder) {
        holder.binding.imageView.dispose()
    }

    inner class Holder(val binding: GalleryAlbumItemBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(album: GalleryAlbum) {
            val context = binding.root.context
            val count = context.resources.getQuantityString(
                R.plurals.gallery_album_count, album.images.size, album.images.size
            )
            val edited = album.cover.thumbnailRecipe?.isEdited == true
            val editedLabel = if (edited) context.getString(R.string.image_editor_edited) else null
            val name = if (Settings.isNewDesign) album.displayName(context) else album.name
            val baseDescription = listOfNotNull(name, count, editedLabel).joinToString(", ")
            binding.root.contentDescription = baseDescription
            binding.root.setOnClickListener { onClick(album) }
            binding.nameText.text = name
            binding.countText.text = count
            binding.editedBadge.isVisible = edited
            binding.editedBadge.contentDescription = editedLabel
            binding.imageView.loadGalleryThumbnail(album.cover) {
                binding.root.contentDescription =
                    galleryThumbnailUnavailableContentDescription(context, baseDescription)
            }
        }
    }

    companion object {
        private const val FEATURED = 1
    }
}

/** The layout of the design in use; both have the same ids, so one binding serves them. */
private fun ViewGroup.inflate(@LayoutRes classic: Int, @LayoutRes design: Int): View =
    LayoutInflater.from(context).inflate(if (Settings.isNewDesign) design else classic, this, false)

internal fun ImageView.loadGalleryThumbnail(image: GalleryImage, onUnavailable: () -> Unit = {}) {
    if (Settings.isNewDesign) {
        (this as? me.zhanghai.android.files.ui.FocusCropImageView)?.focusCropEnabled = true
        requestLayout()
    }
    val imageContext = context
    val baseKey = galleryThumbnailBaseKey(image)
    val recipeThumbnail = image.thumbnailRecipe
    val cacheKey = recipeThumbnailCacheKey(baseKey, recipeThumbnail?.revision)
    load(Uri.parse(image.uri)) {
        crossfade(true)
        if (Settings.isNewDesign) {
            size(TileSizeResolver(this@loadGalleryThumbnail))
            transitionFactory(coil.transition.CrossfadeTransition.Factory(preferExactIntrinsicSize = true))
            scale(coil.size.Scale.FILL)
        }
        placeholder(galleryThumbnailLoadingDrawable(imageContext))
        error(galleryThumbnailErrorDrawable(imageContext))
        memoryCacheKey(cacheKey)
        diskCacheKey(cacheKey)
        // An edited picture is rendered from the file as before; all others take Android's thumbnail.
        if (recipeThumbnail?.isEdited != true) fetcherFactory(galleryThumbnailFetcherFactory(image))
        recipeThumbnail?.recipe?.takeIf { it.operations.isNotEmpty() }?.let { recipe ->
            transformations(RecipeThumbnailTransformation(recipe, recipeThumbnail.revision,
                // The same folder as noBackupFilesDir, built as a path: that getter touches the disk on every bind.
                me.zhanghai.android.files.editor.image.LutStore(
                    java.io.File(imageContext.applicationInfo.dataDir, "no_backup/image-edit-luts"))))
            allowHardware(false)
        }
        listener(onError = { _, _ -> onUnavailable() })
    }
}
