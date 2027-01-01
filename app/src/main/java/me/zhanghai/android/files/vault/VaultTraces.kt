/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Build
import coil.Coil
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.VideoThumbnailFetcher
import me.zhanghai.android.files.home.HomeActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.MpegTsSniffer
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.filelist.ShortcutTasks
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.trash.isLink
import me.zhanghai.android.files.util.extraPathUri
import me.zhanghai.android.files.viewer.image.EditedShareViewModel
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerPathsViewModel
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.MediaMemory
import me.zhanghai.android.files.viewer.MediaWindow
import me.zhanghai.android.files.viewer.PathChanges
import android.util.Log
import android.util.Base64
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributeView
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.readRecipeBytes
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.LoudnessAnalysis
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.getLastModifiedTime
import me.zhanghai.android.files.provider.common.getFileAttributeView
import me.zhanghai.android.files.provider.common.withVaultPartFile
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.M3u
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.pdf.PdfPageStore
import me.zhanghai.android.files.viewer.pdf.PdfShelf
import me.zhanghai.android.files.viewer.pdf.PdfPreviews
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.TextViewStore
import me.zhanghai.android.files.viewer.text.home.TextPins
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore
import org.json.JSONArray
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * What still names the file at [path] once it is in the vault. Collected before the move, so that [kept] goes into the
 * vault together with the file; [remove] takes away only what is in there, and only once the file itself is gone.
 * [putBackTraces] is the way back.
 */
internal class VaultTraces(
    private val path: Path, snapshot: VaultTraceSnapshot = VaultTraceSnapshot(listOf(path)), /** Drafts of texts. */ val notIts: Set<String> = emptySet()
) {
    val kept = LinkedHashMap<String, String>()

    private val removals = mutableListOf<() -> Unit>()
    private val editChecks = mutableListOf<() -> Boolean>()
    private val editRemovals = mutableListOf<() -> Unit>()
    // Only the fingerprints of recipes still awaiting unlink need to survive a process death.
    val pendingEdits = mutableMapOf<String, String>()
    private val localPicture = path.isLinuxPath && ImageFileUnits.isPicture(path)
    val video = hasVideoThumbnail(path)

    init {
        // Its unsaved text would stay outside of the vault.
        TextEditorActivity.requireNoDraft(path, notIts)
        attempt { kept[KEPT_TIME] = path.getLastModifiedTime().toMillis().toString() }
        snapshot.collect(path, kept, removals)
    }

    fun remove() = DeletedFiles().use { remove(it) }

    fun remove(batch: DeletedFiles) {
        removals.forEach { attempt(it) }
        batch.vaulted(path, video)
    }

    fun collectEdit() {
        if (localPicture) readEdits()
    }

    /** The caller holds the name lock and has checked the picture. Keep the editor out until unlink. */
    fun deleteOriginal(record: () -> Unit) {
        fun unlink() {
            record()
            // The checked recipes are removed below, never by the generic delete hook as well.
            ImageFileUnits.withoutRecipes { VolumeAccess.writablePath(path).delete() }
        }
        if (!localPicture) return unlink()
        synchronized(EditRecipeStore.operationLock) {
            if (editChecks.any { !it() }) throw FileInUseException(path.toString())
            unlink()
            if (editRemovals.isNotEmpty()) removeEdits()
        }
    }

    private fun removeEdits() {
        EditRecipeStore.invalidateLookup()
        editRemovals.forEach { remove ->
            try { remove() } catch (e: IOException) { ImageFileUnits.report(path, e) }
        }
    }

    private fun readEdits() {
        val picture = File(path.toString())
        val store = ImageFileUnits.store
        val files = store.filesFor(picture.toPath(), includeShadowed = true)
        editChecks += { store.filesFor(picture.toPath(), includeShadowed = true) == files }
        for ((ending, recipe) in files) {
            val key = "edit$ending"
            val file = recipe.toFile()
            val stamp = DuplicateStamp.read(file) ?: throw FileInUseException(file.path)
            val bytes = try { readRecipeBytes(recipe) } catch (e: IllegalArgumentException) {
                throw IOException("Cannot keep the whole edit", e)
            }
            if (!file.holds(bytes)) throw IOException("The edit changed")
            kept += vaultEditValues(mapOf(key to bytes))
            pendingEdits[file.path] = bytes.toByteString().sha256().hex()
            editChecks += { DuplicateStamp.read(file) == stamp }
            editRemovals += {
                // Not with java.nio, which a cancelled job interrupts: the picture is gone by now.
                if (DuplicateStamp.read(file) != stamp) throw IOException("The edit was saved again meanwhile")
                if (file.parentFile == picture.parentFile) {
                    java8.nio.file.Files.delete(VolumeAccess.writablePath(path.resolveSibling(file.name)))
                } else if (!file.delete()) {
                    throw IOException("Cannot delete the edit")
                }
                pendingEdits.remove(file.path)
            }
        }
    }
}

