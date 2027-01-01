/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.Intent
import android.media.MediaFormat
import me.zhanghai.android.files.util.extraPathUri
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.robolectric.shadows.ShadowDialog
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.MutableLiveData
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.WriteVersion
import me.zhanghai.android.files.filejob.writeStamp
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.resetFileJobService
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.runStartedFileJobs
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathList
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerLaunches
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import me.zhanghai.android.files.viewer.text.home.TextKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowMediaExtractor
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.util.DataSource

/**
 * The file list on real folders: FileListActivity hosts the fragment, the folders live in a temporary directory and
 * are read through [NioTestFileSystem] (the Linux provider needs Android's native syscalls, which the JVM lacks).
 */
@RunWith(RobolectricTestRunner::class)
class FileListFragmentTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var rootDir: File
    private lateinit var controller: ActivityController<FileListActivity>

    private val activity: FileListActivity
        get() = controller.get()

    private val fragment: FileListFragment
        get() = activity.supportFragmentManager.findFragmentById(android.R.id.content) as FileListFragment

    private val viewModel: FileListViewModel
        get() = ViewModelProvider(fragment)[FileListViewModel::class.java]

    private val list: RecyclerView
        get() = fragment.requireView().findViewById(R.id.recyclerView)

    private val adapter: FileListAdapter
        get() = list.adapter as FileListAdapter

    private val toolbar: Toolbar
        get() = fragment.requireView().findViewById(R.id.toolbar)

    private val overlayToolbar: Toolbar
        get() = fragment.requireView().findViewById(R.id.overlayToolbar)

    private val bottomToolbar: Toolbar
        get() = fragment.requireView().findViewById(R.id.bottomToolbar)

    private val selectionBar: View
        get() = fragment.requireView().findViewById(R.id.selectionBar)

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        // As the app does at start: without it NightModeHelper keeps every activity of every test (3 MB each).
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        // No rationale dialog for storage or notifications in front of the list.
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", application.applicationInfo.uid, application.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        shadowOf(application).grantPermissions(
            Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.POST_NOTIFICATIONS
        )
        Settings.FILE_LIST_SORT_OPTIONS.putValue(
            FileSortOptions(FileSortOptions.By.NAME, FileSortOptions.Order.ASCENDING, true)
        )
        Settings.FILE_LIST_VIEW_TYPE.putValue(FileViewType.LIST)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
        Settings.FILE_LIST_SEARCH_REGEX.putValue(false)
        Settings.FILE_LIST_SEARCH_CONTENT.putValue(false)
        rootDir = temp.newFolder("root")
    }

    @After
    fun tearDown() {
        try {
            if (::controller.isInitialized) {
                // The paste state is shared by all lists of the process.
                runCatching { viewModel.clearPasteState() }
                controller.pause().stop().destroy()
                // The fades wait for their end in GlobalScope; unfinished they would hold the activity after the test.
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            }
        } finally {
            try {
                resetFileJobService()
            } finally {
                resetSnackbarManager()
                unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
            }
        }
    }

    /** Runs the jobs the list handed to FileJobService (Robolectric does not start services), so none is left over. */
    private fun runStartedJobs() = runStartedFileJobs()

    private fun nio(file: File): Path = Paths.get(URI.create("$SCHEME://${file.absolutePath}"))

    private fun file(name: String, bytes: Int = 1, dir: File = rootDir): File =
        File(dir, name).apply { writeBytes(ByteArray(bytes) { 'x'.code.toByte() }) }

    private fun folder(name: String, dir: File = rootDir): File = File(dir, name).apply { mkdirs() }

    private fun launch(intent: Intent = FileListActivity.createViewIntent(nio(rootDir)), expectSuccess: Boolean = true) {
        controller = Robolectric.buildActivity(FileListActivity::class.java, intent).setup()
        if (expectSuccess) {
            awaitList(nio(rootDir).takeIf { intent.extraPath == it })
        }
    }

    /** Waits until the list of [path] (or of whatever folder is current) is loaded and lays the rows out. */
    private fun awaitList(path: Path? = null) {
        idleMainUntil {
            (path == null || viewModel.currentPath == path) && viewModel.fileListStateful is Success
        }
        layOut()
    }

    private fun layOut() {
        shadowOf(Looper.getMainLooper()).idle()
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        list.layout(0, 0, 1080, 4000)
    }

    /** Runs the fades and slides to their end. */
    private fun settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        layOut()
    }

    private fun names(): List<String> = (0 until adapter.itemCount).map { adapter.getItem(it).name }

    private fun position(name: String): Int = names().indexOf(name).also { assertTrue("$name in ${names()}", it >= 0) }

    private fun row(name: String): View = list.findViewHolderForAdapterPosition(position(name))!!.itemView

    private fun item(name: String): FileItem = adapter.getItem(position(name))

    private fun selectedNames(): Set<String> = viewModel.selectedFiles.map { it.name }.toSet()

    private fun subtitle(): String = toolbar.subtitle.toString()

    private fun clickSelectionBar(buttonId: Int) {
        assertTrue(selectionBar.isVisible)
        assertTrue(selectionBar.findViewById<View>(buttonId).performClick())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun overlayAction(itemId: Int) {
        assertTrue(overlayToolbar.menu.performIdentifierAction(itemId, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun bottomAction(itemId: Int) {
        assertTrue(bottomToolbar.menu.performIdentifierAction(itemId, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun option(itemId: Int) {
        assertTrue(fragment.onOptionsItemSelected(RoboMenuItem(itemId)))
        shadowOf(Looper.getMainLooper()).idle()
        layOut()
    }

    private fun back() {
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun childDialogs() = fragment.childFragmentManager.fragments.filterIsInstance<androidx.fragment.app.DialogFragment>()

    private fun startedActivity(): Intent {
        var intent: Intent? = null
        idleMainUntil { intent = intent ?: shadowOf(activity).nextStartedActivity; intent != null }
        return intent!!
    }

    @Suppress("DEPRECATION")
    private fun Intent.target(): Intent = getParcelableExtra(Intent.EXTRA_INTENT)!!

    private fun string(id: Int, vararg args: Any): String = activity.getString(id, *args)

    private fun quantity(id: Int, count: Int): String = activity.resources.getQuantityString(id, count, count)

    // Listing

    private fun inTheNewDesign(test: () -> Unit) {
        Settings.DESIGN.putValue("golden")
        try {
            test()
        } finally {
            Settings.DESIGN.putValue("classic")
        }
    }

    @Test
    fun startingANewSelectionDuringPartialResultsDoesNotBringBackOldChecks() {
        file("important.pdf")
        file("junk.txt")
        launch()
        val old = item("important.pdf")
        val current = item("junk.txt")
        val rows = viewModel.fileListLiveData as MutableLiveData<Stateful<List<FileItem>>>
        for (selectAll in listOf(false, true)) {
            fragment.clearSelectedFiles()
            fragment.selectFile(old, true)
            rows.value = Loading(listOf(current))
            assertFalse(selectionBar.isVisible)
            assertEquals(setOf(old.name), selectedNames())
            if (selectAll) adapter.selectAllFiles() else fragment.selectFile(current, true)
            rows.value = Success(listOf(old, current))
            assertEquals(setOf(current.name), selectedNames())
            assertEquals(string(R.string.file_list_select_title_format, 1), overlayToolbar.title.toString())
        }
    }

    @Test
    fun aPartialSearchDoesNotForgetTheSelectionOrOfferInvisibleFiles() {
        Settings.FILE_LIST_SEARCH_REGEX.putValue(true)
        file("match.txt")
        file("other.txt")
        launch()
        option(R.id.action_select_all)
        viewModel.search("^match")
        // The first loading event has no results. A matching path may still arrive.
        assertFalse(selectionBar.isVisible)
        assertEquals(setOf("match.txt", "other.txt"), selectedNames())
        awaitList()
        assertEquals(setOf("match.txt"), selectedNames())
        assertTrue(selectionBar.isVisible)
        assertEquals(string(R.string.file_list_select_title_format, 1), overlayToolbar.title.toString())
    }

    @Test
    fun selectionSurvivesRefreshButDropsHiddenAndVanishedFilesImmediately() {
        file(".secret")
        val kept = file("plain.txt")
        launch()
        option(R.id.action_show_hidden_files)
        option(R.id.action_select_all)
        viewModel.reload()
        awaitList()
        assertEquals(setOf(".secret", "plain.txt"), selectedNames())
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
        assertEquals(setOf("plain.txt"), selectedNames())
        assertEquals(string(R.string.file_list_select_title_format, 1), overlayToolbar.title.toString())
        assertTrue(kept.delete())
        viewModel.reload()
        awaitList()
        assertTrue(selectedNames().isEmpty())
        assertFalse(selectionBar.isVisible)
        assertEquals(quantity(R.plurals.file_list_folder_hidden_count_format, 1), subtitle())
    }

    @Test
    fun longPressStillOpensAnotherFolderAndSelectAllOnlyGetsItsContents() {
        file("important.pdf")
        val child = folder("child")
        file("junk.txt", dir = child)
        launch()
        row("important.pdf").performLongClick()
        layOut()
        row("child").performLongClick()
        awaitList(nio(child))
        assertTrue(selectedNames().isEmpty())
        assertFalse(selectionBar.isVisible)
        option(R.id.action_select_all)
        assertEquals(setOf("junk.txt"), selectedNames())
    }

    @Test
    fun listsTheFolderWithFoldersFirstAndCountsThemInTheSubtitle() = inTheNewDesign {
        file("b.txt")
        file("a.txt")
        folder("Docs")
        launch()

        assertEquals(listOf("Docs", "a.txt", "b.txt"), names())
        assertEquals(
            quantity(R.plurals.file_list_subtitle_directory_count_format, 1) +
                string(R.string.file_list_subtitle_separator) +
                quantity(R.plurals.file_list_subtitle_file_count_format, 2),
            subtitle()
        )
        // The new design names the folder, see theClassicDesignKeepsItsTitleSortMenuAndEmptyView.
        assertEquals(rootDir.name, activity.title.toString())
        assertEquals("a.txt", row("a.txt").findViewById<TextView>(R.id.nameText).text.toString())
        assertFalse(fragment.requireView().findViewById<View>(R.id.emptyView).isVisible)
        assertFalse(selectionBar.isVisible)
    }

    /** The bar's two lines grow with the system's font size; the bar has to grow with them, and the selection's bar too. */
    private fun assertTitleAndCountFit(fontScale: Float) {
        file("a.txt")
        RuntimeEnvironment.setFontScale(fontScale)
        launch()
        val count = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }.single { it is TextView && it.text == toolbar.subtitle }
        fun layOutScreen() = fragment.requireView().run {
            measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 1080, 2400)
        }
        layOutScreen()
        count as TextView
        // Too little room squeezes the view, it does not stick out: what matters is whether its line fits into it.
        assertTrue("font $fontScale: ${count.height} px for a line of ${count.layout.height}", count.height >= count.layout.height)
        assertTrue("font $fontScale", count.bottom <= toolbar.height)
        assertEquals("the count grows too", 12 * fontScale * activity.resources.displayMetrics.density, count.textSize, 0.6f)

        assertTrue(row("a.txt").performLongClick())
        settle()
        layOutScreen()
        assertTrue(overlayToolbar.isVisible)
        assertEquals("font $fontScale", toolbar.height, overlayToolbar.height)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // measures text with the real fonts
    fun titleAndCountFitWithTheNormalFont() = inTheNewDesign { assertTitleAndCountFit(1f) }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // measures text with the real fonts
    fun titleAndCountFitWithASlightlyLargerFont() = inTheNewDesign { assertTitleAndCountFit(1.08f) }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // measures text with the real fonts
    fun titleAndCountFitWithTheLargestFont() = inTheNewDesign { assertTitleAndCountFit(2f) }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // measures text with the real fonts
    fun titleAndCountFitWithTheLargestFontInTheClassicDesign() = assertTitleAndCountFit(2f)

    @Test
    fun anEmptyFolderShowsTheEmptyView() = inTheNewDesign {
        launch()

        assertEquals(0, adapter.itemCount)
        assertTrue(fragment.requireView().findViewById<View>(R.id.goldenEmpty).isVisible)
        assertTrue(fragment.requireView().findViewById<View>(R.id.goldenEmptyButton).isVisible)
        // A tap reaches the button and not the empty list, which fills the same place.
        val empty = fragment.requireView().findViewById<View>(R.id.goldenEmpty)
        val layers = empty.parent as ViewGroup
        assertTrue(
            layers.indexOfChild(empty) >
                layers.indexOfChild(fragment.requireView().findViewById(R.id.swipeRefreshLayout))
        )
        assertFalse(fragment.requireView().findViewById<View>(R.id.emptyView).isVisible)
        assertFalse(fragment.requireView().findViewById<View>(R.id.errorText).isVisible)
        assertEquals(string(R.string.empty), subtitle())
    }

    /** The look before 1.3.0, which stays the default until the new design is good enough for everybody. */
    @Test
    fun theClassicDesignKeepsItsTitleSortMenuAndEmptyView() {
        Settings.DESIGN.putValue("classic")
        try {
            launch()

            assertEquals(string(R.string.file_list_title), activity.title.toString())
            val view = fragment.requireView()
            assertTrue(view.findViewById<View>(R.id.emptyView).isVisible)
            assertFalse(view.findViewById<View>(R.id.goldenEmpty).isVisible)
            assertFalse(view.findViewById<View>(R.id.goldenHeader).isVisible)
            assertEquals(0, view.findViewById<View>(R.id.recyclerView).paddingTop)
        } finally {
            Settings.DESIGN.putValue("classic")
        }
    }

    @Test
    fun aMissingFolderShowsTheErrorInsteadOfAList() {
        val missing = File(rootDir, "gone")
        launch(FileListActivity.createViewIntent(nio(missing)), expectSuccess = false)
        idleMainUntil { viewModel.fileListStateful is Failure }
        shadowOf(Looper.getMainLooper()).idle()

        val errorText = fragment.requireView().findViewById<TextView>(R.id.errorText)
        assertTrue(errorText.isVisible)
        // In words, not as the name of an exception.
        assertEquals(string(R.string.file_job_reason_gone), errorText.text.toString())
        assertEquals(string(R.string.error), subtitle())
        assertFalse(fragment.requireView().findViewById<View>(R.id.emptyView).isVisible)
        assertEquals(nio(missing), viewModel.currentPath)
    }

    @Test
    fun aFolderRemovedWhileOpenGoesUpInsteadOfShowingTheError() {
        val gone = folder("gone")
        val selected = file("selected", dir = gone)
        launch(FileListActivity.createViewIntent(nio(gone)))
        assertEquals(nio(gone), viewModel.currentPath)

        option(R.id.action_select_all)
        assertEquals(setOf("selected"), selectedNames())
        assertTrue(selected.delete())
        assertTrue(gone.delete())
        viewModel.reload()
        idleMainUntil { viewModel.currentPath == nio(rootDir) && viewModel.fileListStateful is Success }

        assertFalse(fragment.requireView().findViewById<View>(R.id.errorText).isVisible)
        assertEquals(string(R.string.file_list_folder_gone), ShadowToast.getTextOfLatestToast())
        assertTrue(selectedNames().isEmpty())
        assertFalse(selectionBar.isVisible)
    }

    @Test
    fun anUnreadableFolderShowsAccessDenied() {
        val locked = folder("locked")
        file("inside.txt", dir = locked)
        assumeFalse("root reads every folder", System.getProperty("user.name") == "root")
        assertTrue(locked.setReadable(false, false) && locked.setExecutable(false, false))
        try {
            launch(FileListActivity.createViewIntent(nio(locked)), expectSuccess = false)
            idleMainUntil { viewModel.fileListStateful is Failure }
            shadowOf(Looper.getMainLooper()).idle()

            val errorText = fragment.requireView().findViewById<TextView>(R.id.errorText)
            assertTrue(errorText.isVisible)
            assertEquals(string(R.string.file_job_reason_access), errorText.text.toString())
        } finally {
            locked.setReadable(true, false)
            locked.setExecutable(true, false)
        }
    }

    @Test
    fun hiddenFilesShowOnlyWhenAskedFor() {
        file(".secret")
        file("plain.txt")
        launch()
        assertEquals(listOf("plain.txt"), names())

        option(R.id.action_show_hidden_files)

        assertTrue(Settings.FILE_LIST_SHOW_HIDDEN_FILES.value!!)
        // Sorting by name skips the leading dot: "secret" comes after "plain".
        assertEquals(listOf("plain.txt", ".secret"), names())
        activity.invalidateOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(toolbar.menu.findItem(R.id.action_show_hidden_files).isChecked)
    }

    @Test
    fun aFolderWithHiddenFilesOnlyLooksEmptyUntilTheyAreShown() {
        file(".nomedia")
        launch()
        fun looksEmpty() = listOf(R.id.emptyView, R.id.goldenEmpty)
            .any { fragment.requireView().findViewById<View>(it).isVisible }
        val oneFile = quantity(R.plurals.file_list_subtitle_file_count_format, 1)
        assertEquals(emptyList<String>(), names())
        assertTrue(looksEmpty())
        assertFalse(subtitle(), subtitle() == oneFile)
        assertEquals(quantity(R.plurals.file_list_folder_hidden_count_format, 1), subtitle())
        val title = if (Settings.isNewDesign) R.id.goldenEmptyTitle else R.id.emptyView
        assertEquals(string(R.string.file_list_empty_hidden_only),
            fragment.requireView().findViewById<TextView>(title).text.toString())

        option(R.id.action_show_hidden_files)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))

        assertEquals(oneFile, subtitle())
        assertFalse(looksEmpty())
    }

    @Test
    fun showInFolderOpensTheParentWithoutSelectingTheFile() {
        file("a.txt")
        file("b.txt")
        launch(FileListActivity.createShowInFolderIntent(nio(File(rootDir, "b.txt"))))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(nio(rootDir), viewModel.currentPath)
        assertEquals(emptySet<String>(), selectedNames())
        assertFalse(selectionBar.isVisible)
    }

    @Test
    fun showInFolderFindsTheRightFileInAnySortOrder() {
        for (name in listOf("a.txt", "b.txt", "c.txt", "d.txt")) file(name)
        Settings.FILE_LIST_SORT_OPTIONS.putValue(
            FileSortOptions(FileSortOptions.By.NAME, FileSortOptions.Order.DESCENDING, true)
        )
        launch(FileListActivity.createShowInFolderIntent(nio(File(rootDir, "a.txt"))))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("d.txt", "c.txt", "b.txt", "a.txt"), names())
        assertEquals(emptySet<String>(), selectedNames())
    }

    @Test
    fun showInFolderSaysWhenTheFileIsHidden() {
        file(".secret.txt")
        launch(FileListActivity.createShowInFolderIntent(nio(File(rootDir, ".secret.txt"))))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(string(R.string.file_list_show_in_folder_hidden), ShadowToast.getTextOfLatestToast())
        assertEquals(emptySet<String>(), selectedNames())
    }

    @Test
    fun showInFolderSaysWhenTheFileIsGone() {
        file("left.txt")
        launch(FileListActivity.createShowInFolderIntent(nio(File(rootDir, "gone.txt"))))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(string(R.string.file_job_reason_gone), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun showInFolderDoesNotRunAgainAfterRotation() {
        file("b.txt")
        launch(FileListActivity.createShowInFolderIntent(nio(File(rootDir, "b.txt"))))
        shadowOf(Looper.getMainLooper()).idle()
        controller.saveInstanceState(Bundle())
        controller.recreate().also { controller = it }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(emptySet<String>(), selectedNames())
        assertFalse(selectionBar.isVisible)
    }

    @Test
    fun copyPathPutsTheFolderOnTheClipboard() {
        launch()

        option(R.id.action_copy_path)

        val clipboard = activity.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals(nio(rootDir).toUserFriendlyString(), clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun addBookmarkConfirmsWithAToast() {
        launch()

        option(R.id.action_add_bookmark)

        assertEquals(string(R.string.file_add_bookmark_success), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun navigateToAsksForAPath() {
        launch()

        option(R.id.action_navigate_to)

        assertEquals(listOf(NavigateToPathDialogFragment::class.java), childDialogs().map { it.javaClass })
    }

    @Test
    fun newTaskOpensTheFolderInAnotherWindow() {
        launch()

        option(R.id.action_new_task)

        val intent = startedActivity()
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        assertEquals(nio(rootDir), intent.extraPath)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0)
    }

    @Test
    fun refreshShowsAFileAddedMeanwhile() {
        launch()
        assertEquals(0, adapter.itemCount)
        file("late.txt")

        option(R.id.action_refresh)
        idleMainUntil { viewModel.fileListStateful.let { it is Success && it.value.isNotEmpty() } }
        layOut()

        assertEquals(listOf("late.txt"), names())
    }

    @Test
    fun copyToAsksForAFolderAndCopiesThere() {
        file("a.txt")
        val docs = folder("Docs")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        overlayAction(R.id.action_copy_to)

        assertTrue(selectedNames().isEmpty())
        val request = shadowOf(activity).nextStartedActivityForResult!!
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, request.intent.action)
        assertEquals(nio(rootDir), request.intent.extraPath)
        shadowOf(activity).receiveResult(
            request.intent, Activity.RESULT_OK, Intent().apply { extraPath = nio(docs) }
        )
        shadowOf(Looper.getMainLooper()).idle()

        val service = shadowOf(activity.application).nextStartedService
        assertEquals(FileJobService::class.java.name, service?.component?.className)
        runStartedJobs()
        assertEquals("x", File(docs, "a.txt").readText())
        assertTrue(File(rootDir, "a.txt").exists())
    }

    @Test
    fun aCancelledFolderPickCopiesNothing() {
        file("a.txt")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()
        overlayAction(R.id.action_move_to)

        val request = shadowOf(activity).nextStartedActivityForResult!!
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(null, shadowOf(activity.application).nextStartedService)
    }

    // Navigation

    @Test
    fun openingASubfolderAndGoingBackReturnsToTheStartFolderThenLeaves() {
        val docs = folder("Docs")
        file("inner.txt", dir = docs)
        file("a.txt")
        launch()

        assertTrue(row("Docs").performClick())
        awaitList(nio(docs))
        assertEquals(listOf("inner.txt"), names())

        back()
        awaitList(nio(rootDir))
        assertEquals(listOf("Docs", "a.txt"), names())
        assertFalse(activity.isFinishing)

        // The folder Ordo opened the list on is where back stops walking up.
        back()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun navigateUpFromTheMenuWalksToTheParent() {
        val docs = folder("Docs")
        launch(FileListActivity.createViewIntent(nio(docs)))
        awaitList(nio(docs))

        option(R.id.action_navigate_up)

        awaitList(nio(rootDir))
        assertEquals(listOf("Docs"), names())
    }

    // Archives

    private fun archiveSheet(): android.app.Dialog {
        file("pack.zip", 20)
        launch()
        assertTrue(row("pack.zip").performClick())
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = (childDialogs().single() as OpenArchiveDialogFragment).requireDialog()
        assertTrue(dialog.isShowing)
        assertEquals("a tap alone goes nowhere", nio(rootDir), viewModel.currentPath)
        return dialog
    }

    private fun android.app.Dialog.choice(text: Int): View =
        generateSequence(window!!.decorView.findViewWithText(string(text))) { it.parent as? View }.first { it.isClickable }

    private fun View.findViewWithText(text: String): View {
        val found = ArrayList<View>()
        findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT)
        return found.first { (it as TextView).text.toString() == text }
    }

    private fun aTappedArchiveOpensOnRequest() {
        val speedDial = { fragment.requireView().findViewById<View>(R.id.speedDialView) }
        val dialog = archiveSheet()
        assertTrue(speedDial().isVisible)
        dialog.window!!.decorView.findViewWithText(string(R.string.archive_open_text))
        assertTrue(dialog.choice(R.string.apps_open).performClick())
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(viewModel.currentPath.fileSystem.isReadOnly)
        assertFalse("nothing can be made in an archive", speedDial().isVisible)
        back()
        awaitList(nio(rootDir))
        settle()
        assertTrue("and outside it can again", speedDial().isVisible)
    }

    @Test
    fun aTappedArchiveOpensOnRequestInTheClassicDesign() = aTappedArchiveOpensOnRequest()

    @Test
    fun aTappedArchiveOpensOnRequestInTheNewDesign() = inTheNewDesign { aTappedArchiveOpensOnRequest() }

    @Test
    fun aTappedArchiveIsExtractedIntoAChosenFolder() = inTheNewDesign {
        val dialog = archiveSheet()
        assertTrue(dialog.choice(R.string.archive_extract).performClick())
        shadowOf(Looper.getMainLooper()).idle()
        val picker = shadowOf(activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, picker.action)
        assertEquals(nio(rootDir), picker.extraPath)
        assertEquals(nio(rootDir), viewModel.currentPath)
    }

    // Link files (#617). What they may lead to: OrdoLinkTest.

    /** The list of these tests is no local one to Ordo, so what only that may do is switched on. */
    private fun withLinks(test: () -> Unit) {
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        mockkObject(OrdoLink)
        every { OrdoLink.isAllowed(any(), any()) } returns true
        try {
            test()
        } finally {
            unmockkObject(OrdoLink)
        }
    }

    private fun linkFile(name: String, target: File) =
        File(rootDir, name).apply {
            writeText("ordo-link 1\n${URI(SCHEME, "", target.absolutePath, null).toASCIIString()}\n")
        }

    private fun speedDialIds() =
        fragment.requireView().findViewById<com.leinardi.android.speeddial.SpeedDialView>(R.id.speedDialView).actionItems.map { it.id }

    private fun latestDialog(): AlertDialog {
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.isShowing == true }
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun AlertDialog.message() = findViewById<TextView>(android.R.id.message)!!.text.toString()

    @Test
    fun aLinkIsOfferedOnlyWhereItCanBeWritten() {
        launch()
        assertFalse("not on a server", R.id.action_create_link in speedDialIds())
        assertTrue(R.id.action_create_file in speedDialIds())
        controller.pause().stop().destroy()
        withLinks {
            launch()
            assertEquals(
                listOf(R.id.action_create_directory, R.id.action_create_file, R.id.action_create_link), speedDialIds()
            )
        }
    }

    private fun aNewLinkAsksWhereToAndForItsName() = withLinks {
        val target = file("target.txt")
        launch()
        val speedDial = fragment.requireView().findViewById<com.leinardi.android.speeddial.SpeedDialView>(R.id.speedDialView)
        speedDial.open(false)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(speedDial.findViewById<View>(R.id.action_create_link).findViewById<View>(
            com.leinardi.android.speeddial.R.id.sd_fab).performClick())
        shadowOf(Looper.getMainLooper()).idle()
        val request = shadowOf(activity).nextStartedActivityForResult!!
        assertEquals(FileListActivity.ACTION_PICK_LINK_TARGET, request.intent.action)
        assertEquals(nio(rootDir), request.intent.extraPath)
        // The picker covers the list, which dies with the process meanwhile.
        val state = Bundle()
        controller.pause().saveInstanceState(state).stop().destroy()
        controller = Robolectric.buildActivity(FileListActivity::class.java, activity.intent).setup(state)
        awaitList()
        activity.activityResultRegistry.dispatchResult(
            request.requestCode, Activity.RESULT_OK, Intent().apply { extraPath = nio(target) }
        )
        idleMainUntil { childDialogs().singleOrNull()?.dialog?.isShowing == true }
        val dialog = childDialogs().single().requireDialog() as AlertDialog
        val edit = dialog.findViewById<TextView>(R.id.nameEdit)!!
        assertEquals("target.txt.ordolink", edit.text.toString())
        val jobs = mutableListOf<List<Any>>()
        mockkObject(FileJobService.Companion)
        try {
            every { FileJobService.writeLink(any(), any(), any(), any()) } answers {
                jobs += listOf(firstArg<Path>(), secondArg<Path>(), thirdArg<Boolean>())
            }
            // The ending makes it a link: it comes back when somebody takes it away.
            edit.text = "mine"
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            unmockkObject(FileJobService.Companion)
        }
        assertEquals(listOf(listOf(nio(File(rootDir, "mine.ordolink")), nio(target), false)), jobs)
    }

    @Test
    fun aNewLinkAsksWhereToAndForItsNameInTheClassicDesign() = aNewLinkAsksWhereToAndForItsName()

    @Test
    fun aNewLinkAsksWhereToAndForItsNameInTheNewDesign() = inTheNewDesign { aNewLinkAsksWhereToAndForItsName() }

    @Test
    fun theProposedNameCanBeTakenAsItIs() = withLinks {
        launch()
        val target = nio(folder("Docs"))
        CreateLinkDialogFragment.show(nio(rootDir), target, "Docs.ordolink", fragment)
        shadowOf(Looper.getMainLooper()).idle()
        (childDialogs().single().requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            FileJobService::class.java.name, shadowOf(activity.application).nextStartedService?.component?.className
        )
        resetFileJobService()
    }

    @Test
    fun theLinkTargetPickerTakesAFileByATapAndTheOpenFolder() {
        val target = file("target.txt")
        val request = FileListActivity.PickLinkTargetContract().createIntent(RuntimeEnvironment.getApplication(), nio(rootDir))
        launch(request)
        assertTrue(row("target.txt").performClick())
        assertEquals(nio(target), shadowOf(activity).resultIntent.extraPath)
        controller.pause().stop().destroy()
        launch(FileListActivity.PickLinkTargetContract().createIntent(RuntimeEnvironment.getApplication(), nio(rootDir)))
        bottomAction(R.id.action_open)
        assertEquals(nio(rootDir), shadowOf(activity).resultIntent.extraPath)
    }

    /** The activity is exported: another app must not get the picker under this name. */
    @Test
    fun anotherAppCannotOpenTheLinkTargetPicker() {
        launch(
            Intent(RuntimeEnvironment.getApplication(), FileListActivity::class.java)
                .setAction(FileListActivity.ACTION_PICK_LINK_TARGET), expectSuccess = false
        )
        assertEquals(null, viewModel.pickOptions)
    }

    @Test
    fun aTapOnALinkOpensTheFolderOnTopSoThatBackReturns() = withLinks {
        linkFile("a.ordolink", folder("Docs"))
        launch()
        // Twice, before the first has found its target: looking the row up again would let the first tap finish.
        val link = row("a.ordolink")
        repeat(2) { assertTrue(link.performClick()) }
        val opened = startedActivity()
        assertEquals(FileListActivity::class.java.name, opened.component!!.className)
        assertEquals(nio(File(rootDir, "Docs")), opened.extraPath)
        // And once more, while the other screen is still coming up.
        assertTrue(link.performClick())
        // The link is read on another thread, which the main looper does not wait for.
        Thread.sleep(500)
        settle()
        assertEquals("opened once", null, shadowOf(activity).nextStartedActivity)
        assertEquals(nio(rootDir), viewModel.currentPath)
        assertTrue(!activity.isFinishing)
    }

    @Test
    fun aLinkToAFileOpensTheFileItself() = withLinks {
        linkFile("a.ordolink", file("note.txt"))
        launch()
        assertTrue(row("a.ordolink").performClick())
        assertEquals(nio(File(rootDir, "note.txt")), startedActivity().extraPath)
    }

    /** From "Recent": the list opens and follows the link, once. */
    @Test
    fun aLinkFromOutsideTheListIsFollowedLikeATap() = withLinks {
        val link = linkFile("a.ordolink", folder("Docs"))
        launch(FileListActivity.createOpenLinkIntent(nio(link)))
        assertEquals(nio(File(rootDir, "Docs")), startedActivity().extraPath)
        controller.recreate()
        awaitList()
        settle()
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        controller.pause().stop().destroy()
        // Another app may name the extra, but not start this.
        launch(Intent(FileListActivity.createOpenLinkIntent(nio(link))).apply { removeExtra(FileListOrigin.EXTRA) }, false)
        settle()
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    /** A link may come from a stranger: another app gets its target only after a yes, and then to read only. */
    @Test
    fun aLinkToAFileForAnotherAppAsksFirstAndGrantsReadingOnly() = withLinks {
        linkFile("a.ordolink", file("data.xyz", dir = folder("Docs")))
        launch()
        assertTrue(row("a.ordolink").performClick())
        val refused = latestDialog()
        assertEquals(
            string(
                R.string.link_confirm_message_format, "\u2066data.xyz\u2069",
                "\u2066${nio(File(rootDir, "Docs")).toUserFriendlyString()}\u2069"
            ),
            refused.message()
        )
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        refused.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        settle()
        assertEquals(null, shadowOf(activity).nextStartedActivity)

        assertTrue(row("a.ordolink").performClick())
        idleMainUntil { ShadowDialog.getLatestDialog() !== refused }
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        val opened = startedActivity()
        assertEquals(null, opened.component)
        assertEquals(nio(File(rootDir, "Docs/data.xyz")).fileProviderUri, opened.data)
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, opened.flags and grants)
    }

    /** Written the other way round "\u202Efdp.apk" reads "kpa.pdf", and a line break makes up a second place. */
    @Test
    fun theQuestionCannotBeDisguisedByTheName() = withLinks {
        linkFile("a.ordolink", file("rechnung\u202Efdp\nOrt: hier.apk", dir = folder("Do\u2067cs\nX")))
        launch()
        assertTrue(row("a.ordolink").performClick())
        val message = latestDialog().message()
        assertEquals(string(R.string.link_confirm_message_format, "", "").lines().size, message.lines().size)
        assertTrue(message, "\u2066rechnung\uFFFDfdp\uFFFDOrt: hier.apk\u2069" in message)
        assertTrue(message, "Do\uFFFDcs\uFFFDX\u2069" in message)
        assertFalse(message, '\u202E' in message || '\u2067' in message)
    }

    /** Also a kind Ordo has a viewer for, when the user hands it to other apps. */
    @Test
    fun aLinkToAKindHandedToOtherAppsAsksToo() = withLinks {
        linkFile("a.ordolink", file("note.txt"))
        launch()
        mockkObject(OpenWith)
        try {
            every { OpenWith.handsOver(any(), any(), any()) } returns true
            assertTrue(row("a.ordolink").performClick())
            latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            val opened = startedActivity()
            assertEquals(null, opened.component)
            assertEquals(0, opened.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } finally {
            unmockkObject(OpenWith)
        }
    }

    @Test
    fun whatOrdoShowsItselfOpensFromALinkWithoutAQuestion() = withLinks {
        val names = listOf("a.jpg", "a.mp3", "a.mp4", "a.pdf", "a.txt")
        names.forEach { linkFile("$it.ordolink", file(it, dir = File(rootDir, "Docs").apply { mkdirs() })) }
        launch()
        for (name in names) {
            idleMainUntil { row("$name.ordolink").performClick(); shadowOf(activity).peekNextStartedActivity() != null }
            val opened = startedActivity()
            assertEquals(name, activity.packageName, opened.component?.packageName)
            settle()
        }
        assertEquals(null, ShadowDialog.getLatestDialog())
    }

    /** The installer comes after the question, and a link does not get around what a tap on the app itself asks. */
    @Test
    fun aLinkToAnAppAsksFirstWhateverTheSettingSays() = withLinks {
        linkFile("a.ordolink", file("app.apk"))
        val old = Settings.OPEN_APK_DEFAULT_ACTION.valueCompat
        try {
            launch()
            for (action in listOf(OpenApkDefaultAction.INSTALL, OpenApkDefaultAction.ASK)) {
                Settings.OPEN_APK_DEFAULT_ACTION.putValue(action)
                val before = ShadowDialog.getLatestDialog()
                assertTrue(row("a.ordolink").performClick())
                idleMainUntil { ShadowDialog.getLatestDialog() !== before }
                val dialog = latestDialog()
                assertTrue(dialog.message(), "app.apk" in dialog.message())
                assertEquals(null, shadowOf(activity).nextStartedActivity)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                if (action == OpenApkDefaultAction.INSTALL) {
                    assertEquals(Intent.ACTION_INSTALL_PACKAGE, startedActivity().action)
                } else {
                    idleMainUntil { childDialogs().isNotEmpty() }
                    assertEquals(OpenApkDialogFragment::class.java, childDialogs().single().javaClass)
                    assertEquals(null, shadowOf(activity).nextStartedActivity)
                }
            }
        } finally {
            Settings.OPEN_APK_DEFAULT_ACTION.putValue(old)
        }
    }

    @Test
    fun aMissingTargetIsSaidAndCanBeChosenAnew() = withLinks {
        linkFile("a.ordolink", File(rootDir, "gone.txt"))
        val target = file("new.txt")
        launch()
        assertTrue(row("a.ordolink").performClick())
        val dialog = latestDialog()
        assertEquals(string(R.string.link_missing_message), dialog.message())
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val request = shadowOf(activity).nextStartedActivityForResult!!
        assertEquals(FileListActivity.ACTION_PICK_LINK_TARGET, request.intent.action)
        val jobs = mutableListOf<List<Any>>()
        mockkObject(FileJobService.Companion)
        try {
            every { FileJobService.writeLink(any(), any(), any(), any()) } answers {
                jobs += listOf(firstArg<Path>(), secondArg<Path>(), thirdArg<Boolean>())
            }
            shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().apply { extraPath = nio(target) })
            idleMainUntil { jobs.isNotEmpty() }
        } finally {
            unmockkObject(FileJobService.Companion)
        }
        assertEquals(listOf(listOf(nio(File(rootDir, "a.ordolink")), nio(target), true)), jobs)
    }

    @Test
    fun aLinkThatIsNotAllowedSaysSoAndOffersNoNewTarget() = withLinks {
        linkFile("a.ordolink", file("note.txt"))
        launch()
        every { OrdoLink.isAllowed(any(), any()) } returns false
        assertTrue(row("a.ordolink").performClick())
        val dialog = latestDialog()
        assertEquals(string(R.string.link_broken_message), dialog.message())
        assertEquals("", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun aTargetThatIsNotAllowedIsRefusedWhenItIsPicked() = withLinks {
        launch()
        every { OrdoLink.isAllowed(any(), any()) } answers {
            assertFalse("not on the main thread", Looper.getMainLooper().isCurrentThread)
            false
        }
        fragment.requireView().findViewById<com.leinardi.android.speeddial.SpeedDialView>(R.id.speedDialView).open(false)
        shadowOf(Looper.getMainLooper()).idle()
        fragment.requireView().findViewById<View>(R.id.action_create_link)
            .findViewById<View>(com.leinardi.android.speeddial.R.id.sd_fab).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val request = shadowOf(activity).nextStartedActivityForResult!!
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().apply { extraPath = nio(rootDir) })
        idleMainUntil { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() != null }
        assertEquals(string(R.string.link_target_not_allowed), org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertTrue(childDialogs().isEmpty())
    }

    // Selection

    @Test
    fun playSelectionAcceptsOnlyOnePlayableKind() {
        folder("folder.mp4")
        for (name in listOf("song.mp3", "clip.webm", "other.mp4", "list.m3u", "notes.txt", "pack.zip")) file(name)
        launch()
        fun offered(vararg names: String): Boolean {
            viewModel.replaceSelectedFiles(fileItemSetOf(*names.map(::item).toTypedArray()))
            val play = overlayToolbar.menu.findItem(R.id.actionPlaySelection)
            assertNotNull(play)
            return play.isVisible
        }
        assertTrue(offered("song.mp3"))
        assertTrue(offered("clip.webm", "other.mp4"))
        assertFalse(offered("song.mp3", "clip.webm"))
        assertFalse(offered("song.mp3", "notes.txt"))
        assertFalse(offered("folder.mp4"))
        assertFalse(offered("list.m3u"))
        assertFalse(offered("pack.zip"))
        val song = item("song.mp3")
        val entry = song.copy(path = item("pack.zip").path.createArchiveRootPath().resolve("inside.mp3"))
        val rows = viewModel.fileListLiveData as MutableLiveData<Stateful<List<FileItem>>>
        rows.value = Success(listOf(song, entry))
        assertFalse(offered("inside.mp3"))
        mockkObject(VaultProvider.Companion)
        try {
            every { VaultProvider.isVault(song.path) } returns true
            assertFalse(offered("song.mp3"))
        } finally {
            unmockkObject(VaultProvider.Companion)
        }
    }

    private fun playerQueue(viewer: Class<*>): AudioQueueRequests.Request {
        val intent = startedActivity()
        assertEquals(viewer.name, intent.component?.className)
        val token = intent.extras!!.keySet().mapNotNull { intent.extras!!.get(it) as? String }
            .single { AudioQueueRequests.from(it) != null }
        return AudioQueueRequests.from(token)!!.also { AudioQueueRequests.release(token) }
    }

    private fun assertPlayerQueue(viewer: Class<*>, vararg names: String) {
        val request = playerQueue(viewer)
        assertEquals(names.map { item(it).path }, request.paths)
        assertEquals(0, request.startIndex)
        if (names.size > 1) assertTrue(request.playlist)
    }

    @Test
    fun playSelectionKeepsTheFirstThousandAcrossFoldersAndGivesNotice() {
        launch()
        val files = List(1001) { fakeFileItem("/storage/emulated/0/${it % 2}/$it.mp3", "audio/mpeg") }
        val rows = viewModel.fileListLiveData as MutableLiveData<Stateful<List<FileItem>>>
        rows.value = Success(files)
        val expected = List(1000) { adapter.getItem(it).path }
        viewModel.replaceSelectedFiles(fileItemSetOf(*files.reversed().toTypedArray()))
        overlayAction(R.id.actionPlaySelection)
        assertEquals(expected, playerQueue(AudioPlayerActivity::class.java).paths)
        assertEquals(string(R.string.music_queue_limit, 1000), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun playSelectionUsesJustCheckedRowsInDisplayOrder() {
        for (ext in listOf("mp3", "mp4")) for (stem in listOf("a", "b", "c")) file("$stem.$ext")
        launch()
        for ((ext, viewer) in listOf("mp3" to AudioPlayerActivity::class.java, "mp4" to VideoPlayerActivity::class.java)) {
            fragment.selectFile(item("c.$ext"), true)
            fragment.selectFile(item("a.$ext"), true)
            overlayAction(R.id.actionPlaySelection)
            assertPlayerQueue(viewer, "a.$ext", "c.$ext")
            assertTrue(selectedNames().isEmpty())
        }
    }

    @Test
    fun webmUsesMusicOnlyForKnownAudioOnlyLocalFiles() {
        for (name in listOf("a.webm", "b.WEBM", "film.webm", "unknown.webm", "movie.mp4")) file(name)
        launch()
        fun track(name: String, type: String) {
            ShadowMediaExtractor.addTrack(DataSource.toDataSource(item(name).path.toString()),
                MediaFormat().apply { setString(MediaFormat.KEY_MIME, type) }, byteArrayOf())
        }
        for (name in listOf("a.webm", "b.WEBM", "film.webm", "movie.mp4")) track(name, "audio/opus")
        track("film.webm", "video/x-vnd.on2.vp9")
        fragment.openFile(item("a.webm"))
        playerQueue(VideoPlayerActivity::class.java)
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        fragment.openFile(item("a.webm"))
        assertPlayerQueue(AudioPlayerActivity::class.java, "a.webm")
        fun play(vararg names: String) {
            for (name in names) fragment.selectFile(item(name), true)
            overlayAction(R.id.actionPlaySelection)
        }
        play("b.WEBM", "a.webm")
        assertPlayerQueue(AudioPlayerActivity::class.java, "a.webm", "b.WEBM")
        for (other in listOf("film.webm", "unknown.webm", "movie.mp4")) {
            play("a.webm", other)
            assertPlayerQueue(VideoPlayerActivity::class.java, "a.webm", other)
        }
    }

    @Test
    fun longPressSelectsAndTheSelectionBarTakesTheMainActions() {
        file("a.txt")
        file("b.txt")
        launch()

        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(setOf("a.txt"), selectedNames())
        assertTrue(selectionBar.isVisible)
        assertFalse(fragment.requireView().findViewById<View>(R.id.speedDialView).isVisible)
        assertEquals(string(R.string.file_list_select_title_format, 1), overlayToolbar.title.toString())
        for (id in listOf(R.id.selectionMoveButton, R.id.selectionCopyButton, R.id.selectionShareButton,
            R.id.selectionDeleteButton)) {
            assertTrue(selectionBar.findViewById<View>(id).isVisible)
        }
        // The bar's actions are not repeated in the toolbar.
        assertFalse(overlayToolbar.menu.findItem(R.id.action_delete).isVisible)
        assertTrue(overlayToolbar.menu.findItem(R.id.action_rename).isVisible)

        // While something is selected a tap selects too, it does not open.
        layOut()
        assertTrue(row("b.txt").performClick())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(setOf("a.txt", "b.txt"), selectedNames())
        assertEquals(string(R.string.file_list_select_title_format, 2), overlayToolbar.title.toString())
        assertNullStarted()

        // A second tap deselects.
        layOut()
        assertTrue(row("b.txt").performClick())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(setOf("a.txt"), selectedNames())
    }

    private fun assertNullStarted() {
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun selectAllAndBackClearsTheSelectionBeforeLeaving() {
        file("a.txt")
        file("b.txt")
        folder("Docs")
        launch()

        option(R.id.action_select_all)
        assertEquals(setOf("Docs", "a.txt", "b.txt"), selectedNames())

        back()
        settle()

        assertTrue(selectedNames().isEmpty())
        assertFalse(selectionBar.isVisible)
        assertFalse(activity.isFinishing)
        assertEquals(nio(rootDir), viewModel.currentPath)
    }

    @Test
    fun selectAllInTheSelectionMenuSelectsEveryFile() {
        file("a.txt")
        file("b.txt")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        overlayAction(R.id.action_select_all)

        assertEquals(setOf("a.txt", "b.txt"), selectedNames())
    }

    // Selection bar actions

    @Test
    fun copyThenPasteInASubfolderStartsTheCopyJob() {
        file("a.txt")
        val docs = folder("Docs")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        clickSelectionBar(R.id.selectionCopyButton)

        assertTrue(selectedNames().isEmpty())
        assertTrue(viewModel.pasteState.copy)
        assertEquals(listOf(nio(File(rootDir, "a.txt"))), viewModel.pasteState.files.map { it.path })
        assertEquals(string(R.string.file_list_paste_copy_title_format, 1), bottomToolbar.title.toString())
        assertEquals(
            string(R.string.file_list_paste_action_copy_here),
            bottomToolbar.menu.findItem(R.id.action_paste).title.toString()
        )

        layOut()
        assertTrue(row("Docs").performClick())
        awaitList(nio(docs))
        bottomAction(R.id.action_paste)

        val service = shadowOf(activity.application).nextStartedService
        assertEquals(FileJobService::class.java.name, service?.component?.className)
        assertTrue(viewModel.pasteState.files.isEmpty())
        runStartedJobs()
        assertEquals("x", File(docs, "a.txt").readText())
        assertTrue(File(rootDir, "a.txt").exists())
    }

    @Test
    fun cutMarksTheFilesForAMove() {
        file("a.txt")
        file("b.txt")
        launch()
        option(R.id.action_select_all)

        clickSelectionBar(R.id.selectionMoveButton)

        assertFalse(viewModel.pasteState.copy)
        assertEquals(setOf("a.txt", "b.txt"), viewModel.pasteState.files.map { it.name }.toSet())
        assertEquals(
            string(R.string.file_list_paste_action_move_here),
            bottomToolbar.menu.findItem(R.id.action_paste).title.toString()
        )
        assertTrue(bottomToolbar.menu.findItem(R.id.action_paste).isEnabled)
    }

    @Test
    fun deleteAsksBeforeAnythingIsDeleted() {
        file("a.txt")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        clickSelectionBar(R.id.selectionDeleteButton)

        assertEquals(listOf(ConfirmDeleteFilesDialogFragment::class.java), childDialogs().map { it.javaClass })
        assertEquals(null, shadowOf(activity.application).nextStartedService)
        assertTrue(File(rootDir, "a.txt").exists())
    }

    @Test
    fun confirmedTrashOffersUndoAcrossRotationAndRestoredItemsReappear() {
        val original = file("a.txt")
        // Resolve before mocking Paths: a nested mocked call inside every { ... } records a
        // chained mock instead of matching the real path handed to DeleteFileJob.
        val originalPath = nio(original)
        val fileSystem = originalPath.fileSystem
        launch()
        mockkObject(Trash)
        mockkStatic(Paths::class)
        try {
            every { Trash.isEnabled } returns true
            every { Trash.canTrash(any()) } returns true
            every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fileSystem.getPath(firstArg()) }
            val entry = TrashEntry("this-action", rootDir.path, original.path, 1)
            every { Trash.moveToTrashEntry(originalPath) } answers {
                entry.file.parentFile!!.mkdirs()
                entry.infoFile.parentFile!!.mkdirs()
                assertTrue(original.renameTo(entry.file))
                entry.infoFile.writeText("info")
                entry
            }
            fragment.deleteFiles(fileItemSetOf(adapter.getItem(0)), permanently = false)
            runStartedJobs()
            idleMainUntil { names().isEmpty() && viewModel.trashUndo.state.value!!.journal != null }
            assertFalse(original.exists())
            assertEquals("x", entry.file.readText())
            assertEquals(original.path, viewModel.trashUndo.state.value!!.journal!!.trashed.single().original.path)
            controller.recreate()
            idleMainUntil {
                activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_action)?.isShown == true
            }
            val message = activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
            assertEquals("1 item moved to trash", message.text.toString())
            assertTrue(activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick())
            assertEquals(1, viewModel.trashUndo.state.value!!.restoring)
            runStartedJobs()
            idleMainUntil { names() == listOf("a.txt") }
            assertEquals("x", original.readText())
            assertFalse(entry.file.exists())
            assertFalse(entry.infoFile.exists())
            assertFalse(viewModel.trashUndo.state.value!!.keepsViewerOpen)
        } finally {
            unmockkObject(Trash)
            unmockkStatic(Paths::class)
        }
    }

    @Test
    fun confirmedPermanentDeleteDoesNotOfferUndo() {
        val original = file("permanent.txt")
        launch()
        fragment.deleteFiles(fileItemSetOf(adapter.getItem(0)), permanently = true)
        runStartedJobs()
        idleMainUntil { names().isEmpty() }
        assertFalse(original.exists())
        assertEquals(null, viewModel.trashUndo.state.value!!.journal)
        assertEquals(null, activity.findViewById<View>(com.google.android.material.R.id.snackbar_action))
    }

    @Test
    fun renameOfOneFileShowsTheRenameDialogAndEndsTheSelection() {
        file("a.txt")
        launch()
        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        overlayAction(R.id.action_rename)

        assertEquals(listOf(RenameFileDialogFragment::class.java), childDialogs().map { it.javaClass })
        assertTrue(selectedNames().isEmpty())
    }

    @Test
    fun renameOfSeveralFilesShowsTheBatchRename() {
        file("a.txt")
        file("b.txt")
        launch()
        option(R.id.action_select_all)

        overlayAction(R.id.action_rename)

        assertEquals(listOf(BatchRenameDialogFragment::class.java), childDialogs().map { it.javaClass })
    }

    @Test
    fun shareSendsTheContentUrisOfTheSelectedFiles() {
        file("a.txt")
        file("b.txt")
        launch()
        option(R.id.action_select_all)

        clickSelectionBar(R.id.selectionShareButton)

        val chooser = startedActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.target()
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        @Suppress("DEPRECATION")
        val streams = send.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals(
            setOf(nio(File(rootDir, "a.txt")).fileProviderUri, nio(File(rootDir, "b.txt")).fileProviderUri),
            streams.toSet()
        )
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(send.clipData)
        assertEquals(2, send.clipData!!.itemCount)
        assertTrue(selectedNames().isEmpty())
    }

    @Test
    fun singleAndSelectedEditedPicturesAskBeforeHandingOutAnyUri() {
        val image = file("private.png")
        file("notes.txt")
        File(image.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        launch()
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        fragment.shareFile(item("private.png"))
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.listView?.adapter?.count == 2 }
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        fragment.selectFile(item("private.png"), true)
        fragment.selectFile(item("notes.txt"), true)
        clickSelectionBar(R.id.selectionShareButton)
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.isShowing == true }
        assertTrue(selectedNames().isEmpty())
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(0, dialog.listView.checkedItemPosition)
        dialog.listView.performItemClick(null, 1, 1)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        val chooser = startedActivity()
        assertEquals(listOf(item("private.png").path.fileProviderUri, item("notes.txt").path.fileProviderUri),
            (0 until chooser.clipData!!.itemCount).map { chooser.clipData!!.getItemAt(it).uri })
    }

    @Test
    fun openWithOffersOrdosEditorAndOpenAsForATextFile() {
        file("notes.txt")
        launch()

        fragment.openFileWith(item("notes.txt"))

        val chooser = startedActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val initial = chooser.getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS)!!.map { it as Intent }
        // The system chooser shows two extra entries at most.
        assertEquals(2, initial.size)
        assertEquals(TextEditorInternalActivity::class.java.name, initial[0].component!!.className)
        assertEquals(OpenFileAsDialogActivity::class.java.name, initial[1].component!!.className)
        @Suppress("DEPRECATION")
        val excluded = chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!
            .map { (it as android.content.ComponentName).className }
        assertEquals(listOf(TextEditorActivity::class.java.name), excluded)
        assertEquals(Intent.ACTION_VIEW, chooser.target().action)
        assertEquals(nio(File(rootDir, "notes.txt")).fileProviderUri, chooser.target().data)
        assertTrue(chooser.target().flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertEquals(null, chooser.target().extraPathUri)
        assertEquals(nio(File(rootDir, "notes.txt")), initial[0].extraPath)
    }

    @Test
    fun openingAnOfficeDocumentAllowsSavingLocallyAndOnTheServer() {
        file("report.docx")
        launch()
        val local = item("report.docx")
        val remote = me.zhanghai.android.files.storage.SmbServer(
            1, "SMB", me.zhanghai.android.files.provider.smb.client.Authority("nas", 445, "user", null),
            "", "share"
        ).path.resolve("report.docx")
        for (doc in listOf(local, local.copy(path = remote))) {
            fragment.openFile(doc)
            val direct = startedActivity()
            fragment.openFileWith(doc)
            for (view in listOf(direct, startedActivity().target())) {
                assertEquals(Intent.ACTION_VIEW, view.action)
                assertEquals(doc.path.fileProviderUri, view.data)
                assertEquals(null, view.extraPathUri)
                assertTrue(view.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertTrue(view.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
            }
        }
    }

    private fun withPickedViewer(file: FileItem, check: (Activity) -> Unit) {
        fragment.openFileWith(file)
        val viewer = Robolectric.buildActivity(Activity::class.java, startedActivity().target()).create()
        try {
            check(viewer.get())
        } finally {
            viewer.destroy()
        }
    }

    @Test
    fun openWithLetsOnlyOrdosStampedReturnReadAnArchiveCopy() {
        launch()
        val copy = file("clip.mp4", dir = folder("open_cache/open-test", activity.cacheDir))
        val entry = fakeFileItem(copy.path, "video/mp4")
        val forged = OpenFileActivity.createIntent(entry.path, entry.mimeType).putExtra(OpenWith.EXTRA_IN_ORDO, true)
        fun reopen(intent: Intent): Intent? {
            val opener = Robolectric.buildActivity(OpenFileActivity::class.java, intent).setup()
            try {
                idleMainUntil { opener.get().isFinishing }
                return shadowOf(opener.get()).nextStartedActivity
            } finally {
                opener.pause().stop().destroy()
            }
        }
        assertEquals(null, reopen(forged))
        withPickedViewer(entry) { picked ->
            assertTrue(OpenWith.takeBack(picked))
            val opened = reopen(shadowOf(picked).nextStartedActivity)!!
            assertEquals(VideoPlayerActivity::class.java.name, opened.component?.className)
            assertEquals(0, opened.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    @Test
    fun openWithLetsNoMessengerMediaBackThroughTheProvider() {
        launch()
        val shared = fakeFileItem("/storage/emulated/0/Android/media/example/shared.mp4", "video/mp4")
        withPickedViewer(shared) { assertFalse(OpenWith.takeBack(it)) }
    }

    @Test
    fun openWithLetsOrdoTakeBackOnlyTheExactProviderUriOnce() {
        file("clip.mp4")
        launch()
        val clip = item("clip.mp4")
        withPickedViewer(clip) { picked ->
            val view = picked.intent
            picked.intent = Intent(view).apply { data = view.data!!.buildUpon().authority("other.provider").build() }
            assertFalse(OpenWith.takeBack(picked))
            picked.intent = Intent(view).apply { extraPath = clip.path }
            assertFalse(OpenWith.takeBack(picked))
            picked.intent = view
            assertTrue(OpenWith.takeBack(picked))
            val back = shadowOf(picked).nextStartedActivity
            assertEquals(OpenFileActivity::class.java.name, back.component?.className)
            assertEquals(clip.path, back.extraPath)
            assertTrue(back.getBooleanExtra(OpenWith.EXTRA_IN_ORDO, false))
            assertFalse(OpenWith.takeBack(picked))
        }
    }

    @Test
    fun openWithKeepsEditForOtherFiles() {
        file("data.bin")
        launch()

        fragment.openFileWith(item("data.bin"))

        val initial = startedActivity().getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS)!!.map { it as Intent }
        assertEquals(2, initial.size)
        assertEquals(EditFileActivity::class.java.name, initial[0].component!!.className)
        assertEquals(OpenFileAsDialogActivity::class.java.name, initial[1].component!!.className)
    }

    @Test
    fun fileWindowsPreserveGrantsNeighboursAndTrustedStartsForAllFiveViewers() {
        val viewers = mapOf(
            "b.jpg" to ImageViewerActivity::class.java, "b.mp3" to AudioPlayerActivity::class.java,
            "b.mp4" to VideoPlayerActivity::class.java, "b.pdf" to PdfViewerActivity::class.java,
            "b.txt" to TextEditorActivity::class.java
        )
        for (name in viewers.keys) {
            file(name)
            file("a." + name.substringAfter('.'))
        }
        launch()
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
        try {
            for ((name, viewer) in viewers) {
                val path = item(name).path
                fragment.openFile(item(name))
                val intent = startedActivity()
                assertEquals(name, viewer.name, intent.component?.className)
                assertEquals(path.fileProviderUri, intent.data)
                assertEquals(path, intent.extraPath)
                assertTrue(OwnWindow.isDocument(intent))
                assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
                val neighbours = listOf(item("a." + name.substringAfter('.')).path, path)
                when (viewer) {
                    ImageViewerActivity::class.java -> {
                        assertTrue(ImageViewerLaunches.acceptsPathExtras(intent))
                        assertEquals(neighbours, intent.extraPathList)
                        ImageViewerLaunches.release(intent)
                    }
                    PdfViewerActivity::class.java -> assertTrue(FileListOrigin.admit(intent).second)
                    AudioPlayerActivity::class.java, VideoPlayerActivity::class.java -> {
                        val token = intent.extras!!.keySet().mapNotNull { intent.extras!!.get(it) as? String }
                            .single { AudioQueueRequests.from(it) != null }
                        val queue = AudioQueueRequests.from(token)!!
                        assertEquals(neighbours, queue.paths)
                        assertEquals(1, queue.startIndex)
                        AudioQueueRequests.release(token)
                    }
                }
            }
            assertFalse(activity.isFinishing)
            assertEquals(nio(rootDir), viewModel.currentPath)
            fragment.openFileWith(item("b.jpg"))
            val chooser = startedActivity()
            assertEquals(Intent.ACTION_CHOOSER, chooser.action)
            assertEquals(0, chooser.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            assertFalse(ImageViewerLaunches.acceptsPathExtras(chooser.target()))
            assertFalse(chooser.target().hasExtra(ShortcutTasks.EXTRA_KEY))
            assertTrue(chooser.target().extras == null || chooser.target().extras!!.isEmpty)
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        }
    }

    @Test
    fun openingASearchResultLeavesTheResultsInPlace() {
        val pdf = file("found.pdf", dir = folder("Docs"))
        fun openResult(): Intent {
            assertTrue(row("found.pdf").performClick())
            val intent = startedActivity()
            assertEquals(PdfViewerActivity::class.java.name, intent.component?.className)
            assertEquals(nio(pdf), intent.extraPath)
            assertTrue(FileListOrigin.admit(intent).second)
            assertTrue(viewModel.searchState.isSearching)
            assertEquals(listOf("found.pdf"), names())
            assertFalse(activity.isFinishing)
            return intent
        }

        // NioTestFileSystem lacks Searchable. Regex search walks the folder directly.
        Settings.FILE_LIST_SEARCH_REGEX.putValue(true)
        try {
            launchSearch()
            val search = toolbar.menu.findItem(R.id.action_search).actionView as SearchView
            search.setQuery("found", true)
            idleMainUntil {
                val state = viewModel.fileListStateful
                if (state is Failure) throw state.throwable
                viewModel.searchState.isSearching && state is Success
            }
            layOut()

            assertFalse(Settings.OPEN_FILES_IN_OWN_WINDOW.valueCompat)
            val original = openResult()
            assertEquals(0, original.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
            assertFalse(original.hasExtra(ShortcutTasks.EXTRA_KEY))
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
            assertTrue(OwnWindow.isDocument(openResult()))
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
            Settings.FILE_LIST_SEARCH_REGEX.putValue(false)
        }
    }

    @Test
    fun tappingATextFileOpensItInOrdosEditor() {
        file("notes.txt")
        launch()

        assertTrue(row("notes.txt").performClick())

        val intent = startedActivity()
        assertEquals(TextEditorInternalActivity::class.java.name, intent.component!!.className)
        assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertFalse(intent.hasExtra(ShortcutTasks.EXTRA_KEY))
        assertEquals(nio(File(rootDir, "notes.txt")).fileProviderUri, intent.data)
        assertEquals(nio(File(rootDir, "notes.txt")), intent.extraPath)
    }

    @Test
    fun everyOrdoTextEndingOpensInTheEditorAndHonoursTheTextPreference() {
        val otherApps = mapOf(
            "html" to "text/html", "htm" to "text/html", "xhtml" to "application/xhtml+xml",
            "ics" to "text/calendar", "ical" to "text/calendar", "icalendar" to "text/calendar", "ifb" to "text/calendar",
            "vcs" to "text/x-vcalendar", "vcf" to "text/x-vcard", "vcard" to "text/vcard"
        )
        val texts = TextKind.endings.map { "example.$it" } + listOf("Kartenspiel.KT", "server.log.3", "Seite.HTML", "Termin.ICS")
        texts.forEach { file(it) }
        launch()

        for (name in texts) {
            val entry = item(name)
            assertTrue(name, TextKind.of(name, null) != null)
            val externalType = otherApps[name.substringAfterLast('.').lowercase()]
            if (externalType != null) {
                assertEquals(name, null, OpenWith.kindOf(entry.mimeType, name))
                fragment.openFile(entry)
                val fallback = startedActivity()
                assertEquals(name, TextEditorInternalActivity::class.java.name, fallback.component?.className)
                assertEquals(name, entry.path, fallback.extraPath)

                installViewerFor(entry.path.fileProviderUri, externalType)
                if (name == "Seite.HTML") {
                    for (type in listOf("application/octet-stream", "text/plain")) {
                        fragment.openFile(entry.copy(mimeType = type.asMimeType()))
                        val page = startedActivity()
                        assertEquals(type, null, page.component)
                        assertEquals(type, "text/html", page.type)
                    }
                }
                fragment.openFile(entry)
                val direct = startedActivity()
                assertEquals(name, Intent.ACTION_VIEW, direct.action)
                assertEquals(name, externalType, direct.type)
                assertEquals(name, null, direct.component)
                assertEquals(name, null, direct.extraPathUri)

                fragment.openFileWith(entry)
                val chooser = startedActivity()
                assertEquals(name, Intent.ACTION_CHOOSER, chooser.action)
                assertEquals(name, externalType, chooser.target().type)
                val editor = chooser.getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS)!!.first() as Intent
                assertEquals(name, TextEditorInternalActivity::class.java.name, editor.component?.className)
                assertEquals(name, entry.path, editor.extraPath)
                continue
            }
            assertTrue(name, OpenWith.isHandedToOtherApps(entry.mimeType, setOf("TEXT"), name))
            fragment.openFile(entry)
            val intent = startedActivity()
            assertEquals("$name (${entry.mimeType.value})", TextEditorInternalActivity::class.java.name, intent.component?.className)
            assertEquals(name, entry.path, intent.extraPath)
        }

        for (type in listOf("application/zip", "application/pdf", "application/vnd.android.package-archive", "image/jpeg", "audio/mpeg")) {
            assertFalse(type, OpenWith.isHandedToOtherApps(type.asMimeType(), setOf("TEXT"), "fake.kt"))
        }
        assertEquals("VIDEO", OpenWith.kindOf("video/mp2t".asMimeType(), "film.ts"))
        assertEquals(null, OpenWith.kindOf("application/octet-stream".asMimeType(), "data.bin"))
    }

    @Test
    fun theMenuOffersNothingThatCannotWork() {
        launch()

        val menu = fragment.requireView().findViewById<Toolbar>(R.id.toolbar).menu
        // A folder shared as "1 file" was of no use to any app.
        assertTrue(menu.findItem(R.id.action_share) == null)
        // No terminal app is installed here.
        fragment.onPrepareOptionsMenu(menu)
        assertFalse(menu.findItem(R.id.action_open_in_terminal).isVisible)
    }

    // Sort and view

    @Test
    fun sortBySizeThenDescending() {
        file("a.txt", 3)
        file("b.txt", 100)
        file("c.txt", 10)
        launch()
        assertEquals(listOf("a.txt", "b.txt", "c.txt"), names())

        option(R.id.action_sort_by_size)
        assertEquals(FileSortOptions.By.SIZE, viewModel.sortOptions.by)
        assertEquals(listOf("a.txt", "c.txt", "b.txt"), names())

        // The menu shows ascending as checked, so the item switches to descending.
        activity.invalidateOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(toolbar.menu.findItem(R.id.action_sort_by_size).isChecked)
        assertTrue(toolbar.menu.findItem(R.id.action_sort_order_ascending).isChecked)
        option(R.id.action_sort_order_ascending)

        assertEquals(FileSortOptions.Order.DESCENDING, viewModel.sortOptions.order)
        assertEquals(listOf("b.txt", "c.txt", "a.txt"), names())
    }

    @Test
    fun directoriesFirstCanBeTurnedOff() {
        file("a.txt")
        folder("b")
        launch()
        assertEquals(listOf("b", "a.txt"), names())
        activity.invalidateOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()

        option(R.id.action_sort_directories_first)

        assertFalse(viewModel.sortOptions.isDirectoriesFirst)
        assertEquals(listOf("a.txt", "b"), names())
    }

    @Test
    fun gridViewUsesSeveralColumnsAndListOne() {
        file("a.txt")
        launch()
        val layoutManager = list.layoutManager as GridLayoutManager
        assertEquals(1, layoutManager.spanCount)

        option(R.id.action_view_grid)
        assertTrue(viewModel.viewType.isGrid)
        assertTrue(layoutManager.spanCount >= 2)

        option(R.id.action_size_large)
        assertEquals(FileViewType.GRID_LARGE, viewModel.viewType)

        option(R.id.action_view_list)
        assertEquals(FileViewType.LIST_LARGE, viewModel.viewType)
        assertEquals(1, layoutManager.spanCount)
    }

    // Search

    private fun launchSearch() =
        launch(FileListActivity.createSearchIntent().apply { extraPath = nio(rootDir) })

    @Test
    fun backFromTheSearchOfTheHomeScreenGoesHome() {
        launchSearch()
        assertTrue(toolbar.menu.findItem(R.id.action_search).isActionViewExpanded)

        back()

        assertTrue(activity.isFinishing)
    }

    @Test
    fun aFolderOpenedFromThatSearchStaysWhenALaterSearchIsClosed() {
        val found = folder("found")
        launchSearch()
        fragment.navigateTo(nio(found))
        awaitList(nio(found))
        assertFalse(activity.isFinishing)
        assertTrue(toolbar.menu.findItem(R.id.action_search).expandActionView())

        back()

        assertFalse(activity.isFinishing)
        assertEquals(nio(found), viewModel.currentPath)
    }

    @Test
    fun searchFindsFilesInSubfoldersAndClosingItShowsTheFolderAgain() {
        Settings.FILE_LIST_SEARCH_REGEX.putValue(true)
        val docs = folder("Docs")
        file("note1.txt")
        file("note2.txt", dir = docs)
        file("other.txt")
        launch()
        activity.invalidateOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()

        val searchItem = toolbar.menu.findItem(R.id.action_search)
        assertTrue(searchItem.expandActionView())
        val searchView = searchItem.actionView as SearchView
        searchView.isIconified = false
        viewModel.isSearchViewExpanded = true
        shadowOf(Looper.getMainLooper()).idle()
        searchView.setQuery("^note", true)
        idleMainUntil { viewModel.searchState.isSearching && viewModel.fileListStateful is Success }
        layOut()

        assertEquals(setOf("note1.txt", "note2.txt"), names().toSet())
        // The view and sort options make no sense for results; the search options do.
        assertFalse(toolbar.menu.findItem(R.id.action_view_sort).isVisible)
        assertTrue(toolbar.menu.findItem(R.id.action_search_regex).isVisible)

        assertTrue(searchItem.collapseActionView())
        awaitList(nio(rootDir))
        assertFalse(viewModel.searchState.isSearching)
        assertEquals(listOf("Docs", "note1.txt", "other.txt"), names())
    }

    // Rotation and process death

    @Test
    fun rotationKeepsTheFolderAndTheSelection() {
        val docs = folder("Docs")
        file("inner.txt", dir = docs)
        launch()
        assertTrue(row("Docs").performClick())
        awaitList(nio(docs))
        assertTrue(row("inner.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()

        controller.recreate()
        awaitList(nio(docs))

        assertEquals(nio(docs), viewModel.currentPath)
        assertEquals(setOf("inner.txt"), selectedNames())
        assertTrue(selectionBar.isVisible)
        assertEquals(string(R.string.file_list_select_title_format, 1), overlayToolbar.title.toString())
    }

    @Test
    fun afterProcessDeathTheListComesBackToTheFolderTheUserWasIn() {
        val docs = folder("Docs")
        file("inner.txt", dir = docs)
        val intent = FileListActivity.createViewIntent(nio(rootDir))
        launch(intent)
        assertTrue(row("Docs").performClick())
        awaitList(nio(docs))
        val state = Bundle()
        controller.saveInstanceState(state)
        controller.pause().stop().destroy()

        controller = Robolectric.buildActivity(FileListActivity::class.java, intent).setup(state)
        awaitList(nio(docs))

        assertEquals(listOf("inner.txt"), names())
    }

    @Test
    fun aResultListWhoseRequestDiedWithTheProcessClosesItself() {
        val request = ShowFileListLiveData.Request(CommandPlan("show", rootDir.path), listOf(rootDir), "Results", "")
        val intent = FileListActivity.createShowIntent(request)
        launch(intent, expectSuccess = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(activity.isFinishing)
        val state = Bundle()
        controller.saveInstanceState(state)
        controller.pause().stop().destroy()
        // What the end of the process does: the request is gone, the system still has the intent.
        ShowFileListLiveData.Request.release(intent)

        controller = Robolectric.buildActivity(FileListActivity::class.java, intent)
        controller.create(state).start()

        assertTrue(activity.isFinishing)
        shadowOf(Looper.getMainLooper()).idle()
    }

    // A start folder that another app names

    @Test
    fun aForeignStartOnANonLocalFolderFallsBackToTheDefaultFolder() {
        // No stamp: the intent looks like another app's.
        val intent = Intent(Intent.ACTION_VIEW).setClass(RuntimeEnvironment.getApplication(), FileListActivity::class.java)
            .apply { extraPath = nio(rootDir) }
        launch(intent, expectSuccess = false)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Settings.FILE_LIST_DEFAULT_DIRECTORY.value, viewModel.currentPath)
    }

    // Pick modes

    @Test
    fun homeEndsSelectionAndSearchAndLeadsHomeWithOneTap() {
        Settings.FILE_LIST_SEARCH_REGEX.putValue(true)
        file("notes.txt")
        file("other.txt")
        launch()
        val home = activity.findViewById<View>(R.id.action_home)
        fun assertLeadsHome() {
            assertTrue(home.performClick())
            idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
            assertEquals(me.zhanghai.android.files.home.HomeNavigationActivity::class.java.name,
                startedActivity().component!!.className)
        }
        assertTrue(home.isVisible)
        assertTrue(row("notes.txt").performLongClick())
        assertTrue(viewModel.selectedFiles.isNotEmpty())
        assertLeadsHome()
        assertTrue(viewModel.selectedFiles.isEmpty())
        val search = toolbar.menu.findItem(R.id.action_search)
        assertTrue(search.expandActionView())
        (search.actionView as SearchView).setQuery("notes", true)
        idleMainUntil { viewModel.searchState.isSearching && viewModel.fileListStateful is Success }
        assertEquals(listOf("notes.txt"), names())
        assertLeadsHome()
        assertFalse(search.isActionViewExpanded)
        assertFalse(viewModel.searchState.isSearching)
        awaitList(nio(rootDir))
        assertEquals(listOf("notes.txt", "other.txt"), names())
        assertLeadsHome()
    }

    @Test
    fun aCategoryWithoutAPathOffersHomeInItsMenu() {
        launch(FileListActivity.createCategoryIntent(me.zhanghai.android.files.home.HomeCategory.APKS), expectSuccess = false)
        idleMainUntil { toolbar.menu.findItem(R.id.action_home) != null }
        fragment.onPrepareOptionsMenu(toolbar.menu)
        assertTrue(toolbar.menu.findItem(R.id.action_home).isVisible)
        assertTrue(activity.onOptionsItemSelected(toolbar.menu.findItem(R.id.action_home)))
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        assertEquals(me.zhanghai.android.files.home.HomeNavigationActivity::class.java.name,
            startedActivity().component!!.className)
    }

    @Test
    fun everyPickerHidesHomeInBothTheBreadcrumbAndTheDrawer() {
        val actions = listOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT,
            Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT_TREE)
        for ((index, action) in actions.withIndex()) {
            if (index != 0) controller.pause().stop().destroy()
            launch(pickIntent(action))
            val home = activity.findViewById<View>(R.id.action_home)
            assertFalse(action, home.isVisible)
            val drawer = fragment.childFragmentManager.fragments
                .filterIsInstance<me.zhanghai.android.files.navigation.NavigationFragment>().single()
            val adapters = (drawer.requireView().findViewById<RecyclerView>(R.id.recyclerView).adapter
                as androidx.recyclerview.widget.ConcatAdapter).adapters
            val items = adapters.filterIsInstance<me.zhanghai.android.files.navigation.NavigationListAdapter>().single().list
            assertFalse(action, items.any { it is me.zhanghai.android.files.navigation.HomeItem })
            me.zhanghai.android.files.home.goHome(activity)
            assertEquals(null, shadowOf(activity).nextStartedActivity)
            assertFalse(activity.isFinishing)
        }
    }

    private fun pickIntent(action: String, type: String = "*/*"): Intent =
        FileListActivity.own(Intent(RuntimeEnvironment.getApplication(), FileListActivity::class.java))
            .setAction(action)
            .setType(type)
            .apply { extraPath = nio(rootDir) }

    @Test
    fun openDocumentPicksTheTappedFileWithWriteAccess() {
        file("a.txt")
        folder("Docs")
        launch(pickIntent(Intent.ACTION_OPEN_DOCUMENT))

        assertEquals(quantity(R.plurals.file_list_title_open_file, 1), activity.title.toString())
        // Folders cannot be picked, a long press on one selects nothing.
        assertTrue(row("Docs").performLongClick())
        assertTrue(selectedNames().isEmpty())

        assertTrue(row("a.txt").performClick())

        val shadow = shadowOf(activity)
        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_OK, shadow.resultCode)
        val result = shadow.resultIntent
        val path = nio(File(rootDir, "a.txt"))
        assertEquals(path, result.extraPath)
        assertEquals(path.fileProviderUri, result.data)
        assertTrue(result.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(result.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    @Test
    fun getContentPicksReadOnly() {
        file("a.txt")
        launch(pickIntent(Intent.ACTION_GET_CONTENT))

        assertTrue(row("a.txt").performClick())

        val result = shadowOf(activity).resultIntent
        assertTrue(result.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, result.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }

    @Test
    fun openingAFolderWhilePickingNavigatesIntoIt() {
        val docs = folder("Docs")
        file("inner.txt", dir = docs)
        launch(pickIntent(Intent.ACTION_GET_CONTENT))

        assertTrue(row("Docs").performClick())
        awaitList(nio(docs))

        assertFalse(activity.isFinishing)
        assertEquals(listOf("inner.txt"), names())
    }

    @Test
    fun onlyFilesOfTheAskedTypeCanBePicked() {
        file("a.txt")
        file("data.bin")
        launch(
            pickIntent(Intent.ACTION_OPEN_DOCUMENT)
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/plain"))
        )

        assertTrue(row("a.txt").isEnabled)
        assertFalse(row("data.bin").isEnabled)
    }

    @Test
    fun pickingSeveralFilesReturnsThemAllInClipData() {
        file("a.txt")
        file("b.txt")
        launch(pickIntent(Intent.ACTION_OPEN_DOCUMENT).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true))
        assertEquals(quantity(R.plurals.file_list_title_open_file, Int.MAX_VALUE), activity.title.toString())

        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()
        layOut()
        assertTrue(row("b.txt").performClick())
        shadowOf(Looper.getMainLooper()).idle()
        // The pick mode has no selection bar, its actions stay in the toolbar.
        assertFalse(selectionBar.isVisible)
        assertTrue(overlayToolbar.menu.findItem(R.id.action_open).isVisible)
        assertFalse(overlayToolbar.menu.findItem(R.id.action_create).isVisible)
        overlayAction(R.id.action_open)

        val result = shadowOf(activity).resultIntent
        assertEquals(2, result.clipData!!.itemCount)
        assertEquals(
            setOf(nio(File(rootDir, "a.txt")), nio(File(rootDir, "b.txt"))),
            result.extraPathList.toSet()
        )
    }

    @Test
    fun singlePickReplacesTheSelectionInsteadOfAddingToIt() {
        file("a.txt")
        file("b.txt")
        launch(pickIntent(Intent.ACTION_OPEN_DOCUMENT))

        assertTrue(row("a.txt").performLongClick())
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(overlayToolbar.menu.findItem(R.id.action_select_all).isVisible)
        assertEquals(setOf("a.txt"), selectedNames())
    }

    @Test
    fun openDocumentTreePicksTheCurrentFolderUnderASanitizedLabel() {
        folder("Docs")
        val label = "Extract\u0007 to " + "x".repeat(200)
        launch(pickIntent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_TITLE, label))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(("Extract to " + "x".repeat(200)).take(120), subtitle())
        assertEquals(string(R.string.file_list_open_current_directory_format, "root"), bottomToolbar.title.toString())
        assertTrue(bottomToolbar.menu.findItem(R.id.action_open).isVisible)
        assertFalse(bottomToolbar.menu.findItem(R.id.action_create).isVisible)

        bottomAction(R.id.action_open)

        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        assertEquals(nio(rootDir), shadowOf(activity).resultIntent.extraPath)
    }

    @Test
    fun createDocumentSuggestsTheNameAndConfirmsAReplace() {
        file("a.txt")
        launch(pickIntent(Intent.ACTION_CREATE_DOCUMENT, "text/plain").putExtra(Intent.EXTRA_TITLE, "report.txt"))
        val nameEdit = fragment.requireView().findViewById<EditText>(R.id.bottomCreateFileNameEdit)

        assertEquals(string(R.string.file_list_title_create_file), activity.title.toString())
        assertTrue(nameEdit.isVisible)
        assertEquals("report.txt", nameEdit.text.toString())
        // The base name is selected, ready to be typed over.
        assertEquals(0, nameEdit.selectionStart)
        assertEquals("report".length, nameEdit.selectionEnd)

        nameEdit.setText("a.txt")
        bottomAction(R.id.action_create)
        assertEquals(listOf(ConfirmReplaceFileDialogFragment::class.java), childDialogs().map { it.javaClass })
        assertFalse(activity.isFinishing)
    }

    @Test
    fun createDocumentWithoutANameSaysSo() {
        launch(pickIntent(Intent.ACTION_CREATE_DOCUMENT, "text/plain"))
        val nameEdit = fragment.requireView().findViewById<EditText>(R.id.bottomCreateFileNameEdit)
        // Without a title the name comes from the type.
        assertEquals("file.txt", nameEdit.text.toString())

        nameEdit.setText("")
        bottomAction(R.id.action_create)

        assertEquals(string(R.string.file_list_create_file_name_error_empty), ShadowToast.getTextOfLatestToast())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun createDocumentOfANewNameReturnsItsPath() {
        launch(pickIntent(Intent.ACTION_CREATE_DOCUMENT, "text/plain").putExtra(Intent.EXTRA_TITLE, "report.txt"))

        bottomAction(R.id.action_create)

        assertTrue(activity.isFinishing)
        assertEquals(nio(File(rootDir, "report.txt")), shadowOf(activity).resultIntent.extraPath)
        assertNotNull(shadowOf(activity).resultIntent.data)
        val chosen = FileListActivity.SaveAsContract().parseResult(Activity.RESULT_OK, shadowOf(activity).resultIntent)!!
        assertEquals("there was none in the list", null, chosen.replaced)
    }

    /** "Save as" gets to know which version the user agreed to replace, whatever has become of the file since. */
    @Test
    fun aReplacedFileIsHandedOverAsItWasInTheList() {
        val file = file("a.txt")
        val seen = nio(file).writeStamp()
        launch(pickIntent(Intent.ACTION_CREATE_DOCUMENT, "text/plain").putExtra(Intent.EXTRA_TITLE, "a.txt"))
        bottomAction(R.id.action_create)
        idleMainUntil { childDialogs().isNotEmpty() }
        Thread.sleep(200)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toByteString()
        file.appendText("newer")
        (childDialogs().single().requireDialog() as androidx.appcompat.app.AlertDialog)
            .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
        idleMainUntil { shadowOf(activity).resultIntent != null }
        val chosen = FileListActivity.SaveAsContract().parseResult(Activity.RESULT_OK, shadowOf(activity).resultIntent)!!
        assertEquals(nio(file) to WriteVersion(seen, digest), chosen.path to chosen.replaced)
    }

    companion object {
        private const val SCHEME = "nio-test"
    }
}
