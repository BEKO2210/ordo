/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.content.Context
import android.util.Log
import android.util.Base64
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.readRecipeBytes
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.LoudnessAnalysis
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.getLastModifiedTime
import me.zhanghai.android.files.provider.common.setLastModifiedTime
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import me.zhanghai.android.files.viewer.audio.M3u
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.pdf.PdfPageStore
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore
import org.json.JSONArray

/**
 * What still names the file at [path] once it is in the vault. Collected before the move, so that [kept] goes into the
 * vault together with the file; [remove] takes away only what is in there, and only once the file itself is gone.
 * [putBackTraces] is the way back.
 */
internal class VaultTraces(private val path: Path) {
    val kept = LinkedHashMap<String, String>()

    /** Files that went into the vault with this one. */
    val removedFiles = mutableSetOf<Path>()

    private val removals = mutableListOf<() -> Unit>()
    private val editChecks = mutableListOf<() -> Boolean>()
    private val editRemovals = mutableListOf<() -> Unit>()

    init {
        attempt { kept[KEPT_TIME] = path.getLastModifiedTime().toMillis().toString() }
        if (path.isLinuxPath) {
            removals += { PlaylistStore.forgetUndo(path.toString()) }
            attempt { collectPlaylists(PlaylistStore.music(), KEPT_PLAYLIST) }
            attempt { collectPlaylists(PlaylistStore.video(), KEPT_VIDEO_PLAYLIST) }
        }
        attempt(::collectPreferences)
    }

    private val localPicture = path.isLinuxPath && ImageFileUnits.isPicture(path.fileName.toString())

    fun collectEdit() {
        if (localPicture) synchronized(EditRecipeStore.operationLock) { readEdits() }
    }

    fun deleteOriginal() {
        if (!localPicture) return ImageFileUnits.withoutRecipes { path.delete() }
        synchronized(EditRecipeStore.operationLock) {
            if (editChecks.any { !it() }) throw FileInUseException(path.toString())
            ImageFileUnits.withoutRecipes { path.delete() }
            removeEdits()
        }
    }

    private fun removeEdits() {
        if (editRemovals.isNotEmpty()) EditRecipeStore.invalidateLookup()
        editRemovals.forEach { remove ->
            try { remove() } catch (e: IOException) { ImageFileUnits.report(path, e) }
        }
    }

    fun remove() {
        removals.forEach { attempt(it) }
    }

    private fun readEdits() {
        val picture = File(path.toString())
        val store = ImageFileUnits.store
        val files = store.filesFor(picture.toPath())
        editChecks += { store.filesFor(picture.toPath()) == files }
        for ((ending, recipe) in files) {
            val key = if (ending.isEmpty()) "edit" else "edit.bak"
            val file = recipe.toFile()
            val bytes = try { readRecipeBytes(recipe) } catch (e: IllegalArgumentException) {
                throw IOException("Cannot keep the whole edit", e)
            }
            if (!file.holds(bytes)) throw IOException("The edit changed")
            kept += vaultEditValues(mapOf(key to bytes))
            editChecks += { file.holds(bytes) }
            editRemovals += {
                // Not with java.nio, which a cancelled job interrupts: the picture is gone by now.
                if (!file.holds(bytes)) throw IOException("The edit was saved again meanwhile")
                if (file.parentFile == picture.parentFile) {
                    val sibling = path.resolveSibling(file.name)
                    java8.nio.file.Files.delete(sibling)
                    removedFiles.add(sibling)
                } else if (!file.delete()) {
                    throw IOException("Cannot delete the edit")
                }
            }
        }
    }