/** The encrypted entries need their own metadata before copying. Cleanup reads the then-current lists after
 * the move, including playlists created or renamed during the copy. */
internal class VaultTraceSnapshot(paths: List<Path>) {
    private val byPath = mutableMapOf<Path, MutableMap<String, String>>()
    private val playlists = mutableMapOf<Path, MutableMap<String, M3u.Positions>>()

    init {
        // Capture the most recent names even if a player save or rename was still queued.
        FilePlaceStore.drain()
        val local = paths.filter { it.isLinuxPath }.associateBy { M3u.normalize(it.toString()) }
        if (local.isNotEmpty()) {
            attempt { collectPlaylists(PlaylistStore.music(), KEPT_PLAYLIST, local) }
            attempt { collectPlaylists(PlaylistStore.video(), KEPT_VIDEO_PLAYLIST, local) }
        }
        attempt {
            val files = paths.associateBy { it.toString() } + paths.associateBy { it.toUri().toString() }
            TraceCleanup().forEachFilePreference { name, key, file, value ->
                files[file]?.let { path ->
                    byPath.getOrPut(path) { mutableMapOf() }["$KEPT_PREFERENCE$name/$key"] =
                        (if (value is Long) "L" else "S") + value
                }
            }
        }
    }

    fun collect(path: Path, kept: MutableMap<String, String>, removals: MutableList<() -> Unit>) {
        kept.putAll(byPath[path].orEmpty())
        val lists = playlists[path] ?: return
        val file = M3u.normalize(path.toString())
        for ((key, positions) in lists) {
            kept[key] = JSONArray(positions.entries(file).map { JSONArray(listOf(it.line, it.text)) }).toString()
            removals += { positions.remove(file) }
        }
    }

    private fun collectPlaylists(store: PlaylistStore, prefix: String, local: Map<String, Path>) {
        for (name in store.names()) attempt {
            val positions = store.entriesOf(name, local.keys)
            for (file in positions.files) {
                playlists.getOrPut(local.getValue(file)) { mutableMapOf() }[prefix + name] = positions
            }
        }
    }
}

/** As in AndroidFileTypeDetector, a local .ts file needs a look at the bytes before they go. */
internal fun hasVideoThumbnail(path: Path, payload: File? = null): Boolean {
    val direct = VolumeAccess.directPath(path)
    return direct.isLinuxPath && exactName(direct) &&
        hasVideoThumbnail(payload ?: File(direct.toString()), direct.toString())
}

private fun hasVideoThumbnail(file: File, original: String = file.path): Boolean {
    if (!original.endsWith(".ts", ignoreCase = true)) return MimeType.guessFromPath(original).isVideo
    return try {
        file.isFile && !file.isLink() && MpegTsSniffer.isMpegTs(file.path)
    } catch (e: IOException) {
        Log.w("VaultTraces", e.stackTraceWithoutMessages())
        false
    }
}

