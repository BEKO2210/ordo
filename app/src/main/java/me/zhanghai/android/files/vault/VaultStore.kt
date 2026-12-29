/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import com.google.crypto.tink.StreamingAead
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.security.GeneralSecurityException
import java.util.Properties
import java.util.UUID
import me.zhanghai.android.files.provider.linux.LinuxCopyMove

class VaultEntry(
    val id: String, val originalPath: String, val size: Long, val addedAt: Long,
    /** Null for a whole entry; see [VaultStore.recover]. */
    val damage: Damage? = null
) {
    val name: String
        get() = originalPath.substringAfterLast('/')

    val isReadable: Boolean
        get() = damage != Damage.CONTENT

    enum class Damage {
        /** Name and folder are gone and the content's start still opens; the rest is only read when it is restored. */
        INFO,

        /** The content cannot be read either: only deleting is left. */
        CONTENT
    }
}

/**
 * Encrypted files in [directory]. Every entry is a content file named by its id plus an info file;
 * both are encrypted in segments, so large files never have to fit into memory.
 */
class VaultStore(private val directory: File, private val aead: StreamingAead) {
    /** [kept] is stored with the name, for [kept] to read back: what the user had with the file ([VaultTraces]). */
    @Throws(IOException::class)
    fun add(
        originalPath: String,
        input: InputStream,
        now: Long = System.currentTimeMillis(),
        kept: Map<String, String> = emptyMap(),
        beforeInfo: () -> Unit = {}
    ): VaultEntry {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Cannot create vault in $directory")
        }
        val id = "$now-${UUID.randomUUID().toString().take(8)}"
        val tempFile = File(directory, id + TEMP_SUFFIX)
        val infoFile = File(directory, id + INFO_SUFFIX)
        var isAdded = false
        try {
            val size = encrypt(tempFile, id).use { input.copyInterruptiblyTo(it) }
            val entry = VaultEntry(id, originalPath, size, now)
            beforeInfo()
            encrypt(infoFile, infoFile.name).use { formatInfo(entry, kept).store(it, null) }
            // The entry only counts once its content has the final name.
            if (!tempFile.renameTo(File(directory, id))) {
                throw IOException("Cannot finish vault entry $id")
            }
            isAdded = true
            // The original is deleted next: after a power loss the content must not have its temporary name again,
            // which purgeLeftovers() deletes.
            LinuxCopyMove.syncDirectoryOf(File(directory, id).path)
            return entry
        } finally {
            if (!isAdded) {
                tempFile.delete()
                infoFile.delete()
            }
        }
    }

    @Throws(IOException::class)
    fun open(entry: VaultEntry): InputStream = decrypt(File(directory, entry.id), entry.id)

    /** What [add] stored with [entry]; empty for one from before it could, or whose info is lost. */
    @Throws(IOException::class)
    fun kept(entry: VaultEntry): Map<String, String> {
        if (entry.damage != null) return emptyMap()
        val info = readInfo(entry.id)
        return info.stringPropertyNames().filter { it.startsWith(KEY_KEPT) }
            .associate { it.removePrefix(KEY_KEPT) to info.getProperty(it) }
    }

    /** Decrypts with random access (seeking in a video) and never writes the plaintext anywhere. */
    @Throws(IOException::class)
    fun openSeekable(id: String): SeekableByteChannel {
        val channel = FileInputStream(File(directory, id)).channel
        try {
            return aead.newSeekableDecryptingChannel(channel, id.toByteArray()).apply {
                // Tink's keyset channel picks the key on its first read; size() throws before that.
                read(ByteBuffer.allocate(1))
                position(0)
            }
        } catch (e: GeneralSecurityException) {
            channel.close()
            throw IOException(e)
        } catch (e: IOException) {
            channel.close()
            throw e
        }
    }

    /** [unreadableIds] gets the files that are left out because their info is damaged or missing. */
    fun entries(unreadableIds: MutableList<String> = mutableListOf()): List<VaultEntry> =
        directory.listFiles().orEmpty().mapNotNull { file ->
            val id = file.name
            if (id.endsWith(INFO_SUFFIX) || id.endsWith(TEMP_SUFFIX) || !file.isFile) {
                return@mapNotNull null
            }
            val entry = try {
                parseInfo(id, readInfo(id))
            } catch (e: IOException) {
                e.printStackTrace()
                null
            }
            // Gone by now: it was deleted meanwhile, not damaged.
            if (entry == null && file.exists()) {
                unreadableIds += id
            }
            entry
        }.sortedByDescending { it.addedAt }

    /**
     * What is left of an entry whose info is damaged ([entries] names those). The content opens without the info, so
     * only name and folder are gone: the entry goes to [folder] as [name], with an ending guessed from its first bytes.
     * Only those first bytes are read here, so a fault further in shows when the file is opened or restored, as it does
     * for a whole entry.
     */
    fun recover(id: String, folder: String, name: String): VaultEntry {
        val file = File(directory, id)
        // The id starts with the time it was added.
        val addedAt = id.substringBefore('-').toLongOrNull() ?: file.lastModified()
        return try {
            openSeekable(id).use { channel ->
                val head = ByteBuffer.allocate(SNIFF_BYTES)
                while (head.hasRemaining() && channel.read(head) > 0) Unit
                val ending = sniffExtension(head.array().copyOf(head.position()))?.let { ".$it" }.orEmpty()
                VaultEntry(id, "$folder/$name$ending", channel.size(), addedAt, VaultEntry.Damage.INFO)
            }
        } catch (e: IOException) {
            e.printStackTrace()
            VaultEntry(id, "$folder/$name", file.length(), addedAt, VaultEntry.Damage.CONTENT)
        }
    }

    /** False when the content is still there. An info file that stays alone goes with [purgeLeftovers]. */
    fun delete(entry: VaultEntry): Boolean {
        val content = File(directory, entry.id)
        val isGone = content.delete() || !content.exists()
        if (isGone) {
            File(directory, entry.id + INFO_SUFFIX).delete()
        }
        return isGone
    }

    // A crash while adding or deleting leaves a temp or info file that no entry points to.
    fun purgeLeftovers(now: Long = System.currentTimeMillis()) {
        for (file in directory.listFiles().orEmpty()) {
            val isLeftover = file.name.endsWith(TEMP_SUFFIX) || file.name.endsWith(INFO_SUFFIX) &&
                !File(directory, file.name.removeSuffix(INFO_SUFFIX)).exists()
            // Younger files may belong to an add that is still running.
            if (isLeftover && now - file.lastModified() > LEFTOVER_AGE_MILLIS) {
                file.delete()
            }
        }
    }

    internal fun writeTrace(temp: File, id: String, path: String, video: Boolean) {
        encrypt(temp, "trace/$id").use {
            it.write(if (video) 1 else 0)
            it.write(path.toByteArray())
        }
    }

    internal fun readTrace(record: File): Pair<String, Boolean> =
        decrypt(record, "trace/${record.name}").use {
            val type = it.read()
            if (type !in 0..1) throw IOException("Invalid vault trace")
            it.readBytes().decodeToString() to (type == 1)
        }

    // The associated data ties the ciphertext to its file name, so files cannot be swapped.
    @Throws(IOException::class)
    private fun encrypt(file: File, associatedData: String): OutputStream {
        val output = SyncingFileOutputStream(file)
        try {
            return aead.newEncryptingStream(output, associatedData.toByteArray())
        } catch (e: GeneralSecurityException) {
            output.close()
            throw IOException(e)
        }
    }

    @Throws(IOException::class)
    private fun decrypt(file: File, associatedData: String): InputStream {
        val input = file.inputStream()
        try {
            return aead.newDecryptingStream(input, associatedData.toByteArray())
        } catch (e: GeneralSecurityException) {
            input.close()
            throw IOException(e)
        }
    }

    @Throws(IOException::class)
    private fun readInfo(id: String): Properties = Properties().apply {
        decrypt(File(directory, id + INFO_SUFFIX), id + INFO_SUFFIX).use { load(it) }
    }

    private fun formatInfo(entry: VaultEntry, kept: Map<String, String>): Properties =
        Properties().apply {
            kept.forEach { (key, value) -> setProperty(KEY_KEPT + key, value) }
            setProperty(KEY_PATH, entry.originalPath)
            setProperty(KEY_SIZE, entry.size.toString())
            setProperty(KEY_ADDED_AT, entry.addedAt.toString())
        }

    private fun parseInfo(id: String, properties: Properties): VaultEntry? {
        val path = properties.getProperty(KEY_PATH) ?: return null
        val size = properties.getProperty(KEY_SIZE)?.toLongOrNull() ?: return null
        val addedAt = properties.getProperty(KEY_ADDED_AT)?.toLongOrNull() ?: return null
        return VaultEntry(id, path, size, addedAt)
    }

    // The original is deleted right after it was added, so the copy has to be on disk by then.
    private class SyncingFileOutputStream(file: File) : FilterOutputStream(FileOutputStream(file)) {
        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            out.write(buffer, offset, length)
        }

        override fun close() {
            (out as FileOutputStream).use {
                it.flush()
                it.fd.sync()
            }
        }
    }

    companion object {
        const val INFO_SUFFIX = ".info"
        private const val SNIFF_BYTES = 12
        const val TEMP_SUFFIX = ".tmp"
        const val LEFTOVER_AGE_MILLIS = 24L * 60 * 60 * 1000
        private const val KEY_PATH = "path"
        private const val KEY_SIZE = "size"
        private const val KEY_ADDED_AT = "addedAt"
        private const val KEY_KEPT = "kept."
    }
}

