/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filelist

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.annotation.SuppressLint
import android.os.Bundle
import android.os.TransactionTooLargeException
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.graphics.Rect
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.ViewGroup
import android.widget.EditText
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.menu.MenuBuilder
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.file.documentTreeUri
import me.zhanghai.android.files.storage.DocumentTree
import me.zhanghai.android.files.storage.Storages
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.storage.VolumeAccessRequiredException
import me.zhanghai.android.files.vault.fileShortcutId
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.GravityCompat
import androidx.core.view.MenuItemCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.lifecycle.LifecycleOwner
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.design.FolderDrawable
import me.zhanghai.android.files.design.FolderLook
import me.zhanghai.android.files.design.GoldenHeader
import me.zhanghai.android.files.design.ViewSortSheet
import me.zhanghai.android.files.design.drawToTheEdge
import me.zhanghai.android.files.design.fileActionIcon
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.trash.bind
import me.zhanghai.android.files.trash.UNDO_DURATION_MILLIS
import com.leinardi.android.speeddial.SpeedDialView
import eightbitlab.com.blurview.BlurView
import java.io.IOException
import java8.nio.file.AccessDeniedException
import java8.nio.file.Files
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java.net.URI
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.roundToInt
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.R
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.shareFiles
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.compat.checkSelfPermissionCompat
import me.zhanghai.android.files.compat.setGroupDividerEnabledCompat
import me.zhanghai.android.files.databinding.FileListFragmentAppBarIncludeBinding
import me.zhanghai.android.files.databinding.FileListFragmentBinding
import me.zhanghai.android.files.databinding.FileListFragmentBottomBarIncludeBinding
import me.zhanghai.android.files.databinding.FileListFragmentContentIncludeBinding
import me.zhanghai.android.files.databinding.FileListFragmentIncludeBinding
import me.zhanghai.android.files.databinding.FileListFragmentSpeedDialIncludeBinding
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.extension
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.isApk
import me.zhanghai.android.files.file.foreignStartPathRejected
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.file.viewTypeFor
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.RecipeBatchTarget
import me.zhanghai.android.files.filejob.WriteVersion
import me.zhanghai.android.files.editor.image.EditRecipeClipboard
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.showRecipePasteDialog
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.filelist.FileSortOptions.By
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.fileproperties.FilePropertiesDialogFragment
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.NavigationFragment
import me.zhanghai.android.files.navigation.NavigationRootMapLiveData
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.player.AUDIO_QUEUE_SIZE_MAX
import me.zhanghai.android.files.player.AudioQueue
import me.zhanghai.android.files.player.areAudioOnlyWebms
import me.zhanghai.android.files.player.audioQueue
import me.zhanghai.android.files.player.isAudioOnlyWebm
import me.zhanghai.android.files.player.isPlayableAudio
import me.zhanghai.android.files.player.queueWindow
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.terminal.Terminal
import me.zhanghai.android.files.terminal.TerminalApp
import me.zhanghai.android.files.terminal.TerminalOpenDecision
import me.zhanghai.android.files.terminal.TermuxProblem
import me.zhanghai.android.files.terminal.terminalOpenDecision
import me.zhanghai.android.files.terminal.termuxProblem
import me.zhanghai.android.files.ui.AppBarLayoutExpandHackListener
import me.zhanghai.android.files.util.ProcessMemory
import me.zhanghai.android.files.util.dpToDimensionPixelOffset
import me.zhanghai.android.files.ui.CoordinatorAppBarLayout
import me.zhanghai.android.files.ui.DrawerLayoutOnBackPressedCallback
import me.zhanghai.android.files.ui.FixQueryChangeSearchView
import me.zhanghai.android.files.ui.OverlayToolbarActionMode
import me.zhanghai.android.files.ui.PersistentBarLayout
import me.zhanghai.android.files.ui.PersistentBarLayoutToolbarActionMode
import me.zhanghai.android.files.ui.PersistentDrawerLayout
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.ui.SpeedDialViewOnBackPressedCallback
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.ui.ToolbarActionMode
import me.zhanghai.android.files.ui.setUpGlass
import me.zhanghai.android.files.util.DebouncedRunnable
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.addOnBackPressedCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.asFileNameOrNull
import me.zhanghai.android.files.util.checkSelfPermission
import me.zhanghai.android.files.util.copyText
import me.zhanghai.android.files.util.create
import me.zhanghai.android.files.util.createInstallPackageIntent
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathList
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDimensionDp
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.hasSw600Dp
import me.zhanghai.android.files.util.isOrientationLandscape
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.primaryText
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.supportsExternalStorageManager
import me.zhanghai.android.files.util.takeIfNotEmpty
import me.zhanghai.android.files.util.undisguised
import me.zhanghai.android.files.util.utf8Prefix
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.viewModels
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.databinding.MusicMiniPlayerBinding
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.audio.MiniPlayer
import me.zhanghai.android.files.viewer.audio.miniPlayerLift
import me.zhanghai.android.files.viewer.audio.miniPlayerListExtra
import me.zhanghai.android.files.viewer.audio.miniPlayerSideInsets
import me.zhanghai.android.files.viewer.audio.miniPlayerSpace
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import me.zhanghai.android.files.viewer.text.canOpenAsText
import me.zhanghai.android.files.viewer.text.withoutExportedTextEditor
import me.zhanghai.android.files.vault.VaultProvider