    private fun collectPlaylists(store: PlaylistStore, prefix: String) {
        removals += { store.removeFromAll(path.toString()).forEach { error -> attempt { throw error } } }
        for (name in store.names()) {
            // One list that cannot be read is no reason to leave the song in the others.
            attempt {
                val entries = store.entriesOf(name, path.toString())
                if (entries.isNotEmpty()) {
                    kept[prefix + name] =
                        JSONArray(entries.map { JSONArray(listOf(it.line, it.text)) }).toString()
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun collectPreferences() {
        val uri = path.toUri().toString()
        for ((name, fields) in FILE_PREFERENCES) {
            val preferences = application.getSharedPreferences(name, Context.MODE_PRIVATE)
            for ((key, value) in preferences.all) {
                // The loudness of a song is kept under its path alone; before 1.4.0 its size and time followed.
                val file = if (name == LoudnessAnalysis.CACHE_NAME && value is String && '|' in value) {
                    key
                } else {
                    fileOfKey(key, fields)
                }
                if (file != uri && file != path.toString()) continue
                kept["$KEPT_PREFERENCE$name/$key"] = (if (value is Long) "L" else "S") + value
                removals += { preferences.edit { remove(key) } }
            }
        }
        // Not kept: only what was played when, and a place in an audiobook, which goes with a missing file anyway.
        removals += { PlayHistoryStore(application).forget(uri) }
        removals += { LongFormPositionStore(application).forget(uri) }
        removals += { AudioPlaybackService.forget(application, uri) }
        removals += { VideoPlayerActivity.forget(uri) }
        // Above only if it was there before the move: a PDF open beside the file list saves its page when it is left.
        removals += { PdfPageStore(application).forget(uri) }
    }
}

private fun attempt(action: () -> Unit) {
    try {
        action()
    } catch (e: Exception) {
        Log.w("VaultTraces", "Not done for a file of the vault: ${e.stackTraceWithoutMessages()}")
    }
}

/**
 * Where Ordo remembers something under a file's own key, always as a text or a time, and how many fields follow the
 * file in that key: "<file>|<size>|<time>", "<file>|<size>", "film|<file>" or "<file>".
 */
private val FILE_PREFERENCES = mapOf(
    VideoResumeStore.PREFERENCES_NAME to 2, VideoWatchedStore.PREFERENCES_NAME to 1,
    SubtitleStore.PREFERENCES_NAME to 0, PictureAdjustStore.PREFERENCES_NAME to 0, LoudnessAnalysis.CACHE_NAME to 2,
    PdfPageStore.PREFERENCES_NAME to 0
)

/** Counted from the end: the name of a file may have a "|" too. */
private fun fileOfKey(key: String, fields: Int): String =
    (1..fields).fold(key.removePrefix("film|")) { rest, _ -> rest.substringBeforeLast('|', "") }

private const val KEPT_TIME = "modified"
private const val KEPT_PLAYLIST = "playlist/"
private const val KEPT_VIDEO_PLAYLIST = "videoPlaylist/"
private const val KEPT_PREFERENCE = "preference/"

/** The edit of a picture and the one an older Ordo could not read (EditRecipeStore), by their key in [VaultTraces.kept]. */
internal val VAULT_EDIT_ENDINGS =
    mapOf("edit" to EditRecipeStore.SUFFIX, "edit.bak" to "${EditRecipeStore.SUFFIX}.bak")

private fun editFiles(picture: File, content: File = picture): Map<String, File> {
    val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
    val edit = store.sidecarFor(picture.toPath(), content.toPath()).toFile()
    return VAULT_EDIT_ENDINGS.mapValues { File(edit.path.removeSuffix(EditRecipeStore.SUFFIX) + it.value) }
}

private fun File.holds(bytes: ByteArray): Boolean =
    isFile && length() == bytes.size.toLong() && readBytes().contentEquals(bytes)

internal fun vaultEditValues(edits: Map<String, ByteArray>): Map<String, String> = edits.entries.associate { (key, bytes) ->
    val text = bytes.decodeToString()
    if (text.toByteArray().contentEquals(bytes)) key to text
    else "$key.raw" to Base64.encodeToString(bytes, Base64.NO_WRAP)
}

internal fun keptEditBytes(kept: Map<String, String>, key: String): ByteArray? =
    kept["$key.raw"]?.let { Base64.decode(it, Base64.NO_WRAP) } ?: kept[key]?.toByteArray()

/** Whether an edit already lies where the one in [kept] would go with its picture at [picturePath]. */
internal fun isEditPlaceTaken(kept: Map<String, String>, picturePath: String, content: File? = null): Boolean {
    val picture = File(picturePath)
    // Before a restored picture exists its private sidecar name cannot be computed yet.
    val files = try {
        editFiles(picture, content ?: picture)
    } catch (e: IOException) {
        if (content != null) throw e
        VAULT_EDIT_ENDINGS.mapValues { (_, ending) -> File(picturePath + ending) }
    }
    return files.any { (key, file) -> keptEditBytes(kept, key)?.let { file.exists() && !file.holds(it) } == true }
}

/** The file's own date, for [part] on its way out of the vault. A drive that takes no dates still gets the file. */
internal fun putBackTime(kept: Map<String, String>, part: Path) {
    val time = kept[KEPT_TIME]?.toLongOrNull() ?: return
    attempt { part.setLastModifiedTime(FileTime.fromMillis(time)) }
}

/** After [file] came out of the vault; may run again after a failure. The vault's copy must stay until this is through. */
@Throws(IOException::class)
internal fun putBackTraces(kept: Map<String, String>, originalPath: String, file: File) {
    if (VAULT_EDIT_ENDINGS.keys.any { keptEditBytes(kept, it) != null }) synchronized(EditRecipeStore.operationLock) {
        EditRecipeStore.invalidateLookup()
        for ((key, edit) in editFiles(file)) {
            val bytes = keptEditBytes(kept, key) ?: continue
            if (edit.holds(bytes)) continue
            edit.parentFile!!.mkdirs()
            withPartFile(edit.parentFile!!) { part ->
                FileOutputStream(part).use {
                    it.write(bytes)
                    it.fd.sync()
                }
                if (edit.exists()) throw FileAlreadyExistsException(edit)
                if (!part.renameTo(edit)) throw IOException("Cannot write the edit")
            }
            LinuxCopyMove.syncDirectoryOf(edit.path)
            LinuxCopyMove.syncDirectoryOf(edit.parentFile!!.path)
        }
        // File lists and the gallery may have shown the picture before its edit was there.
        ImageRecipeChanges.notifyChanged()
    }
    for ((key, value) in kept) {
        if (key.startsWith(KEPT_PLAYLIST) || key.startsWith(KEPT_VIDEO_PLAYLIST)) {
            val video = key.startsWith(KEPT_VIDEO_PLAYLIST)
            val store = if (video) PlaylistStore.video() else PlaylistStore.music()
            val prefix = if (video) KEPT_VIDEO_PLAYLIST else KEPT_PLAYLIST
            val json = JSONArray(value)
            val entries = List(json.length()) { json.getJSONArray(it).run { M3u.Entry(getInt(0), getString(1)) } }
            // The song itself is back: a list that cannot be written must not hold it in the vault.
            attempt { store.putBack(key.removePrefix(prefix), file.path, entries) }
        } else if (key.startsWith(KEPT_PREFERENCE) && file.path == originalPath) {
            val (name, preferenceKey) = key.removePrefix(KEPT_PREFERENCE).split('/', limit = 2)
            val preferences = application.getSharedPreferences(name, Context.MODE_PRIVATE)
            if (preferenceKey in preferences) continue
            preferences.edit {
                val text = value.drop(1)
                if (value.startsWith("L")) putLong(preferenceKey, text.toLong()) else putString(preferenceKey, text)
            }
        }
    }
}
