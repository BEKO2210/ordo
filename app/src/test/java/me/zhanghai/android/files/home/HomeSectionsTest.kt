/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment

/** The Settings singleton outlives a test: what a home test changes goes back to its default. */
internal fun resetHomeSettings() {
    Settings.DESIGN.putValue("classic")
    Settings.HOME_SECTION_ORDER.putValue(HomeSection.entries.joinToString(",") { it.id })
    Settings.HOME_HIDDEN_SECTIONS.putValue(emptySet())
    Settings.HOME_HIDDEN_TILES.putValue(emptySet())
    Settings.HOME_EXTRA_TILES.putValue(emptySet())
    Settings.HOME_QUICK_ACCESS_ORDER.putValue("")
    Settings.HOME_RECENT_VIEW.putValue("row")
    Settings.HOME_SHOW_QUICK_ACCESS.putValue(true)
}

/** The home screen in both designs: its sections in the stored order, the hidden ones gone, the chosen tools (#491). */
@RunWith(RobolectricTestRunner::class)
class HomeSectionsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity: AppCompatActivity
        get() = controller.get()

    @Before
    fun setUp() {
        useRobolectricApplication()
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        resetHomeSettings()
    }

    @After
    fun tearDown() {
        close()
        resetHomeSettings()
    }

    private fun close() {
        if (::controller.isInitialized && !activity.isDestroyed) controller.pause().stop().destroy()
    }

    /** The parent of the sections on a fresh home screen. */
    private fun launch(design: String): ViewGroup {
        close()
        Settings.DESIGN.putValue(design)
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, HomeFragment()).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return activity.findViewById<View>(R.id.recentSection).parent as ViewGroup
    }

    private fun ViewGroup.names(): List<String> = children.map { resources.getResourceEntryName(it.id) }.toList()

    private fun ViewGroup.shown(): List<String> =
        children.filter { it.isVisible }.map { resources.getResourceEntryName(it.id) }.toList() - "permissionCard"

    private fun tiles(): List<HomeTile> =
        (activity.findViewById<RecyclerView>(R.id.categoryList).adapter as TileAdapter).items

    @Test
    fun theDefaultOrderIsTheOrderOfTheSections() {
        assertEquals(
            HomeSection.entries.joinToString(",") { it.id },
            org.robolectric.RuntimeEnvironment.getApplication().getString(R.string.pref_default_value_home_section_order)
        )
    }

    @Test
    fun sectionsStandInTheStoredOrderInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            val sections = launch(design)
            assertEquals(
                design,
                listOf("permissionCard", "recentSection", "categorySection", "storageSection", "quickAccessSection"),
                sections.names()
            )

            Settings.HOME_SECTION_ORDER.putValue("storage,quick_access,recent,categories")

            // The note about missing access stays first.
            assertEquals(
                design,
                listOf("permissionCard", "storageSection", "quickAccessSection", "recentSection", "categorySection"),
                sections.names()
            )
            resetHomeSettings()
        }
    }

    @Test
    fun aStoredOrderIsThereFromTheStart() {
        Settings.HOME_SECTION_ORDER.putValue("quick_access,storage")

        assertEquals(
            listOf("permissionCard", "quickAccessSection", "storageSection", "recentSection", "categorySection"),
            launch("classic").names()
        )
    }

    @Test
    fun hiddenSectionsAreGoneInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            val sections = launch(design)
            assertEquals(4, sections.shown().size)

            Settings.HOME_HIDDEN_SECTIONS.putValue(setOf("categories"))
            assertEquals(design, listOf("recentSection", "storageSection", "quickAccessSection"), sections.shown())

            Settings.HOME_HIDDEN_SECTIONS.putValue(setOf("categories", "storage"))
            Settings.HOME_SHOW_QUICK_ACCESS.putValue(false)
            assertEquals(design, listOf("recentSection"), sections.shown())

            Settings.HOME_RECENT_VIEW.putValue("hidden")
            assertEquals(design, emptyList<String>(), sections.shown())

            Settings.HOME_HIDDEN_SECTIONS.putValue(emptySet())
            Settings.HOME_RECENT_VIEW.putValue("grid")
            assertEquals(design, listOf("recentSection", "categorySection", "storageSection"), sections.shown())
            resetHomeSettings()
        }
    }

    @Test
    fun onlyANewOrderMovesTheSections() {
        val sections = launch("classic")
        var moved = 0
        sections.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) {
                moved++
            }
            override fun onChildViewRemoved(parent: View, child: View) = Unit
        })

        // The same order written another way, and a section hidden: nothing is taken out and put back.
        Settings.HOME_SECTION_ORDER.putValue("recent,categories,storage")
        Settings.HOME_HIDDEN_SECTIONS.putValue(setOf("storage"))
        assertEquals(0, moved)

        Settings.HOME_SECTION_ORDER.putValue("categories,recent,storage")
        assertEquals(4, moved)
    }

    @Test
    fun theNewDesignKeepsItsStoragesUnderTheirTitle() {
        launch("golden")
        val storage = activity.findViewById<ViewGroup>(R.id.storageSection)

        assertEquals(listOf("storageTitle", "goldenStorages", "storageList"), storage.names())
        assertTrue(activity.findViewById<View>(R.id.goldenStorages).isVisible)
        assertFalse(activity.findViewById<View>(R.id.storageList).isVisible)
    }

    @Test
    fun theToolTilesAppearOnlyWhenChosen() {
        for (design in listOf("classic", "golden")) {
            launch(design)
            val tools = listOf(R.string.navigation_ftp_server, R.string.home_tile_analysis_short)
            assertTrue(design, tiles().none { it.titleRes in tools })

            Settings.HOME_EXTRA_TILES.putValue(setOf(HomeTiles.FTP, HomeTiles.ANALYSIS))

            assertEquals(design, tools, tiles().map { it.titleRes }.filter { it in tools })
            tiles().single { it.titleRes == R.string.navigation_ftp_server }.onClick()
            assertEquals(FtpServerActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
            val analysisTile = tiles().single { it.titleRes == R.string.home_tile_analysis_short }
            // The title is shortened to fit; TalkBack reads the name the tile choice lists.
            assertEquals(activity.getString(R.string.home_tile_analysis), analysisTile.description)
            analysisTile.onClick()
            val analysis = shadowOf(activity).nextStartedActivity
            assertEquals(AnalysisActivity::class.java.name, analysis.component!!.className)
            @Suppress("DEPRECATION")
            assertEquals(
                Environment.getExternalStorageDirectory().absolutePath,
                analysis.getStringExtra(AnalysisActivity.EXTRA_ROOT)
            )

            Settings.HOME_EXTRA_TILES.putValue(setOf(HomeTiles.ANALYSIS))
            assertEquals(
                design, listOf(R.string.home_tile_analysis_short), tiles().map { it.titleRes }.filter { it in tools }
            )
            resetHomeSettings()
        }
    }

    private fun shown(id: Int): Boolean = activity.findViewById<View>(id).isVisible

    private fun toolTitles(): List<Int> =
        tiles().map { it.titleRes }.filter { it == R.string.navigation_vault || it == R.string.home_cloud }

    @Test
    fun vaultAndCloudCanBeHiddenAsCardsInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            launch(design)
            assertTrue(design, shown(R.id.toolCards) && shown(R.id.vaultCard) && shown(R.id.cloudCard))
            assertEquals(design, emptyList<Int>(), toolTitles())

            Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.VAULT))
            assertTrue(design, shown(R.id.toolCards) && !shown(R.id.vaultCard) && shown(R.id.cloudCard))

            Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.CLOUD))
            assertTrue(design, shown(R.id.toolCards) && shown(R.id.vaultCard) && !shown(R.id.cloudCard))

            // Without both the row is gone.
            Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.VAULT, HomeTiles.CLOUD))
            assertFalse(design, shown(R.id.toolCards))
            assertEquals(design, emptyList<Int>(), toolTitles())
            resetHomeSettings()
        }
    }

    @Test
    fun vaultAndCloudCanBeHiddenAsTilesOfTheNewDesign() {
        launch("golden")
        // Ten tiles: vault and cloud join them and fill the rows of three.
        Settings.HOME_EXTRA_TILES.putValue(setOf(HomeTiles.FTP))
        assertEquals(listOf(R.string.navigation_vault, R.string.home_cloud), toolTitles())
        assertFalse(shown(R.id.toolCards))
        for (key in listOf(HomeTiles.VAULT, HomeTiles.CLOUD)) {
            val sign = HomeTiles.sign(key)
            val tile = tiles().single { it.titleRes == sign.titleRes }
            assertEquals(key, listOf(sign.iconRes, sign.colorRes), listOf(tile.iconRes, tile.colorRes))
        }

        // Eleven tiles and the vault hidden: the cloud alone fills the last row.
        Settings.HOME_EXTRA_TILES.putValue(setOf(HomeTiles.FTP, HomeTiles.ANALYSIS))
        Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.VAULT))
        assertEquals(listOf(R.string.home_cloud), toolTitles())
        assertFalse(shown(R.id.toolCards))

        Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.VAULT, HomeTiles.CLOUD))
        assertEquals(emptyList<Int>(), toolTitles())
        assertFalse(shown(R.id.toolCards))
    }

    /** No storage access in this test, so no screenshot folder: the state gets one as a reload would bring it. */
    private fun giveScreenshots() {
        val fragment = activity.supportFragmentManager.fragments.single { it is HomeFragment }
        val viewModel = ViewModelProvider(fragment)[HomeViewModel::class.java]
        @Suppress("UNCHECKED_CAST")
        val state = HomeViewModel::class.java.getDeclaredField("_state")
            .apply { isAccessible = true }.get(viewModel) as MutableLiveData<HomeState>
        state.value = state.value!!.copy(screenshotDirectory = Paths.get("/storage/emulated/0/Pictures/Screenshots"))
    }

    @Test
    fun theScreenshotTileCanBeHiddenInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            launch(design)
            giveScreenshots()
            assertEquals(design, 1, tiles().count { it.titleRes == R.string.home_screenshots })

            Settings.HOME_HIDDEN_TILES.putValue(setOf(HomeTiles.SCREENSHOTS))
            assertEquals(design, 0, tiles().count { it.titleRes == R.string.home_screenshots })

            Settings.HOME_HIDDEN_TILES.putValue(emptySet())
            assertEquals(design, 1, tiles().count { it.titleRes == R.string.home_screenshots })
            resetHomeSettings()
        }
    }
}
