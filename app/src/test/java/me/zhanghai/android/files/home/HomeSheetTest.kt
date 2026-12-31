/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.home

import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import com.google.android.material.card.MaterialCardView
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.testing.tapAction
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.getArgsOrNull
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w384dp-h854dp-port-450dpi")
class HomeSheetTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity get() = controller.get()
    private val more get() = activity.findViewById<TextView>(R.id.moreButton)
    private var hidden = false

    @Before fun setUp() {
        useRobolectricApplication()
        ShadowEnvironment.addExternalDir("emulated")
        resetHomeSettings()
        hidden = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
    }

    @After fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(hidden)
        resetHomeSettings()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))

    private fun launch(design: String = "golden") {
        Settings.DESIGN.putValue(design)
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, HomeFragment()).commitNow()
        showSystemBars(activity)
        settle()
        assertEquals("Mehr", more.contentDescription.toString())
    }

    private fun open(): Dialog {
        assertTrue(more.performClick())
        settle()
        return ShadowDialog.getLatestDialog().also { assertTrue(it.isShowing) }
    }

    // Frozen leaf actions of menu/home.xml before the migration, including all three submenu items.
    private fun checkActions(design: String, shot: String) {
        launch(design)
        assertEquals("Mehr", more.text.toString())
        assertEquals(0, activity.findViewById<TextView>(R.id.searchHint).layout.getEllipsisCount(0))
        saveScreenshot(activity, "home-$shot")
        val dialog = open()
        val root = dialog.window!!.decorView as ViewGroup
        saveScreenshot(activity, "home-more-$shot", dialog.window)
        val before = listOfNotNull(
            R.id.action_customize, R.id.action_refresh, R.id.action_show_quick_access, R.id.action_show_hidden_files,
            R.id.action_recent_grid, R.id.action_recent_row, R.id.action_recent_hidden,
            R.id.action_colour_world.takeIf { design == "golden" }, R.id.action_settings, R.id.action_legal
        )
        val controls = root.descendants.filter { it.isShown && it.isEnabled && it.isClickable }.map { it.id }.toList()
        assertEquals(before, controls.filter { it in before })
        assertEquals(design == "golden", R.id.action_colour_world in controls)
        assertTrue(R.id.action_design in controls)
        val cards = root.descendants.filterIsInstance<MaterialCardView>()
        assertEquals(listOf("Startseite", "Zuletzt verwendet", "Aussehen", "Ordo"), cards.map {
            it.descendants.filterIsInstance<TextView>().first().text.toString()
        }.toList())
        dialog.dismiss()
    }

    @Test fun allActionsInTheNewDesign() = checkActions("golden", "light")

    @Test @Config(qualifiers = "de-w384dp-h854dp-port-night-450dpi")
    fun allActionsInTheDark() = checkActions("golden", "dark")

    @Test fun classicKeepsItsActions() = checkActions("classic", "classic")

    @Test @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun narrowBarKeepsTheLabelForTalkBack() {
        RuntimeEnvironment.setFontScale(2f)
        launch()
        assertTrue(more.text.isEmpty())
        assertTrue(more.width >= 48 * more.resources.displayMetrics.density)
        open().dismiss()
    }

    @Test fun switchesAndPicturesReflectChangesWhenReopened() {
        launch()
        val dialog = open()
        // CompoundButton changes its state even when there is no separate OnClickListener.
        dialog.findViewById<CompoundButton>(R.id.action_show_quick_access).performClick()
        dialog.findViewById<CompoundButton>(R.id.action_show_hidden_files).performClick()
        assertFalse(Settings.HOME_SHOW_QUICK_ACCESS.valueCompat)
        assertEquals(!hidden, Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
        val choices = mapOf(R.id.action_recent_grid to "grid", R.id.action_recent_hidden to "hidden", R.id.action_recent_row to "row")
        var selected = R.id.action_recent_row
        for ((id, value) in choices) {
            val sheet = open()
            assertFalse(sheet.findViewById<CompoundButton>(R.id.action_show_quick_access).isChecked)
            assertEquals(!hidden, sheet.findViewById<CompoundButton>(R.id.action_show_hidden_files).isChecked)
            assertEquals(selected, choices.keys.single { sheet.findViewById<View>(it).isSelected })
            sheet.tapAction(id)
            assertFalse(sheet.isShowing)
            assertEquals(value, Settings.HOME_RECENT_VIEW.valueCompat)
            assertEquals(value != "hidden", activity.findViewById<View>(R.id.recentSection).isShown)
            selected = id
        }
    }

    @Test fun customiseAndColourWorldReplaceTheSheet() {
        launch()
        open().tapAction(R.id.action_customize)
        val home = activity.supportFragmentManager.findFragmentById(android.R.id.content)!!
        val customise = home.childFragmentManager.fragments.filterIsInstance<HomeCustomizeDialogFragment>().single()
        assertTrue(customise.requireDialog().isShowing)
        customise.dismissNow()
        val sheet = open()
        sheet.tapAction(R.id.action_colour_world)
        assertFalse(sheet.isShowing)
        val world = ShadowDialog.getLatestDialog()
        assertTrue(world.isShowing && world.findViewById<View>(R.id.worldTiles) != null)
        world.dismiss()
    }

    @Test fun settingsLegalAndDesignOpenTheirDestinations() {
        launch()
        open().tapAction(R.id.action_settings)
        assertEquals(SettingsActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        open().tapAction(R.id.action_legal)
        assertEquals(LegalActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        open().tapAction(R.id.action_design)
        val settings = shadowOf(activity).nextStartedActivity.extras!!.getArgsOrNull<SettingsActivity.Args>()!!
        assertEquals(SettingsActivity.SECTION_APPEARANCE, settings.section)
        assertEquals(activity.getString(R.string.pref_key_design), settings.highlight)
    }
}
