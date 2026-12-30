/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.io.RandomAccessFile
import java.util.UUID
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java.util.logging.Level
import java.util.logging.Logger
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.id3.valuepair.ImageFormats
import org.jaudiotagger.tag.images.ArtworkFactory
import org.jaudiotagger.tag.reference.ID3V2Version
import org.jaudiotagger.tag.reference.PictureTypes
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.withPartFile

/** The fields Ordo Music edits, in the order the editor shows them. */
enum class TagField(internal val key: FieldKey, val numeric: Boolean = false) {
    TITLE(FieldKey.TITLE),
    ARTIST(FieldKey.ARTIST),
    ALBUM(FieldKey.ALBUM),
    ALBUM_ARTIST(FieldKey.ALBUM_ARTIST),
    TRACK(FieldKey.TRACK, true),
    TRACK_TOTAL(FieldKey.TRACK_TOTAL, true),
    DISC(FieldKey.DISC_NO, true),
    YEAR(FieldKey.YEAR),
    GENRE(FieldKey.GENRE),
    LYRICS(FieldKey.LYRICS)
}

class Cover(val data: ByteArray, val mimeType: String)

/** What a file says: every field (empty when missing) and its front cover, if any. */
data class SongTags(val fields: Map<TagField, String>, val cover: Cover?) {
    operator fun get(field: TagField): String = fields[field].orEmpty()
}

sealed class CoverChange {
    object Keep : CoverChange()
    object Remove : CoverChange()
    class Set(val cover: Cover) : CoverChange()
}

/** Only what the user changed: a field with "" is cleared, a field not in the map stays as it is in each file. */
class TagChanges(val fields: Map<TagField, String>, val cover: CoverChange = CoverChange.Keep) {
    val isEmpty: Boolean
        get() = fields.isEmpty() && cover is CoverChange.Keep
}

internal class SongChangedException(file: File, cause: Throwable? = null) :
    IOException("$file changed since it was opened", cause)

/** Remounting a volume may change file keys and timestamps without changing a song. */
class SongFileStamp private constructor(private val size: Long, internal val digest: ByteArray) {
    companion object {
        fun capture(file: File): SongFileStamp {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    digest.update(buffer, 0, count)
                }
            }
            return SongFileStamp(size, digest.digest())
        }
    }

    internal fun requireSize(file: File) {
        if (!file.isFile || file.length() != size) throw SongChangedException(file)
    }

    fun requireCurrent(file: File): SongFileStamp {
        requireSize(file)
        val current = try {
            capture(file)
        } catch (e: IOException) {
            throw SongChangedException(file, e)
        }
        if (current.size != size || !digest.contentEquals(current.digest)) throw SongChangedException(file)
        return current
    }
}

/** A song [SongTagIo.write] just changed, and its [backup] for undo. */
class SongEdit(
    val file: File,
    val backup: File,
    private val stamp: SongFileStamp? = if (file.isFile) SongFileStamp.capture(file) else null
) {

    internal fun requireCurrent() = (stamp ?: throw SongChangedException(file)).requireCurrent(file)

    val isCurrent: Boolean
        get() = try {
            requireCurrent()
            true
        } catch (e: SongChangedException) {
            false
        }
}

enum class TagProblem { YEAR, NUMBER, TRACK_ABOVE_TOTAL }

/**
 * Reads and writes tags with jaudiotagger (LGPL-2.1+): ID3v2 in MP3, Vorbis comments in FLAC and Ogg Vorbis, MP4
 * atoms in M4A. A save never touches the original until a copy with the new tags has been written and read back:
 * the copy then replaces the original by a rename in the same folder, and the original's bytes are kept as a backup
 * for undo.
 */
