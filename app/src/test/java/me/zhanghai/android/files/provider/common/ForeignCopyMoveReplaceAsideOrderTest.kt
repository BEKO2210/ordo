/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// newOutputStream is used via PathExtensions in the same package.

/** replaceAside must delete the aside before forgetting the journal record (LinuxCopyMove order). */
class ForeignCopyMoveReplaceAsideOrderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val fileSystem = JvmTestFileSystems.newFileSystem()
    private val journal = mockk<PartFileJournal>(relaxed = true)

    @Before
    fun setUp() {
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns null
        every { replaceJournal } returns journal
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test(timeout = 10_000)
    fun successfulReplaceDeletesAsideBeforeForgettingTheRecord() {
        val target = folder.newFile("target.txt").apply { writeText("old") }
        val path = fileSystem.getPath(target.absolutePath)
        lateinit var aside: File
        var asideAtForget: Boolean? = null
        every { journal.forget(any()) } answers { asideAtForget = aside.exists() }
        ForeignCopyMove.replaceAside(null, path) { backup ->
            aside = File(backup.toString())
            assertTrue(File(backup.toString()).exists())
            path.newOutputStream().use { it.write("new".toByteArray()) }
        }
        assertEquals("new", target.readText())
        assertEquals(false, asideAtForget)
        assertTrue(folder.root.list()!!.none { it.contains(".ordo-bak") })
        verifyOrder {
            journal.record(any())
            journal.forget(any())
        }
        verify(exactly = 0) { journal.release(any()) }
    }
}
