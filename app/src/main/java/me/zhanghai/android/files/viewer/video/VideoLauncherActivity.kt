/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.design.MediaLibrary
import me.zhanghai.android.files.design.playlistActions
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.settings.SettingLiveData
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.os.Environment
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.Util
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.size.Scale
import com.google.android.material.chip.Chip
import java.text.Collator
import java.util.Formatter
import java.net.URI
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.fitLibraryHeader
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.VideoLauncherActivityBinding
import me.zhanghai.android.files.design.hideCutNames
import me.zhanghai.android.files.databinding.VideoLibraryItemBinding
import me.zhanghai.android.files.databinding.VideoLibraryRowBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.BarPadding
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.util.ProcessMemory
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getDimensionPixelSizeByAttr
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.supportsExternalStorageManager
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.musicContentWidthDp
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.audio.PlaylistUi
import me.zhanghai.android.files.viewer.audio.stylePlaylistRow
import me.zhanghai.android.files.viewer.audio.stylePlaylistActions
import me.zhanghai.android.files.player.isAudioOnlyWebm
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.databinding.MusicLibraryRowBinding
import me.zhanghai.android.files.databinding.MusicLibraryActionsBinding
import me.zhanghai.android.files.viewer.pdf.PdfChoice
import me.zhanghai.android.files.viewer.video.network.VideoBuffering
import me.zhanghai.android.files.viewer.video.network.VideoNetworkLibrary
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.trash.DeleteOffer
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.createSendStreamIntent
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.viewer.video.library.ContinueCard
import me.zhanghai.android.files.viewer.video.library.Series
import me.zhanghai.android.files.viewer.video.library.VideoLibraryLook
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore

/**
 * What the "Ordo Video" icon opens: "Continue watching" from the player's saved places, then every video on the
 * device (MediaStore, newest first), filterable by folder. A tap plays the video with its folder as the queue.
 */
class VideoLauncherActivity : AppActivity(), AppAccentActivity, me.zhanghai.android.files.home.HomeNavigationGuard {
    override val appAccent: SettingLiveData<String>
        get() = Settings.VIDEO_ACCENT