/** Only successful operations are recorded, even when the next one is cancelled. */
internal class DeletedFiles(private val fromPlayer: Boolean = false) : java.io.Closeable {
    private val gone = linkedSetOf<Path>()
    private val trashed = mutableListOf<TrashEntry>()

    private var videoRemoved = false

    /** Do not wait for the rest of the batch while a picture is visible or a decoder still has the file open. */
    @OptIn(UnstableApi::class)
    fun vaulted(path: Path, video: Boolean) {
        deleted(path, video)
        PdfPreviews.clear()
        PdfShelf.changed()
        val paths = setOf(path.toUri().toString(), VolumeAccess.directPath(path).toUri().toString())
        ImageViewerPathsViewModel.markVaulted(paths)
        MediaWindow.dispatch {
            AudioQueueRequests.forget(paths)
            ImageViewerActivity.forget(paths)
            VideoPlayerActivity.forget(paths)
            AudioPlaybackService.forgetOpen(paths)
        }
    }

    fun deleted(path: Path, video: Boolean) {
        if (!exactName(path)) return
        gone.add(path)
        gone.add(VolumeAccess.directPath(path))
        if (video) videoRemoved = true
    }

    fun trashed(entry: TrashEntry) {
        trashed.add(entry)
    }

    override fun close() {
        clean(journaled = false)
    }

    fun cleanVaultFiles(): Boolean = try {
        clean(journaled = true)
    } catch (e: Exception) {
        Log.w("VaultTraces", e.stackTraceWithoutMessages())
        false
    }

    @OptIn(UnstableApi::class)
    private fun clean(journaled: Boolean): Boolean = with(TraceCleanup()) {
        if (gone.isEmpty() && trashed.isEmpty()) return true
        val interrupted = Thread.interrupted()
        try {
            val uris = gone.mapTo(hashSetOf()) { it.toUri().toString() }
            if (uris.isNotEmpty()) {
                // Stop late saves first. Removing an item can itself trigger one last position event.
                attempt { AudioQueueRequests.forget(uris) }
                attempt { VideoPlayerActivity.forget(uris, fromPlayer) }
                attempt { AudioPlaybackService.forget(application, uris, fromPlayer, waitForQueue = journaled) }
            }
            val local = gone.filter { it.isLinuxPath }.mapTo(hashSetOf()) { it.toString() }
            if (local.isNotEmpty()) {
                attempt { MediaMemory.followFolders(PathChanges(local.associateWith { null })) }
                fun removeFrom(store: PlaylistStore) {
                    store.removeFromAll(local).forEach { error -> attempt { throw error } }
                }
                attempt { removeFrom(PlaylistStore.music()) }
                attempt { removeFrom(PlaylistStore.video()) }
            }
            if (gone.isNotEmpty()) {
                disableShortcuts(gone)
                attempt { forgetPreferences(gone, uris, journaled) }
            }
            // Trash can be undone. Only remove cached copies until the payload is permanently gone.
            for (entry in trashed) attempt {
                val payload = entry.file
                if (payload.isDirectory && !payload.isLink()) {
                    payload.walkTopDown().onEnter { !it.isLink() }.onFail { _, e -> throw e }
                        .filter { !it.isDirectory }
                        .forEach {
                            local.add(File(entry.originalPath, it.relativeTo(payload).path).path)
                            if (!videoRemoved && hasVideoThumbnail(it)) videoRemoved = true
                        }
                } else {
                    local.add(entry.originalPath)
                    if (!videoRemoved && hasVideoThumbnail(payload, entry.originalPath)) videoRemoved = true
                }
            }
            if (local.isNotEmpty()) attempt { EditedShareViewModel.forget(application.cacheDir, local) }
            clearDecodedImages()
            if (videoRemoved) attempt { VideoThumbnailFetcher.clearCache() }
            succeeded
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }
}

internal fun clearDecodedImages() {
    attempt { Coil.imageLoader(application).memoryCache?.clear() }
}

internal fun fileShortcutId(path: Path) = shortcutId(path.toString())

private fun shortcutId(path: String) = "file-" + path.encodeUtf8().sha256().hex()

// The launcher keeps its original ID even after a restore to a different name.
private const val SHORTCUT_TARGET = "me.zhanghai.android.files.extra.SHORTCUT_TARGET"

private fun TraceCleanup.disableShortcuts(paths: Set<Path>): Unit = synchronized(ShortcutTasks.pinnedLock) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    attempt {
        val manager = application.getSystemService(ShortcutManager::class.java)
        val pinned = manager.pinnedShortcuts
        if (pinned.isEmpty()) return@attempt
        val byUri = paths.associateBy { it.toUri().toString() }
        val byId = paths.associateBy(::fileShortcutId) + paths.associateBy { it.toString() }
        val matching = pinned.mapNotNull { pin ->
            if (!pin.isEnabled) return@mapNotNull null
            val uri = pin.intent?.extraPathUri
            val path = if (uri != null) byUri[uri] else byId[pin.id]
            path?.let { pin.id to fileShortcutId(it) }
        }
        if (matching.isEmpty()) return@attempt
        attempt {
            val neutral = matching.map { (id, fingerprint) ->
                ShortcutInfo.Builder(application, id)
                    .setShortLabel(application.getString(R.string.app_name))
                    .setIntent(Intent(application, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)
                        .putExtra(SHORTCUT_TARGET, fingerprint))
                    .build()
            }
            if (!manager.updateShortcuts(neutral)) throw IOException("Shortcut update throttled")
        }
        manager.disableShortcuts(matching.map { it.first }, application.getString(R.string.file_open_unavailable))
    }
}

