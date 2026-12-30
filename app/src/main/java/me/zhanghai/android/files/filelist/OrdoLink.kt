/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import androidx.annotation.WorkerThread
import java.io.IOException
import java.net.URI
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.foreignStartPathRejected
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readFully
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

/**
 * A link file (#617): a small text file that leads to another folder or file, as Android's shared storage has no symbolic
 * links. Everything but a tap in the list treats it as the ordinary file it is. It may come from a stranger, so its target
 * passes [isAllowed] before anything there is read.
 */
object OrdoLink {
    const val EXTENSION = ".ordolink"
    internal const val MAX_BYTES = 4096
    /** Links that lead to links; a loop ends here as well. */
    internal const val MAX_LINKS = 8
    private const val FIRST_LINE = "ordo-link 1"

    sealed interface Result {
        class Found(val file: FileItem) : Result
        /** The target is not there (any more). */
        data object Missing : Result
        data object ServerUnreachable : Result
        /** Damaged, or leads where a link must not lead. */
        data object NotAllowed : Result
    }

    fun format(target: Path): ByteArray = "$FIRST_LINE\n${target.toUri()}\n".toByteArray()

    internal fun parse(bytes: ByteArray): Path? {
        val lines = bytes.decodeToString().lines()
        if (bytes.size > MAX_BYTES || lines.size !in 2..3 || lines[0] != FIRST_LINE || lines.getOrElse(2) { "" } != "") return null
        return try {
            Paths.get(URI.create(lines[1]))
        } catch (e: Exception) {
            null
        }
    }

    /** The target written in [link], or null when that is no intact link file. */
    @WorkerThread
    @Throws(IOException::class)
    fun read(link: Path): Path? {
        if (!link.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isRegularFile) return null
        val buffer = ByteArray(MAX_BYTES + 1)
        return parse(buffer.copyOf(link.newInputStream(LinkOption.NOFOLLOW_LINKS).use { it.readFully(buffer, 0, buffer.size) }))
    }

    /** Shared storage and the servers the user has set up; never Ordo's own files, the vault, the trash or app folders. */
    @WorkerThread
    fun isAllowed(target: Path, context: Context): Boolean = when {
        (0..<target.nameCount).any { "${target.getName(it)}" in listOf(".", "..") } -> false
        target.isArchivePath -> isAllowed(target.archiveFile, context)
        target.isLinuxPath -> !context.foreignStartPathRejected(target)
        // File systems are equal when protocol, host, port, user and mode are.
        else -> !target.isDocumentPath && Settings.STORAGES.valueCompat.any { it.path?.fileSystem == target.fileSystem }
    }

    /** Follows [link] to a file or folder that is there. */
    @WorkerThread
    fun resolve(link: Path, context: Context): Result {
        var current = link
        repeat(MAX_LINKS) {
            val file = try {
                current = read(current)?.takeIf { isAllowed(it, context) } ?: return Result.NotAllowed
                current.loadFileItem()
            } catch (e: IOException) {
                return if (e !is NoSuchFileException && current.isOnServer) Result.ServerUnreachable else Result.Missing
            }
            if (!file.isOrdoLink) return Result.Found(file)
        }
        return Result.NotAllowed
    }

    private val Path.isOnServer: Boolean
        get() = if (isArchivePath) archiveFile.isOnServer else isRemotePath
}

val FileItem.isOrdoLink: Boolean
    get() = !attributes.isDirectory && name.endsWith(OrdoLink.EXTENSION, ignoreCase = true)
