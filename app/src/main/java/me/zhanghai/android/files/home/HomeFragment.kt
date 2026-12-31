/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import kotlin.math.roundToInt
import androidx.annotation.ColorInt
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.children
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.PopupMenu
import androidx.core.graphics.ColorUtils
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.ColourWorldSheet
import me.zhanghai.android.files.viewer.audio.MiniPlayer
import me.zhanghai.android.files.viewer.audio.MusicLauncherActivity
import me.zhanghai.android.files.viewer.audio.miniPlayerSpace
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.shareFiles
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.ai.CommandSheetFragment
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.apps.AppsActivity
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.design.FileActionSheet
import me.zhanghai.android.files.design.fileActionIcon
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.navigation.EditBookmarkDirectoryDialogActivity
import me.zhanghai.android.files.navigation.EditBookmarkDirectoryDialogFragment
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.ConfirmDeleteFilesDialogFragment
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.RenameFileDialogFragment
import me.zhanghai.android.files.filelist.fileItemSetOf
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.fileproperties.FilePropertiesDialogFragment
import me.zhanghai.android.files.gallery.GalleryActivity
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.navigation.NavigationFragment
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.ui.DrawerLayoutOnBackPressedCallback
import me.zhanghai.android.files.util.addOnBackPressedCallback
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.ui.setGlassAmount
import me.zhanghai.android.files.ui.setUpGlass
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDimensionPixelSizeByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.showOnce
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.util.supportsExternalStorageManager
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.VaultActivity
import me.zhanghai.android.files.util.viewModels
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity
import me.zhanghai.android.files.viewer.video.VideoLauncherActivity

