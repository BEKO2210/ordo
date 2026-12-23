/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Dialog
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat

/**
 * The tiles of the home grid, ticked when shown; opened from "Customise home screen" and from Settings > Appearance.
 * A tick is stored at once, and the last tile cannot go (#315).
 */
class HomeTilesDialogFragment : AppCompatDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val keys = HomeTiles.KEYS + HomeTiles.EXTRA_KEYS
        val checked = Settings.HOME_HIDDEN_TILES.valueCompat.let { hidden ->
            val extra = Settings.HOME_EXTRA_TILES.valueCompat
            BooleanArray(keys.size) { HomeTiles.isShown(keys[it], hidden, extra) }
        }
        return MaterialAlertDialogBuilder(requireContext(), theme)
            .setTitle(R.string.home_customize_tiles)
            .setMultiChoiceItems(R.array.settings_home_tiles_entries, checked) { dialog, which, isChecked ->
                val key = keys[which]
                var hidden = Settings.HOME_HIDDEN_TILES.valueCompat
                var extra = Settings.HOME_EXTRA_TILES.valueCompat
                // A tool is stored once it is chosen, every other tile once it is hidden.
                if (key in HomeTiles.EXTRA_KEYS) {
                    extra = if (isChecked) extra + key else extra - key
                } else {
                    hidden = if (isChecked) hidden - key else hidden + key
                }
                if (HomeTiles.canHide(hidden, extra)) {
                    Settings.HOME_HIDDEN_TILES.putValue(hidden)
                    Settings.HOME_EXTRA_TILES.putValue(extra)
                } else {
                    (dialog as AlertDialog).listView.setItemChecked(which, true)
                    showToast(R.string.settings_home_tiles_keep_one)
                }
            }
            .setPositiveButton(R.string.backup_done_action, null)
            .create()
    }
}
