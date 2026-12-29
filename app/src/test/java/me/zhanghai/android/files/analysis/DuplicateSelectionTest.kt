/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import java.io.File
import java.nio.file.Files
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
        assertFalse(DuplicateSelection.currentVolume("/storage/emulated/10", "/storage/emulated/0"))
        assertTrue(DuplicateSelection.currentVolume("/storage/emulated/10", "/storage/emulated/10"))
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
}
