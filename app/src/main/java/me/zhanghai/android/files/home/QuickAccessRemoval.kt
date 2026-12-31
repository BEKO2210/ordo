/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Intent
import android.view.Gravity
import android.view.Menu
import android.view.View
import androidx.appcompat.widget.PopupMenu
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.FileActionSheet
import me.zhanghai.android.files.design.fileActionIcon
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.navigation.EditBookmarkDirectoryDialogActivity
import me.zhanghai.android.files.navigation.EditBookmarkDirectoryDialogFragment
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.standardDirectories
import me.zhanghai.android.files.navigation.StandardDirectorySettings
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.StandardDirectoryListActivity
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.valueCompat

/** Taking a tile off the home screen without touching the folder on disk, and putting it back for undo. */
object QuickAccessRemoval {
    sealed class Undo {
        data class Bookmark(val directory: BookmarkDirectory, val index: Int) : Undo()
        data class Standard(val settings: StandardDirectorySettings) : Undo()
    }

    fun configureMenu(menu: Menu, item: QuickAccessItem) {
        menu.findItem(R.id.action_rename).isVisible = item.kind is QuickAccessKind.Bookmark
    }

    fun visibleActionIds(item: QuickAccessItem): List<Int> = buildList {
        add(R.id.action_open)
        add(R.id.action_open_in_new_task)
        if (item.kind is QuickAccessKind.Bookmark) add(R.id.action_rename)
        add(R.id.action_remove_from_quick_access)
    }

    /** False for a tile that is still on screen while home reloads, after it was removed. */
    fun isThere(item: QuickAccessItem): Boolean = when (val kind = item.kind) {
        is QuickAccessKind.Bookmark -> Settings.BOOKMARK_DIRECTORIES.valueCompat.any { it.id == kind.directory.id }
        is QuickAccessKind.Standard -> standardDirectories.any { it.key == kind.relativePath && it.isEnabled }
    }

    fun remove(item: QuickAccessItem): Undo = when (val kind = item.kind) {
        is QuickAccessKind.Bookmark -> {
            val index = Settings.BOOKMARK_DIRECTORIES.valueCompat.indexOfFirst { it.id == kind.directory.id }
            BookmarkDirectories.remove(kind.directory)
            Undo.Bookmark(kind.directory, index)
        }
        is QuickAccessKind.Standard -> {
            val key = kind.relativePath
            val settingsList = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.toMutableList()
            val index = settingsList.indexOfFirst { it.id == key }
            val previous = if (index != -1) {
                settingsList[index]
            } else {
                standardDirectories.find { it.key == key }!!.toSettings()
            }
            val disabled = previous.copy(isEnabled = false)
            if (index != -1) settingsList[index] = disabled else settingsList += disabled
            Settings.STANDARD_DIRECTORY_SETTINGS.putValue(settingsList)
            Undo.Standard(previous)
        }
    }

    fun undo(undo: Undo) {
        when (undo) {
            is Undo.Bookmark -> {
                val list = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
                val insertAt = undo.index.coerceIn(0, list.size)
                list.add(insertAt, undo.directory)
                Settings.BOOKMARK_DIRECTORIES.putValue(list)
            }
            is Undo.Standard -> {
                val settingsList = Settings.STANDARD_DIRECTORY_SETTINGS.valueCompat.toMutableList()
                val index = settingsList.indexOfFirst { it.id == undo.settings.id }
                if (index != -1) settingsList[index] = undo.settings else settingsList += undo.settings
                Settings.STANDARD_DIRECTORY_SETTINGS.putValue(settingsList)
            }
        }
    }
}

/** Home offers removal with undo. The drawer keeps the previous long-press action beside the new window. */
internal fun QuickAccessItem.showFolderMenu(anchor: View, launch: (Intent) -> Unit, remove: (() -> Unit)? = null) {
    val context = anchor.context
    val bookmark = (kind as? QuickAccessKind.Bookmark)?.directory
    PopupMenu(context, anchor, Gravity.END).apply {
        inflate(R.menu.home_quick_access)
        if (remove != null) {
            QuickAccessRemoval.configureMenu(menu, this@showFolderMenu)
        } else {
            menu.removeItem(R.id.action_open)
            menu.removeItem(R.id.action_remove_from_quick_access)
            menu.findItem(R.id.action_rename).setTitle(
                if (bookmark == null) R.string.settings_standard_directories_title else R.string.edit
            )
        }
        setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_open -> launch(FileListActivity.createViewIntent(path))
                R.id.action_open_in_new_task -> launch(FileListActivity.createNewTaskIntent(path))
                R.id.action_rename -> launch(
                    if (bookmark != null) EditBookmarkDirectoryDialogActivity::class.createIntent()
                        .putArgs(EditBookmarkDirectoryDialogFragment.Args(bookmark))
                    else StandardDirectoryListActivity::class.createIntent()
                )
                R.id.action_remove_from_quick_access -> remove?.invoke()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        if (Settings.isNewDesign) {
            FileActionSheet.show(
                context, name, path.toString(), menu,
                bindPreview = {
                    it.setTintedCircleIcon(iconRes, quickAccessColor(iconRes))
                    it.bindFolderIcon(path, true, it.imageTintList)
                },
                actionIcon = {
                    when (it.itemId) {
                        R.id.action_open -> R.drawable.directory_line_icon_24dp
                        R.id.action_open_in_new_task -> R.drawable.open_with_line_icon_24dp
                        else -> fileActionIcon(it)
                    }
                }
            ) { menu.performIdentifierAction(it, 0) }
        } else {
            show()
        }
    }
}
