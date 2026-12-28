/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** An atomic move on the same volume must count as a finished file in the summary. */
class MoveAtomicCountTest : FileJobTestBase() {
    @Test
    fun atomicMergeMoveCountsFilesThatMovedWithoutCopy() {
        val source = dir("src/album").also {
            file("keep.txt", "keep", it)
            file("skip.txt", "new", it)
        }
        file("target/album/skip.txt", "old")
        val target = dir("target")
        val prompts = ScriptedPrompts().apply {
            onConflict = { sourceFile, _ ->
                when {
                    sourceFile.attributesNoFollowLinks.isDirectory ->
                        ConflictResult(FileJobConflictAction.MERGE_OR_REPLACE, null, false)
                    sourceFile.path.fileName.toString() == "skip.txt" ->
                        ConflictResult(FileJobConflictAction.SKIP, null, false)
                    else -> ConflictResult(FileJobConflictAction.MERGE_OR_REPLACE, null, false)
                }
            }
        }

        val job = MoveFileJob(listOf(source.path()), target.path())
        job.runJobOk(prompts)

        assertEquals("keep", File(target, "album/keep.txt").readText())
        assertEquals("old", File(target, "album/skip.txt").readText())
        assertEquals("new", File(source, "skip.txt").readText())
        val moved = RuntimeEnvironment.getApplication().resources
            .getQuantityString(R.plurals.file_job_done_moved_format, 1, 1)
        assertTrue(job.summary(), moved in job.summary()!!)
    }
}
