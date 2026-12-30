/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.Manifest
import android.app.AppOpsManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.initializeCoil
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetFileJobService
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.screenshotFolder
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Success
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

private const val PHONE = "de-w412dp-h915dp-420dpi"
private const val PHONE_NIGHT = "de-w412dp-h915dp-night-420dpi"

/**
 * The file list of the new design on the screens it has to fit: nothing cut, nothing on top of each other. With ORDO_SHOTS set to
 * a folder every screen is also written there as a picture; photos in its subfolder "photos" fill the folders.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class FileListLookTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var controller: ActivityController<FileListActivity>
    private val activity: FileListActivity get() = controller.get()
    private val fragment: FileListFragment
        get() = activity.supportFragmentManager.findFragmentById(android.R.id.content) as FileListFragment
    private val viewModel: FileListViewModel get() = ViewModelProvider(fragment)[FileListViewModel::class.java]
    private val list: RecyclerView get() = activity.findViewById(R.id.recyclerView)
    private val adapter: FileListAdapter get() = list.adapter as FileListAdapter

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        val application = RuntimeEnvironment.getApplication()
        NightModeHelper.initialize(application)
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", application.applicationInfo.uid, application.packageName, AppOpsManager.MODE_ALLOWED
        )
        ShadowEnvironment.addExternalDir("emulated")
        shadowOf(application).grantPermissions(
            Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.POST_NOTIFICATIONS
        )
        Settings.FILE_LIST_SORT_OPTIONS.putValue(
            FileSortOptions(FileSortOptions.By.NAME, FileSortOptions.Order.ASCENDING, true)
        )
        Settings.FILE_LIST_VIEW_TYPE.putValue(FileViewType.LIST)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
        Settings.FILE_LIST_ANIMATION.putValue(false)
        // The files of the test are no Linux paths, so their pictures count as those of a server.
        Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.putValue(true)
        initializeCoil()
        mockkObject(FolderContents.Companion)
        every { FolderContents.localFile(any()) } answers { File(firstArg<Path>().toUri().path) }
        mockkObject(FolderColors)
        every { FolderColors.get(any()) } answers {
            when (firstArg<Path?>()?.name) { "Rechnungen" -> "green"; "Steuer 2026" -> "orange"; else -> null }
        }
        root = temp.newFolder("root")
    }

    @After
    fun tearDown() {
        try {
            if (::controller.isInitialized) {
                // The paste state is shared by all lists of the process.
                viewModel.clearPasteState()
                controller.pause().stop().destroy()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            }
        } finally {
            unmockkObject(FolderContents.Companion)
            unmockkObject(FolderColors)
            Coil.reset()
            Settings.DESIGN.putValue("classic")
            Settings.FILE_LIST_VIEW_TYPE.putValue(FileViewType.LIST)
            RuntimeEnvironment.setFontScale(1f)
            resetFileJobService()
            resetSnackbarManager()
        }
    }

    private fun nio(file: File): Path = Paths.get(URI.create("$SCHEME://${file.toURI().rawPath.trimEnd('/')}"))

    private val photos: List<File> =
        screenshotFolder?.let { File(it, "photos") }?.listFiles { file -> file.extension == "jpg" }?.sorted().orEmpty()

    private var clock = System.currentTimeMillis() - 40 * 60_000L

    private fun File.dated(): File = apply {
        setLastModified(clock)
        clock -= 27 * 3_600_000L
    }

    private fun file(name: String, bytes: Long, dir: File = root): File =
        File(dir, name).apply { java.io.RandomAccessFile(this, "rw").use { it.setLength(bytes) } }.dated()

    private fun photo(name: String, index: Int, dir: File = root) {
        if (photos.isEmpty()) return file(name, 2_400_000, dir).let {}
        photos[index % photos.size].copyTo(File(dir, name)).dated()
    }

    private fun folder(name: String, photoCount: Int = 0, first: Int = 0, files: Int = 0, dir: File = root): File {
        val folder = File(dir, name).apply { mkdirs() }
        repeat(photoCount) { photo("IMG_${2000 + it}.jpg", first + it, folder) }
        repeat(files) { file("Datei $it.txt", 100, folder) }
        return folder.dated()
    }

    /** What a phone holds after some years. */
    private fun fillPhone() {
        folder("DCIM", photoCount = 5, first = 6)
        folder("Documents", files = 14)
        folder("Download", files = 38)
        folder("Movies", files = 3)
        folder("Music", files = 126)
        folder("Pictures", photoCount = 3)
        folder("Rechnungen", files = 9)
        folder("Urlaub Norwegen", photoCount = 4, first = 9)
        folder("WhatsApp", files = 6)
        file("Mietvertrag Schwabstraße 12.pdf", 1_840_000)
        file("Haushaltsplan 2026.xlsx", 48_200)
        file("Bewerbung.docx", 96_000)
        file("Fotos Hochzeit.zip", 318_000_000)
        photo("IMG_20261224_183012.jpg", 13)
        file("Einkaufszettel.txt", 640)
        file("Vortrag.pptx", 7_300_000)
        file("Sprachnotiz 0412.m4a", 2_100_000)
        file("ordo-backup", 12_000)
    }

    private fun launch(viewType: FileViewType = FileViewType.LIST, design: String = "golden", folder: File = root) {
        Settings.DESIGN.putValue(design)
        Settings.FILE_LIST_VIEW_TYPE.putValue(viewType)
        controller = Robolectric.buildActivity(FileListActivity::class.java, FileListActivity.createViewIntent(nio(folder))).setup()
        showSystemBars(activity)
        idleMainUntil { viewModel.fileListStateful !is Loading }
        val names = listOf("Interner Speicher", "Privat", "Reisen").map { name -> { _: android.content.Context -> name } }
        activity.findViewById<BreadcrumbLayout>(R.id.breadcrumbLayout)
            .setData(BreadcrumbData(names.map { nio(folder) }, names, 2))
        if (design == "golden") activity.title = "Reisen"
        settle()
    }

    private fun settle() {
        // The folders are read and Coil decodes on their own threads and post back.
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
            Thread.sleep(if (photos.isEmpty()) 10 else 250)
        }
        settleLayout(activity)
    }

    private fun assertSound() {
        // The bar of a selection lies over the one with the title.
        val bar = if (activity.findViewById<View>(R.id.overlayToolbar).isShown) R.id.overlayToolbar else R.id.appBarLayout
        for (id in listOf(bar, R.id.recyclerView, R.id.selectionBar, R.id.goldenEmpty)) {
            val view = activity.findViewById<ViewGroup>(id)
            // A name may end in "…"; the menu button is as high on a tablet as its bar and 6 px more, as in the classic design;
            // a single line from right to left lies a million pixels to the left of its view for the test only.
            if (view.isShown) assertEquals(
                "", layoutProblems(view).filterNot { "shortened" in it || "CrossfadeSubtitleToolbar" in it || "OverlayToolbar" in it ||
                    // The space at the end of a wrapped first line.
                    "descriptionText" in it && "wider than its room" in it }
                    .joinToString("\n")
            )
        }
    }

    private fun shoot(name: String) {
        assertSound()
        saveScreenshot(activity, name)
    }

    private fun row(name: String): View = list.findViewHolderForAdapterPosition(
        (0 until adapter.itemCount).first { adapter.getItem(it).name == name }
    )!!.itemView

    @Test
    fun list() {
        fillPhone()
        launch()
        shoot("list-light")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun listAtNight() {
        fillPhone()
        launch()
        shoot("list-dark")
        list.scrollBy(0, 1400)
        settle()
        shoot("list-dark-scrolled")
    }

    @Test
    fun grid() {
        fillPhone()
        launch(FileViewType.GRID)
        shoot("grid-light")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun gridAtNight() {
        fillPhone()
        launch(FileViewType.GRID)
        shoot("grid-dark")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun selection() {
        fillPhone()
        launch()
        row("Download").performLongClick()
        settle()
        row("Pictures").performClick()
        settle()
        shoot("selection-dark")
    }

    @Test
    fun selectionInTheGrid() {
        fillPhone()
        launch(FileViewType.GRID)
        row("DCIM").performLongClick()
        settle()
        row("Pictures").performClick()
        settle()
        shoot("selection-grid-light")
    }

    @Test
    fun emptyFolder() {
        launch()
        shoot("empty-light")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun theClassicListAtNight() {
        fillPhone()
        launch(design = "classic")
        saveScreenshot(activity, "classic-list-dark")
        // The icon starts 16 dp from the edge, the name where the title above it does.
        val density = activity.resources.displayMetrics.density
        fun left(id: Int) = IntArray(2).also(row("Download").findViewById<View>(id)::getLocationInWindow)[0] / density
        assertEquals(16f, left(R.id.iconImage), 1f)
        assertEquals(72f, left(R.id.nameText), 1f)
        row("Download").performLongClick()
        settle()
        row("Pictures").performClick()
        settle()
        saveScreenshot(activity, "classic-selection-dark")
    }

    @Test
    fun theClassicDesignHasNoneOfIt() {
        fillPhone()
        for (viewType in listOf(FileViewType.LIST, FileViewType.GRID)) {
            launch(viewType, design = "classic")
            for (index in 0 until list.childCount) {
                val holder = list.getChildViewHolder(list.getChildAt(index)) as FileListAdapter.ViewHolder
                assertFalse(holder.iconImage.drawable is me.zhanghai.android.files.design.FolderDrawable)
                assertFalse(holder.iconImage.drawable is me.zhanghai.android.files.design.FilePageDrawable)
            }
            saveScreenshot(activity, "classic-${if (viewType.isGrid) "grid" else "list"}")
            controller.pause().stop().destroy()
        }
        launch(design = "classic")
    }

    @Test
    fun filesWaitingToBePasted() {
        fillPhone()
        launch(FileViewType.GRID)
        fragment.copyFile(adapter.list.first { it.name == "Bewerbung.docx" })
        settle()
        shoot("paste-light")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun moreOfASelection() {
        fillPhone()
        launch()
        row("Download").performLongClick()
        settle()
        activity.findViewById<View>(R.id.selectionMoreButton).performClick()
        settle()
        val popup = shadowOf(RuntimeEnvironment.getApplication()).latestPopupWindow
        assertTrue(popup.isShowing)
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun aFolderThatCannotBeShown() {
        launch(folder = File(root, "weg"))
        shoot("error-dark")
        assertEquals(activity.getString(R.string.retry), activity.findViewById<TextView>(R.id.goldenEmptyButton).text.toString())
    }

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-night-xhdpi")
    fun narrowPhone() {
        fillPhone()
        launch(FileViewType.GRID)
        shoot("grid-360-dark")
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun smallestPhone() {
        fillPhone()
        launch()
        row("Download").performLongClick()
        settle()
        shoot("selection-320-light")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-hdpi")
    fun tabletOnItsSide() {
        fillPhone()
        launch(FileViewType.GRID)
        shoot("tablet-grid-dark")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-hdpi")
    fun tabletList() {
        fillPhone()
        launch()
        shoot("tablet-list-light")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w800dp-h1280dp-port-hdpi")
    fun tabletUpright() {
        fillPhone()
        launch()
        shoot("tablet-list-up")
    }

    @Test
    fun largestFont() {
        fillPhone()
        RuntimeEnvironment.setFontScale(2f)
        launch()
        shoot("list-font200-light")
    }

    @Test
    fun largestFontInTheGrid() {
        fillPhone()
        RuntimeEnvironment.setFontScale(2f)
        launch(FileViewType.GRID)
        row("DCIM").performLongClick()
        settle()
        shoot("grid-font200-light")
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w412dp-h915dp-night-420dpi")
    fun rightToLeft() {
        fillPhone()
        launch()
        shoot("list-rtl-dark")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun largeRowsAndHiddenFiles() {
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
        folder(".thumbnails", photoCount = 1)
        folder("Bilder vom Kind", photoCount = 3, first = 8)
        photo("IMG_1.jpg", 4)
        file("Steuer.pdf", 90_000)
        photo("IMG_2.jpg", 5)
        launch(FileViewType.LIST_LARGE)
        fragment.cutFile(adapter.list.first { it.name == "IMG_1.jpg" })
        settle()
        shoot("list-large-cut-dark")
    }

    @Test
    fun largeTiles() {
        fillPhone()
        launch(FileViewType.GRID_LARGE)
        shoot("grid-large-light")
    }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun theSheetsOfTheList() {
        fillPhone()
        launch()
        row("Pictures").findViewById<View>(R.id.menuButton).performClick()
        settle()
        val file = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        saveScreenshot(activity, "sheet-folder-dark", file.window)
        file.dismiss()
        activity.findViewById<View>(R.id.sortChip).performClick()
        settle()
        saveScreenshot(activity, "sheet-sort-dark", org.robolectric.shadows.ShadowDialog.getLatestDialog().window)
    }

    /** The chips scroll away with the list, and a long folder is what one sorts. */
    @Test
    fun theThreeDotsSortInTheMiddleOfALongFolder() {
        repeat(60) { folder("Ordner %02d".format(it)) }
        launch()
        list.scrollBy(0, 3000)
        settle()
        assertFalse(activity.findViewById<View>(R.id.sortChip).isShown)
        val menu = activity.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar).menu
        assertTrue(menu.findItem(R.id.action_view_sort_sheet).isVisible)
        menu.performIdentifierAction(R.id.action_view_sort_sheet, 0)
        settle()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(sheet.isShowing)
        assertTrue(sheet.findViewById<View>(R.id.action_view_list).isShown)
    }

    /** The way back ends where it began. */
    @Test
    fun goingBackRestoresThePlaceInTheList() {
        repeat(60) { folder("Ordner %02d".format(it)) }
        launch()
        list.scrollBy(0, 3000)
        settle()
        val name = "Ordner 25"
        val top = row(name).top
        row(name).performClick()
        idleMainUntil { viewModel.currentPath.name == name && viewModel.fileListStateful is Success }
        settle()
        activity.onBackPressedDispatcher.onBackPressed()
        idleMainUntil { viewModel.currentPath.name == "root" && viewModel.fileListStateful is Success }
        settle()
        assertEquals(top, row(name).top)
    }

    /** A row must be ready long before the next frame: what is inside of a folder is found out elsewhere. */
    @Test
    fun bindingARowIsQuickAndReadsNoFolder() {
        repeat(200) { folder("Ordner %03d".format(it), files = 2) }
        val readers = java.util.Collections.synchronizedSet(mutableSetOf<Thread>())
        launch()
        every { FolderContents.localFile(any()) } answers {
            val folder = File(firstArg<Path>().toUri().path)
            object : File(folder.path) {
                override fun list(): Array<String>? = super.list().also { readers += Thread.currentThread() }
            }
        }
        val holder = adapter.createViewHolder(list, adapter.getItemViewType(0))
        repeat(50) { adapter.bindViewHolder(holder, it) }
        val best = (1..3).minOf {
            val start = System.nanoTime()
            for (position in 50 until 200) adapter.bindViewHolder(holder, position)
            (System.nanoTime() - start) / 150 / 1e6
        }
        println("binding a folder's row (best of three): %.3f ms".format(best))
        assertTrue("$best ms", best < 4)
        settle()
        assertFalse(Looper.getMainLooper().thread in readers)
    }

    private companion object {
        const val SCHEME = "nio-test"
    }
}
