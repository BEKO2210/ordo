/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.descendants
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import me.zhanghai.android.files.R
import me.zhanghai.android.files.home.HomeCustomizeDialogFragment
import me.zhanghai.android.files.home.HomeTilesDialogFragment
import me.zhanghai.android.files.home.OnboardingActivity
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.getArgsOrNull
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class SettingsFragmentTest {
    private lateinit var controller: ActivityController<SettingsActivity>
    private val activity: SettingsActivity
        get() = controller.get()

    @Before
    fun setUp() = useRobolectricApplication()

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
    }

    @Test
    fun overviewListsItsSettingsSectionsAndStandaloneLinks() {
        launch(null)
        val screen = preferenceFragment().preferenceScreen
        val keys = screen.keysRecursively()
        SettingsActivity.SECTIONS.forEach { key ->
            assertTrue(screen.findPreference<Preference>("section_$key") is SettingsCategoryPreference)
        }

        assertEquals(
            SettingsActivity.SECTIONS.map { "section_$it" } +
                listOf("link_backup", "link_ftp_server", "link_rate", "link_share", "link_feedback", "link_legal",
                    "link_about"),
            keys.filter { it.startsWith("section_") || it.startsWith("link_") }
        )
        assertNull(screen.findPreference<Preference>("section_music"))
        assertNull(screen.findPreference<Preference>("section_video"))
    }

    @Test
    fun tappingOverviewSectionOpensItsSettingsPageWithTheSectionArgument() {
        launch(null)
        preferenceFragment().preferenceScreen.findPreference<Preference>("section_files")!!.performClick()

        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(SettingsActivity::class.java.name, intent.component!!.className)
        assertEquals(
            SettingsActivity.SECTION_FILES,
            intent.extras!!.getArgsOrNull<SettingsActivity.Args>()!!.section
        )
    }

    @Test
    fun anUnknownSectionFallsBackToTheOverview() {
        launch("old_section_name")

        assertNull(activity.section)
        assertNotNull(preferenceFragment().preferenceScreen.findPreference<Preference>("section_appearance"))
    }

    @Test
    fun launcherSectionBuildsStyleSwitchesAndColorsFromAvailableApps() {
        launch(SettingsActivity.SECTION_LAUNCHER_ICONS)
        val fragment = preferenceFragment() as LauncherIconsPreferenceFragment
        val screen = fragment.preferenceScreen

        assertTrue(screen.findPreference<Preference>("launcher_icon_style") is IconStylePreference)
        BuiltInApp.available.forEach { app ->
            val preference = screen.findPreference<Preference>(
                "${LauncherIconsPreferenceFragment.KEY_PREFIX}${app.name.lowercase()}"
            )
            assertNotNull(preference)
            assertEquals(activity.getString(app.labelRes), preference!!.title)
        }
        val homeColor = screen.findPreference<Preference>("launcher_color_home")
        assertNotNull(homeColor)
        assertEquals(activity.getString(R.string.app_name), homeColor!!.title)
        BuiltInApp.available.forEach { app ->
            assertNotNull(
                screen.findPreference<Preference>(
                    "launcher_color_${app.aliasPrefix!!.substringAfterLast('.').lowercase()}"
                )
            )
        }
        assertTrue(screen.findPreference<Preference>("launcher_icons_info") is LauncherIconsHeaderPreference)
        assertEquals(null, screen.findPreference<SoonAppsPreference>("launcher_soon"))
    }

    @Test
    fun blackNightModeToggleWritesTheSharedSetting() {
        launch(SettingsActivity.SECTION_APPEARANCE)
        val preference = preferenceFragment().preferenceScreen
            .findPreference<BlackNightModePreference>(activity.getString(R.string.pref_key_black_night_mode))!!
        val original = preference.isChecked
        // The Settings singleton keeps the preferences of the first test's application; read the screen's own.
        val stored = { preference.sharedPreferences!!.getBoolean(preference.key, !original) }
        try {
            preference.isChecked = !original
            assertEquals(!original, stored())
            preference.isChecked = original
            assertEquals(original, stored())
        } finally {
            preference.isChecked = original
        }
    }

    @Test
    fun pdfSettingsHaveTheirOwnAccentAndReadingSwitches() {
        launch(SettingsActivity.SECTION_PDF)
        val screen = preferenceFragment().preferenceScreen
        assertEquals(Settings.PDF_ACCENT, activity.appAccent)
        assertEquals(Settings.PDF_ACCENT_CUSTOM_COLOR, Settings.customColorOf(Settings.PDF_ACCENT))
        for (key in listOf(R.string.pref_key_pdf_accent, R.string.pref_key_pdf_accent_custom_color,
            R.string.pref_key_pdf_view, R.string.pref_key_pdf_remember, R.string.pref_key_pdf_previews, R.string.pref_key_pdf_continuous,
            R.string.pref_key_pdf_dark_pages)) {
            assertNotNull(screen.findPreference<Preference>(activity.getString(key)))
        }
    }

    @Test
    fun pdfReadingPreferencesUseTheSamePictureChoices() {
        Settings.PDF_DARK_PAGES.putValue(false)
        Settings.PDF_CONTINUOUS.putValue(false)
        launch(SettingsActivity.SECTION_PDF)
        val screen = preferenceFragment().preferenceScreen
        assertEquals(3, screen.preferenceCount)
        for ((key, title, pick) in listOf(
            Triple(R.string.pref_key_pdf_dark_pages, R.string.pdf_tool_paper, R.string.pdf_viewer_dark),
            Triple(R.string.pref_key_pdf_continuous, R.string.pdf_tool_turn, R.string.pdf_tool_continuous)
        )) {
            val preference = screen.findPreference<Preference>(activity.getString(key))!!
            assertEquals(activity.getString(title), preference.title)
            preference.performClick()
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            val views = (dialog.window!!.decorView as ViewGroup).descendants
            assertEquals(2, views.filterIsInstance<me.zhanghai.android.files.viewer.pdf.PdfExample>().count())
            val label = views.filterIsInstance<TextView>().first { it.text == activity.getString(pick) }
            generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }.performClick()
            assertEquals(activity.getString(pick), preference.summary)
            assertFalse(dialog.isShowing)
        }
        assertTrue(Settings.PDF_DARK_PAGES.valueCompat && Settings.PDF_CONTINUOUS.valueCompat)
        Settings.PDF_DARK_PAGES.putValue(false)
        Settings.PDF_CONTINUOUS.putValue(false)
    }

    @Test
    fun musicPageShowsItsPreviewAndUsesTheMusicAccentSetting() {
        launch(SettingsActivity.SECTION_MUSIC)
        val preference = preferenceFragment().preferenceScreen
            .findPreference<MusicLookPreviewPreference>("music_preview")!!

        assertFalse(preference.isSelectable)
        assertFalse(preference.isPersistent)
        assertEquals(Settings.MUSIC_ACCENT, activity.appAccent)
    }

    @Test
    fun appearanceOpensTheDialogsOfTheHomeScreenAndCountsItsTiles() {
        Settings.HOME_HIDDEN_TILES.putValue(setOf("VIDEOS"))
        Settings.HOME_EXTRA_TILES.putValue(setOf("FTP"))
        try {
            launch(SettingsActivity.SECTION_APPEARANCE)
            val fragment = preferenceFragment()
            val tiles = fragment.preferenceScreen
                .findPreference<Preference>(activity.getString(R.string.pref_key_home_hidden_tiles))!!
            assertEquals(activity.getString(R.string.settings_home_tiles_summary, 12, 16), tiles.summary.toString())
            Settings.HOME_EXTRA_TILES.putValue(emptySet())
            assertEquals(activity.getString(R.string.settings_home_tiles_summary, 11, 16), tiles.summary.toString())

            // A double tap opens each dialog once.
            val customize = fragment.preferenceScreen
                .findPreference<Preference>(activity.getString(R.string.pref_key_home_customize))!!
            for (preference in listOf(customize, customize, tiles, tiles)) {
                preference.performClick()
                fragment.childFragmentManager.executePendingTransactions()
            }

            assertEquals(
                listOf(HomeCustomizeDialogFragment::class, HomeTilesDialogFragment::class),
                fragment.childFragmentManager.fragments.map { it::class }
            )
        } finally {
            Settings.HOME_HIDDEN_TILES.putValue(emptySet())
            Settings.HOME_EXTRA_TILES.putValue(emptySet())
        }
    }

    @Test
    fun appearanceOpensTheTourAgain() {
        launch(SettingsActivity.SECTION_APPEARANCE)
        preferenceFragment().preferenceScreen.findPreference<Preference>("tour")!!.performClick()
        assertEquals(OnboardingActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
    }

    private fun launch(section: String?) {
        controller = Robolectric.buildActivity(
            SettingsActivity::class.java, SettingsActivity.createIntent(section)
        ).setup()
    }

    private fun preferenceFragment(): SettingsPreferenceFragment =
        activity.supportFragmentManager.fragments.single { it is SettingsFragment }
            .childFragmentManager.fragments.single() as SettingsPreferenceFragment

    private fun PreferenceGroup.keysRecursively(): List<String> =
        (0 until preferenceCount).flatMap { index ->
            val preference = getPreference(index)
            (listOfNotNull(preference.key) +
                if (preference is PreferenceGroup) preference.keysRecursively() else emptyList())
        }
}
