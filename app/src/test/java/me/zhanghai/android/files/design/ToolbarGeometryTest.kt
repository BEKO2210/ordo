/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.design

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Binder
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.media3.session.MediaController
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.apps.AppsActivity
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.editor.image.studio.ToolBarView
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListAdapter
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.gallery.GalleryActivity
import me.zhanghai.android.files.gallery.GalleryImage
import me.zhanghai.android.files.gallery.GalleryRepository
import me.zhanghai.android.files.home.HomeActivity
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.settings.BookmarkDirectoryListActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.settings.StandardDirectoryListActivity
import me.zhanghai.android.files.storage.AddLanSmbServerActivity
import me.zhanghai.android.files.storage.EditFtpServerActivity
import me.zhanghai.android.files.storage.EditFtpServerFragment
import me.zhanghai.android.files.storage.EditSftpServerActivity
import me.zhanghai.android.files.storage.EditSftpServerFragment
import me.zhanghai.android.files.storage.EditSmbServerActivity
import me.zhanghai.android.files.storage.EditSmbServerFragment
import me.zhanghai.android.files.storage.EditWebDavServerActivity
import me.zhanghai.android.files.storage.EditWebDavServerFragment
import me.zhanghai.android.files.storage.StorageListActivity
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.vault.VaultActivity
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.audio.MiniPlayer
import me.zhanghai.android.files.viewer.audio.MusicLauncherActivity
import me.zhanghai.android.files.viewer.audio.MusicLauncherScreenTest.FakeMediaStore
import me.zhanghai.android.files.viewer.audio.MusicTagEditorActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfToolbar
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity
import me.zhanghai.android.files.viewer.video.VideoItem
import me.zhanghai.android.files.viewer.video.VideoLauncherActivity
import me.zhanghai.android.files.viewer.video.VideoLibrary
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** Render each action separately, but measure its painted pixels in the coordinates of the whole bar. */
class ToolbarGeometryTest : NewDesignScreens() {
    @get:Rule val temp = TemporaryFolder()
    private val film = VideoItem("/storage/emulated/0/Movies/Film.mp4", "Film", 100000, 100, 0)
    private val problems = mutableListOf<String>()
    private val seen = mutableSetOf<String>()
    private var start = 0f
    private var end = 0f
    private var widthDp = 0
    private lateinit var configuration: String

    @Test fun classic360() = checkBars("classic", Look.PHONE_360)
    @Test fun classic412() = checkBars("classic", Look.LIGHT)
    @Test fun classicTablet() = checkBars("classic", Look.TABLET)
    @Test fun new360() = checkBars("golden", Look.PHONE_360)
    @Test fun new412() = checkBars("golden", Look.LIGHT)
    @Test fun newTablet() = checkBars("golden", Look.TABLET)

