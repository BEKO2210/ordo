/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeDialogBinding
import me.zhanghai.android.files.databinding.HomeTileChoiceRowBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat

/**
 * The tiles of the home screen with their signs, in its order and ticked when shown; opened from "Customise home
 * screen" and from Settings > Appearance. A tick is stored at once, and the last tile cannot go (#315).
 */
class HomeTilesDialogFragment : AppCompatDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val inflater = LayoutInflater.from(builder.context)
        val binding = HomeCustomizeDialogBinding.inflate(inflater)
        binding.hint.subtitleText.setText(R.string.home_tiles_short)
        binding.hint.subtitleText.contentDescription = getString(R.string.home_tiles_hint)
        binding.hint.hintInfo.isVisible = false
        binding.tilesButton.isVisible = false
        val hidden = Settings.HOME_HIDDEN_TILES.valueCompat
        val extra = Settings.HOME_EXTRA_TILES.valueCompat
        for (sign in HomeTiles.SIGNS) {
            val row = HomeTileChoiceRowBinding.inflate(inflater, binding.rows, true)
            row.icon.setTileSign(HomeTiles.iconRes(requireContext(), sign.key), sign.colorRes)
            row.title.setText(sign.titleRes)
            // The boxes share one id: restored after a rotation, all would show the last one's state.
            row.check.isSaveEnabled = false
            row.check.isChecked = HomeTiles.isShown(sign.key, hidden, extra)
            row.root.reportChecked(row.check)
            row.root.setOnClickListener { if (setShown(sign.key, !row.check.isChecked)) row.check.toggle() }
        }
        return builder
            .setTitle(R.string.home_customize_tiles)
            .setView(binding.root)
            .setPositiveButton(R.string.close, null)
            .create()
    }

    /** Stores the tick, unless it would take the last tile off the home screen. */
    private fun setShown(key: String, shown: Boolean): Boolean {
        var hidden = Settings.HOME_HIDDEN_TILES.valueCompat
        var extra = Settings.HOME_EXTRA_TILES.valueCompat
        // A tool is stored once it is chosen, every other tile once it is hidden.
        if (key in HomeTiles.EXTRA_KEYS) {
            extra = if (shown) extra + key else extra - key
        } else {
            hidden = if (shown) hidden - key else hidden + key
        }
        if (!HomeTiles.canHide(hidden, extra)) {
            showToast(R.string.settings_home_tiles_keep_one)
            return false
        }
        Settings.HOME_HIDDEN_TILES.putValue(hidden)
        Settings.HOME_EXTRA_TILES.putValue(extra)
        return true
    }
}