/** Like copyTo(), but a cancelled file job stops in the middle of a large file. */
@Throws(IOException::class)
fun InputStream.copyInterruptiblyTo(output: OutputStream): Long {
    val buffer = ByteArray(64 * 1024)
    var size = 0L
    while (true) {
        if (Thread.interrupted()) {
            throw InterruptedIOException()
        }
        val length = read(buffer)
        if (length < 0) {
            return size
        }
        output.write(buffer, 0, length)
        size += length
    }
}

/**
 * The file ending that [head], a file's first bytes, stands for; null when they tell nothing. Only for an entry that
 * lost its name: with an ending the right app opens it again.
 */
internal fun sniffExtension(head: ByteArray): String? {
    fun at(offset: Int, text: String) =
        head.size >= offset + text.length && text.indices.all { head[offset + it] == text[it].code.toByte() }
    return when {
        at(0, "\u00FF\u00D8\u00FF") -> "jpg"
        at(0, "\u0089PNG") -> "png"
        at(0, "GIF8") -> "gif"
        at(0, "RIFF") && at(8, "WEBP") -> "webp"
        at(0, "RIFF") && at(8, "WAVE") -> "wav"
        at(4, "ftyp") -> when {
            listOf("heic", "heix", "mif1", "msf1").any { at(8, it) } -> "heic"
            at(8, "avif") -> "avif"
            at(8, "qt  ") -> "mov"
            at(8, "M4A ") -> "m4a"
            else -> "mp4"
        }
        at(0, "\u001AE\u00DF\u00A3") -> "mkv"
        at(0, "%PDF") -> "pdf"
        at(0, "PK\u0003\u0004") -> "zip"
        at(0, "ID3") || at(0, "\u00FF\u00FB") || at(0, "\u00FF\u00F3") -> "mp3"
        at(0, "OggS") -> "ogg"
        at(0, "fLaC") -> "flac"
        else -> null
    }
}
