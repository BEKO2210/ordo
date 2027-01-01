/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CompoundButton
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeCustomizeDialogBinding
import me.zhanghai.android.files.databinding.HomeCustomizeRowBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.showHint
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.isMaterial3Theme
import me.zhanghai.android.files.util.showOnce
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat

/**
 * "Customise home screen" (#491): the sections in their order, each to show or hide and to move up or down. Every
 * change is stored at once and the home screen behind follows, so the settings are the dialog's only state.
 */
class HomeCustomizeDialogFragment : AppCompatDialogFragment() {
    private lateinit var rows: LinearLayout
    private val isQuickAccess get() = arguments?.getBoolean("quickAccess") == true

    companion object {
        fun quickAccess() = HomeCustomizeDialogFragment().apply {
            arguments = Bundle().apply { putBoolean("quickAccess", true) }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val inflater = LayoutInflater.from(builder.context)
        val binding = HomeCustomizeDialogBinding.inflate(inflater)
        binding.hint.showHint(R.string.home_customize_short, getString(R.string.home_customize_hint))
        rows = binding.rows
        if (isQuickAccess) {
            binding.hint.root.isVisible = false
            binding.tilesButton.isVisible = false
            val order = quickAccessOrder.toSet()
            for (item in HomeRepository(requireContext()).personalQuickAccess(includeAvailable = true)) {
                val row = HomeCustomizeRowBinding.inflate(inflater, rows, true)
                row.root.tag = item.key
                row.title.text = item.name
                if (item.kind is QuickAccessKind.App) {
                    row.icon.setAppIcon(item.kind.app)
                    row.toggleRow.contentDescription = item.name
                    bindSwitch(row, item.key in order) { storeQuickAccess() }
                } else {
                    row.icon.setTintedCircleIcon(item.iconRes, quickAccessColor(item.iconRes))
                    row.toggleRow.isFocusable = false
                }
                bindMove(row, item.name)
            }
            updateMoveButtons()
            return builder.setTitle(R.string.home_quick_access).setView(binding.root)
                .setPositiveButton(R.string.close, null).create()
        }
        addRows()
        binding.quickAccessButton.isVisible = true
        binding.quickAccessButton.setOnClickListener { quickAccess().showOnce(this) }
        binding.tilesButton.setOnClickListener { HomeTilesDialogFragment().showOnce(this) }
        return builder
            .setTitle(R.string.home_customize_title)
            .setView(binding.root)
            .setPositiveButton(R.string.close, null)
            .setNeutralButton(R.string.reset, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Not in the builder: a button set there closes the dialog, and the rows should show what the reset did.
        if (!isQuickAccess) (requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { reset() }
        // A phone needs the width the dialog would leave beside itself, or the names break inside a word.
        if (resources.configuration.screenWidthDp < 600) {
            requireDialog().window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    /** The home screen as it was before anyone customised it: order, sections and tiles. */
    private fun reset() {
        Settings.HOME_QUICK_ACCESS_ORDER.putValue("")
        Settings.HOME_SECTION_ORDER.putValue(getString(R.string.pref_default_value_home_section_order))
        HomeSection.entries.forEach { if (!it.isShown) setShown(it, true) }
        Settings.HOME_HIDDEN_TILES.putValue(emptySet())
        Settings.HOME_EXTRA_TILES.putValue(emptySet())
        rows.removeAllViews()
        addRows()
        showToast(R.string.home_customize_reset_done)
    }

    private fun addRows() {
        homeSectionOrder(Settings.HOME_SECTION_ORDER.valueCompat).forEach(::addRow)
        updateMoveButtons()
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
        bindSwitch(row, section.isShown) { setShown(section, it) }
        bindMove(row, title)
    }

    private fun storeQuickAccess() {
        quickAccessOrder = rows.children.filter {
            it.findViewById<CompoundButton>(R.id.switchWidget)?.isChecked != false
        }.map { it.tag as String }.toList()
    }

    private fun bindSwitch(row: HomeCustomizeRowBinding, shown: Boolean, change: (Boolean) -> Unit) {
        val context = row.root.context
        LayoutInflater.from(context).inflate(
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
        switch.isChecked = shown
        // Reads as "Storage, shown".
        row.toggleRow.reportChecked(switch) {
            getString(if (switch.isChecked) R.string.home_customize_shown else R.string.home_customize_hidden)
        }
        // A hidden section steps back in its row as well.
        val dim = {
            val alpha = if (switch.isChecked) 1f else 0.5f
            row.icon.alpha = alpha
            row.title.alpha = alpha
        }
        dim()
        row.toggleRow.setOnClickListener {
            switch.toggle()
            dim()
            change(switch.isChecked)
        }
    }

    private fun bindMove(row: HomeCustomizeRowBinding, title: String) {
        row.upButton.contentDescription = getString(R.string.home_customize_move_up, title)
        row.downButton.contentDescription = getString(R.string.home_customize_move_down, title)
        row.upButton.setOnClickListener { move(row, -1) }
        row.downButton.setOnClickListener { move(row, 1) }
        // On a narrow phone the two buttons would cost the name its line ("Schnellzugriff" broke inside the word) or
        // the row its sign: one button there, with both ways in its menu.
        val narrow = !resources.configuration.run { hasRoomForTwoButtons(screenWidthDp, fontScale) }
        row.upButton.isVisible = !narrow
        row.downButton.isVisible = !narrow
        row.moveButton.isVisible = narrow
        row.moveButton.contentDescription = getString(R.string.home_customize_move, title)
        row.moveButton.setOnClickListener { button ->
            PopupMenu(button.context, button).apply {
                // Each way with its arrow, as on the two buttons of a wider screen.
                setForceShowIcon(true)
                menu.add(getString(R.string.home_customize_move_up, title)).setEnabled(row.upButton.isEnabled)
                    .setIcon(R.drawable.expand_less_icon_24dp).setOnMenuItemClickListener { move(row, -1); true }
                menu.add(getString(R.string.home_customize_move_down, title)).setEnabled(row.downButton.isEnabled)
                    .setIcon(R.drawable.expand_more_icon_24dp).setOnMenuItemClickListener { move(row, 1); true }
            }.show()
        }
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
        if (isQuickAccess) storeQuickAccess()
        else Settings.HOME_SECTION_ORDER.putValue(rows.children.joinToString(",") { (it.tag as HomeSection).id })
        updateMoveButtons()
        // Taking the row out dropped the focus: back to the button that was pressed, at an end to the other one.
        val pressed = if (by < 0) row.upButton else row.downButton
        val button = when {
            row.moveButton.isVisible -> row.moveButton
            pressed.isEnabled -> pressed
            by < 0 -> row.downButton
            else -> row.upButton
        }
        button.requestFocus()
        button.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        rows.announceForAccessibility(
            getString(R.string.home_customize_moved, row.title.text, to + 1, rows.childCount)
        )
    }

    private fun updateMoveButtons() {
        rows.children.forEachIndexed { index, view ->
            val row = HomeCustomizeRowBinding.bind(view)
            row.upButton.isEnabled = index > 0
            row.downButton.isEnabled = index < rows.childCount - 1
            // The grey circle of a disabled button stood out more than the tonal one of a button that works.
            listOf(row.upButton, row.downButton).forEach { it.alpha = if (it.isEnabled) 1f else 0.5f }
        }
    }
}

/** Recent files and quick access keep the settings they always had; the other sections are listed when hidden. */
internal val HomeSection.isShown: Boolean
    get() = when (this) {
        HomeSection.RECENT -> Settings.HOME_RECENT_VIEW.valueCompat != HomeFragment.RECENT_VIEW_HIDDEN
        HomeSection.QUICK_ACCESS -> Settings.HOME_SHOW_QUICK_ACCESS.valueCompat
        else -> id !in Settings.HOME_HIDDEN_SECTIONS.valueCompat
    }

/**
 * The row is the control: TalkBack hears from it what its switch or box only shows, in the words of [state] where
 * "on" and "off" say too little.
 */
internal fun View.reportChecked(button: CompoundButton, state: (() -> CharSequence)? = null) {
    button.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.isCheckable = true
            info.isChecked = button.isChecked
            if (state != null) info.stateDescription = state()
        }
    })
}

/**
 * Whether a row of the dialog has room for two move buttons beside sign, name and switch. On a phone the dialog
 * leaves the name about `width - 270` dp then; the longest German name needs about 100 dp.
 */
internal fun hasRoomForTwoButtons(screenWidthDp: Int, fontScale: Float): Boolean = screenWidthDp / fontScale >= 380
