/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.home

import android.content.Context
import android.graphics.Canvas
import android.text.Layout
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.google.android.material.materialswitch.MaterialSwitch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.design.ColourWorldSheet
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.ui.centreBarLabel
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.showOnce
import me.zhanghai.android.files.util.valueCompat

internal fun HomeFragmentBinding.setUpMoreButton(open: () -> Unit) {
    moreButton.setOnClickListener { open() }
    // The hint gets the remaining width. Count both views so showing the word cannot hide it again.
    val word = moreButton.contentDescription
    val gap = moreButton.context.dpToDimensionPixelSize(5)
    moreButton.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> moreButton.centreBarLabel() }
    searchCard.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val hint = Layout.getDesiredWidth(searchHint.text, searchHint.paint) + searchHint.compoundPaddingStart
        val label = Layout.getDesiredWidth(word, moreButton.paint) + gap
        val room = searchHint.width + moreButton.width - moreButton.paddingStart - moreButton.paddingEnd -
            moreButton.compoundDrawablesRelative[2].bounds.width()
        val fits = hint + label <= room && moreButton.lineHeight <= moreButton.height
        if (fits != moreButton.text.isNotEmpty()) {
            moreButton.compoundDrawablePadding = if (fits) gap else 0
            moreButton.text = if (fits) word else ""
        }
    }
}

private enum class RecentChoice(val value: String, val id: Int, val label: Int) {
    GRID(HomeFragment.RECENT_VIEW_GRID, R.id.action_recent_grid, R.string.home_recent_view_grid),
    ROW(HomeFragment.RECENT_VIEW_ROW, R.id.action_recent_row, R.string.home_recent_view_row),
    OFF(HomeFragment.RECENT_VIEW_HIDDEN, R.id.action_recent_hidden, R.string.home_recent_view_hidden)
}

internal fun HomeFragment.showHomeSheet(refresh: () -> Unit, reload: () -> Unit) {
    val activity = requireActivity()
    fun dp(value: Int) = activity.dpToDimensionPixelSize(value)
    val sheet = LibrarySheet(activity, compactPairs = resources.configuration.screenWidthDp < 600)
    sheet.group(R.string.home_title, R.drawable.settings_home_icon_white_24dp, listOf(
        Action(R.id.action_customize, R.string.home_action_customize, R.drawable.edit_line_icon_24dp) {
            HomeCustomizeDialogFragment().showOnce(this)
        },
        Action(R.id.action_refresh, R.string.refresh, R.drawable.refresh_line_icon_24dp, refresh)
    )) {
        fun toggle(id: Int, label: Int, checked: Boolean, change: (Boolean) -> Unit) {
            add(MaterialSwitch(activity).apply {
                this.id = id
                setText(label)
                textSize = 14f
                minHeight = dp(48)
                setPaddingRelative(dp(8), 0, dp(8), 0)
                isChecked = checked
                setOnCheckedChangeListener { _, on -> change(on) }
            })
        }
        toggle(R.id.action_show_quick_access, R.string.home_quick_access, Settings.HOME_SHOW_QUICK_ACCESS.valueCompat) {
            Settings.HOME_SHOW_QUICK_ACCESS.putValue(it)
        }
        toggle(
            R.id.action_show_hidden_files, R.string.file_list_action_show_hidden_files,
            Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        ) {
            Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(it)
            reload()
        }
    }
    sheet.group(R.string.home_recent, R.drawable.history_icon_white_24dp) {
        val current = RecentChoice.entries.firstOrNull { it.value == Settings.HOME_RECENT_VIEW.valueCompat }
        pictures(RecentChoice.entries, current ?: RecentChoice.GRID, RecentChoice::label, { choice ->
            when (choice) {
                RecentChoice.GRID -> TileExample(activity, rows = 2)
                RecentChoice.ROW -> TileExample(activity, rows = 1)
                RecentChoice.OFF -> ImageView(activity).apply {
                    setImageResource(R.drawable.image_editor_visibility_off_icon_24dp)
                    scaleType = ImageView.ScaleType.CENTER
                }
            }
        }, height = 48, description = R.string.home_recent, actionId = RecentChoice::id) {
            Settings.HOME_RECENT_VIEW.putValue(it.value)
        }
    }
    sheet.group(R.string.settings_section_appearance, R.drawable.palette_line_icon_24dp) {
        if (Settings.isNewDesign) {
            val preview = TileExample(activity, rows = 3).apply {
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(62))
            }
            row(R.string.colour_world_title, R.drawable.palette_line_icon_24dp, preview, R.id.action_colour_world) {
                ColourWorldSheet.show(activity)
            }
        }
        row(R.string.settings_design_title, R.drawable.design_icon_white_24dp, id = R.id.action_design) {
            startActivity(SettingsActivity.createIntent(SettingsActivity.SECTION_APPEARANCE, getString(R.string.pref_key_design)))
        }
    }
    sheet.group(R.string.app_name, R.drawable.apps_icon_white_24dp, listOf(
        Action(R.id.action_settings, R.string.settings_title, R.drawable.settings_line_icon_24dp) {
            startActivity(SettingsActivity::class.createIntent())
        },
        Action(R.id.action_legal, R.string.home_action_legal, R.drawable.legal_icon_white_24dp) {
            startActivity(LegalActivity::class.createIntent())
        }
    ))
    sheet.show()
}

/** A miniature of the home tiles in the current colour world, without reading any recent files. */
private class TileExample(context: Context, private val rows: Int) : View(context) {
    private val tiles = listOf(
        Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.DOCUMENT, Kind.DOWNLOAD, Kind.APP, Kind.ARCHIVE, Kind.TOOLS, Kind.OTHER
    ).take(3 * rows).map { KindTileDrawable(it.tone(context)) }

    override fun onDraw(canvas: Canvas) {
        val side = minOf(width / 4, height / maxOf(2, rows))
        val gap = side / 10
        val left = (width - 3 * side) / 2
        val top = (height - rows * side) / 2
        tiles.forEachIndexed { index, tile ->
            val x = left + index % 3 * side
            val y = top + index / 3 * side
            tile.setBounds(x + gap, y + gap, x + side - gap, y + side - gap)
            tile.draw(canvas)
        }
    }
}
