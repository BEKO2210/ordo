/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.util.LruCache
import java.io.File
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.coil.FolderPeek
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isAudio
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

/**
 * What a row says about a local folder without opening it: how many entries the list would show, and the pictures that peek out
 * of it ([peek], null without any). [count] is null where the folder cannot be read.
 */
class FolderContents(val count: Int?, val hiddenOnlyCount: Int = 0, val peek: FolderPeek?) {
    companion object {
        // One name listing per folder and change; the folder's own date is part of the key.
        private val cache = LruCache<Key, FolderContents>(500)

        // Scrolling fast through hundreds of folders must not take every IO thread from the thumbnails.
        @OptIn(ExperimentalCoroutinesApi::class)
        private val dispatcher = Dispatchers.IO.limitedParallelism(2)

        private const val CANDIDATES = 6

        private data class Key(val path: Path, val modified: Long, val hidden: Boolean)

        /** Only folders of this phone: asking a server or an archive for every row would take seconds and data. */
        fun isAvailable(file: FileItem): Boolean = file.attributes.isDirectory && localFile(file.path) != null

        internal fun localFile(path: Path): File? = path.takeIf { it.isLinuxPath }?.toFile()

        /** When hidden files are off, true if the folder holds only dot entries and still exists on disk. */
        fun hasOnlyHiddenChildren(file: FileItem): Boolean {
            if (Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat) return false
            val folder = localFile(file.path) ?: return false
            val names = folder.list() ?: return false
            return names.isNotEmpty() && names.all { it.startsWith(".") }
        }

        private fun key(file: FileItem) =
            Key(file.path, file.attributes.lastModifiedTime().toMillis(), Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat)

        fun cached(file: FileItem): FolderContents? = cache[key(file)]

        suspend fun load(file: FileItem): FolderContents {
            val key = key(file)
            return cache[key] ?: withContext(dispatcher) { read(key) }.also { cache.put(key, it) }
        }

        private fun read(key: Key): FolderContents {
            val folder = localFile(key.path)
            val names = folder?.list() ?: return FolderContents(null, null)
            val shown = if (key.hidden) names.asList() else names.filter { !it.startsWith(".") }
            val hiddenOnly = if (key.hidden) 0 else (names.size - shown.size).takeIf { shown.isEmpty() && names.isNotEmpty() } ?: 0
            // Whoever put a .nomedia into a folder does not want its pictures shown around; Ordo's own files neither.
            val quiet = ".nomedia" in names || folder.path.startsWith(application.applicationInfo.dataDir)
            return FolderContents(shown.size, hiddenOnly, if (quiet) null else peek(key, shown))
        }

        private fun peek(key: Key, names: List<String>): FolderPeek? {
            // Cameras number their pictures: the last name is the newest one.
            val newestFirst = names.sortedDescending()
            fun newestOf(kind: (MimeType) -> Boolean) = newestFirst.asSequence()
                .filter { !it.startsWith(".") && kind(MimeType.guessFromPath(it)) }.take(CANDIDATES).toList()
            val chosen = newestOf { it.isImage || it.isVideo }.ifEmpty { newestOf { it.isAudio } }
            val files = chosen.mapNotNull { name ->
                val path = key.path.resolve(name)
                try {
                    val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    if (attributes.isRegularFile) path to attributes else null
                } catch (_: Exception) {
                    // Gone meanwhile, or not ours to read.
                    null
                }
            }
            return if (files.isEmpty()) null else FolderPeek(key.path, key.modified, key.hidden, files)
        }
    }
}
