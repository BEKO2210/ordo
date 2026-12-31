/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.content.Context
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.LoudnessAnalysis
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore

/** Same worker as the other places. A late save between the file operation and the player callback
 * already belongs to the new name. Never keep a process-wide alias once the player has caught up. */
internal object MediaMemory {
    private val pending = mutableListOf<PathChanges>()

    fun follow(uris: PathChanges, local: PathChanges, updatePlayers: () -> Unit) {
        synchronized(pending) {
            pending += uris
            val queue = PlaybackStateStore.revision
            FilePlaceStore.enqueue {
                // A saved queue must never open the trash payload. Restoring to the same name keeps its place.
                val trash = "/${Trash.DIRECTORY_NAME}/"
                if (uris.paths.none { (from, to) -> trash in from || to != null && trash in to }) {
                    PlaybackStateStore(application).follow(uris, queue)
                }
                moveEntries(uris, local)
            }
        }
        MediaWindow.dispatch {
            synchronized(pending) { pending.remove(uris) }
            updatePlayers()
        }
    }

    fun current(uri: String): String? = synchronized(pending) {
        var name = uri
        for (changes in pending) name = changes.after(name) ?: return null
        name
    }

    /** Called with the name known to the live player. Order saves and moves even during a swap. */
    fun save(uri: String, write: (String) -> Unit): Unit = synchronized(pending) {
        val name = current(uri) ?: return
        FilePlaceStore.enqueue { write(name) }
    }

    private fun moveEntries(uris: PathChanges, local: PathChanges) {
        // Compare the roots, not the parents of the individual films inside a renamed folder.
        val rename = uris.paths.all { (from, to) ->
            to == null || from.substringBeforeLast('/') == to.substringBeforeLast('/')
        }
        LongFormPositionStore(application).follow(uris)
        PlayHistoryStore(application).follow(uris)
        change(VideoResumeStore.PREFERENCES_NAME) { key, value ->
            val (uri, _) = VideoResumeStore.parseKey(key) ?: return@change key to value
            val target = uris.after(uri) ?: return@change null
            if (rename) target + key.substring(uri.length) to value
            else resumeKey(target, key)?.let { it to value }
        }
        change(PictureAdjustStore.PREFERENCES_NAME) { key, value ->
            filmKey(uris, key)?.let { it to value }
        }
        change(SubtitleStore.PREFERENCES_NAME) { key, value ->
            val target = filmKey(uris, key) ?: return@change null
            target to if (key.startsWith("film|") && value is String) SubtitleStore.follow(value, uris) else value
        }
        if (local.paths.isEmpty()) return
        change(VideoWatchedStore.PREFERENCES_NAME) { key, value ->
            val path = key.substringBeforeLast('|', "")
            local.after(path)?.let { it + key.substring(path.length) to value }
        }
        change(LoudnessAnalysis.CACHE_NAME) { key, value ->
            val current = value is String && '|' in value
            val path = if (current) key else key.substringBeforeLast('|', "").substringBeforeLast('|', "")
            val target = local.after(path) ?: return@change null
            if (path == target) return@change key to value
            val stamp = if (current) value.substringBeforeLast('|') else key.removePrefix("$path|")
            val updated = if (rename) stamp else newStamp(File(target), stamp) ?: return@change null
            if (current) target to "$updated|${value.substringAfterLast('|')}" else "$target|$updated" to value
        }
        followFolders(local)
        PlaylistStore.followUndo(local)
        val failures = listOf(PlaylistStore.music(), PlaylistStore.video()).flatMap { it.follow(local.paths) }
        if (failures.isNotEmpty()) mainExecutor.execute { application.showToast(R.string.music_playlist_failed) }
    }

    private fun filmKey(changes: PathChanges, key: String): String? =
        if (key.startsWith("film|")) changes.after(key.removePrefix("film|"))?.let { "film|$it" } else key

    fun followFolders(changes: PathChanges) {
        for (id in listOf(R.string.pref_key_music_extra_folders, R.string.pref_key_video_hidden_folders)) {
            val key = application.getString(id)
            val before = defaultSharedPreferences.getStringSet(key, null) ?: continue
            val after = before.mapNotNullTo(mutableSetOf(), changes::after)
            if (before != after) defaultSharedPreferences.edit().putStringSet(key, after).apply()
        }
    }

    /** Read a snapshot, remove all affected keys, then publish their replacements in a single edit. */
    private inline fun change(name: String, move: (String, Any) -> Pair<String, Any>?) {
        val prefs = application.getSharedPreferences(name, Context.MODE_PRIVATE)
        val remove = mutableListOf<String>()
        val put = mutableListOf<Pair<String, Any>>()
        for ((key, value) in prefs.all) {
            val next = move(key, value ?: continue)
            if (next != null && next.first == key && next.second == value) continue
            remove += key
            if (next != null) put += next
        }
        if (remove.isEmpty()) return
        val edit = prefs.edit()
        remove.forEach(edit::remove)
        for ((key, value) in put) when (value) {
            is String -> edit.putString(key, value)
            is Long -> edit.putLong(key, value)
        }
        edit.apply()
    }

    /** Preserve the old stamp if another move has already taken the file away again. */
    private fun newStamp(file: File, stamp: String): String? {
        if (!file.isFile) return stamp
        val size = file.length()
        if (stamp.substringBefore('|').toLongOrNull() != size) return null
        return "$size|${file.lastModified()}"
    }

    /** A rename cannot change the timestamp. A copy across volumes can round it. */
    fun resumeKey(uri: String, key: String): String? {
        val (old, size) = VideoResumeStore.parseKey(key) ?: return null
        if (uri == old) return key
        val stamp = key.substring(old.length + 1)
        if (uri.substringBeforeLast('/') == old.substringBeforeLast('/')) return "$uri|$stamp"
        val target = runCatching { URI.create(uri) }.getOrNull() ?: return null
        if (target.scheme == "file") {
            val file = runCatching { File(target) }.getOrNull() ?: return null
            return newStamp(file, stamp)?.let { "$uri|$it" }
        }
        val attributes = runCatching { Paths.get(target).readAttributes(BasicFileAttributes::class.java) }.getOrNull()
            ?: return "$uri|$stamp"
        if (attributes.size() != size) return null
        return VideoResumeStore.key(uri, size, attributes.lastModifiedTime().toMillis())
    }
}
