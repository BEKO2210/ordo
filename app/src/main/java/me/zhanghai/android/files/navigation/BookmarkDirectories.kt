/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.navigation

import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.removeFirst
import me.zhanghai.android.files.util.valueCompat

object BookmarkDirectories {
    fun add(bookmarkDirectory: BookmarkDirectory) {
        val current = Settings.BOOKMARK_DIRECTORIES.valueCompat
        // The same folder twice helps nobody, and every copy grows the preferences read at each app start.
        if (current.any { it.path == bookmarkDirectory.path }) return
        val bookmarkDirectories = current.toMutableList().apply { add(bookmarkDirectory) }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }

    fun move(fromPosition: Int, toPosition: Int) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
            .apply { add(toPosition, removeAt(fromPosition)) }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }

    fun replace(bookmarkDirectory: BookmarkDirectory) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
        val index = bookmarkDirectories.indexOfFirst { it.id == bookmarkDirectory.id }
        if (index == -1) return
        bookmarkDirectories[index] = bookmarkDirectory
        Settings.BOOKMARK_DIRECTORIES.putValue(
            // As in [add]: moved to the folder of another bookmark, it takes that one's place.
            bookmarkDirectories.filter { it.id == bookmarkDirectory.id || it.path != bookmarkDirectory.path }
        )
    }

    fun remove(bookmarkDirectory: BookmarkDirectory) {
        val bookmarkDirectories = Settings.BOOKMARK_DIRECTORIES.valueCompat.toMutableList()
            .apply { removeFirst { it.id == bookmarkDirectory.id } }
        Settings.BOOKMARK_DIRECTORIES.putValue(bookmarkDirectories)
    }
}
