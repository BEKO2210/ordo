/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CompoundButton
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeDialogBinding
import me.zhanghai.android.files.databinding.HomeCustomizeRowBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.isMaterial3Theme
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.valueCompat

/**
 * "Customise home screen" (#491): the sections in their order, each to show or hide and to move up or down. Every
 * change is stored at once and the home screen behind follows, so the settings are the dialog's only state.
 */
class HomeCustomizeDialogFragment : AppCompatDialogFragment() {
    private lateinit var rows: LinearLayout

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val binding = HomeCustomizeDialogBinding.inflate(LayoutInflater.from(builder.context))
        rows = binding.rows
        homeSectionOrder(Settings.HOME_SECTION_ORDER.valueCompat).forEach(::addRow)
        updateMoveButtons()
        binding.tilesButton.setOnClickListener { HomeTilesDialogFragment().show(this) }
        return builder
            .setTitle(R.string.home_customize_title)
            .setView(binding.root)
            .setPositiveButton(R.string.backup_done_action, null)
            .create()
    }

    private fun addRow(section: HomeSection) {
        val context = rows.context
        val inflater = LayoutInflater.from(context)
        val row = HomeCustomizeRowBinding.inflate(inflater, rows, true)
        val title = getString(section.titleRes)
        row.root.tag = section
        row.icon.setTintedCircleIconColor(
            section.iconRes, context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        )
        row.title.text = title
        inflater.inflate(
            if (context.isMaterial3Theme) {
                R.layout.switch_preference_compat_widget_material3
            } else {
                R.layout.switch_preference_compat_widget
            },
            row.switchFrame
        )
        val switch = row.switchFrame.findViewById<CompoundButton>(R.id.switchWidget)
        // The four switches share one id: restored after a rotation, all would show the last one's state.
        switch.isSaveEnabled = false
        switch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        switch.isChecked = section.isShown
        // The row is the control and reads as "Storage, shown"; its switch only shows the state.
        ViewCompat.setAccessibilityDelegate(row.toggleRow, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.isCheckable = true
                info.isChecked = switch.isChecked
                info.stateDescription = getString(
                    if (switch.isChecked) R.string.home_customize_shown else R.string.home_customize_hidden
                )
            }
        })
        row.toggleRow.setOnClickListener {
            switch.toggle()
            setShown(section, switch.isChecked)
        }
        row.upButton.contentDescription = getString(R.string.home_customize_move_up, title)
        row.downButton.contentDescription = getString(R.string.home_customize_move_down, title)
        row.upButton.setOnClickListener { move(row, -1) }
        row.downButton.setOnClickListener { move(row, 1) }
    }

    private fun setShown(section: HomeSection, shown: Boolean) {
        when (section) {
            HomeSection.RECENT -> Settings.HOME_RECENT_VIEW.putValue(
                if (shown) getString(R.string.pref_default_value_home_recent_view) else HomeFragment.RECENT_VIEW_HIDDEN
            )
            HomeSection.QUICK_ACCESS -> Settings.HOME_SHOW_QUICK_ACCESS.putValue(shown)
            else -> Settings.HOME_HIDDEN_SECTIONS.putValue(
                Settings.HOME_HIDDEN_SECTIONS.valueCompat.let { if (shown) it - section.id else it + section.id }
            )
        }
    }

    private fun move(row: HomeCustomizeRowBinding, by: Int) {
        val to = rows.indexOfChild(row.root) + by
        rows.removeView(row.root)
        rows.addView(row.root, to)
        Settings.HOME_SECTION_ORDER.putValue(rows.children.joinToString(",") { (it.tag as HomeSection).id })
        updateMoveButtons()
        // Taking the row out dropped the focus: back to the button that was pressed, at an end to the other one.
        val pressed = if (by < 0) row.upButton else row.downButton
        val button = if (pressed.isEnabled) pressed else if (by < 0) row.downButton else row.upButton
        button.requestFocus()
        button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        rows.announceForAccessibility(
            getString(R.string.home_customize_moved, row.title.text, to + 1, rows.childCount)
        )
    }

    private fun updateMoveButtons() {
        rows.children.forEachIndexed { index, view ->
            val row = HomeCustomizeRowBinding.bind(view)
            for ((button, enabled) in listOf(row.upButton to (index > 0), row.downButton to (index < rows.childCount - 1))) {
                button.isEnabled = enabled
                button.alpha = if (enabled) 1f else DISABLED_ALPHA
            }
        }
    }

    private companion object {
        const val DISABLED_ALPHA = 0.38f
    }
}

/** Recent files and quick access keep the settings they always had; the other sections are listed when hidden. */
internal val HomeSection.isShown: Boolean
    get() = when (this) {
        HomeSection.RECENT -> Settings.HOME_RECENT_VIEW.valueCompat != HomeFragment.RECENT_VIEW_HIDDEN
        HomeSection.QUICK_ACCESS -> Settings.HOME_SHOW_QUICK_ACCESS.valueCompat
        else -> id !in Settings.HOME_HIDDEN_SECTIONS.valueCompat
    }
