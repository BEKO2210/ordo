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
    fun aNewAppIsAddedOnceToAChoiceMadeBeforeIt() {
        useRobolectricApplication()
        Settings.NAVIGATION_APPS.putValue(setOf("MUSIC", "IMAGES"))
        showNewAppsInMenu()
        assertEquals("video was taken out", setOf("MUSIC", "IMAGES", "TEXT"), Settings.NAVIGATION_APPS.valueCompat)
        Settings.NAVIGATION_APPS.putValue(setOf("MUSIC"))
        showNewAppsInMenu()
        assertEquals("and so is text now", setOf("MUSIC"), Settings.NAVIGATION_APPS.valueCompat)
    }
}
