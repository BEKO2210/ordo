/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java8.nio.file.AccessDeniedException
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.newOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The text editor's save on a network or SAF path: a dropped connection mid-write must not cost the original. */
class WriteForeignReplacingTest : FileJobTestBase() {
    @Test
    fun latePublishedSizeRequiresTheActualText() {
        for (corrupt in listOf(false, true)) {
            val target = file("save-$corrupt.txt", "old")
            fs.wrapAttributes = { it }
            fs.afterMove = {
                if (it == target.path()) {
                    if (corrupt) target.writeText("bad")
                    fs.wrapAttributes = { attributes ->
                        object : BasicFileAttributes by attributes {
                            override fun size() = 0L
                        }
                    }
                }
            }
            val content = "new".toByteArray()
            fun save() = writeForeignReplacing(target.path(), content) { part ->
                part.newOutputStream().use { it.write(content) }
            }
            if (corrupt) assertThrows(FileInUseException::class.java) { save() } else save()
            assertEquals(if (corrupt) "bad" else "new", target.readText())
        }
    }

    @Test
    fun anUnreadablePartMustMatchTheReportedSize() {
        val target = file("note.txt", "old")
        val content = "new text".toByteArray()
        fs.beforeRead = { throw AccessDeniedException(it.toString()) }
        assertThrows(FileInUseException::class.java) {
            writeForeignReplacing(target.path(), content) { part ->
                part.newOutputStream().use { it.write(content, 0, 3) }
            }
        }
        assertEquals("old", target.readText())
        WriteFileJob(target.path(), content, null).runJobOk()
        assertEquals("new text", target.readText())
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
