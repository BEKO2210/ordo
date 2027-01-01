/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.switchmaterial.SwitchMaterial
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeRowBinding
import me.zhanghai.android.files.databinding.HomeTileChoiceRowBinding
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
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
import org.robolectric.shadows.ShadowToast

/** "Customise home screen" and its tile choice: what is tapped is stored at once, in the setting it belongs to. */
@RunWith(RobolectricTestRunner::class)
class HomeCustomizeDialogFragmentTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity: AppCompatActivity
        get() = controller.get()

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetHomeSettings()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized && !activity.isDestroyed) controller.pause().stop().destroy()
        resetHomeSettings()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // The tile choice opened from the dialog is its child.
    private fun fragments(manager: FragmentManager): List<Fragment> =
        manager.fragments.flatMap { listOf(it) + fragments(it.childFragmentManager) }

    private inline fun <reified T : DialogFragment> dialog(): AlertDialog =
        fragments(activity.supportFragmentManager).filterIsInstance<T>().single().dialog as AlertDialog

    private fun show(fragment: DialogFragment, theme: Int = R.style.Theme_MaterialFiles_Material3) {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.setTheme(theme)
        controller.setup()
        fragment.show(activity.supportFragmentManager, null)
        idle()
    }

    private fun rows(): List<HomeCustomizeRowBinding> =
        dialog<HomeCustomizeDialogFragment>().findViewById<LinearLayout>(R.id.rows)!!.children
            .map(HomeCustomizeRowBinding::bind).toList()

    private fun HomeCustomizeRowBinding.switch(): CompoundButton = switchFrame.findViewById(R.id.switchWidget)

    private fun titles(): List<String> = rows().map { it.title.text.toString() }

    private fun string(id: Int, vararg args: Any): String = activity.getString(id, *args)

    @Test
    fun rowsStandInTheStoredOrderEachWithItsSign() {
        Settings.HOME_SECTION_ORDER.putValue("storage,recent")
        show(HomeCustomizeDialogFragment())

        assertEquals(
            listOf(R.string.home_storage, R.string.home_recent, R.string.home_categories, R.string.home_quick_access)
                .map { string(it) },
            titles()
        )
        for (row in rows()) {
            assertTrue(row.title.text.toString(), row.icon.drawable != null && row.icon.background != null)
        }
    }

    @Test
    fun moveButtonsNameTheirSectionAreLargeEnoughAndStopAtTheEnds() {
        show(HomeCustomizeDialogFragment())
        val rows = rows()
        val target = (48 * activity.resources.displayMetrics.density).toInt()

        rows.forEachIndexed { index, row ->
            val title = row.title.text.toString()
            assertEquals(string(R.string.home_customize_move_up, title), row.upButton.contentDescription.toString())
            assertEquals(string(R.string.home_customize_move_down, title), row.downButton.contentDescription.toString())
            assertEquals(title, index > 0, row.upButton.isEnabled)
            assertEquals(title, index < rows.lastIndex, row.downButton.isEnabled)
            for (button in listOf(row.upButton, row.downButton)) {
                assertEquals(title, listOf(target, target), listOf(button.layoutParams.width, button.layoutParams.height))
            }
            assertTrue(title, row.toggleRow.minimumHeight >= target)
        }
    }

    @Test
    fun movingARowStoresTheNewOrder() {
        show(HomeCustomizeDialogFragment())

        // Storage first, as in the issue: up twice.
        rows()[2].upButton.performClick()
        assertEquals("recent,storage,categories,quick_access", Settings.HOME_SECTION_ORDER.valueCompat)
        rows()[1].upButton.performClick()
        assertEquals("storage,recent,categories,quick_access", Settings.HOME_SECTION_ORDER.valueCompat)

        assertEquals(string(R.string.home_storage), titles().first())
        assertFalse(rows()[0].upButton.isEnabled)
        assertTrue(rows()[0].downButton.isEnabled)
        assertTrue(rows()[1].upButton.isEnabled)

        rows()[2].downButton.performClick()
        assertEquals("storage,recent,quick_access,categories", Settings.HOME_SECTION_ORDER.valueCompat)
        assertFalse(rows()[3].downButton.isEnabled)
        assertTrue(rows()[2].downButton.isEnabled)
    }

    @Test
    fun switchesWriteTheSettingOfTheirSection() {
        // Coming back from hidden, recent files take the default view, not the last one.
        Settings.HOME_RECENT_VIEW.putValue("grid")
        show(HomeCustomizeDialogFragment())
        val (recent, categories, storage, quickAccess) = rows()
        assertTrue(rows().all { it.switch() is MaterialSwitch && it.switch().isChecked })

        recent.toggleRow.performClick()
        assertEquals("hidden", Settings.HOME_RECENT_VIEW.valueCompat)
        assertFalse(recent.switch().isChecked)
        recent.toggleRow.performClick()
        assertEquals(string(R.string.pref_default_value_home_recent_view), Settings.HOME_RECENT_VIEW.valueCompat)

        quickAccess.toggleRow.performClick()
        assertFalse(Settings.HOME_SHOW_QUICK_ACCESS.valueCompat)

        categories.toggleRow.performClick()
        assertEquals(setOf("categories"), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
        storage.toggleRow.performClick()
        assertEquals(setOf("categories", "storage"), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
        categories.toggleRow.performClick()
        assertEquals(setOf("storage"), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
        // The settings the two older sections always had are all that says whether they show.
        assertEquals("row", Settings.HOME_RECENT_VIEW.valueCompat)
        assertFalse(Settings.HOME_SHOW_QUICK_ACCESS.valueCompat)
    }

    @Test
    fun aRowReadsAsItsSectionAndWhetherItShows() {
        Settings.HOME_HIDDEN_SECTIONS.putValue(setOf("storage"))
        show(HomeCustomizeDialogFragment())

        fun state(row: HomeCustomizeRowBinding) =
            AccessibilityNodeInfoCompat.wrap(row.toggleRow.createAccessibilityNodeInfo())
        val (recent, _, storage) = rows()
        assertTrue(state(recent).isCheckable && state(recent).isChecked)
        assertEquals(string(R.string.home_customize_shown), state(recent).stateDescription.toString())
        assertFalse(state(storage).isChecked)
        assertEquals(string(R.string.home_customize_hidden), state(storage).stateDescription.toString())
        // Only the row speaks: the switch inside would repeat it as "on" or "off".
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, storage.switch().importantForAccessibility)
    }

    @Test
    fun theDialogWorksWithoutMaterial3() {
        show(HomeCustomizeDialogFragment(), R.style.Theme_MaterialFiles)

        assertTrue(rows().all { it.switch() is SwitchMaterial })
        rows()[1].toggleRow.performClick()
        assertEquals(setOf("categories"), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
    }

    @Test
    fun aRotationKeepsTheDialogAndEverySwitchItsOwnState() {
        Settings.HOME_SECTION_ORDER.putValue("storage,recent,categories,quick_access")
        Settings.HOME_SHOW_QUICK_ACCESS.putValue(false)
        show(HomeCustomizeDialogFragment())
        rows()[2].toggleRow.performClick()

        controller.recreate()
        idle()

        assertEquals(string(R.string.home_storage), titles().first())
        assertEquals(listOf(true, true, false, false), rows().map { it.switch().isChecked })
        assertEquals(setOf("categories"), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
        assertFalse(Settings.HOME_SHOW_QUICK_ACCESS.valueCompat)
        assertEquals("row", Settings.HOME_RECENT_VIEW.valueCompat)
    }

    @Test
    fun aLineSaysWhatTheControlsDoAndTheButtonWhatItOpens() {
        show(HomeCustomizeDialogFragment())
        val dialog = dialog<HomeCustomizeDialogFragment>()

        assertEquals(string(R.string.home_customize_hint), dialog.findViewById<TextView>(R.id.subtitleText)!!.contentDescription.toString())
        val button = dialog.findViewById<MaterialButton>(R.id.tilesButton)!!
        assertEquals(string(R.string.home_customize_tiles_button), button.text.toString())
        assertTrue(button.isVisible && button.icon != null)
    }

    @Test
    fun theArrowsAreTonalIconButtonsInBothThemes() {
        for (theme in listOf(R.style.Theme_MaterialFiles_Material3, R.style.Theme_MaterialFiles)) {
            show(HomeCustomizeDialogFragment(), theme)
            val (first, second) = rows()
            for (button in listOf(first.upButton, first.downButton, second.upButton)) {
                assertTrue(button.icon != null && button.text.isEmpty())
                // A container of its own colour, and another one where the button is off.
                val container = button.backgroundTintList!!
                val enabled = container.getColorForState(intArrayOf(android.R.attr.state_enabled), 0)
                val disabled = container.getColorForState(intArrayOf(-android.R.attr.state_enabled), 0)
                assertTrue(Color.alpha(enabled) > 0 && enabled != disabled)
            }
            assertFalse(first.upButton.isEnabled)
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun resetBringsBackTheDefaultHomeScreenAndStaysOpen() {
        Settings.HOME_SECTION_ORDER.putValue("storage,quick_access,recent,categories")
        Settings.HOME_HIDDEN_SECTIONS.putValue(setOf("categories", "storage"))
        Settings.HOME_RECENT_VIEW.putValue("hidden")
        Settings.HOME_SHOW_QUICK_ACCESS.putValue(false)
        Settings.HOME_HIDDEN_TILES.putValue(setOf("VIDEOS", "VAULT"))
        Settings.HOME_EXTRA_TILES.putValue(setOf("FTP"))
        show(HomeCustomizeDialogFragment())
        val dialog = dialog<HomeCustomizeDialogFragment>()
        val reset = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        assertEquals(string(R.string.reset), reset.text.toString())

        reset.performClick()
        idle()

        assertEquals(string(R.string.pref_default_value_home_section_order), Settings.HOME_SECTION_ORDER.valueCompat)
        assertEquals(emptySet<String>(), Settings.HOME_HIDDEN_SECTIONS.valueCompat)
        assertEquals(string(R.string.pref_default_value_home_recent_view), Settings.HOME_RECENT_VIEW.valueCompat)
        assertTrue(Settings.HOME_SHOW_QUICK_ACCESS.valueCompat)
        assertEquals(emptySet<String>(), Settings.HOME_HIDDEN_TILES.valueCompat)
        assertEquals(emptySet<String>(), Settings.HOME_EXTRA_TILES.valueCompat)
        // The rows show it at once.
        assertTrue(dialog.isShowing)
        assertEquals(HomeSection.entries.map { string(it.titleRes) }, titles())
        assertTrue(rows().all { it.switch().isChecked })
        assertFalse(rows().first().upButton.isEnabled)
        assertEquals(string(R.string.home_customize_reset_done), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun resetLeavesAShownSectionItsView() {
        Settings.HOME_RECENT_VIEW.putValue("grid")
        show(HomeCustomizeDialogFragment())

        dialog<HomeCustomizeDialogFragment>().getButton(AlertDialog.BUTTON_NEUTRAL).performClick()

        assertEquals("grid", Settings.HOME_RECENT_VIEW.valueCompat)
    }

    @Test
    fun appChoiceOrdersAppsWithBookmarksAndResetRestoresTheOriginalList() {
        val folder = me.zhanghai.android.files.navigation.BookmarkDirectory("Projects", java8.nio.file.Paths.get("/Projects"))
        val previous = Settings.BOOKMARK_DIRECTORIES.valueCompat
        try {
            Settings.BOOKMARK_DIRECTORIES.putValue(listOf(folder))
            val parent = HomeCustomizeDialogFragment()
            show(parent)
            val dialog = dialog<HomeCustomizeDialogFragment>()
            dialog.findViewById<View>(R.id.quickAccessButton)!!.performClick()
            idle()
            val choices = (parent.childFragmentManager.fragments.single() as DialogFragment).requireDialog()
            val entries = choices.findViewById<LinearLayout>(R.id.rows).children.map(HomeCustomizeRowBinding::bind).toList()
            val pdf = entries.single { it.title.text == string(R.string.launcher_pdf_label) }
            pdf.toggleRow.performClick()
            assertEquals(listOf("PDF", folder.id.toString()), quickAccessOrder)
            pdf.downButton.performClick()
            assertEquals(listOf(folder.id.toString(), "PDF"), quickAccessOrder)
            choices.dismiss()
            idle()
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
            assertTrue(quickAccessOrder.isEmpty())
            assertEquals(listOf(folder), Settings.BOOKMARK_DIRECTORIES.valueCompat)
        } finally {
            Settings.BOOKMARK_DIRECTORIES.putValue(previous)
        }
    }

    @Test
    fun theButtonBelowOpensTheTileChoiceOnce() {
        show(HomeCustomizeDialogFragment())
        val button = dialog<HomeCustomizeDialogFragment>().findViewById<View>(R.id.tilesButton)!!

        // A double tap.
        button.performClick()
        idle()
        button.performClick()
        idle()

        assertEquals(HomeTiles.KEYS.size, tileRows().size)
    }

    private fun tileRows(): List<HomeTileChoiceRowBinding> =
        dialog<HomeTilesDialogFragment>().findViewById<LinearLayout>(R.id.rows)!!.children
            .map(HomeTileChoiceRowBinding::bind).toList()

    private fun tap(key: String) = tileRows()[HomeTiles.KEYS.indexOf(key)].root.performClick()

    private fun ticked(): List<String> = HomeTiles.KEYS.filterIndexed { index, _ -> tileRows()[index].check.isChecked }

    @Test
    fun theTileChoiceListsEveryTileOfTheHomeScreenWithItsSign() {
        Settings.HOME_HIDDEN_TILES.putValue(setOf("VIDEOS", "TRASH", "CLOUD"))
        Settings.HOME_EXTRA_TILES.putValue(setOf("ANALYSIS"))
        show(HomeTilesDialogFragment())
        val dialog = dialog<HomeTilesDialogFragment>()
        val rowHeight = (55 * activity.resources.displayMetrics.density).toInt()

        assertEquals(
            string(R.string.home_customize_tiles),
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString()
        )
        assertEquals(string(R.string.home_tiles_hint), dialog.findViewById<TextView>(R.id.subtitleText)!!.contentDescription.toString())
        assertFalse(dialog.findViewById<View>(R.id.hintInfo)!!.isVisible)
        assertFalse(dialog.findViewById<View>(R.id.tilesButton)!!.isVisible)
        // The order of the home screen: categories, screenshots, apps, trash, the tools to add, vault and cloud.
        assertEquals(
            (HomeCategory.entries.map { it.titleRes } + listOf(
                R.string.home_screenshots, R.string.navigation_apps, R.string.navigation_trash,
                R.string.navigation_ftp_server, R.string.home_tile_analysis, R.string.navigation_vault,
                R.string.home_cloud, R.string.ordo_text_title, R.string.launcher_pdf_label
            )).map { string(it) },
            tileRows().map { it.title.text.toString() }
        )
        for (row in tileRows()) {
            val name = row.title.text.toString()
            // The classic sign: the icon in its colour on a circle of that colour.
            assertTrue(name, row.icon.drawable != null && row.icon.background != null)
            assertTrue(name, row.icon.imageTintList != null && row.icon.backgroundTintList != null)
            assertTrue(name, row.root.minimumHeight >= rowHeight)
            // The box stands at the end and leaves the talking to its row.
            assertEquals(name, row.check, row.root.getChildAt(row.root.childCount - 1))
            assertEquals(name, View.IMPORTANT_FOR_ACCESSIBILITY_NO, row.check.importantForAccessibility)
            val info = AccessibilityNodeInfoCompat.wrap(row.root.createAccessibilityNodeInfo())
            assertTrue(name, info.isCheckable && info.isChecked == row.check.isChecked)
        }
        assertEquals(HomeTiles.KEYS - "VIDEOS" - "TRASH" - "FTP" - "CLOUD" - "TEXT" - "PDF", ticked())
    }

    @Test
    fun theNewDesignListsItsOwnSigns() {
        Settings.DESIGN.putValue("golden")
        show(HomeTilesDialogFragment())

        assertTrue(tileRows().all { it.icon.drawable is KindTileDrawable && it.icon.background == null })
    }

    @Test
    fun aTickIsStoredInTheSetItsTileBelongsTo() {
        show(HomeTilesDialogFragment())

        tap("FTP")
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(emptySet<String>(), Settings.HOME_HIDDEN_TILES.valueCompat)

        for (key in listOf("IMAGES", "SCREENSHOTS", "APPS", "VAULT", "CLOUD")) tap(key)
        assertEquals(setOf("IMAGES", "SCREENSHOTS", "APPS", "VAULT", "CLOUD"), Settings.HOME_HIDDEN_TILES.valueCompat)
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(HomeTiles.KEYS - "IMAGES" - "SCREENSHOTS" - "APPS" - "ANALYSIS" - "VAULT" - "CLOUD" - "TEXT" - "PDF", ticked())

        for (key in listOf("FTP", "IMAGES", "SCREENSHOTS", "VAULT", "CLOUD")) tap(key)
        assertEquals(emptySet<String>(), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(setOf("APPS"), Settings.HOME_HIDDEN_TILES.valueCompat)
    }

    @Test
    fun theLastTileStays() {
        Settings.HOME_HIDDEN_TILES.putValue((HomeTiles.KEYS - "TRASH").toSet())
        Settings.HOME_EXTRA_TILES.putValue(setOf("FTP"))
        show(HomeTilesDialogFragment())

        // With a tool on the home screen every other tile may go.
        tap("TRASH")
        assertEquals(HomeTiles.KEYS.toSet(), Settings.HOME_HIDDEN_TILES.valueCompat)

        tap("FTP")
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(listOf("FTP"), ticked())
        assertEquals(string(R.string.settings_home_tiles_keep_one), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aRotationKeepsTheTileChoiceAndEveryBoxItsOwnState() {
        Settings.HOME_HIDDEN_TILES.putValue(setOf("CLOUD"))
        show(HomeTilesDialogFragment())
        tap("IMAGES")

        controller.recreate()
        idle()

        assertEquals(HomeTiles.KEYS - "IMAGES" - "FTP" - "ANALYSIS" - "CLOUD" - "TEXT" - "PDF", ticked())
        assertEquals(setOf("IMAGES", "CLOUD"), Settings.HOME_HIDDEN_TILES.valueCompat)
    }

    @Test
    fun aNarrowPhoneGetsOneMoveButtonInsteadOfTwo() {
        // At 360 dp sign, switch and two buttons leave the name 90 dp: "Schnellzugriff" broke inside the word.
        assertFalse(hasRoomForTwoButtons(360, 1f))
        assertTrue(hasRoomForTwoButtons(384, 1f))
        assertTrue(hasRoomForTwoButtons(411, 1f))
        // Large type narrows the row just the same.
        assertFalse(hasRoomForTwoButtons(411, 1.3f))
        assertTrue(hasRoomForTwoButtons(700, 1.3f))
    }
}
