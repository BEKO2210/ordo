/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.os.Looper
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.switchmaterial.SwitchMaterial
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeRowBinding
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
        if (::controller.isInitialized) controller.pause().stop().destroy()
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
                assertTrue(title, button.layoutParams.width >= target && button.layoutParams.height >= target)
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
    fun theButtonBelowOpensTheTileChoice() {
        show(HomeCustomizeDialogFragment())

        dialog<HomeCustomizeDialogFragment>().findViewById<View>(R.id.tilesButton)!!.performClick()
        idle()

        assertEquals(HomeTiles.KEYS.size + HomeTiles.EXTRA_KEYS.size, dialog<HomeTilesDialogFragment>().listView.count)
    }

    /** The tile choice with every row laid out, as on a screen tall enough for it. */
    private fun showTiles(): AlertDialog {
        show(HomeTilesDialogFragment())
        return dialog<HomeTilesDialogFragment>().apply {
            listView.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(10000, View.MeasureSpec.EXACTLY)
            )
            listView.layout(0, 0, 1000, 10000)
        }
    }

    private fun AlertDialog.tap(key: String) {
        val position = (HomeTiles.KEYS + HomeTiles.EXTRA_KEYS).indexOf(key)
        listView.performItemClick(listView.getChildAt(position), position, position.toLong())
    }

    private fun AlertDialog.ticked(): List<String> =
        (HomeTiles.KEYS + HomeTiles.EXTRA_KEYS).filterIndexed { index, _ -> listView.isItemChecked(index) }

    @Test
    fun theTileChoiceTicksWhatIsShownAndNamesEveryTile() {
        Settings.HOME_HIDDEN_TILES.putValue(setOf("VIDEOS", "TRASH"))
        Settings.HOME_EXTRA_TILES.putValue(setOf("ANALYSIS"))
        val dialog = showTiles()

        assertEquals(
            HomeCategory.entries.map { string(it.titleRes) } + listOf(
                string(R.string.navigation_apps), string(R.string.navigation_trash),
                string(R.string.navigation_ftp_server), string(R.string.navigation_analysis)
            ),
            (0 until dialog.listView.count).map { dialog.listView.adapter.getItem(it).toString() }
        )
        assertEquals(HomeTiles.KEYS - "VIDEOS" - "TRASH" + "ANALYSIS", dialog.ticked())
    }

    @Test
    fun aTickIsStoredInTheSetItsTileBelongsTo() {
        val dialog = showTiles()

        dialog.tap("FTP")
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(emptySet<String>(), Settings.HOME_HIDDEN_TILES.valueCompat)

        dialog.tap("IMAGES")
        dialog.tap("APPS")
        assertEquals(setOf("IMAGES", "APPS"), Settings.HOME_HIDDEN_TILES.valueCompat)
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)

        dialog.tap("FTP")
        dialog.tap("IMAGES")
        assertEquals(emptySet<String>(), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(setOf("APPS"), Settings.HOME_HIDDEN_TILES.valueCompat)
    }

    @Test
    fun theLastTileStays() {
        Settings.HOME_HIDDEN_TILES.putValue((HomeTiles.KEYS - "TRASH").toSet())
        Settings.HOME_EXTRA_TILES.putValue(setOf("FTP"))
        val dialog = showTiles()

        // With a tool on the home screen every other tile may go.
        dialog.tap("TRASH")
        assertEquals(HomeTiles.KEYS.toSet(), Settings.HOME_HIDDEN_TILES.valueCompat)

        dialog.tap("FTP")
        assertEquals(setOf("FTP"), Settings.HOME_EXTRA_TILES.valueCompat)
        assertEquals(listOf("FTP"), dialog.ticked())
        assertEquals(string(R.string.settings_home_tiles_keep_one), ShadowToast.getTextOfLatestToast())
    }
}
