/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.app

import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An app that is new in the side menu shows up there also for who has opened the page "Built-in apps" before (Tab S9 Ultra, 30.12.2026). */
@RunWith(RobolectricTestRunner::class)
class NewMenuAppsTest {
    @Test
    fun updateKeepsExplicitTextChoicesAndSplitsTheDefaultsOnlyOnce() {
        useRobolectricApplication()
        val prefs = defaultSharedPreferences
        prefs.edit().clear().putInt("key_version_code", 72)
            .putBoolean("key_text_editor_line_numbers", true)
            .putBoolean("key_text_editor_wrap", true).commit()
        upgradeApp()
        assertEquals(true, prefs.getBoolean("key_text_editor_note_line_numbers", false))
        assertEquals(true, prefs.getBoolean("key_text_editor_code_wrap", false))
        prefs.edit().remove("key_text_editor_code_wrap").putInt("key_version_code", 72).commit()
        upgradeApp()
        assertEquals(false, prefs.contains("key_text_editor_code_wrap"))
        prefs.edit().clear().putInt("key_version_code", 71).commit()
        upgradeApp()
        assertEquals(false, prefs.contains("key_text_editor_note_line_numbers"))
        assertEquals(false, prefs.contains("key_text_editor_code_wrap"))
    }

    @Test
    fun merelyVisitingTheOldTextSettingsDoesNotOverrideTheNewDefaults() {
        useRobolectricApplication()
        val prefs = defaultSharedPreferences
        prefs.edit().clear().putInt("key_version_code", 72)
            .putBoolean("key_text_editor_line_numbers", true)
            .putBoolean("key_text_editor_wrap", true)
            .putBoolean("key_text_remember_edited", true).commit()
        upgradeApp()
        assertEquals(false, prefs.contains("key_text_editor_note_line_numbers"))
        assertEquals(false, prefs.contains("key_text_editor_code_wrap"))
    }

    @Test
    fun pdfAppearsAfterAnUpdateWithoutRestoringTextIfItWasHidden() {
        useRobolectricApplication()
        defaultSharedPreferences.edit().putStringSet("key_navigation_apps_known", setOf("MUSIC", "VIDEO", "IMAGES", "TEXT")).commit()
        Settings.NAVIGATION_APPS.putValue(setOf("VIDEO"))
        showNewAppsInMenu()
        assertEquals(setOf("VIDEO", "PDF"), Settings.NAVIGATION_APPS.valueCompat)
    }

    @Test
    fun aNewAppIsAddedOnceToAChoiceMadeBeforeIt() {
        useRobolectricApplication()
        defaultSharedPreferences.edit().remove("key_navigation_apps_known").commit()
        Settings.NAVIGATION_APPS.putValue(setOf("MUSIC", "IMAGES"))
        showNewAppsInMenu()
        assertEquals("video was taken out", setOf("MUSIC", "IMAGES", "TEXT", "PDF"), Settings.NAVIGATION_APPS.valueCompat)
        Settings.NAVIGATION_APPS.putValue(setOf("MUSIC"))
        showNewAppsInMenu()
        assertEquals("and so is text now", setOf("MUSIC"), Settings.NAVIGATION_APPS.valueCompat)
    }
}