    private lateinit var binding: VideoLauncherActivityBinding
    // The new design's glass and wide cards; null in the classic one.
    private var look: VideoLibraryLook? = null
    internal var library: VideoLibrary? = null
    internal var shelves: VideoShelves? = null
    internal var continueCards = emptyList<ContinueCard>()
    // Saved places by path (progress bars on every card) and "watched" marks by VideoShelves.watchedKey.
    internal var positions = emptyMap<String, Long>()
    internal var watched = emptyMap<String, Long>()
    internal var folder: String? = null
    // The "Network" chip's videos (bookmarked server folders), read only once it is tapped.
    internal var networkVideos: List<VideoItem>? = null
    private var networkLoading = false
    // The series shown on its own page (its seriesKey), the search text and the "Unwatched only" filter.
    private var openSeries: String? = null
    private val playlists by lazy { PlaylistStore.video() }
    private var playlistData = emptyMap<String, List<String>>()
    private var playlistName: String? = null
    private lateinit var playlistUi: PlaylistUi
    private lateinit var musicPlaylistUi: PlaylistUi
    // The new design's page with everything of one shelf (its title), opened by the shelf's heading.
    private var openShelf: Int? = null
    private var query = ""
    private var unwatchedOnly = false
    // Selected videos by path, in the order they were picked; non-empty means selection mode.
    private val selected = LinkedHashSet<String>()
    private var restoringSelection: List<String>? = null
    // Videos (path and size) this device gives no picture of: another one is the new design's big picture then.
    internal val withoutPicture = HashSet<String>()
    // Sent to the trash or the vault: gone from the list before MediaStore notices.
    private val removed = HashSet<String>()
    private val adapter = Adapter()
    private val timeBuilder = StringBuilder()
    private val timeFormatter = Formatter(timeBuilder)
    private var columns = 2
    private var listMode = false
    private var side = 0
    private val accessLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { load() }
    private var isAccessRefused = false
    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // "Don't ask again": Android's dialog does not come back, the next tap leads to Ordo's page there.
            isAccessRefused = !granted &&
                !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            load()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyVideoAccent()
        binding = VideoLauncherActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        playlistUi = PlaylistUi(this, binding.root, { playlists }, favorites = false) { old, name ->
            if (old != null && playlistName == old) playlistName = name
            load()
        }
        musicPlaylistUi = PlaylistUi(this, binding.root, { PlaylistStore.music() }) { _, _ -> }
        playlistName = savedInstanceState?.getString("playlist")
        playlistUi.restore(savedInstanceState?.getBundle("playlistUi"))
        musicPlaylistUi.restore(savedInstanceState?.getBundle("musicPlaylistUi"))
        if (Settings.isNewDesign) look = VideoLibraryLook(this, binding)
        val toolbarHeight = binding.toolbar.layoutParams.height
        val toolbarPadding = BarPadding(binding.toolbar)
        val folderPaddingLeft = binding.folderScroller.paddingLeft
        val folderPaddingRight = binding.folderScroller.paddingRight
        val emptyPaddingLeft = binding.emptyGroup.paddingLeft
        val emptyPaddingRight = binding.emptyGroup.paddingRight
        val emptyPaddingBottom = binding.emptyGroup.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val top = windowInsets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val bottom = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            toolbarPadding.apply(top)
            binding.toolbar.updateLayoutParams { height = toolbarHeight + top.top }
            // In the new design the folders are a row of the list, which keeps clear of the cutout itself.
            if (look == null) binding.folderScroller.updatePadding(
                left = folderPaddingLeft + top.left, right = folderPaddingRight + top.right
            )
            binding.emptyGroup.updatePadding(
                left = emptyPaddingLeft + top.left, right = emptyPaddingRight + top.right,
                bottom = emptyPaddingBottom + bottom
            )
            windowInsets
        }
        folder = savedInstanceState?.getString(STATE_FOLDER)
        openSeries = savedInstanceState?.getString(STATE_SERIES)
        openShelf = savedInstanceState?.getInt(STATE_SHELF)?.takeIf { it in SHELF_PAGES }
        query = savedInstanceState?.getString(STATE_QUERY).orEmpty()
        unwatchedOnly = savedInstanceState?.getBoolean(STATE_UNWATCHED) == true
        restoringSelection = savedInstanceState?.getStringArrayList(STATE_SELECTED)
            ?: savedInstanceState?.getString(STATE_SELECTED_TOKEN)?.let {
                (ProcessMemory.get(it) as? List<*>)?.filterIsInstance<String>()
            }
        binding.accessButton.setOnClickListener { requestAccess() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it.itemId) }
        binding.toolbar.fitLibraryHeader()
        binding.toolbar.setNavigationOnClickListener { goBack() }
        onBackPressedDispatcher.addCallback(this, backCallback)
        updateToolbar()
        val recycler = binding.recyclerView
        recycler.adapter = adapter
        val listInsets = ScrollingViewOnApplyWindowInsetsListener(recycler, applyHorizontalInsets = true)
        recycler.setOnApplyWindowInsetsListener { view, insets ->
            listInsets.onApplyWindowInsets(view, insets).also {
                // It starts from the padding of the first moment: later insets (the keyboard, the bars) took the side margins away.
                if (side > 0) recycler.setPaddingRelative(side, recycler.paddingTop, side, recycler.paddingBottom)
                look?.let { if (it.margin() != side) recycler.post { updateWidths() } }
            }
        }
        recycler.layoutManager = GridLayoutManager(this, columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if (adapter.getItemViewType(position).let { it == TYPE_VIDEO || it == TYPE_ROW }) 1 else spanCount
            }
        }
        recycler.addItemDecoration(Spacing())
        binding.root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) recycler.post { updateWidths() }
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("playlist", playlistName)
        outState.putBundle("playlistUi", playlistUi.save())
        outState.putBundle("musicPlaylistUi", musicPlaylistUi.save())
        outState.putString(STATE_FOLDER, folder)
        outState.putString(STATE_SERIES, openSeries)
        openShelf?.let { outState.putInt(STATE_SHELF, it) }
        outState.putString(STATE_QUERY, query)
        outState.putBoolean(STATE_UNWATCHED, unwatchedOnly)
        val paths = restoringSelection ?: selected.toList()
        if (paths.sumOf { it.length.toLong() } <= 100_000) {
            outState.putStringArrayList(STATE_SELECTED, ArrayList(paths))
        } else {
            outState.putString(STATE_SELECTED_TOKEN, ProcessMemory.put(paths))
        }
    }

    // Again on every return: new videos, and the place just watched for "Continue watching".
    override fun onStart() {
        super.onStart()
        load()
    }

    private fun hasStorageAccess(): Boolean =
        if (Environment::class.supportsExternalStorageManager()) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Environment::class.supportsExternalStorageManager()) {
            accessLauncher.launch(Environment::class.createManageAppAllFilesAccessPermissionIntent(packageName))
        } else if (isAccessRefused) {
            isAccessRefused = false
            startActivitySafe(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.fromParts("package", packageName, null))
            )
        } else {
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private var loadJob: kotlinx.coroutines.Job? = null

    private fun load() {
        if (!hasStorageAccess()) {
            library = null
            render()
            return
        }
        val context = applicationContext
        val showHiddenFiles = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        val sort = VideoPrefs.sort(Settings.VIDEO_SORT.valueCompat)
        val hiddenFolders = Settings.VIDEO_HIDDEN_FOLDERS.valueCompat
        val cameraName = look?.folderName("DCIM") ?: "DCIM"
        // An older answer must not come after a newer one.
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            try {
                playlistData = withContext(Dispatchers.IO) { playlists.names().associateWith(playlists::read) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                com.google.android.material.snackbar.Snackbar.make(binding.root, R.string.music_playlist_failed,
                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG).show()
            }
            val loaded = withContext(Dispatchers.IO) {
                val collator = Collator.getInstance()
                val loaded = VideoLibrary(
                    queryVideos(context), showHiddenFiles, collator, sort, hiddenFolders,
                    getString(R.string.home_storage_internal), getString(R.string.backup_target_sd), cameraName
                )
                val entries = VideoResumeStore(context).readAll()
                val resumed = loaded.continueWatching(entries, Int.MAX_VALUE)
                val watched = VideoWatchedStore(context).all()
                val shelves = VideoShelves(loaded.videos, collator)
                Loaded(
                    loaded, shelves, shelves.continueCards(resumed, entries, watched),
                    resumed.associate { it.video.path to it.positionMs }, watched
                )
            }
            library = loaded.library
            // MediaStore and the files are the truth again: a failed trash or vault job brings its videos back.
            removed.clear()
            shelves = loaded.shelves
            continueCards = loaded.continueCards
            positions = loaded.positions
            watched = loaded.watched
            restoringSelection?.let { selected.addAll(it) }
            restoringSelection = null
            // The view (grid or list) may have changed on the settings page.
            if (listMode != (Settings.VIDEO_VIEW.valueCompat == "list")) updateWidths()
            render()
            updateToolbar()
        }
    }

    internal fun render() {
        val library = library
        val folders = library?.folders.orEmpty()
        val hasNetwork = VideoNetworkLibrary.folders().isNotEmpty()
        if (folder == NETWORK && !hasNetwork) folder = null
        if (library != null && folder != null && folder != NETWORK && folder != PLAYLISTS && folders.none { it.path == folder }) folder = null
        renderFolders(folders, hasNetwork)
        val rows = ArrayList<Row>()
        val shelves = shelves
        val series = shelves?.series?.find { seriesKey(it) == openSeries }
        if (series == null && openSeries != null && shelves != null) {
            openSeries = null
            updateToolbar()
        }
        // The "Network" chip lists the server folders; a search still searches the device library.
        val showNetwork = folder == NETWORK && query.isBlank()
        if (folder == PLAYLISTS && library != null) {
            val name = playlistName
            if (name == null) {
                playlistData.keys.filter { PlaylistStore.title(it).contains(query.trim(), ignoreCase = true) }
                    .forEach { rows += Row.Playlist(it) }
            } else {
                val videos = playlistVideos(name).filter {
                    VideoShelves.matches(it, shelves?.seriesOf(it)?.name, query) && (!unwatchedOnly || !isWatched(it))
                }
                if (videos.isNotEmpty()) rows += Row.PlaylistActions
                videos.forEach { rows += Row.Video(it) }
            }
        } else if (showNetwork) {
            val videos = networkVideos ?: VideoNetworkLibrary.cachedOrNull()?.also { networkVideos = it }
            if (videos == null) loadNetwork()
            if (!videos.isNullOrEmpty()) {
                rows += Row.Section(getString(R.string.video_library_network))
                videos.mapTo(rows) { Row.Video(it) }
            }
        } else if (library != null && shelves != null) {
            val shown = { video: VideoItem -> video.path !in removed && !(unwatchedOnly && isWatched(video)) }
            when {
                query.isNotBlank() -> {
                    val found = library.videos.filter {
                        shown(it) && VideoShelves.matches(it, shelves.seriesOf(it)?.name, query)
                    }
                    if (found.isNotEmpty()) rows += Row.Section(getString(R.string.video_library_results))
                    found.mapTo(rows) { Row.Video(it) }
                }
                // A series' own page: its seasons in order, each episode with its number.
                series != null -> for (season in series.seasons) {
                    val episodes = season.episodes.filter { shown(it.video) }
                    if (episodes.isEmpty()) continue
                    rows += Row.Section(getString(R.string.video_library_season_format, season.number))
                    episodes.mapTo(rows) {
                        Row.Video(it.video, getString(R.string.video_library_episode_format, it.tag.episode))
                    }
                }
                openShelf != null -> when (openShelf) {
                    R.string.video_look_also_started -> continueCards.filter { shown(it.video) }
                        .mapTo(rows) { Row.Video(it.video, continueCard(it).label, it.positionMs) }
                    R.string.video_library_films -> shelves.films.filter(shown).mapTo(rows) { Row.Video(it) }
                    else -> shelves.recentlyAdded(System.currentTimeMillis(), Int.MAX_VALUE).filter(shown).mapTo(rows) { Row.Video(it) }
                }
                else -> {
                    val shownContinue = continueCards
                        .filter { (folder == null || it.video.folder == folder) && shown(it.video) }
                        .takeIf { Settings.VIDEO_SHOW_CONTINUE.valueCompat }.orEmpty()
                    addContinue(rows, shownContinue.map(::continueCard))
                    // The big picture of the new design does not come again right below itself; "All videos" has it too.
                    val big = (rows.firstOrNull() as? Row.Hero)?.card?.video?.path
                    if (folder == null) {
                        addShelf(rows, R.string.video_library_series, shelves.series
                            .filter { s -> s.episodes.any { shown(it.video) } }.map { Card.Show(it) })
                        addShelf(rows, R.string.video_library_films,
                            shelves.films.filter { shown(it) && it.path != big }.take(VideoShelves.SHELF_MAX).map { Card.Video(it, null) })
                        addShelf(rows, R.string.video_library_recent,
                            shelves.recentlyAdded(System.currentTimeMillis()).filter(shown)
                                .map { Card.Video(it, null) })
                    }
                    val videos = (folders.find { it.path == folder }?.videos ?: library.videos).filter(shown)
                    if (videos.isNotEmpty()) {
                        rows += Row.Section(
                            folders.find { it.path == folder }?.name ?: getString(R.string.video_library_all_videos)
                        )
                        videos.mapTo(rows) { Row.Video(it) }
                    }
                }
            }
        }
        // In the new design the folders pin under the title, or scroll with the page on a short window.
        val look = look
        adapter.submit(
            if (look != null && binding.folderScroller.isVisible && look.foldersScrollWithPage) {
                rows.toMutableList().apply { add(if (firstOrNull() is Row.Hero) 1 else 0, Row.Folders) }
            } else {
                rows
            }
        )
        if (selected.isNotEmpty() && selected.retainAll(adapter.videoRows().keys)) updateToolbar()
        look?.placeFolders()
        val hasAccess = library != null || hasStorageAccess()
        binding.emptyText.setText(
            when {
                showNetwork -> R.string.video_library_network_empty
                !hasAccess -> R.string.video_library_access_message
                query.isNotBlank() -> R.string.video_library_no_results
                folder == PLAYLISTS -> if (playlistName == null) R.string.playlist_empty else R.string.video_library_no_results
                unwatchedOnly && library?.videos?.isNotEmpty() == true -> R.string.video_library_no_unwatched
                else -> R.string.video_library_empty
            }
        )
        binding.accessButton.isVisible = !hasAccess && !showNetwork
        binding.emptyGroup.isVisible = if (showNetwork) {
            rows.isEmpty() && networkVideos != null
        } else {
            rows.isEmpty() && (library != null || !hasAccess)
        }
    }

    /**
     * "All", one chip per folder (by name) and "Network" when there are bookmarked server folders; hidden
     * when there is nothing to choose.
     */
    private fun renderFolders(folders: List<VideoFolder>, hasNetwork: Boolean) {
        val group = binding.folders
        binding.folderScroller.isVisible = library != null && playlistName == null && openSeries == null &&
            openShelf == null && query.isBlank()
        val wanted = listOf<String?>(null, PLAYLISTS) + folders.map { it.path } + listOfNotNull(NETWORK.takeIf { hasNetwork })
        val rebuilt = group.childCount != wanted.size || wanted.indices.any { group.getChildAt(it).tag != wanted[it] }
        if (rebuilt) {
            group.removeAllViews()
            for (path in wanted) {
                group.addView(Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    tag = path
                    text = folders.find { it.path == path }?.name ?: getString(
                        when (path) {
                            PLAYLISTS -> R.string.music_nav_playlists
                            NETWORK -> R.string.video_library_network
                            else -> R.string.video_library_all
                        }
                    )
                    isCheckable = true
                    look?.let { text = it.folderName(text.toString()); it.folderChip(this) }
                    setOnClickListener {
                        if (folder != path) {
                            folder = path
                            updateToolbar()
                            render()
                            binding.recyclerView.scrollToPosition(0)
                        }
                    }
                })
            }
        }
        for (index in 0 until group.childCount) {
            val chip = group.getChildAt(index) as Chip
            chip.isChecked = chip.tag == folder
            // Fresh chips (first load, also after a restore or rotation): the chosen folder scrolls into view.
            if (rebuilt && chip.isChecked) {
                chip.doOnLayout { chip.requestRectangleOnScreen(Rect(0, 0, chip.width, chip.height), true) }
            }
        }
    }

    /** A grid as wide as the music library's content on tablets; at least two columns of about 180 dp. */
    internal fun updateWidths() {
        val density = resources.displayMetrics.density
        val windowWidthDp = resources.configuration.screenWidthDp
        val width = binding.root.width.takeIf { it > 0 } ?: (windowWidthDp * density).toInt()
        val gutter = getDimensionPixelSizeByAttr(R.attr.ordoGutter)
        side = look?.margin() ?: if (windowWidthDp >= 600) {
            maxOf(gutter, (width - (musicContentWidthDp(windowWidthDp) * density).toInt()) / 2)
        } else {
            gutter
        }
        val content = width - 2 * side
        listMode = Settings.VIDEO_VIEW.valueCompat == "list"
        val cell = if (look != null && windowWidthDp >= 600) WIDE_CELL_DP else CELL_DP
        columns = if (listMode) 1 else (content / (cell * density)).toInt().coerceAtLeast(2)
        val recycler = binding.recyclerView
        recycler.setPaddingRelative(side, recycler.paddingTop, side, recycler.paddingBottom)
        (recycler.layoutManager as GridLayoutManager).spanCount = columns
        binding.folderScroller.setPaddingRelative(
            side, binding.folderScroller.paddingTop, side, binding.folderScroller.paddingBottom
        )
        look?.align(side)
        recycler.invalidateItemDecorations()
        @android.annotation.SuppressLint("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    /** Reads the bookmarked server folders once the "Network" chip is chosen; a server that is away is skipped. */
    private fun loadNetwork() {
        if (networkLoading) return
        networkLoading = true
        lifecycleScope.launch {
            val videos = try {
                withContext(Dispatchers.IO) { VideoNetworkLibrary.load() }
            } finally {
                networkLoading = false
            }
            networkVideos = videos
            if (folder == NETWORK) render()
        }
    }

    /** [asList]: these videos and no others, so they play through and the repeat button offers off, all and one. */
    private fun play(
        queue: List<VideoItem>, video: VideoItem, resume: Boolean, shuffle: Boolean = false,
        asList: Boolean = playlistName != null
    ) {
        val index = queue.indexOf(video).coerceAtLeast(0)
        // Network videos carry their path's URI (smb://…); MediaStore's are plain file paths.
        val paths = queue.map { if (VideoBuffering.isNetwork(it.path)) Paths.get(URI.create(it.path)) else Paths.get(it.path) }
        lifecycleScope.launch {
            // A tap on an audio recording must not send its neighbouring films to Music.
            if (!asList && paths.getOrNull(index)?.isAudioOnlyWebm() == true) {
                playAsMusic(listOf(video))
                return@launch
            }
            val intent = Intent(this@VideoLauncherActivity, VideoPlayerActivity::class.java)
            VideoPlayerActivity.putExtras(intent, paths, index, resume, asList, shuffle)
            startActivitySafe(intent)
        }
    }

    private fun playlistVideos(name: String): List<VideoItem> {
        val byPath = library?.videos.orEmpty().filter { it.path !in removed }.associateBy { it.path }
        return playlistData[name].orEmpty().mapNotNull { byPath[it] }
    }

    private fun playAsMusic(videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        val intent = Intent(this, AudioPlayerActivity::class.java)
        AudioPlayerActivity.putExtras(intent, videos.map { Paths.get(it.path) }, 0)
        startActivitySafe(intent)
    }

    private fun playlistMenu(anchor: View, name: String) {
        androidx.appcompat.widget.PopupMenu(this, anchor).apply {
            val actions = listOf(
                R.string.audio_player_play to { playlistVideos(name).let { if (it.isNotEmpty()) play(it, it.first(), false) } },
                R.string.music_shuffle to { playlistVideos(name).let { if (it.isNotEmpty()) play(it, it.random(), false, true) } },
                R.string.video_play_as_music to { playAsMusic(playlistVideos(name)) },
                R.string.video_add_to_music_playlist to { musicPlaylistUi.pick(playlistVideos(name).map { it.path }) },
                R.string.rename to { playlistUi.rename(name) },
                R.string.playlist_reorder to { playlistUi.reorder(name) },
                R.string.music_playlist_delete to { playlistUi.delete(name) }
            )
            actions.forEachIndexed { index, (title, _) -> menu.add(0, index, index, title) }
            setOnMenuItemClickListener {
                playlistName = name
                folder = PLAYLISTS
                updateToolbar()
                render()
                actions[it.itemId].second()
                true
            }
            show()
        }
    }

    private fun formatTime(milliseconds: Long): String =
        Util.getStringForTime(timeBuilder, timeFormatter, milliseconds.coerceAtLeast(0L))

    /** The parts of a card, from the grid's card or the list's row (same ids). */
    private class CardViews(
        val root: View,
        val thumbnail: android.widget.ImageView,
        val duration: TextView,
        val progress: com.google.android.material.progressindicator.LinearProgressIndicator,
        val title: TextView,
        val info: TextView,
        val dot: View,
        val check: android.widget.ImageView
    )

    private fun cardViews(view: View, row: Boolean): CardViews =
        if (row) {
            VideoLibraryRowBinding.bind(view).let {
                CardViews(it.root, it.thumbnail, it.duration, it.progress, it.title, it.info, it.unwatchedDot,
                    it.selectedCheck)
            }
        } else {
            VideoLibraryItemBinding.bind(view).let {
                CardViews(it.root, it.thumbnail, it.duration, it.progress, it.title, it.info, it.unwatchedDot,
                    it.selectedCheck)
            }
        }

    /**
     * A video's card: its picture, length, how far it was watched (a full bar once watched), a dot when never
     * started, and a check while selected. [label] replaces the second line ("Episode 3", "Up next · S1 E3").
     */
    private fun bind(
        item: CardViews, video: VideoItem, positionMs: Long?, label: String? = null, spoken: String? = null
    ) {
        val title = displayTitle(video)
        item.title.text = title
        val duration = video.durationMs.takeIf { it > 0 }?.let(::formatTime)
        item.duration.text = duration
        item.duration.isVisible = duration != null
        val left = positionMs?.let { getString(R.string.video_library_left_format, formatTime(video.durationMs - it)) }
        item.info.text = label ?: left ?: if (folder == null) {
            (library?.folderName(video.folder) ?: video.folder.substringAfterLast('/')).let { look?.folderName(it) ?: it }
        } else {
            DateUtils.formatDateTime(this, video.dateAddedMs, DateUtils.FORMAT_SHOW_DATE)
        }
        val isWatched = isWatched(video)
        val place = positionMs ?: positions[video.path]
        // Watched wins over an older place outside "Continue watching" (marked by hand after stopping).
        val progress = when {
            isWatched && positionMs == null -> 1000
            place != null && video.durationMs > 0 -> (place * 1000 / video.durationMs).toInt()
            else -> null
        }
        item.progress.isVisible = progress != null
        progress?.let { item.progress.progress = it }
        item.dot.isVisible = !isWatched && place == null
        // One time on a card in the new design: the length, or once a film was started what is left of it, under its name.
        if (look != null && place != null && !isWatched && video.durationMs > 0) {
            item.duration.isVisible = false
            if (label == null && left == null) item.info.text = getString(
                R.string.video_library_series_info_format, item.info.text,
                getString(R.string.video_library_left_format, formatTime(video.durationMs - place))
            )
        }
        val isSelected = video.path in selected
        item.check.isVisible = isSelected
        item.thumbnail.colorFilter = if (isSelected) SELECTED_SCRIM else null
        val state = when {
            isWatched -> getString(R.string.video_library_watched)
            item.dot.isVisible -> getString(R.string.video_library_unwatched)
            // The bar's meaning for TalkBack: "12:03 left".
            place != null && positionMs == null && video.durationMs > 0 ->
                getString(R.string.video_library_left_format, formatTime(video.durationMs - place))
            else -> null
        }
        item.root.contentDescription = listOfNotNull(
            title, video.title.takeIf { it != title }, duration, spoken ?: item.info.text, state
        ).joinToString(", ")
        ViewCompat.setStateDescription(
            item.root, getString(R.string.video_library_selected).takeIf { isSelected }
        )
        item.root.setOnClickListener {
            if (VideoBuffering.isNetwork(video.path)) {
                // Server videos are not selectable (trash, vault, share need a local file).
                if (selected.isNotEmpty()) return@setOnClickListener
                // The videos of the same server folder, by name, as the queue.
                val queue = networkVideos.orEmpty().filter { it.folder == video.folder }.sortedBy { it.title.lowercase() }
                return@setOnClickListener play(queue, video, resume = false)
            }
            if (selected.isNotEmpty()) {
                toggleSelection(video)
                return@setOnClickListener
            }
            val library = library ?: return@setOnClickListener
            playlistName?.let { name ->
                play(playlistVideos(name), video, resume = false)
                return@setOnClickListener
            }
            // An episode plays with its season, so "Play next automatically" goes on within the season.
            play(shelves?.seasonQueue(video) ?: library.queueOf(video), video, resume = positionMs != null)
        }
        // A long press starts selecting; "Video info" is in the selection's menu. Not for server videos.
        val selectable = !VideoBuffering.isNetwork(video.path)
        item.root.setOnLongClickListener {
            if (selectable) toggleSelection(video)
            selectable
        }
        ViewCompat.replaceAccessibilityAction(
            item.root, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
                .ACTION_LONG_CLICK,
            if (selectable) getString(if (isSelected) R.string.video_library_deselect else R.string.video_library_select)
            else null, null
        )
        val height = look?.takeIf { item.root.id == R.id.videoHero }?.heroHeight()
        if (height == null) loadThumbnail(item.thumbnail, video)
        else if (VideoShelves.watchedKey(video) in withoutPicture) {
            // None of the started films has one: a cover from its name instead of a black hole.
            item.thumbnail.scaleType = android.widget.ImageView.ScaleType.FIT_XY
            item.thumbnail.imageTintList = null
            item.thumbnail.setImageDrawable(me.zhanghai.android.files.design.TitleCoverDrawable(video.title))
        } else {
            // From edge to edge and as high as half the screen: sharp only at that size.
            loadThumbnail(item.thumbnail, video, listWidth(), height) {
                if (withoutPicture.add(VideoShelves.watchedKey(video))) binding.recyclerView.post { render() }
            }
        }
    }

    /** "Video info" for one video: the same tracks the player shows, the file's own size, folder and date. */
    private fun showInfo(video: VideoItem) {
        lifecycleScope.launch {
            val path = Paths.get(video.path)
            val tracks = VideoInfo.probeTracks(applicationContext, path.toUri().toString())
            val info = if (tracks != null) {
                val recorded = withContext(Dispatchers.IO) { VideoInfo.recordedAt(video.path) }
                VideoInfo.fromTracks(
                    video.title, video.path.substringAfterLast('/'), video.durationMs, tracks,
                    getString(R.string.video_info_not_playable)
                ).copy(
                    size = video.size, folder = video.folder, recordedMs = recorded,
                    // The file's average rate, as for the platform path: what a viewer compares between copies.
                    bitrate = if (video.durationMs > 0) video.size * 8_000 / video.durationMs else 0
                )
            } else {
                withContext(Dispatchers.IO) { VideoInfo.fromFile(video) }
            }
            if (!isFinishing && !supportFragmentManager.isStateSaved) showVideoInfo(info, Paths.get(video.path))
        }
    }

    /** A series on a shelf: its name, seasons and episodes, a dot while some are unwatched; a tap opens its page. */
    private fun bindSeries(item: CardViews, series: Series) {
        item.title.text = series.name
        item.duration.isVisible = false
        // Without what was just sent to the trash or the vault.
        val present = series.episodes.filter { it.video.path !in removed }.ifEmpty { series.episodes }
        val count = present.size
        val episodes = getQuantityString(R.plurals.video_library_episodes_format, count, count)
        item.info.text = if (series.seasons.size > 1) {
            getString(
                R.string.video_library_series_info_format,
                getQuantityString(R.plurals.video_library_seasons_format, series.seasons.size, series.seasons.size),
                episodes
            )
        } else {
            episodes
        }
        val unwatched = present.filter { !isWatched(it.video) }
        item.progress.isVisible = false
        item.dot.isVisible = unwatched.isNotEmpty()
        item.check.isVisible = false
        item.thumbnail.colorFilter = null
        item.root.contentDescription = listOfNotNull(
            series.name, item.info.text,
            getString(R.string.video_library_unwatched).takeIf { unwatched.isNotEmpty() }
        ).joinToString(", ")
        ViewCompat.setStateDescription(item.root, null)
        item.root.setOnClickListener {
            if (selected.isNotEmpty()) return@setOnClickListener
            openSeries = seriesKey(series)
            updateToolbar()
            render()
            binding.recyclerView.scrollToPosition(0)
        }
        item.root.setOnLongClickListener(null)
        item.root.isLongClickable = false
        ViewCompat.replaceAccessibilityAction(
            item.root, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
                .ACTION_LONG_CLICK, null, null
        )
        loadThumbnail(item.thumbnail, (unwatched.firstOrNull() ?: present.first()).video)
    }

    private fun isWatched(video: VideoItem): Boolean = VideoShelves.watchedKey(video) in watched

    private fun seriesKey(series: Series): String = series.episodes.first().tag.seriesKey

    private fun addShelf(
        rows: MutableList<Row>, @androidx.annotation.StringRes title: Int, cards: List<Card>, small: Boolean = false
    ) {
        if (cards.isEmpty()) return
        // The new design's heading leads to the whole shelf when not all of it is on the screen.
        val more = look?.let { title in SHELF_PAGES && cards.size > it.fitting(listWidth(), side, small) } == true
        rows += Row.Section(getString(title), if (more) ({ showShelf(title) }) else null)
        rows += Row.Shelf(cards, small)
    }

    private fun listWidth(): Int = binding.root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels

    private fun showShelf(title: Int?) {
        openShelf = title
        updateToolbar()
        render()
        binding.recyclerView.scrollToPosition(0)
    }

    /** "Continue watching": a shelf; in the new design the last film is the big picture at the top and the others follow it. */
    private fun addContinue(rows: MutableList<Row>, cards: List<Card.Video>) {
        if (look == null || cards.isEmpty()) return addShelf(rows, R.string.video_library_continue, cards)
        val hero = cards.firstOrNull { VideoShelves.watchedKey(it.video) !in withoutPicture } ?: cards.first()
        rows += Row.Hero(hero)
        addShelf(rows, R.string.video_look_also_started, cards - hero, small = true)
    }

    /** A saved place, or the next episode of a series ("Up next · S1 E3"). */
    private fun continueCard(card: ContinueCard): Card.Video {
        val episode = card.episode
        if (card.positionMs != null || episode == null) return Card.Video(card.video, card.positionMs)
        return Card.Video(
            card.video, null,
            getString(R.string.video_library_next_episode_format, episode.season, episode.episode),
            getString(R.string.video_library_next_episode_description_format, episode.season, episode.episode)
        )
    }

    private val backCallback = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = goBack()
    }

    override fun onHomeNavigation(): Boolean {
        // The selection and the search below it.
        if (selected.isNotEmpty()) goBack()
        if (binding.toolbar.menu.findItem(R.id.actionSearch)?.isActionViewExpanded == true) goBack()
        return false
    }

    /** Back leaves the selection, then the search, then the series' page. */
    private fun goBack() {
        val search = binding.toolbar.menu.findItem(R.id.actionSearch)
        when {
            selected.isNotEmpty() -> {
                selected.clear()
                updateToolbar()
                render()
            }
            search?.isActionViewExpanded == true -> search.collapseActionView()
            playlistName != null -> {
                playlistName = null
                updateToolbar()
                render()
            }
            openShelf != null -> showShelf(null)
            openSeries != null -> {
                openSeries = null
                updateToolbar()
                render()
            }
            // Nothing left to close (the search was closed just now): back leaves the screen as usual.
            else -> {
                backCallback.isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    private fun toggleSelection(video: VideoItem) {
        if (!selected.remove(video.path)) selected += video.path
        updateToolbar()
        render()
    }

    /**
     * The library's menu (search, "Unwatched only", settings) or, while selecting, the selection's actions; the
     * title is "Ordo Video", the series' name or the number selected.
     */
    private fun updateToolbar() {
        val toolbar = binding.toolbar
        val selecting = selected.isNotEmpty()
        val menu = if (selecting) R.menu.video_library_selection else R.menu.video_library
        if (toolbar.getTag(R.id.toolbar) != menu) {
            // Tagged first: clearing collapses the search, whose listener calls back in here.
            toolbar.setTag(R.id.toolbar, menu)
            toolbar.menu.clear()
            toolbar.inflateMenu(menu)
            if (!selecting) setUpSearch()
        }
        toolbar.menu.findItem(R.id.actionShowInFolderSelection)?.isVisible = selected.size == 1
        toolbar.menu.findItem(R.id.actionRemoveFromPlaylist)?.isVisible = selecting && playlistName != null
        val seriesName = shelves?.series?.find { seriesKey(it) == openSeries }?.name
        toolbar.title = when {
            selecting -> getQuantityString(R.plurals.video_library_selected_format, selected.size, selected.size)
            playlistName != null -> PlaylistStore.title(playlistName!!)
            seriesName != null -> seriesName
            openShelf != null -> getString(checkNotNull(openShelf))
            else -> getString(R.string.launcher_video_label)
        }
        if (selecting || playlistName != null || openSeries != null || openShelf != null) {
            toolbar.setNavigationIcon(
                if (selecting) R.drawable.close_icon_control_normal_24dp
                else androidx.appcompat.R.drawable.abc_ic_ab_back_material
            )
            toolbar.setNavigationIconTint(
                com.google.android.material.color.MaterialColors.getColor(
                    toolbar, com.google.android.material.R.attr.colorOnSurface
                )
            )
            toolbar.navigationContentDescription = getString(
                if (selecting) R.string.video_library_close_selection
                else androidx.appcompat.R.string.abc_action_bar_up_description
            )
        } else {
            toolbar.navigationIcon = null
        }
        if (selecting) {
            val videos = selectedVideos()
            val allWatched = videos.isNotEmpty() && videos.all(::isWatched)
            toolbar.menu.findItem(R.id.actionWatchedSelection)?.setTitle(
                if (allWatched) R.string.video_library_mark_unwatched else R.string.video_library_mark_watched
            )
            toolbar.menu.findItem(R.id.actionInfoSelection)?.isVisible = videos.size == 1
            toolbar.menu.findItem(R.id.actionTrashSelection)?.setTitle(
                if (goesToTrash(videos)) R.string.video_library_trash else R.string.video_library_delete
            )
        }
        backCallback.isEnabled = selecting || playlistName != null || openSeries != null || openShelf != null || query.isNotEmpty() ||
            toolbar.menu.findItem(R.id.actionSearch)?.isActionViewExpanded == true
    }

    private fun setUpSearch() {
        val item = binding.toolbar.menu.findItem(R.id.actionSearch) ?: return
        val searchView = item.actionView as me.zhanghai.android.files.ui.FixQueryChangeSearchView
        searchView.queryHint = getString(R.string.video_library_search_hint)
        searchView.maxWidth = Int.MAX_VALUE
        // Back on: a query typed before selecting (or before the screen was rebuilt) is still there.
        if (query.isNotEmpty()) {
            item.expandActionView()
            searchView.setQuery(query, false)
            searchView.clearFocus()
        }
        searchView.setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(text: String?): Boolean {
                searchView.clearFocus()
                return true
            }

            override fun onQueryTextChange(text: String?): Boolean {
                // The field empties itself when a selection's menu takes its place; that is not the user typing.
                if (query == text.orEmpty() || searchView.shouldIgnoreQueryChange) return true
                query = text.orEmpty()
                backCallback.isEnabled = true
                render()
                binding.recyclerView.scrollToPosition(0)
                return true
            }
        })
        item.setOnActionExpandListener(object : android.view.MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(menuItem: android.view.MenuItem): Boolean {
                backCallback.isEnabled = true
                return true
            }

            override fun onMenuItemActionCollapse(menuItem: android.view.MenuItem): Boolean {
                // Collapsing for the selection's menu keeps the query; only the user's own close clears it.
                if (selected.isEmpty()) {
                    query = ""
                    render()
                }
                updateToolbar()
                return true
            }
        })
    }

    private fun selectedVideos(): List<VideoItem> {
        val byPath = adapter.videoRows()
        return selected.mapNotNull { byPath[it] }
    }

    private fun showLibrary() {
        val open = playlistName != null
        MediaLibrary.VIDEO.show(this, buildList {
            if (Settings.isNewDesign) add(Action(R.id.actionShowAsList, R.string.gallery_show_as_list, R.drawable.design_list_icon_24dp) {
                onMenuItem(R.id.actionShowAsList)
            })
            add(Action(R.string.pdf_tool_sort, R.drawable.sort_icon_control_normal_24dp) {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_VIDEO, getString(R.string.pref_key_video_sort)))
            })
            if (open) {
                add(Action(R.id.actionPlayAsMusic, R.string.video_play_as_music, R.drawable.audio_icon_white_24dp) {
                    onMenuItem(R.id.actionPlayAsMusic)
                })
                add(Action(R.id.actionAddToMusicPlaylist, R.string.video_add_to_music_playlist, R.drawable.playlist_add_icon_white_24dp) {
                    onMenuItem(R.id.actionAddToMusicPlaylist)
                })
            }
            playlistActions(folder == PLAYLISTS && !open, open, open, ::onMenuItem)
        }) {
            pictures(listOf(false, true), !listMode, PdfChoice.VIEW::label, { grid ->
                MediaLibrary.VIDEO.example(this@VideoLauncherActivity).apply { videoGrid = grid }
            }, height = 60) { grid ->
                Settings.VIDEO_VIEW.putValue(if (grid) "grid" else "list")
                updateWidths()
                render()
            }
            add(com.google.android.material.materialswitch.MaterialSwitch(this@VideoLauncherActivity).apply {
                id = R.id.actionUnwatchedOnly
                setText(R.string.video_library_unwatched_only)
                textSize = 14f
                minHeight = dpToDimensionPixelSize(48)
                setPaddingRelative(dpToDimensionPixelSize(8), 0, dpToDimensionPixelSize(8), 0)
                isChecked = unwatchedOnly
                setOnCheckedChangeListener { _, _ -> onMenuItem(R.id.actionUnwatchedOnly) }
            })
        }
    }

    private fun onMenuItem(id: Int): Boolean {
        val videos = selectedVideos()
        when (id) {
            R.id.library_more -> showLibrary()
            R.id.action_home -> me.zhanghai.android.files.home.goHome(this)
            R.id.actionNewPlaylist -> playlistUi.new()
            R.id.actionAddToPlaylist -> {
                playlistUi.pick(videos.map { it.path }, playlistData.keys.toList())
                endSelection()
            }
            R.id.actionAddToMusicPlaylist -> {
                musicPlaylistUi.pick((if (videos.isEmpty()) playlistName?.let(::playlistVideos).orEmpty() else videos).map { it.path })
                endSelection()
            }
            R.id.actionPlayAsMusic -> {
                playAsMusic(if (videos.isEmpty()) playlistName?.let(::playlistVideos).orEmpty() else videos)
                endSelection()
            }
            R.id.actionRenamePlaylist -> playlistName?.let { playlistUi.rename(it) }
            R.id.actionDeletePlaylist -> playlistName?.let(playlistUi::delete)
            R.id.actionReorderPlaylist -> playlistName?.let(playlistUi::reorder)
            R.id.actionRemoveFromPlaylist -> playlistName?.let { name ->
                playlistUi.remove(name, videos.map { it.path })
                endSelection()
            }
            R.id.actionShowAsList -> startActivitySafe(FileListActivity.createCategoryIntent(HomeCategory.VIDEOS))
            R.id.actionUnwatchedOnly -> {
                unwatchedOnly = !unwatchedOnly
                updateToolbar()
                render()
            }
            R.id.actionPlaySelection -> if (videos.isNotEmpty()) {
                endSelection()
                play(videos, videos.first(), resume = false, asList = playlistName != null || videos.size > 1)
            }
            R.id.actionWatchedSelection -> {
                val watch = !videos.all(::isWatched)
                val keys = videos.map(VideoShelves::watchedKey)
                val context = applicationContext
                endSelection()
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { VideoWatchedStore(context).set(keys, watch) }
                    load()
                }
            }
            R.id.actionShareSelection -> {
                startActivitySafe(
                    videos.map { Paths.get(it.path).fileProviderUri }
                        .createSendStreamIntent(videos.map { MimeType.guessFromPath(it.path) })
                        .withChooser()
                )
                endSelection()
            }
            R.id.actionTrashSelection -> {
                val toTrash = goesToTrash(videos)
                confirm(
                    if (toTrash) R.plurals.video_library_trash_title_format
                    else R.plurals.video_library_delete_title_format,
                    when {
                        toTrash -> R.string.video_library_trash_message
                        Trash.isEnabled -> R.string.trash_not_supported_message
                        else -> R.string.video_library_delete_message
                    },
                    if (toTrash) R.string.video_library_trash else R.string.video_library_delete, videos
                ) { FileJobService.delete(it, this, !toTrash) }
            }
            R.id.actionVaultSelection -> confirm(
                null, null, R.string.vault_move_confirm_action, videos
            ) { FileJobService.moveToVault(it, this) }
            R.id.actionInfoSelection -> videos.singleOrNull()?.let {
                endSelection()
                showInfo(it)
            }
            R.id.actionShowInFolderSelection -> videos.singleOrNull()?.let {
                endSelection()
                startActivitySafe(FileListActivity.createShowInFolderIntent(Paths.get(it.path)))
            }
            else -> return false
        }
        return true
    }

    /** Whether deleting exactly these videos moves them to the trash; as in the file list, one that can't go
     *  there makes it a permanent delete of all of them, and the question says so. */
    private fun goesToTrash(videos: List<VideoItem>): Boolean =
        Trash.deleteOffer(videos.map { Paths.get(it.path) }) != DeleteOffer.PERMANENT

    /** Asks before [action] takes the videos out of the library (trash, delete, vault); null texts: the vault's. */
    private fun confirm(
        title: Int?, message: Int?, positive: Int, videos: List<VideoItem>,
        action: (List<java8.nio.file.Path>) -> Unit
    ) {
        if (videos.isEmpty()) return
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(
                if (title != null) getQuantityString(title, videos.size, videos.size)
                else getString(R.string.vault_move_title)
            )
            .setMessage(
                if (message != null) getString(message)
                else getQuantityString(R.plurals.vault_move_message_format, videos.size, videos.size)
            )
            .setPositiveButton(positive) { _, _ ->
                action(videos.map { Paths.get(it.path) })
                videos.mapTo(removed) { it.path }
                endSelection()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun endSelection() {
        selected.clear()
        updateToolbar()
        render()
    }

    private fun loadThumbnail(
        view: android.widget.ImageView, video: VideoItem, width: Int = THUMBNAIL_WIDTH, height: Int = width * 9 / 16,
        onNoPicture: () -> Unit = {}
    ) {
        fun showPlaceholder() {
            view.scaleType = android.widget.ImageView.ScaleType.CENTER
            view.imageTintList = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    view, com.google.android.material.R.attr.colorOnSurfaceVariant
                )
            )
        }
        showPlaceholder()
        val attributes = video.thumbnailAttributes
        view.load(attributes?.let { Paths.get(video.path) to it }) {
            size(width, height)
            scale(Scale.FILL)
            allowHardware(false)
            placeholder(R.drawable.video_icon_white_24dp)
            error(R.drawable.video_icon_white_24dp)
            fallback(R.drawable.video_icon_white_24dp)
            listener(
                onStart = { showPlaceholder() },
                onError = { _, _ -> onNoPicture() },
                onSuccess = { _, _ ->
                    view.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                    view.imageTintList = null
                }
            )
        }
    }

    /**
     * Machine-made names (cameras, `lv_…`, `grok_video_…`, screen recordings, WhatsApp …) read as a moment,
     * "18. Nov. · 14:19" in the device's language — from the name when it holds a stamp, else from the file.
     * A title a person could have typed stays as it is. TalkBack still hears the real name.
     */
    private fun displayTitle(video: VideoItem): String {
        if (!Settings.VIDEO_CAMERA_NAMES.valueCompat) return video.title
        val time = VideoLibrary.cameraTime(video.title)
        val millis = when {
            time != null -> java.util.Calendar.getInstance().apply {
                clear()
                set(time[0], time[1] - 1, time[2], time[3], time[4])
            }.timeInMillis
            VideoLibrary.isMachineMade(video.title) && video.dateAddedMs > 0L -> video.dateAddedMs
            else -> return video.title
        }
        return getString(
            R.string.video_library_camera_title_format,
            DateUtils.formatDateTime(this, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH),
            android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(millis))
        )
    }

    private sealed class Row {
        class Playlist(val name: String) : Row()
        object PlaylistActions : Row()
        /** [open] shows everything of the shelf under it. */
        class Section(val title: String, val open: (() -> Unit)? = null) : Row()
        /** A sideways row of cards: "Continue watching", series, films, recently added. */
        class Shelf(val cards: List<Card>, val small: Boolean = false) : Row()
        /** The new design's chips of the folders, a row of the list instead of a bar over it. */
        object Folders : Row()
        /** The new design's big picture of the last film, instead of the first one on the shelf. */
        class Hero(val card: Card.Video) : Row()
        class Video(val video: VideoItem, val label: String? = null, val positionMs: Long? = null) : Row()
    }

    private sealed class Card {
        class Video(
            val video: VideoItem, val positionMs: Long?, val label: String? = null, val spoken: String? = null
        ) : Card()
        class Show(val series: Series) : Card()
    }

    private class Loaded(
        val library: VideoLibrary,
        val shelves: VideoShelves,
        val continueCards: List<ContinueCard>,
        val positions: Map<String, Long>,
        val watched: Map<String, Long>
    )

    private class Holder(view: View) : RecyclerView.ViewHolder(view)

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows = emptyList<Row>()

        // Every selectable card also has a row in the current list.
        fun videoRows(): Map<String, VideoItem> =
            rows.asSequence().filterIsInstance<Row.Video>().associate { it.video.path to it.video }

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun submit(newRows: List<Row>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = rows.size

        override fun getItemViewType(position: Int): Int = when (rows[position]) {
            is Row.Playlist -> TYPE_PLAYLIST
            is Row.PlaylistActions -> TYPE_PLAYLIST_ACTIONS
            is Row.Section -> TYPE_SECTION
            is Row.Shelf -> TYPE_CONTINUE
            is Row.Hero -> TYPE_HERO
            is Row.Folders -> TYPE_FOLDERS
            is Row.Video -> if (listMode) TYPE_ROW else TYPE_VIDEO
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            when (viewType) {
                TYPE_PLAYLIST -> Holder(MusicLibraryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
                    .also { if (Settings.isNewDesign) stylePlaylistRow(it) }.root)
                TYPE_PLAYLIST_ACTIONS -> Holder(MusicLibraryActionsBinding.inflate(LayoutInflater.from(parent.context), parent, false)
                    .also { if (Settings.isNewDesign) stylePlaylistActions(it) }.root)
                TYPE_SECTION -> Holder(TextView(parent.context).apply {
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_MaterialComponents_Headline6)
                    setTextColor(currentTextColorOnSurface())
                    val padding = resources.getDimensionPixelSize(R.dimen.phi_13)
                    setPadding(0, padding * 2, 0, padding)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    ViewCompat.setAccessibilityHeading(this, true)
                    look?.section(this)
                })
                TYPE_CONTINUE -> Holder(RecyclerView(parent.context).apply {
                    layoutManager = LinearLayoutManager(parent.context, RecyclerView.HORIZONTAL, false)
                    clipToPadding = false
                    // Its cards reach to the screen edge while scrolling, aligned with the grid at rest.
                    layoutParams = ViewGroup.MarginLayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    if (look != null) hideCutNames()
                })
                TYPE_HERO -> Holder(
                    LayoutInflater.from(parent.context).inflate(R.layout.video_library_hero, parent, false).also { look?.hero(it) }
                )
                TYPE_FOLDERS -> Holder(checkNotNull(look).folderRow())
                TYPE_ROW -> Holder(
                    VideoLibraryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false).root
                        .also { look?.card(it, row = true) }
                )
                else -> Holder(VideoLibraryItemBinding.inflate(LayoutInflater.from(parent.context), parent, false).root
                    .also { look?.card(it, row = false) })
            }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val row = rows[position]) {
                is Row.Playlist -> MusicLibraryRowBinding.bind(holder.itemView).apply {
                    title.text = PlaylistStore.title(row.name)
                    info.isVisible = false
                    duration.isVisible = false
                    more.isVisible = true
                    more.contentDescription = getString(R.string.music_more_options, title.text)
                    art.cover.setImageDrawable(me.zhanghai.android.files.viewer.audio.MusicPlaceholderDrawable(
                        this@VideoLauncherActivity, title.text.toString(), R.drawable.queue_music_icon_white_24dp))
                    root.setOnClickListener {
                        playlistName = row.name
                        updateToolbar()
                        render()
                    }
                    more.setOnClickListener { playlistMenu(it, row.name) }
                }
                is Row.PlaylistActions -> MusicLibraryActionsBinding.bind(holder.itemView).apply {
                    play.setOnClickListener {
                        playlistName?.let(::playlistVideos)?.let { if (it.isNotEmpty()) this@VideoLauncherActivity.play(it, it.first(), false) }
                    }
                    shuffle.setOnClickListener {
                        playlistName?.let(::playlistVideos)?.let { if (it.isNotEmpty()) this@VideoLauncherActivity.play(it, it.random(), false, true) }
                    }
                }
                is Row.Section -> (holder.itemView as TextView).let {
                    it.text = row.title
                    look?.bindSection(it, row.open)
                }
                is Row.Folders -> look?.bindFolderRow(holder.itemView)
                is Row.Shelf -> {
                    val list = holder.itemView as RecyclerView
                    (list.layoutParams as ViewGroup.MarginLayoutParams).apply {
                        marginStart = -side
                        marginEnd = -side
                    }
                    list.setPaddingRelative(side, 0, side, 0)
                    list.adapter = ShelfAdapter(row.cards, row.small)
                }
                is Row.Hero -> {
                    look?.bindHero(holder.itemView) { showInfo(row.card.video) }
                    val card = row.card
                    bind(cardViews(holder.itemView, row = false), card.video, card.positionMs, card.label, card.spoken)
                }
                is Row.Video ->
                    bind(cardViews(holder.itemView, holder.itemViewType == TYPE_ROW), row.video, row.positionMs, row.label)
            }
        }
    }

    private inner class ShelfAdapter(private val items: List<Card>, private val small: Boolean) :
        RecyclerView.Adapter<Holder>() {
        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val item = VideoLibraryItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            val density = resources.displayMetrics.density
            item.root.layoutParams = RecyclerView.LayoutParams(
                look?.shelfCardWidth(listWidth(), side, items.size, small)
                    ?: ((if (resources.configuration.screenWidthDp >= 600) 280 else 240) * density).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = resources.getDimensionPixelSize(R.dimen.phi_13) }
            look?.card(item.root, row = false)
            look?.shelfPicture(item.root, alone = items.size == 1)
            return Holder(item.root)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val views = cardViews(holder.itemView, row = false)
            when (val card = items[position]) {
                is Card.Video -> bind(views, card.video, card.positionMs, card.label, card.spoken)
                is Card.Show -> bindSeries(views, card.series)
            }
        }
    }

    private fun currentTextColorOnSurface(): Int =
        com.google.android.material.color.MaterialColors.getColor(
            binding.root, com.google.android.material.R.attr.colorOnSurface
        )

    /** The gaps between grid cells; the outer edges come from the list's padding. */
    private inner class Spacing : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val position = parent.getChildAdapterPosition(view)
            if (position == RecyclerView.NO_POSITION || adapter.getItemViewType(position) != TYPE_VIDEO) return
            val column = (view.layoutParams as GridLayoutManager.LayoutParams).spanIndex
            val gap = resources.getDimensionPixelSize(R.dimen.phi_13)
            outRect.left = gap * column / columns
            outRect.right = gap - gap * (column + 1) / columns
        }
    }

    companion object {
        private const val STATE_FOLDER = "folder"
        private const val NETWORK = "ordo:network"
        private const val PLAYLISTS = "ordo:playlists"
        private const val STATE_SERIES = "series"
        private const val STATE_SHELF = "shelf"
        private val SHELF_PAGES = listOf(R.string.video_look_also_started, R.string.video_library_films, R.string.video_library_recent)
        private const val STATE_QUERY = "query"
        private const val STATE_UNWATCHED = "unwatchedOnly"
        private const val STATE_SELECTED = "selected"
        private const val STATE_SELECTED_TOKEN = "selectedToken"
        // Darkens a selected card's picture under its check.
        private val SELECTED_SCRIM =
            android.graphics.PorterDuffColorFilter(0x66000000, android.graphics.PorterDuff.Mode.SRC_ATOP)
        private const val TYPE_SECTION = 0
        private const val TYPE_CONTINUE = 1
        private const val TYPE_VIDEO = 2
        private const val TYPE_ROW = 3
        private const val TYPE_HERO = 4
        private const val TYPE_FOLDERS = 5
        private const val TYPE_PLAYLIST = 6
        private const val TYPE_PLAYLIST_ACTIONS = 7
        private const val CELL_DP = 180
        // The new design's pictures on a wide screen are bigger.
        private const val WIDE_CELL_DP = 280
        private const val THUMBNAIL_WIDTH = 512
    }
}