class FileListFragment : Fragment(), HomeNavigationGuard, BreadcrumbLayout.Listener, FileListAdapter.Listener,
    ConfirmReplaceFileDialogFragment.Listener, OpenApkDialogFragment.Listener,
    OpenArchiveDialogFragment.Listener,
    ConfirmDeleteFilesDialogFragment.Listener, CreateArchiveDialogFragment.Listener,
    BatchRenameDialogFragment.Listener,
    RenameFileDialogFragment.Listener, CreateFileDialogFragment.Listener, CreateLinkDialogFragment.Listener,
    CreateDirectoryDialogFragment.Listener, NavigateToPathDialogFragment.Listener,
    NavigationFragment.Listener, ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestNotificationPermissionRationaleDialogFragment.Listener,
    ShowRequestNotificationPermissionInSettingsRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionInSettingsRationaleDialogFragment.Listener {
    private var pendingTransfer: Pair<Boolean, List<Path>>? = null

    private val pickTransferTargetLauncher = registerForActivityResult(
        FileListActivity.OpenDirectoryContract(), this::onTransferTargetPicked
    )

    /** While its target is picked: a new target for the link file (true), or a new link file in the folder. */
    private var pendingLink: Pair<Boolean, Path>? = null
    private var linkJob: Job? = null

    private val pickLinkTargetLauncher = registerForActivityResult(
        FileListActivity.PickLinkTargetContract(), this::onLinkTargetPicked
    )

    private val requestAllFilesAccessLauncher = registerForActivityResult(
        RequestAllFilesAccessContract(), this::onRequestAllFilesAccessResult
    )
    private val requestStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(), this::onRequestStoragePermissionResult
    )
    private val requestStoragePermissionInSettingsLauncher = registerForActivityResult(
        RequestPermissionInSettingsContract(android.Manifest.permission.WRITE_EXTERNAL_STORAGE),
        this::onRequestStoragePermissionInSettingsResult
    )
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(), this::onRequestNotificationPermissionResult
    )
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private val requestNotificationPermissionInSettingsLauncher = registerForActivityResult(
        RequestPermissionInSettingsContract(android.Manifest.permission.POST_NOTIFICATIONS),
        this::onRequestNotificationPermissionInSettingsResult
    )
    private val requestTermuxPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(), this::onRequestTermuxPermissionResult
    )
    private val requestTermuxPermissionInSettingsLauncher = registerForActivityResult(
        RequestPermissionInSettingsContract(Terminal.TERMUX_PERMISSION),
        this::onRequestTermuxPermissionInSettingsResult
    )

    private val args by args<Args>()
    private val argsPath by lazy { args.intent.extraPath }
    private val focusPath: Path? by lazy {
        args.intent.getStringExtra(FileListActivity.EXTRA_FOCUS_PATH)
            ?.let { runCatching { Paths.get(URI.create(it)) }.getOrNull() }
    }
    private var focusHandled = false

    // Whether Ordo itself started this list; the activity is exported and callingPackage can be forwarded.
    private val isOwnStart get() = args.isOwnStart

    // Only Ordo's own starts may open a category.
    private val homeCategory by lazy {
        if (!isOwnStart) {
            return@lazy null
        }
        args.intent.getStringExtra(FileListActivity.EXTRA_HOME_CATEGORY)
            ?.let { name -> HomeCategory.entries.firstOrNull { it.name == name } }
    }

    // An AI "show" list (FileListActivity.createShowIntent), internal launches only like a category.
    private val showRequest by lazy {
        if (args.intent.action != null) null else ShowFileListLiveData.Request.from(args.intent)
    }

    /** The show token is still on the intent, but its in-memory request died with the process. */
    private var closingLostShow = false

    // A list that is not a folder (a category or an AI result): no breadcrumbs, opening a folder opens a new screen.
    private val isVirtualList: Boolean
        get() = homeCategory != null || showRequest != null

    private val viewModel by viewModels {
        {
            val intent = args.intent
            FileListViewModel(homeCategory, showRequest) { ShowFileListLiveData.Request.release(intent) }
        }
    }

    private lateinit var binding: Binding

    private lateinit var navigationFragment: NavigationFragment

    private lateinit var menuBinding: MenuBinding

    private var hideFromViewSnackbar: Snackbar? = null

    private lateinit var overlayActionMode: ToolbarActionMode

    private lateinit var bottomActionMode: ToolbarActionMode

    // Hide the paste bar on a virtual list without clearing the process-wide paste state.
    private var suppressPasteClear = false

    private lateinit var layoutManager: GridLayoutManager

    private lateinit var adapter: FileListAdapter

    private var pendingTermuxPath: String? = null

    private val debouncedSearchRunnable = DebouncedRunnable(Handler(Looper.getMainLooper()), 1000) {
        if (!isResumed || !viewModel.isSearchViewExpanded) {
            return@DebouncedRunnable
        }
        val query = viewModel.searchViewQuery
        if (query.isEmpty()) {
            return@DebouncedRunnable
        }
        viewModel.search(query)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setHasOptionsMenu(true)

        // The folder picker result goes to the recreated fragment after a configuration change.
        savedInstanceState?.getStringArrayList(STATE_TRANSFER_PATHS)?.let { uris ->
            pendingTransfer = savedInstanceState.getBoolean(STATE_TRANSFER_COPY) to
                uris.map { Paths.get(URI.create(it)) }
        }
        savedInstanceState?.getString(STATE_TRANSFER_TOKEN)?.let { token ->
            @Suppress("UNCHECKED_CAST")
            pendingTransfer = ProcessMemory.get(token) as Pair<Boolean, List<Path>>?
        }
        savedInstanceState?.getString(STATE_LINK_PATH)?.let {
            pendingLink = savedInstanceState.getBoolean(STATE_LINK_REPLACE) to Paths.get(URI.create(it))
        }
        // A rotation must not scroll back to and reselect the file the user already moved on from.
        focusHandled = savedInstanceState?.getBoolean(STATE_FOCUS_HANDLED) ?: false
    }

    private var backStopPath: Path? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putString(STATE_BACK_STOP_PATH, backStopPath?.toUri()?.toString())
        outState.putBoolean(STATE_FOCUS_HANDLED, focusHandled)
        if (viewModel.hasTrail && !isVirtualList) {
            outState.putString(STATE_CURRENT_PATH, viewModel.currentPath.toUri().toString())
            viewModel.searchState.takeIf { it.isSearching }
                ?.let { outState.putString(STATE_SEARCH_QUERY, it.query) }
        }
        pendingLink?.let { (replace, path) ->
            outState.putBoolean(STATE_LINK_REPLACE, replace)
            outState.putString(STATE_LINK_PATH, path.toUri().toString())
        }
        pendingTransfer?.let { transfer ->
            val (copy, paths) = transfer
            if (paths.size > ProcessMemory.MAX_PARCELED_FILES) {
                outState.putString(STATE_TRANSFER_TOKEN, ProcessMemory.put(transfer))
                return@let
            }
            outState.putBoolean(STATE_TRANSFER_COPY, copy)
            outState.putStringArrayList(STATE_TRANSFER_PATHS, ArrayList(paths.map { it.toUri().toString() }))
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        Binding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        bindFileSharing()

        if (shouldFinishLostShow(
                savedInstanceState != null,
                args.intent.action,
                args.intent.getStringExtra(FileListActivity.EXTRA_SHOW_TOKEN),
                showRequest != null
            )
        ) {
            // Process death kept the token and dropped the request. The start folder is the wrong place.
            closingLostShow = true
            requireActivity().finish()
            return
        }

        if (savedInstanceState == null) {
            navigationFragment = NavigationFragment()
            childFragmentManager.commit { add(R.id.navigationFragment, navigationFragment) }
            // Launched from the home screen's search field: start with the search open.
            if (isOwnStart && args.intent.getBooleanExtra(FileListActivity.EXTRA_SEARCH, false)) {
                viewModel.isSearchViewExpanded = true
                viewModel.isOpenedForSearch = true
            }
        } else {
            navigationFragment = childFragmentManager.findFragmentById(R.id.navigationFragment)
                as NavigationFragment
        }
        navigationFragment.listener = this
        val activity = requireActivity() as AppCompatActivity
        activity.title = showRequest?.title ?: getString(homeCategory?.titleRes ?: R.string.file_list_title)
        activity.setSupportActionBar(binding.toolbar)
        binding.toolbar.isBackInvokedCallbackEnabled = false // searchBackCallback
        overlayActionMode = OverlayToolbarActionMode(binding.overlayToolbar, binding.toolbar)
        bottomActionMode = PersistentBarLayoutToolbarActionMode(
            binding.persistentBarLayout, binding.bottomBarLayout, binding.bottomToolbar
        )
        val selectionBar = requireView().findViewById<BlurView>(R.id.selectionBar)
        if (Settings.isNewDesign) {
            selectionBar.setUpDesign()
        } else {
            selectionBar.setUpGlass(
                requireView().findViewById(R.id.blurTarget),
                activity.getColorByAttr(com.google.android.material.R.attr.colorSurface), activity
            )
        }
        val row = selectionBar.findViewById<View>(R.id.selectionMoveButton).parent as LinearLayout
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> row.post { row.fitLabels() } }
        // The bar reaches the screen edge; only its buttons stay clear of the system bars.
        val speedDialInitialBottomMargin =
            (binding.speedDialView.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(selectionBar) { view, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(left = insets.left, right = insets.right, bottom = insets.bottom)
            // PersistentBarLayout passes the keyboard on as a system bar. The button's frame already ends above it: counted
            // twice, the button sat on the menu at the top. The window knows the bars alone.
            val barBottom = ViewCompat.getRootWindowInsets(view)
                ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())?.bottom
                ?: insets.bottom
            binding.speedDialView.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = speedDialInitialBottomMargin + barBottom
            }
            windowInsets
        }
        setUpMiniPlayer(selectionBar)
        val contentLayoutInitialPaddingBottom = binding.contentLayout.paddingBottom
        binding.appBarLayout.addOnOffsetChangedListener { _, verticalOffset ->
            binding.contentLayout.updatePaddingRelative(
                bottom = contentLayoutInitialPaddingBottom +
                    binding.appBarLayout.totalScrollRange + verticalOffset
            )
        }
        binding.appBarLayout.syncBackgroundColorTo(binding.overlayToolbar)
        binding.breadcrumbLayout.setListener(this)
        if (isVirtualList) {
            binding.breadcrumbLayout.isVisible = false
            binding.speedDialView.isVisible = false
        }
        if (!(activity.hasSw600Dp && activity.isOrientationLandscape)) {
            binding.swipeRefreshLayout.setProgressViewEndTarget(
                true, binding.swipeRefreshLayout.progressViewEndOffset
            )
        }
        binding.swipeRefreshLayout.setOnRefreshListener { this.refresh() }
        layoutManager = GridLayoutManager(activity, 1)
        binding.recyclerView.layoutManager = layoutManager
        adapter = FileListAdapter(this)
        binding.recyclerView.adapter = adapter
        fileListReveal = FileListReveal(binding.recyclerView) {
            requireContext().dpToDimension(if (adapter.viewType.isGrid) 12f else 17f)
        }
        binding.recyclerView.addItemDecoration(
            object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(
                    outRect: Rect,
                    view: View,
                    parent: RecyclerView,
                    state: RecyclerView.State
                ) {
                    val viewType = viewModel.viewType
                    if (!(viewType.isGrid && (viewType.size.isCompactGrid || Settings.isNewDesign))) {
                        return
                    }
                    val column = (view.layoutParams as GridLayoutManager.LayoutParams).spanIndex
                    val (start, end) = if (Settings.isNewDesign) {
                        // With the 5 dp of the tile itself: pictures start where the chips above them do.
                        FileItemSize.gridItemOffsets(
                            column, layoutManager.spanCount, parent.context.dpToDimensionPixelSize(8),
                            parent.context.dpToDimensionPixelSize(16)
                        )
                    } else {
                        FileItemSize.gridItemOffsets(
                            column, layoutManager.spanCount, parent.context.dpToDimensionPixelSize(13)
                        )
                    }
                    if (parent.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                        outRect.set(end, 0, start, 0)
                    } else {
                        outRect.set(start, 0, end, 0)
                    }
                }
            }
        )
        if (Settings.isNewDesign) setUpNewDesign()
        val fastScroller = ThemedFastScroller.create(
            binding.recyclerView, if (Settings.isNewDesign) requireContext().getDrawable(R.drawable.file_list_scroll_thumb) else null
        )
        miniFastScroller = fastScroller
        val scrollingInsetsListener = ScrollingViewOnApplyWindowInsetsListener(binding.recyclerView, fastScroller)
        listPaddingBottom = binding.recyclerView.paddingBottom
        binding.recyclerView.setOnApplyWindowInsetsListener { view, insets ->
            scrollingInsetsListener.onApplyWindowInsets(view, insets).also {
                listPaddingBottom = view.paddingBottom
                listInsetBottom = insets.systemWindowInsetBottom
                updateMiniPlacement()
                applyMiniListExtra()
            }
        }
        binding.speedDialView.inflate(R.menu.file_list_speed_dial)
        binding.speedDialView.setOnActionSelectedListener {
            when (it.id) {
                R.id.action_create_file -> showCreateFileDialog()
                R.id.action_create_directory -> showCreateDirectoryDialog()
                R.id.action_create_link -> pickLinkTarget(false, viewModel.currentPath)
            }
            // Returning false causes the speed dial to close without animation.
            //return false
            binding.speedDialView.close()
            true
        }

        val viewLifecycleOwner = viewLifecycleOwner
        if (savedInstanceState != null) {
            backStopPath = savedInstanceState.getString(STATE_BACK_STOP_PATH)
                ?.let { Paths.get(URI.create(it)) }
        }
        addOnBackPressedCallback(
            object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    viewModel.navigateUp()
                }
            }
                .also { callback ->
                    viewModel.breadcrumbLiveData.observe(viewLifecycleOwner) {
                        // Opened on a folder from elsewhere in Ordo (analysis, quick access): back walks up only
                        // to that folder, then returns to where the user came from, not to the storage root.
                        if (backStopPath == null && argsPath != null && args.intent.action == Intent.ACTION_VIEW) {
                            backStopPath = viewModel.currentPath
                        }
                        // A category or AI list only lies on the default folder: walking up there reloaded it (#621).
                        callback.isEnabled = !isVirtualList && shouldBackNavigateUp(
                            viewModel.canNavigateUpBreadcrumb, viewModel.currentPath, backStopPath
                        )
                    }
                }
        )
        addOnBackPressedCallback(searchBackCallback)
        addOnBackPressedCallback(overlayActionMode.onBackPressedCallback)
        addOnBackPressedCallback(SpeedDialViewOnBackPressedCallback(binding.speedDialView))
        binding.drawerLayout?.let {
            addOnBackPressedCallback(DrawerLayoutOnBackPressedCallback(it))
        }

        if (!viewModel.hasTrail) {
            var path = argsPath
            val intent = args.intent
            var pickOptions: PickOptions? = null
            when (val action = intent.action) {
                Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT,
                Intent.ACTION_CREATE_DOCUMENT -> {
                    val mode = if (action == Intent.ACTION_CREATE_DOCUMENT) {
                        PickOptions.Mode.CREATE_FILE
                    } else {
                        PickOptions.Mode.OPEN_FILE
                    }
                    val mimeType = intent.type?.asMimeTypeOrNull() ?: MimeType.ANY
                    val fileName = if (mode == PickOptions.Mode.CREATE_FILE) {
                        intent.getStringExtra(Intent.EXTRA_TITLE)?.asFileNameOrNull()?.value
                            ?: mimeType.extension?.let { "file.$it" } ?: "file"
                    } else {
                        null
                    }
                    val readOnly = action == Intent.ACTION_GET_CONTENT
                    val extraMimeTypes = if (mode == PickOptions.Mode.OPEN_FILE) {
                        intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                            ?.mapNotNull { it.asMimeTypeOrNull() }?.takeIfNotEmpty()
                    } else {
                        null
                    }
                    val mimeTypes = extraMimeTypes ?: listOf(mimeType)
                    val localOnly = intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)
                    val allowMultiple = mode != PickOptions.Mode.CREATE_FILE &&
                        intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
                    pickOptions =
                        PickOptions(mode, fileName, readOnly, mimeTypes, localOnly, allowMultiple)
                }
                Intent.ACTION_OPEN_DOCUMENT_TREE -> {
                    val localOnly = intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)
                    // The activity is exported, so the title extra is not trusted as-is.
                    val label = intent.getStringExtra(Intent.EXTRA_TITLE)
                        ?.filter { it >= ' ' && it != '\u007f' }
                        ?.trim()
                        ?.take(120)
                        ?.ifEmpty { null }
                    pickOptions = PickOptions(
                        PickOptions.Mode.OPEN_DIRECTORY, null, false, emptyList(), localOnly, false,
                        label
                    )
                }
                FileListActivity.ACTION_PICK_LINK_TARGET -> if (isOwnStart) {
                    pickOptions = PickOptions(PickOptions.Mode.LINK_TARGET, null, false, emptyList(), false, false)
                }
                ACTION_VIEW_DOWNLOADS ->
                    path = Paths.get(
                        Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS
                        ).path
                    )
                else ->
                    if (path != null) {
                        val mimeType = intent.type?.asMimeTypeOrNull()
                        if (mimeType != null && path.isArchiveFile(mimeType)) {
                            path = path.createArchiveRootPath()
                        }
                    }
            }
            // A start folder that another app names (any action, or none) must not be private storage, /proc, or
            // a saved server.
            if (path != null && !isOwnStart && requireContext().foreignStartPathRejected(path)) {
                path = null
            }
            if (path == null) {
                path = Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat
            }
            // Process death: the trail died with the ViewModel, so come back to the folder the user was in.
            if (!isVirtualList) {
                val savedPath = savedInstanceState?.getString(STATE_CURRENT_PATH)
                if (savedPath != null) {
                    path = Paths.get(URI.create(savedPath))
                }
                savedInstanceState?.getString(STATE_SEARCH_QUERY)?.let {
                    viewModel.isSearchViewExpanded = true
                    viewModel.searchViewQuery = it
                    viewModel.search(it)
                }
            }
            viewModel.resetTo(path)
            if (pickOptions != null) {
                viewModel.pickOptions = pickOptions
            }
        }
        viewModel.currentPathLiveData.observe(viewLifecycleOwner) { onCurrentPathChanged(it) }
        if (savedInstanceState == null && isOwnStart && args.intent.hasExtra(FileListActivity.EXTRA_OPEN_LINK)) {
            focusPath?.let(::openLink)
        }
        viewModel.searchViewExpandedLiveData.observe(viewLifecycleOwner) {
            onSearchViewExpandedChanged(it)
        }
        viewModel.breadcrumbLiveData.observe(viewLifecycleOwner) {
            binding.breadcrumbLayout.setData(it)
            updateFolderTitle()
        }
        viewModel.viewTypeLiveData.observe(viewLifecycleOwner) { onViewTypeChanged(it) }
        // Live data only calls observeForever() on its sources when it is active, so we have to
        // make view type live data active first (so that it can load its initial value) before we
        // register another observer that needs to get the view type.
        if (binding.persistentDrawerLayout != null) {
            Settings.FILE_LIST_PERSISTENT_DRAWER_OPEN.observe(viewLifecycleOwner) {
                onPersistentDrawerOpenChanged(it)
            }
        }
        viewModel.sortOptionsLiveData.observe(viewLifecycleOwner) { onSortOptionsChanged(it) }
        viewModel.viewSortPathSpecificLiveData.observe(viewLifecycleOwner) {
            onViewSortPathSpecificChanged(it)
        }
        viewModel.pickOptionsLiveData.observe(viewLifecycleOwner) { onPickOptionsChanged(it) }
        viewModel.selectedFilesLiveData.observe(viewLifecycleOwner) { onSelectedFilesChanged(it) }
        viewLifecycleOwner.lifecycleScope.launch {
            ImageRecipeChanges.updates.collect { refresh() }
        }
        viewModel.pasteStateLiveData.observe(viewLifecycleOwner) { onPasteStateChanged(it) }
        viewModel.trashUndo.bind(viewLifecycleOwner, binding.contentLayout, binding.speedDialView)
        bindRenameUndo(binding.contentLayout, binding.speedDialView) { viewModel.reload() }
        Settings.FILE_NAME_ELLIPSIZE.observe(viewLifecycleOwner) { onFileNameEllipsizeChanged(it) }
        viewModel.fileListLiveData.observe(viewLifecycleOwner) { onFileListChanged(it) }
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.observe(viewLifecycleOwner) {
            onShowHiddenFilesChanged(it)
        }
        var hideRevision = HiddenFromView.changes.value
        HiddenFromView.changes.observe(viewLifecycleOwner) {
            // What lies in a folder just hidden leaves the results only with a new search; not after turning the phone.
            if (it != hideRevision) viewModel.refreshSearch()
            hideRevision = it
            onFileListChanged(viewModel.fileListStateful)
            if (adapter.itemCount > 0) adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
    }

    override fun onStart() {
        super.onStart()
        miniPlayer?.start()
    }

    override fun onStop() {
        super.onStop()
        miniPlayer?.stop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        miniPlayer = null
        miniBinding = null
        miniFastScroller = null
        goldenHeader = null
        fileListReveal?.stop()
        fileListReveal = null
        emptyHidesSpeedDial = false
    }

    // What plays now: the bar above the system bar, the selection bar and the speed dial's button, with room for it
    // under the list's last row.
    private var miniPlayer: MiniPlayer? = null
    private var miniBinding: MusicMiniPlayerBinding? = null
    private var miniInsets = androidx.core.graphics.Insets.NONE
    private var miniBaseBottom = 0
    private var miniBaseSide = 0
    private var listPaddingBottom = 0
    private var miniListExtra = 0
    private var listInsetBottom = 0
    private var miniFastScroller: me.zhanghai.android.fastscroll.FastScroller? = null

    private fun setUpMiniPlayer(selectionBar: View) {
        val mini = MusicMiniPlayerBinding.bind(requireView().findViewById(R.id.miniPlayer))
        miniBinding = mini
        val params = mini.root.layoutParams as ViewGroup.MarginLayoutParams
        miniBaseBottom = params.bottomMargin
        miniBaseSide = resources.getDimensionPixelSize(R.dimen.screen_edge_margin)
        miniPlayer = MiniPlayer(requireContext(), viewLifecycleOwner.lifecycleScope, mini, closable = true,
            onChanged = { updateMiniPlacement() })
        ViewCompat.setOnApplyWindowInsetsListener(mini.root) { _, windowInsets ->
            miniInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            updateMiniPlacement()
            windowInsets
        }
        val onLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateMiniPlacement() }
        mini.root.addOnLayoutChangeListener(onLayout)
        selectionBar.addOnLayoutChangeListener(onLayout)
        binding.speedDialView.addOnLayoutChangeListener(onLayout)
    }

    private fun updateMiniPlacement() {
        val mini = miniBinding?.root ?: return
        val selectionBar = view?.findViewById<View>(R.id.selectionBar) ?: return
        val params = mini.layoutParams as ViewGroup.MarginLayoutParams
        val lift = miniPlayerLift(miniInsets.bottom, selectionBar.height, selectionBar.isVisible)
        // The speed dial's button sits at the end edge; the bar ends before it.
        val speedDial = binding.speedDialView
        val fabSpace = if (speedDial.isVisible && speedDial.width > 0) {
            speedDial.width + (speedDial.layoutParams as ViewGroup.MarginLayoutParams).marginEnd
        } else 0
        val (startInset, endInset) = miniPlayerSideInsets(
            miniInsets.left, miniInsets.right, mini.layoutDirection == View.LAYOUT_DIRECTION_RTL
        )
        val start = miniBaseSide + startInset
        val end = miniBaseSide + endInset + fabSpace
        val bottom = miniBaseBottom + lift
        if (params.bottomMargin != bottom || params.marginStart != start || params.marginEnd != end) {
            params.bottomMargin = bottom
            params.marginStart = start
            params.marginEnd = end
            mini.layoutParams = params
        }
        val space = miniPlayerSpace(mini.isVisible, mini.height, params.topMargin, miniBaseBottom)
        val extra = miniPlayerListExtra(space, lift, listPaddingBottom)
        if (extra != miniListExtra) {
            miniListExtra = extra
            applyMiniListExtra()
        }
    }

    private fun applyMiniListExtra() {
        binding.recyclerView.updatePadding(bottom = listPaddingBottom + miniListExtra)
        miniFastScroller?.setPadding(0, 0, 0, listInsetBottom + miniListExtra)
    }

    override fun onResume() {
        super.onResume()

        if (closingLostShow) return
        if (!viewModel.isNotificationPermissionRequested) {
            ensureStorageAccess()
        }
        if (!viewModel.isStorageAccessRequested) {
            ensureNotificationPermission()
        }
        me.zhanghai.android.files.crash.CrashReports.offer(this)
        maybeShowRateHint()
    }

    private fun maybeShowRateHint() =
        RateOrdo.showHintIfDue(this, binding.contentLayout) { miniBinding?.root?.takeIf { it.isVisible } }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        if (closingLostShow) return
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
        menuBinding.viewSortItem.subMenu!!.setGroupDividerEnabledCompat(true)
        setUpSearchView()
    }

    // Back closes the search here, not in the toolbar: the toolbar's own callback (PRIORITY_OVERLAY) outranked the
    // keyboard's, so a back press meant to hide the keyboard closed the search too (A15, Android 16).
    private val searchBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            menuBinding.searchItem.collapseActionView()
        }
    }

    private fun setUpSearchView() {
        val searchView = menuBinding.searchItem.actionView as FixQueryChangeSearchView
        // MenuItem.OnActionExpandListener.onMenuItemActionExpand() is called before SearchView
        // resets the query.
        searchView.setOnSearchClickListener {
            viewModel.isSearchViewExpanded = true
            searchView.setQuery(viewModel.searchViewQuery, false)
            debouncedSearchRunnable()
        }
        // SearchView.OnCloseListener.onClose() is not always called.
        menuBinding.searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                searchBackCallback.isEnabled = true
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                searchBackCallback.isEnabled = false
                viewModel.isSearchViewExpanded = false
                viewModel.stopSearching()
                // Back to the home screen, not into the storage below, which the user never opened.
                if (viewModel.isOpenedForSearch) requireActivity().finish()
                return true
            }
        })
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                debouncedSearchRunnable.cancel()
                viewModel.search(query)
                return true
            }

            override fun onQueryTextChange(query: String): Boolean {
                if (searchView.shouldIgnoreQueryChange) {
                    return false
                }
                viewModel.searchViewQuery = query
                debouncedSearchRunnable()
                return false
            }
        })
        if (viewModel.isSearchViewExpanded) {
            menuBinding.searchItem.expandActionView()
        }
    }

    /** Closes the search because the user goes on to another folder. */
    private fun collapseSearchView() {
        viewModel.isOpenedForSearch = false
        if (this::menuBinding.isInitialized && menuBinding.searchItem.isActionViewExpanded) {
            menuBinding.searchItem.collapseActionView()
        }
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        // Without a terminal app the entry could only say that none was found.
        menu.findItem(R.id.action_open_in_terminal)?.isVisible =
            !isVirtualList && Terminal.installedApps(requireContext()).isNotEmpty()

        updateViewSortMenuItems()
        updateSelectAllMenuItem()
        updateShowHiddenFilesMenuItem()
        menu.findItem(R.id.action_create_shortcut)?.isVisible =
            !isVirtualList &&
                folderShortcutAvailable(currentPath.isLinuxPath, true, Build.VERSION.SDK_INT)
        // Virtual lists hide breadcrumbs; path actions would hit the hidden default folder.
        menu.findItem(R.id.action_copy_path)?.isVisible = !isVirtualList
        menu.findItem(R.id.action_add_bookmark)?.isVisible = !isVirtualList
        menu.findItem(R.id.action_new_task)?.isVisible = !isVirtualList
        // Categories and the like have no path with a house in it.
        menu.findItem(R.id.action_home)?.isVisible = isVirtualList && viewModel.pickOptions == null
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                binding.drawerLayout?.openDrawer(GravityCompat.START)
                if (binding.persistentDrawerLayout != null) {
                    Settings.FILE_LIST_PERSISTENT_DRAWER_OPEN.putValue(
                        !Settings.FILE_LIST_PERSISTENT_DRAWER_OPEN.valueCompat
                    )
                }
                true
            }
            R.id.action_view_sort_sheet -> {
                showViewSort()
                true
            }
            R.id.action_view_list -> {
                viewModel.viewType = viewModel.viewType.with(isGrid = false)
                true
            }
            R.id.action_view_grid -> {
                viewModel.viewType = viewModel.viewType.with(isGrid = true)
                true
            }
            R.id.action_size_small -> {
                viewModel.viewType = viewModel.viewType.with(size = FileItemSize.SMALL)
                true
            }
            R.id.action_size_medium -> {
                viewModel.viewType = viewModel.viewType.with(size = FileItemSize.MEDIUM)
                true
            }
            R.id.action_size_large -> {
                viewModel.viewType = viewModel.viewType.with(size = FileItemSize.LARGE)
                true
            }
            R.id.action_sort_by_name -> {
                viewModel.setSortBy(By.NAME)
                true
            }
            R.id.action_sort_by_type -> {
                viewModel.setSortBy(By.TYPE)
                true
            }
            R.id.action_sort_by_size -> {
                viewModel.setSortBy(By.SIZE)
                true
            }
            R.id.action_sort_by_last_modified -> {
                viewModel.setSortBy(By.LAST_MODIFIED)
                true
            }
            R.id.action_sort_order_ascending -> {
                viewModel.setSortOrder(
                    if (!menuBinding.sortOrderAscendingItem.isChecked) {
                        Order.ASCENDING
                    } else {
                        Order.DESCENDING
                    }
                )
                true
            }
            R.id.action_sort_directories_first -> {
                viewModel.setSortDirectoriesFirst(!menuBinding.sortDirectoriesFirstItem.isChecked)
                true
            }
            R.id.action_view_sort_path_specific -> {
                viewModel.isViewSortPathSpecific = !menuBinding.viewSortPathSpecificItem.isChecked
                true
            }
            R.id.action_new_task -> {
                newTask()
                true
            }
            R.id.action_navigate_up -> {
                navigateUp()
                true
            }
            R.id.action_navigate_to -> {
                showNavigateToPathDialog()
                true
            }
            R.id.action_refresh -> {
                refresh()
                true
            }
            R.id.action_select_all -> {
                selectAllFiles()
                true
            }
            R.id.action_search_content -> {
                Settings.FILE_LIST_SEARCH_CONTENT.putValue(!item.isChecked)
                viewModel.refreshSearch()
                updateViewSortMenuItems()
                true
            }
            R.id.action_search_regex -> {
                Settings.FILE_LIST_SEARCH_REGEX.putValue(!item.isChecked)
                viewModel.refreshSearch()
                updateViewSortMenuItems()
                true
            }
            R.id.action_show_hidden_files -> {
                setShowHiddenFiles(!menuBinding.showHiddenFilesItem.isChecked)
                true
            }
            R.id.action_copy_path -> {
                copyPath()
                true
            }
            R.id.action_open_in_terminal -> {
                openInTerminal()
                true
            }
            R.id.action_add_bookmark -> {
                addBookmark()
                true
            }
            R.id.action_create_shortcut -> {
                createShortcut()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (bottomActionMode.isActive) {
            val menu = bottomActionMode.menu
            menu.setQwertyMode(
                KeyCharacterMap.load(event.deviceId).keyboardType != KeyCharacterMap.NUMERIC
            )
            if (menu.performShortcut(keyCode, event, 0)) {
                return true
            }
        }
        if (overlayActionMode.isActive) {
            val menu = overlayActionMode.menu
            menu.setQwertyMode(
                KeyCharacterMap.load(event.deviceId).keyboardType != KeyCharacterMap.NUMERIC
            )
            if (menu.performShortcut(keyCode, event, 0)) {
                return true
            }
        }
        return false
    }

    private fun onPersistentDrawerOpenChanged(open: Boolean) {
        binding.persistentDrawerLayout?.let {
            if (open) {
                it.openDrawer(GravityCompat.START)
            } else {
                it.closeDrawer(GravityCompat.START)
            }
        }
        updateSpanCount()
    }

    private fun onCurrentPathChanged(path: Path) {
        updateOverlayToolbar()
        updateBottomToolbar()
        updateSpeedDial()
    }

    /** Whether a new file can be made here: not in a category, nor inside an archive. */
    private val canCreateHere: Boolean
        get() = !isVirtualList && viewModel.currentPathLiveData.value?.fileSystem?.isReadOnly != true

    /** Link files are written by the local file system only. */
    private val canCreateLinkHere: Boolean
        get() = canCreateHere && viewModel.pickOptions == null && viewModel.currentPathLiveData.value?.isLinuxPath == true

    private fun updateSpeedDial() {
        if (!canCreateLinkHere) binding.speedDialView.removeActionItemById(R.id.action_create_link)
        else if (binding.speedDialView.actionItems.none { it.id == R.id.action_create_link }) {
            binding.speedDialView.inflate(R.menu.file_list_speed_dial)
        }
        binding.speedDialView.isVisible = canCreateHere && !emptyHidesSpeedDial &&
            !requireView().findViewById<View>(R.id.selectionBar).isVisible
    }

    private var goldenHeader: GoldenHeader? = null
    private var folderMotion: FolderMotion? = null
    private var fileListReveal: FileListReveal? = null
    private var updateFade: () -> Unit = {}

    /** What "More" of the selection bar offers in the new design. */
    private var moreItems: List<MenuItem> = emptyList()

    /** Opaque, so that nothing shows through it; deleting stands apart at the end, in its own colour. */
    private fun ViewGroup.setUpDesign() {
        val context = context
        setBackgroundColor(context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainer))
        elevation = 0f
        val delete = findViewById<MaterialButton>(R.id.selectionDeleteButton)
        val row = delete.parent as LinearLayout
        row.removeView(delete)
        row.addView(
            View(context).apply { setBackgroundResource(R.drawable.fill_control_highlight) },
            LinearLayout.LayoutParams(context.dpToDimensionPixelSize(1), context.dpToDimensionPixelSize(34))
                .apply { gravity = Gravity.CENTER_VERTICAL }
        )
        row.addView(delete)
        val error = context.getColorByAttr(androidx.appcompat.R.attr.colorError)
        delete.setTextColor(error)
        delete.iconTint = ColorStateList.valueOf(error)
    }

    /** One size for all labels, the largest up to theirs at which the longest one is not cut. */
    private fun LinearLayout.fitLabels() {
        val buttons = children.filterIsInstance<MaterialButton>().filter { it.isVisible && it.width > 0 }.toList()
        val full = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        val size = buttons.minOfOrNull { button ->
            val paint = TextPaint(button.paint).apply { textSize = full }
            val room = button.width - context.dpToDimensionPixelSize(5)
            full * (room / paint.measureText(button.text.toString())).coerceAtMost(1f)
        } ?: return
        for (button in buttons) if (button.textSize != size) button.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    }

    private fun Toolbar.wordsAsButtons() {
        for (item in children.filterIsInstance<ActionMenuView>().flatMap { it.children }) {
            if (item !is TextView || item.text.isEmpty()) continue
            item.alpha = if (item.isEnabled) 1f else 0.4f
            if (item.getTag(R.id.bottomToolbar) != null) continue
            item.setTag(R.id.bottomToolbar, true)
            item.setBackgroundResource(R.drawable.file_list_word_button)
            item.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnPrimary))
            val padding = context.dpToDimensionPixelSize(21)
            item.setPaddingRelative(padding, 0, padding, 0)
        }
    }

    private var emptyHidesSpeedDial = false

    private fun setUpNewDesign() {
        val view = requireView()
        val context = requireContext()
        for (toolbar in listOf(binding.toolbar, binding.overlayToolbar)) {
            toolbar.setTitleTextAppearance(requireContext(), R.style.TextAppearance_Ordo_Display_Toolbar)
        }
        binding.overlayToolbar.setSubtitleTextAppearance(
            requireContext(), R.style.TextAppearance_AppCompat_Widget_ActionBar_Subtitle_Small
        )
        if (resources.configuration.smallestScreenWidthDp >= 600) for (toolbar in listOf(binding.toolbar, binding.overlayToolbar)) {
            toolbar.setSubtitleTextAppearance(requireContext(), R.style.TextAppearance_Ordo_FolderFacts)
        }
        // What the bar at the bottom is there for looks like a button.
        binding.bottomToolbar.addOnLayoutChangeListener { bar, _, _, _, _, _, _, _, _ ->
            bar.post { (bar as Toolbar).wordsAsButtons() }
        }
        binding.breadcrumbLayout.setUpDesign()
        folderMotion = FolderMotion(binding.recyclerView)
        val header = GoldenHeader(view.findViewById(R.id.goldenHeader), binding.recyclerView) {
            if (this::menuBinding.isInitialized) showViewSort()
        }
        goldenHeader = header
        // The chips bring some air of their own below them.
        binding.recyclerView.updatePadding(top = header.height - context.dpToDimensionPixelSize(5))
        view.findViewById<View>(R.id.goldenEmpty).updateLayoutParams<ViewGroup.MarginLayoutParams> {
            topMargin = header.height
        }
        // On a phone on its side the words and the button matter more than the picture; a short one gets a smaller one.
        view.findViewById<View>(R.id.goldenEmptyImage).apply {
            isVisible = resources.configuration.screenHeightDp >= 480
            if (resources.configuration.screenHeightDp < 700) {
                updateLayoutParams { height = resources.getDimensionPixelSize(R.dimen.phi_89) }
            } else if (resources.configuration.screenHeightDp >= 800 && resources.configuration.fontScale <= 1.3f) {
                // The eye looks for the middle above the middle.
                view.findViewById<View>(R.id.goldenEmpty).updatePadding(
                    bottom = resources.getDimensionPixelSize(R.dimen.phi_233)
                )
            }
        }
        dissolveTheListAtTheBottom(view.findViewById(R.id.blurTarget))
        binding.recyclerView.addItemDecoration(FilesAfterFolders(adapter, context.dpToDimensionPixelSize(13)))
        binding.speedDialView.mainFabClosedBackgroundColor =
            context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        binding.speedDialView.mainFabClosedIconColor =
            context.getColorByAttr(com.google.android.material.R.attr.colorOnPrimary)
        view.findViewById<View>(R.id.goldenEmptyButton).setOnClickListener { button ->
            if (viewModel.fileListStateful is Failure) {
                refresh()
                return@setOnClickListener
            }
            PopupMenu(button.context, button).apply {
                inflate(R.menu.file_list_speed_dial)
                menu.findItem(R.id.action_create_link).isVisible = canCreateLinkHere
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        R.id.action_create_file -> showCreateFileDialog()
                        R.id.action_create_link -> pickLinkTarget(false, viewModel.currentPath)
                        else -> showCreateDirectoryDialog()
                    }
                    true
                }
            }.show()
        }
    }

    /** Names and pictures fade out above the system's buttons; its own strip cut them in half. */
    private fun dissolveTheListAtTheBottom(content: FrameLayout) {
        requireActivity().drawToTheEdge()
        val ground = content.context.getColorByAttr(android.R.attr.colorBackground)
        val fade = View(content.context)
        content.addView(fade, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
        val selectionBar = requireView().findViewById<View>(R.id.selectionBar)
        var insetBottom = 0
        fun update() {
            val inset = if (selectionBar.isVisible) maxOf(selectionBar.height, insetBottom) else insetBottom
            val soft = content.context.dpToDimensionPixelSize(21)
            if (fade.tag == inset) return
            fade.tag = inset
            fade.updateLayoutParams { height = inset + soft }
            fade.background = LayerDrawable(
                arrayOf(
                    GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(ColorUtils.setAlphaComponent(ground, 0), ground)
                    ),
                    ColorDrawable(ground)
                )
            ).apply {
                setLayerInset(0, 0, 0, 0, inset)
                setLayerInset(1, 0, soft, 0, 0)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(fade) { _, windowInsets ->
            insetBottom = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            update()
            windowInsets
        }
        update()
        updateFade = ::update
        selectionBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> selectionBar.post { update() } }
    }

    /** The new design names the open folder instead of saying "Files". */
    private fun updateFolderTitle() {
        if (!Settings.isNewDesign || isVirtualList || viewModel.pickOptions != null) return
        val data = viewModel.breadcrumbLiveData.value ?: return
        val name = data.nameProducers.getOrNull(data.selectedIndex) ?: return
        requireActivity().title = name(requireContext())
    }

    /**
     * What to do next, where something can be created; a search or a category without a result only says so. With an [error]
     * the same place says what went wrong and offers to try again.
     */
    private fun updateGoldenEmpty(visible: Boolean, error: String?, hiddenOnly: Boolean = false) {
        val view = view ?: return
        val canCreate = canCreateHere && !viewModel.searchState.isSearching && error == null
        // Nothing to sort and no other way to look at it.
        goldenHeader?.isShown = !visible
        // The button in the middle says what the round one does; both would overlap on a small phone.
        if (visible && (canCreate || error != null)) {
            emptyHidesSpeedDial = true
        } else {
            emptyHidesSpeedDial = false
        }
        updateSpeedDial()
        view.findViewById<View>(R.id.goldenEmpty).fadeToVisibilityUnsafe(visible)
        // What fades away keeps its words.
        if (!visible) return
        val context = requireContext()
        view.findViewById<ImageView>(R.id.goldenEmptyImage).setImageDrawable(
            FolderDrawable(context, FolderLook.of(context, null), if (error != null) R.drawable.folder_alert_icon_24dp else null)
        )
        view.findViewById<TextView>(R.id.goldenEmptyTitle).setText(
            when {
                error != null -> R.string.file_list_error_title
                hiddenOnly -> R.string.file_list_empty_hidden_only
                canCreate -> R.string.file_list_empty_title
                else -> R.string.file_list_empty
            }
        )
        view.findViewById<TextView>(R.id.goldenEmptyText).apply {
            isVisible = canCreate || error != null
            text = error ?: getString(R.string.file_list_empty_text)
        }
        view.findViewById<MaterialButton>(R.id.goldenEmptyButton).apply {
            isVisible = canCreate || error != null
            setText(if (error != null) R.string.retry else R.string.file_list_empty_create)
            setIconResource(if (error != null) R.drawable.refresh_line_icon_24dp else R.drawable.add_icon_white_24dp)
        }
    }

    private fun onSearchViewExpandedChanged(expanded: Boolean) {
        if (expanded) fileListReveal?.stop()
        updateViewSortMenuItems()
    }

    private fun onFileListChanged(stateful: Stateful<List<FileItem>>) {
        // Android removes an emptied folder in its own trash (and other apps remove folders too): a folder that
        // was open goes up instead of showing the raw exception. A path that never existed keeps the error.
        val currentPath = viewModel.currentPath
        if (stateful is Success) {
            viewModel.loadedPath = currentPath
        } else if (viewModel.loadedPath == currentPath && !isVirtualList && !viewModel.searchState.isSearching &&
            isVanishedFolder(
                (stateful as? Failure)?.throwable, currentPath.toString(), currentPath.isLinuxPath
            )) {
            viewModel.clearSelectedFiles()
            // Opened on this folder from elsewhere: the parent becomes the place where back leaves.
            val backStop = backStopPath
            if (backStop == currentPath) backStopPath = currentPath.parent
            if (viewModel.navigateUp()) {
                showToast(R.string.file_list_folder_gone)
                return
            }
            backStopPath = backStop
        }
        if (stateful is Failure && openThroughSystem(currentPath, stateful.throwable)) return
        val files = stateful.value
        val visibleFiles = files?.let(::visibleFiles)
        val isSearching = viewModel.searchState.isSearching
        val hiddenCount = if (stateful is Success && !isSearching && !isVirtualList && visibleFiles.isNullOrEmpty()) {
            files.orEmpty().size
        } else 0
        // A directory pick opened for one archive keeps that name. The count, and the
        // loading and error lines, must not replace it.
        val label = viewModel.pickOptions?.label
        when {
            label != null -> binding.toolbar.subtitle = label
            stateful is Failure -> binding.toolbar.setSubtitle(R.string.error)
            // A search inside a category starts loading without a list yet (files == null).
            stateful is Loading && (!isSearching || files == null) ->
                binding.toolbar.setSubtitle(R.string.loading)
            hiddenCount > 0 -> binding.toolbar.subtitle = getQuantityString(
                R.plurals.file_list_folder_hidden_count_format, hiddenCount, hiddenCount
            )
            // An AI list: the count, then what was understood ("1 Datei · über 500 MB").
            else -> binding.toolbar.subtitle = getSubtitle(visibleFiles!!) +
                (showRequest?.detail?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "")
        }
        val hasFiles = !visibleFiles.isNullOrEmpty()
        binding.swipeRefreshLayout.isRefreshing = stateful is Loading && (hasFiles || isSearching)
        binding.progress.fadeToVisibilityUnsafe(stateful is Loading && !(hasFiles || isSearching))
        binding.errorText.fadeToVisibilityUnsafe(stateful is Failure && !hasFiles && !Settings.isNewDesign)
        val throwable = (stateful as? Failure)?.throwable
        if (throwable != null) {
            throwable.printStackTrace()
            val error = throwable.toUserMessage(requireContext())
            if (hasFiles) {
                showToast(error)
            } else {
                binding.errorText.text = error
            }
        }
        if (Settings.isNewDesign) {
            updateGoldenEmpty(
                stateful !is Loading && !hasFiles,
                (stateful as? Failure)?.throwable?.toUserMessage(requireContext()),
                hiddenCount > 0
            )
        } else {
            binding.emptyView.fadeToVisibilityUnsafe(stateful is Success && !hasFiles)
            binding.emptyView.setText(
                if (hiddenCount > 0) R.string.file_list_empty_hidden_only else R.string.file_list_empty
            )
        }
        if (visibleFiles != null) {
            updateAdapterFileList(visibleFiles)
        } else {
            // This resets animation as well.
            fileListReveal?.stop()
            adapter.clear()
        }
        // A search reports partial lists. Only a finished list can tell which paths are gone.
        val selected = viewModel.selectedFiles
        if (stateful is Success && selected.isNotEmpty()) {
            viewModel.pruneSelectedFiles(adapter.visibleSelection(selected).mapTo(hashSetOf()) { it.path })
        }
        onSelectedFilesChanged(selected)
        if (stateful is Success) {
            viewModel.pendingState?.let { layoutManager.onRestoreInstanceState(it) }
            folderMotion?.onListShown(currentPath)
            focusPath?.takeUnless { focusHandled }?.let { path ->
                focusHandled = true
                val index = focusedFileIndex(adapter.list, path)
                when {
                    index >= 0 -> fileListReveal?.reveal(index)
                    focusedFileIndex(files.orEmpty(), path) >= 0 -> showToast(R.string.file_list_show_in_folder_hidden)
                    else -> showToast(R.string.file_job_reason_gone)
                }
            }
        }
    }

    /**
     * Some USB sticks cannot even be read directly on Android 7 to 10 (VolumeAccess): they open through the system, which
     * asks once. True when another folder is loading instead.
     */
    private fun openThroughSystem(path: Path, throwable: Throwable): Boolean {
        if (throwable !is AccessDeniedException || isVirtualList ||
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) return false
        val volume = VolumeAccess.volumeOf(path) ?: return false
        val systemPath = VolumeAccess.systemPath(path)
        if (systemPath == null) {
            if (viewModel.askedForVolume != volume) {
                viewModel.askedForVolume = volume
                val error = VolumeAccessRequiredException(path, volume)
                startActivitySafe(error.getUserAction(Continuation(EmptyCoroutineContext) {
                    if (it.getOrDefault(false)) mainExecutor.execute { if (view != null) refresh() }
                }, requireContext()).intent)
            }
            return false
        }
        // The side menu and the title know the volume by this entry.
        if (Settings.STORAGES.valueCompat.none { it is DocumentTree && it.uri == volume.documentTreeUri }) {
            Storages.addOrReplace(DocumentTree(null, null, volume.documentTreeUri))
        }
        viewModel.resetTo(systemPath)
        return true
    }

    private fun getSubtitle(files: List<FileItem>): String {
        val directoryCount = files.count { it.attributes.isDirectory }
        val fileCount = files.size - directoryCount
        val directoryCountText = if (directoryCount > 0) {
            getQuantityString(
                R.plurals.file_list_subtitle_directory_count_format, directoryCount, directoryCount
            )
        } else {
            null
        }
        val fileCountText = if (fileCount > 0) {
            getQuantityString(
                R.plurals.file_list_subtitle_file_count_format, fileCount, fileCount
            )
        } else {
            null
        }
        return when {
            !directoryCountText.isNullOrEmpty() && !fileCountText.isNullOrEmpty() ->
                (directoryCountText + getString(R.string.file_list_subtitle_separator)
                    + fileCountText)
            !directoryCountText.isNullOrEmpty() -> directoryCountText
            !fileCountText.isNullOrEmpty() -> fileCountText
            else -> getString(R.string.empty)
        }
    }

    private fun onViewTypeChanged(viewType: FileViewType) {
        updateSpanCount()
        adapter.viewType = viewType
        updateViewSortMenuItems()
    }

    private fun updateSpanCount() {
        val viewType = viewModel.viewType
        var widthDp = resources.configuration.screenWidthDp
        val persistentDrawerLayout = binding.persistentDrawerLayout
        if (persistentDrawerLayout != null && persistentDrawerLayout.isDrawerOpen(GravityCompat.START)) {
            widthDp -= getDimensionDp(R.dimen.navigation_max_width).roundToInt()
        }
        layoutManager.spanCount = when {
            // Large text gets wider tiles instead of names cut to three letters, a tablet larger pictures.
            viewType.isGrid && Settings.isNewDesign -> viewType.size.gridSpanCount(
                (widthDp / resources.configuration.fontScale.coerceIn(1f, 1.5f) / FileItemSize.designScale(requireContext())).toInt()
            )
            viewType.isGrid -> viewType.size.gridSpanCount(widthDp)
            // One row across a tablet leaves the name and its menu far apart: two columns side by side.
            Settings.isNewDesign && widthDp >= LIST_TWO_COLUMNS_MIN_WIDTH_DP -> 2
            else -> 1
        }
        binding.recyclerView.invalidateItemDecorations()
    }

    private fun onSortOptionsChanged(sortOptions: FileSortOptions) {
        adapter.sortOptions = sortOptions
        updateViewSortMenuItems()
    }

    private fun onViewSortPathSpecificChanged(pathSpecific: Boolean) {
        updateViewSortMenuItems()
    }

    private fun showViewSort() {
        ViewSortSheet.show(requireContext(), menuBinding.menu) { onOptionsItemSelected(it) }
    }

    private fun updateViewSortMenuItems() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val searchViewExpanded = viewModel.isSearchViewExpanded
        // In the new design the chips above the list open it as a sheet, and the three dots once those have scrolled away.
        menuBinding.viewSortItem.isVisible = !searchViewExpanded && !Settings.isNewDesign
        menuBinding.menu.findItem(R.id.action_view_sort_sheet).isVisible = !searchViewExpanded && Settings.isNewDesign
        goldenHeader?.bind(viewModel.sortOptions, viewModel.viewType)
        menuBinding.menu.findItem(R.id.action_search_content).apply {
            isVisible = searchViewExpanded
            isChecked = Settings.FILE_LIST_SEARCH_CONTENT.valueCompat
        }
        menuBinding.menu.findItem(R.id.action_search_regex).apply {
            isVisible = searchViewExpanded
            isChecked = Settings.FILE_LIST_SEARCH_REGEX.valueCompat
        }
        if (searchViewExpanded) {
            return
        }
        val viewType = viewModel.viewType
        val checkedViewTypeItem =
            if (viewType.isGrid) menuBinding.viewGridItem else menuBinding.viewListItem
        checkedViewTypeItem.isChecked = true
        val checkedSizeItemId = when (viewType.size) {
            FileItemSize.SMALL -> R.id.action_size_small
            FileItemSize.MEDIUM -> R.id.action_size_medium
            FileItemSize.LARGE -> R.id.action_size_large
        }
        menuBinding.menu.findItem(checkedSizeItemId).isChecked = true
        val sortOptions = viewModel.sortOptions
        val checkedSortByItem = when (sortOptions.by) {
            By.NAME -> menuBinding.sortByNameItem
            By.TYPE -> menuBinding.sortByTypeItem
            By.SIZE -> menuBinding.sortBySizeItem
            By.LAST_MODIFIED -> menuBinding.sortByLastModifiedItem
        }
        checkedSortByItem.isChecked = true
        menuBinding.sortOrderAscendingItem.isChecked = sortOptions.order == Order.ASCENDING
        menuBinding.sortDirectoriesFirstItem.isChecked = sortOptions.isDirectoriesFirst
        menuBinding.viewSortPathSpecificItem.isChecked = viewModel.isViewSortPathSpecific
    }

    private fun navigateUp() {
        collapseSearchView()
        viewModel.navigateUp()
    }

    private fun showNavigateToPathDialog() {
        NavigateToPathDialogFragment.show(currentPath, this)
    }

    private fun newTask() {
        openInNewTask(currentPath)
    }

    private fun refresh() {
        viewModel.askedForVolume = null
        viewModel.reload()
    }

    private fun setShowHiddenFiles(showHiddenFiles: Boolean) {
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(showHiddenFiles)
    }

    private fun onShowHiddenFilesChanged(showHiddenFiles: Boolean) {
        val changed = viewModel.searchShowsHidden?.let { it != showHiddenFiles } == true
        viewModel.searchShowsHidden = showHiddenFiles
        if (changed && viewModel.searchState.isSearching) {
            viewModel.refreshSearch()
        } else {
            onFileListChanged(viewModel.fileListStateful)
            if (changed) adapter.notifyItemRangeChanged(0, adapter.itemCount)
        }
        updateShowHiddenFilesMenuItem()
    }

    private fun visibleFiles(files: List<FileItem>): List<FileItem> =
        files.visibleInFileList(Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat)

    private fun canHideFromViewHere(): Boolean =
        viewModel.currentPath.supportsHideFromView(isVirtualList) && viewModel.pickOptions == null

    private fun updateAdapterFileList(files: List<FileItem>) {
        // An AI list keeps its own order (largest or newest first), like search results.
        adapter.replaceListAndIsSearching(files, viewModel.searchState.isSearching || showRequest != null)
        focusPath?.let { fileListReveal?.onListChanged(focusedFileIndex(adapter.list, it)) }
    }

    private fun updateShowHiddenFilesMenuItem() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val showHiddenFiles = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        menuBinding.showHiddenFilesItem.isChecked = showHiddenFiles
    }

    private fun copyPath() {
        copyPath(currentPath)
    }

    private fun openInTerminal() {
        val path = currentPath
        if (path.isLinuxPath) {
            val filePath = path.toFile().path
            val defaultApp = Settings.TERMINAL_APP.valueCompat
            val installedApps = Terminal.installedApps(requireContext())
            when (val decision = terminalOpenDecision(
                defaultApp, installedApps
            )) {
                is TerminalOpenDecision.Open -> openInTerminal(decision.app, filePath)
                is TerminalOpenDecision.Choose -> showTerminalChooser(decision.apps, filePath)
                TerminalOpenDecision.TermuxNotInstalled ->
                    showTermuxProblem(TermuxProblem.NOT_INSTALLED, null)
                TerminalOpenDecision.FallbackToTermHere ->
                    Terminal.openTermHere(filePath, requireContext())
            }
        } else {
            // TODO
        }
    }

    private fun showTerminalChooser(apps: List<TerminalApp>, path: String) {
        var selectedIndex = 0
        val alwaysUse = CheckBox(requireContext()).apply {
            setText(R.string.terminal_chooser_always_use)
        }
        val alwaysUseFrame = FrameLayout(requireContext()).apply {
            val side = requireContext().dpToDimensionPixelOffset(20)
            setPaddingRelative(side, 0, side, 0)
            addView(alwaysUse)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.file_list_action_open_in_terminal)
            .setSingleChoiceItems(apps.map(::terminalAppName).toTypedArray(), selectedIndex) {
                    _, which ->
                selectedIndex = which
            }
            .setView(alwaysUseFrame)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.terminal_chooser_open) { _, _ ->
                val app = apps[selectedIndex]
                if (alwaysUse.isChecked) {
                    Settings.TERMINAL_APP.putValue(app)
                }
                openInTerminal(app, path)
            }
            .show()
    }

    private fun terminalAppName(app: TerminalApp): String = getString(
        when (app) {
            TerminalApp.TERMUX -> R.string.terminal_app_termux
            TerminalApp.TERM_HERE -> R.string.terminal_app_term_here
            TerminalApp.ASK -> R.string.terminal_app_ask
        }
    )

    private fun openInTerminal(app: TerminalApp, path: String) {
        when (app) {
            TerminalApp.TERMUX -> openInTermuxWithPermission(path)
            TerminalApp.TERM_HERE -> Terminal.openTermHere(path, requireContext())
            TerminalApp.ASK -> showTerminalChooser(Terminal.installedApps(requireContext()), path)
        }
    }

    private fun openInTermuxWithPermission(path: String) {
        if (TerminalApp.TERMUX !in Terminal.installedApps(requireContext())) {
            pendingTermuxPath = null
            showTermuxProblem(TermuxProblem.NOT_INSTALLED, null)
            return
        }
        pendingTermuxPath = path
        when {
            requireContext().checkSelfPermissionCompat(Terminal.TERMUX_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED -> openInTermuxNow()
            shouldShowRequestPermissionRationale(Terminal.TERMUX_PERMISSION) ->
                showTermuxPermissionRationale()
            else -> requestTermuxPermissionLauncher.launch(Terminal.TERMUX_PERMISSION)
        }
    }

    private fun onRequestTermuxPermissionResult(isGranted: Boolean) {
        if (isGranted) {
            openInTermuxNow()
        } else if (shouldShowRequestPermissionRationale(Terminal.TERMUX_PERMISSION)) {
            showTermuxPermissionRationale()
        } else {
            showTermuxPermissionInSettingsRationale()
        }
    }

    private fun showTermuxPermissionRationale() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.termux_permission_title)
            .setMessage(R.string.termux_permission_message)
            .setNegativeButton(android.R.string.cancel) { _, _ -> pendingTermuxPath = null }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                requestTermuxPermissionLauncher.launch(Terminal.TERMUX_PERMISSION)
            }
            .show()
    }

    private fun showTermuxPermissionInSettingsRationale() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.termux_permission_title)
            .setMessage(R.string.termux_permission_settings_message)
            .setNegativeButton(android.R.string.cancel) { _, _ -> pendingTermuxPath = null }
            .setPositiveButton(R.string.open_settings) { _, _ ->
                requestTermuxPermissionInSettingsLauncher.launch(Unit)
            }
            .show()
    }

    private fun onRequestTermuxPermissionInSettingsResult(isGranted: Boolean) {
        if (isGranted) {
            openInTermuxNow()
        } else {
            pendingTermuxPath = null
            Snackbar.make(
                binding.contentLayout, R.string.termux_permission_required, Snackbar.LENGTH_LONG
            ).show()
        }
    }

    private fun openInTermuxNow() {
        val path = pendingTermuxPath ?: return
        pendingTermuxPath = null
        viewLifecycleOwner.lifecycleScope.launch {
            val context = requireContext()
            val error = CompletableDeferred<TermuxCommandError>()
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val result = intent.getBundleExtra(Terminal.TERMUX_RESULT_EXTRA) ?: return
                    if (result.getInt(Terminal.TERMUX_RESULT_ERROR_EXTRA, -1) > 0) {
                        error.complete(
                            TermuxCommandError(
                                result.getString(Terminal.TERMUX_RESULT_ERROR_MESSAGE_EXTRA)
                            )
                        )
                    }
                }
            }
            var receiverRegistered = false
            var started = false
            var commandError: TermuxCommandError? = null
            try {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(Terminal.termuxResultAction(context)),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
                receiverRegistered = true
                started = Terminal.openTermux(path, context)
                if (started) {
                    commandError = withTimeoutOrNull(TERMUX_ERROR_WAIT_MILLIS) { error.await() }
                }
            } finally {
                if (receiverRegistered) {
                    context.unregisterReceiver(receiver)
                }
            }
            when {
                !started -> showTermuxProblem(TermuxProblem.NOT_INSTALLED, null)
                commandError != null -> showTermuxProblem(
                    termuxProblem(commandError.message), commandError.message
                )
                // Termux cannot foreground its new session without overlay permission. Once the immediate
                // error window has passed, opening its activity reveals the session that Ordo just started.
                else -> startActivitySafe(Terminal.termuxActivityIntent())
            }
        }
    }

    private fun showTermuxProblem(problem: TermuxProblem, errmsg: String?) {
        when (problem) {
            TermuxProblem.EXTERNAL_APPS_DISABLED -> showTermuxCommandDialog(
                R.string.termux_error_external_apps_title,
                R.string.termux_error_external_apps_message,
                TERMUX_ALLOW_EXTERNAL_APPS_COMMAND
            )
            TermuxProblem.NO_STORAGE_ACCESS -> showTermuxCommandDialog(
                R.string.termux_error_storage_title,
                R.string.termux_error_storage_message,
                TERMUX_SETUP_STORAGE_COMMAND
            )
            TermuxProblem.NOT_INSTALLED -> MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.termux_error_not_installed_title)
                .setMessage(R.string.termux_error_not_installed_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.termux_error_get_termux) { _, _ ->
                    startActivitySafe(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))
                    )
                }
                .show()
            TermuxProblem.OTHER -> MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.termux_error_other_title)
                .setMessage(errmsg.orEmpty())
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun showTermuxCommandDialog(titleRes: Int, messageRes: Int, command: String) {
        val context = requireContext()
        val commandView = TextView(context).apply {
            text = command
            typeface = Typeface.MONOSPACE
            setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            setTextIsSelectable(true)
        }
        val horizontalPadding = dpToDimensionPixelSize(24)
        MaterialAlertDialogBuilder(context)
            .setTitle(titleRes)
            .setMessage(messageRes)
            .setView(commandView, horizontalPadding, dpToDimensionPixelSize(16), horizontalPadding, 0)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.termux_error_copy_and_open) { _, _ ->
                clipboardManager.primaryText = command
                context.showToast(R.string.termux_error_copied)
                startActivitySafe(Terminal.termuxActivityIntent())
            }
            .show()
    }

    override fun navigateTo(path: Path) {
        if (isVirtualList) {
            startActivity(FileListActivity.createViewIntent(path))
            requireActivity().finish()
            return
        }
        collapseSearchView()
        val state = layoutManager.onSaveInstanceState()
        viewModel.navigateTo(state!!, path)
    }

    override fun copyPath(path: Path) {
        clipboardManager.copyText(path.toUserFriendlyString(), requireContext())
    }

    override fun openInNewTask(path: Path) {
        startActivitySafe(FileListActivity.createNewTaskIntent(path))
    }

    private fun onPickOptionsChanged(pickOptions: PickOptions?) {
        binding.breadcrumbLayout.setPickerMode(pickOptions != null)
        navigationFragment.setHomeVisible(pickOptions == null)
        val title = if (pickOptions == null) {
            showRequest?.title ?: getString(homeCategory?.titleRes ?: R.string.file_list_title)
        } else {
            val count = if (pickOptions.allowMultiple) Int.MAX_VALUE else 1
            when (pickOptions.mode) {
                PickOptions.Mode.OPEN_FILE ->
                    getQuantityString(R.plurals.file_list_title_open_file, count)
                PickOptions.Mode.CREATE_FILE -> getString(R.string.file_list_title_create_file)
                PickOptions.Mode.OPEN_DIRECTORY ->
                    getQuantityString(R.plurals.file_list_title_open_directory, count)
                PickOptions.Mode.LINK_TARGET -> getString(R.string.file_list_title_link_target)
            }
        }
        requireActivity().title = title
        updateFolderTitle()
        pickOptions?.label?.let { binding.toolbar.subtitle = it }
        updateSelectAllMenuItem()
        updateOverlayToolbar()
        updateBottomToolbar()
        adapter.pickOptions = pickOptions
    }

    private fun updateSelectAllMenuItem() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val pickOptions = viewModel.pickOptions
        menuBinding.selectAllItem.isVisible = pickOptions == null || pickOptions.allowMultiple
    }

    private fun pickFiles(files: FileItemSet) {
        pickPaths(files.mapTo(linkedSetOf()) { it.path })
    }

    // The provider never creates a file (see FileProvider.openLocal): another app gets the URI of a file that exists.
    private fun createDocumentAndPick(path: Path) {
        if (isOwnStart) {
            pickPaths(linkedSetOf(path))
            return
        }
        if (requireContext().isAppPrivatePath(path)) {
            showToast(R.string.file_list_pick_private)
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { Files.createFile(path) }
            } catch (e: Exception) {
                // Also a read-only place, such as a folder in an archive, which is no IOException.
                // Closed meanwhile: a failure comes through even then, but nobody is left to tell.
                ensureActive()
                showToast(
                    getString(
                        R.string.file_job_create_error_message_format, path.fileName.toString(),
                        e.toUserMessage(requireContext())
                    )
                )
                return@launch
            }
            pickPaths(linkedSetOf(path))
        }
    }

    private fun pickPaths(paths: LinkedHashSet<Path>, replaced: WriteVersion? = null) {
        // The user can browse anywhere from a start folder: never hand private storage to another app.
        if (!isOwnStart && paths.any { requireContext().isAppPrivatePath(it) }) {
            showToast(R.string.file_list_pick_private)
            return
        }
        val intent = Intent().apply {
            val pickOptions = viewModel.pickOptions!!
            if (paths.size == 1) {
                val path = paths.single()
                data = path.fileProviderUri
                extraPath = path
            } else {
                val mimeTypes = pickOptions.mimeTypes.map { it.value }
                val items = paths.map { ClipData.Item(it.fileProviderUri) }
                clipData = ClipData::class.create(null, mimeTypes, items)
                extraPathList = paths.toList()
            }
            var flags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            if (!pickOptions.readOnly) {
                flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            }
            addFlags(flags)
            if (replaced != null && isOwnStart) {
                val (time, size) = replaced.stamp!!
                putExtra(FileListActivity.EXTRA_REPLACED_TIME, "$time")
                putExtra(FileListActivity.EXTRA_REPLACED_SIZE, size)
                putExtra(FileListActivity.EXTRA_REPLACED_DIGEST, replaced.digest!!.toBytes())
            }
        }
        requireActivity().run {
            setResult(Activity.RESULT_OK, intent)
            try {
                finish()
            } catch (e: RuntimeException) {
                // The other app gets the list through Android, which passes only so much.
                if (e.cause !is TransactionTooLargeException) throw e
                setResult(Activity.RESULT_CANCELED)
                showToast(R.string.too_many_files)
            }
        }
    }

    // Loading and failed reads may have no rows yet. Keep the selection for the
    // next complete list, but never offer actions on paths missing from this one.
    private var visibleSelection = fileItemSetOf()

    private fun onSelectedFilesChanged(files: FileItemSet) {
        visibleSelection = adapter.visibleSelection(files)
        updateOverlayToolbar()
        adapter.replaceSelectedFiles(visibleSelection)
    }

    private fun updateOverlayToolbar() {
        val files = visibleSelection
        if (files.isEmpty()) {
            updateSelectionBar(null)
            if (overlayActionMode.isActive) {
                overlayActionMode.finish()
            }
            return
        }
        val pickOptions = viewModel.pickOptions
        if (pickOptions != null) {
            overlayActionMode.title = getString(R.string.file_list_select_title_format, files.size)
            overlayActionMode.setMenuResource(R.menu.file_list_pick)
            val menu = overlayActionMode.menu
            val isOpen = when (pickOptions.mode) {
                PickOptions.Mode.OPEN_FILE, PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.LINK_TARGET -> true
                PickOptions.Mode.CREATE_FILE -> false
            }
            menu.findItem(R.id.action_open).isVisible = isOpen
            menu.findItem(R.id.action_create).isVisible = !isOpen
            menu.findItem(R.id.action_select_all).isVisible = pickOptions.allowMultiple
        } else {
            overlayActionMode.title = getString(R.string.file_list_select_title_format, files.size)
            if (Settings.isNewDesign) overlayActionMode.subtitle = getSelectionFacts(files)
            overlayActionMode.setMenuResource(R.menu.file_list_select)
            val menu = overlayActionMode.menu
            // The toolbar of the new design holds none of them, see updateSelectionBar.
            if (Settings.isNewDesign) menu.forEach { it.isVisible = true }
            // The selection bar hid these last time; start from visible, the rules below decide.
            SELECTION_BAR_ACTIONS.forEach { (_, itemId) -> menu.findItem(itemId).isVisible = true }
            menu.findItem(R.id.action_folder_color).isVisible = files.all { it.canSetFolderColor }
            menu.findItem(R.id.actionPlaySelection).isVisible = canPlaySelection(files)
            val isAnyFileReadOnly = files.any { it.path.fileSystem.isReadOnly }
            menu.findItem(R.id.action_cut).isVisible = !isAnyFileReadOnly
            val areAllFilesArchivePaths = files.all { it.path.isArchivePath }
            val isAnyFileArchivePath = files.any { it.path.isArchivePath }
            menu.findItem(R.id.action_move_to).isVisible =
                !isAnyFileReadOnly && !isAnyFileArchivePath
            menu.findItem(R.id.action_copy_to).isVisible = !isAnyFileArchivePath
            // Only plain local files: a symbolic link would leave its target unprotected.
            menu.findItem(R.id.action_move_to_vault).isVisible = !isAnyFileReadOnly &&
                files.all { it.path.isLinuxPath && it.attributesNoFollowLinks.isRegularFile }
            menu.findItem(R.id.action_rename).isVisible =
                files.size > 1 || !isAnyFileReadOnly && !isAnyFileArchivePath
            menu.findItem(R.id.action_copy)
                .setIcon(
                    if (areAllFilesArchivePaths) {
                        R.drawable.extract_icon_control_normal_24dp
                    } else {
                        R.drawable.copy_icon_control_normal_24dp
                    }
                )
                .setTitle(
                    if (areAllFilesArchivePaths) {
                        R.string.file_list_select_action_extract
                    } else {
                        R.string.copy
                    }
                )
            menu.findItem(R.id.action_delete).isVisible = !isAnyFileReadOnly
            menu.findItem(R.id.action_paste_image_settings).isVisible = EditRecipeClipboard.load() != null
            val areAllFilesArchiveFiles = files.all { it.isArchiveFile }
            menu.findItem(R.id.action_extract).isVisible = areAllFilesArchiveFiles
            val isCurrentPathReadOnly = viewModel.currentPath.fileSystem.isReadOnly
            menu.findItem(R.id.action_archive).isVisible = !isCurrentPathReadOnly && !isVirtualList
            // Share of a directory URI is broken; the single-item menu already hides it for folders.
            menu.findItem(R.id.action_share).isVisible = files.none { it.attributes.isDirectory }
            val hideHere = canHideFromViewHere()
            val showHidden = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
            val anyUserHidden = files.any { it.hiddenFromViewInList() }
            val allUserHidden = files.all { it.hiddenFromViewInList() }
            menu.findItem(R.id.action_hide_from_view).isVisible = hideHere && !allUserHidden
            menu.findItem(R.id.action_unhide_from_view).isVisible = hideHere && showHidden && anyUserHidden
        }
        updateSelectionBar(if (pickOptions == null) overlayActionMode.menu else null)
        if (!overlayActionMode.isActive) {
            binding.appBarLayout.setExpanded(true)
            pinToolbar(true)
            binding.appBarLayout.addOnOffsetChangedListener(
                AppBarLayoutExpandHackListener(binding.recyclerView)
            )
            overlayActionMode.start(object : ToolbarActionMode.Callback {
                override fun onToolbarActionModeMenuItemClicked(
                    toolbarActionMode: ToolbarActionMode,
                    item: MenuItem
                ): Boolean = onOverlayActionModeMenuItemClicked(item)

                override fun onToolbarActionModeFinished(toolbarActionMode: ToolbarActionMode) {
                    onOverlayActionModeFinished()
                }
            })
        }
    }

    /** Which ones are selected, or for files alone how much they take; how many the title says. */
    private fun getSelectionFacts(files: FileItemSet): String =
        if (files.any { it.attributes.isDirectory && it.contentSize == null }) {
            files.asSequence().take(5).joinToString(", ") { it.name }
        } else {
            files.sumOf { it.size }.asFileSize().formatHumanReadable(requireContext())
        }

    // The main selection actions move from the top toolbar to a labeled bar at the bottom; the
    // menu stays the single source of truth for which actions apply.
    private fun updateSelectionBar(menu: Menu?) {
        val selectionBar = requireView().findViewById<ViewGroup>(R.id.selectionBar)
        if (menu != null && !selectionBar.isVisible) {
            // Slides up from the bottom edge instead of popping in.
            selectionBar.translationY = selectionBar.resources.displayMetrics.density * 72
            selectionBar.animate().translationY(0f).setDuration(220)
                .setInterpolator(DecelerateInterpolator()).start()
        }
        selectionBar.isVisible = menu != null
        updateFade()
        updateSpeedDial()
        updateMiniPlacement()
        if (menu == null) {
            return
        }
        for ((buttonId, itemId) in SELECTION_BAR_ACTIONS) {
            val item = menu.findItem(itemId)
            selectionBar.findViewById<MaterialButton>(buttonId).apply {
                isVisible = item.isVisible
                text = item.title
                icon = item.icon
                setOnClickListener { onOverlayActionModeMenuItemClicked(item) }
                if (Settings.isNewDesign) setIconResource(fileActionIcon(item))
            }
            item.isVisible = false
        }
        if (Settings.isNewDesign) {
            // The bar's "More" opens the others; the same three dots at the top would be there twice.
            moreItems = menu.children.filter { it.isVisible }.toList()
            moreItems.forEach { it.isVisible = false }
            // The one people need while they are choosing has its place beside the count as well.
            menu.findItem(R.id.action_select_all).apply {
                isVisible = true
                // In words, as nobody knew the sign; that stands where the words would push the count away.
                val configuration = resources.configuration
                if (configuration.screenWidthDp < 360 || configuration.fontScale > 1.15f) {
                    setIcon(R.drawable.select_all_line_icon_24dp)
                }
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                MenuItemCompat.setIconTintList(
                    this, ColorStateList.valueOf(requireContext().getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
                )
            }
        }
        selectionBar.findViewById<MaterialButton>(R.id.selectionMoreButton).apply {
            setText(R.string.file_list_selection_more)
            setIconResource(
                if (Settings.isNewDesign) R.drawable.more_line_icon_24dp else R.drawable.more_vertical_icon_white_24dp
            )
            setOnClickListener { showSelectionMoreMenu(it) }
        }
    }

    // The toolbar's own overflow would open at the top of the screen, far from the thumb that tapped "More" at the
    // bottom. Overflow style also overlaps its anchor, so a y-offset of 0 on the button covers the selection bar on a
    // short landscape screen. Same menu and clicks, anchored to the bar, no overlap, growing upwards.
    @SuppressLint("RestrictedApi")
    private fun showSelectionMoreMenu(anchor: View) {
        val menu = binding.overlayToolbar.menu as? MenuBuilder ?: return
        val selectionBar = requireView().findViewById<View>(R.id.selectionBar)
        // A snapshot, not the toolbar's live menu: a selection change rebuilds that menu, and a closing popup (no
        // longer a presenter, still fading out) then holds a list whose count changed unnoticed; leaving touch mode
        // relaid it out and crashed (IllegalStateException in MenuDropDownListView, monkey on the Tab, 08.12.).
        val snapshot = MenuBuilder(requireContext())
        for (item in if (Settings.isNewDesign) moreItems else menu.nonActionItems) {
            val entry = snapshot.add(item.groupId, item.itemId, item.order, item.title)
            if (Settings.isNewDesign) {
                entry.setIcon(fileActionIcon(item))
                MenuItemCompat.setIconTintList(
                    entry, ColorStateList.valueOf(
                        requireContext().getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant)
                    )
                )
            } else {
                entry.setIcon(item.icon)
            }
        }
        snapshot.setCallback(object : MenuBuilder.Callback {
            override fun onMenuItemSelected(builder: MenuBuilder, item: MenuItem): Boolean =
                menu.findItem(item.itemId)?.let { onOverlayActionModeMenuItemClicked(it) } ?: false

            override fun onMenuModeChange(builder: MenuBuilder) {}
        })
        SelectionMorePopup.show(snapshot, selectionBar, anchor)
    }

    private fun onOverlayActionModeMenuItemClicked(item: MenuItem): Boolean {
        // A popup can outlive the last selected row during a refresh.
        if (visibleSelection.isEmpty()) return false
        return when (item.itemId) {
            R.id.actionPlaySelection -> {
                playSelection(visibleSelection)
                true
            }
            R.id.action_open -> {
                pickFiles(visibleSelection)
                true
            }
            R.id.action_create -> {
                confirmReplaceFile(visibleSelection.single())
                true
            }
            R.id.action_cut -> {
                cutFiles(visibleSelection)
                true
            }
            R.id.action_copy -> {
                copyFiles(visibleSelection)
                true
            }
            R.id.action_folder_color -> {
                showFolderColorDialog(visibleSelection)
                true
            }
            R.id.action_rename -> {
                val files = visibleSelection
                if (files.size == 1) {
                    showRenameFileDialog(files.single())
                } else {
                    if (files.any { it.path.isArchivePath || VaultProvider.isVault(it.path) || it.path.fileSystem.isReadOnly }) {
                        showToast(R.string.batch_unsupported)
                        return true
                    }
                    // Search results and grouped lists need not follow the folder's comparator.
                    val selected = files.mapTo(hashSetOf()) { it.path }
                    val inListOrder = FileItemSet()
                    for (i in 0 until adapter.itemCount) {
                        val file = adapter.getItem(i)
                        if (file.path in selected) inListOrder.add(file)
                    }
                    if (inListOrder.size != files.size) {
                        showToast(R.string.file_job_reason_gone)
                        return true
                    }
                    BatchRenameDialogFragment.show(inListOrder, this)
                }
                viewModel.selectFiles(files, false)
                true
            }
            R.id.action_copy_to -> {
                transferFilesTo(visibleSelection, true)
                true
            }
            R.id.action_move_to -> {
                transferFilesTo(visibleSelection, false)
                true
            }
            R.id.action_move_to_vault -> {
                confirmMoveToVault(visibleSelection)
                true
            }
            R.id.action_delete -> {
                confirmDeleteFiles(visibleSelection)
                true
            }
            R.id.action_extract -> {
                extractFiles(visibleSelection)
                true
            }
            R.id.action_archive -> {
                showCreateArchiveDialog(visibleSelection)
                true
            }
            R.id.action_share -> {
                shareFiles(visibleSelection)
                true
            }
            R.id.action_paste_image_settings -> {
                val recipe = EditRecipeClipboard.load()
                if (recipe != null) {
                    val files = visibleSelection
                    val targets = files.map { file ->
                        val path = file.path
                        RecipeBatchTarget(
                            file.name,
                            path.takeIf { it.isLinuxPath && !it.isArchivePath && exactName(it) }?.toFile()
                        )
                    }
                    showRecipePasteDialog(targets, recipe, showExportChoice = true) {
                        viewModel.selectFiles(files, false)
                    }
                }
                true
            }
            R.id.action_select_all -> {
                selectAllFiles()
                true
            }
            R.id.action_hide_from_view -> {
                hideFromView(visibleSelection)
                true
            }
            R.id.action_unhide_from_view -> {
                unhideFromView(visibleSelection)
                true
            }
            else -> false
        }
    }

    private fun hideFromView(files: FileItemSet) {
        // Undo brings back only what this step hid.
        val paths = files.map { it.path }.filterNot(HiddenFromView::contains)
        if (paths.isEmpty()) return
        HiddenFromView.add(paths) { hidden ->
            if (view == null) return@add
            if (!hidden) {
                showToast(R.string.file_list_hide_from_view_limit_message)
                return@add
            }
            viewModel.selectFiles(files, false)
            hideFromViewSnackbar?.dismiss()
            hideFromViewSnackbar = Snackbar.make(
                binding.contentLayout,
                getQuantityString(
                    R.plurals.file_list_hide_from_view_message_format, paths.size, paths.size
                ),
                UNDO_DURATION_MILLIS
            ).setAction(R.string.trash_undo_action) {
                HiddenFromView.remove(paths)
            }.apply {
                // Like the trash's Undo: clear of the floating button.
                if (binding.speedDialView.isShown) anchorView = binding.speedDialView
            }.also { it.show() }
        }
    }

    private fun unhideFromView(files: FileItemSet) {
        if (files.isEmpty()) return
        HiddenFromView.remove(files.map { it.path })
        viewModel.selectFiles(files, false)
    }

    private fun onOverlayActionModeFinished() {
        pinToolbar(false)
        if (visibleSelection.isNotEmpty()) viewModel.clearSelectedFiles()
    }

    // A landscape phone scrolls the toolbar away (values-land); during a selection it holds the count and Close, so
    // it stays (A15 landscape, rc1b: "2 selected" was scrolled off screen).
    private fun pinToolbar(pinned: Boolean) {
        val bar = binding.toolbar.parent as View
        val params = bar.layoutParams as AppBarLayout.LayoutParams
        params.scrollFlags = if (pinned) 0 else resources.getInteger(R.integer.file_list_toolbar_scroll_flags)
        bar.layoutParams = params
    }

    private fun confirmReplaceFile(file: FileItem, setFileName: Boolean = true) {
        if (setFileName) {
            val fileName = file.name
            binding.bottomCreateFileNameEdit.setText(fileName)
            binding.bottomCreateFileNameEdit.setSelection(
                0, fileName.asFileName().baseName.length
            )
        }
        // What stands there while the question is on the screen is what the answer is about.
        shown = if (!isOwnStart) null else viewLifecycleOwner.lifecycleScope.async(Dispatchers.IO) {
            val stamp = file.attributes.run { lastModifiedTime() to size() }
            try {
                WriteVersion.of(file.path, stamp)
            } catch (e: IOException) {
                WriteVersion(stamp, ByteString.EMPTY)
            }
        }
        ConfirmReplaceFileDialogFragment.show(file, this)
    }

    override fun replaceFile(file: FileItem) {
        val shown = shown
        viewLifecycleOwner.lifecycleScope.launch {
            // Null after the screen was made anew: then nobody knows, and it is asked again.
            pickPaths(
                linkedSetOf(file.path), shown?.await() ?: WriteVersion(file.attributes.run { lastModifiedTime() to size() }, ByteString.EMPTY)
            )
        }
    }

    private var shown: Deferred<WriteVersion>? = null

    private fun cutFiles(files: FileItemSet) {
        viewModel.addToPasteState(false, files)
        viewModel.selectFiles(files, false)
    }

    private fun copyFiles(files: FileItemSet) {
        viewModel.addToPasteState(true, files)
        viewModel.selectFiles(files, false)
    }

    private fun transferFilesTo(files: FileItemSet, copy: Boolean) {
        pendingTransfer = copy to makePathListForJob(files)
        viewModel.selectFiles(files, false)
        pickTransferTargetLauncher.launch(viewModel.currentPath)
    }

    private fun onTransferTargetPicked(target: Path?) {
        val (copy, paths) = pendingTransfer ?: return
        pendingTransfer = null
        target ?: return
        if (copy) {
            FileJobService.copy(paths, target, requireContext())
        } else {
            FileJobService.move(paths, target, requireContext())
        }
    }

    override fun transferFileTo(file: FileItem, copy: Boolean) {
        transferFilesTo(fileItemSetOf(file), copy)
    }

    private fun confirmDeleteFiles(files: FileItemSet) {
        ConfirmDeleteFilesDialogFragment.show(files, this)
    }

    override fun deleteFiles(files: FileItemSet, permanently: Boolean) {
        FileJobService.delete(
            makePathListForJob(files), requireContext(), permanently, viewModel.trashUndo::offer
        )
        viewModel.selectFiles(files, false)
    }

    private fun confirmMoveToVault(files: FileItemSet) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.vault_move_title)
            .setMessage(
                requireContext().getQuantityString(
                    R.plurals.vault_move_message_format, files.size, files.size
                )
            )
            .setPositiveButton(R.string.vault_move_confirm_action) { _, _ ->
                FileJobService.moveToVault(makePathListForJob(files), requireContext())
                viewModel.selectFiles(files, false)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun extractFiles(files: FileItemSet) {
        copyFiles(files.mapTo(fileItemSetOf()) { it.createDummyArchiveRoot() })
        viewModel.selectFiles(files, false)
    }

    private fun showCreateArchiveDialog(files: FileItemSet) {
        CreateArchiveDialogFragment.show(files, this)
    }

    override fun archive(
        files: FileItemSet,
        name: String,
        format: Int,
        filter: Int,
        password: String?
    ) {
        // A category or an AI list has no folder of its own: beside the first of the files then.
        val directory = if (isVirtualList) files.first().path.parent ?: return else viewModel.currentPath
        val archiveFile = directory.resolve(name)
        FileJobService.archive(
            makePathListForJob(files), archiveFile, format, filter, password, requireContext()
        )
        viewModel.selectFiles(files, false)
    }

    private fun shareFiles(files: FileItemSet) {
        shareFiles(files.map { it.path }, files.map { it.mimeType })
        viewModel.selectFiles(files, false)
    }

    private fun selectAllFiles() {
        adapter.selectAllFiles()
    }

    private fun onPasteStateChanged(pasteState: PasteState) {
        updateBottomToolbar()
    }

    private fun updateBottomToolbar() {
        viewModel.pasteState.let { state ->
            adapter.cutPaths = if (state.copy) emptySet() else state.files.mapTo(hashSetOf()) { it.path }
        }
        val pickOptions = viewModel.pickOptions
        if (pickOptions != null) {
            bottomActionMode.setMenuResource(R.menu.file_list_pick_bottom)
            val menu = bottomActionMode.menu
            when (pickOptions.mode) {
                PickOptions.Mode.CREATE_FILE -> {
                    bottomActionMode.title = null
                    binding.bottomCreateFileNameEdit.isVisible = true
                    val createMenuItem = menu.findItem(R.id.action_create)
                    binding.bottomCreateFileNameEdit.setOnEditorConfirmActionListener {
                        onBottomActionModeMenuItemClicked(createMenuItem)
                    }
                    if (!viewModel.isCreateFileNameEditInitialized) {
                        val fileName = pickOptions.fileName!!
                        binding.bottomCreateFileNameEdit.setText(fileName)
                        binding.bottomCreateFileNameEdit.setSelection(
                            0, fileName.asFileName().baseName.length
                        )
                        binding.bottomCreateFileNameEdit.requestFocus()
                        viewModel.isCreateFileNameEditInitialized = true
                    }
                    menu.findItem(R.id.action_open).isVisible = false
                    createMenuItem.isVisible = true
                }
                PickOptions.Mode.OPEN_DIRECTORY, PickOptions.Mode.LINK_TARGET -> {
                    val path = viewModel.currentPath
                    val navigationRoot = NavigationRootMapLiveData.valueCompat[path]
                    val name = navigationRoot?.getName(requireContext()) ?: path.name
                    bottomActionMode.title =
                        getString(R.string.file_list_open_current_directory_format, name)
                    binding.bottomCreateFileNameEdit.isVisible = false
                    menu.findItem(R.id.action_open).isVisible = true
                    menu.findItem(R.id.action_create).isVisible = false
                }
                else -> {
                    if (bottomActionMode.isActive) {
                        bottomActionMode.finish()
                    }
                    return
                }
            }
        } else {
            val pasteState = viewModel.pasteState
            val files = pasteState.files
            if (files.isEmpty()) {
                if (bottomActionMode.isActive) {
                    bottomActionMode.finish()
                }
                return
            }
            // Category / AI lists hide breadcrumbs; paste would hit the hidden default folder.
            // Finish without clearing paste state so leaving the list brings the bar back.
            if (isVirtualList) {
                if (bottomActionMode.isActive) {
                    suppressPasteClear = true
                    bottomActionMode.finish()
                    suppressPasteClear = false
                }
                return
            }
            val areAllFilesArchivePaths = files.all { it.path.isArchivePath }
            bottomActionMode.title = getString(
                if (pasteState.copy) {
                    if (areAllFilesArchivePaths) {
                        R.string.file_list_paste_extract_title_format
                    } else {
                        R.string.file_list_paste_copy_title_format
                    }
                } else {
                    R.string.file_list_paste_move_title_format
                }, files.size
            )
            // Nothing is selected any more: the button beside it says what happens to them.
            if (Settings.isNewDesign && !areAllFilesArchivePaths) {
                bottomActionMode.title = getQuantityString(R.plurals.file_list_item_count, files.size, files.size)
            }
            binding.bottomCreateFileNameEdit.isVisible = false
            bottomActionMode.setMenuResource(R.menu.file_list_paste)
            val isCurrentPathReadOnly = viewModel.currentPath.fileSystem.isReadOnly
            bottomActionMode.menu.findItem(R.id.action_paste)
                .setTitle(
                    when {
                        areAllFilesArchivePaths -> R.string.file_list_paste_action_extract_here
                        pasteState.copy -> R.string.file_list_paste_action_copy_here
                        else -> R.string.file_list_paste_action_move_here
                    }
                )
                .isEnabled = !isCurrentPathReadOnly
        }
        if (!bottomActionMode.isActive) {
            bottomActionMode.start(object : ToolbarActionMode.Callback {
                override fun onToolbarNavigationIconClicked(toolbarActionMode: ToolbarActionMode) {
                    onBottomToolbarNavigationIconClicked()
                }

                override fun onToolbarActionModeMenuItemClicked(
                    toolbarActionMode: ToolbarActionMode,
                    item: MenuItem
                ): Boolean = onBottomActionModeMenuItemClicked(item)

                override fun onToolbarActionModeFinished(toolbarActionMode: ToolbarActionMode) {
                    onBottomActionModeFinished()
                }
            })
        }
    }

    private fun onBottomToolbarNavigationIconClicked() {
        val pickOptions = viewModel.pickOptions
        if (pickOptions != null) {
            requireActivity().finish()
        } else {
            bottomActionMode.finish()
        }
    }

    private fun onBottomActionModeMenuItemClicked(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_open -> {
                pickPaths(linkedSetOf(viewModel.currentPath))
                true
            }
            R.id.action_create -> {
                val fileName = binding.bottomCreateFileNameEdit.text.toString()
                if (fileName.isEmpty()) {
                    showToast(R.string.file_list_create_file_name_error_empty)
                } else if (fileName.asFileNameOrNull() == null) {
                    showToast(R.string.file_list_create_file_name_error_invalid)
                } else {
                    val file = getFileWithName(fileName)
                    if (file != null) {
                        confirmReplaceFile(file, false)
                    } else {
                        val path = viewModel.currentPath.resolve(fileName)
                        createDocumentAndPick(path)
                    }
                }
                true
            }
            R.id.action_paste -> {
                pasteFiles(currentPath)
                true
            }
            else -> false
        }

    private fun onBottomActionModeFinished() {
        if (suppressPasteClear) return
        val pickOptions = viewModel.pickOptions
        if (pickOptions == null) {
            viewModel.clearPasteState()
        }
    }

    private fun pasteFiles(targetDirectory: Path) {
        val pasteState = viewModel.pasteState
        if (viewModel.pasteState.copy) {
            FileJobService.copy(
                makePathListForJob(pasteState.files), targetDirectory, requireContext()
            )
        } else {
            FileJobService.move(
                makePathListForJob(pasteState.files), targetDirectory, requireContext()
            )
        }
        viewModel.clearPasteState()
    }

    private fun makePathListForJob(files: FileItemSet): List<Path> =
        files.map { it.path }.sortedBy { it.toUri() }

    private fun onFileNameEllipsizeChanged(fileNameEllipsize: TextUtils.TruncateAt) {
        adapter.nameEllipsize = fileNameEllipsize
    }

    override fun showFolderColorDialog(files: Collection<FileItem>) {
        FolderColorDialogFragment.show(files, this)
    }

    override fun clearSelectedFiles() {
        viewModel.clearSelectedFiles()
    }

    override fun selectFile(file: FileItem, selected: Boolean) {
        selectFiles(fileItemSetOf(file), selected)
    }

    override fun selectFiles(files: FileItemSet, selected: Boolean) {
        // A first check starts a new selection even if a partial listing still has pending paths.
        if (selected && files.isNotEmpty() && visibleSelection.isEmpty()) {
            viewModel.replaceSelectedFiles(files)
        } else {
            viewModel.selectFiles(files, selected)
        }
    }

    override fun openFile(file: FileItem) {
        val pickOptions = viewModel.pickOptions
        if (pickOptions != null) {
            if (file.attributes.isDirectory) {
                navigateTo(file.path)
            } else {
                when (pickOptions.mode) {
                    PickOptions.Mode.OPEN_FILE, PickOptions.Mode.LINK_TARGET -> pickFiles(fileItemSetOf(file))
                    PickOptions.Mode.CREATE_FILE -> confirmReplaceFile(file)
                    PickOptions.Mode.OPEN_DIRECTORY -> {}
                }
            }
            return
        }
        if (file.isOrdoLink) {
            openLink(file.path)
            return
        }
        if (file.mimeType.isApk) {
            openApk(file)
            return
        }
        if (file.isListable) {
            if (file.isArchiveFile) OpenArchiveDialogFragment.show(file, this) else openListable(file.listablePath)
            return
        }
        openFileWithIntent(file, false)
    }

    private fun openApk(file: FileItem) {
        if (!file.isListable) {
            installApk(file)
            return
        }
        when (Settings.OPEN_APK_DEFAULT_ACTION.valueCompat) {
            OpenApkDefaultAction.INSTALL -> installApk(file)
            OpenApkDefaultAction.VIEW -> viewApk(file)
            OpenApkDefaultAction.ASK -> OpenApkDialogFragment.show(file, this)
        }
    }

    override fun installApk(file: FileItem) {
        val path = file.path
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (!path.isArchivePath) path.fileProviderUri else null
        } else {
            // PackageInstaller only supports file URI before N.
            if (path.isLinuxPath) Uri.fromFile(path.toFile()) else null
        }
        if (uri != null) {
            startActivitySafe(uri.createInstallPackageIntent())
        } else {
            FileJobService.installApk(path, requireContext())
        }
    }

    override fun openArchive(file: FileItem) {
        openListable(file.listablePath)
    }

    override fun extractArchive(file: FileItem) {
        pendingTransfer = true to listOf(file.path.createArchiveRootPath())
        // The folder it lies in is where most people want it.
        pickTransferTargetLauncher.launch(file.path.parent ?: viewModel.currentPath)
    }

    override fun viewApk(file: FileItem) {
        openListable(file.listablePath)
    }

    // From a home category the file list opens on top of it, so back returns to the category list.
    private fun openListable(path: Path) {
        if (isVirtualList) {
            startActivity(FileListActivity.createViewIntent(path))
        } else {
            navigateTo(path)
        }
    }

    override fun openFileWith(file: FileItem) {
        openFileWithIntent(file, true)
    }

    private fun openFileWithIntent(file: FileItem, withChooser: Boolean, isReadOnly: Boolean = false) {
        val path = file.path
        val mimeType = file.mimeType.viewTypeFor(file.name)
        if (path.isArchivePath) {
            FileJobService.open(path, mimeType, withChooser, requireContext())
        } else {
            // A kind the user handed to other apps opens like a type Ordo has no viewer for (#497).
            val own = !withChooser && !OpenWith.handsOver(requireContext(), path, mimeType)
            val intent = (if (isReadOnly) path.fileProviderUri.createViewIntent(mimeType) else path.createOpenIntent(mimeType))
                .apply {
                    // Token only after the intent is explicit. The chooser and other image apps must not see it.
                    if (own && mimeType.isImage) {
                        setClass(requireContext(), ImageViewerActivity::class.java)
                    }
                    if (own && mimeType.canOpenAsText(file.name)) {
                        setClass(requireContext(), TextEditorInternalActivity::class.java)
                    }
                    // The neighbours' paths are for Ordo's viewer: none of them when the tap goes to another app.
                    if (own) maybeAddImageViewerActivityExtras(this, path, mimeType)
                    // PDFs open in Ordo's own viewer; "Open with" still offers every other app.
                    if (own && mimeType.value == "application/pdf") {
                        setClass(requireContext(), PdfViewerActivity::class.java)
                        FileListOrigin.stamp(this)
                    } else if (own && mimeType.isPlayableAudio) {
                        setClass(requireContext(), AudioPlayerActivity::class.java)
                    } else if (own && mimeType.isVideo) {
                        setClass(requireContext(), VideoPlayerActivity::class.java)
                    }
                    if (component != null) extraPath = path
                }
                .let {
                    if (withChooser) {
                        val initialIntents = mutableListOf(
                            EditFileActivity::class.createIntent()
                                .putArgs(EditFileActivity.Args(path, mimeType)),
                            OpenFileAsDialogActivity::class.createIntent()
                                .putArgs(OpenFileAsDialogFragment.Args(path))
                        )
                        // The system chooser shows only the first two extra entries (MAX_EXTRA_INITIAL_INTENTS):
                        // for a text file Ordo's editor takes Edit's place (Edit's own chooser offered the editor too).
                        if (mimeType.canOpenAsText(file.name)) {
                            initialIntents[0] =
                                Intent(it).apply { extraPath = path }
                                    .setClass(requireContext(), TextEditorInternalActivity::class.java)
                        }
                        OpenWith.remember(path, mimeType, it.data)
                        it.withChooser(*initialIntents.toTypedArray())
                            .withoutExportedTextEditor(requireContext())
                    } else {
                        it
                    }
                }
            // Capture the list at the tap, before looking up an existing window. Only a new
            // player needs a queue token.
            val queue = if (own) playerQueue(path, mimeType) else null
            viewLifecycleOwner.lifecycleScope.launch {
                val audioOnly = own && mimeType.isVideo && path.isAudioOnlyWebm()
                if (audioOnly) intent.setClass(requireContext(), AudioPlayerActivity::class.java)
                OwnWindow.launch(requireActivity(), path, intent, file.name) { target ->
                    if (audioOnly) target.putPlayerQueue(listOf(path), 0)
                    else if (queue != null) target.putPlayerQueue(queue.paths, queue.startIndex)
                    startActivitySafe(target)
                }
            }
        }
    }

    private fun maybeAddImageViewerActivityExtras(intent: Intent, path: Path, mimeType: MimeType) {
        if (!mimeType.isImage) {
            return
        }
        var paths = mutableListOf<Path>()
        // We need the ordered list from our adapter instead of the list from FileListLiveData.
        for (index in 0..<adapter.itemCount) {
            val file = adapter.getItem(index)
            val filePath = file.path
            if (file.mimeType.isImage || filePath == path) {
                paths.add(filePath)
            }
        }
        var position = paths.indexOf(path)
        if (position == -1) {
            return
        }
        // HACK: Don't send too many paths to avoid TransactionTooLargeException.
        if (paths.size > IMAGE_VIEWER_ACTIVITY_PATH_LIST_SIZE_MAX) {
            val start = (position - IMAGE_VIEWER_ACTIVITY_PATH_LIST_SIZE_MAX / 2)
                .coerceIn(0, paths.size - IMAGE_VIEWER_ACTIVITY_PATH_LIST_SIZE_MAX)
            paths = paths.subList(start, start + IMAGE_VIEWER_ACTIVITY_PATH_LIST_SIZE_MAX)
            position -= start
        }
        ImageViewerActivity.putExtras(intent, paths, position)
    }

    private fun canPlaySelection(files: FileItemSet): Boolean =
        files.isNotEmpty() && files.none { it.isListable || it.path.isArchivePath || VaultProvider.isVault(it.path) } &&
            (files.all { it.mimeType.isPlayableAudio } || files.all { it.mimeType.isVideo })

    private fun playSelection(files: FileItemSet) {
        if (!canPlaySelection(files)) return
        // The checks are in tap order. Search results can span folders and have their own order.
        val paths = buildList {
            for (index in 0 until adapter.itemCount) {
                val file = adapter.getItem(index)
                if (file in files) add(file.path)
            }
        }
        if (paths.isEmpty()) return
        val audio = files.first().mimeType.isPlayableAudio
        if (paths.size > AUDIO_QUEUE_SIZE_MAX) showToast(getString(R.string.music_queue_limit, AUDIO_QUEUE_SIZE_MAX))
        val queue = paths.slice(queueWindow(paths.size, 0))
        clearSelectedFiles()
        viewLifecycleOwner.lifecycleScope.launch {
            val player = if (audio || queue.areAudioOnlyWebms()) {
                AudioPlayerActivity::class.java
            } else {
                VideoPlayerActivity::class.java
            }
            // A selection always starts a new queue, even if the first file already has a window.
            val intent = Intent(requireContext(), player)
            intent.putPlayerQueue(queue, 0, playlist = queue.size > 1)
            startActivitySafe(intent)
        }
    }

    private fun playerQueue(path: Path, mimeType: MimeType): AudioQueue? {
        val audio = mimeType.isPlayableAudio
        if (!audio && !mimeType.isVideo) return null
        val paths = buildList {
            for (index in 0..<adapter.itemCount) {
                val file = adapter.getItem(index)
                val matches = if (audio) file.mimeType.isPlayableAudio else file.mimeType.isVideo
                if (matches) add(file.path)
            }
        }
        return audioQueue(paths, path)
    }

    override fun cutFile(file: FileItem) {
        cutFiles(fileItemSetOf(file))
    }

    override fun copyFile(file: FileItem) {
        copyFiles(fileItemSetOf(file))
    }

    override fun confirmDeleteFile(file: FileItem) {
        confirmDeleteFiles(fileItemSetOf(file))
    }

    override fun renameFiles(renames: List<Pair<FileItem, String>>) {
        for ((file, newName) in renames) {
            if (newName != file.name) {
                FileJobService.rename(file.path, newName, requireContext())
            }
        }
    }

    override fun showRenameFileDialog(file: FileItem) {
        RenameFileDialogFragment.show(file, this)
    }

    override fun hasFileWithName(name: String): Boolean = getFileWithName(name) != null

    override fun fileNames(): List<String> {
        val fileListData = viewModel.fileListStateful
        return if (fileListData is Success) fileListData.value.map { it.name } else emptyList()
    }

    private fun getFileWithName(name: String): FileItem? {
        val fileListData = viewModel.fileListStateful
        if (fileListData !is Success) {
            return null
        }
        return fileListData.value.find { it.name == name }
    }

    override fun renameFile(file: FileItem, newName: String) {
        FileJobService.rename(file.path, newName, requireContext())
        viewModel.selectFile(file, false)
    }

    override fun extractFile(file: FileItem) {
        copyFile(file.createDummyArchiveRoot())
    }

    override fun showCreateArchiveDialog(file: FileItem) {
        showCreateArchiveDialog(fileItemSetOf(file))
    }

    override fun canShowInFolder(file: FileItem): Boolean =
        (isVirtualList || viewModel.searchState.isSearching) && !file.attributes.isDirectory &&
            !file.path.isArchivePath && !VaultProvider.isVault(file.path)

    override fun canHideFromView(file: FileItem): Boolean = canHideFromViewHere()

    override fun hideFromView(file: FileItem) {
        hideFromView(fileItemSetOf(file))
    }

    override fun unhideFromView(file: FileItem) {
        unhideFromView(fileItemSetOf(file))
    }

    override fun showInFolder(file: FileItem) {
        startActivitySafe(FileListActivity.createShowInFolderIntent(file.path))
    }

    override fun shareFile(file: FileItem) {
        shareFile(file.path, file.mimeType)
    }

    private fun shareFile(path: Path, mimeType: MimeType) {
        shareFiles(listOf(path), listOf(mimeType))
    }

    override fun copyPath(file: FileItem) {
        copyPath(file.path)
    }

    override fun addBookmark(file: FileItem) {
        addBookmark(file.path)
    }

    private fun addBookmark() {
        addBookmark(currentPath)
    }

    private fun addBookmark(path: Path) {
        BookmarkDirectories.add(BookmarkDirectory(null, path))
        showToast(R.string.file_add_bookmark_success)
    }

    override fun createShortcut(file: FileItem) {
        createShortcut(file.path, file.mimeType)
    }

    private fun createShortcut() {
        createShortcut(currentPath, MimeType.DIRECTORY)
    }

    private fun createShortcut(path: Path, mimeType: MimeType) {
        val context = requireContext()
        val isDirectory = mimeType == MimeType.DIRECTORY
        val id = fileShortcutId(path)
        val shortcutInfo = ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(path.name)
            .setIntent(
                if (isDirectory) {
                    // The shortcut leaves the process: it must not carry a stamp, see FileListOrigin and createLaunchIntent.
                    FileListActivity.createLaunchIntent(path)
                } else {
                    OpenFileActivity.createShortcutIntent(path, mimeType)
                }
            )
            .setIcon(
                IconCompat.createWithResource(
                    context, if (isDirectory) {
                        R.mipmap.directory_shortcut_icon
                    } else {
                        R.mipmap.file_shortcut_icon
                    }
                )
            )
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
            // Android rejects pin requests for a disabled ID, even after the file was restored.
            if (manager.pinnedShortcuts.any { it.id == id && !it.isEnabled }) {
                if (!manager.updateShortcuts(listOf(shortcutInfo.toShortcutInfo()))) {
                    showToast(R.string.file_open_unavailable)
                    return
                }
                manager.enableShortcuts(listOf(id))
            }
        }
        ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            showToast(R.string.shortcut_created)
        }
    }

    override fun showPropertiesDialog(file: FileItem) {
        FilePropertiesDialogFragment.show(file, this)
    }

    private fun showCreateFileDialog() {
        CreateFileDialogFragment.show(this)
    }

    override fun createFile(name: String) {
        val path = currentPath.resolve(name)
        FileJobService.create(path, false, requireContext())
    }

    private fun pickLinkTarget(replace: Boolean, path: Path) {
        pendingLink = replace to path
        pickLinkTargetLauncher.launch(viewModel.currentPath)
    }

    private fun onLinkTargetPicked(target: Path?) {
        val (replace, path) = pendingLink ?: return
        pendingLink = null
        target ?: return
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val isAllowed = runInterruptible(Dispatchers.IO) {
                OrdoLink.isAllowed(target, context) && OrdoLink.format(target).size <= OrdoLink.MAX_BYTES
            }
            viewLifecycleOwner.lifecycle.withStarted {
                if (!isAllowed) {
                    showToast(R.string.link_target_not_allowed)
                } else if (replace) {
                    FileJobService.writeLink(path, target, true, context)
                } else {
                    val name = NavigationRootMapLiveData.valueCompat[target]?.getName(context) ?: target.name
                    val ending = OrdoLink.EXTENSION
                    CreateLinkDialogFragment.show(
                        path, target, name.replace("/", "").utf8Prefix(255 - ending.length) + ending, this@FileListFragment
                    )
                }
            }
        }
    }

    override fun createLink(link: Path, target: Path) = FileJobService.writeLink(link, target, false, requireContext())

    private fun openLink(link: Path) {
        // A server may take its time: a second tap must not open the target twice.
        if (linkJob?.isActive == true) return
        val context = requireContext()
        linkJob = viewLifecycleOwner.lifecycleScope.launch {
            val result = runInterruptible(Dispatchers.IO) { OrdoLink.resolve(link, context) }
            viewLifecycleOwner.lifecycle.withStarted {
                when (result) {
                    is OrdoLink.Result.Found -> openLinkTarget(result.file)
                    OrdoLink.Result.Missing ->
                        showLinkDialog(R.string.link_missing_title, R.string.link_missing_message, link)
                    OrdoLink.Result.ServerUnreachable ->
                        showLinkDialog(R.string.link_unreachable_title, R.string.link_unreachable_message, link)
                    OrdoLink.Result.NotAllowed -> showLinkDialog(R.string.link_broken_title, R.string.link_broken_message)
                }
            }
            // The other screen takes a moment to come up, and until then taps still land here.
            if (result is OrdoLink.Result.Found && !asksFirst(result.file)) delay(LINK_OPENING_MILLIS)
        }
    }

    private fun openLinkTarget(file: FileItem) {
        // A folder gets a screen of its own: back leads to the folder the link lies in.
        if (file.attributes.isDirectory) {
            startActivity(FileListActivity.createViewIntent(file.path))
            return
        }
        if (!asksFirst(file)) {
            openFile(file)
            return
        }
        // The link may be a stranger's: first say what another app or the installer is about to get.
        val place = if (file.path.isArchivePath) file.path.archiveFile else file.path.parent
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.link_confirm_title)
            .setMessage(
                getString(
                    R.string.link_confirm_message_format, file.name.undisguised(),
                    place?.toUserFriendlyString().orEmpty().undisguised()
                )
            )
            .setPositiveButton(R.string.apps_open) { _, _ ->
                if (file.mimeType.isApk) openApk(file) else openFileWithIntent(file, false, isReadOnly = true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun asksFirst(file: FileItem): Boolean = !file.attributes.isDirectory && leavesOrdo(file)

    /** Whether a tap on [file] ends in another app or the installer, not in one of Ordo's own screens. */
    private fun leavesOrdo(file: FileItem): Boolean = when {
        file.mimeType.isApk ->
            !file.isListable || Settings.OPEN_APK_DEFAULT_ACTION.valueCompat != OpenApkDefaultAction.VIEW
        file.isListable -> false
        else -> OpenWith.kindOf(file.mimeType, file.name) == null ||
            !file.path.isArchivePath && OpenWith.handsOver(requireContext(), file.path, file.mimeType)
    }

    private fun showLinkDialog(@StringRes title: Int, @StringRes message: Int, link: Path? = null) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .apply {
                if (link?.isLinuxPath == true) {
                    setPositiveButton(R.string.link_choose_target) { _, _ -> pickLinkTarget(true, link) }
                    setNegativeButton(android.R.string.cancel, null)
                } else setPositiveButton(android.R.string.ok, null)
            }
            .show()
    }

    private fun showCreateDirectoryDialog() {
        CreateDirectoryDialogFragment.show(this)
    }

    override fun createDirectory(name: String) {
        val path = currentPath.resolve(name)
        FileJobService.create(path, true, requireContext())
    }

    override val currentPath: Path
        get() = viewModel.currentPath

    override fun navigateToRoot(path: Path) {
        if (isVirtualList) {
            startActivity(FileListActivity.createViewIntent(path))
            requireActivity().finish()
            return
        }
        collapseSearchView()
        viewModel.resetTo(path)
    }

    override fun navigateToDefaultRoot() {
        navigateToRoot(Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat)
    }

    override fun observeCurrentPath(owner: LifecycleOwner, observer: (Path) -> Unit) {
        viewModel.currentPathLiveData.observe(owner, observer)
    }

    override fun closeNavigationDrawer() {
        binding.drawerLayout?.closeDrawer(GravityCompat.START)
    }

    override fun onHomeNavigation(): Boolean {
        if (viewModel.pickOptions != null) return true
        if (overlayActionMode.isActive) overlayActionMode.onBackPressedCallback.handleOnBackPressed()
        if (searchBackCallback.isEnabled) searchBackCallback.handleOnBackPressed()
        return false
    }

    private fun ensureStorageAccess() {
        if (viewModel.isStorageAccessRequested) {
            return
        }
        if (Environment::class.supportsExternalStorageManager()) {
            if (!Environment.isExternalStorageManager()) {
                ShowRequestAllFilesAccessRationaleDialogFragment.show(this)
                viewModel.isStorageAccessRequested = true
            }
        } else if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            if (shouldShowRequestPermissionRationale(
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )) {
                ShowRequestStoragePermissionRationaleDialogFragment.show(this)
            } else {
                requestStoragePermission()
            }
            viewModel.isStorageAccessRequested = true
        }
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            requestAllFilesAccess()
        } else {
            viewModel.isStorageAccessRequested = false
            // This isn't an onActivityResult() callback so it's not delivered before calling
            // onResume(), and we need to do this manually.
            ensureNotificationPermission()
        }
    }

    private fun requestAllFilesAccess() {
        requestAllFilesAccessLauncher.launch(Unit)
    }

    private fun onRequestAllFilesAccessResult(isGranted: Boolean) {
        viewModel.isStorageAccessRequested = false
        if (isGranted) {
            refresh()
        }
    }

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            requestStoragePermission()
        } else {
            viewModel.isStorageAccessRequested = false
        }
    }

    private fun requestStoragePermission() {
        requestStoragePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

    private fun onRequestStoragePermissionResult(isGranted: Boolean) {
        if (isGranted) {
            viewModel.isStorageAccessRequested = false
            refresh()
        } else if (shouldShowRequestPermissionRationale(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        )) {
            ShowRequestStoragePermissionRationaleDialogFragment.show(this)
        } else {
            ShowRequestStoragePermissionInSettingsRationaleDialogFragment.show(this)
        }
    }

    override fun onShowRequestStoragePermissionInSettingsRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            requestStoragePermissionInSettings()
        } else {
            viewModel.isStorageAccessRequested = false
        }
    }

    private fun requestStoragePermissionInSettings() {
        requestStoragePermissionInSettingsLauncher.launch(Unit)
    }

    private fun onRequestStoragePermissionInSettingsResult(isGranted: Boolean) {
        viewModel.isStorageAccessRequested = false
        if (isGranted) {
            refresh()
        }
    }

    private fun ensureNotificationPermission() {
        if (viewModel.isNotificationPermissionRequested) {
            return
        }
        // Picking a file for another app (an upload in the browser) needs no notifications; asking there is noise.
        if (viewModel.pickOptions != null) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED) {
                // Asked once per installation. The flag used to live in the ViewModel only, so every folder opened
                // from the home screen asked again, and after "Don't allow" each of them showed a dialog.
                val preferences = PreferenceManager.getDefaultSharedPreferences(requireContext())
                if (preferences.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)) {
                    return
                }
                preferences.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, true).apply()
                if (shouldShowRequestPermissionRationale(
                        android.Manifest.permission.POST_NOTIFICATIONS
                    )) {
                    ShowRequestNotificationPermissionRationaleDialogFragment.show(this)
                } else {
                    requestNotificationPermission()
                }
                viewModel.isNotificationPermissionRequested = true
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onShowRequestNotificationPermissionRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            requestNotificationPermission()
        } else {
            viewModel.isNotificationPermissionRequested = false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun requestNotificationPermission() {
        requestNotificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun onRequestNotificationPermissionResult(isGranted: Boolean) {
        // "Don't allow" is an answer: no second question and no pointer to the settings after it. Jobs still run
        // without the permission, only their progress notification stays hidden.
        if (isGranted) {
            viewModel.isNotificationPermissionRequested = false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    override fun onShowRequestNotificationPermissionInSettingsRationaleResult(
        shouldRequest: Boolean
    ) {
        if (shouldRequest) {
            requestNotificationPermissionInSettings()
        } else {
            viewModel.isNotificationPermissionRequested = false
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun requestNotificationPermissionInSettings() {
        requestNotificationPermissionInSettingsLauncher.launch(Unit)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun onRequestNotificationPermissionInSettingsResult(isGranted: Boolean) {
        if (isGranted) {
            viewModel.isNotificationPermissionRequested = false
        }
    }

    companion object {
        private const val LIST_TWO_COLUMNS_MIN_WIDTH_DP = 720
        private const val LINK_OPENING_MILLIS = 500L
        private const val TERMUX_ERROR_WAIT_MILLIS = 1_500L
        private const val TERMUX_ALLOW_EXTERNAL_APPS_COMMAND =
            "mkdir -p ~/.termux && echo \"allow-external-apps = true\" >> " +
                "~/.termux/termux.properties && termux-reload-settings"
        private const val TERMUX_SETUP_STORAGE_COMMAND = "termux-setup-storage"
        private const val STATE_BACK_STOP_PATH = "back_stop_path"
        private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"
        private const val STATE_TRANSFER_COPY = "transfer_copy"
        private const val STATE_CURRENT_PATH = "current_path"
        private const val STATE_SEARCH_QUERY = "search_query"
        private const val STATE_FOCUS_HANDLED = "focus_handled"
        private const val STATE_LINK_REPLACE = "link_replace"
        private const val STATE_LINK_PATH = "link_path"
        private const val STATE_TRANSFER_PATHS = "transfer_paths"
        private const val STATE_TRANSFER_TOKEN = "transfer_token"
        private val SELECTION_BAR_ACTIONS = listOf(
            R.id.selectionMoveButton to R.id.action_cut,
            R.id.selectionCopyButton to R.id.action_copy,
            R.id.selectionShareButton to R.id.action_share,
            R.id.selectionDeleteButton to R.id.action_delete
        )

        private const val ACTION_VIEW_DOWNLOADS =
            "me.zhanghai.android.files.intent.action.VIEW_DOWNLOADS"

        internal const val IMAGE_VIEWER_ACTIVITY_PATH_LIST_SIZE_MAX = 200
    }

    private data class TermuxCommandError(val message: String?)

    private class RequestAllFilesAccessContract : ActivityResultContract<Unit, Boolean>() {
        @RequiresApi(Build.VERSION_CODES.R)
        override fun createIntent(context: Context, input: Unit): Intent =
            Environment::class.createManageAppAllFilesAccessPermissionIntent(context.packageName)

        @RequiresApi(Build.VERSION_CODES.R)
        override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
            Environment.isExternalStorageManager()
    }

    private class RequestPermissionInSettingsContract(private val permissionName: String)
        : ActivityResultContract<Unit, Boolean>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )

        override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
            application.checkSelfPermissionCompat(permissionName) ==
                PackageManager.PERMISSION_GRANTED
    }

    @Parcelize
    class Args(val intent: Intent, val isOwnStart: Boolean = false) : ParcelableArgs

    private class Binding private constructor(
        val root: View,
        val drawerLayout: DrawerLayout? = null,
        val persistentDrawerLayout: PersistentDrawerLayout? = null,
        val persistentBarLayout: PersistentBarLayout,
        val appBarLayout: CoordinatorAppBarLayout,
        val toolbar: Toolbar,
        val overlayToolbar: Toolbar,
        val breadcrumbLayout: BreadcrumbLayout,
        val contentLayout: ViewGroup,
        val progress: View,
        val errorText: TextView,
        val emptyView: TextView,
        val swipeRefreshLayout: SwipeRefreshLayout,
        val recyclerView: RecyclerView,
        val bottomBarLayout: ViewGroup,
        val bottomToolbar: Toolbar,
        val bottomCreateFileNameEdit: EditText,
        val speedDialView: SpeedDialView
    ) {
        companion object {
            fun inflate(
                inflater: LayoutInflater,
                root: ViewGroup?,
                attachToRoot: Boolean
            ): Binding {
                val binding = FileListFragmentBinding.inflate(inflater, root, attachToRoot)
                val bindingRoot = binding.root
                val includeBinding = FileListFragmentIncludeBinding.bind(bindingRoot)
                val appBarBinding = FileListFragmentAppBarIncludeBinding.bind(bindingRoot)
                val contentBinding = FileListFragmentContentIncludeBinding.bind(bindingRoot)
                val bottomBarBinding = FileListFragmentBottomBarIncludeBinding.bind(bindingRoot)
                val speedDialBinding = FileListFragmentSpeedDialIncludeBinding.bind(bindingRoot)
                return Binding(
                    bindingRoot, includeBinding.drawerLayout, includeBinding.persistentDrawerLayout,
                    includeBinding.persistentBarLayout, appBarBinding.appBarLayout,
                    appBarBinding.toolbar, appBarBinding.overlayToolbar,
                    appBarBinding.breadcrumbLayout, contentBinding.contentLayout,
                    contentBinding.progress, contentBinding.errorText, contentBinding.emptyView,
                    contentBinding.swipeRefreshLayout, contentBinding.recyclerView,
                    bottomBarBinding.bottomBarLayout, bottomBarBinding.bottomToolbar,
                    bottomBarBinding.bottomCreateFileNameEdit, speedDialBinding.speedDialView
                )
            }
        }
    }

    private class MenuBinding private constructor(
        val menu: Menu,
        val searchItem: MenuItem,
        val viewSortItem: MenuItem,
        val viewListItem: MenuItem,
        val viewGridItem: MenuItem,
        val sortByNameItem: MenuItem,
        val sortByTypeItem: MenuItem,
        val sortBySizeItem: MenuItem,
        val sortByLastModifiedItem: MenuItem,
        val sortOrderAscendingItem: MenuItem,
        val sortDirectoriesFirstItem: MenuItem,
        val viewSortPathSpecificItem: MenuItem,
        val selectAllItem: MenuItem,
        val showHiddenFilesItem: MenuItem
    ) {
        companion object {
            fun inflate(menu: Menu, inflater: MenuInflater): MenuBinding {
                inflater.inflate(R.menu.file_list, menu)
                return MenuBinding(
                    menu, menu.findItem(R.id.action_search), menu.findItem(R.id.action_view_sort),
                    menu.findItem(R.id.action_view_list), menu.findItem(R.id.action_view_grid),
                    menu.findItem(R.id.action_sort_by_name),
                    menu.findItem(R.id.action_sort_by_type),
                    menu.findItem(R.id.action_sort_by_size),
                    menu.findItem(R.id.action_sort_by_last_modified),
                    menu.findItem(R.id.action_sort_order_ascending),
                    menu.findItem(R.id.action_sort_directories_first),
                    menu.findItem(R.id.action_view_sort_path_specific),
                    menu.findItem(R.id.action_select_all),
                    menu.findItem(R.id.action_show_hidden_files)
                )
            }
        }
    }
}

/**
 * A restored show list whose request is gone (the process died) must close.
 * A fresh intent, a VIEW action, or a request that is still registered stays.
 */
internal fun shouldFinishLostShow(
    restored: Boolean,
    action: String?,
    showToken: String?,
    requestFound: Boolean
): Boolean = restored && action == null && !showToken.isNullOrEmpty() && !requestFound

/** The open folder itself is gone (not a file inside it). */
internal fun isVanishedFolder(throwable: Throwable?, currentPath: String, isLocal: Boolean = true): Boolean =
    throwable is NoSuchFileException && throwable.file == currentPath &&
        // A card or stick that was pulled out: the folder above holds nothing an app may see.
        !(isLocal && currentPath.substringBeforeLast('/') == "/storage")