object SongTagIo {
    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        TagOptionSingleton.getInstance().apply {
            // AWT/ImageIO do not exist on Android; covers are passed as bytes.
            setAndroid(System.getProperty("java.vm.vendor").orEmpty().contains("Android", true))
            // ID3v2.3 is what every player and Android's media scanner read.
            setID3V2Version(ID3V2Version.ID3_V23)
        }
    }

    fun isEditableFormat(file: File): Boolean = TagEditRules.isEditableFormat(file.extension)

    internal fun readAudio(file: File): org.jaudiotagger.audio.AudioFile {
        if (file.extension.lowercase() !in setOf("m4a", "m4b", "mp4")) return AudioFileIO.read(file)
        checkMp4Boxes(file)
        return try {
            AudioFileIO.read(file)
        } catch (e: RuntimeException) {
            // The MP4 reader also reports malformed child boxes as unchecked buffer and position errors.
            throw IOException("Invalid MP4 metadata", e)
        }
    }

    // The reader allocates ftyp and moov from their declared lengths before checking for EOF.
    // Skip media data by offset, including extended-size boxes in large files.
    private fun checkMp4Boxes(file: File) = RandomAccessFile(file, "r").use { input ->
        val end = input.length()
        var offset = 0L
        var remaining = 32L * 1024 * 1024 // The tag reader can hold two copies of the metadata.
        while (end - offset >= 8) {
            input.seek(offset)
            val size = input.readInt().toLong() and 0xffffffffL
            val type = input.readInt()
            val length = when (size) {
                0L -> end - offset
                1L -> input.readLong()
                else -> size
            }
            val readWhole = type == 0x66747970 || type == 0x6d6f6f76 // ftyp, moov
            if (length < input.filePointer - offset || length > end - offset) {
                if (readWhole) throw IOException("Invalid MP4 box length")
                return@use // A song cut off in its sound, or bytes after the last box: the tags before it are fine.
            }
            if (readWhole) {
                remaining -= length
                if (remaining < 0) throw IOException("MP4 metadata too large")
            }
            offset += length
        }
    }

    fun read(file: File): SongTags {
        val tag = readAudio(file).tag
        val fields = TagField.entries.associateWith { field ->
            tag?.let { runCatching { it.getFirst(field.key) }.getOrNull() }.orEmpty().trim()
        }
        val artwork = tag?.firstArtwork
        val cover = artwork?.binaryData?.takeIf { it.isNotEmpty() }
            ?.let { Cover(it, artwork.mimeType?.takeIf(String::isNotBlank) ?: ImageFormats.getMimeTypeForBinarySignature(it)) }
        return SongTags(fields, cover)
    }

    /**
     * Writes [changes] into [file]. Returns the backup of the original (in [backupDir]) for undo. On any failure the
     * original is untouched and the exception is thrown. [beforeReplace] sees the verified copy before publication.
     */
    fun write(
        file: File,
        changes: TagChanges,
        backupDir: File,
        openStamp: SongFileStamp = SongFileStamp.capture(file),
        beforeReplace: (File) -> Unit = {}
    ): File =
        withPartFile(partDirectory(file, backupDir), file.extension) { temp ->
            // Check the bytes once, at the last possible moment inside replace().
            openStamp.requireSize(file)
            file.copyTo(temp)
            val audio = try {
                readAudio(temp)
            } catch (e: Exception) {
                // A replacement may not even be a song anymore.
                openStamp.requireCurrent(file)
                throw e
            }
            val tag = audio.tagOrCreateAndSetDefault
            for ((field, value) in changes.fields) {
                if (value.isBlank()) tag.deleteField(field.key) else tag.setField(field.key, value.trim())
            }
            when (val cover = changes.cover) {
                CoverChange.Keep -> {}
                CoverChange.Remove -> tag.deleteArtworkField()
                is CoverChange.Set -> {
                    tag.deleteArtworkField()
                    tag.setField(ArtworkFactory.getNew().apply {
                        binaryData = cover.cover.data
                        mimeType = cover.cover.mimeType
                        pictureType = PictureTypes.DEFAULT_ID
                    })
                }
            }
            audio.commit()
            verify(read(temp), changes)
            beforeReplace(temp)
            backupDir.mkdirs()
            val backup = File(backupDir, "${UUID.randomUUID()}.${file.extension}")
            file.copyTo(backup)
            try {
                replace(file, temp) { openStamp.requireCurrent(file) }
            } catch (e: SongChangedException) {
                backup.delete()
                throw e
            } catch (e: ReplaceException) {
                // Only when the original is back in place: otherwise the backup is the safe copy and stays.
                if (e.originalInPlace) backup.delete()
                throw e
            }
            backup
        }

    /**
     * Puts the original back (undo), the same way: a copy next to it, then a rename. A file another app has changed or
     * replaced since then stays: it is the newer one.
     */
    fun restore(edit: SongEdit) {
        val file = edit.file
        withPartFile(partDirectory(file, edit.backup.parentFile!!), file.extension) { temp ->
            edit.backup.copyTo(temp)
            replace(file, temp) { edit.requireCurrent() }
        }
    }

    // The tags are written with java.io, which an SD card before Android 11 only allows for reading.
    private fun partDirectory(file: File, own: File): File =
        if (VolumeAccess.volumeOf(Paths.get(file.path)) == null) file.parentFile!! else own.also { it.mkdirs() }

    /**
     * Puts [temp] in [file]'s place. The original is renamed aside first, never overwritten by a rename: on Android's
     * media storage a rename over an existing song left MediaStore's row (title, date) as it was, and no later scan
     * read the new tags (Galaxy A15, Android 16, rc1d). Moved aside, the new file gets its own row and the scan fills it.
     */
    @Synchronized
    private fun replace(file: File, temp: File, checkCurrent: () -> Unit) {
        temp.sync()
        checkCurrent()
        val target = VolumeAccess.writablePath(Paths.get(file.path))
        if (target.isDocumentPath) {
            // A whole copy beside the song first, then the names change, and back when that fails (ForeignCopyMove).
            try {
                Paths.get(temp.path).copyTo(target, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                throw ReplaceException("Could not replace $file: ${e.message}", originalInPlace = file.exists())
                    .apply { initCause(e) }
            }
            return
        }
        // Recorded before it moves: when the process ends in between, the next start gives the song its name back.
        val old = File(file.parentFile, ForeignCopyMove.uniqueBackupName(file.name))
        val record = PartFileJournal.replaceRecord(file.path, old.path)
        replaceJournal?.record(record)
        try {
            replace(file, temp, old)
        } finally {
            if (file.exists()) replaceJournal?.forget(record) else replaceJournal?.release(record)
        }
    }

    private fun replace(file: File, temp: File, old: File) {
        if (!file.renameTo(old)) throw ReplaceException("Could not replace $file", originalInPlace = true)
        if (!temp.renameTo(file)) {
            // Back to its path: by rename, else by copy; only if both fail it stays next to it, and the message names it.
            val back = old.renameTo(file) ||
                runCatching { old.copyTo(file, overwrite = true) }.onSuccess { old.delete() }.isSuccess
            if (!back) {
                throw ReplaceException("Could not replace $file; the original is kept as $old", originalInPlace = false)
            }
            throw ReplaceException("Could not replace $file", originalInPlace = true)
        }
        old.delete()
    }

    private class ReplaceException(message: String, val originalInPlace: Boolean) : IOException(message)

    private fun verify(written: SongTags, changes: TagChanges) {
        for ((field, value) in changes.fields) {
            val expected = value.trim()
            val actual = written[field]
            val same = if (field.numeric && expected.isNotEmpty()) {
                expected.toIntOrNull() == actual.toIntOrNull()
            } else {
                expected == actual
            }
            if (!same) throw IOException("$field reads back as \"$actual\", not \"$expected\"")
        }
        when (val cover = changes.cover) {
            CoverChange.Keep -> {}
            CoverChange.Remove -> if (written.cover != null) throw IOException("The cover is still there")
            is CoverChange.Set -> if (written.cover?.data?.contentEquals(cover.cover.data) != true) {
                throw IOException("The cover reads back differently")
            }
        }
    }

    /** One value per field for several files: the common value, or null where they differ ("Several values"). */
    fun merge(tags: List<SongTags>): Map<TagField, String?> =
        TagField.entries.associateWith { field -> tags.map { it[field] }.distinct().singleOrNull() }

    /** The changes between what the editor started with ([original], null = differing) and what it holds now. */
    fun changes(original: Map<TagField, String?>, edited: Map<TagField, String>, cover: CoverChange): TagChanges =
        TagChanges(
            edited.filter { (field, value) ->
                val before = original[field]
                // A field with several values only changes when the user typed a new one.
                if (before == null) value.isNotBlank() else value.trim() != before
            }.mapValues { it.value.trim() },
            cover
        )

    fun validate(fields: Map<TagField, String>): Map<TagField, TagProblem> {
        val problems = mutableMapOf<TagField, TagProblem>()
        fields[TagField.YEAR]?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (!Regex("\\d{4}").matches(it)) problems[TagField.YEAR] = TagProblem.YEAR
        }
        for (field in listOf(TagField.TRACK, TagField.TRACK_TOTAL, TagField.DISC)) {
            val value = fields[field]?.trim().orEmpty()
            if (value.isNotEmpty() && (value.toIntOrNull() ?: 0) !in 1..999) problems[field] = TagProblem.NUMBER
        }
        val track = fields[TagField.TRACK]?.trim()?.toIntOrNull()
        val total = fields[TagField.TRACK_TOTAL]?.trim()?.toIntOrNull()
        if (track != null && total != null && track > total && TagField.TRACK !in problems) {
            problems[TagField.TRACK] = TagProblem.TRACK_ABOVE_TOTAL
        }
        return problems
    }
}
