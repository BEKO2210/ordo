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
import me.zhanghai.android.files.viewer.MediaWindow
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
    fun moved(source: Path, target: Path) = renamed(source, target)

    /** For good. What was typed and not saved was not in the file: it stays under "Not saved". */
    fun deleted(path: Path) = renamed(path, null)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun renamed(source: Path, target: Path?) {
        val from = nameOf(source)
        val to = target?.let(::nameOf)
        // Windows first: what they keep from now on is kept under the new name.
        if (to != null) {
            val mediaMove = "/${Trash.DIRECTORY_NAME}/" !in to
            if (mediaMove) ImageViewerPathsViewModel.follow(from, to)
            TextEditorViewModel.windows.forEach { it.follow(from, to) }
            TextEditorActivity.followPdfs(from, to)
            // Trash is reversible. Never replace a saved song by the trash payload.
            if (mediaMove) MediaWindow.dispatch {
                AudioQueueRequests.follow(from, to)
                VideoPlayerActivity.follow(from, to)
                AudioPlaybackService.follow(application, from, to)
            }
            TextDrafts.rename { Renamed.of(it, from, to) }
            PdfShelf(application).moved(from, to)
        }
        // On Android 7–10, even a local card may have been renamed through its document tree.
        val local = to?.takeIf { VolumeAccess.directPath(target).isLinuxPath }
        for (store in listOf(TextPlaceStore(application), TextViewStore(application), TextPins())) {
            store.scheduleRename { Renamed.of(it, from, local) }
        }
        if (to != null) inPlaceWrites.renameKept { (Renamed.of(nameOf(it), from, to) as? Renamed.To)?.let { moved -> Paths.get(URI(moved.name)) } }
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
