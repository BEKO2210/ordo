/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.archive.archiver

import java8.nio.channels.SeekableByteChannel
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.backup.BackupSourceException
import me.zhanghai.android.files.backup.BackupSourceStream
import me.zhanghai.android.files.provider.common.PosixFileAttributes
import me.zhanghai.android.files.provider.common.PosixFileMode
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.getLastModifiedTime
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.provider.common.size
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java8.nio.file.attribute.FileTime

class ArchiveWriter @Throws(IOException::class) constructor(
    channel: SeekableByteChannel,
    format: Int,
    filter: Int,
    password: String?
) : Closeable {
    private val archive = WriteArchive(channel, format, filter, password)

    /** Whether the last [write] got as far as the archive: only before that can its file be left out. */
    var isEntryStarted = false
        private set

    @Throws(IOException::class)
    fun write(file: Path, entryName: Path, intervalMillis: Long, listener: ((Long) -> Unit)?) {
        isEntryStarted = false
        val name = entryName.toString()
        val lastModifiedTime = file.getLastModifiedTime(LinkOption.NOFOLLOW_LINKS)
        val lastAccessTime = null
        val creationTime = null
        val attributes = file.readAttributes(
            BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
        )
        val type = when {
            attributes is PosixFileAttributes -> attributes.type()
            attributes.isDirectory -> PosixFileType.DIRECTORY
            attributes.isSymbolicLink -> PosixFileType.SYMBOLIC_LINK
            else -> PosixFileType.REGULAR_FILE
        }
        val size = file.size(LinkOption.NOFOLLOW_LINKS)
        val posixAttributes = attributes as? PosixFileAttributes
        val owner = posixAttributes?.owner()
        val group = posixAttributes?.group()
        val mode = posixAttributes?.mode() ?: when {
            attributes.isDirectory -> PosixFileMode.DIRECTORY_DEFAULT
            attributes.isSymbolicLink -> PosixFileMode.SYMBOLIC_LINK_DEFAULT
            else -> PosixFileMode.FILE_DEFAULT
        }
        val symbolicLinkTarget = if (attributes.isSymbolicLink) {
            file.readSymbolicLinkByteString().toString()
        } else {
            null
        }
        // Opened first: a file that cannot be read must not leave an entry without content.
        (if (type == PosixFileType.REGULAR_FILE) file.newInputStream(LinkOption.NOFOLLOW_LINKS) else null)
            .use { inputStream ->
                isEntryStarted = true
                archive.Entry(
                    name, lastModifiedTime, lastAccessTime, creationTime, type, size, owner, group, mode,
                    symbolicLinkTarget
                ).use { archive.writeEntry(it) }
                if (inputStream == null) {
                    listener?.invoke(attributes.size())
                    return
                }
                // The archive takes exactly the size announced above: a file that grows meanwhile is cut there instead of
                // being written forever, and one that shrinks fails instead of being stored short.
                BackupSourceStream(inputStream, size, name)
                    .copyTo(archive.newDataOutputStream(), intervalMillis, listener)
                if (size == 0L && inputStream.read() != -1) {
                    // Some apps do not know the size of what they hand out.
                    throw BackupSourceException(name, IOException("The size of the file is unknown"))
                }
            }
    }

    // Ordo: for content that is not a file on disk, e.g. files decrypted from the vault.
    @Throws(IOException::class)
    fun write(
        inputStream: InputStream,
        name: String,
        size: Long,
        lastModifiedTime: FileTime,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ) {
        archive.Entry(
            name, lastModifiedTime, null, null, PosixFileType.REGULAR_FILE, size, null, null,
            PosixFileMode.FILE_DEFAULT, null
        ).use { archive.writeEntry(it) }
        // Cap at the announced size like the file-path write: a longer stream must not spin in
        // writeData, a shorter one must fail instead of being stored padded.
        BackupSourceStream(inputStream, size, name)
            .copyTo(archive.newDataOutputStream(), intervalMillis, listener)
    }

    // Ordo: an empty folder entry, such as the marker that opens every backup.
    @Throws(IOException::class)
    fun writeDirectory(name: String, lastModifiedTime: FileTime) {
        archive.Entry(
            name, lastModifiedTime, null, null, PosixFileType.DIRECTORY, 0, null, null,
            PosixFileMode.DIRECTORY_DEFAULT, null
        ).use { archive.writeEntry(it) }
    }

    /** As [use], but when [block] fails the archive gets no end: half of it must not look like the whole. */
    inline fun useWhole(block: (ArchiveWriter) -> Unit) = use {
        try {
            block(it)
        } catch (e: Throwable) {
            it.fail()
            throw e
        }
    }

    fun fail() = archive.fail()

    @Throws(IOException::class)
    override fun close() {
        archive.close()
    }
}
