/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

/** The text editor's save on a network or SAF path: a dropped connection mid-write must not cost the original. */
class WriteForeignReplacingTest : FileJobTestBase() {
    /** Lets [limit] bytes through, then fails like a server that went away. */
    private class FailingAfter(out: OutputStream, private var limit: Int) : FilterOutputStream(out) {
        override fun write(b: Int) {
            if (limit-- <= 0) throw IOException("connection lost")
            out.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            for (i in off until off + len) write(b[i].toInt())
        }
    }

    @Test(timeout = 60_000)
    fun aWriteThatFailsMidwayLeavesTheOriginalAndNoPartFile() {
        val target = file("a.txt", "original content")
        fs.wrapOutput = { _, stream -> FailingAfter(stream, 3) }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "new content".toByteArray(), null).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("original content", target.readText())
        assertEquals(listOf("a.txt"), folder.root.list()!!.toList())
    }

    @Test(timeout = 60_000)
    fun replacesTheFileAndLeavesNoPartFile() {
        val target = file("a.txt", "old")

        WriteFileJob(target.path(), "new".toByteArray(), null).runJobOk()

        assertEquals("new", target.readText())
        assertEquals(listOf("a.txt"), folder.root.list()!!.toList())
    }

    @Test(timeout = 60_000)
    fun aWritableFileInAReadOnlyFolderIsWrittenInPlace() {
        val dir = dir("locked")
        val target = file("a.txt", "old", dir)
        dir.setWritable(false)
        assumeLocked(runCatching { java.io.File(dir, "probe").createNewFile() }.getOrDefault(false))

        WriteFileJob(target.path(), "new".toByteArray(), null).runJobOk()

        assertEquals("new", target.readText())
    }

    @Test(timeout = 60_000)
    fun aFailedWriteInPlacePutsTheOriginalBack() {
        val dir = dir("locked")
        val target = file("a.txt", "original content", dir)
        dir.setWritable(false)
        assumeLocked(runCatching { java.io.File(dir, "probe").createNewFile() }.getOrDefault(false))
        // Only the first stream fails: the disk was full for the new text, and writing the old one back works.
        var streams = 0
        fs.wrapOutput = { _, stream -> if (streams++ == 0) FailingAfter(stream, 3) else stream }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "new content".toByteArray(), null).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("original content", target.readText())
    }
}
