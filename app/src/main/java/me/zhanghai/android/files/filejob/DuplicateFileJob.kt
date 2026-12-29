/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import java.io.IOException
import java8.nio.file.LinkOption
import java8.nio.file.Paths
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.provider.common.copyTo

/** A duplicate is always a single regular file. No tree walk, retries or fallback from trash to permanent. */
internal class DuplicateFileJob(
    val selection: DuplicateSelection, permanent: Set<String>, others: List<ScannedFile> = emptyList()
) : AnalysisFileJob(selection.root, selection.outgoing + others, permanent) {
    override val copyPaths = selection.outgoing.mapTo(hashSetOf()) { it.path }

    init {
        val kept = selection.kept.mapTo(hashSetOf()) { it.path }
        require(others.none { it.path in kept || it.path in copyPaths })
    }

    private val recreate = mutableMapOf<ScannedFile, ScannedFile>()
    override val undoCount get() = entries.size + recreate.size

    override fun run() {
        selection.run { file, keeper, stillSafe ->
            val done = remove(file, stillSafe)
            if (done && file.path in permanent) recreate[file] = keeper
            done
        }
        // An APK or file type page can include unrelated items beside the protected groups.
        super.run()
    }

    // Android/media cannot go into the shared trash. Copy back without replacing a new occupant.
    fun recreateCopies(): Int = recreate.count { (file, keeper) ->
        try {
            if (!selection.canRecreate(file, keeper)) return@count false
            Paths.get(keeper.path).copyTo(Paths.get(file.path), LinkOption.NOFOLLOW_LINKS)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
