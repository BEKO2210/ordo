/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.net.Uri
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.viewer.MediaMemory
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.viewer.image.ImageViewerPathsViewModel
import me.zhanghai.android.files.viewer.text.home.TextPins
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.viewer.pdf.PdfShelf
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.Renamed

/**
 * Whether Ordo may list this text once its editor is left ("Last edited"). Not one in the vault, a hidden one, one on a server or
 * in an archive, nor one that another app handed over ([externalRoots]).
 */
internal fun mayRemember(file: Path, externalRoots: List<String>?): Boolean =
    externalRoots == null && file.isLinuxPath && "/." !in file.toString() && !application.isAppPrivatePath(file)

/**
 * Every way in which Ordo moves or deletes a file ends here, right after it: what is open, unsaved or remembered of texts goes with them, also
 * with a folder they are in. The order of the calls is kept. Should the process end in between, a draft stays under its last name.
 */
internal object TextMemory {
    fun moved(source: Path, target: Path, finishingDirectory: Boolean = false) {
        val from = nameOf(source)
        val to = nameOf(target)
        // On Android 7–10, even a local card may have been renamed through its document tree.
        val local = VolumeAccess.directPath(target).isLinuxPath
        val sourcePath = FolderColors.key(source)
        val targetPath = FolderColors.key(target)
        val paths = when {
            sourcePath != null -> mapOf(sourcePath to targetPath)
            // A non-local file can still overwrite a local file with watched marks or playlist entries.
            targetPath != null && !finishingDirectory -> mapOf(targetPath to null)
            else -> emptyMap()
        }
        follow(
            PathChanges(mapOf(from to to)), PathChanges(paths), "/${Trash.DIRECTORY_NAME}/" !in to,
            local, finishingDirectory
        )
        if (!local) forgetPlaces(from)
    }

    /** Local names only. A window, draft or saved queue never sees a staging path. */
    fun moved(changes: Map<Path, Path>) {
        val paths = changes.mapNotNull { (from, to) -> FolderColors.key(from)?.let { it to FolderColors.key(to) } }
        follow(PathChanges(changes.entries.associate { nameOf(it.key) to nameOf(it.value) }), PathChanges(paths.toMap()), true)
    }

    /** For good. What was typed and not saved was not in the file: it stays under "Not saved". */
    fun deleted(path: Path, batched: Boolean = false) {
        val uri = nameOf(path)
        forgetPlaces(uri)
        // DeleteFileJob already cleans all removed files in one go (DeletedFiles).
        if (batched) return
        val changes = PathChanges(mapOf(uri to null))
        val paths = FolderColors.key(path)?.let { mapOf(it to null) }.orEmpty()
        MediaMemory.follow(changes, PathChanges(paths)) { players(changes, true) }
    }

    private fun forgetPlaces(from: String) = places { Renamed.of(it, from, null) }

    private fun places(renamed: (String) -> Renamed) {
        for (store in listOf(TextPlaceStore(application), TextViewStore(application), TextPins())) {
            store.scheduleRename(renamed)
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun players(changes: PathChanges, mediaMove: Boolean) {
        if (mediaMove) AudioQueueRequests.follow(changes)
        VideoPlayerActivity.follow(changes)
        AudioPlaybackService.follow(changes)
    }

    private fun follow(
        changes: PathChanges, paths: PathChanges, mediaMove: Boolean, local: Boolean = true,
        finishingDirectory: Boolean = false
    ) {
        // Windows first: what they keep from now on is kept under the new name.
        if (mediaMove) ImageViewerPathsViewModel.follow(changes)
        TextEditorViewModel.windows.forEach { it.follow(changes) }
        TextEditorActivity.followPdfs(changes)
        // A recursive move reports the children first. They already belong at the destination.
        val media = if (finishingDirectory) changes else changes.replacingTargets()
        MediaMemory.follow(media, if (finishingDirectory) paths else paths.replacingTargets()) {
            players(media, mediaMove)
        }
        TextDrafts.rename(changes)
        PdfShelf(application).moved(changes)
        if (local) places(changes)
        inPlaceWrites.renameKept { (changes(nameOf(it)) as? Renamed.To)?.let { moved -> Paths.get(URI(moved.name)) } }
    }
}

/** The address of [file] as people read it. */
internal fun readable(file: Path): String = if (file.isLinuxPath) file.toString() else Uri.decode(file.toUri().toString())

/** The line (from 0) each text was left at after something was written into it: "Last edited" of Ordo Text. */
internal class TextPlaceStore(context: Context) : FilePlaceStore(context, PREFERENCES_NAME, keepsStart = true) {
    companion object {
        const val PREFERENCES_NAME = "text_places"

        /** Notes that [file] was left at a line, counted on the worker; as a new entry only once it was [edited]. */
        fun leave(file: Path, edited: Boolean, line: () -> Int) =
            TextPlaceStore(application).scheduleSave(nameOf(file), isNew = edited && Settings.TEXT_REMEMBER_EDITED.valueCompat, place = line)
    }
}