internal fun restoreShortcuts(targets: Map<String, Path>): Unit = synchronized(ShortcutTasks.pinnedLock) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || targets.isEmpty()) return
    attempt {
        val manager = application.getSystemService(ShortcutManager::class.java)
        val pinned = manager.pinnedShortcuts
        if (pinned.isEmpty()) return@attempt
        // Older versions used the path itself as the ID.
        val byId = targets.mapKeys { shortcutId(it.key) } + targets
        val restored = pinned.mapNotNull { pin ->
            if (pin.isEnabled && pin.intent?.action != Intent.ACTION_MAIN) return@mapNotNull null
            val id = pin.intent?.getStringExtra(SHORTCUT_TARGET) ?: pin.id
            val target = byId[id] ?: return@mapNotNull null
            ShortcutInfo.Builder(application, pin.id)
                .setShortLabel(target.fileName.toString())
                .setIntent(OpenFileActivity.createShortcutIntent(target, MimeType.guessFromPath(target.toString())))
                .build()
        }
        if (restored.isEmpty()) return@attempt
        // Never enable the old target if updating the shortcut was throttled.
        if (!manager.updateShortcuts(restored)) throw IOException("Shortcut update throttled")
        manager.enableShortcuts(restored.map { it.id })
    }
}

private fun TraceCleanup.forEachFilePreference(visit: (String, String, String, Any?) -> Unit) {
    for ((name, fields) in FILE_PREFERENCES) attempt {
        val preferences = application.getSharedPreferences(name, Context.MODE_PRIVATE)
        for ((key, value) in preferences.all) {
            // The loudness of a song is kept under its path alone; before 1.4.0 its size and time followed.
            val file = if (name == LoudnessAnalysis.CACHE_NAME && value is String && '|' in value) {
                key
            } else {
                fileOfKey(key, fields)
            }
            visit(name, key, file, value)
        }
    }
}

