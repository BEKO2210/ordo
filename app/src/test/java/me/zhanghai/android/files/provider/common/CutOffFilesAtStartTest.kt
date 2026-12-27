/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java8.nio.file.Paths
import me.zhanghai.android.files.player.installTestFileSystem
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the app does at its start with the files a killed copy left, on real files through the Linux provider. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class CutOffFilesAtStartTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var folder: File
    private lateinit var parts: File
    private lateinit var replaced: File

    @Before
    fun setUp() {
        useRobolectricApplication()
        installTestFileSystem()
        // A temporary folder lies outside the shared storage, where Ordo would ask for root.
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
        SyscallLog.reset()
        folder = temp.newFolder("card")
        parts = File(temp.root, "part-files")
        replaced = File(temp.root, "replaced-files")
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns PartFileJournal(parts)
        every { replaceJournal } returns PartFileJournal(replaced)
    }

    @After
    fun tearDown() {
        unmockkAll()
        Settings.ROOT_STRATEGY.putValue(RootStrategy.AUTOMATIC)
    }

    private fun file(name: String, text: String, age: Long = HOUR) = File(folder, name).apply {
        writeText(text)
        setLastModified(System.currentTimeMillis() - age)
    }

    private fun replace(target: File, backup: File) =
        replaced.appendText(PartFileJournal.replaceRecord(target.path, backup.path) + "\n")

    @Test
    fun theHalfOfAKilledCopyIsDeletedAndNothingElse() {
        val half = file(".film.mp4.ordo-part", "half")
        val photo = file("photo.jpg", "whole")
        parts.writeText("${half.path}\n${photo.path}\n")

        cleanUpLeftOverPartFiles()

        assertFalse(half.exists())
        assertEquals("whole", photo.readText())
        assertEquals("", parts.readText())
    }

    /** Another spelling of the path, or the root process: this process does not know that the copy is running. */
    @Test
    fun aPartFileThatIsStillWrittenStays() {
        val growing = file(".film.mp4.ordo-part", "half", age = -HOUR)
        parts.writeText("${growing.path}\n")

        cleanUpLeftOverPartFiles()

        assertTrue(growing.exists())
        assertEquals("${growing.path}\n", parts.readText())
    }

    @Test
    fun theOldFileComesBackWhenTheNewOneNeverArrived() {
        val target = File(folder, "photo.jpg")
        val backup = file(".photo.jpg.ordo-bak", "old")
        replace(target, backup)

        putBackReplacedFiles()

        assertEquals(listOf("photo.jpg"), folder.list()!!.toList())
        assertEquals("old", target.readText())
        assertEquals("", replaced.readText())
    }

    @Test
    fun aFileThatIsThereIsNeverReplacedByTheOldOne() {
        val target = file("photo.jpg", "new")
        val backup = file(".photo.jpg.ordo-bak", "old")
        replace(target, backup)

        putBackReplacedFiles()

        assertEquals("new", target.readText())
        assertEquals("old", backup.readText())
    }

    /** The card is out: neither the files nor their folder can be seen, and they must not be forgotten. */
    @Test
    fun theRecordsOfACardThatIsOutWaitForIt() {
        val half = file(".film.mp4.ordo-part", "half")
        val target = File(folder, "photo.jpg")
        replace(target, file(".photo.jpg.ordo-bak", "old"))
        parts.writeText("${half.path}\n")
        val out = File(temp.root, "out")
        assertTrue(folder.renameTo(out))

        putBackReplacedFiles()
        cleanUpLeftOverPartFiles()
        assertTrue(out.renameTo(folder))
        putBackReplacedFiles()
        cleanUpLeftOverPartFiles()

        assertEquals(listOf("photo.jpg"), folder.list()!!.toList())
        assertEquals("old", target.readText())
    }

    /** A record from a server removed for good, or one that is no path at all, must not stop the others. */
    @Test
    fun aRecordThatCannotBeReadDoesNotKeepTheOthers() {
        val half = file(".film.mp4.ordo-part", "half")
        parts.writeText("no such scheme://x\n${half.path}\n")

        cleanUpLeftOverPartFiles()

        assertFalse(half.exists())
    }

    @Test
    fun aLocalFileIsRecordedByItsPath() {
        val path = File(folder, "Grüße #1.jpg").path
        assertEquals(path, Paths.get(path).toJournalString())
        assertEquals(Paths.get(path), path.toJournalPath())
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
