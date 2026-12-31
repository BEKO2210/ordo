/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.LoudnessAnalysis
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.audio.additionalMusicCandidates
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore
import me.zhanghai.android.files.viewer.video.picture.PictureAdjustments
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleChoice
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class MediaMemoryTest {
    @get:Rule val temp = TemporaryFolder()
    private val video get() = VideoResumeStore(application)
    private val seen get() = VideoWatchedStore(application)
    private val books get() = LongFormPositionStore(application)
    private val history get() = PlayHistoryStore(application)
    private val lists get() = listOf(PlaylistStore.music(), PlaylistStore.video())
    private val File.nio get() = Paths.get(path)
    private val File.uri get() = nio.toUri().toString()
    private val File.key get() = VideoResumeStore.key(uri, length(), lastModified())
    private fun file(name: String) = File(temp.root, name).apply { parentFile!!.mkdirs(); writeText("data") }

    @Before fun setUp() {
        useRobolectricApplication()
        Settings.VIDEO_NO_HISTORY.putValue(false)
    }

    @After fun reset() {
        FilePlaceStore.drain()
        lists.forEach { it.delete(PlaylistStore.FAVORITES_FILE) }
        Settings.MUSIC_EXTRA_FOLDERS.putValue(emptySet())
        Settings.VIDEO_HIDDEN_FOLDERS.putValue(emptySet())
    }

    @Test fun folderMoveUsesTheNewTimestampAndFollowsBothKindsOfPath() = runBlocking {
        val film = file("b/sub/ä | #1.mkv")
        val captions = file("b/sub/ä | #1.srt")
        val other = file("bc/sub/ä | #1.mkv")
        val from = File(temp.root, "b")
        val to = File(temp.newFolder("card"), "new folder")
        val moved = File(to, "sub/${film.name}")
        val subs = SubtitleStore.load(application)
        val picture = PictureAdjustStore.load(application)
        val adjustments = PictureAdjustments(contrast = 3)
        val choice = SubtitleStore.Entry(SubtitleChoice.File(captions.uri), 450, "UTF-8", "abc")
        val loudness = application.getSharedPreferences(LoudnessAnalysis.CACHE_NAME, 0)
        loudness.edit().putString(film.path, "${film.length()}|${film.lastModified()}|2;x").apply()
        Settings.MUSIC_EXTRA_FOLDERS.putValue(setOf(from.path))
        Settings.VIDEO_HIDDEN_FOLDERS.putValue(setOf(film.parent!!))
        video.write(film.key, 41_000, 120_000, 42)
        video.write(other.key, 51_000, 120_000, 43)
        seen.set(listOf("${film.path}|4", "${other.path}|4"), true, 44)
        subs.write(film.uri, choice)
        picture.write(film.uri, adjustments)
        lists.forEach { it.write(PlaylistStore.FAVORITES_FILE, listOf(film.path, other.path)) }
        assertTrue(from.renameTo(to))
        assertTrue(moved.setLastModified(1_700_000_000_000))
        TextMemory.moved(from.nio, to.nio)
        FilePlaceStore.drain()
        ShadowLooper.idleMainLooper()
        assertEquals(41_000L, video.read(moved.key))
        assertEquals(51_000L, video.read(other.key))
        assertEquals(2, video.readAll().size)
        assertEquals(mapOf("${moved.path}|4" to 44L, "${other.path}|4" to 44L), seen.all())
        assertNull(subs.read(film.uri))
        assertEquals(choice.copy(choice = SubtitleChoice.File(File(moved.parent, captions.name).uri)), subs.read(moved.uri))
        assertEquals(adjustments, picture.read(moved.uri))
        assertNull(picture.read(film.uri))
        assertEquals(mapOf(moved.path to "4|${moved.lastModified()}|2;x"), loudness.all)
        assertEquals(setOf(to.path), Settings.MUSIC_EXTRA_FOLDERS.value)
        assertEquals(setOf(moved.parent), Settings.VIDEO_HIDDEN_FOLDERS.value)
        lists.forEach { assertEquals(listOf(moved.path, other.path), it.read(PlaylistStore.FAVORITES_FILE)) }
    }

    @Test fun swapReadsBothOriginalsBeforeWritingEither() {
        val a = file("a.mp4")
        val b = file("b.mp4")
        video.write(a.key, 21_000, 120_000, 1)
        video.write(b.key, 32_000, 120_000, 2)
        books.save(a.uri, 55_000, 90_000, 3)
        books.save(b.uri, 90_000, 90_000, 4)
        history.record(a.uri, 5)
        history.record(a.uri, 6)
        history.record(b.uri, 7)
        lists.forEach { it.write(PlaylistStore.FAVORITES_FILE, listOf(a.path, b.path)) }
        val tmp = File(temp.root, "tmp")
        assertTrue(a.renameTo(tmp) && b.renameTo(a) && tmp.renameTo(b))
        TextMemory.moved(mapOf(a.nio to b.nio, b.nio to a.nio))
        FilePlaceStore.drain()
        assertEquals(32_000L, video.read(a.key))
        assertEquals(21_000L, video.read(b.key))
        assertEquals(listOf(a.uri to 90_000L, b.uri to 55_000L), books.read().map { it.pathUri to it.positionMs })
        assertEquals(listOf(a.uri to 1, b.uri to 2), history.read().map { it.pathUri to it.count })
        lists.forEach { assertEquals(listOf(b.path, a.path), it.read(PlaylistStore.FAVORITES_FILE)) }
    }

    @Test fun overwriteDropsTheOldTargetsOtherKeysEvenWithoutASourceEntry() {
        val a = file("a.mp4")
        val b = file("b.mp4").apply { appendText("longer") }
        video.write(b.key, 50_000, 90_000)
        seen.set(listOf("${b.path}|10"), true)
        books.save(a.uri, 22_000, 90_000, 2)
        books.save(b.uri, 33_000, 90_000, 3)
        history.record(b.uri, 4)
        lists.forEach { it.write(PlaylistStore.FAVORITES_FILE, listOf(b.path, a.path)) }
        assertTrue(a.renameTo(b))
        TextMemory.moved(a.nio, b.nio)
        FilePlaceStore.drain()
        assertTrue(video.readAll().isEmpty())
        assertTrue(seen.all().isEmpty())
        assertTrue(history.read().isEmpty())
        assertEquals(LongFormPositionStore.Entry(b.uri, 22_000, 90_000, 2), books.read().single())
        lists.forEach { assertEquals(listOf(b.path), it.read(PlaylistStore.FAVORITES_FILE)) }
    }

    @Test fun replacingALocalFilmFromAnotherProviderDropsLocalOnlyMarks() {
        val source = file("source.mp4")
        val target = file("target.mp4")
        seen.set(listOf("${target.path}|4"), true)
        assertTrue(source.renameTo(target))
        TextMemory.moved(NioTestFileSystem().path(source), target.nio)
        FilePlaceStore.drain()
        assertTrue(seen.all().isEmpty())
    }

    @Test fun aSeparateSubtitleMoveAndDeleteLeaveTheFilmsOtherChoicesAlone() = runBlocking {
        val film = file("film.mkv")
        val sub = file("text.srt")
        val renamed = File(temp.root, "new.srt")
        val store = SubtitleStore.load(application)
        store.write(film.uri, SubtitleStore.Entry(SubtitleChoice.File(sub.uri), 123))
        assertTrue(sub.renameTo(renamed))
        TextMemory.moved(sub.nio, renamed.nio)
        FilePlaceStore.drain()
        assertEquals(SubtitleChoice.File(renamed.uri), store.read(film.uri)?.choice)
        assertTrue(renamed.delete())
        TextMemory.deleted(renamed.nio)
        FilePlaceStore.drain()
        assertEquals(SubtitleStore.Entry(null, 123), store.read(film.uri))
    }

    @Test fun aBatchDeletionAlsoDropsReferencesFromOtherFilmsAndFolderSettings() = runBlocking {
        val film = file("film.mkv")
        val sub = file("folder/text.srt")
        val folder = sub.parentFile!!
        val store = SubtitleStore.load(application)
        store.write(film.uri, SubtitleStore.Entry(SubtitleChoice.File(sub.uri), 123))
        Settings.MUSIC_EXTRA_FOLDERS.putValue(setOf(folder.path, temp.root.path))
        assertTrue(folder.deleteRecursively())
        DeletedFiles().use { batch ->
            for (file in listOf(sub, folder)) {
                TextMemory.deleted(file.nio, batched = true)
                batch.deleted(file.nio, false)
            }
        }
        ShadowLooper.idleMainLooper()
        assertEquals(SubtitleStore.Entry(null, 123), store.read(film.uri))
        assertEquals(setOf(temp.root.path), Settings.MUSIC_EXTRA_FOLDERS.value)
    }

    @Test fun aChosenMusicFolderIsSilentWhileInTheTrash() {
        val folder = file("music/song.mp3").parentFile!!
        val trash = File(temp.root, "${Trash.DIRECTORY_NAME}/files/id").apply { parentFile!!.mkdirs() }
        Settings.MUSIC_EXTRA_FOLDERS.putValue(setOf(folder.path))
        assertTrue(folder.renameTo(trash))
        TextMemory.moved(folder.nio, trash.nio)
        FilePlaceStore.drain()
        ShadowLooper.idleMainLooper()
        assertTrue(Settings.MUSIC_EXTRA_FOLDERS.value!!.all { additionalMusicCandidates(it) {}.none() })
        assertTrue(trash.renameTo(folder))
        TextMemory.moved(trash.nio, folder.nio)
        FilePlaceStore.drain()
        ShadowLooper.idleMainLooper()
        assertEquals(setOf(folder.path), Settings.MUSIC_EXTRA_FOLDERS.value)
    }

    @Test fun deletingAFolderForgetsAllItsMediaButLeavesItsNeighbourAlone() {
        val a = file("b/a.mkv")
        val b = file("bc/b.mkv")
        for (f in listOf(a, b)) {
            video.write(f.key, 21_000, 120_000)
            history.record(f.uri, 1)
            seen.set(listOf("${f.path}|4"), true)
        }
        lists.forEach { it.write(PlaylistStore.FAVORITES_FILE, listOf(a.path, b.path)) }
        assertTrue(a.parentFile!!.deleteRecursively())
        TextMemory.deleted(a.parentFile!!.nio)
        FilePlaceStore.drain()
        assertEquals(b.uri, video.readAll().single().pathUri)
        assertEquals(b.uri, history.read().single().pathUri)
        assertEquals(setOf("${b.path}|4"), seen.all().keys)
        lists.forEach { assertEquals(listOf(b.path), it.read(PlaylistStore.FAVORITES_FILE)) }
    }

    @Test fun forgettingDuringAQueueRenameDoesNotResurrectTheVaultedSong() {
        val queue = PlaybackStateStore(application)
        val gone = file("private.mp3").uri
        val old = file("before.mp3").uri
        val new = file("after.mp3").uri
        queue.writeQueue(listOf(gone, old))
        queue.writePosition(1, 23_000)
        val read = CountDownLatch(1)
        val resume = CountDownLatch(1)
        // Stop follow after it has read the saved queue and before it publishes the renamed one.
        val changes = PathChanges(object : Map<String, String> by mapOf(old to new) {
            override fun get(key: String): String? {
                read.countDown()
                check(resume.await(10, TimeUnit.SECONDS))
                return if (key == old) new else null
            }
        })
        val revision = PlaybackStateStore.revision
        val follow = FutureTask { queue.follow(changes, revision) }
        val forget = FutureTask { PlaybackStateStore(application).forget(gone) }
        Thread(follow).start()
        try {
            assertTrue(read.await(10, TimeUnit.SECONDS))
            // A correctly serialised forget will wait until the rename releases the queue.
            Thread(forget).apply { start() }.join(1_000)
        } finally {
            resume.countDown()
        }
        follow.get(10, TimeUnit.SECONDS)
        forget.get(10, TimeUnit.SECONDS)
        assertEquals(PlaybackStateStore.State(listOf(new), 0, 23_000), queue.read())
        assertEquals(revision + 2, PlaybackStateStore.revision)
    }

    @Test fun alreadyQueuedRenamesSurviveAForgetButNeverReplayOnAReplacementQueue() {
        val queue = PlaybackStateStore(application)
        queue.writeQueue(listOf("private", "a", "b"))
        val revision = PlaybackStateStore.revision
        val swap = PathChanges(mapOf("a" to "b", "b" to "a"))
        queue.forget("private")
        queue.follow(swap, revision)
        queue.follow(PathChanges(mapOf("a" to "c")), revision)
        assertEquals(listOf("b", "c"), queue.read()!!.paths)
        assertEquals(revision + 3, PlaybackStateStore.revision)
        queue.writeQueue(listOf("a", "b"))
        queue.follow(swap, revision)
        assertEquals(listOf("a", "b"), queue.read()!!.paths)
    }

    @Test fun savedQueueDropsTheOverwrittenTrackAndKeepsThePlayingOne() {
        val a = file("new.mp3")
        val b = file("old.mp3")
        val queue = PlaybackStateStore(application)
        queue.writeQueue(listOf(b.uri, a.uri))
        queue.writePosition(1, 21_000)
        assertTrue(a.renameTo(b))
        TextMemory.moved(a.nio, b.nio)
        FilePlaceStore.drain()
        assertEquals(PlaybackStateStore.State(listOf(b.uri), 0, 21_000), queue.read())
        assertTrue(b.delete())
        TextMemory.deleted(b.nio)
        FilePlaceStore.drain()
        assertNull(queue.read())
    }

    @Test fun aQueueWaitingForAControllerCannotInheritAnOverwrittenOrDeletedTrack() {
        val a = file("new.mp3")
        val b = file("old.mp3")
        val token = AudioQueueRequests.register(AudioQueueRequests.Request(listOf(b.nio, a.nio), 1))
        try {
            assertTrue(a.renameTo(b))
            TextMemory.moved(a.nio, b.nio)
            assertEquals(listOf(b.nio), AudioQueueRequests.from(token)!!.paths)
            assertEquals(0, AudioQueueRequests.from(token)!!.startIndex)
            assertTrue(b.delete())
            TextMemory.deleted(b.nio)
            assertTrue(AudioQueueRequests.from(token)!!.paths.isEmpty())
            val c = file("pending.mp3")
            AudioQueueRequests.update(token) { AudioQueueRequests.Request(listOf(c.nio), 0) }
            assertTrue(c.delete())
            DeletedFiles().use { it.deleted(c.nio, false) }
            ShadowLooper.idleMainLooper()
            assertTrue(AudioQueueRequests.from(token)!!.paths.isEmpty())
        } finally {
            AudioQueueRequests.release(token)
        }
    }

    @Test fun aSaveDuringTheHandoffUsesTheNewNameWithoutBlockingThePlayer() {
        val a = file("a.m4b")
        val b = file("b.m4b")
        val main = Thread.currentThread()
        val renamed = java.util.concurrent.FutureTask {
            assertTrue(a.renameTo(b))
            TextMemory.moved(a.nio, b.nio)
        }
        Thread(renamed).start()
        renamed.get(10, java.util.concurrent.TimeUnit.SECONDS)
        var writer: Thread? = null
        MediaMemory.save(a.uri) { name ->
            writer = Thread.currentThread()
            books.save(name, 70_000, 90_000, 3)
        }
        FilePlaceStore.drain()
        ShadowLooper.idleMainLooper()
        assertNotSame(main, writer)
        assertEquals(b.uri, books.read().single().pathUri)
    }

    @Test fun undoFollowsARenameAndCanStillForgetTheVaultedTrack() {
        val a = file("old.mp3")
        val b = file("new.mp3")
        val moved = File(temp.root, "moved.mp3")
        val store = PlaylistStore.music()
        store.write(PlaylistStore.FAVORITES_FILE, listOf(a.path, b.path))
        val undo = store.deleteWithUndo(PlaylistStore.FAVORITES_FILE)
        assertTrue(a.renameTo(moved))
        TextMemory.moved(a.nio, moved.nio)
        FilePlaceStore.drain()
        PlaylistStore.forgetUndo(b.path)
        undo.restore()
        assertEquals(listOf(moved.path), store.read(PlaylistStore.FAVORITES_FILE))
    }

    @Test fun aSecondVersionOfTheSameSizeDoesNotInheritAnOlderPosition() {
        val film = file("old/first.mp4")
        video.write(VideoResumeStore.key(film.uri, film.length(), film.lastModified() - 10_000), 41_000, 120_000)
        val moved = File(film.parent, "second.mp4")
        assertTrue(film.renameTo(moved))
        TextMemory.moved(film.nio, moved.nio)
        FilePlaceStore.drain()
        assertNull(video.read(moved.key))
        val folder = File(temp.root, "new")
        assertTrue(moved.parentFile!!.renameTo(folder))
        TextMemory.moved(moved.parentFile!!.nio, folder.nio)
        FilePlaceStore.drain()
        assertNull(video.read(File(folder, moved.name).key))
    }

    @Test fun restoreToANewNameDoesNotTouchAReplacementAndDeleteForgetsTheFolder() {
        val book = file("old.m4b")
        val trash = File(temp.root, "${Trash.DIRECTORY_NAME}/files/id").apply { parentFile!!.mkdirs() }
        val restored = File(temp.newFolder("restored"), "copy.m4b")
        books.save(book.uri, 44_000, 90_000, 2)
        assertTrue(book.renameTo(trash))
        TextMemory.moved(book.nio, trash.nio)
        FilePlaceStore.drain()
        book.writeText("replacement")
        books.save(book.uri, 66_000, 90_000, 3)
        assertTrue(trash.renameTo(restored))
        TextMemory.moved(trash.nio, restored.nio)
        FilePlaceStore.drain()
        assertEquals(listOf(book.uri to 66_000L, restored.uri to 44_000L), books.read().map { it.pathUri to it.positionMs })
        assertTrue(restored.parentFile!!.deleteRecursively())
        TextMemory.deleted(restored.parentFile!!.nio)
        FilePlaceStore.drain()
        assertEquals(book.uri, books.read().single().pathUri)
    }
}