private fun TraceCleanup.forgetFileEntries(paths: Set<Path>, uris: Set<String>, journaled: Boolean) {
    val names = paths.mapTo(hashSetOf()) { it.toString() }
    val removed = PathChanges(uris.associateWith { null })
    val edits = mutableMapOf<String, android.content.SharedPreferences.Editor>()
    fun edit(name: String) = edits.getOrPut(name) { application.getSharedPreferences(name, Context.MODE_PRIVATE).edit() }
    forEachFilePreference { name, key, file, value ->
        if (file in uris || file in names) {
            edit(name).remove(key)
        } else if (name == SubtitleStore.PREFERENCES_NAME && key.startsWith("film|") && value is String) {
            // A film that stays can refer to an external subtitle that went away.
            val updated = SubtitleStore.follow(value, removed)
            if (updated != value) edit(name).putString(key, updated)
        }
    }
    for (edit in edits.values) attempt {
        if (journaled) {
            if (!edit.commit()) throw IOException("Cannot remove file preferences")
        } else edit.apply()
    }
    attempt { PlayHistoryStore(application).forget(uris) }
    attempt { LongFormPositionStore(application).forget(uris) }
}

private fun TraceCleanup.forgetPreferences(paths: Set<Path>, uris: Set<String>, journaled: Boolean) {
    // Same worker as player saves, including the final ones queued on release. The vault journal
    // must not be retired until the removal has completed and the relevant stores have flushed.
    attempt { FilePlaceStore.onStoreThread { forgetFileEntries(paths, uris, journaled) } }
    if (journaled) attempt { OwnWindow.forget(application, uris) }
    // A PDF open beside the file list can queue another page save during the move.
    PdfPreviews.clear()
    attempt { PdfPageStore(application).forget(uris) }
    // Pins and recent visits are not part of the encrypted restore snapshot.
    attempt { PdfShelf(application).forget(uris) }
    attempt { TextPlaceStore(application).forget(uris) }
    attempt { TextViewStore(application).forget(uris) }
    attempt { TextPins().forget(uris) }
    // A commit waits for the stores' pending apply() writes. A kill before this point must replay the batch.
    if (journaled) for (name in listOf(
        VideoResumeStore.PREFERENCES_NAME, VideoWatchedStore.PREFERENCES_NAME,
        PlayHistoryStore.PREFERENCES_NAME, LongFormPositionStore.PREFERENCES_NAME,
        PlaybackStateStore.PREFERENCES_NAME, PdfPageStore.PREFERENCES_NAME, PdfShelf.RECENT, PdfShelf.PINS,
        TextPlaceStore.PREFERENCES_NAME, TextPins.NAME,
        TextViewStore.PREFERENCES_NAME
    )) attempt {
        if (!application.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit()) {
            throw IOException("Cannot flush playback state")
        }
    }
}

/** Keep trying independent stores after an error, but retain the journal for a retry at the next start. */
private class TraceCleanup {
    var succeeded = true
        private set

    fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            succeeded = false
            if (e is InterruptedException) Thread.currentThread().interrupt()
            Log.w("VaultTraces", "Not done for a file of the vault: ${e.stackTraceWithoutMessages()}")
        }
    }
}

private fun attempt(action: () -> Unit) = TraceCleanup().attempt(action)

/**
 * Where Ordo remembers something under a file's own key, always as a text or a time, and how many fields follow the
 * file in that key: "<file>|<size>|<time>", "<file>|<size>", "film|<file>" or "<file>".
 */
private val FILE_PREFERENCES = mapOf(
    VideoResumeStore.PREFERENCES_NAME to 2, VideoWatchedStore.PREFERENCES_NAME to 1,
    SubtitleStore.PREFERENCES_NAME to 0, PictureAdjustStore.PREFERENCES_NAME to 0, LoudnessAnalysis.CACHE_NAME to 2,
    PdfPageStore.PREFERENCES_NAME to 0, TextPlaceStore.PREFERENCES_NAME to 0, TextViewStore.PREFERENCES_NAME to 0
)

/** Counted from the end: the name of a file may have a "|" too. */
private fun fileOfKey(key: String, fields: Int): String =
    (1..fields).fold(key.removePrefix("film|")) { rest, _ -> rest.substringBeforeLast('|', "") }

private const val KEPT_TIME = "modified"
private const val KEPT_PLAYLIST = "playlist/"
private const val KEPT_VIDEO_PLAYLIST = "videoPlaylist/"
private const val KEPT_PREFERENCE = "preference/"

