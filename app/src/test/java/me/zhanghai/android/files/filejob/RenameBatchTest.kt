/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java8.nio.file.Paths
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.filelist.BatchRename.Mode
import me.zhanghai.android.files.filelist.BatchRename.Rule
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule as JunitRule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class RenameBatchTest {
    @get:JunitRule val folder = TemporaryFolder()
    private lateinit var dir: File
    private fun write(name: String, content: String = name) = File(dir, name).apply { writeText(content) }
    private fun snapshot() = dir.listFiles()!!.associate { it.name to it.readText() }
    private fun preview(vararg names: String, rule: Rule = Rule(Mode.NUMBER, "x")) =
        RenameBatch.read(names.map { Paths.get(File(dir, it).path) }).preview(rule)

    @Before fun setUp() {
        useRobolectricApplication()
        SyscallLog.reset()
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
        startJournalsAgain()
        dir = folder.newFolder()
    }

    @After fun reset() {
        Thread.interrupted()
        SyscallLog.reset()
    }

    @Test fun swapAndOneUndoRespectListOrderIncludingRecipesAndBackups() {
        for (prefix in listOf("x01.jpg", "x02.jpg")) {
            write(prefix)
            for (ending in ImageFileUnits.endings) write(prefix + ending)
        }
        val before = snapshot()
        val plan = preview("x02.jpg.ordo-edit.json", "x02.jpg", "x01.jpg")
        assertTrue(plan.ready)
        assertEquals(6, plan.rows.size)
        val undo = RenameBatch.apply(plan)
        assertEquals(before.mapValues { (key, _) -> key.replace("01", "__").replace("02", "01").replace("__", "02") }, snapshot())
        RenameBatch.apply(undo)
        assertEquals(before, snapshot())
    }

    @Test fun chainWithSubtitlesAndUnrelatedPrefix() {
        listOf("x01.mkv", "x01.de.forced.srt", "x02.mkv", "x02.vtt", "x010.srt").forEach { write(it) }
        val before = snapshot()
        val plan = preview("x01.mkv", "x01.de.forced.srt", "x02.mkv", rule = Rule(Mode.NUMBER, "x", start = 2))
        assertEquals(4, plan.rows.size)
        val undo = RenameBatch.apply(plan)
        assertEquals(mapOf("x02.mkv" to "x01.mkv", "x02.de.forced.srt" to "x01.de.forced.srt",
            "x03.mkv" to "x02.mkv", "x03.vtt" to "x02.vtt", "x010.srt" to "x010.srt"), snapshot())
        RenameBatch.apply(undo)
        assertEquals(before, snapshot())
    }

    @Test fun hiddenTargetsOrphanEditsAndCompanionCollisionsBlockEverything() {
        for (target in listOf("x02.jpg", "x01.jpg.ordo-edit.json", "x01.jpg.ordo-edit.json.bak", "x03.de.srt")) {
            dir = folder.newFolder()
            listOf("a.jpg", "b.jpg", "c.mp4", "c.de.srt", target).forEach { write(it) }
            val before = snapshot()
            val plan = preview("a.jpg", "b.jpg", "c.mp4")
            assertFalse(target, plan.ready)
            assertThrows(IOException::class.java) { RenameBatch.apply(plan) }
            assertEquals(before, snapshot())
        }
    }

    @Test fun changesAfterPreviewAndAfterCompletionBlockTheWholeGroup() {
        write("a.jpg")
        write("b.jpg")
        val plan = preview("a.jpg", "b.jpg")
        write("b.jpg.ordo-edit.json")
        val before = snapshot()
        assertThrows(IOException::class.java) { RenameBatch.apply(plan) }
        assertEquals(before, snapshot())
        val undo = RenameBatch.apply(preview("a.jpg", "b.jpg"))
        val thief = write("a.jpg", "another app")
        val after = snapshot()
        assertThrows(IOException::class.java) { RenameBatch.apply(undo) }
        assertEquals(after, snapshot())
        thief.delete()
        write("x02.jpg", "replaced")
        val changed = snapshot()
        assertThrows(IOException::class.java) { RenameBatch.apply(undo) }
        assertEquals(changed, snapshot())
    }

    @Test fun noOverwriteEvenAtFinalSyscallAndNoUnsafeFallback() {
        write("a")
        write("b")
        val plan = preview("a", "b")
        SyscallLog.noReplaceSupported = false
        assertThrows(IOException::class.java) { RenameBatch.apply(plan) }
        assertEquals(mapOf("a" to "a", "b" to "b"), snapshot())
        SyscallLog.noReplaceSupported = true
        SyscallLog.before = { call -> if (call.startsWith("rename ") && call.endsWith(" -> $dir/x02")) write("x02", "new") }
        assertThrows(IOException::class.java) { RenameBatch.apply(plan) }
        assertEquals(mapOf("a" to "a", "b" to "b", "x02" to "new"), snapshot())
    }

    @Test fun cancellationAndWriteFailureAtEveryMoveRollBackTheWholeGroup() {
        write("x01")
        write("x02")
        val before = snapshot()
        for (cancel in listOf(true, false)) for (step in 1..3) {
            var moves = 0
            SyscallLog.before = { call ->
                if (call.startsWith("rename ") && ++moves == step) {
                    if (cancel) throw InterruptedIOException()
                    throw SyscallException("rename", OsConstants.ENOSPC)
                }
            }
            assertThrows(IOException::class.java) { RenameBatch.apply(preview("x02", "x01")) }
            assertEquals(before, snapshot())
        }
    }

    private class Killed : Error()

    @Test fun killedDuringAnyStepRecoversTwiceWithoutMixingSwappedFiles() {
        write("x01")
        write("x02")
        val before = snapshot()
        for (step in 1..3) {
            var moves = 0
            SyscallLog.before = { if (it.startsWith("rename ") && ++moves == step) throw Killed() }
            assertThrows(Killed::class.java) { RenameBatch.apply(preview("x02", "x01")) }
            SyscallLog.reset()
            startJournalsAgain()
            repeat(2) { putBackReplacedFiles() }
            assertEquals(before, snapshot())
            assertFalse(File(application.noBackupFilesDir, "replaced-files").readText().contains("rename-batch:"))
        }
    }

    @Test fun playlistFollowsASwapOnceAndKeepsCommentsAndLineEnds() {
        val store = PlaylistStore.music()
        store.dir.mkdirs()
        val list = File(store.dir, "my.m3u8")
        write("x01.mp3")
        write("x02.mp3")
        val old = "#EXTM3U\r\n#EXTINF:5,First\r\n$dir/x01.mp3\r\n$dir/x02.mp3"
        list.writeText(old)
        try {
            val undo = RenameBatch.apply(preview("x02.mp3", "x01.mp3"))
            FilePlaceStore.drain()
            assertEquals(old.substringBefore("$dir/") + "$dir/x02.mp3\r\n$dir/x01.mp3", list.readText())
            RenameBatch.apply(undo)
            FilePlaceStore.drain()
            assertEquals(old, list.readText())
        } finally {
            list.delete()
        }
    }

    @Test fun liveOrRepeatedRecoveryNeverTakesNamesFromAnActiveSwap() {
        write("x01")
        write("x02")
        var count = 0
        SyscallLog.before = { if (it.startsWith("rename ") && ++count == 2) putBackReplacedFiles() }
        val undo = RenameBatch.apply(preview("x02", "x01"))
        putBackReplacedFiles()
        assertEquals(mapOf("x01" to "x02", "x02" to "x01"), snapshot())
        RenameBatch.apply(undo)
        assertEquals(mapOf("x01" to "x01", "x02" to "x02"), snapshot())
    }

    @Test fun occupiedOriginalDuringRollbackKeepsBothFilesVisible() {
        write("one")
        write("two")
        SyscallLog.before = { call ->
            if (call.startsWith("rename ") && call.endsWith(" -> $dir/x02")) {
                write("one", "late")
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(preview("one", "two")) }
        assertEquals(mapOf("one" to "late", "one (2)" to "one", "two" to "two"), snapshot())
    }

    @Test fun brokenSymlinkIsAnOccupiedNameAndTheLinkIsNeverFollowed() {
        write("one")
        write("two")
        val link = File(dir, "x02").toPath()
        java.nio.file.Files.createSymbolicLink(link, File(dir, "gone").toPath())
        val plan = preview("one", "two")
        assertFalse(plan.ready)
        assertTrue(java.nio.file.Files.isSymbolicLink(link))
        assertEquals("one", File(dir, "one").readText())
    }

    @Test fun twoVideosSharingASubtitleRequireAChoice() {
        listOf("A.mkv", "A.mp4", "A.en.srt").forEach { write(it) }
        assertFalse(preview("A.mkv", "A.mp4").ready)
        assertFalse(preview("A.mkv").ready)
    }

    @Test fun privateRecipeKeepsItsKeyThroughAFolderRenameAndBack() {
        val album = File(dir, "album.a").apply { mkdir() }
        val image = File(album, "photo.jpg").apply { writeText("photo") }
        val store = ImageFileUnits.store
        val edit = store.privateSidecarFor(image.toPath()).toFile()
        edit.parentFile!!.mkdirs()
        edit.writeText("private edit")
        write("a.txt")
        val undo = RenameBatch.apply(preview("album.a", "a.txt"))
        val renamed = File(dir, "x01/photo.jpg").toPath()
        assertEquals("private edit", store.privateFilesFor(renamed, renamed).getValue("").toFile().readText())
        RenameBatch.apply(undo)
        assertEquals("private edit", edit.readText())
        assertEquals("photo", image.readText())
    }

    @Test fun damagedBytesAndLiteralReplacementCharacterDoNotAliasEvenAfterAKill() {
        val bad = "bad\uf7ff.jpg"
        val literal = "bad\ufffd.jpg"
        for (name in listOf(bad, literal)) {
            write(name)
            write("$name.ordo-edit.json")
        }
        val before = snapshot()
        val path = me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider.fileSystem
            .getPath(me.zhanghai.android.files.provider.linux.nameOfDisk("$dir/$bad"))
        val plan = RenameBatch.read(listOf(path)).preview(Rule(Mode.NUMBER, "fixed"))
        var count = 0
        SyscallLog.before = { if (it.startsWith("rename ") && ++count == 2) throw Killed() }
        assertThrows(Killed::class.java) { RenameBatch.apply(plan) }
        SyscallLog.reset()
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals(before, snapshot())
        val undo = RenameBatch.apply(plan)
        assertEquals(bad, File(dir, "fixed01.jpg").readText())
        assertEquals(literal, File(dir, literal).readText())
        RenameBatch.apply(undo)
        assertEquals(before, snapshot())
    }

    @Test fun failedSyncAtEveryPhaseKeepsAllOriginalsAndRecoveryIsRepeatable() {
        write("x01")
        write("x02")
        val before = snapshot()
        for (step in 1..4) {
            var syncs = 0
            SyscallLog.before = { call ->
                if (call.startsWith("fsync ") && ++syncs == step) throw SyscallException("fsync", OsConstants.EIO)
            }
            assertThrows(IOException::class.java) { RenameBatch.apply(preview("x02", "x01")) }
            SyscallLog.reset()
            startJournalsAgain()
            repeat(2) { putBackReplacedFiles() }
            assertEquals("failed sync $step", before, snapshot())
        }
    }

    @Test fun killedAtEachSyncCannotLeaveAPartialResult() {
        // Data preflight, intent, renamed data, COMPLETE, empty journal.
        for (step in 1..5) {
            dir = folder.newFolder()
            write("x01")
            write("x02")
            val before = snapshot()
            var syncs = 0
            SyscallLog.before = { call -> if (call.startsWith("fsync ") && ++syncs == step) throw Killed() }
            assertThrows(Killed::class.java) { RenameBatch.apply(preview("x02", "x01")) }
            SyscallLog.reset()
            startJournalsAgain()
            repeat(2) { putBackReplacedFiles() }
            assertEquals("kill at sync $step", if (step < 4) before else mapOf("x01" to "x02", "x02" to "x01"), snapshot())
        }
    }

    @Test fun rememberedPlacesAndPendingPlaybackQueueFollowASwapAndItsUndo() {
        val first = Paths.get(write("x01.txt").path)
        val second = Paths.get(write("x02.txt").path)
        val store = me.zhanghai.android.files.viewer.text.TextPlaceStore(application)
        val original = listOf(first, second)
        val uris = original.map { it.toUri().toString() }
        store.pinAll(listOf(uris.first()))
        val playback = me.zhanghai.android.files.player.PlaybackStateStore(application)
        playback.writeQueue(uris)
        val requests = me.zhanghai.android.files.player.AudioQueueRequests
        val token = requests.register(me.zhanghai.android.files.player.AudioQueueRequests.Request(original, 0))
        val undo = RenameBatch.apply(preview("x02.txt", "x01.txt"))
        assertNull(store.read(uris.first()))
        assertEquals(0, store.read(uris.last()))
        assertEquals(original.reversed(), requests.from(token)!!.paths)
        assertEquals(uris.reversed(), playback.read()!!.paths)
        RenameBatch.apply(undo)
        assertEquals(0, store.read(uris.first()))
        assertNull(store.read(uris.last()))
        assertEquals(original, requests.from(token)!!.paths)
        assertEquals(uris, playback.read()!!.paths)
        requests.release(token)
    }

    @Test fun undoDoesNotAdoptOrAbandonARecipeAddedAfterRenaming() {
        for (added in listOf("a.jpg", "x01.jpg")) {
            dir = folder.newFolder()
            write("a.jpg")
            write("b.jpg")
            val undo = RenameBatch.apply(preview("a.jpg", "b.jpg"))
            write("$added.ordo-edit.json")
            val before = snapshot()
            assertThrows(IOException::class.java) { RenameBatch.apply(undo) }
            assertEquals(before, snapshot())
        }
    }

    @Test fun recoveryWaitsForAMissingFolderEvenIfNoTemporaryFileCanBeSeen() {
        write("a")
        write("b")
        val before = snapshot()
        var moves = 0
        SyscallLog.before = { if (it.startsWith("rename ") && ++moves == 2) throw Killed() }
        assertThrows(Killed::class.java) { RenameBatch.apply(preview("a", "b")) }
        SyscallLog.reset()
        startJournalsAgain()
        val elsewhere = File(folder.root, "offline")
        assertTrue(dir.renameTo(elsewhere))
        putBackReplacedFiles()
        assertTrue(elsewhere.renameTo(dir))
        putBackReplacedFiles()
        assertEquals(before, snapshot())
    }

    @Test fun neverAdoptUnrelatedSubtitlesOrCreateAmbiguousPairs() {
        write("old.mkv")
        write("x01.de.srt")
        assertFalse(preview("old.mkv").ready)
        write("other.mp4")
        write("other.fr.srt")
        write("x01.mkv")
        assertFalse(preview("other.mp4").ready)
    }

    @Test fun unchangedSubtitleDoesNotBlockUndoOfAnExtensionChange() {
        write("film.mkv")
        write("film.en.vtt")
        val before = snapshot()
        val undo = RenameBatch.apply(preview("film.mkv", rule = Rule(Mode.EXTENSION, ".mp4")))
        assertEquals("film.mkv", File(dir, "film.mp4").readText())
        RenameBatch.apply(undo)
        assertEquals(before, snapshot())
    }

    @Test fun evenTheLongestOriginalGetsAVisibleNameWhenReclaimedDuringRollback() {
        val long = "ä".repeat(127) + "b"
        write(long)
        write("two")
        SyscallLog.before = { call ->
            if (call.startsWith("rename ") && call.endsWith(" -> $dir/x02")) {
                write(long, "late")
                throw InterruptedIOException()
            }
        }
        assertThrows(InterruptedIOException::class.java) { RenameBatch.apply(preview(long, "two")) }
        val after = snapshot()
        assertEquals(3, after.size)
        assertEquals("late", after[long])
        assertEquals(setOf("late", "two", long), after.values.toSet())
        assertFalse(after.keys.any { it.startsWith(".ordo-rename-") })
    }

    @Test fun writerReplacingAnOriginalDuringStagingNeverLeavesTheirFileHidden() {
        write("one")
        write("two")
        val plan = preview("one", "two")
        SyscallLog.before = { call ->
            if (call.startsWith("rename $dir/two ->")) write("two", "saved at the last instant")
        }
        assertThrows(IOException::class.java) { RenameBatch.apply(plan) }
        assertEquals(mapOf("one" to "one", "two" to "saved at the last instant"), snapshot())
    }

    @Test fun secondKillDuringRecoveryStillFindsAllOriginalNames() {
        for (next in 1..3) {
            dir = folder.newFolder()
            write("x01")
            write("x02")
            val original = snapshot()
            var moves = 0
            SyscallLog.before = {
                if (it.startsWith("rename ")) ++moves
                if (it == "fsync $dir" && moves == 3) throw Killed()
            }
            assertThrows(Killed::class.java) { RenameBatch.apply(preview("x02", "x01")) }
            startJournalsAgain()
            moves = 0
            SyscallLog.before = { if (it.startsWith("rename ") && ++moves == next) throw Killed() }
            assertThrows(Killed::class.java) { putBackReplacedFiles() }
            SyscallLog.reset()
            startJournalsAgain()
            putBackReplacedFiles()
            assertEquals(original, snapshot())
        }
    }

    @Test fun noStagingPathIsEverSavedInThePlaybackQueue() {
        val uris = listOf("x01.mp3", "x02.mp3").map { Paths.get(write(it).path).toUri().toString() }
        val playback = me.zhanghai.android.files.player.PlaybackStateStore(application)
        playback.writeQueue(uris)
        val prefs = application.getSharedPreferences(
            me.zhanghai.android.files.player.PlaybackStateStore.PREFERENCES_NAME, android.content.Context.MODE_PRIVATE
        )
        val seen = mutableListOf<List<String>>()
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            playback.read()?.paths?.let { seen.add(it) }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        try {
            // The queue is saved by the store's worker.
            val undo = RenameBatch.apply(preview("x02.mp3", "x01.mp3"))
            me.zhanghai.android.files.testing.idleMainUntil { seen.isNotEmpty() }
            RenameBatch.apply(undo)
            me.zhanghai.android.files.testing.idleMainUntil { seen.size > 1 }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(listOf(uris.reversed(), uris), seen)
        } finally {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    @Test fun folderColorsAndHiddenChildrenArePublishedOncePerSwap() {
        val first = Paths.get(File(dir, "x01").apply { mkdir() }.path)
        val second = Paths.get(File(dir, "x02").apply { mkdir() }.path)
        val colors = me.zhanghai.android.files.settings.FolderColors
        val hidden = me.zhanghai.android.files.settings.HiddenFromView
        colors.set(listOf(first), "blue")
        colors.set(listOf(second), "red")
        hidden.add(listOf(first.resolve("child")))
        me.zhanghai.android.files.testing.idleMainUntil {
            colors.get(second) == "red" && hidden.contains(first.resolve("child"))
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val previous = colors.changes.value!!
        val undo = RenameBatch.apply(preview("x02", "x01"))
        me.zhanghai.android.files.testing.idleMainUntil {
            colors.get(first) == "red" && colors.get(second) == "blue" && hidden.contains(second.resolve("child"))
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(previous + 1, colors.changes.value)
        assertFalse(hidden.contains(first.resolve("child")))
        RenameBatch.apply(undo)
        me.zhanghai.android.files.testing.idleMainUntil {
            colors.get(first) == "blue" && colors.get(second) == "red" && hidden.contains(first.resolve("child"))
        }
    }
}
