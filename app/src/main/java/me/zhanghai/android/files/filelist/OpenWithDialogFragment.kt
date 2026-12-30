/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeDialogBinding
import me.zhanghai.android.files.databinding.HomeTileChoiceRowBinding
import me.zhanghai.android.files.home.reportChecked
import me.zhanghai.android.files.home.setTileSign
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.showHint
import me.zhanghai.android.files.util.valueCompat

/**
 * The kinds of files Ordo has a viewer for, ticked when a tap hands them to other apps (#497). Looks like the tile
 * choice of the home screen: a line that says what a tick does, then a row per kind with its sign. A tick is stored
 * at once.
 */
class OpenWithDialogFragment : AppCompatDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val inflater = LayoutInflater.from(builder.context)
        val binding = HomeCustomizeDialogBinding.inflate(inflater)
        binding.hint.showHint(R.string.open_with_short, getString(R.string.settings_open_in_other_apps_hint))
        binding.tilesButton.isVisible = false
        val names = resources.getStringArray(R.array.settings_open_in_other_apps_entries)
        OpenWith.KINDS.forEachIndexed { index, kind ->
            val row = HomeTileChoiceRowBinding.inflate(inflater, binding.rows, true)
            row.icon.setTileSign(kind.iconRes, kind.colorRes)
            row.title.text = names[index]
            // The boxes share one id: restored after a rotation, all would show the last one's state.
            row.check.isSaveEnabled = false
            row.check.isChecked = kind.key in Settings.OPEN_IN_OTHER_APPS.valueCompat
            row.root.reportChecked(row.check)
            row.root.setOnClickListener {
                row.check.toggle()
                val others = Settings.OPEN_IN_OTHER_APPS.valueCompat
                Settings.OPEN_IN_OTHER_APPS.putValue(if (row.check.isChecked) others + kind.key else others - kind.key)
            }
        }
        return builder
            .setTitle(R.string.settings_open_in_other_apps_title)
            .setView(binding.root)
            .setPositiveButton(R.string.close, null)
            .create()
    }
}