/** A recipe beside the picture can hide an older private one. Preserve both in the encrypted entry and its backup. */
internal val VAULT_EDIT_ENDINGS = listOf("", ".bak", ".shadowed", ".bak.shadowed")
    .associate { "edit$it" to EditRecipeStore.SUFFIX + it }

private fun editFiles(kept: Map<String, String>, picture: File, content: File = picture): Map<String, File> {
    val store = ImageFileUnits.store
    return VAULT_EDIT_ENDINGS.filterKeys { it in kept || "$it.raw" in kept }.mapValues { (key, ending) ->
        val suffix = ending.removePrefix(EditRecipeStore.SUFFIX).removeSuffix(".shadowed")
        val base = if (key.endsWith(".shadowed") || !EditRecipeStore.fitsBeside(picture.name + suffix)) {
            store.privateSidecarFor(picture.toPath(), content.toPath())
        } else store.sidecarFor(picture.toPath(), content.toPath())
        File(base.toString() + suffix)
    }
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
    // The part still has today's date. A private edit is keyed by path, size AND date.
    // Check the future key too, even if the vault contains only the unedited picture.
    val modified = kept[KEPT_TIME]?.toLongOrNull()
    if (content != null && modified != null && ImageFileUnits.isPicture(picture.name) &&
        ImageFileUnits.store.privateFilesFor(picture.toPath(), content.length(), modified).isNotEmpty()) return true
    // Before a restored picture exists its private sidecar name cannot be computed yet.
    val files = try {
        editFiles(kept, picture, content ?: picture)
    } catch (e: IOException) {
        if (content != null) throw e
        VAULT_EDIT_ENDINGS.mapValues { (_, ending) -> File(picturePath + ending) }
    }
    return files.any { (key, file) -> keptEditBytes(kept, key)?.let { file.exists() && !file.holds(it) } == true }
}

/** Only the published file gets its old date. A drive that takes no dates still gets the file. */
internal fun putBackTime(kept: Map<String, String>, file: Path) {
    val time = kept[KEPT_TIME]?.toLongOrNull() ?: return
    attempt {
        val view = file.getFileAttributeView(BasicFileAttributeView::class.java, LinkOption.NOFOLLOW_LINKS)
            ?: return@attempt
        view.setTimes(FileTime.fromMillis(time), null, null)
        // The rename may already have queued a gallery scan with the temporary date.
        if (file.isLinuxPath && exactName(file)) MediaScanner.scan(file.toFile())
    }
}

/** After [file] came out of the vault; may run again after a failure. The vault's copy must stay until this is through. */
@Throws(IOException::class)
internal fun putBackTraces(kept: Map<String, String>, originalPath: String, file: File, check: () -> Unit) {
    if (VAULT_EDIT_ENDINGS.keys.any { it in kept || "$it.raw" in kept }) {
        for ((key, edit) in editFiles(kept, file)) {
            val bytes = keptEditBytes(kept, key) ?: continue
            if (edit.holds(bytes)) continue
            edit.parentFile!!.mkdirs()
            withVaultPartFile(edit) { part ->
                FileOutputStream(part).use {
                    it.write(bytes)
                    it.fd.sync()
                }
                ImageFileUnits.withCheckedNames {
                    check()
                    if (edit.exists()) throw FileAlreadyExistsException(edit)
                    if (!part.renameTo(edit)) throw IOException("Cannot write the edit")
                    EditRecipeStore.invalidateLookup()
                }
            }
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
            if ((name == TextPlaceStore.PREFERENCES_NAME || name == TextViewStore.PREFERENCES_NAME) && !Settings.TEXT_REMEMBER_EDITED.valueCompat) continue
            val preferences = application.getSharedPreferences(name, Context.MODE_PRIVATE)
            if (preferenceKey in preferences) continue
            preferences.edit {
                val text = value.drop(1)
                if (value.startsWith("L")) putLong(preferenceKey, text.toLong()) else putString(preferenceKey, text)
            }
        }
    }
}
