/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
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
 * with a folder they are in. The order of the calls is kept. Should the process end in between, a draft still knows its file by what it is ([TextOrigin]).
 */
internal object TextMemory {
    fun moved(source: Path, target: Path) = renamed(source, target)

    /** For good. Who deletes a text does not want to keep what was written in it either. */
    fun deleted(path: Path) = renamed(path, null)

    private fun renamed(source: Path, target: Path?) {
        val from = nameOf(source)
        val to = target?.let(::nameOf)
        // Windows first: what they keep from now on is kept under the new name.
        if (target != null) TextEditorViewModel.windows.forEach { it.follow(from, nameOf(target)) }
        TextDrafts.rename { Renamed.of(it, from, to) }
        // On a server nothing is remembered.
        TextPlaceStore(application).scheduleRename { Renamed.of(it, from, to?.takeIf { target.isLinuxPath }) }
        if (target != null) inPlaceWrites.renameKept(source, target)
    }
}

/** The line (from 0) each text was left at after something was written into it: "Last edited" of Ordo Text. */
internal class TextPlaceStore(context: Context) : FilePlaceStore(context, PREFERENCES_NAME, keepsStart = true) {
    companion object {
        const val PREFERENCES_NAME = "text_places"

        /** Notes that [file] was left at a line, counted on the worker; as a new entry only once it was [edited]. */
        fun leave(file: Path, edited: Boolean, line: () -> Int) =
            TextPlaceStore(application).scheduleSave(nameOf(file), isNew = edited && Settings.TEXT_REMEMBER_EDITED.valueCompat, place = line)
    }
}