    // Galaxy S21, 1080 px at 450 dpi. At this width changing just More from 40 to
    // 48 dp used to cost the whole selection group. Also check a narrower window.
    @Test fun musicSelectionOnNarrowPhones() {
        start = 36f
        end = 32f
        for (qualifiers in listOf(Look.PHONE_320.qualifiers, "de-w384dp-h854dp-port-night-450dpi")) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            prepare("golden")
            for (scale in listOf(1f, 1.3f)) {
                RuntimeEnvironment.setFontScale(scale)
                configuration = "golden ${widthDp}dp $scale"
                checkMusic()
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    private fun checkMusic() {
        Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        FakeMediaStore.songs = listOf("Lied", "Lied2").map { title ->
            mapOf(MediaStore.Audio.Media.DATA to "/storage/emulated/0/$title.mp3", MediaStore.Audio.Media.TITLE to title,
                MediaStore.Audio.Media.MIME_TYPE to "audio/mpeg", MediaStore.Audio.Media.DURATION to 180000L)
        }
        try {
            screen<MusicLauncherActivity> {
                idleMainUntil { findViewById<Toolbar>(R.id.toolbar).navigationIcon != null }
            }
        } finally {
            FakeMediaStore.songs = emptyList()
        }
    }

    private fun prepare(design: String) {
        Settings.DESIGN.putValue(design)
        val app = RuntimeEnvironment.getApplication()
        widthDp = app.resources.configuration.screenWidthDp
        app.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", true).commit()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, AudioPlaybackService::class.java), Binder())
    }

    private fun checkBars(design: String, look: Look) = onEach(look) {
        prepare(design)
        val app = RuntimeEnvironment.getApplication()
        if (FileSystemProvider.installedProviders().none { it.scheme == "nio-test" }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        val root = temp.newFolder("Reisen")
        val note = File(root, "Einkauf.txt").apply { writeText("Milch") }
        val picture = File(root, "Bild.png").apply {
            outputStream().use { Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun nio(file: File) = Paths.get(URI.create("nio-test://${file.absolutePath}"))
        for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setFontScale(scale)
            configuration = "$design $look $scale"
            start = Float.NaN
            end = Float.NaN
            seen.clear()
            screen<FileListActivity>(FileListActivity.createViewIntent(nio(root))) {
                idleMainUntil { fileRows()?.findViewHolderForAdapterPosition(0) != null }
            }
            // The file list itself must also keep its original visible margins.
            val tablet = look == Look.TABLET
            assertEquals("$configuration file list start", if (tablet) 44f else 36f, start, 1f)
            assertEquals("$configuration file list end", if (tablet) 36f else 32f, end, 1f)
            screen<FileListActivity>(FileListActivity.OpenDirectoryContract().createIntent(app, nio(root)))
            screen<PdfViewerActivity> {
                val bar = findViewById<Toolbar>(R.id.toolbar)
                bar.title = "Rechnung.pdf"
                val page = getString(R.string.pdf_viewer_page_format, 1, 8)
                // No renderer here. Reproduce the loaded viewer, including the detached tool strip.
                if (Settings.isNewDesign) {
                    (bar as PdfToolbar).page("1/8", page)
                    val tools = findViewById<ViewGroup>(R.id.pdfTools)
                    (tools.parent as View).isVisible = true
                    tools.children.forEach { it.isVisible = true }
                } else {
                    bar.subtitle = page
                    bar.descendants.filterIsInstance<MaterialButton>().forEach { it.isVisible = true }
                }
                for (i in 0 until bar.menu.size()) bar.menu.getItem(i).apply { isVisible = itemId == R.id.pdf_more }
            }
            screen<AboutActivity>()
            screen<AnalysisActivity>(AnalysisActivity.createIntent(app, root.path))
            screen<AppsActivity>()
            screen<BackupActivity>()
            screen<BookmarkDirectoryListActivity>()
            screen<StandardDirectoryListActivity>()
            screen<SettingsActivity>()
            screen<StorageListActivity>()
            // Inflate the LAN form without starting its discovery worker.
            val lan = Robolectric.buildActivity(AddLanSmbServerActivity::class.java).create(Bundle()).start().resume().visible()
            controllers += lan
            lan.get().run {
                setContentView(R.layout.add_lan_smb_server_fragment)
                val toolbar = findViewById<Toolbar>(R.id.toolbar)
                setSupportActionBar(toolbar)
                supportActionBar!!.setDisplayHomeAsUpEnabled(true)
                dressPage(toolbar)
                examine(this)
            }
            screen<EditSmbServerActivity>(args = EditSmbServerFragment.Args())
            screen<EditWebDavServerActivity>(args = EditWebDavServerFragment.Args())
            screen<EditFtpServerActivity>(args = EditFtpServerFragment.Args())
            screen<EditSftpServerActivity>(args = EditSftpServerFragment.Args())
            screen<FtpServerActivity>()
            screen<LegalActivity>()
            screen<TrashActivity>()
            screen<VaultActivity>()
            mockkConstructor(GalleryRepository::class)
            try {
                every { anyConstructed<GalleryRepository>().load() } returns listOf(
                    GalleryImage("content://media/1", "Bild.jpg", "image/jpeg", 1, 0, filePath = "/storage/emulated/0/Bild.jpg")
                )
                screen<GalleryActivity> { idleMainUntil { tile() != null } }
            } finally {
                unmockkConstructor(GalleryRepository::class)
            }
            screen<TextLauncherActivity>()
            screen<TextEditorActivity>(Intent(app, TextEditorActivity::class.java).apply {
                extraPath = nio(note)
                TextEditorActivity.markInternal(this)
            }) {
                // Loading hides Save again when it ends; only then expose it for measurement (CI, 31.12.2026).
                idleMainUntil { findViewById<EditText>(R.id.textEdit)?.text?.toString() == "Milch" }
            }
            screen<ImageViewerActivity>(Intent(app, ImageViewerActivity::class.java).apply {
                ImageViewerActivity.putExtras(this, listOf(nio(picture)), 0)
            })
            screen<ImageEditorActivity>(ImageEditorActivity.createIntent(app, Paths.get(picture.path)))
            screen<MusicTagEditorActivity>(MusicTagEditorActivity.createIntent(app, listOf(File(root, "Lied.mp3").path))) {
                // The missing fixture finishes loading with a notice and hides Save. Only then expose it for measurement.
                idleMainUntil { findViewById<View>(R.id.notice).isVisible }
                findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSave).isVisible = true
            }
            checkMusic()
            screen<AudioPlayerActivity>(AudioPlayerActivity.createSessionIntent(app))
            screen<VideoLauncherActivity> {
                idleMainUntil { library != null }
                val films = listOf(film)
                library = VideoLibrary(films, true, java.text.Collator.getInstance())
                shelves = VideoShelves(films, java.text.Collator.getInstance())
                render()
            }
            screen<VideoPlayerActivity>(Intent(app, VideoPlayerActivity::class.java).apply {
                VideoPlayerActivity.putExtras(this, listOf(Paths.get(File(root, "Film.mp4").path)), 0)
            })
            screen<HomeActivity>()
            val missing = requiredBars(design) - seen
            if (missing.isNotEmpty()) problems += "$configuration unmeasured $missing"
        }
        assertEquals("", problems.joinToString("\n"))
    }

    // Compare the actual inflated layouts (also fragment and dialog windows) with all resource
    // directories. The two designs replace these layouts. The Studio toolbar is a hidden menu holder.
    private fun requiredBars(design: String): Set<String> {
        val replaced = if (design == "classic") setOf(
            "gallery_fragment_design", "image_viewer_fragment_design", "image_editor_studio_bar", "audio_player_studio"
        ) else setOf("gallery_fragment", "image_viewer_fragment", "image_editor_fragment", "audio_player_activity")
        val tag = Regex("""<[\w.]*Toolbar\b[^>]*>""")
        val id = Regex("""android:id="@\+?id/(\w+)"""")
        return buildSet {
            add("file_list_fragment_selection_bar_include/selectionBar")
            add("restore_delete_bar_include/restoreDeleteBar")
            add("home_fragment/searchCard")
            if (design == "golden") {
                add("image_editor_studio_bar/studioBar")
                add("ToolBarView/ToolBarView")
            }
            for (folder in File("src/main/res").listFiles()!!.filter { it.name.startsWith("layout") }) {
                for (file in folder.listFiles()!!.filter { it.extension == "xml" }) {
                    val layout = file.nameWithoutExtension
                    if (layout in replaced) continue
                    for (match in tag.findAll(file.readText())) {
                        val name = id.find(match.value)?.groupValues?.get(1) ?: "no id"
                        if (layout != "image_editor_studio_bar" || name != "toolbar") add("$layout/$name")
                    }
                }
            }
        }
    }

    private inline fun <reified T : Activity> screen(
        intent: Intent? = null, args: ParcelableArgs? = null, prepare: T.() -> Unit = {}
    ) {
        val activity = launch<T>(if (args == null) intent else Intent(RuntimeEnvironment.getApplication(), T::class.java)
            .putExtra(args.javaClass.name, args))
        settle(activity)
        activity.prepare()
        examine(activity)
    }

    private fun examine(activity: Activity) {
        val name = activity.javaClass.simpleName.removeSuffix("Activity")
        try {
            settle(activity)
            inspect(name, activity.window.decorView as ViewGroup)
            ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach {
                inspect("$name/dialog", it.window!!.decorView as ViewGroup, false)
            }
            val root = activity.window.decorView as ViewGroup
            // Exercise the menus also with a folder, a playable local file or a non-empty list.
            // No vault contents or real files are needed to lay out the conditional actions.
            fun withAction(state: String, id: Int) {
                val bar = activity.findViewById<Toolbar>(R.id.toolbar)
                val item = bar.menu.findItem(id)
                val previous = item.isVisible
                item.isVisible = true
                settle(activity)
                measure("$name/$state", bar)
                item.isVisible = previous
            }
            when (activity) {
                is MusicLauncherActivity -> {
                    withAction("album", R.id.actionEditAll)
                    withAction("playlist", R.id.actionDeletePlaylist)
                }
                is AudioPlayerActivity -> if (!Settings.isNewDesign) withAction("local", R.id.actionFavorite)
                is AnalysisActivity -> withAction("folder", R.id.action_open_folder)
                is VaultActivity -> withAction("unlocked", R.id.action_lock)
                is TrashActivity -> if (Settings.isNewDesign) withAction("nonempty", R.id.action_select)
                is FileListActivity -> if (activity.intent.action == Intent.ACTION_OPEN_DOCUMENT_TREE) {
                    val bar = activity.findViewById<Toolbar>(R.id.bottomToolbar)
                    bar.menu.findItem(R.id.action_open).isVisible = false
                    bar.menu.findItem(R.id.action_create).isVisible = true
                    settle(activity)
                    measure("$name/create", bar)
                    bar.menu.clear()
                    bar.inflateMenu(R.menu.file_list_paste)
                    bar.menu.findItem(R.id.action_paste).setTitle(R.string.file_list_paste_action_move_here)
                    settle(activity)
                    measure("$name/paste", bar)
                }
            }
            if (activity is ImageEditorActivity) {
                val row = activity.findViewById<LinearLayout>(R.id.toolRow)
                if (row.orientation == LinearLayout.HORIZONTAL) measure("$name/toolRow", row, scrollable = true)
            }
            if (activity is AnalysisActivity) {
                val actions = activity.findViewById<ViewGroup>(R.id.actionBar)
                actions.isVisible = true
                settle(activity)
                measure("$name/selection", actions)
            }
            root.descendants.filterIsInstance<ToolBarView>().singleOrNull()?.let { tool ->
                tool.show(R.string.image_editor_tool_part, {}, {}, {})
                tool.isVisible = true
                settle(activity)
                measure("$name/tool", tool)
            }
            if (activity is AudioPlayerActivity && Settings.isNewDesign) {
                val dock = activity.findViewById<LinearLayout>(R.id.dock)
                if (dock.orientation == LinearLayout.HORIZONTAL) measure("$name/dock", dock)
            }
            if (activity is VideoPlayerActivity) {
                val speed = activity.findViewById<View>(R.id.speed)
                val tools = if (Settings.isNewDesign) speed.parent.parent else speed.parent
                measure("$name/tools", tools as ViewGroup)
            }
            if (activity is TextEditorActivity && Settings.isNewDesign) {
                // In the new design Save appears in the bar when the text changes.
                val bar = activity.findViewById<Toolbar>(R.id.toolbar)
                bar.menu.findItem(R.id.action_save).isVisible = true
                settle(activity)
                check(bar.findViewById<View>(R.id.action_save)?.isShown == true)
                measure("$name/withSave", bar)
            }
            if (activity is PdfViewerActivity && Settings.isNewDesign) {
                measure("$name/tools", activity.findViewById(R.id.pdfTools))
            }
            if (activity is TextEditorActivity || activity is PdfViewerActivity) {
                activity.findViewById<View>(R.id.findBar)?.let {
                    activity.findViewById<View>(R.id.pagePane)?.isVisible = true
                    it.isVisible = true
                    settle(activity)
                    measure("$name/find", it.findViewById<View>(R.id.findPreviousButton).parent as ViewGroup)
                }
            }
            // Exercise the same selection handlers without a MediaStore or an unlocked vault.
            when (activity) {
                is FileListActivity -> {
                    if (activity.intent.action != Intent.ACTION_VIEW) return
                    check(activity.fileRows()!!.findViewHolderForAdapterPosition(0)!!.itemView.performLongClick())
                }
                is GalleryActivity -> activity.tile()!!.performLongClick()
                is MusicLauncherActivity -> activity.toggleSelection("/storage/emulated/0/Lied.mp3")
                is VideoLauncherActivity -> activity.toggleSelection(film)
                is TrashActivity, is VaultActivity -> activity.findViewById<View>(R.id.restoreDeleteBar).isVisible = true
                else -> return
            }
            settle(activity)
            inspect("${name}Selection", activity.window.decorView as ViewGroup)
            if (activity is MusicLauncherActivity) {
                // With a live queue two more items compete for room in the same menu group.
                val player = mockk<MediaController>(relaxed = true)
                every { player.mediaItemCount } returns 1
                val mini = activity.javaClass.getDeclaredMethod("getMiniPlayer").apply { isAccessible = true }.invoke(activity)
                val controller = MiniPlayer::class.java.getDeclaredField("controller").apply { isAccessible = true }
                controller.set(mini, player)
                try {
                    activity.toggleSelection("/storage/emulated/0/Lied2.mp3")
                } finally {
                    controller.set(mini, null)
                }
                settle(activity)
                inspect("MusicQueued", root)
                val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
                check(menu.findItem(R.id.actionSelectionPlaylist).isVisible)
                val count = activity.findViewById<TextView>(R.id.selectionCount)
                assertEquals("2 ausgewählt", (count.contentDescription ?: count.text).toString())
                check(count.isShown && count.width > 0 && count.layout.getLineEnd(0) == count.text.length)
            }
        } finally {
            closeAll()
        }
    }

    private fun FileListActivity.fileRows() = (window.decorView as ViewGroup).descendants.filterIsInstance<RecyclerView>()
        .firstOrNull { it.adapter is FileListAdapter }

    private fun GalleryActivity.tile() = findViewById<RecyclerView>(R.id.recyclerView).descendants
        .firstOrNull { it.contentDescription?.startsWith("Bild.jpg") == true }

    private fun Activity.toggleSelection(entry: Any) {
        javaClass.getDeclaredMethod("toggleSelection", entry.javaClass).apply { isAccessible = true }.invoke(this, entry)
    }

    private fun inspect(name: String, root: ViewGroup, required: Boolean = true) {
        val bars = root.descendants.filterIsInstance<ViewGroup>().filter {
            it.isShown && (it is Toolbar || it.id in listOf(R.id.studioBar, R.id.selectionBar, R.id.restoreDeleteBar, R.id.searchCard) ||
                name == "ImageViewer" && it.id == R.id.bottomBar)
        }.toList()
        if (required && bars.isEmpty()) problems += "$configuration $name missing"
        for (bar in bars) measure("$name/${bar.label}", bar)
    }

    private val View.label get() = if (id > 0) resources.getResourceEntryName(id) else javaClass.simpleName

    private fun View.isOverflow() = this is ImageView && parent is ActionMenuView ||
        parent is ToolBarView && this is ImageButton && this !== (parent as ToolBarView).getChildAt(0) ||
        id == R.id.actionMore || id == R.id.studioMore || id == R.id.moreButton

    private fun View.isBarAction() = this is ImageButton || isOverflow() ||
        this is TextView && this !is EditText && (isClickable || parent is ActionMenuView)

    // Direct controls in 0b4762a48, plus Play in Music and Search in PDF. A visible
    // MenuItem can still be in the overflow. Only count views in the measured row.
    private fun directActions(name: String): List<String> {
        val modern = Settings.isNewDesign
        val tablet = widthDp >= 600
        return when (name) {
            "FileList/toolbar", "FileListSelection/toolbar" -> if (modern) listOf("action_search")
                else listOf("action_search", "action_view_sort")
            "FileList/create" -> listOf("action_create")
            "FileList/paste" -> listOf("action_paste")
            "Analysis/folder" -> listOf("action_open_folder")
            "Vault/unlocked" -> listOf("action_lock")
            "Trash/nonempty" -> listOf("action_select")
            "MusicLauncher/album", "MusicLauncher/playlist" -> buildList {
                add("actionSearch")
                if (widthDp >= 360) add(if (name.endsWith("/album")) "actionEditAll" else "actionDeletePlaylist")
            }
            "AudioPlayer/local" -> listOf("actionCast", "actionOutput", "actionSound", "actionFavorite", "library_more")
            "FileList/bottomToolbar" -> listOf("action_open")
            "FileListSelection/overlayToolbar" -> if (modern) listOf("action_select_all") else emptyList()
            "FileListSelection/selectionBar" -> listOf("selectionMoveButton", "selectionCopyButton",
                "selectionShareButton", "selectionMoreButton", "selectionDeleteButton")
            "PdfViewer/toolbar" -> if (modern) emptyList() else listOf("darkButton", "searchButton", "pdf_more")
            "PdfViewer/tools" -> listOf("pdfPageButton", "searchButton", "darkButton", "pdfMoreButton")
            "PdfViewer/find", "TextEditor/find" -> listOf("findPreviousButton", "findNextButton", "findCloseButton")
            "Apps/toolbar" -> listOf("action_search")
            "Settings/toolbar" -> listOf("action_search", "library_more")
            "TextLauncher/toolbar" -> listOf("action_search", "pdf_more")
            "TextEditor/toolbar" -> if (modern) listOf("pdf_more") else listOf("action_save", "pdf_more")
            "TextEditor/withSave" -> listOf("action_save")
            "Analysis/selection" -> listOf("deleteButton")
            "TrashSelection/restoreDeleteBar", "VaultSelection/restoreDeleteBar" ->
                listOf("restoreButton", "deletePermanentlyButton")
            "Gallery/toolbar" -> listOf("action_search", "library_more")
            "GallerySelection/toolbar" -> listOf(if (modern) "action_select_all" else "action_search")
            "GallerySelection/selectionBar" -> listOf("selectionShareButton", "selectionDeleteButton",
                if (modern) "selectionMoveButton" else "selectionMoreButton")
            "ImageViewer/bottomBar" -> listOf("shareButton", "deleteButton") + if (modern) listOf("infoButton") else emptyList()
            "ImageEditor/toolbar" -> listOf("action_undo", "action_redo", "action_export", "action_save") +
                if (widthDp == 360) emptyList() else listOf("action_compare")
            "ImageEditor/studioBar" -> listOf("studioClose", "studioUndo", "studioRedo", "studioSave", "studioMore")
            "ImageEditor/tool" -> listOf("ImageButton", "BarLabel", "ImageButton")
            "ImageEditor/toolRow" -> List(12) { if (modern) "StudioToolView" else "BarActionButton" }
            "MusicTagEditor/toolbar" -> listOf("actionSave")
            "MusicLauncher/toolbar" -> listOf("actionSearch", "library_more")
            "MusicLauncherSelection/toolbar" -> listOf("actionSelectionPlay", "actionSelectionPlaylist")
            "MusicQueued/toolbar" -> listOf("actionSelectionPlay", "actionSelectionPlayNext",
                "actionSelectionQueue") + if (widthDp == 320) emptyList() else listOf("actionSelectionPlaylist")
            "AudioPlayer/toolbar" -> if (modern) listOf("library_more") else listOf("actionCast", "actionOutput", "actionSound", "library_more")
            "AudioPlayer/dock" -> listOf("actionSound", "queueChip", "actionCast")
            "VideoLauncher/toolbar" -> listOf("actionSearch", "library_more")
            "VideoLauncherSelection/toolbar" -> listOf("actionPlaySelection", "actionShareSelection") +
                if (tablet) listOf("actionTrashSelection") else emptyList()
            "VideoPlayer/toolbar" -> listOf("actionCast", "actionSubtitles", "actionMore")
            "VideoPlayer/tools" -> buildList {
                addAll(listOf("speed", "resize", "repeat", "lock"))
                if (!tablet) add("rotate")
                if (!modern) addAll(listOf("previous", "next"))
            }
            "Home/searchCard" -> listOf("menuButton", "assistantButton", "moreButton")
            "ImageViewer/toolbar" -> listOf("library_more")
            "About/toolbar", "Analysis/toolbar", "Backup/toolbar", "BookmarkDirectoryList/toolbar",
            "StandardDirectoryList/toolbar", "StorageList/toolbar", "AddLanSmbServer/toolbar",
            "EditSmbServer/toolbar", "EditWebDavServer/toolbar", "EditFtpServer/toolbar", "EditSftpServer/toolbar",
            "FtpServer/toolbar", "Legal/toolbar", "Trash/toolbar", "TrashSelection/toolbar", "Vault/toolbar",
            "VaultSelection/toolbar" -> emptyList()
            else -> error("Missing direct actions for $name")
        }
    }

    private fun measure(name: String, bar: ViewGroup, scrollable: Boolean = false) {
        val source = if (bar.sourceLayoutResId > 0) bar.resources.getResourceEntryName(bar.sourceLayoutResId) else bar.javaClass.simpleName
        seen += "$source/${bar.label}"
        val d = bar.resources.displayMetrics.density
        val origin = IntArray(2).also(bar::getLocationInWindow)
        val log = mutableListOf<String>()
        val issues = mutableListOf<String>()
        // Titles may end in an ellipsis. Check each action label separately below.
        issues += layoutProblems(bar).filterNot {
            "shortened with an ellipsis" in it || "wider than its room" in it || scrollable && SCROLLED_LINE in it
        }
        val centresPx = mutableListOf<Float>()
        // Some tools wrap an ImageButton and a separate label in a single clickable column.
        val actions = if (scrollable || name == "VideoPlayer/tools") bar.children.filter { it.isShown }.toList()
            else bar.descendants.filter { it.isShown && it.isBarAction() }.toList()
        val direct = actions.map { it.label }.toMutableList()
        if (name == "VideoPlayer/tools") {
            actions.filterIsInstance<ViewGroup>().forEach { column ->
                direct += column.descendants.filter { it.isShown }.map { it.label }
            }
        }
        for (expected in directActions(name)) {
            if (!direct.remove(expected)) issues += "$expected missing from bar"
        }
        if (name == "PdfViewer/toolbar") {
            check(actions.any { it is ImageButton && it.parent == bar })
        }
        for (view in actions) {
            val pos = IntArray(2).also(view::getLocationInWindow)
            val bounds = Rect()
            val parts = if (view is ViewGroup) view.descendants.filter { it.isShown && (it is ImageView || it is TextView) }
                else sequenceOf(view)
            for (part in parts) {
                val partPos = IntArray(2).also(part::getLocationInWindow)
                val painted = ink(part)
                if (painted.isEmpty) issues += "${part.label} empty ink"
                if (!Rect(0, 0, part.width, part.height).contains(painted)) issues += "${part.label} cut $painted"
                painted.offset(partPos[0] - pos[0], partPos[1] - pos[1])
                bounds.union(painted)
                if (part is TextView && part.text.isNotEmpty()) part.layout?.let { layout ->
                    val room = part.width - part.compoundPaddingLeft - part.compoundPaddingRight
                    if ((0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 || layout.getLineMax(it) > room + 1 }) {
                        issues += "${part.label} shortened"
                    }
                }
            }
            // A strip can be scrolled to both ends. Check each whole cell in its own coordinates.
            val visible = Rect(0, 0, view.width, view.height)
            if ((!scrollable && !view.getLocalVisibleRect(visible)) || !visible.contains(bounds)) issues += "${view.label} cut $visible $bounds"
            if (minOf(visible.width(), visible.height()) < (48 * d).toInt()) issues += "${view.label} small"
            bounds.offset(pos[0] - origin[0], pos[1] - origin[1])
            val y = bounds.exactCenterY() / d
            // Stacked labels share a baseline. The three dots of More have less ink than a full page.
            centresPx += if (name == "PdfViewer/tools") (pos[1] + view.baseline).toFloat() else bounds.exactCenterY()
            val x = (bounds.exactCenterX() + if (bar.id == R.id.searchCard) bar.left else 0) / d
            log += "${view.label}@$x,$y ${view.width / d}x${view.height / d}"
            if (view is ImageButton && bar is Toolbar && view.parent == bar ||
                bar is ToolBarView && view === bar.getChildAt(0) || view.id == R.id.studioClose || view.id == R.id.menuButton) {
                if (!start.isFinite() && name == "FileList/toolbar") start = x
                if (abs(x - start) > 1f) issues += "start $x"
            }
            if (view.isOverflow()) {
                // Home can add a word before the dots. The dots keep their position at the end.
                val edge = if (view.id == R.id.moreButton && view is TextView) {
                    val dots = view.compoundDrawablesRelative[2]
                    ((bar.parent as View).width - bar.left - (pos[0] - origin[0]) - view.width + view.paddingEnd + dots.bounds.width() / 2f) / d
                } else (if (bar.id == R.id.searchCard) (bar.parent as View).width else bar.width) / d - x
                if (!end.isFinite() && name == "FileList/toolbar") end = edge
                if (abs(edge - end) > 1f) issues += "end $edge"
            }
        }
        if (centresPx.isEmpty()) issues += "empty"
        else {
            val delta = (centresPx.max() - centresPx.min()) / d
            if (delta > 1) issues += "delta $delta"
        }
        val line = "$configuration $name ${bar.width / d}x${bar.height / d} ${log.joinToString()} | ${issues.joinToString()}"
        // The complete measurement log is available in the Gradle XML even on a passing run.
        println("$line src=$source")
        if (issues.isNotEmpty()) problems += line
    }

    // Only the foreground of the control, without its ripple, circle or pill.
    private fun ink(view: View): Rect {
        // Leave space around the view so an icon extending outside its own target is detectable.
        val pad = (8 * view.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(view.width + 2 * pad, view.height + 2 * pad, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(pad - view.scrollX.toFloat(), pad - view.scrollY.toFloat())
        View::class.java.getDeclaredMethod("onDraw", Canvas::class.java).apply { isAccessible = true }.invoke(view, canvas)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val rect = Rect()
        pixels.forEachIndexed { index, pixel ->
            if (pixel ushr 24 >= 32) {
                val x = index % bitmap.width
                val y = index / bitmap.width
                rect.union(x, y, x + 1, y + 1)
            }
        }
        bitmap.recycle()
        rect.offset(-pad, -pad)
        return rect
    }
}
