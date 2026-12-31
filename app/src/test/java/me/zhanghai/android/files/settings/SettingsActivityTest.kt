/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.core.content.edit
import androidx.preference.SwitchPreferenceCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.getArgsOrNull
import me.zhanghai.android.files.util.valueCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsActivityTest {
    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun separateFileWindowsAreOptInOnTheFilesPage() {
        val controller = launchPreferenceScreen(R.xml.settings_files)
        val key = controller.get().getString(R.string.pref_key_open_files_in_own_window)
        val prefs = controller.get().defaultPrefs()
        try {
            val row = hostOf(controller).findPreference<SwitchPreferenceCompat>(key)!!
            assertFalse(row.isChecked)
            assertFalse(Settings.OPEN_FILES_IN_OWN_WINDOW.valueCompat)
            row.isChecked = true
            idleMain()
            assertTrue(prefs.getBoolean(key, false))

            // Robolectric can recreate the activity's preferences while Settings keeps the sandbox's first instance.
            if (prefs !== defaultSharedPreferences) {
                defaultSharedPreferences.edit { putBoolean(key, prefs.getBoolean(key, false)) }
                idleMain()
            }
            assertTrue(Settings.OPEN_FILES_IN_OWN_WINDOW.valueCompat)
        } finally {
            prefs.edit { remove(key) }
            defaultSharedPreferences.edit { remove(key) }
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun sectionListsMatchEverySettingsPageAndOmitStandalonePages() {
        assertEquals(
            listOf(
                SettingsActivity.SECTION_APPEARANCE, SettingsActivity.SECTION_AI,
                SettingsActivity.SECTION_LAUNCHER_ICONS, SettingsActivity.SECTION_FILES,
                SettingsActivity.SECTION_STORAGE, SettingsActivity.SECTION_TRASH
            ),
            SettingsActivity.SECTIONS
        )
        assertTrue(SettingsActivity.ALL_SECTIONS.containsAll(SettingsActivity.SECTIONS))
        assertTrue(SettingsActivity.ALL_SECTIONS.contains(SettingsActivity.SECTION_MUSIC))
        assertTrue(SettingsActivity.ALL_SECTIONS.contains(SettingsActivity.SECTION_VIDEO))
        assertTrue(SettingsActivity.ALL_SECTIONS.contains(SettingsActivity.SECTION_PICTURES))
        assertFalse(SettingsActivity.SECTIONS.contains(SettingsActivity.SECTION_MUSIC))
        assertTrue(SettingsActivity.SEARCH_PAGES.contains(SettingsActivity.PAGE_FTP_SERVER))
        assertTrue(SettingsActivity.SEARCH_PAGES.contains(SettingsActivity.PAGE_STANDARD_DIRECTORIES))
    }

    @Test
    fun pageIntentPreservesSectionAndHighlight() {
        val intent = SettingsActivity.createIntent(SettingsActivity.SECTION_FILES, "hidden_files")
        val args = intent.extras!!.getArgsOrNull<SettingsActivity.Args>()!!
        assertEquals(SettingsActivity::class.java.name, intent.component!!.className)
        assertEquals(SettingsActivity.SECTION_FILES, args.section)
        assertEquals("hidden_files", args.highlight)

        val noHighlight = SettingsActivity.createIntent(SettingsActivity.SECTION_AI)
            .extras!!.getArgsOrNull<SettingsActivity.Args>()!!
        assertEquals(SettingsActivity.SECTION_AI, noHighlight.section)
        assertNull(noHighlight.highlight)
    }

    @Test
    fun standalonePagesRouteToTheirActivitiesAndKeepHighlightsWhereSupported() {
        val ftpIntent = SettingsActivity.createIntent(SettingsActivity.PAGE_FTP_SERVER, "anonymous_login")
        assertEquals(FtpServerActivity::class.java.name, ftpIntent.component!!.className)
        assertEquals("anonymous_login", ftpIntent.getStringExtra(FtpServerActivity.EXTRA_HIGHLIGHT))

        val directoriesIntent = SettingsActivity.createIntent(
            SettingsActivity.PAGE_STANDARD_DIRECTORIES, "Download"
        )
        assertEquals(StandardDirectoryListActivity::class.java.name, directoriesIntent.component!!.className)
        assertEquals("Download", directoriesIntent.getStringExtra(StandardDirectoryListActivity.EXTRA_HIGHLIGHT))
    }

    @Test
    fun pageResourcesAndTitlesHaveAnOverviewFallback() {
        assertEquals(me.zhanghai.android.files.R.xml.settings, SettingsActivity.xmlRes(null))
        assertEquals(me.zhanghai.android.files.R.xml.settings, SettingsActivity.xmlRes("unknown"))
        assertEquals(me.zhanghai.android.files.R.string.settings_title, SettingsActivity.titleRes(null))
        assertEquals(me.zhanghai.android.files.R.string.settings_title, SettingsActivity.titleRes("unknown"))
        assertEquals(
            me.zhanghai.android.files.R.string.settings_standard_directories_title,
            SettingsActivity.titleRes(SettingsActivity.PAGE_STANDARD_DIRECTORIES)
        )
        assertTrue(SettingsActivity.ALL_SECTIONS.all { SettingsActivity.xmlRes(it) != 0 })
    }
}
