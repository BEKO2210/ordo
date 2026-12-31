/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.home

import android.app.AppOpsManager
import android.content.Intent
import android.Manifest
import android.os.Environment
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.viewer.audio.MusicLauncherActivity
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.NavigationFragment
import me.zhanghai.android.files.navigation.navigationItems
import me.zhanghai.android.files.settings.StandardDirectoryListActivity
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.EditBookmarkDirectoryDialogActivity
import me.zhanghai.android.files.navigation.StandardDirectorySettings
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Long press on quick-access tiles, removal with undo, and rename for bookmarks. */
@RunWith(RobolectricTestRunner::class)
class HomeQuickAccessMenuTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val application get() = RuntimeEnvironment.getApplication()
    private val downloadTitle get() = application.getString(R.string.navigation_standard_directory_downloads)
    private val external get() = Environment.getExternalStorageDirectory()
    private val projectsDir get() = File(external, "Projects")

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        runCatching { FileSystemProvider.installDefaultProvider(LinuxFileSystemProvider) }
        shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", application.applicationInfo.uid, application.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("emulated")
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        resetHomeSettings()
        Settings.BOOKMARK_DIRECTORIES.putValue(emptyList())
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(
            listOf(StandardDirectorySettings("Download", null, true), StandardDirectorySettings("DCIM", null, false))
        )
        // An empty standard folder is no tile.
        File(external, "Download").mkdirs()
        File(external, "Download/file.txt").writeText("x")
        projectsDir.mkdirs()
        BookmarkDirectories.add(BookmarkDirectory("Projects", Paths.get(projectsDir.path)))
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized && !controller.get().isDestroyed) controller.pause().stop().destroy()
        resetSnackbarManager()
        resetHomeSettings()
        Settings.BOOKMARK_DIRECTORIES.putValue(emptyList())
        Settings.STANDARD_DIRECTORY_SETTINGS.putValue(emptyList())
    }

    private fun launch(design: String): HomeFragment {
        Settings.DESIGN.putValue(design)
        // In the manifest, so that the recreated activity has the theme too.
        shadowOf(application.packageManager).addOrUpdateActivity(android.content.pm.ActivityInfo().apply {
            packageName = application.packageName
            name = AppCompatActivity::class.java.name
            theme = R.style.Theme_MaterialFiles_Material3
        })
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.setup()
        val fragment = HomeFragment()
        controller.get().supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        ShadowLooper.idleMainLooper()
        idleMainUntil { tileNames().containsAll(listOf(downloadTitle, "Projects")) }
        return fragment
    }

    private fun tiles(): RecyclerView = controller.get().findViewById(R.id.quickAccessList)

    private fun tileNames(): Set<String> =
        tiles().children.map { it.findViewById<TextView>(R.id.nameText).text.toString() }.toSet()

    private fun tileNamed(name: String): View {
        idleMainUntil { name in tileNames() }
        return tiles().children.first { it.findViewById<TextView>(R.id.nameText).text == name }
    }

    private fun popupList(): ListView = shadowOf(application).latestPopupWindow.contentView.descendants()
        .filterIsInstance<ListView>().first()

    private fun View.descendants(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.descendants() } ?: emptySequence())

    private fun menuTitles(design: String): List<String> = if (design == "golden") {
        val sheet = ShadowDialog.getLatestDialog() as BottomSheetDialog
        sheet.findViewById<ViewGroup>(R.id.sheetList)!!.children
            .flatMap { (it as ViewGroup).children }
            .map { it.findViewById<TextView>(R.id.actionTitle).text.toString() }
            .toList()
    } else {
        val menu = popupList()
        (0 until menu.adapter.count).map { (menu.adapter.getItem(it) as MenuItem).title.toString() }
    }

    private fun longPress(name: String, design: String) {
        assertTrue(tileNamed(name).performLongClick())
        ShadowLooper.idleMainLooper()
        if (design == "classic") assertTrue(shadowOf(application).latestPopupWindow.isShowing)
        else assertTrue((ShadowDialog.getLatestDialog() as BottomSheetDialog).isShowing)
    }

    private fun clickMenu(design: String, titleRes: Int) {
        val text = application.getString(titleRes)
        if (design == "golden") {
            val sheet = ShadowDialog.getLatestDialog() as BottomSheetDialog
            val row = sheet.findViewById<ViewGroup>(R.id.sheetList)!!.children
                .flatMap { (it as ViewGroup).children }
                .single { it.findViewById<TextView>(R.id.actionTitle).text == text }
            assertTrue(row.performClick())
        } else {
            val menu = popupList()
            val position = menuTitles(design).indexOf(text)
            assertTrue(position >= 0)
            menu.performItemClick(menu, position, position.toLong())
        }
        ShadowLooper.idleMainLooper()
    }

    private fun viewModel(fragment: HomeFragment) = ViewModelProvider(fragment)[HomeViewModel::class.java]

    @Test
    fun addFromQuickAccessOpensTheAppAndRemovalLeavesTheFoldersAlone() {
        val fragment = launch("classic")
        val music = application.getString(BuiltInApp.MUSIC.labelRes)
        assertFalse(music in tileNames())
        val header = controller.get().findViewById<View>(R.id.quickAccessTitle)
        assertTrue("Quick access must offer app selection directly", header.performClick())
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog()
        val rows = dialog.findViewById<ViewGroup>(R.id.rows)
        val titles = rows.children.map { it.findViewById<TextView>(R.id.title).text.toString() }.toList()
        assertTrue(titles.containsAll(BuiltInApp.available.map { application.getString(it.labelRes) }))
        val row = rows.getChildAt(titles.indexOf(music))
        assertTrue(row.findViewById<View>(R.id.toggleRow).performClick())
        dialog.dismiss()
        tileNamed(music).performClick()
        assertEquals(MusicLauncherActivity::class.java.name, shadowOf(application).nextStartedActivity.component!!.className)
        longPress(music, "classic")
        assertEquals(listOf(R.string.apps_open, R.string.home_quick_access_remove).map(application::getString), menuTitles("classic"))
        clickMenu("classic", R.string.home_quick_access_remove)
        idleMainUntil { music !in tileNames() }
        assertTrue("Projects" in tileNames())
        val model = viewModel(fragment)
        model.undoQuickAccessRemoval(model.quickAccessRemoval.value!!.undo)
        tileNamed(music)
    }

    @Test
    fun longPressShowsTheRightActionsForBookmarkAndStandardFolderInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            launch(design)
            longPress(downloadTitle, design)
            assertEquals(
                listOf(R.string.apps_open, R.string.file_list_breadcrumb_action_open_in_new_task,
                    R.string.home_quick_access_remove).map(application::getString),
                menuTitles(design)
            )
            if (design == "classic") shadowOf(application).latestPopupWindow.dismiss()
            else ShadowDialog.getLatestDialog().dismiss()

            longPress("Projects", design)
            assertEquals(
                listOf(R.string.apps_open, R.string.file_list_breadcrumb_action_open_in_new_task,
                    R.string.rename, R.string.home_quick_access_remove).map(application::getString),
                menuTitles(design)
            )
            controller.pause().stop().destroy()
        }
    }

    private fun assertNewWindow(folder: File) {
        val intent = shadowOf(application).nextStartedActivity
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        assertEquals(Paths.get(folder.path), intent.extraPath)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0)
        assertTrue(FileListOrigin.admit(intent).second)
    }

    @Test
    fun bothKindsOfTileOpenANewFolderWindowWithTheFileSwitchOff() {
        launch("golden")
        for ((title, folder) in listOf(downloadTitle to File(external, "Download"), "Projects" to projectsDir)) {
            longPress(title, "golden")
            clickMenu("golden", R.string.file_list_breadcrumb_action_open_in_new_task)
            assertNewWindow(folder)
        }
    }

    @Test
    fun drawerOffersANewWindowAndKeepsBothFormerLongPressActions() {
        val home = launch("classic")
        val listener = home.childFragmentManager.findFragmentById(R.id.navigationFragment) as NavigationFragment
        val newWindow = R.string.file_list_breadcrumb_action_open_in_new_task
        // Robolectric gives public directories and the external storage root different parents.
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        for ((title, previous, target) in listOf(
            Triple("Projects", R.string.edit, EditBookmarkDirectoryDialogActivity::class.java),
            Triple(downloadTitle, R.string.settings_standard_directories_title, StandardDirectoryListActivity::class.java)
        )) {
            val item = navigationItems.filterNotNull().single { it.getTitle(application) == title }
            fun showMenu() {
                assertTrue(item.onLongClick(tileNamed(title), listener))
                ShadowLooper.idleMainLooper()
                assertEquals(listOf(newWindow, previous).map(application::getString), menuTitles("classic"))
            }
            showMenu()
            clickMenu("classic", newWindow)
            assertNewWindow(if (title == downloadTitle) downloads else projectsDir)
            showMenu()
            clickMenu("classic", previous)
            assertEquals(target.name, shadowOf(application).nextStartedActivity.component!!.className)
        }
    }

    @Test
    fun removingATileUpdatesSettingsLeavesTheDirectoryOnDiskAndUndoRestoresIt() {
        val fragment = launch("classic")
        val vm = viewModel(fragment)
        val before = tiles().childCount
        assertTrue(projectsDir.isDirectory)
        longPress("Projects", "classic")
        clickMenu("classic", R.string.home_quick_access_remove)
        idleMainUntil { tiles().childCount == before - 1 }
        assertTrue(Settings.BOOKMARK_DIRECTORIES.valueCompat.isEmpty())
        assertTrue(projectsDir.isDirectory)
        val saved = vm.quickAccessRemoval.value!!
        vm.undoQuickAccessRemoval(saved.undo)
        idleMainUntil { "Projects" in tileNames() }
        assertEquals(before, tiles().childCount)
        assertEquals("Projects", Settings.BOOKMARK_DIRECTORIES.valueCompat.single().name)
        assertEquals(null, vm.quickAccessRemoval.value)
    }

    @Test
    fun renameOpensTheBookmarkEditorForThatEntry() {
        launch("classic")
        longPress("Projects", "classic")
        clickMenu("classic", R.string.rename)
        val intent = shadowOf(application).nextStartedActivity
        assertEquals(EditBookmarkDirectoryDialogActivity::class.java.name, intent.component!!.className)
    }

    @Test
    fun removalOfferSurvivesRotationLikeTheRecentFileUndo() {
        val fragment = launch("classic")
        val vm = viewModel(fragment)
        longPress(downloadTitle, "classic")
        clickMenu("classic", R.string.home_quick_access_remove)
        val saved = vm.quickAccessRemoval.value!!
        assertNotNull(saved)
        controller.recreate()
        val newFragment = controller.get().supportFragmentManager.fragments.filterIsInstance<HomeFragment>().single()
        org.junit.Assert.assertSame("the view model is kept", vm, viewModel(newFragment))
        assertEquals(saved, viewModel(newFragment).quickAccessRemoval.value)
        assertFalse(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
        viewModel(newFragment).undoQuickAccessRemoval(saved.undo)
        assertTrue(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
    }

    @Test
    fun dismissingASecondRemovalShowsTheFirstOfferAgain() {
        val fragment = launch("classic")
        val vm = viewModel(fragment)
        longPress(downloadTitle, "classic")
        clickMenu("classic", R.string.home_quick_access_remove)
        val first = vm.quickAccessRemoval.value!!
        longPress("Projects", "classic")
        clickMenu("classic", R.string.home_quick_access_remove)
        val second = vm.quickAccessRemoval.value!!
        assertTrue(first.undo !== second.undo)
        assertEquals("Projects", second.name)
        vm.dismissQuickAccessRemoval(second.undo)
        assertEquals(first, vm.quickAccessRemoval.value)
        assertFalse(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
        assertTrue(Settings.BOOKMARK_DIRECTORIES.valueCompat.isEmpty())
        vm.undoQuickAccessRemoval(first.undo)
        assertTrue(Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.first { it.id == "Download" }.isEnabled)
        assertEquals(null, vm.quickAccessRemoval.value)
    }
}