class HomeFragment : Fragment(), ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener, NavigationFragment.Listener,
    ConfirmDeleteFilesDialogFragment.Listener, RenameFileDialogFragment.Listener {
    private lateinit var recentAdapter: RecentFileAdapter
    private lateinit var tileAdapter: TileAdapter
    private lateinit var storageAdapter: StorageAdapter
    private lateinit var quickAccessAdapter: QuickAccessAdapter

    private val viewModel by viewModels { { HomeViewModel(requireActivity().application) } }
    private var _binding: HomeFragmentBinding? = null
    private val binding get() = _binding!!
    private lateinit var menu: Menu
    private var pendingTransfer: Pair<Boolean, Path>? = null
    private var quickAccessRemovalMessage: Snackbar? = null

    private val allFilesAccessLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onStorageAccessResult() }
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onStorageAccessResult() }
    private val transferTargetLauncher = registerForActivityResult(
        FileListActivity.OpenDirectoryContract()
    ) { target ->
        val (copy, path) = pendingTransfer ?: return@registerForActivityResult
        pendingTransfer = null
        target ?: return@registerForActivityResult
        if (copy) FileJobService.copy(listOf(path), target, requireContext())
        else FileJobService.move(listOf(path), target, requireContext())
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val transferPath = state?.getString(STATE_TRANSFER_PATH)
        if (transferPath != null) {
            pendingTransfer = state.getBoolean(STATE_TRANSFER_COPY) to Paths.get(URI.create(transferPath))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingTransfer?.let { (copy, path) ->
            outState.putBoolean(STATE_TRANSFER_COPY, copy)
            outState.putString(STATE_TRANSFER_PATH, path.toUri().toString())
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        _binding = HomeFragmentBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, state: Bundle?) {
        bindFileSharing()
        recentAdapter = RecentFileAdapter(
            onClick = { file ->
                startActivitySafe(
                    OpenFileActivity.createOwnIntent(file.path, recentMimeType(file.path, file.mimeType))
                )
            },
            onLongClick = ::showRecentFileMenu
        )
        binding.recentList.apply {
            adapter = recentAdapter
            isNestedScrollingEnabled = false
            // No centring snap: it kept the first and last file half outside the row. The row scrolls freely under
            // its padding, so the first file starts at the padding and the last ends there.
            clipToPadding = false
            if (Settings.isNewDesign) addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) view.post {
                    if (_binding?.recentList === view) recentAdapter.notifyDataSetChanged()
                }
            }
        }
        tileAdapter = TileAdapter()
        binding.categoryList.apply {
            adapter = tileAdapter
            isNestedScrollingEnabled = false
        }
        binding.vaultIcon.setTintedCircleIcon(R.drawable.lock_icon_white_24dp, R.color.home_vault)
        binding.vaultCard.setOnClickListener {
            startActivity(Intent(requireContext(), VaultActivity::class.java))
        }
        // Backup moved to the settings and stays in the side menu (#245); the tile keeps its blue.
        binding.cloudIcon.setTintedCircleIcon(R.drawable.cloud_icon_white_24dp, R.color.home_backup)
        binding.cloudCard.setOnClickListener {
            if (childFragmentManager.findFragmentByTag(CloudAppsSheet.TAG) == null) {
                CloudAppsSheet().show(childFragmentManager, CloudAppsSheet.TAG)
            }
        }
        storageAdapter = StorageAdapter(::analyze, ::openStorage)
        if (Settings.isNewDesign) {
            goldenHome = GoldenHome(binding, ::openStorage, ::analyze)
            // Light for the glass of the tiles to let through. On the window, so that it reaches under the system
            // bars and past the side margins; the search bar blurs it with the content.
            requireActivity().window.setBackgroundDrawable(AmbientDrawable(requireContext()))
        }
        binding.storageList.apply { adapter = storageAdapter; isNestedScrollingEnabled = false }
        quickAccessAdapter = QuickAccessAdapter(
            onClick = { startActivity(FileListActivity.createViewIntent(it.path)) },
            onLongClick = ::showQuickAccessMenu
        )
        binding.quickAccessList.apply { adapter = quickAccessAdapter; isNestedScrollingEnabled = false }
        applyHomeLayout()
        binding.searchCard.setOnClickListener { startActivity(FileListActivity.createSearchIntent()) }
        // Opt-in by design: nothing is downloaded or loaded until the user starts the setup in the sheet.
        binding.assistantButton.isVisible = true
        binding.assistantButton.setOnClickListener {
            CommandSheetFragment().show(childFragmentManager, CommandSheetFragment.TAG)
        }
        setUpMiniPlayer()
        setUpGlassToolbar()
        // The same side menu as in the file list; its storages and folders open there.
        val navigationFragment = childFragmentManager.findFragmentById(R.id.navigationFragment)
            as NavigationFragment? ?: NavigationFragment().also {
                childFragmentManager.commit { add(R.id.navigationFragment, it) }
            }
        navigationFragment.listener = this
        addOnBackPressedCallback(DrawerLayoutOnBackPressedCallback(binding.drawerLayout))
        binding.menuButton.setOnClickListener { binding.drawerLayout.openDrawer(GravityCompat.START) }
        val popupMenu = PopupMenu(
            requireContext(), binding.moreButton, Gravity.END,
            androidx.appcompat.R.attr.actionOverflowMenuStyle, 0
        )
        popupMenu.inflate(R.menu.home)
        menu = popupMenu.menu
        menu.findItem(R.id.action_colour_world).isVisible = Settings.isNewDesign
        binding.moreButton.setOnClickListener { popupMenu.show() }
        popupMenu.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_recent_grid -> Settings.HOME_RECENT_VIEW.putValue(RECENT_VIEW_GRID)
                R.id.action_recent_row -> Settings.HOME_RECENT_VIEW.putValue(RECENT_VIEW_ROW)
                R.id.action_recent_hidden -> Settings.HOME_RECENT_VIEW.putValue(RECENT_VIEW_HIDDEN)
                R.id.action_customize -> HomeCustomizeDialogFragment().showOnce(this)
                R.id.action_show_hidden_files -> {
                    Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(!it.isChecked)
                    viewModel.reload()
                }
                R.id.action_show_quick_access ->
                    Settings.HOME_SHOW_QUICK_ACCESS.putValue(!it.isChecked)
                R.id.action_refresh -> {
                    binding.swipeRefreshLayout.isRefreshing = true
                    replayBars = true
                    viewModel.reload()
                }
                R.id.action_colour_world -> ColourWorldSheet.show(requireContext())
                R.id.action_settings -> startActivity(SettingsActivity::class.createIntent())
                R.id.action_legal -> startActivity(LegalActivity::class.createIntent())
                else -> return@setOnMenuItemClickListener false
            }
            updateMenu()
            true
        }
        Settings.HOME_RECENT_VIEW.observe(viewLifecycleOwner) { view ->
            val isRow = view == RECENT_VIEW_ROW
            if (recentAdapter.isRow != isRow || binding.recentList.layoutManager == null) {
                val recentColumns = homeRecentColumns(homeWidthDp(), Settings.isNewDesign)
                recentAdapter.columns = recentColumns
                binding.recentList.layoutManager = if (isRow) {
                    LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
                } else {
                    GridLayoutManager(requireContext(), recentColumns)
                }
                recentAdapter.isRow = isRow
                updateRecentItems()
            }
            val isVisible = view != RECENT_VIEW_HIDDEN
            binding.recentTitle.isVisible = isVisible
            binding.recentList.isVisible = isVisible
            updateRecentEmpty()
            applySections()
            updateMenu()
        }
        Settings.HOME_SECTION_ORDER.observe(viewLifecycleOwner) { applySections() }
        Settings.HOME_HIDDEN_SECTIONS.observe(viewLifecycleOwner) { applySections() }
        for (tiles in listOf(Settings.HOME_HIDDEN_TILES, Settings.HOME_EXTRA_TILES)) {
            tiles.observe(viewLifecycleOwner) {
                viewModel.state.value?.let(::updateTiles)
                applyHomeLayout()
            }
        }
        Settings.HOME_SHOW_QUICK_ACCESS.observe(viewLifecycleOwner) {
            binding.quickAccessTitle.isVisible = it
            binding.quickAccessList.isVisible = it
            applySections()
            updateMenu()
        }
        binding.permissionButton.setOnClickListener { requestStorageAccess() }
        // The home screen updates itself (onStart, onResume); pulling down is only for when someone means it.
        binding.swipeRefreshLayout.useDeliberatePull((PULL_TRIGGER_DP * resources.displayMetrics.density).toInt())
        binding.swipeRefreshLayout.setOnRefreshListener {
            replayBars = true
            viewModel.reload()
        }
        // USB/SD attach or detach while Home is visible; the first emission is the current state (onResume loads).
        var seenVolumes = false
        StorageVolumeListLiveData.observe(viewLifecycleOwner) {
            if (seenVolumes && hasStorageAccess()) viewModel.reload() else seenVolumes = true
        }
        viewModel.quickAccessRemoval.observe(viewLifecycleOwner) { offer ->
            if (offer != null) showQuickAccessRemoved(offer) else quickAccessRemovalMessage?.dismiss()
        }
        viewModel.state.observe(viewLifecycleOwner) { homeState ->
            updateRecentItems()
            updateTiles(homeState)
            quickAccessAdapter.items = homeState.quickAccess
            applyHomeLayout()
            updateRecentEmpty()
            // Only a pull (or the menu entry) shows the pictogram; updates on their own stay silent.
            if (!homeState.isLoading) binding.swipeRefreshLayout.finishRefreshing()
            // After a pull to refresh the storage bars grow in again, also when the numbers did not change.
            if (replayBars && !homeState.isLoading) {
                replayBars = false
                binding.storageList.post { replayStorageBars() }
            }
        }
    }

    private fun showQuickAccessMenu(anchor: View, item: QuickAccessItem) {
        val position = binding.quickAccessList.getChildAdapterPosition(anchor)
        if (quickAccessAdapter.items.getOrNull(position)?.path != item.path) return
        if (!QuickAccessRemoval.isThere(item)) return
        val context = requireContext()
        PopupMenu(context, anchor, Gravity.END).apply {
            inflate(R.menu.home_quick_access)
            QuickAccessRemoval.configureMenu(menu, item)
            setOnMenuItemClickListener { menuItem -> onQuickAccessAction(menuItem.itemId, item) }
            if (Settings.isNewDesign) {
                FileActionSheet.show(
                    context, item.name, item.path.toString(), menu,
                    bindPreview = {
                        it.setTintedCircleIcon(item.iconRes, quickAccessColor(item.iconRes))
                        it.bindFolderIcon(
                            item.path, Settings.isNewDesign || item.iconRes == R.drawable.directory_icon_white_24dp,
                            it.imageTintList
                        )
                    },
                    actionIcon = {
                        when (it.itemId) {
                            R.id.action_open -> R.drawable.directory_line_icon_24dp
                            else -> fileActionIcon(it)
                        }
                    }
                ) { menu.performIdentifierAction(it, 0) }
            } else {
                show()
            }
        }
    }

    private fun onQuickAccessAction(action: Int, item: QuickAccessItem): Boolean {
        when (action) {
            R.id.action_open -> startActivity(FileListActivity.createViewIntent(item.path))
            R.id.action_rename -> {
                val bookmark = (item.kind as? QuickAccessKind.Bookmark)?.directory ?: return false
                startActivitySafe(
                    EditBookmarkDirectoryDialogActivity::class.createIntent()
                        .putArgs(EditBookmarkDirectoryDialogFragment.Args(bookmark))
                )
            }
            R.id.action_remove_from_quick_access -> viewModel.removeQuickAccess(item)
            else -> return false
        }
        return true
    }

    private fun showQuickAccessRemoved(offer: HomeViewModel.QuickAccessRemovalOffer) {
        quickAccessRemovalMessage?.dismiss()
        quickAccessRemovalMessage = Snackbar.make(
            binding.root, getString(R.string.home_quick_access_removed, offer.name), QUICK_ACCESS_REMOVAL_MILLIS
        ).setAction(R.string.trash_undo_action) { viewModel.undoQuickAccessRemoval(offer.undo) }
            // That the folder stays is the important half: it must not end in dots.
            .setTextMaxLines(5)
            .addCallback(object : Snackbar.Callback() {
                override fun onDismissed(snackbar: Snackbar, event: Int) {
                    // Only when the time is over or it is swiped away. Turned, the new screen shows the same offer again
                    // and pushes this message out (consecutive): the offer must stay.
                    if (event == DISMISS_EVENT_TIMEOUT || event == DISMISS_EVENT_SWIPE) {
                        viewModel.dismissQuickAccessRemoval(offer.undo)
                    }
                }
            })
            .also { it.show() }
    }

    private fun showRecentFileMenu(anchor: View, recent: RecentFile) {
        viewLifecycleOwner.lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { recent.path.loadFileItem() }.getOrNull()
            }
            if (!isAdded || !ViewCompat.isAttachedToWindow(anchor)) return@launch
            val position = binding.recentList.getChildAdapterPosition(anchor)
            val boundPath = recentAdapter.items.getOrNull(position)?.path
            if (!recentAnchorMatches(recent.path, boundPath)) return@launch
            if (file == null) return@launch showToast(R.string.file_open_unavailable)
            PopupMenu(requireContext(), anchor, Gravity.END).apply {
                inflate(R.menu.home_recent_file)
                menu.findItem(R.id.action_move_to).isVisible = !file.path.fileSystem.isReadOnly
                menu.findItem(R.id.action_rename).isVisible = !file.path.fileSystem.isReadOnly
                menu.findItem(R.id.action_delete).isVisible = !file.path.fileSystem.isReadOnly
                setOnMenuItemClickListener { item -> onRecentFileAction(item.itemId, file) }
                show()
            }
        }
    }

    private fun onRecentFileAction(action: Int, file: FileItem): Boolean {
        when (action) {
            R.id.action_show_in_folder -> showInFolder(file.path)
            R.id.action_open_with -> startActivitySafe(
                file.path.createOpenIntent(file.mimeType)
                    .withChooser()
            )
            R.id.action_share -> shareFiles(listOf(file.path), listOf(file.mimeType))
            R.id.action_copy_to, R.id.action_move_to -> {
                pendingTransfer = (action == R.id.action_copy_to) to file.path
                transferTargetLauncher.launch(file.path.parent)
            }
            R.id.action_rename -> {
                RenameFileDialogFragment.show(file, this)
            }
            R.id.action_delete -> ConfirmDeleteFilesDialogFragment.show(fileItemSetOf(file), this)
            R.id.action_properties -> FilePropertiesDialogFragment.show(file, this)
            else -> return false
        }
        return true
    }

    private fun showInFolder(path: Path) {
        startActivitySafe(FileListActivity.createShowInFolderIntent(path))
    }

    override fun deleteFiles(files: me.zhanghai.android.files.filelist.FileItemSet, permanently: Boolean) {
        FileJobService.delete(files.map { it.path }, requireContext(), permanently)
    }

    // FileJobService resolves rename conflicts off the main thread.
    override fun hasFileWithName(name: String): Boolean = false

    override fun renameFile(file: FileItem, newName: String) {
        FileJobService.rename(file.path, newName, requireContext())
    }

    private var replayBars = false
    private var stoppedBefore = false
    private var reloadedOnStart = false

    private fun holdStorageBars() {
        val binding = _binding ?: return
        goldenHome?.bars?.forEach { it.hold() }
        binding.storageList.children.forEach {
            it.findViewById<me.zhanghai.android.files.analysis.StackedBarView>(R.id.usageBar)?.hold()
        }
    }

    private fun replayStorageBars() {
        val binding = _binding ?: return
        goldenHome?.bars?.forEach { it.replay() }
        binding.storageList.children.forEach {
            it.findViewById<me.zhanghai.android.files.analysis.StackedBarView>(R.id.usageBar)?.replay()
        }
    }

    // The content scrolls under the search bar, at the top or (Settings > Appearance) at the bottom within thumb
    // reach. Android 12+ blurs it; older versions get a solid bar.
    /**
     * Classic: from the page's solid colour to glass. Over the light of the new design a bar in the page's colour
     * would stand there as a box, so at rest it is clear and only gets its tint once content is under it.
     */
    private fun setBarGlass(@ColorInt barColor: Int, amount: Float) {
        if (goldenHome == null) {
            binding.toolbarBlur.setGlassAmount(barColor, amount)
            return
        }
        val blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val tint = ColorUtils.setAlphaComponent(barColor, ((if (blurs) 0x99 else 0xF2) * amount).roundToInt())
        if (blurs) {
            // Even without a tint the blurred copy of the light is not quite the light itself: off at rest.
            binding.toolbarBlur.setBlurEnabled(amount > 0f)
            binding.toolbarBlur.setOverlayColor(tint)
        } else {
            binding.toolbarBlur.setBackgroundColor(tint)
        }
    }

    private fun setUpGlassToolbar() {
        val context = requireContext()
        // Exactly the page colour: at rest there is no seam; glass and hairline show once content is under the bar.
        val barColor = context.getColorByAttr(android.R.attr.colorBackground)
        binding.toolbarBlur.setUpGlass(binding.blurTarget, barColor, requireActivity())
        binding.statusScrim.setBackgroundColor(ColorUtils.setAlphaComponent(barColor, 0xE6))
        binding.toolbarBlur.addOnLayoutChangeListener { bar, _, _, _, _, _, _, _, _ ->
            binding.toolbarEdge.translationY = (if (headerAtBottom) -bar.height else bar.height).toFloat()
        }
        // Glass, edge and hairline appear over the first 21 dp of content under the bar: flat at rest, layered in
        // motion. The status bar scrim of the bottom position follows the scrolled distance the same way.
        val edgeDistance = resources.getDimension(R.dimen.phi_21)
        setBarGlass(barColor, 0f)
        updateGlass = {
            val scroll = binding.scrollView
            val range = scroll.getChildAt(0).height + scroll.paddingTop + scroll.paddingBottom - scroll.height
            val amount = homeHeaderGlassAmount(headerAtBottom, scroll.scrollY, range, edgeDistance)
            binding.toolbarEdge.alpha = amount
            setBarGlass(barColor, amount)
            binding.statusScrim.alpha = homeHeaderGlassAmount(false, scroll.scrollY, range, edgeDistance)
        }
        binding.scrollView.setOnScrollChangeListener { _, _, _, _, _ -> updateGlass() }
        // At the bottom the bar turns to glass as soon as the page is taller than the screen, before any scrolling.
        binding.scrollView.getChildAt(0).addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGlass() }
        val scrollPaddingBottom = binding.scrollView.paddingBottom
        val refreshDistance = binding.swipeRefreshLayout.progressViewEndOffset
        lastInsets = null
        applyInsets = { windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // A camera at one side (a tablet upright) must not push everything out of the middle.
            val side = maxOf(insets.left, insets.right)
            val (left, right) = if (goldenHome != null) side to side else insets.left to insets.right
            binding.content.updatePadding(left = left, right = right)
            if (goldenHome != null) recentAdapter.sideInsets = left + right
            val searchLayoutParams = binding.searchCard.layoutParams as ViewGroup.MarginLayoutParams
            val barHeight = searchLayoutParams.height + searchLayoutParams.topMargin + searchLayoutParams.bottomMargin
            if (headerAtBottom) {
                // Above the navigation bar, and above the keyboard should one ever open on this screen.
                val ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom
                binding.toolbarBlur.updatePadding(top = 0, bottom = maxOf(insets.bottom, ime))
                binding.statusScrim.updateLayoutParams { height = insets.top }
            } else {
                binding.toolbarBlur.updatePadding(top = insets.top, bottom = 0)
            }
            val (top, bottom) = homeScrollPadding(headerAtBottom, insets.top, insets.bottom, barHeight, scrollPaddingBottom)
            binding.scrollView.updatePadding(top = top, bottom = bottom + miniSpace)
            clipScrollAboveMini()
            // Above the navigation bar and, with the search bar at the bottom, above that too.
            val miniParams = binding.miniPlayer.root.layoutParams as FrameLayout.LayoutParams
            val gutter = requireContext().getDimensionPixelSizeByAttr(R.attr.ordoGutter)
            val lift = miniBaseBottom + insets.bottom + if (headerAtBottom) barHeight else 0
            if (miniParams.bottomMargin != lift || miniParams.marginStart != gutter) {
                miniParams.bottomMargin = lift
                miniParams.marginStart = gutter
                miniParams.marginEnd = gutter
                binding.miniPlayer.root.layoutParams = miniParams
            }
            binding.swipeRefreshLayout.setProgressViewOffset(true, top, top + refreshDistance)
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.content) { _, windowInsets ->
            lastInsets = windowInsets
            applyInsets(windowInsets)
            windowInsets
        }
        Settings.HOME_HEADER_POSITION.observe(viewLifecycleOwner) {
            applyHeaderPosition(it == HEADER_POSITION_BOTTOM, barColor)
        }
    }

    // What plays now: the bar below the content, and the room it takes there.
    private var miniPlayer: MiniPlayer? = null
    private var miniBaseBottom = 0
    private var miniSpace = 0

    private fun setUpMiniPlayer() {
        val mini = binding.miniPlayer.root
        miniBaseBottom = (mini.layoutParams as FrameLayout.LayoutParams).bottomMargin
        miniPlayer = MiniPlayer(requireContext(), viewLifecycleOwner.lifecycleScope, binding.miniPlayer, closable = true,
            onChanged = { updateMiniSpace() })
        mini.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMiniSpace() }
        binding.scrollView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clipScrollAboveMini() }
    }

    // With the bar showing, the content ends above it: nothing peeks out between the bar and the screen edge. The top
    // stays unclipped, the glass toolbar needs the content behind it.
    private fun clipScrollAboveMini() {
        val scroll = _binding?.scrollView ?: return
        scroll.clipBounds = if (miniSpace > 0 && scroll.height > 0) {
            android.graphics.Rect(0, 0, scroll.width, scroll.height - scroll.paddingBottom)
        } else null
    }

    private fun updateMiniSpace() {
        val mini = _binding?.miniPlayer?.root ?: return
        val params = mini.layoutParams as ViewGroup.MarginLayoutParams
        val space = miniPlayerSpace(mini.isVisible, mini.height, params.topMargin, miniBaseBottom)
        if (space == miniSpace) return
        miniSpace = space
        lastInsets?.let(applyInsets)
    }

    private var headerAtBottom = false
    private var updateGlass: () -> Unit = {}
    private var applyInsets: (WindowInsetsCompat) -> Unit = {}
    private var lastInsets: WindowInsetsCompat? = null

    // Applied right away when the setting changes, also on the way back from the settings: no restart.
    private fun applyHeaderPosition(atBottom: Boolean, barColor: Int) {
        headerAtBottom = atBottom
        val gravity = if (atBottom) Gravity.BOTTOM else Gravity.TOP
        (binding.toolbarBlur.layoutParams as FrameLayout.LayoutParams).gravity = gravity
        (binding.toolbarEdge.layoutParams as FrameLayout.LayoutParams).gravity = gravity
        binding.statusScrim.isVisible = atBottom
        val hairline = ColorUtils.setAlphaComponent(
            requireContext().getColorByAttr(android.R.attr.textColorPrimary), 0x1F
        )
        binding.toolbarEdge.background = LayerDrawable(arrayOf(
            GradientDrawable(
                if (atBottom) GradientDrawable.Orientation.BOTTOM_TOP else GradientDrawable.Orientation.TOP_BOTTOM,
                // Almost the page colour right at the bar: content dissolves before it reaches the search field.
                intArrayOf(
                    ColorUtils.setAlphaComponent(barColor, 0xE6), ColorUtils.setAlphaComponent(barColor, 0x80),
                    android.graphics.Color.TRANSPARENT
                )
            ),
            GradientDrawable().apply { setColor(hairline) }
        )).apply {
            setLayerHeight(1, (resources.displayMetrics.density).toInt().coerceAtLeast(1))
            setLayerGravity(1, gravity)
        }
        binding.toolbarBlur.requestLayout()
        binding.toolbarEdge.requestLayout()
        // Padding follows the new side at once, not only with the next inset dispatch.
        lastInsets?.let(applyInsets)
        ViewCompat.requestApplyInsets(binding.content)
        binding.scrollView.post { if (_binding != null) updateGlass() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        _binding ?: return
        applyHomeLayout()
        if (!recentAdapter.isRow) updateRecentItems()
    }

    private fun homeWidthDp(): Int =
        (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()

    private fun homeHeightDp(): Int =
        (resources.displayMetrics.heightPixels / resources.displayMetrics.density).toInt()

    // Runs on every state update, so it only touches a list whose column count really changed: a new layout
    // manager rebuilds all item views, which would restart the storage bars and flicker.
    private fun applyHomeLayout() {
        val widthDp = homeWidthDp()
        val fontScale = resources.configuration.fontScale
        val categoryColumns = if (goldenHome != null) {
            homeGoldenColumns(tileAdapter.itemCount, widthDp, fontScale)
        } else {
            homeCategoryColumns(widthDp, fontScale)
        }
        if (tileAdapter.columns != categoryColumns) {
            tileAdapter.columns = categoryColumns
            binding.categoryList.layoutManager = tileAdapter.createLayoutManager(requireContext())
        }
        val recentColumns = homeRecentColumns(widthDp, Settings.isNewDesign)
        recentAdapter.nameLines = homeRecentNameLines(widthDp, Settings.isNewDesign)
        if (recentAdapter.columns != recentColumns) {
            recentAdapter.columns = recentColumns
            if (!recentAdapter.isRow) {
                binding.recentList.layoutManager = GridLayoutManager(requireContext(), recentColumns)
                updateRecentItems()
            }
        }
        binding.storageList.setColumns(homeStorageColumns(widthDp, storageAdapter.itemCount))
        binding.quickAccessList.setColumns(
            if (goldenHome != null) homeGoldenColumns(quickAccessAdapter.itemCount, widthDp, fontScale)
            else homeQuickAccessColumns(widthDp)
        )
    }

    // The sections in the order the user chose, without the hidden ones (#491); the note about missing access
    // always stays first.
    private fun applySections() {
        val views = mapOf(
            HomeSection.RECENT to binding.recentSection, HomeSection.CATEGORIES to binding.categorySection,
            HomeSection.STORAGE to binding.storageSection, HomeSection.QUICK_ACCESS to binding.quickAccessSection
        )
        val order = homeSectionOrder(Settings.HOME_SECTION_ORDER.valueCompat).map(views::getValue)
        val parent = binding.recentSection.parent as ViewGroup
        // Only a new order moves them: a list that is taken out and put back lays out again and flickers.
        if (parent.children.filter { it in order }.toList() != order) {
            order.forEach(parent::removeView)
            order.forEach(parent::addView)
        }
        for ((section, view) in views) view.isVisible = section.isShown
    }

    private fun RecyclerView.setColumns(columns: Int) {
        val manager = layoutManager
        val current = (manager as? GridLayoutManager)?.spanCount ?: if (manager != null) 1 else 0
        if (current == columns) return
        layoutManager = if (columns == 1) LinearLayoutManager(context) else GridLayoutManager(context, columns)
    }

    private fun updateRecentItems() {
        val files = viewModel.state.value?.recentFiles ?: return
        recentAdapter.items = if (recentAdapter.isRow) {
            files
        } else {
            files.take(homeRecentGridRows(homeHeightDp(), Settings.isNewDesign, resources.configuration.fontScale) * recentAdapter.columns)
        }
    }

    private fun updateRecentEmpty() {
        val state = viewModel.state.value ?: return
        binding.recentEmpty.isVisible = Settings.HOME_RECENT_VIEW.valueCompat != RECENT_VIEW_HIDDEN &&
            !state.isLoading && state.recentFiles.isEmpty()
    }

    private fun updateMenu() {
        menu.findItem(
            when (Settings.HOME_RECENT_VIEW.valueCompat) {
                RECENT_VIEW_ROW -> R.id.action_recent_row
                RECENT_VIEW_HIDDEN -> R.id.action_recent_hidden
                else -> R.id.action_recent_grid
            }
        ).isChecked = true
        menu.findItem(R.id.action_show_hidden_files).isChecked =
            Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        menu.findItem(R.id.action_show_quick_access).isChecked =
            Settings.HOME_SHOW_QUICK_ACCESS.valueCompat
    }

    private var goldenHome: GoldenHome? = null

    private fun updateTiles(state: HomeState) {
        val tiles = createTiles(state)
        // Vault and cloud are tiles to hide like the others; without both, their row is gone.
        val hidden = Settings.HOME_HIDDEN_TILES.valueCompat
        binding.vaultCard.isVisible = HomeTiles.VAULT !in hidden
        binding.cloudCard.isVisible = HomeTiles.CLOUD !in hidden
        binding.toolCards.isVisible = binding.vaultCard.isVisible || binding.cloudCard.isVisible
        val golden = goldenHome
        if (golden == null) {
            tileAdapter.items = tiles
            storageAdapter.items = state.storages
            return
        }
        tileAdapter.items = golden.arrange(
            tiles,
            listOfNotNull(
                HomeTile(
                    R.drawable.lock_icon_white_24dp, R.string.navigation_vault, R.color.home_vault,
                    getString(R.string.home_vault_summary_short)
                ) { binding.vaultCard.performClick() }.takeIf { binding.vaultCard.isVisible },
                HomeTile(
                    R.drawable.cloud_icon_white_24dp, R.string.home_cloud, R.color.home_backup,
                    getString(R.string.home_cloud_summary_short)
                ) { binding.cloudCard.performClick() }.takeIf { binding.cloudCard.isVisible }
            )
        )
        golden.bindStorages(state)
    }

    private fun openStorage(storage: StorageSummary) = startActivity(FileListActivity.createViewIntent(storage.path))

    private fun analyze(storage: StorageSummary) =
        startActivity(AnalysisActivity.createIntent(requireContext(), storage.path.toString()))

    private fun createTiles(state: HomeState): List<HomeTile> {
        val context = requireContext()
        fun summary(count: Int, size: Long): String {
            val sizeText = size.asFileSize().formatHumanReadable(context)
            return context.getQuantityString(R.plurals.home_category_summary, count, count, sizeText)
        }
        val hidden = Settings.HOME_HIDDEN_TILES.valueCompat
        val extra = Settings.HOME_EXTRA_TILES.valueCompat
        val categoryTiles = state.categories.filter { it.category.name !in hidden }.map { summary ->
            HomeTile(
                summary.category.iconRes, summary.category.titleRes, summary.category.colorRes,
                summary(summary.count.toInt(), summary.size)
            ) {
                // Songs and videos too open in their own app in the new design; its menu leads on to the list of files.
                val app = when (summary.category) {
                    HomeCategory.IMAGES -> GalleryActivity::class.java
                    HomeCategory.AUDIO -> MusicLauncherActivity::class.java.takeIf { Settings.isNewDesign }
                    HomeCategory.VIDEOS -> VideoLauncherActivity::class.java.takeIf { Settings.isNewDesign }
                    else -> null
                }
                startActivity(app?.let { Intent(context, it) } ?: FileListActivity.createCategoryIntent(summary.category))
            }
        }
        // Sign and name are the ones the tile choice lists (HomeTiles.SIGNS).
        fun tile(key: String, summary: String?, shortTitleRes: Int? = null, onClick: () -> Unit): HomeTile? {
            if (!HomeTiles.isShown(key, hidden, extra)) return null
            val sign = HomeTiles.sign(key)
            return HomeTile(
                HomeTiles.iconRes(context, key), shortTitleRes ?: sign.titleRes, sign.colorRes, summary,
                getString(sign.titleRes).takeIf { shortTitleRes != null }, onClick
            )
        }
        return categoryTiles + listOfNotNull(
            state.screenshotDirectory?.let { path ->
                tile(HomeTiles.SCREENSHOTS, summary(state.screenshotCount.toInt(), state.screenshotSize)) {
                    startActivity(FileListActivity.createViewIntent(path))
                }
            },
            tile(
                HomeTiles.APPS, state.appCount?.let { context.getQuantityString(R.plurals.home_apps_summary, it, it) }
            ) { startActivity(Intent(context, AppsActivity::class.java)) },
            tile(HomeTiles.TRASH, state.trashCount?.let { summary(it, state.trashSize) }) {
                startActivity(Intent(context, TrashActivity::class.java))
            },
            tile(HomeTiles.FTP, null) { startActivity(FtpServerActivity::class.createIntent()) },
            // A tile's title has one line, and "Storage analysis" is too long for it on a phone (measured at
            // 360 dp, HomeTileZoomTest): shortened, with the storage in the line below; TalkBack reads the name.
            tile(HomeTiles.ANALYSIS, getString(R.string.home_storage), R.string.home_tile_analysis_short) {
                @Suppress("DEPRECATION")
                startActivity(
                    AnalysisActivity.createIntent(context, Environment.getExternalStorageDirectory().absolutePath)
                )
            },
            tile(HomeTiles.TEXT, null) { startActivity(TextLauncherActivity::class.createIntent()) },
            tile(HomeTiles.PDF, null) { startActivity(PdfLauncherActivity::class.createIntent()) }
        )
    }

    override fun onStart() {
        super.onStart()
        miniPlayer?.start()
        viewModel.watchChanges(hasStorageAccess())
        // Android 7 to 9 in split screen: the pane without focus is started but not resumed, so the reload in
        // onResume would wait for a tap and changes made while it was stopped (e.g. screen off) would not show.
        if (stoppedBefore && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && requireActivity().isInMultiWindowMode &&
            hasStorageAccess()) {
            viewModel.reload()
            reloadedOnStart = true
        }
    }

    override fun onStop() {
        super.onStop()
        miniPlayer?.stop()
        viewModel.watchChanges(false)
        stoppedBefore = true
        reloadedOnStart = false
        // In the view model: a landscape phone sent home turns portrait, so the screen is rebuilt while away.
        if (!requireActivity().isChangingConfigurations) viewModel.hidden = true
    }

    override fun onResume() {
        super.onResume()
        binding.permissionCard.isVisible = !hasStorageAccess()
        if (!hasStorageAccess()) viewModel.clear()
        // Coming back to the home screen (from another screen or from outside the app) grows the storage bars in
        // again. They are emptied right here, before the first frame, and start together once the reload below
        // is done and the screen is visible. Starting them here would run the animation behind the old screen: a
        // bar whose numbers did not change (the SD card) would already be full when the home screen appears.
        // The first resume needs no reload: the view model loads when it is created, and twice in parallel would
        // fight over MediaStore and FUSE. A permission just granted reloads in onStorageAccessResult().
        // A pane that already reloaded in onStart (split screen, Android 7 to 9) and now gets the focus has it.
        if (viewModel.hidden && hasStorageAccess() && !reloadedOnStart) {
            holdStorageBars()
            replayBars = true
            viewModel.reload()
        }
        viewModel.hidden = false
        reloadedOnStart = false
        me.zhanghai.android.files.crash.CrashReports.offer(this)
        // Also here, for whoever uses Ordo for pictures, music and films and never opens a folder. Above what stands
        // at the bottom: the mini player, or the search bar when it is down there.
        RateOrdo.showHintIfDue(this, binding.content) {
            binding.miniPlayer.root.takeIf { it.isVisible } ?: binding.toolbarBlur.takeIf { headerAtBottom }
        }
    }

    private fun hasStorageAccess(): Boolean =
        if (Environment::class.supportsExternalStorageManager()) Environment.isExternalStorageManager()
        else requireContext().checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestStorageAccess() {
        if (Environment::class.supportsExternalStorageManager()) {
            ShowRequestAllFilesAccessRationaleDialogFragment.show(this)
        } else {
            ShowRequestStoragePermissionRationaleDialogFragment.show(this)
        }
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            allFilesAccessLauncher.launch(
                Environment::class.createManageAppAllFilesAccessPermissionIntent(requireContext().packageName)
            )
        }
    }

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            storagePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    // Nothing in the side menu is the current place: the home screen is not a folder.
    override val currentPath: Path?
        get() = null

    override fun navigateTo(path: Path) {
        startActivity(FileListActivity.createViewIntent(path))
    }

    override fun navigateToRoot(path: Path) {
        navigateTo(path)
    }

    override fun navigateToDefaultRoot() {}

    override fun observeCurrentPath(owner: LifecycleOwner, observer: (Path) -> Unit) {}

    override fun closeNavigationDrawer() {
        binding.drawerLayout.closeDrawer(GravityCompat.START)
    }

    private fun onStorageAccessResult() {
        binding.permissionCard.isVisible = !hasStorageAccess()
        if (hasStorageAccess()) viewModel.reload()
        // Android 7 to 10 only pause the screen for the permission dialog: onStart does not run again.
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.watchChanges(hasStorageAccess())
    }

    override fun onDestroyView() {
        quickAccessRemovalMessage?.dismiss()
        quickAccessRemovalMessage = null
        super.onDestroyView()
        miniPlayer = null
        goldenHome = null
        _binding = null
    }

    companion object {

        private const val RECENT_VIEW_GRID = "grid"
        private const val RECENT_VIEW_ROW = "row"
        const val RECENT_VIEW_HIDDEN = "hidden"
        private const val HEADER_POSITION_BOTTOM = "bottom"
        private const val STATE_TRANSFER_COPY = "recentTransferCopy"
        private const val STATE_TRANSFER_PATH = "recentTransferPath"
        // Finger travel before letting go refreshes; the stock 64 dp fired by accident while scrolling.
        private const val PULL_TRIGGER_DP = 120
        // Long enough to reach the action, like the undo of the trash.
        private const val QUICK_ACCESS_REMOVAL_MILLIS = 6000
    }
}
