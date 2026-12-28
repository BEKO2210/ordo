/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java8.nio.file.FileVisitResult
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.filejob.isJobCancel
import me.zhanghai.android.files.provider.common.newInputStream
import java8.nio.file.FileVisitResult
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.composed
import me.zhanghai.android.files.util.valueCompat

// Name search with optional regex plus full-text search, used when the plain name search is not enough.
class ContentSearch(query: String, private val useRegex: Boolean, private val searchContent: Boolean) {
    private val normalizedQuery = query.composed()
    private val pattern: Regex = if (useRegex) {
        try {
            Regex(normalizedQuery, RegexOption.IGNORE_CASE)
        } catch (e: IllegalArgumentException) {
            Regex(Regex.escape(normalizedQuery), RegexOption.IGNORE_CASE)
        }
    } else {
        Regex(Regex.escape(normalizedQuery), RegexOption.IGNORE_CASE)
    }
    private val overlapSize = maxOf(normalizedQuery.length * 4, 1)

    fun nameMatches(name: String): Boolean = pattern.containsMatchIn(name.composed())

    // Binary files (a NUL byte in the first 4 KiB) are skipped. Regexes match whole lines.
    @Throws(IOException::class)
    fun contentMatches(input: InputStream): Boolean {
        val buffered = input.buffered()
        buffered.mark(BINARY_CHECK_SIZE)
        val head = ByteArray(BINARY_CHECK_SIZE)
        val headSize = buffered.readNBytesCompat(head)
        if (head.take(headSize).any { it == 0.toByte() }) {
            return false
        }
        buffered.reset()
        if (!useRegex) {
            return contentMatchesLiteral(buffered)
        }
        buffered.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (Thread.interrupted()) {
                    throw InterruptedIOException()
                }
                if (pattern.containsMatchIn(line.composed())) {
                    return true
                }
            }
        }
        return false
    }

    private fun contentMatchesLiteral(input: InputStream): Boolean {
        val buffer = CharArray(CONTENT_CHUNK_SIZE)
        var overlap = ""
        return InputStreamReader(input, Charsets.UTF_8).use { reader ->
            while (true) {
                if (Thread.interrupted()) {
                    throw InterruptedIOException()
                }
                val read = reader.read(buffer)
                if (read < 0) {
                    break
                }
                if (Thread.interrupted()) {
                    throw InterruptedIOException()
                }
                val candidate = overlap + String(buffer, 0, read)
                if (pattern.containsMatchIn(candidate.composed())) {
                    return@use true
                }
                overlap = candidate.substring(maxOf(candidate.length - overlapSize, 0))
            }
            false
        }
    }

    @Throws(IOException::class)
    fun search(directory: Path, intervalMillis: Long, listener: (List<Path>) -> Unit) {
        val paths = mutableListOf<Path>()
        var lastNotifyMillis = System.currentTimeMillis()
        val showHiddenFiles = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat
        Files.walkFileTree(directory, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(
                dir: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                if (dir != directory && dir.skipsFileListSearch(showHiddenFiles)) {
                    return FileVisitResult.SKIP_SUBTREE
                }
                if (dir != directory && nameMatches(dir.fileName.toString())) {
                    paths.add(dir)
                }
                return check()
            }

            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val matches = nameMatches(file.fileName.toString()) || searchContent &&
                    attributes.isRegularFile && attributes.size() <= MAX_CONTENT_SIZE &&
                    try {
                        file.newInputStream().use { contentMatches(it) }
                    } catch (e: IOException) {
                        if (e is InterruptedIOException && e.isJobCancel()) throw e
                        false
                    } catch (e: StackOverflowError) {
                        // A regular expression that is too much for this file.
                        false
                    }
                if (matches) {
                    paths.add(file)
                }
                return check()
            }

            // An unreadable entry inside is skipped; the search folder itself failing is an error, not "no results".
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                if (file == directory) throw exception
                return check()
            }

            private fun check(): FileVisitResult {
                if (Thread.interrupted()) {
                    throw InterruptedIOException()
                }
                val now = System.currentTimeMillis()
                if (paths.isNotEmpty() && now - lastNotifyMillis >= intervalMillis) {
                    listener(paths.toList())
                    paths.clear()
                    lastNotifyMillis = now
                }
                return FileVisitResult.CONTINUE
            }
        })
        if (paths.isNotEmpty()) {
            listener(paths.toList())
        }
    }

    private fun InputStream.readNBytesCompat(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = read(buffer, total, buffer.size - total)
            if (read < 0) {
                break
            }
            total += read
        }
        return total
    }

    companion object {
        private const val BINARY_CHECK_SIZE = 4096
        private const val MAX_CONTENT_SIZE = 20L * 1024 * 1024
        private const val CONTENT_CHUNK_SIZE = 8 * 1024
    }
}
