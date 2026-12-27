/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.settings.SettingsActivity
import org.junit.Test

/** The settings in the new design, on every kind of screen. */
class SettingsLookTest : NewDesignScreens() {
    private fun SettingsActivity.list(): RecyclerView = findViewById(androidx.preference.R.id.recycler_view)

    @Test
    fun overview() = onEach { look ->
        val activity = launch<SettingsActivity>()
        shoot(activity, "settings", look, sound = false)
        activity.list().scrollBy(0, 5000)
        shoot(activity, "settings-end", look, sound = false)
    }

    @Test
    fun pages() = onEach(Look.DARK, Look.LIGHT) { look ->
        for (section in SettingsActivity.ALL_SECTIONS) {
            val activity = launch<SettingsActivity>(SettingsActivity.createIntent(section))
            shoot(activity, "settings-$section", look, sound = false)
        }
    }
}
