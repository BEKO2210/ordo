/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.view.MenuItem
import androidx.annotation.DrawableRes
import me.zhanghai.android.files.R

/** The sign of what can be done with files, in one line weight for the selection bar, its menu and the sheet of one file. */
@DrawableRes
fun fileActionIcon(item: MenuItem): Int = when (item.itemId) {
    R.id.action_share -> R.drawable.share_line_icon_24dp
    R.id.actionPlaySelection -> R.drawable.play_icon_24dp
    // In an archive "copy" takes the files out of it, and says so.
    R.id.action_copy, R.id.action_copy_to -> R.drawable.copy_line_icon_24dp
    R.id.action_cut, R.id.action_move_to -> R.drawable.move_line_icon_24dp
    R.id.action_delete -> R.drawable.delete_line_icon_24dp
    R.id.action_open_with -> R.drawable.open_with_line_icon_24dp
    R.id.action_rename -> R.drawable.edit_line_icon_24dp
    R.id.action_extract -> R.drawable.extract_line_icon_24dp
    R.id.action_archive -> R.drawable.archive_line_icon_24dp
    R.id.action_copy_path -> R.drawable.link_line_icon_24dp
    R.id.action_add_bookmark -> R.drawable.bookmark_line_icon_24dp
    R.id.action_create_shortcut -> R.drawable.shortcut_line_icon_24dp
    R.id.action_folder_color -> R.drawable.palette_line_icon_24dp
    R.id.action_move_to_vault -> R.drawable.lock_line_icon_24dp
    R.id.action_paste_image_settings -> R.drawable.paste_line_icon_24dp
    R.id.action_select_all -> R.drawable.select_all_line_icon_24dp
    R.id.action_hide_from_view -> R.drawable.image_editor_visibility_off_icon_24dp
    R.id.action_unhide_from_view -> R.drawable.image_editor_visibility_icon_24dp
    R.id.action_remove_from_quick_access -> R.drawable.close_icon_white_24dp
    else -> R.drawable.information_line_icon_24dp
}
