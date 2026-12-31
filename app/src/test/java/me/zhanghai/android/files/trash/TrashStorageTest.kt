/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.trash

import android.os.Environment
import android.os.Looper
import io.mockk.every
import me.zhanghai.android.files.coil.VideoThumbnailFetcher
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.common.moveTo
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java8.nio.file.Paths
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import org.robolectric.Shadows.shadowOf

/**
 * The trash on a real folder: what is listed, counted and purged. The device's /storage roots do not exist on the
 * JVM, so the primary storage root (a temporary folder here) is mapped onto /storage/emulated/0 for [Trash.rootOf];
 * every other rule (protected folders, forged paths) runs unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class TrashStorageTest {
    private lateinit var root: String

    @Before
    fun setUp() {
        SyscallLog.reset()
        useRobolectricApplication()
        @Suppress("DEPRECATION")
        root = Environment.getExternalStorageDirectory().path
        File(root).mkdirs()
        mockStorageRoot(root)
        Settings.TRASH_ENABLED.putValue(true)
        Settings.TRASH_OFFER_PERMANENT.putValue(true)
        Settings.TRASH_RETENTION_DAYS.putValue("30")
    }

    @After
    fun tearDown() {
        unmockkObject(Trash)
        File(root, Trash.DIRECTORY_NAME).deleteRecursively()
    }

    private fun trashFile(name: String, deletedAt: Long, content: String = name, originalPath: String = "$root/$name") =
        TrashEntry("$deletedAt-${name.hashCode()}", root, originalPath, deletedAt).also { entry ->
            entry.file.parentFile!!.mkdirs()
            entry.infoFile.parentFile!!.mkdirs()
            entry.file.writeText(content)
            entry.infoFile.outputStream().use { Trash.formatInfo(originalPath, deletedAt).store(it, null) }
        }

    @Test
    fun deleteTree_removesALinkButNotWhatItPointsTo() {
        val root = kotlin.io.path.createTempDirectory(File(this.root).toPath(), "links").toFile()
        try {
            val outside = root.resolve("outside").apply { mkdirs() }
            outside.resolve("keep.txt").writeText("keep")
            val trashed = root.resolve("trashed").apply { resolve("sub").mkdirs() }
            trashed.resolve("sub/a.txt").writeText("a")
            java.nio.file.Files.createSymbolicLink(trashed.resolve("sub/link").toPath(), outside.toPath())

            val removed = Paths.get(trashed.path).deleteTree()
            assertTrue(SyscallLog.calls.joinToString("\n"), removed)

            assertFalse(trashed.exists())
            assertEquals("keep", outside.resolve("keep.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun trashingAFolderRemovesRenderedCopiesOfItsChildren() {
        val folder = File(root, "pictures").apply { mkdirs() }
        File(folder, "holiday.jpg").writeText("photo")
        val cache = me.zhanghai.android.files.app.application.cacheDir
        val copy = File(cache, "shared-edits/old/holiday-bearbeitet.jpg")
        copy.parentFile!!.mkdirs()
        copy.writeText("pixels")
        moveToTrashWith(folder) { from, to -> assertTrue(from.renameTo(to)) }.getOrThrow()
        assertFalse(copy.exists())
        assertEquals("photo", File(Trash.entries().single().file, "holiday.jpg").readText())
    }

    @Test
    fun expiryCleansAllRemovedVideosTogether() {
        val now = PLAUSIBLE + 40L * 24 * 60 * 60 * 1000
        val entries = (1..3).map { trashFile("expired-$it.mp4", PLAUSIBLE) }
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            Trash.purgeExpired(now)
            assertTrue(entries.none { it.file.exists() })
            io.mockk.verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
        }
    }

    @Test
    fun expiryForgetsTheOriginalButNeverAReplacementAtTheSamePath() {
        val now = PLAUSIBLE + 40L * 24 * 60 * 60 * 1000
        val gone = trashFile("gone.mp4", PLAUSIBLE)
        val back = trashFile("back.mp4", PLAUSIBLE)
        File(back.originalPath).writeText("replacement")
        val prefs = me.zhanghai.android.files.app.application.getSharedPreferences("video_watched", 0)
        prefs.edit().putLong(gone.originalPath + "|5", 1).putLong(back.originalPath + "|5", 2).commit()
        Trash.purgeExpired(now)
        assertFalse(prefs.contains(gone.originalPath + "|5"))
        assertTrue(prefs.contains(back.originalPath + "|5"))
        assertEquals("replacement", File(back.originalPath).readText())
    }

    @Test
    fun aRecordlessPayloadIsAnOrphanAndARecordedOneIsNot() {
        val kept = trashFile("kept.txt", 1_000)
        val orphan = File(kept.file.parentFile, "2000-deadbeef").apply { writeText("lost") }

        assertEquals(listOf(orphan.path), Trash.orphans().map { it.toString() })
    }

    @Test
    fun aStagedEditIsAnOrphanOnlyAfterTheTrashMoveHasStopped() {
        val entry = trashFile("photo.jpg", PLAUSIBLE)
        assertTrue(entry.file.delete())
        val edits = listOf(".ordo-edit.json", ".ordo-edit.json.bak").map {
            File(entry.file.path + it).apply { writeText("edit") }
        }
        val expired = PLAUSIBLE + 31 * 86_400_000L
        // ImageFileUnits.transfer holds this reservation from before staging through the rename.
        assertTrue(EditRecipeStore.replacing.add(entry.file.toPath()))
        try {
            assertTrue(Trash.orphans().isEmpty())
            Trash.purgeExpired(expired)
            assertTrue(edits.all { it.exists() })
        } finally {
            EditRecipeStore.replacing.remove(entry.file.toPath())
        }

        assertTrue(Trash.entries().isEmpty())
        assertEquals(edits.toSet(), Trash.orphans().map { it.toFile() }.toSet())
        Trash.purgeExpired(expired)
        assertTrue(edits.none { it.exists() })
    }

    @Test
    fun aRecordIsKnownToBelongToItsPayload() {
        val entry = trashFile("a.txt", 1_000)
        assertEquals(entry.file, Trash.payloadOf(java8.nio.file.Paths.get(entry.file.path)))
        assertEquals(entry.file, Trash.payloadOf(java8.nio.file.Paths.get(entry.infoFile.path)))
        assertEquals(null, Trash.payloadOf(java8.nio.file.Paths.get("$root/files/a.txt")))
        assertEquals(null, Trash.payloadOf(java8.nio.file.Paths.get("${entry.file.path}/inside.txt")))
    }

    @Test
    fun anInvalidRecordPayloadIsAnOrphanButAutomaticPurgeLeavesIt() {
        val invalid = trashFile("corrupt.txt", PLAUSIBLE)
        invalid.infoFile.writeText("path=\\uZZZZ\ndeletedAt=$PLAUSIBLE\n")

        assertEquals(listOf(invalid.file.path), Trash.orphans().map { it.toString() })

        Trash.purgeExpired(Long.MAX_VALUE / 2)

        assertTrue(invalid.file.exists())
        assertTrue(invalid.infoFile.exists())
    }

    @Test
    fun aRecordFolderThatCannotBeListedKeepsPayloadsOutOfOrphans() {
        val entry = trashFile("only.txt", PLAUSIBLE)
        assertTrue(entry.infoFile.parentFile!!.deleteRecursively())
        Trash.infoDir(root).writeText("not a folder")
        assertTrue(Trash.infoDir(root).isFile)

        val scan = Trash.scan()

        assertEquals(emptyList<TrashEntry>(), scan.entries)
        assertEquals(emptyList<java8.nio.file.Path>(), scan.orphans)
        assertTrue(entry.file.exists())
    }

    @Test
    fun aPayloadThatArrivesWhileRecordsAreReadIsNotAnOrphan() {
        trashFile("existing.txt", 1_000)
        val payload = File(Trash.filesDir(root), "$PLAUSIBLE-new")
        payload.parentFile!!.mkdirs()
        every { Trash.readInfo(any()) } answers {
            payload.writeText("new")
            callOriginal()
        }

        val scan = Trash.scan()

        assertTrue(payload.exists())
        assertTrue(scan.orphans.isEmpty())
    }

    @Test
    fun aFolderColourThatFailsToFollowKeepsTheRestoreRecord() {
        val file = File(root, "photo.jpg").apply { writeText("pixels") }
        mockkObject(FolderColors)
        // The real move needs the native syscall library; a plain rename stands in for it here.
        mockkStatic("me.zhanghai.android.files.provider.common.PathExtensionsKt")
        try {
            every { any<java8.nio.file.Path>().moveTo(any(), *anyVararg()) } answers {
                assertTrue(File(firstArg<java8.nio.file.Path>().toString()).renameTo(File(secondArg<java8.nio.file.Path>().toString())))
            }
            every { FolderColors.move(any(), any()) } throws IOException("colour store busy")

            val trashed = Trash.moveToTrash(Paths.get(file.path))

            assertFalse(file.exists())
            assertTrue(File(trashed.toString()).exists())
            assertEquals(listOf("$root/photo.jpg"), Trash.entries().map { it.originalPath })
            assertTrue(Trash.orphans().isEmpty())
        } finally {
            unmockkObject(FolderColors)
            unmockkStatic("me.zhanghai.android.files.provider.common.PathExtensionsKt")
        }
    }

    /** [Trash.moveToTrash] of [file] with a move that does [move] instead of the native rename. */
    private fun moveToTrashWith(file: File, move: (File, File) -> Unit): Result<java8.nio.file.Path> {
        mockkStatic("me.zhanghai.android.files.provider.common.PathExtensionsKt")
        try {
            every { any<java8.nio.file.Path>().moveTo(any(), *anyVararg()) } answers {
                move(File(firstArg<java8.nio.file.Path>().toString()), File(secondArg<java8.nio.file.Path>().toString()))
            }
            return runCatching { Trash.moveToTrash(Paths.get(file.path)) }
        } finally {
            unmockkStatic("me.zhanghai.android.files.provider.common.PathExtensionsKt")
        }
    }

    @Test
    fun aMoveThatFailsAfterThePayloadArrivedKeepsTheRecord() {
        val file = File(root, "report.pdf").apply { writeText("pages") }

        val result = moveToTrashWith(file) { from, to ->
            assertTrue(from.renameTo(to))
            throw IOException("I/O error after rename")
        }

        assertTrue(result.exceptionOrNull() is IOException)
        // The file is in the trash, so it must stay listed and restorable: no orphan (#441).
        val entry = Trash.entries().single()
        assertEquals("$root/report.pdf", entry.originalPath)
        assertEquals("pages", entry.file.readText())
        assertTrue(Trash.orphans().isEmpty())
    }

    @Test
    fun failedMoveOfADanglingLinkKeepsItsRestoreRecord() {
        val link = File(root, "link")
        java.nio.file.Files.createSymbolicLink(link.toPath(), File(root, "missing").toPath())
        val result = moveToTrashWith(link) { from, to ->
            assertTrue(from.renameTo(to))
            throw IOException("Lost rename response")
        }
        assertTrue(result.exceptionOrNull() is IOException)
        val info = Trash.infoDir(root).listFiles()!!.single()
        assertEquals(link.path, Trash.readInfo(info)!!.getProperty("path"))
        assertTrue(java.nio.file.Files.isSymbolicLink(Trash.filesDir(root).listFiles()!!.single().toPath()))
    }

    @Test
    fun aMoveThatFailsBeforeAnythingArrivedLeavesTheFileInPlaceAndNoRecord() {
        val file = File(root, "report.pdf").apply { writeText("pages") }
        try {
            val result = moveToTrashWith(file) { _, _ -> throw IOException("No space left on device") }

            assertTrue(result.exceptionOrNull() is IOException)
            assertEquals("pages", file.readText())
            assertTrue(Trash.infoDir(root).list()!!.isEmpty())
            assertTrue(Trash.filesDir(root).list()!!.isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test
    fun purgeDeletesExpiredOrphansAndKeepsEverythingElse() {
        val day = 24L * 60 * 60 * 1000
        val now = 20_100 * day
        val kept = trashFile("kept.txt", now - 29 * day)
        val filesDir = kept.file.parentFile!!
        val expiredOrphan = File(filesDir, "${now - 31 * day}-deadbeef").apply { writeText("lost") }
        val expiredOrphanFolder = File(filesDir, "${now - 40 * day}-cafebabe").apply {
            File(this, "sub").mkdirs()
            File(this, "sub/a.jpg").writeText("a")
        }
        val freshOrphan = File(filesDir, "${now - 29 * day}-0badf00d").apply { writeText("recent") }
        // No trash time in the name: its age is unknown, only "Empty trash" removes it.
        val unnamedOrphan = File(filesDir, "stray.bin").apply { writeText("stray") }

        Trash.purgeExpired(now)

        assertFalse(expiredOrphan.exists())
        assertFalse(expiredOrphanFolder.exists())
        assertTrue(freshOrphan.exists())
        assertTrue(unnamedOrphan.exists())
        assertTrue(kept.file.exists())
        assertTrue(kept.infoFile.exists())
        assertEquals(listOf("kept.txt"), Trash.entries().map { it.name })
        assertEquals(setOf(freshOrphan.path, unnamedOrphan.path), Trash.orphans().map { it.toString() }.toSet())
    }

    /** Trashed while the phone's clock was wrong, as after an empty battery: the real age is unknown. */
    @Test
    fun purgeKeepsWhatCarriesATimeBeforeOrdoExisted() {
        val entry = trashFile("photo.jpg", 3_600_000)
        val orphan = File(Trash.filesDir(root), "3600000-deadbeef").apply { writeText("lost") }
        Trash.purgeExpired(PLAUSIBLE)
        assertTrue(entry.file.exists())
        assertTrue(entry.infoFile.exists())
        assertTrue(orphan.exists())
    }

    @Test
    fun purgeKeepsOrphansWhenRetentionIsOff() {
        val orphan = File(Trash.filesDir(root), "$PLAUSIBLE-deadbeef").apply {
            parentFile!!.mkdirs()
            writeText("lost")
        }
        Settings.TRASH_RETENTION_DAYS.putValue("0")
        Trash.purgeExpired(Long.MAX_VALUE / 2)
        assertTrue(orphan.exists())
    }

    @Test
    fun entriesAreListedNewestFirst() {
        trashFile("old.txt", 1_000)
        trashFile("new.txt", 3_000)
        trashFile("mid.txt", 2_000)
        assertEquals(listOf("new.txt", "mid.txt", "old.txt"), Trash.entries().map { it.name })
        assertEquals("$root/mid.txt", Trash.entries()[1].originalPath)
    }

    @Test
    fun forgedCorruptAndOrphanedInfoFilesAreNotListed() {
        trashFile("good.txt", 1_000)
        // Another app wrote an info file that would restore into app data or outside the volume.
        trashFile("evil1", 1_001, originalPath = "$root/Android/data/com.bank/x")
        trashFile("evil2", 1_002, originalPath = "$root/../../data/x")
        trashFile("evil3", 1_003, originalPath = "/data/local/tmp/x")
        // A Properties file with a broken \u escape.
        val corrupt = trashFile("corrupt.txt", 1_004)
        corrupt.infoFile.writeText("path=\\uZZZZ\ndeletedAt=1\n")
        // No deletion time.
        val noTime = trashFile("notime.txt", 1_005)
        noTime.infoFile.writeText("path=$root/notime.txt\n")
        // The trashed file itself is gone.
        trashFile("orphan.txt", 1_006).file.delete()
        // Not an info file at all.
        File(Trash.infoDir(root), "stray.tmp").writeText("path=$root/stray\ndeletedAt=1\n")
        assertEquals(listOf("good.txt"), Trash.entries().map { it.name })
    }

    @Test
    fun noTrashFolderMeansNoEntries() {
        assertEquals(emptyList<TrashEntry>(), Trash.entries())
        assertEquals(Trash.Summary(0, 0), Trash.summary())
    }

    @Test
    fun purgeDeletesOnlyEntriesPastTheRetention() {
        val day = 24L * 60 * 60 * 1000
        val now = 20_100 * day
        val expired = trashFile("expired.txt", now - 31 * day)
        val expiredFolder = TrashEntry("${now - 40 * day}-dir", root, "$root/Old", now - 40 * day).also {
            File(it.file, "sub").mkdirs()
            File(it.file, "sub/a.jpg").writeText("a")
            it.infoFile.outputStream().use { out -> Trash.formatInfo(it.originalPath, it.deletedAt).store(out, null) }
        }
        val kept = trashFile("kept.txt", now - 29 * day)
        Trash.purgeExpired(now)
        assertFalse(expired.file.exists())
        assertFalse(expired.infoFile.exists())
        assertFalse(expiredFolder.file.exists())
        assertFalse(expiredFolder.infoFile.exists())
        assertTrue(kept.file.exists())
        assertTrue(kept.infoFile.exists())
        assertEquals(listOf("kept.txt"), Trash.entries().map { it.name })
    }

    @Test
    fun purgeRemovesAdjacentAndPrivateEditsOfThePayloadOnly() {
        val store = EditRecipeStore(File(RuntimeEnvironment.getApplication().noBackupFilesDir, "image-edit-recipes").toPath())
        for (privately in listOf(false, true)) {
            val entry = trashFile("expired-$privately.jpg", PLAUSIBLE)
            val fresh = trashFile("fresh-$privately.jpg", PLAUSIBLE + 31 * 86_400_000L)
            fun edits(file: File): List<File> {
                val path = if (privately) store.privateSidecarFor(file.toPath()) else store.sidecarFor(file.toPath())
                path.parent.toFile().mkdirs()
                return listOf(path.toFile(), File("$path.bak")).onEach { it.writeText(file.name) }
            }
            val expired = edits(entry.file)
            val kept = edits(fresh.file)

            Trash.purgeExpired(fresh.deletedAt)

            assertFalse(entry.file.exists())
            assertFalse(entry.infoFile.exists())
            assertTrue(expired.none { it.exists() })
            assertTrue(fresh.file.exists())
            assertTrue(kept.all { it.readText() == fresh.file.name })
        }
    }

    @Test
    fun purgeKeepsEverythingWhenRetentionIsOffOrUnreadable() {
        val entry = trashFile("ancient.txt", PLAUSIBLE)
        Settings.TRASH_RETENTION_DAYS.putValue("0")
        Trash.purgeExpired(Long.MAX_VALUE / 2)
        assertTrue(entry.file.exists())
        Settings.TRASH_RETENTION_DAYS.putValue("never")
        Trash.purgeExpired(Long.MAX_VALUE / 2)
        assertTrue(entry.file.exists())
        assertTrue(entry.infoFile.exists())
    }

    @Test
    fun purgeNeverTouchesForgedEntries() {
        // An expired info file pointing outside the volume: neither listed nor deleted, the file stays.
        val forged = trashFile("forged", PLAUSIBLE, originalPath = "/data/system/x")
        Trash.purgeExpired(Long.MAX_VALUE / 2)
        assertTrue(forged.file.exists())
        assertTrue(forged.infoFile.exists())
    }

    @Test(timeout = 30_000)
    fun infoFilesNamedAfterTheTrashFoldersAreNeitherListedNorPurged() {
        val kept = trashFile("kept.txt", PLAUSIBLE)
        // "...info" gives the id "..", the trash folder itself; "..info" and ".info" give "." and "", its files folder.
        for (name in listOf("...info", "..info", ".info")) {
            File(Trash.infoDir(root), name).outputStream().use {
                Trash.formatInfo("$root/Download/photo.jpg", 0).store(it, null)
            }
        }
        assertEquals(listOf("kept.txt"), Trash.entries().map { it.name })
        Trash.purgeExpired(Long.MAX_VALUE / 2)
        assertTrue(Trash.filesDir(root).isDirectory)
        assertTrue(File(Trash.infoDir(root), "...info").exists())
        assertFalse(kept.file.exists())
    }

    @Test
    fun summaryCountsEntriesAndFolderContents() {
        trashFile("a.txt", 1, content = "12345")
        TrashEntry("2-dir", root, "$root/Dir", 2).also {
            File(it.file, "x").mkdirs()
            File(it.file, "x/b.bin").writeBytes(ByteArray(10))
            it.infoFile.outputStream().use { out -> Trash.formatInfo(it.originalPath, it.deletedAt).store(out, null) }
        }
        assertEquals(Trash.Summary(2, 15), Trash.summary())
    }

    @Test
    fun summaryIsReadAgainOnceTheInfoFolderChanged() {
        val later = Long.MAX_VALUE / 2
        trashFile("a.txt", 1, content = "12345")
        assertEquals(Trash.Summary(1, 5), Trash.summary(later))
        // Cached: a change that does not touch the info folder is not seen.
        Trash.entries().single().file.writeText("1234567890")
        assertEquals(Trash.Summary(1, 5), Trash.summary(later))
        val infoDir = Trash.infoDir(root)
        trashFile("b.txt", 2, content = "123")
        infoDir.setLastModified(infoDir.lastModified() + 1_000)
        assertEquals(Trash.Summary(2, 13), Trash.summary(later))
    }

    @Test(timeout = 30_000)
    fun summaryOfARecentlyChangedFolderIsNotCached() {
        val infoDir = Trash.infoDir(root)
        trashFile("a.txt", 1, content = "12345")
        val mtime = infoDir.lastModified()
        assertEquals(Trash.Summary(1, 5), Trash.summary(mtime + 1_000))
        // A second entry within the same mtime tick (FAT keeps 2 s) leaves the folder's mtime as it was.
        trashFile("b.txt", 2, content = "123")
        infoDir.setLastModified(mtime)
        assertEquals(Trash.Summary(2, 8), Trash.summary(mtime + 1_500))
    }

    @Test(timeout = 30_000)
    fun purgeWaitsForARestoreOfTheSameEntry() {
        val entry = trashFile("old.txt", PLAUSIBLE, content = "keep me")
        val restored = File(root, "old.txt")
        val purge = Thread { Trash.purgeExpired(Long.MAX_VALUE / 2) }
        synchronized(Trash.entryLock) {
            purge.start()
            // The purge reaches the entry while the restore holds it.
            while (purge.isAlive && purge.state != Thread.State.BLOCKED) Thread.sleep(5)
            assertTrue(entry.file.renameTo(restored))
            entry.infoFile.delete()
        }
        purge.join()
        assertEquals("keep me", restored.readText())
        restored.delete()
    }

    @Test(timeout = 30_000)
    fun aSlowerEarlierLoadDoesNotPutBackEntriesThatAreGone() {
        val entry = trashFile("a.txt", 1)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val calls = AtomicInteger()
        try {
            // The first load is still reading while the entry is restored and a second load ends first.
            every { Trash.scan() } answers {
                if (calls.getAndIncrement() == 0) {
                    started.countDown()
                    TrashScan(listOf(entry), emptyList()).also {
                        release.await()
                        finished.countDown()
                    }
                } else {
                    TrashScan(emptyList(), emptyList())
                }
            }
            val viewModel = TrashViewModel()
            // Only once the first load is reading; cancelled before that, it would never read at all.
            assertTrue(started.await(10, TimeUnit.SECONDS))
            viewModel.reload()
            idleMainUntil { viewModel.isLoading.value == false }
            assertEquals(emptyList<TrashItem>(), viewModel.items.value)
            release.countDown()
            assertTrue(finished.await(10, TimeUnit.SECONDS))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(emptyList<TrashItem>(), viewModel.items.value)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun reloadReadsEachInfoFileOnlyOnce() {
        trashFile("good.txt", 1_000)
        val invalid = trashFile("bad.txt", 2_000)
        invalid.infoFile.writeText("path=\\uZZZZ\ndeletedAt=2000\n")
        val reads = AtomicInteger()
        every { Trash.readInfo(any()) } answers {
            reads.incrementAndGet()
            callOriginal()
        }

        val viewModel = TrashViewModel()
        idleMainUntil { viewModel.isLoading.value == false }

        assertEquals(2, reads.get())
    }

    @Test
    fun anUnreadableRecordDoesNotOfferEmptyTrash() {
        val entry = trashFile("only.txt", PLAUSIBLE)
        assertTrue(entry.infoFile.delete())
        assertTrue(entry.infoFile.mkdirs())

        val viewModel = TrashViewModel()
        idleMainUntil { viewModel.isLoading.value == false }

        assertEquals(emptyList<TrashItem>(), viewModel.items.value)
        assertFalse(viewModel.hasOrphans)
        assertTrue(entry.file.exists())
    }

    @Test
    fun deleteOfferFollowsTheSettingsAndWhatCanBeTrashed() {
        val inside = Paths.get("$root/DCIM/a.jpg")
        val appData = Paths.get("$root/Android/data/com.example/a")
        assertTrue(Trash.canTrash(inside))
        assertFalse(Trash.canTrash(appData))
        assertFalse(Trash.canTrash(Paths.get("/data/local/tmp/a")))
        assertEquals(DeleteOffer.TRASH_OR_PERMANENT, Trash.deleteOffer(listOf(inside)))
        // One file that cannot go to the trash makes the whole delete permanent.
        assertEquals(DeleteOffer.PERMANENT, Trash.deleteOffer(listOf(inside, appData)))
        Settings.TRASH_OFFER_PERMANENT.putValue(false)
        assertEquals(DeleteOffer.TRASH, Trash.deleteOffer(listOf(inside)))
        Settings.TRASH_ENABLED.putValue(false)
        assertFalse(Trash.isEnabled)
        assertEquals(DeleteOffer.PERMANENT, Trash.deleteOffer(listOf(inside)))
    }

    @Test
    fun androidsOwnTrashIsDeletedPermanentlyAndNeverMoved() {
        Settings.TRASH_OFFER_PERMANENT.putValue(false)
        for (path in listOf("/storage/emulated/0/.trash-storage/DCIM/Camera/.trashed-1790000000-a.jpg",
            "/storage/1A2B-3C4D/.trash-storage/Pictures/.trashed-1790000000-b.jpg")) {
            val system = Paths.get(path)
            assertFalse(path, Trash.canTrash(system))
            assertEquals(path, DeleteOffer.PERMANENT, Trash.deleteOffer(listOf(system)))
            assertEquals(path, DeleteOffer.PERMANENT, Trash.deleteOffer(listOf(Paths.get("$root/DCIM/a.jpg"), system)))
            // Refused before anything is written: Android forbids moving out of its trash.
            assertThrows(IOException::class.java) { Trash.moveToTrash(system) }
        }
        assertEquals(DeleteOffer.TRASH, Trash.deleteOffer(listOf(Paths.get("/storage/emulated/0/DCIM/a.jpg"))))
    }

    @Test
    fun primaryRootIsAlwaysATrashRoot() {
        assertEquals(root, Trash.roots().first())
        assertEquals(File(root, ".OrdoTrash/files"), Trash.filesDir(root))
        assertNull(Trash.rootOf("$root/.OrdoTrash/files/1-a"))
    }

    companion object {
        private const val DEVICE_ROOT = "/storage/emulated/0"

        /** [root] obeys the same rules as the device's primary storage. */
        fun mockStorageRoot(root: String) {
            mockkObject(Trash)
            every { Trash.rootOf(any()) } answers {
                val path = firstArg<String>()
                if (path.startsWith("$root/")) {
                    Trash.rootOf(DEVICE_ROOT + path.substring(root.length))?.let { root }
                } else {
                    callOriginal()
                }
            }
        }
    }
}

/** A time an entry can really have been trashed at. */
private const val PLAUSIBLE = 1_750_000_000_000L
