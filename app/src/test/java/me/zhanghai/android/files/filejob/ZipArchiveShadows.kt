/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.archive.archiver.ArchiveWriter
import me.zhanghai.android.files.provider.archive.archiver.ReadArchive
import me.zhanghai.android.files.provider.common.PosixFileMode
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.isDirectory
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.libarchive.ArchiveException
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject

/**
 * libarchive is native and does not load on the JVM. These shadows put java.util.zip in its place, so the jobs'
 * own logic (what goes into an archive, what a restore accepts and writes) runs for real. A test turns them on with
 * `@Config(shadows = [...], instrumentedPackages = [ARCHIVER_PACKAGE])`.
 *
 * Read side: a ZIP entry's comment can make it look like what libarchive reports for odd archives: "encrypted"
 * (needs the password [PASSWORD]), "size=N" (a size that does not match the data), "symlink".
 */
const val ARCHIVER_PACKAGE = "me.zhanghai.android.files.provider.archive.archiver"

@Implements(ReadArchive::class)
class ShadowZipReadArchive {
    private class Item(val entry: ReadArchive.Entry, val data: ByteArray)

    private lateinit var items: Iterator<Item>
    private var passwords: List<String> = emptyList()
    private var current: ByteArray = ByteArray(0)
    private var currentEntryName: String = ""

    @Implementation
    fun __constructor__(channel: SeekableByteChannel, passwords: List<String>) {
        this.passwords = passwords
        val bytes = ByteArrayOutputStream()
        val buffer = ByteBuffer.allocate(8192)
        channel.position(0)
        while (channel.read(buffer.apply { clear() }) > 0) {
            bytesRead += buffer.position().toLong()
            bytes.write(buffer.array(), 0, buffer.position())
        }
        val file = File.createTempFile("ordo-zip-shadow", ".zip")
        try {
            file.writeBytes(bytes.toByteArray())
            items = ZipFile(file).use { zip ->
                zip.entries().toList().map { zipEntry ->
                    val data = zip.getInputStream(zipEntry).use { it.readBytes() }
                    val comment = zipEntry.comment.orEmpty().split(' ')
                    val size = comment.firstOrNull { it.startsWith("size=") }?.removePrefix("size=")?.toLong()
                    val type = when {
                        zipEntry.isDirectory -> PosixFileType.DIRECTORY
                        "symlink" in comment -> PosixFileType.SYMBOLIC_LINK
                        else -> PosixFileType.REGULAR_FILE
                    }
                    Item(
                        ReadArchive.Entry(
                            zipEntry.name, "encrypted" in comment, FileTime.fromMillis(zipEntry.time), null, null,
                            type, size ?: data.size.toLong(), null, null, PosixFileMode.FILE_DEFAULT, null
                        ),
                        data
                    )
                }
            }.iterator()
        } catch (_: ZipException) {
            throw ArchiveException(-30, "Unrecognized archive format")
        } finally {
            file.delete()
        }
    }

    @Implementation
    fun readEntry(charset: Charset): ReadArchive.Entry? {
        if (!items.hasNext()) return null
        val item = items.next()
        if (item.entry.isEncrypted && passwords.isNotEmpty() && PASSWORD !in passwords) {
            throw ArchiveException(-25, "Incorrect passphrase")
        }
        currentEntryName = item.entry.name
        current = item.data
        return item.entry
    }

    @Implementation
    fun newDataInputStream(): InputStream {
        val inner = current.inputStream()
        val blockName = blockReadsForEntry
        if (blockName == null || currentEntryName != blockName) {
            return inner
        }
        return object : InputStream() {
            private var gatePassed = false

            override fun read(): Int {
                awaitGate()
                return inner.read()
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                awaitGate()
                return inner.read(b, off, len)
            }

            private fun awaitGate() {
                if (gatePassed) {
                    return
                }
                gatePassed = true
                enteredBlockedEntry?.countDown()
                val release = releaseBlockedEntry ?: return
                try {
                    while (release.count > 0) {
                        Thread.sleep(20)
                    }
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
        }
    }

    @Implementation
    fun close() = Unit

    companion object {
        const val PASSWORD = "right"
        @JvmField
        var bytesRead = 0L

        /** While restoring, the first read on this entry blocks until [releaseBlockedEntry] counts down. */
        @JvmField
        var blockReadsForEntry: String? = null

        @JvmField
        var enteredBlockedEntry: CountDownLatch? = null

        @JvmField
        var releaseBlockedEntry: CountDownLatch? = null

        fun clearRestoreReadGates() {
            blockReadsForEntry = null
            enteredBlockedEntry = null
            releaseBlockedEntry = null
        }
    }
}

/** Writes a plain ZIP: the entry names, folder entries ending in "/", and the content of each file. */
@Implements(ArchiveWriter::class)
class ShadowZipArchiveWriter {
    @RealObject
    private lateinit var writer: ArchiveWriter

    private lateinit var channel: SeekableByteChannel
    private val bytes = ByteArrayOutputStream()
    private val zip = ZipOutputStream(bytes)
    private var failed = false

    @Implementation
    fun __constructor__(channel: SeekableByteChannel, format: Int, filter: Int, password: String?) {
        this.channel = channel
    }

    @Implementation
    fun write(file: Path, entryName: Path, intervalMillis: Long, listener: ((Long) -> Unit)?) {
        if (file.isDirectory(LinkOption.NOFOLLOW_LINKS)) {
            writeDirectory(entryName.toString(), FileTime.fromMillis(0))
            return
        }
        file.newInputStream().use {
            // As the real one: from here on the file cannot be left out any more.
            ArchiveWriter::class.java.getDeclaredField("isEntryStarted").apply { isAccessible = true }.set(writer, true)
            write(it, entryName.toString(), 0, FileTime.fromMillis(0), intervalMillis, listener)
        }
    }

    @Implementation
    fun write(
        inputStream: InputStream,
        name: String,
        size: Long,
        lastModifiedTime: FileTime,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ) {
        zip.putNextEntry(ZipEntry(name))
        val written = inputStream.copyTo(zip)
        zip.closeEntry()
        listener?.invoke(written)
    }

    @Implementation
    fun writeDirectory(name: String, lastModifiedTime: FileTime) {
        zip.putNextEntry(ZipEntry(name.removeSuffix("/") + "/"))
        zip.closeEntry()
    }

    /** As the real one (ArchiveWriterTest): no central directory after a failure. */
    @Implementation
    fun fail() {
        failed = true
    }

    @Implementation
    fun close() {
        if (!failed) zip.close()
        channel.write(ByteBuffer.wrap(bytes.toByteArray()))
    }
}

/** A ZIP as Ordo's backups look, with an optional comment per entry (see [ShadowZipReadArchive]). */
fun zipBytes(vararg entries: Pair<String, String?>, comments: Map<String, String> = emptyMap()): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        for ((name, content) in entries) {
            zip.putNextEntry(ZipEntry(name).apply { comment = comments[name] })
            content?.let { zip.write(it.toByteArray()) }
            zip.closeEntry()
        }
    }
    return bytes.toByteArray()
}

/** Name to content of every entry, folders with "/" (like tree()). */
fun unzip(file: File): Map<String, String> =
    ZipFile(file).use { zip ->
        zip.entries().toList().associate { entry ->
            entry.name to if (entry.isDirectory) {
                "/"
            } else {
                zip.getInputStream(entry).use { it.readBytes().decodeToString() }
            }
        }
    }
