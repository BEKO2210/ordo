/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.view.Menu
import me.zhanghai.android.files.R
import me.zhanghai.android.files.navigation.BookmarkDirectories
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.navigation.standardDirectories
import me.zhanghai.android.files.navigation.StandardDirectorySettings
import me.zhanghai.android.files.settings.Settings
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