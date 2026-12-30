/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import android.system.Os
import android.system.ErrnoException
import android.system.OsConstants
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.mockkStatic
import me.zhanghai.android.files.analysis.DuplicateStamp
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Copy and move on real files: what is on disk at every moment something can go wrong (#480, #298). */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class LinuxCopyMoveFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var source: File
    private lateinit var folder: File
    private lateinit var target: File

    @Before
    fun setUp() {
        useRobolectricApplication()
        SyscallLog.reset()
        source = File(temp.newFolder("from"), "photo.jpg").apply { writeText("content") }
        folder = temp.newFolder("to")
        target = File(folder, "photo.jpg")
    }

    private fun options(replace: Boolean = false) = CopyOptions(replace, false, false, true, 0, null)

    private fun copy(replace: Boolean = false) =
        LinuxCopyMove.copy(source.path.toByteString(), target.path.toByteString(), options(replace))

    private fun move(replace: Boolean = false) =
        LinuxCopyMove.move(source.path.toByteString(), target.path.toByteString(), options(replace))

    /** [action] when the first call that starts with [call] is made. */
    private fun on(call: String, action: () -> Unit) {
        var done = false
        val next = SyscallLog.before
        SyscallLog.before = {
            next(it)
            if (!done && it.startsWith(call)) {
                done = true
                action()
            }
        }
    }

    private fun fail(errno: Int): Nothing = throw SyscallException("test", errno)

    /** Source and target on two drives: a rename cannot do it. */
    private fun twoDrives() = on("rename ${source.path}") { fail(OsConstants.EXDEV) }

    private fun withRecycledInodes(action: () -> Unit) {
        var inode = 0L
        mockkObject(DuplicateStamp.Companion)
        try {
            every { DuplicateStamp.fileSystemType(any()) } returns "exfat"
            SyscallLog.inode = { ++inode }
            action()
        } finally {
            SyscallLog.inode = { it }
            unmockkObject(DuplicateStamp.Companion)
        }
    }

    @Test
    fun onlyAFileSystemKnownToRecycleInodesMayIgnoreTheDifference() {
        val original = LinuxFileKey(3, 10)
        mockkObject(DuplicateStamp.Companion)
        try {
            for (type in listOf("vfat", "exfat", "ext4", "unknown")) {
                every { DuplicateStamp.fileSystemType(any()) } returns type
                assertEquals(type in setOf("vfat", "exfat"), original.matches(LinuxFileKey(3, 11), target.path))
                assertFalse(original.matches(LinuxFileKey(4, 10), target.path))
            }
        } finally {
            unmockkObject(DuplicateStamp.Companion)
        }
    }

    private fun evictTarget(type: String, duringCopy: () -> Unit = {}, action: () -> Unit) {
        target.writeText("old")
        assertTrue(target.setLastModified(10_000))
        val stamp = checkNotNull(DuplicateStamp.read(target))
        var inode = stamp.key.second
        mockkObject(DuplicateStamp.Companion)
        try {
            every { DuplicateStamp.fileSystemType(target) } returns type
            every { DuplicateStamp.read(target) } answers { stamp.copy(key = stamp.key.first to inode) }
            SyscallLog.inode = { if (it == stamp.key.second) inode else it }
            on("sendfile") {
                inode += 1
                duringCopy()
            }
            action()
        } finally {
            SyscallLog.inode = { it }
            unmockkObject(DuplicateStamp.Companion)
        }
    }

    @Test
    fun approvedFatTargetCanChangeInodeInBothStatAndStamp() {
        for (type in listOf("vfat", "exfat")) {
            evictTarget(type) { copy(replace = true) }
            assertOnlyTheTarget()
        }
    }

    @Test
    fun evictionCannotExcuseChangedSizeTimeOrAnExt4Replacement() {
        for (change in listOf("size", "time", "ext4")) {
            evictTarget(if (change == "ext4") "ext4" else "exfat", {
                if (change == "size") target.writeText("longer")
                assertTrue(target.setLastModified(if (change == "time") 20_000L else 10_000L))
            }) {
                assertThrows(FileInUseException::class.java) { copy(replace = true) }
            }
            assertOnlyTheTarget(if (change == "size") "longer" else "old")
            assertEquals("content", source.readText())
        }
    }

    @Test
    fun recycledCardInodesDoNotPreventReplacementOrTheFinalMoveChecks() {
        target.writeText("previous")
        twoDrives()
        withRecycledInodes { move(replace = true) }
        assertFalse(source.exists())
        assertOnlyTheTarget()
    }

    @Test
    @Config(sdk = [33])
    fun aDifferentCardFileWithTheSameSizeAndTimeSurvivesTheMove() {
        val time = Files.getLastModifiedTime(source.toPath())
        val other = File(source.parentFile, "other").apply { writeText("changed") }
        Files.setLastModifiedTime(other.toPath(), time)
        twoDrives()
        on("fsync $folder") {
            Files.move(other.toPath(), source.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }

        withRecycledInodes {
            assertThrows(FileInUseException::class.java) { move() }
        }
        assertEquals("changed", source.readText())
        assertOnlyTheTarget()
    }

    @Test
    fun aForeignMoveChecksTheBytesOnceWhenTheCardKeyChanges() {
        val card = NioTestFileSystem()
        val remote = NioTestFileSystem()
        var inode = 1L
        card.wrapAttributes = { attributes ->
            val key = LinuxFileKey(3, inode)
            object : BasicFileAttributes by attributes {
                override fun fileKey() = key
            }
        }
        var reads = 0
        remote.beforeRead = {
            assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            ++reads
        }
        withRecycledInodes {
            for (changed in listOf(true, false)) {
                source.writeText("content")
                val time = source.lastModified()
                val copy = File(folder, "$changed.txt")
                remote.afterMove = {
                    ++inode
                    if (changed) {
                        source.writeText("changed")
                        assertTrue(source.setLastModified(time))
                    }
                }
                fun moveFile() = ForeignCopyMove.move(card.path(source), remote.path(copy))
                if (changed) {
                    assertThrows(FileInUseException::class.java) { moveFile() }
                    assertEquals("changed", source.readText())
                } else {
                    moveFile()
                    assertFalse(source.exists())
                }
                assertEquals("content", copy.readText())
                assertEquals(1, reads)
                reads = 0
            }
        }
    }

    @Test
    fun aVanishedReplacementTargetLeavesAFreeName() {
        target.writeText("old")
        on("sendfile") { assertTrue(target.delete()) }
        copy(replace = true)
        assertOnlyTheTarget()
    }

    @Test
    fun aShortSendfileDoesNotReplaceTheOldFile() {
        target.writeText("old")
        on("sendfile") { source.writeText("cut") }
        assertThrows(IOException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("old")
        assertEquals("cut", source.readText())
    }

    @Test
    fun aSecondRenameAttemptCannotSetAsideANewTarget() {
        target.writeText("old")
        on("rename ${folder.path}/.photo.jpg.ordo-part") {
            target.writeText("another file")
            fail(OsConstants.EEXIST)
        }
        assertThrows(FileInUseException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("another file")
    }

    @Test
    fun aFailedUnlinkCannotRollBackSomeoneElsesFile() {
        twoDrives()
        on("remove ${source.path}") {
            target.writeText("another file")
            fail(OsConstants.EACCES)
        }
        assertThrows(IOException::class.java) { move() }
        assertEquals("content", source.readText())
        assertOnlyTheTarget("another file")
    }

    @Test
    @Config(sdk = [33])
    fun aSameSizeChangeDuringDirectorySyncKeepsTheSourceEvenWithAStableInode() {
        twoDrives()
        on("fsync $folder") {
            val time = target.lastModified()
            target.writeText("changed")
            assertTrue(target.setLastModified(time + 60_000))
        }
        assertThrows(FileInUseException::class.java) { move() }
        assertEquals("content", source.readText())
        assertOnlyTheTarget("changed")
    }

    private fun assertOnlyTheTarget(text: String = "content") {
        assertEquals(listOf("photo.jpg"), folder.list()!!.toList())
        assertEquals(text, target.readText())
    }

    @Test
    @Config(sdk = [30])
    fun aNameTakenAtPublicationNeverReplacesTheOtherFile() {
        for (supported in listOf(true, false)) {
            SyscallLog.noReplaceSupported = supported
            target.delete()
            on("rename ${source.path}") { target.writeText("other") }

            assertThrows(FileAlreadyExistsException::class.java) { move() }

            assertEquals("content", source.readText())
            assertEquals("other", target.readText())
        }
    }

    @Test
    @Config(sdk = [24, 29])
    fun deniedSourceRemovalLeavesOnlyTheOriginalName() {
        on("rename $source") { fail(OsConstants.EACCES) }
        on("remove $source") { fail(OsConstants.EACCES) }
        assertThrows(IOException::class.java) { move() }
        assertEquals("content", source.readText())
        assertFalse(target.exists())
    }

    private fun rename(atomic: Boolean) = LinuxCopyMove.move(
        source.path.toByteString(), target.path.toByteString(), CopyOptions(false, false, atomic, true, 0, null)
    )

    @Test
    @Config(sdk = [24, 29])
    fun olderAndroidRenamesFilesAndDirectoriesInOneStep() {
        for (atomic in listOf(true, false)) {
            SyscallLog.reset()
            on("rename $source") { assertTrue(LinuxCopyMove.nameLock.isHeldByCurrentThread) }
            rename(atomic)
            assertOnlyTheTarget()
            assertFalse(source.exists())
            assertEquals(1, SyscallLog.calls.count { it == "rename $source -> $target" })
            assertFalse(SyscallLog.calls.any { it.startsWith("link ") || it == "remove $source" })
            assertTrue(target.renameTo(source))
            SyscallLog.reset()
            assertTrue(source.delete())
            assertTrue(source.mkdir())
            File(source, "child").writeText("inside")
            rename(atomic)
            assertEquals("inside", File(target, "child").readText())
            assertFalse(source.exists())
            assertFalse(SyscallLog.calls.any { it.startsWith("link ") })
            assertTrue(File(target, "child").delete())
            assertTrue(target.delete())
            source.writeText("content")
        }
    }

    @Test
    @Config(sdk = [24])
    fun finalNameCheckCannotOverwriteANewOccupant() {
        for (atomic in listOf(true, false)) {
            SyscallLog.reset()
            on("lstat $target") { on("lstat $target") { target.writeText("other") } }
            assertThrows(FileAlreadyExistsException::class.java) { rename(atomic) }
            assertEquals("content", source.readText())
            assertOnlyTheTarget("other")
            assertFalse(SyscallLog.calls.any { it.startsWith("rename ") })
            assertTrue(target.delete())
        }
    }

    @Test
    @Config(sdk = [24])
    fun aDirectoryThatAppearsBeforeTheFinalNameCheckSurvives() {
        assertTrue(source.delete())
        assertTrue(source.mkdir())
        File(source, "child").writeText("inside")
        on("lstat $target") { on("lstat $target") { assertTrue(target.mkdir()) } }
        assertThrows(FileAlreadyExistsException::class.java) { rename(true) }
        assertTrue(target.isDirectory)
        assertTrue(target.list()!!.isEmpty())
        assertEquals("inside", File(source, "child").readText())
    }

    @Test
    @Config(sdk = [24])
    fun realMountBoundaryStillRequiresANonAtomicMove() {
        SyscallLog.volumes = listOf(folder.path)
        assertThrows(AtomicMoveNotSupportedException::class.java) { rename(true) }
        assertEquals("content", source.readText())
        assertFalse(target.exists())
        rename(false)
        assertOnlyTheTarget()
        assertFalse(source.exists())
    }

    @Test
    fun aCopyHasItsRealNameOnlyWhenItIsComplete() {
        var seen = emptyList<String>()
        on("sendfile") { seen = folder.list()!!.toList() }
        copy()
        assertEquals(listOf(".photo.jpg.ordo-part"), seen)
        assertOnlyTheTarget()
        assertTrue(source.exists())
        assertTrue(SyscallLog.calls.toString(), "open exclusively ${folder.path}/.photo.jpg.ordo-part" in SyscallLog.calls)
    }

    @Test
    fun copyingSeveralFilesSyncsTheirDirectoryOnceBeforeReturning() {
        LinuxCopyMove.withCopyDirectorySync {
            copy()
            LinuxCopyMove.copy(
                source.path.toByteString(), File(folder, "second.jpg").path.toByteString(), options()
            )
            assertEquals(0, SyscallLog.calls.count { it == "fsync ${folder.path}" })
        }
        assertEquals("content", target.readText())
        assertEquals("content", File(folder, "second.jpg").readText())
        assertEquals(1, SyscallLog.calls.count { it == "fsync ${folder.path}" })
    }

    @Test
    fun aFailedCopyLeavesNothingBehind() {
        on("sendfile") { fail(OsConstants.ENOSPC) }
        assertThrows(IOException::class.java) { copy() }
        assertEquals(emptyList<String>(), folder.list()!!.toList())
        assertEquals("content", source.readText())
    }

    @Test
    fun aFailedReplaceKeepsTheOldFile() {
        target.writeText("old")
        on("sendfile") { fail(OsConstants.ENOSPC) }
        assertThrows(IOException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("old")
    }

    /** Jobs run side by side: both see the free name, and the second rename would put its file over the first one's. */
    @Test
    fun twoMovesOntoOneNameNeverLoseAFile() {
        val other = File(temp.newFolder("other"), "photo.jpg").apply { writeText("another") }
        var failure: Throwable? = null
        val second = Thread {
            failure = runCatching {
                LinuxCopyMove.move(other.path.toByteString(), target.path.toByteString(), options())
            }.exceptionOrNull()
        }
        on("rename ${source.path}") {
            second.start()
            second.join(300)
        }

        move()
        second.join()

        assertOnlyTheTarget()
        assertTrue("$failure", failure is FileAlreadyExistsException)
        assertEquals("another", other.readText())
    }

    @Test
    fun folderOpenPermissionAndUnsupportedErrorsStillAllowAMove() {
        for (errno in listOf(OsConstants.EACCES, OsConstants.EPERM, OsConstants.EINVAL)) {
            SyscallLog.reset()
            target.delete()
            source.writeText("content")
            twoDrives()
            mockkStatic(Os::class)
            try {
                every { Os.open(folder.path, any(), any()) } throws ErrnoException("open", errno)
                move()
            } finally {
                unmockkStatic(Os::class)
            }
            assertFalse(source.exists())
            assertEquals("content", target.readText())
        }
    }

    @Test
    fun aMoveToACardThatIsGoneKeepsTheSource() {
        for (errno in listOf(OsConstants.ENOENT, OsConstants.ENOTCONN, OsConstants.EIO,
            OsConstants.ENODEV, OsConstants.ENXIO)) {
            SyscallLog.reset()
            target.delete()
            twoDrives()
            mockkStatic(Os::class)
            try {
                every { Os.open(folder.path, any(), any()) } throws ErrnoException("open", errno)
                assertThrows(IOException::class.java) { move() }
            } finally {
                unmockkStatic(Os::class)
            }
            assertEquals("errno $errno", "content", source.readText())
        }
    }

    @Test
    fun aFileThatHasThePartFilesNameIsLeftAlone() {
        val other = File(folder, ".photo.jpg.ordo-part").apply { writeText("somebody else's") }
        copy()
        assertEquals("content", target.readText())
        assertEquals("somebody else's", other.readText())
        assertEquals(2, folder.list()!!.size)
        // not even tried: the name is written down before the open, and the cleanup deletes what is written down
        assertFalse(SyscallLog.calls.toString(), "open exclusively ${other.path}" in SyscallLog.calls)
    }

    @Test
    fun aFileThatAppearsDuringTheCopyIsNotReplaced() {
        on("sendfile") { target.writeText("somebody else's") }
        assertThrows(FileAlreadyExistsException::class.java) { copy() }
        assertOnlyTheTarget("somebody else's")
        assertEquals("content", source.readText())
    }

    @Test
    fun aMoveToAnotherDriveWritesTheNewNameToDiskBeforeTheSourceGoes() {
        twoDrives()
        move()
        assertOnlyTheTarget()
        assertFalse(source.exists())
        val calls = SyscallLog.calls
        val named = calls.indexOf("rename ${folder.path}/.photo.jpg.ordo-part -> ${target.path}")
        val synced = calls.indexOf("fsync ${folder.path}")
        val removed = calls.indexOf("remove ${source.path}")
        assertTrue(calls.toString(), named in 0 until synced && synced < removed)
    }

    @Test
    fun aMoveKeepsTheSourceWhenTheCopyDoesNotReachTheDisk() {
        twoDrives()
        SyscallLog.unsyncable = true
        assertThrows(IOException::class.java) { move() }
        assertEquals("content", source.readText())
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun aMoveKeepsTheSourceWhenTheNewNameDoesNotReachTheDisk() {
        twoDrives()
        on("fsync") { fail(OsConstants.EIO) }
        assertThrows(IOException::class.java) { move() }
        assertEquals("content", source.readText())
    }

    @Test
    fun aMoveKeepsTheSourceWhenOpeningTheTargetDirectoryFails() {
        twoDrives()
        mockkStatic(Os::class)
        try {
            every { Os.open(folder.path, any(), any()) } throws ErrnoException("open", OsConstants.EIO)
            assertThrows(IOException::class.java) { move() }
        } finally {
            unmockkStatic(Os::class)
        }
        assertEquals("content", source.readText())
        assertEquals("content", target.readText())
        assertFalse("remove ${source.path}" in SyscallLog.calls)
    }

    @Test
    fun aMoveKeepsASourceThatWasStillWrittenTo() {
        twoDrives()
        // after the last byte was copied, before the source is looked at again
        on("rename ${folder.path}") { source.appendText(" and more") }
        assertThrows(FileInUseException::class.java) { move() }
        assertEquals("content and more", source.readText())
        assertFalse(target.exists())
    }

    @Test
    fun aMoveWhoseSourceCannotBeDeletedTakesItsCopyBack() {
        twoDrives()
        on("remove ${source.path}") { fail(OsConstants.EACCES) }
        assertThrows(IOException::class.java) { move() }
        assertEquals("content", source.readText())
        assertFalse(target.exists())
    }

    @Test
    fun aMoveThatReplacedAFileKeepsItsCopyWhenTheSourceCannotBeDeleted() {
        target.writeText("old")
        twoDrives()
        on("remove ${source.path}") { fail(OsConstants.EACCES) }
        assertThrows(IOException::class.java) { move(replace = true) }
        assertEquals("content", source.readText())
        assertOnlyTheTarget()
    }

    @Test
    fun bothTemporaryNamesUseFullLengthRandomIds() {
        target.writeText("old")
        val occupied = File(folder, ".photo.jpg.ordo-part").apply { writeText("keep") }
        on("rename $occupied-") { fail(OsConstants.EEXIST) }
        copy(replace = true)
        val calls = SyscallLog.calls
        val id = Regex("[0-9a-f]{16}")
        assertTrue(calls.any { it.startsWith("open exclusively $occupied-") && id.matches(it.substringAfterLast('-')) })
        assertTrue(calls.any { it.startsWith("rename $target -> ${folder.path}/.photo.jpg.ordo-bak-") &&
            id.matches(it.substringAfterLast('-')) })
        assertEquals("keep", occupied.readText())
        assertEquals("content", target.readText())
    }

    /** Some drives do not rename over a file: the old one steps aside. */
    @Test
    fun aReplaceWorksWhereRenameDoesNotReplace() {
        target.writeText("old")
        on("rename ${folder.path}/.photo.jpg.ordo-part") { fail(OsConstants.EEXIST) }
        copy(replace = true)
        assertOnlyTheTarget()
    }

    @Test
    fun theOldFileComesBackWhenTheNewOneCannotTakeItsPlace() {
        target.writeText("old")
        SyscallLog.before = { if (it.startsWith("rename ${folder.path}/.photo.jpg.ordo-part")) fail(OsConstants.EIO) }
        assertThrows(IOException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("old")
    }

    @Test
    fun aReplaceWaitsForTheDiskAndAPlainCopyDoesNot() {
        SyscallLog.unsyncable = true
        copy()
        assertOnlyTheTarget()
        source.writeText("newer")
        assertThrows(IOException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("content")
    }

    @Test
    fun aLinkReplacesAFileWithoutAnError() {
        val link = File(source.parentFile, "link")
        Files.createSymbolicLink(link.toPath(), source.toPath())
        target.writeText("old")
        LinuxCopyMove.copy(link.path.toByteString(), target.path.toByteString(), options(replace = true))
        assertEquals(source.toPath(), Files.readSymbolicLink(target.toPath()))
        assertThrows(FileAlreadyExistsException::class.java) {
            LinuxCopyMove.copy(link.path.toByteString(), target.path.toByteString(), options())
        }
    }

    @Test
    fun extendedAttributesComeFromTheSource() {
        SyscallLog.xattrs[source.path] = mutableMapOf("user.tag" to byteArrayOf(1, 2), "security.x" to byteArrayOf(3))
        copy()
        assertArrayEquals(byteArrayOf(1, 2), SyscallLog.xattrs.getValue(target.path).getValue("user.tag"))
        // without "copy attributes" only the user's own
        assertEquals(setOf("user.tag"), SyscallLog.xattrs.getValue(target.path).keys)
    }

    /** Shared storage, FAT and exFAT know no links: the name in the way is noticed first, only then that. */
    @Test
    fun aLinkThatCannotBeMadeLeavesTheFileItWasToReplace() {
        source.delete()
        Files.createSymbolicLink(source.toPath(), File("elsewhere").toPath())
        target.writeText("old")
        SyscallLog.before = {
            if (it.startsWith("symlink ")) fail(if (File(it.substring(8)).exists()) OsConstants.EEXIST else OsConstants.EPERM)
        }
        assertThrows(IOException::class.java) { copy(replace = true) }
        assertOnlyTheTarget("old")
    }

    @Test
    fun cancellationAfterStagingALinkLeavesTheOldFileAndNoPart() {
        assertTrue(source.delete())
        Files.createSymbolicLink(source.toPath(), File("elsewhere").toPath())
        target.writeText("old")
        on("symlink ") { Thread.currentThread().interrupt() }
        try {
            assertThrows(java.io.InterruptedIOException::class.java) { copy(replace = true) }
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
        assertOnlyTheTarget("old")
    }

    @Test
    fun aLinkTakesThePlaceOfAFile() {
        source.delete()
        Files.createSymbolicLink(source.toPath(), File("elsewhere").toPath())
        target.writeText("old")
        copy(replace = true)
        assertEquals("elsewhere", Files.readSymbolicLink(target.toPath()).toString())
        assertEquals(listOf("photo.jpg"), folder.list()!!.toList())
    }

    /** Writing the folder to disk takes a while on a card, and what somebody writes meanwhile is only in the source. */
    @Test
    fun aSourceWrittenOnDuringTheFolderSyncStays() {
        twoDrives()
        on("fsync") { source.appendText(" and more") }
        assertThrows(FileInUseException::class.java) { move() }
        assertEquals("content and more", source.readText())
        assertFalse(target.exists())
    }
}
