/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.design

import android.app.Activity
import android.widget.ImageView
import android.widget.LinearLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.colorpicker.ColorPreviewView
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.home.goHome
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.startActivitySafe

/** The same library controls in both designs. Selection bars and the items in them stay with the host. */
internal enum class MediaLibrary(val app: BuiltInApp, val section: String, val accentKey: Int) {
    IMAGES(BuiltInApp.IMAGES, SettingsActivity.SECTION_PICTURES, R.string.pref_key_gallery_accent),
    MUSIC(BuiltInApp.MUSIC, SettingsActivity.SECTION_MUSIC, R.string.pref_key_music_accent),
    VIDEO(BuiltInApp.VIDEO, SettingsActivity.SECTION_VIDEO, R.string.pref_key_video_accent);

    fun show(
        activity: Activity, actions: List<Action>, rows: (LibrarySheet.Group.() -> Unit)? = null
    ) {
        fun dp(value: Int) = activity.dpToDimensionPixelSize(value)
        // The gallery has two rows of pictures. Keep its actions alongside their labels on phones.
        val sheet = LibrarySheet(activity, compactPairs = this == IMAGES && activity.resources.configuration.screenWidthDp < 600)
        sheet.group(R.string.pdf_tool_library, app.iconRes, actions, rows = rows)
        sheet.group(R.string.settings_section_appearance, R.drawable.palette_line_icon_24dp) {
            val preview = example(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(100), dp(62))
            }
            row(R.string.pdf_tool_colour, R.drawable.palette_line_icon_24dp, preview) {
                activity.startActivitySafe(SettingsActivity.createIntent(section, activity.getString(accentKey)))
            }
            val prefix = checkNotNull(app.aliasPrefix)
            val sign = ImageView(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(29) }
                roundLauncherIcon()
                setImageDrawable(LauncherIcons.icon(activity, prefix, LauncherIcons.chosenColor(activity, prefix)))
            }
            row(R.string.pdf_tool_icon, R.drawable.apps_icon_white_24dp, sign) {
                activity.startActivitySafe(SettingsActivity.createIntent(
                    SettingsActivity.SECTION_LAUNCHER_ICONS, "launcher_" + app.name.lowercase()
                ))
            }
        }
        val settings = if (this == IMAGES) R.id.action_settings else R.id.actionSettings
        sheet.group(app.labelRes, app.iconRes, listOf(
            Action(settings, R.string.settings_title, R.drawable.settings_line_icon_24dp) {
                activity.startActivitySafe(SettingsActivity.createIntent(section))
            },
            Action(R.id.action_home, R.string.text_open_ordo, R.mipmap.launcher_icon) { goHome(activity) }
        ))
        sheet.show()
    }

    fun example(activity: Activity) = ColorPreviewView(activity).apply {
        media = this@MediaLibrary
        setAccent(activity.getColorByAttr(androidx.appcompat.R.attr.colorPrimary), false)
    }
}

/** Album, favourites and normal playlists have different capabilities. Share the order, never the permissions. */
internal fun MutableList<Action>.playlistActions(
    create: Boolean, open: Boolean, editable: Boolean, perform: (Int) -> Boolean
) {
    if (create) add(Action(R.id.actionNewPlaylist, R.string.music_playlist_new, R.drawable.playlist_add_icon_white_24dp) {
        perform(R.id.actionNewPlaylist)
    })
    if (!open) return
    if (editable) add(Action(R.id.actionRenamePlaylist, R.string.rename, R.drawable.edit_line_icon_24dp) {
        perform(R.id.actionRenamePlaylist)
    })
    add(Action(R.id.actionReorderPlaylist, R.string.playlist_reorder, R.drawable.sort_icon_control_normal_24dp) {
        perform(R.id.actionReorderPlaylist)
    })
    if (editable) add(Action(R.id.actionDeletePlaylist, R.string.music_playlist_delete, R.drawable.delete_line_icon_24dp) {
        perform(R.id.actionDeletePlaylist)
    })
}
