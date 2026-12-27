/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A folder with very many small files: every one arrives, and the notification does not follow each of them. */
class ManyFilesTest : KillTestBase() {
    private val count = System.getenv("ORDO_MANY_FILES")?.toInt() ?: 10_000

    @Test(timeout = 900_000)
    fun aFolderWithVeryManyFiles() {
        repeat(count) { File(storage, "Many/${it / 1000}").apply { mkdirs() }.resolve("$it.txt").writeText("$it") }
        val texts = recordNotificationTexts()
        fun timed(what: String, target: File, job: FileJob) {
            val before = texts.size
            val start = System.nanoTime()
            job.runJobOk()
            val millis = (System.nanoTime() - start) / 1_000_000
            println("$what of $count files: $millis ms")
            assertEquals(count, target.walk().count { it.isFile })
            assertTrue(target.walk().filter { it.isFile }.all { it.readText() + ".txt" == it.name })
            // Twice a second at most, and Robolectric's clock stands still: one for the counting, one for the work.
            assertTrue("${texts.size - before} texts", texts.size - before <= 10)
        }
        timed("copy", File(card, "Many"), CopyFileJob(listOf(File(storage, "Many").linux), card.linux))
        File(card, "Many").deleteRecursively()
        timed("move", File(card, "Many"), MoveFileJob(listOf(File(storage, "Many").linux), card.linux))
        assertEquals(emptyList<String>(), storage.list()!!.toList())
        DeleteFileJob(listOf(File(card, "Many").linux), permanently = true).runJobOk()
        assertEquals(emptyList<String>(), card.list()!!.toList())
    }
}
