/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.nio.file.Files
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DuplicateSelectionTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root
    private val bytes = ByteArray(100_000) { 42 }
    private fun copy(path: String) = File(root, path).apply {
        parentFile!!.mkdirs()
        writeBytes(bytes)
    }

    private fun groups() = StorageAnalysis.duplicates(StorageAnalysis.scan(root, { false }) {})
    private fun plan(vararg files: File) =
        DuplicateSelection(root.path, groups(), files.map { it.path }.toSet())

    private fun untouched(plan: DuplicateSelection) {
        assertTrue(plan.run { _, _, _ -> error("Unsafe mutation") }.isEmpty())
    }

    private fun chmod(file: File) {
        val before = checkNotNull(DuplicateStamp.read(file))
        // Cross a filesystem clock tick even on a fast tmpfs.
        Thread.sleep(12)
        assertTrue(file.setExecutable(!file.canExecute(), true))
        val after = checkNotNull(DuplicateStamp.read(file))
        assertNotEquals(before.changed, after.changed)
        assertEquals(before.copy(changed = after.changed), after)
    }

    @Test fun ctimeAloneRetriesTargetKeeperAndTheirFinalReads() {
        val keep = copy("Download/a")
        val target = copy("WhatsApp/a")
        val selection = DuplicateSelection(root.path, groups(), setOf(target.path)) { false }
        var read = 0L
        val done = selection.run({ delta ->
            read += delta
            if (read % bytes.size == 0L) when (read / bytes.size) {
                1L, 5L -> chmod(target)
                3L, 7L -> chmod(keep)
            }
        }) { _, _, check -> check() }
        assertEquals(setOf(target.path), done)
        assertEquals(8L * bytes.size, read)
    }

    @Test fun continuallyChangingCtimeStopsAfterFiveRetriesWithoutTouchingEitherFile() {
        val keep = copy("Download/a")
        val target = copy("WhatsApp/a")
        var read = 0L
        val done = plan(target).run({ delta ->
            read += delta
            assertTrue(read <= 6L * bytes.size)
            if (read % bytes.size == 0L) chmod(target)
        }) { _, _, _ -> error("Unstable file reached the worker") }
        assertTrue(done.isEmpty())
        assertEquals(6L * bytes.size, read)
        assertArrayEquals(bytes, target.readBytes())
        assertArrayEquals(bytes, keep.readBytes())
    }

    @Test fun differentInodeModificationTimeSizeOrDigestEndsTheFirstRead() {
        copy("Download/a")
        val target = copy("WhatsApp/a")
        val selection = plan(target)
        for (change in listOf("inode", "time", "size", "digest")) {
            target.writeBytes(bytes)
            if (change == "digest") target.writeBytes(bytes.clone().apply { this[0] = 0 })
            var read = 0L
            val done = selection.run({ delta ->
                read += delta
                if (read == bytes.size.toLong()) when (change) {
                    "inode" -> {
                        val old = File(root, "old")
                        assertTrue(target.renameTo(old))
                        target.writeBytes(bytes)
                        Files.setLastModifiedTime(target.toPath(), Files.getLastModifiedTime(old.toPath()))
                    }
                    "time" -> assertTrue(target.setLastModified(1_000L))
                    "size" -> target.writeText("short")
                    "digest" -> chmod(target)
                }
            }) { _, _, _ -> error(change) }
            assertTrue(done.isEmpty())
            assertEquals(change, bytes.size.toLong(), read)
        }
    }

    @Test fun missingOrChangedKeeperBlocksTheEntireGroupEvenWithSameSizeAndTime() {
        val keep = copy("Download/base.apk")
        val a = copy("WhatsApp/base.apk")
        val b = copy("Telegram/base.apk")
        val plan = plan(a, b)
        val time = keep.lastModified()
        keep.writeBytes(bytes.clone().apply { this[lastIndex] = 0 })
        assertTrue(keep.setLastModified(time))
        untouched(plan)
        keep.writeText("shortened")
        untouched(plan)
        assertTrue(keep.delete())
        untouched(plan)
        assertArrayEquals(bytes, a.readBytes())
        assertArrayEquals(bytes, b.readBytes())
    }

    @Test fun changedLastTargetAndAReplacementDirectoryNeverReachTheWorker() {
        val keep = copy("Download/base.apk")
        val a = copy("a/base.apk")
        val b = copy("b/base.apk")
        val plan = plan(a, b)
        b.writeText("different")
        untouched(plan)
        assertTrue(b.delete())
        assertTrue(b.mkdir())
        copy("b/base.apk/important")
        untouched(plan)
        assertTrue(keep.exists())
    }

    @Test fun changedTimeWithEqualBytesIsSafeButChangingBothContentsIsNot() {
        val keep = copy("keep")
        val remove = copy("remove")
        val plan = plan(remove)
        assertTrue(keep.setLastModified(1_000_000))
        assertEquals(setOf(remove.path), plan.run { file, other, _ ->
            file.path == remove.path && other.path == keep.path
        })
        bytes[0] = 0
        keep.writeBytes(bytes)
        remove.writeBytes(bytes)
        untouched(plan)
    }

    @Test fun rescansAndCompetingJobsCannotUseEachOthersRemovedFileAsKeeper() {
        val a = copy("a")
        val b = copy("b")
        val first = plan(a)
        val second = plan(b)
        untouched(plan(a, b))
        assertEquals(setOf(a.path), first.run { file, _, _ -> File(file.path).delete() })
        untouched(second)
        assertArrayEquals(bytes, b.readBytes())
    }

    @Test fun keeperDisappearingDuringTrashPreparationStopsTheRename() {
        val keep = copy("keep")
        val remove = copy("remove")
        val moved = plan(remove).run { _, _, stillSafe ->
            assertTrue(keep.delete())
            stillSafe() && remove.delete()
        }
        assertTrue(moved.isEmpty())
        assertArrayEquals(bytes, remove.readBytes())
    }

    @Test fun sameSizeAndTimestampRewriteDuringTrashPreparationCannotPassTheLastCheck() {
        val keep = copy("keep")
        val remove = copy("remove")
        val time = keep.lastModified()
        val moved = plan(remove).run { _, _, stillSafe ->
            keep.writeBytes(bytes.clone().apply { this[lastIndex] = 0 })
            assertTrue(keep.setLastModified(time))
            stillSafe() && remove.delete()
        }
        assertTrue(moved.isEmpty())
        assertArrayEquals(bytes, remove.readBytes())
    }

    @Test fun aLaterTargetLostDuringPreparationBlocksTheFirstMoveToo() {
        copy("keep")
        val a = copy("a")
        val b = copy("b")
        val selection = plan(a, b)
        val first = File(selection.outgoing.first().path)
        val last = File(selection.outgoing.last().path)
        val removed = selection.run { file, _, check ->
            assertEquals(first.path, file.path)
            assertTrue(last.delete())
            check() && first.delete()
        }
        assertTrue(removed.isEmpty())
        assertArrayEquals(bytes, first.readBytes())
    }

    @Test fun keeperIsCheckedAgainBetweenTwoMoves() {
        val keep = copy("keep")
        val a = copy("a")
        val b = copy("b")
        val moved = plan(a, b).run { _, _, _ -> keep.delete() }
        assertEquals(1, moved.size)
    }

    @Test fun linksAfterScanCannotStandInForAnIndependentCopy() {
        val keep = copy("Download/a")
        val other = copy("WhatsApp/a")
        val plan = plan(other)
        assertTrue(keep.delete())
        Files.createLink(keep.toPath(), other.toPath())
        untouched(plan)
        assertTrue(keep.delete())
        Files.createSymbolicLink(keep.toPath(), other.toPath())
        untouched(plan)
        assertTrue(other.exists())
    }

    @Test fun evenTheSameInodeReachedThroughARedirectedParentIsRejected() {
        val keep = copy("Download/a")
        val other = copy("WhatsApp/a")
        val plan = plan(other)
        val moved = File(root, "Elsewhere")
        assertTrue(keep.parentFile!!.renameTo(moved))
        Files.createSymbolicLink(keep.parentFile!!.toPath(), moved.toPath())
        try {
            untouched(plan)
        } finally {
            Files.delete(keep.parentFile!!.toPath())
        }
    }

    @Test fun alternateMountsAndCaseAliasesWithOneDeviceAndInodeAreOneFile() {
        // Model the names exported by the mounts with real equal Unix keys on the host.
        val file = copy("storage/emulated/0/Download/Base.apk")
        for (alias in listOf("sdcard/Download/Base.apk", "storage/emulated/0/Download/base.apk",
            "Android/media/app/Base.apk", "storage/FFFF-1111/Base.apk", "mnt/media_rw/FFFF-1111/Base.apk")) {
            val link = File(root, alias)
            link.parentFile!!.mkdirs()
            Files.createLink(link.toPath(), file.toPath())
        }
        assertTrue(groups().isEmpty())
    }

    @Test fun differentProfileCannotSupplyAKeeper() {
        val other = copy("storage/emulated/10/Download/base.apk")
        val mine = copy("storage/emulated/0/Download/base.apk")
        untouched(DuplicateSelection(File(root, "storage/emulated/0").path, groups(), setOf(mine.path)))
        assertTrue(other.exists())
        // Both path and canonical containment pass. Only the active profile changes.
        val emulated = File(root, "storage/emulated").path + "/"
        val volume = File(root, "storage/emulated/10").path
        assertTrue(DuplicateSelection.inside(volume, other, emulated) { volume })
        assertFalse(DuplicateSelection.inside(volume, other, emulated) { emulated + "0" })
        assertFalse(DuplicateSelection.currentVolume("/storage/emulated/10", "/storage/emulated/0"))
        assertTrue(DuplicateSelection.currentVolume("/storage/emulated/10", "/storage/emulated/10"))
    }

    @Test fun liveKeysCanBothChangeSinceScanButMustStillBeIndependent() {
        val keeper = copy("Download/a")
        val target = copy("WhatsApp/b")
        val selection = plan(target)
        // Keep both old inodes allocated so neither new file can get its scan key.
        for (file in listOf(keeper, target)) {
            val oldKey = StorageAnalysis.identity(file, false)
            assertTrue(file.renameTo(File(file.parentFile, "old")))
            file.writeBytes(bytes)
            assertNotEquals(oldKey, StorageAnalysis.identity(file, false))
        }
        assertEquals(setOf(target.path), selection.run { _, _, check -> check() })
        assertTrue(target.delete())
        Files.createLink(target.toPath(), keeper.toPath())
        untouched(selection)
        assertArrayEquals(bytes, keeper.readBytes())
    }

    @Test fun firstValidIndependentKeeperWinsAndUnrelatedSparesAreNotRead() {
        val missing = copy("a")
        val alias = copy("b")
        val keeper = copy("c")
        val spare = copy("d")
        val target = copy("WhatsApp/e")
        listOf(missing, alias, keeper, spare).forEach { assertTrue(it.setLastModified(1_000_000L)) }
        // Exercise the full recheck path even on a host with reliable timestamps.
        val selection = DuplicateSelection(root.path, groups(), setOf(target.path)) { false }
        assertTrue(missing.delete())
        assertTrue(alias.delete())
        Files.createLink(alias.toPath(), target.toPath())
        var read = 0L
        val removed = selection.run({ read += it }) { _, other, check ->
            assertEquals(keeper.path, other.path)
            check() && target.delete()
        }
        assertEquals(setOf(target.path), removed)
        assertEquals(listOf(keeper.path), selection.keptFor(removed).map { it.path })
        // Target, alias at most once, keeper and the last checks of the pair.
        assertTrue(read in (4L * bytes.size)..(5L * bytes.size))
        assertArrayEquals(bytes, keeper.readBytes())
        assertArrayEquals(bytes, spare.readBytes())
    }

    @Test fun interruptDuringTheFirstHashStopsBeforeAnyMutation() {
        copy("keep")
        val selection = plan(copy("target"))
        var read = 0L
        try {
            selection.run({
                read += it
                Thread.currentThread().interrupt()
            }) { _, _, _ -> error("Cancelled job reached mutation") }
            fail("Missing cancellation")
        } catch (_: java.io.InterruptedIOException) {
            assertTrue(read in 1L until bytes.size.toLong())
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun personalFoldersBeforeAppCopiesThenOldestWithinEachTier() {
        val paths = listOf("Download", "Documents", "DCIM", "Work", "Android/media/app",
            "WhatsApp/Media", "Telegram", "Thumbnails", "cache")
        val files = paths.mapIndexed { index, dir -> ScannedFile("/r/$dir/a", 1, index.toLong()) }
        val group = StorageAnalysis.duplicates(files, { "same" }).single()
        assertEquals(files, group.files)
        assertEquals(group.files.drop(1), StorageAnalysis.extras(listOf(group)))
        assertEquals(files.drop(1).filterNot { it.path.contains("Android/media") },
            StorageAnalysis.selectExtras(listOf(group)))
    }

    @Test fun olderAppCopyCannotDisplaceAPersonalCopyAndManualChoiceMovesTheMark() {
        val app = ScannedFile("/r/Android/media/WhatsApp/a", 1, 1)
        val chat = ScannedFile("/r/Telegram/a", 1, 2)
        val own = ScannedFile("/r/DCIM/Camera/a", 1, 3)
        val newer = ScannedFile("/r/Work/a", 1, 4)
        val group = StorageAnalysis.duplicates(listOf(app, newer, own, chat), { "same" }).single()
        assertEquals(listOf(own, newer, app, chat), group.files)
        assertSame(own, group.keeper(emptySet()))
        assertSame(newer, group.keeper(setOf(own.path)))
        assertEquals(listOf(newer, chat), StorageAnalysis.selectExtras(listOf(group)))
        assertTrue(StorageAnalysis.selectExtras(listOf(DuplicateGroup(listOf(own, app)))).isEmpty())
    }

    @Test fun cancellingInsideTheSecondHashDoesNotEnterTheAction() {
        copy("keep")
        val selection = plan(copy("target"))
        var read = 0L
        try {
            selection.run({
                read += it
                if (read > bytes.size) Thread.currentThread().interrupt()
            }) { _, _, _ -> error("Cancelled job reached mutation") }
            fail("Missing cancellation")
        } catch (_: java.io.InterruptedIOException) {
            assertTrue(read > bytes.size && read < 2L * bytes.size)
        } finally {
            Thread.interrupted()
        }
    }

    @Test fun reliableFilesAreReadOnceAndOnlyTheChangedMemberIsRehashedUnderTheLock() {
        val keeper = copy("Download/a")
        val target = copy("Telegram/b")
        val selection = DuplicateSelection(root.path, groups(), setOf(target.path)) { true }
        for (changed in listOf(null, keeper, target)) {
            var outside = 0L
            var locked = 0L
            val result = selection.run({
                if (LinuxCopyMove.nameLock.isHeldByCurrentThread) locked += it else outside += it
            }) { _, _, check ->
                changed?.let { assertTrue(it.setLastModified(it.lastModified() - 10_000)) }
                LinuxCopyMove.withNameLock { check() }
            }
            assertEquals(setOf(target.path), result)
            assertEquals(2L * bytes.size, outside)
            assertEquals(if (changed == null) 0L else bytes.size.toLong(), locked)
        }
    }

    @Test fun restoringTheExactMtimeCannotHideAChangedTargetOrKeeper() {
        val keeper = copy("Download/a")
        val target = copy("Telegram/b")
        for (changed in listOf(target, keeper)) {
            assertTrue(changed.setLastModified(1_000_000L))
            val selection = DuplicateSelection(root.path, groups(), setOf(target.path)) { true }
            val before = checkNotNull(DuplicateStamp.read(changed))
            val modified = Files.getLastModifiedTime(changed.toPath())
            val result = selection.run { _, _, check ->
                changed.writeBytes(bytes.clone().apply { this[lastIndex] = 0 })
                // Wait for a filesystem clock tick if both writes landed in the same one.
                val deadline = System.nanoTime() + 2_000_000_000L
                do {
                    Files.setLastModifiedTime(changed.toPath(), modified)
                    val after = checkNotNull(DuplicateStamp.read(changed))
                    assertEquals(before.copy(changed = after.changed), after)
                } while (before == after && System.nanoTime() < deadline)
                assertNotEquals(before, DuplicateStamp.read(changed))
                LinuxCopyMove.withNameLock { check() }
            }
            assertTrue(result.isEmpty())
            changed.writeBytes(bytes)
        }
    }

    @Test fun oneCoarsePairIsReadOncePerFileAndRecheckedBeforeUnlink() {
        val keep = copy("Download/a")
        val target = copy("Telegram/b")
        val paths = setOf(target.path)
        val selection = DuplicateSelection(root.path, groups(), paths) { false }
        for (change in listOf(keep, target, null)) {
            var bytesRead = 0L
            val count: (Long) -> Unit = { bytesRead += it }
            val done = selection.run(count, paths, { file, keeper, check, digest ->
                assertTrue(check())
                val ready = selection.checkAside(file, target, keeper, digest, count)
                change?.let { assertTrue(it.setLastModified(it.lastModified() - 10_000)) }
                ready() && target.delete()
            }) { _, _, _ -> error("Expected staging") }
            assertEquals(2L * bytes.size, bytesRead)
            assertEquals(if (change == null) paths else emptySet<String>(), done)
            assertEquals(change != null, target.exists())
            assertArrayEquals(bytes, keep.readBytes())
        }
    }

    @Test fun permanentOnlyOnCoarseStorageSkipsEveryContentRead() {
        val keeper = copy("Download/a")
        val paths = setOf(copy("Telegram/b").path, copy("WhatsApp/c").path)
        val groups = groups()
        for (coarse in listOf(paths, setOf(keeper.path), paths + keeper.path)) {
            val selection = DuplicateSelection(root.path, groups, paths) { it.path !in coarse }
            var read = 0L
            val done = selection.run({ read += it }, paths) { _, _, _ -> error("Permanent deletion reached the worker") }
            assertTrue(done.isEmpty())
            assertEquals(0L, read)
        }
    }

    @Test fun coarseStampsAllowRecoveryButNeverPermanentDeletionAfterPreparation() {
        val keeper = copy("Download/a")
        val target = copy("Telegram/b")
        val paths = setOf(target.path)
        // The mount passed the early check but proves unreliable during verification.
        var reliable = true
        val selection = DuplicateSelection(root.path, groups(), paths) { reliable }
        val stamp = checkNotNull(DuplicateStamp.read(target))
        val unique = bytes.clone().apply { this[lastIndex] = 0 }
        mockkObject(DuplicateStamp.Companion)
        try {
            every { DuplicateStamp.read(target) } returns stamp
            val done = selection.run(onBytes = { reliable = false }, permanent = paths) { _, _, check ->
                val ready = check.prepare()
                target.writeBytes(unique)
                LinuxCopyMove.withNameLock { ready() && target.delete() }
            }
            assertTrue(done.isEmpty())
            assertArrayEquals(unique, target.readBytes())
            assertArrayEquals(bytes, keeper.readBytes())

            target.writeBytes(bytes)
            val trash = File(root, "trash")
            assertEquals(paths, selection.run { _, _, check ->
                val ready = check.prepare()
                LinuxCopyMove.withNameLock { ready() && target.renameTo(trash) }
            })
            assertArrayEquals(bytes, trash.readBytes())
        } finally {
            unmockkObject(DuplicateStamp.Companion)
        }
    }

    @Test fun unreliableAndUnknownMountsRehashBothFilesInsideTheLock() {
        assertTrue(DuplicateStamp.reliableType("ext4"))
        for (type in listOf("vfat", "exfat", "fuse", "unknown")) {
            assertFalse(DuplicateStamp.reliableType(type))
        }
        copy("Download/a")
        val target = copy("Telegram/b")
        val selection = DuplicateSelection(root.path, groups(), setOf(target.path)) { false }
        var locked = 0L
        selection.run({ if (LinuxCopyMove.nameLock.isHeldByCurrentThread) locked += it }) { _, _, check ->
            LinuxCopyMove.withNameLock { check() }
        }
        assertEquals(2L * bytes.size, locked)
    }

    @Test fun newEditOnEitherSideOrBothAfterHashingBlocksTheAction() {
        val keeper = copy("DCIM/a.jpg")
        val target = copy("Telegram/b.jpg")
        val selection = plan(target)
        for (suffix in listOf(".ordo-edit.json", ".ordo-edit.json.bak")) {
            for (changed in listOf(listOf(keeper), listOf(target), listOf(keeper, target))) {
                val edits = changed.map { File(it.path + suffix) }
                val done = selection.run { _, _, check ->
                    edits.forEach { it.writeText("new") }
                    LinuxCopyMove.withNameLock { check() && target.delete() }
                }
                assertTrue(done.isEmpty())
                assertTrue(keeper.exists() && target.exists())
                edits.forEach { assertEquals("new", it.readText()); assertTrue(it.delete()) }
            }
        }
    }

    @Test fun ancientCachesAndThumbnailsComeAfterMessengerCopiesEvenWhenNested() {
        val paths = listOf("Telegram", "WhatsApp/Media", "Android/media/app", "cache", "Thumbnails",
            "Android/media/app/Cache", "WhatsApp/thumbnails")
        val files = paths.mapIndexed { i, dir -> ScannedFile("/r/$dir/x", 1, if (i < 3) 20L + i else i.toLong()) }
        val group = StorageAnalysis.duplicates(files.reversed(), { "same" }).single()
        assertEquals(files, group.files)
        assertEquals(files.first(), group.keeper(emptySet()))
    }
}
