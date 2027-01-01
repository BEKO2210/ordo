/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Environment
import android.os.Looper
import android.widget.EditText
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import me.zhanghai.android.files.coil.VideoThumbnailFetcher
import me.zhanghai.android.files.R
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathUri
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.PrintStream
import java.util.concurrent.CountDownLatch
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.player.LongFormPositionStore
import me.zhanghai.android.files.player.LoudnessAnalysis
import me.zhanghai.android.files.player.PlayHistoryStore
import me.zhanghai.android.files.player.PlaybackStateStore
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.TextViewStore
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.VaultTraceBatch
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.vault.clearVault
import me.zhanghai.android.files.viewer.pdf.PdfPageStore
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerScreenTest
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToast

/** What still names a file once it is in the vault: its edit, playlists, remembered places, and logcat. */
class VaultTracesJobTest : FileJobTestBase() {
    // Count at the backing stores, including reads a store makes inside another method.
    class CountingApplication : Application() {
        val reads = java.util.concurrent.ConcurrentHashMap<String, Int>()
        var failFlushOf: String? = null

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            val prefs = super.getSharedPreferences(name, mode)
            return object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    val edit = prefs.edit()
                    if (name != failFlushOf) return edit
                    return object : SharedPreferences.Editor by edit {
                        override fun commit() = false
                    }
                }

                override fun getString(key: String?, defValue: String?): String? {
                    val id = "$name/$key"
                    reads[id] = reads.getOrDefault(id, 0) + 1
                    return prefs.getString(key, defValue)
                }

                override fun getAll(): MutableMap<String, *> {
                    val id = "$name/all"
                    reads[id] = reads.getOrDefault(id, 0) + 1
                    return prefs.all
                }
            }
        }
    }

    private class CountingDirectory(dir: File) : File(dir.path) {
        var scans = 0

        override fun listFiles(filter: java.io.FileFilter?): Array<File>? {
            ++scans
            return super.listFiles(filter)
        }
    }

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private val playlists by lazy {
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Playlists")
            .apply { mkdirs() }
    }

    @Before
    fun countTestFilesAsLocal() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        clearVault()
        VaultSession.unlock {}
    }

    @After
    fun cleanUp() {
        VaultSession.lock()
        playlists.setWritable(true)
        playlists.deleteRecursively()
        unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        unmockkStatic(Paths::class)
        clearVault()
    }

    private fun preferences(name: String): SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun skipErrors() = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

    private fun moveToVault(vararg files: File, prompts: ScriptedPrompts = ScriptedPrompts()) =
        MoveToVaultJob(files.map { it.path() }).runJobOk(prompts)

    private fun restoreAll(prompts: ScriptedPrompts = ScriptedPrompts()) =
        RestoreVaultJob(Vault.store.entries()).runJobOk(prompts)

    /** A picture with its edit, and the edit of a newer Ordo that this one could not read. */
    private fun editedPicture(name: String = "holiday.jpg"): File {
        file("$name.ordo-edit.json", "{\"version\":1,\"operations\":[\"Grüße\"]}")
        file("$name.ordo-edit.json.bak", "{\"version\":99}")
        return file(name, "picture")
    }

    @Test
    fun vaultTransfersLeaveTheEditorFreeAndKeepAnEditSavedDuringEncryption() {
        val store = EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath())
        for (name in listOf("short.jpg", "a".repeat(242) + ".jpg")) {
            val picture = file(name, "picture")
            val latest = EditRecipe(listOf(ExposureOperation(1f)))
            var read = false
            var written = false
            fs.beforeRead = { path ->
                if (path == picture.path()) {
                    assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                    assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                    store.save(picture.toPath(), latest)
                    read = true
                }
            }
            moveToVault(picture)
            assertTrue(read)
            assertFalse(picture.exists())
            fs.beforeCreate = {
                assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                written = true
            }
            restoreAll()
            assertTrue(written)
            assertEquals("picture", picture.readText())
            assertEquals(latest, store.load(picture.toPath())!!.recipe)
            assertTrue(Vault.store.entries().isEmpty())
        }
    }

    @Test
    @org.robolectric.annotation.Config(sdk = [33])
    fun aPinnedFileLosesItsPrivateLabelAndTargetWhenVaulted() {
        val file = file("secret.txt")
        val manager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
        org.robolectric.Shadows.shadowOf(manager).setIsRequestPinShortcutSupported(true)
        val id = me.zhanghai.android.files.vault.fileShortcutId(file.path())
        assertFalse(id.contains(file.name))
        val shortcut = android.content.pm.ShortcutInfo.Builder(context, id)
            .setShortLabel(file.name)
            .setIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.fromFile(file)))
            .build()
        assertTrue(manager.requestPinShortcut(shortcut, null))
        moveToVault(file)
        val pinned = manager.pinnedShortcuts.single { it.id == id }
        assertEquals(context.getString(me.zhanghai.android.files.R.string.app_name), pinned.shortLabel)
        assertEquals(android.content.Intent.ACTION_MAIN, pinned.intent!!.action)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            manager.requestPinShortcut(shortcut, null)
        }
        // A conflict must not send the shortcut to the replacement.
        file.writeText("replacement")
        restoreAll()
        val restored = File(folder.root, "secret (1).txt")
        assertTrue(restored.exists())
        val active = manager.pinnedShortcuts.single { it.id == id }
        assertTrue(active.isEnabled)
        assertTrue(manager.requestPinShortcut(active, null))
        assertEquals(restored.name, active.shortLabel)
        assertEquals(restored.path().toUri().toString(), active.intent!!.extraPathUri)
        assertEquals(me.zhanghai.android.files.filelist.OpenFileLaunchActivity::class.java.name,
            active.intent!!.component!!.className)
        assertEquals("replacement", file.readText())
        moveToVault(restored)
        assertEquals(android.content.Intent.ACTION_MAIN, manager.pinnedShortcuts.single { it.id == id }.intent!!.action)
        restoreAll()
        val again = manager.pinnedShortcuts.single { it.id == id }
        assertEquals(restored.path().toUri().toString(), again.intent!!.extraPathUri)
        assertTrue(manager.requestPinShortcut(again, null))
        DeleteFileJob(listOf(restored.path()), permanently = true).runJobOk()
        assertEquals(android.content.Intent.ACTION_MAIN, manager.pinnedShortcuts.single { it.id == id }.intent!!.action)
    }

    @Test
    fun restoringAnEditWritesItsPartWithoutTheGlobalLocks() {
        val picture = editedPicture()
        moveToVault(picture)
        var wrote = false
        DiskSteps.watch({ call ->
            if (call.method.endsWith(".write") && picture.exists() &&
                folder.root.list().orEmpty().any { it.startsWith(".ordo-part-") }) {
                assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                wrote = true
            }
        }) { restoreAll() }
        assertTrue(wrote)
        assertTrue(File(picture.path + EditRecipeStore.SUFFIX).isFile)
    }

    @Test
    fun theEditOfAPictureGoesIntoTheVaultAndComesBackWithIt() {
        val picture = editedPicture()
        val other = file("other.jpg.ordo-edit.json", "{}")
        val before = tree(folder.root)

        moveToVault(picture)

        assertEquals(mapOf(other.name to "{}"), tree(folder.root))
        assertEquals("holiday.jpg", Vault.store.entries().single().name)

        restoreAll()

        assertEquals(before, tree(folder.root))
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** "Select all" takes the side files too: they are in the vault with the picture by then, no reason to complain. */
    @Test
    fun sideFilesChosenWithTheirPictureAreNoError() {
        val picture = editedPicture()
        val before = tree(folder.root)

        moveToVault(*folder.root.listFiles()!!.sortedArray())

        assertEquals(emptyMap<String, String>(), tree(folder.root))
        assertEquals(picture.path, Vault.store.entries().single().originalPath)

        restoreAll()

        assertEquals(before, tree(folder.root))
    }

    @Test
    fun aRestoredEditNeverReplacesTheOneOfAnotherPicture() {
        moveToVault(editedPicture())
        file("holiday.jpg.ordo-edit.json", "another edit")

        restoreAll()

        assertEquals(
            mapOf(
                "holiday.jpg.ordo-edit.json" to "another edit", "holiday (1).jpg" to "picture",
                "holiday (1).jpg.ordo-edit.json" to "{\"version\":1,\"operations\":[\"Grüße\"]}",
                "holiday (1).jpg.ordo-edit.json.bak" to "{\"version\":99}"
            ),
            tree(folder.root)
        )
    }

    @Test
    fun aPictureWhosePrivateEditIsTakenIsRestoredUnderAnotherName() {
        val name = "a".repeat(240) + ".jpg"
        val picture = file(name, "picture")
        val privateDirectory = File(context.noBackupFilesDir, "image-edit-recipes")
        val store = EditRecipeStore(privateDirectory.toPath())
        val originalSidecar = store.sidecarFor(picture.toPath()).toFile()
        val keptEdit = "{\"version\":1,\"operations\":[\"Grüße\"]}"
        originalSidecar.parentFile!!.mkdirs()
        originalSidecar.writeText(keptEdit)
        var restoredSidecar: File? = null
        try {
            moveToVault(picture)
            originalSidecar.writeText("another edit")

            restoreAll()

            val restored = File(folder.root, "a".repeat(240) + " (1).jpg")
            assertEquals("picture", restored.readText())
            assertEquals("another edit", originalSidecar.readText())
            restoredSidecar = store.sidecarFor(restored.toPath()).toFile()
            assertEquals(keptEdit, restoredSidecar.readText())
            assertEquals(0, Vault.store.entries().size)
        } finally {
            originalSidecar.delete()
            restoredSidecar?.delete()
            File(folder.root, name).delete()
        }
    }

    @Test
    fun aFailedMoveToAnotherNameDoesNotLeaveACopyBehindOnRetry() {
        val name = "a".repeat(240) + ".jpg"
        val picture = file(name, "picture")
        val privateDirectory = File(context.noBackupFilesDir, "image-edit-recipes")
        val store = EditRecipeStore(privateDirectory.toPath())
        val originalSidecar = store.sidecarFor(picture.toPath()).toFile()
        val keptEdit = "{\"version\":1,\"operations\":[\"Grüße\"]}"
        originalSidecar.parentFile!!.mkdirs()
        originalSidecar.writeText(keptEdit)
        var restoredSidecar: File? = null
        var failed = false
        var retried = false
        try {
            moveToVault(picture)
            originalSidecar.writeText("another edit")
            fs.beforeMove = { _, target ->
                if (target.fileName.toString() != name) {
                    assertFalse(File(folder.root, name).exists())
                    failed = true
                    fs.beforeMove = { _, _ -> }
                    throw IOException("Full disk")
                }
            }
            val prompts = ScriptedPrompts().apply {
                onError = { _, _ ->
                    check(!retried) { "The restore failed again" }
                    retried = true
                    ErrorResult(FileJobErrorAction.POSITIVE, false)
                }
            }

            restoreAll(prompts)

            assertTrue(failed)
            assertFalse(File(folder.root, name).exists())
            val restored = File(folder.root, "a".repeat(240) + " (1).jpg")
            assertEquals("picture", restored.readText())
            assertEquals("another edit", originalSidecar.readText())
            restoredSidecar = store.sidecarFor(restored.toPath()).toFile()
            assertEquals(keptEdit, restoredSidecar.readText())
            assertEquals(emptyList<Any>(), Vault.store.entries())
        } finally {
            fs.beforeMove = { _, _ -> }
            originalSidecar.delete()
            restoredSidecar?.delete()
        }
    }

    @Test
    fun aPrivateEditCollisionNeverLeavesAnUnjournaledCopyWhenPublishingAndCleanupFail() {
        val name = "a".repeat(240) + ".jpg"
        val picture = file(name, "picture")
        val store = EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath())
        val originalSidecar = store.sidecarFor(picture.toPath()).toFile()
        originalSidecar.parentFile!!.mkdirs()
        originalSidecar.writeText("{\"version\":1,\"operations\":[\"Grüße\"]}")
        val journalFile = File(folder.root, "part-files")
        val journal = PartFileJournal(journalFile)
        var left: File? = null
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns journal
        try {
            moveToVault(picture)
            val entry = Vault.store.entries().single()
            originalSidecar.writeText("another edit")
            fs.beforeMove = { _, target ->
                if (target.fileName.toString() != name) throw IOException("Full disk")
            }
            fs.beforeDelete = {
                left = File(it.toString())
                throw IOException("Read-only")
            }
            val prompts = skipErrors()

            restoreAll(prompts)

            assertEquals(1, prompts.errors.size)
            assertFalse(picture.exists())
            assertFalse(File(folder.root, "a".repeat(240) + " (1).jpg").exists())
            val part = checkNotNull(left)
            assertTrue(ForeignCopyMove.isPartFileName(part.name))
            assertEquals("picture", part.readText())
            assertEquals(listOf("vault-part:${part.path}"), journalFile.readLines())
            fs.beforeDelete = {}
            journal.cleanUp(
                part.lastModified() + 2001,
                { File(it).name },
                { File(it).exists() },
                { File(it).lastModified() },
                { java.nio.file.Files.delete(File(it).toPath()) }
            )
            assertFalse(part.exists())
            assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
            assertEquals("picture", Vault.store.open(entry).bufferedReader().use { it.readText() })
            assertEquals("another edit", originalSidecar.readText())
        } finally {
            fs.beforeMove = { _, _ -> }
            fs.beforeDelete = {}
            left?.delete()
            originalSidecar.delete()
            unmockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        }
    }

    /** The edit is the user's work: while it cannot be written, the vault keeps the only copy. */
    @Test
    fun aPictureWhoseEditCannotBeWrittenBackStaysInTheVault() {
        moveToVault(editedPicture())
        val prompts = ScriptedPrompts()
        // The picture is out; what is written after it fails until the second try.
        prompts.onError = { _, _ ->
            assertEquals(1, Vault.store.entries().size)
            File(folder.root, "holiday.jpg.ordo-edit.json").delete()
            ErrorResult(FileJobErrorAction.POSITIVE, false)
        }
        fs.afterMove = { if (it.fileName.toString() == "holiday.jpg") dir("holiday.jpg.ordo-edit.json") }

        restoreAll(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("picture", File(folder.root, "holiday.jpg").readText())
        assertTrue(File(folder.root, "holiday.jpg.ordo-edit.json").readText().contains("Grüße"))
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** Favourites and lists of other apps: the lines of the song go, every other byte stays, and it all comes back. */
    @Test
    fun playlistsForgetASongInTheVaultAndGetItBackWhereItWas() {
        val song = file("Grüße.mp3", "song")
        val favourites = File(playlists, "Favorites.m3u8").apply {
            writeText("#EXTM3U\n${song.path}\n/music/b.mp3\n${song.path}")
        }
        val foreign = File(playlists, "Road.m3u").apply {
            writeBytes(
                ("#EXTM3U\r\n# My list\r\n#EXTINF:12,Grüße\r\n${song.path}\r\n#EXTINF:5,Über b\r\n/music/b.mp3\r\n")
                    .toByteArray(charset("windows-1252"))
            )
        }
        val untouched = File(playlists, "Other.m3u8").apply { writeText("#EXTM3U\n/music/b.mp3\n") }
        untouched.setLastModified(1_000_000)
        val before = listOf(favourites, foreign, untouched).map { it.readBytes() }

        moveToVault(song)

        assertEquals("#EXTM3U\n/music/b.mp3\n", favourites.readText())
        assertEquals(
            "#EXTM3U\r\n# My list\r\n#EXTINF:5,Über b\r\n/music/b.mp3\r\n",
            foreign.readText(charset("windows-1252"))
        )
        assertEquals(1_000_000, untouched.lastModified())

        restoreAll()

        listOf(favourites, foreign, untouched).forEachIndexed { index, file ->
            assertArrayEquals(file.name, before[index], file.readBytes())
        }
    }

    private fun remember(file: File) {
        val uri = file.path().toUri().toString()
        val time = file.lastModified()
        preferences("video_resume").edit().putString("$uri|${file.length()}|$time", "60000:1").commit()
        preferences("video_watched").edit().putLong("${file.path}|${file.length()}", 5L).commit()
        preferences("video_subtitles").edit().putString("film|$uri", "choice").commit()
        preferences("video_picture_adjust").edit().putString("film|$uri", "bright").commit()
        preferences("pdf_pages").edit().putString(uri, "56:1").commit()
        preferences("text_places").edit().putString(uri, "7:1").commit()
        preferences("text_views").edit().putString(uri, "1:1").commit()
        preferences("audio_loudness").edit().putString("${file.path}|${file.length()}|$time", "-3.0;1.0").commit()
        PlayHistoryStore(context).record(uri, 1L)
        LongFormPositionStore(context).save(uri, 600_000L, 3_600_000L, 1L)
    }

    private fun remembered(): Map<String, Map<String, *>> = listOf(
        "video_resume", "video_watched", "video_subtitles", "video_picture_adjust", "audio_loudness",
        "music_play_history", "audio_long_form_positions", "pdf_pages", "text_places", "text_views"
    ).associateWith { preferences(it).all.toMap() }

    @Test
    fun copyLeavesMediaAloneAndMovingTheOriginalThenVaultingItLeavesNoTrace() {
        val song = file("old/book.m4b").also(::remember)
        val list = File(playlists, "books.m3u8").apply { writeText(song.path + "\n") }
        val before = remembered()
        CopyFileJob(listOf(song.path()), dir("copies").path()).runJobOk()
        assertEquals(before, remembered())
        assertEquals(song.path, list.readLines().single())
        val target = dir("new")
        fs.beforeMove = { from, _ -> if (from == song.parentFile!!.path()) throw IOException("walk the folder") }
        MoveFileJob(listOf(song.parentFile!!.path()), target.path()).runJobOk()
        val moved = File(target, "old/book.m4b")
        assertTrue(moved.isFile)
        me.zhanghai.android.files.viewer.FilePlaceStore.drain()
        assertEquals(moved.path, list.readLines().single())
        assertEquals(moved.path().toUri().toString(), LongFormPositionStore(context).read().single().pathUri)
        moveToVault(moved)
        assertTrue(remembered().values.none { "book.m4b" in it.toString() })
        assertEquals("", list.readText())
    }

    @Test
    @Config(application = CountingApplication::class)
    fun deletingAThousandFilesReadsEachStoreOnceAndLeavesVideoThumbnailsAlone() {
        val files = List(1000) { file("many/$it.txt") }
        val list = File(playlists, "many.m3u8")
        list.writeText(files.joinToString("\n") { it.path } + "\n/kept.mp3\n")
        remember(files.first())
        remember(files.last())
        val queue = PlaybackStateStore(context)
        queue.writeQueue(listOf(files.first().path().toUri().toString(), "file:///kept.mp3"))
        val music = CountingDirectory(playlists)
        val movies = CountingDirectory(PlaylistStore.video().dir)
        val cache = thumbnailCache()
        val frame = byteArrayOf(3, 4)
        cache.write("kept", true, frame)
        assertArrayEquals(frame, cache.read("kept", true))
        val reads = (context as CountingApplication).reads
        mockkObject(PlaylistStore.Companion, VideoThumbnailFetcher.Companion)
        try {
            every { PlaylistStore.music() } returns PlaylistStore(music)
            every { PlaylistStore.video() } returns PlaylistStore(movies)
            reads.clear()
            DeleteFileJob(listOf(files.first().parentFile!!.path()), permanently = true).runJobOk()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(files.none { it.exists() })
            assertEquals("/kept.mp3\n", list.readText())
            assertEquals(1, music.scans)
            assertEquals(1, movies.scans)
            for (key in listOf(
                "music_play_history/history", "audio_long_form_positions/positions", "audio_playback_state/queue",
                "video_resume/all", "video_watched/all", "video_subtitles/all", "video_picture_adjust/all",
                "pdf_pages/all", "audio_loudness/all"
            )) assertEquals(key, 1, reads[key])
            assertTrue(remembered().values.none { "/many/" in it.toString() })
            assertTrue(PlayHistoryStore(context).read().isEmpty())
            assertTrue(LongFormPositionStore(context).read().isEmpty())
            assertEquals(listOf("file:///kept.mp3"), queue.read()!!.paths)
            assertArrayEquals(frame, cache.read("kept", true))
            verify(exactly = 0) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(PlaylistStore.Companion, VideoThumbnailFetcher.Companion)
            cache.clear()
            queue.clearQueue()
        }
    }

    @Test
    fun onlyADeletedTransportStreamClearsVideoThumbnailsForTsFiles() {
        val script = file("script.ts", "const value = 42")
        val film = file("recording.ts").apply {
            writeBytes(ByteArray(564) { if (it % 188 == 0) 0x47 else 0 })
        }
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            DeleteFileJob(listOf(script.path(), dir("folder.mp4").path()), permanently = true).runJobOk()
            verify(exactly = 0) { VideoThumbnailFetcher.clearCache() }
            DeleteFileJob(listOf(film.path()), permanently = true).runJobOk()
            assertFalse(film.exists())
            verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
        }
    }

    @Test
    fun cancelledDeletionCleansOnlyCompletedFilesAndClearsVideoThumbnailsOnce() {
        val files = List(3) { file("$it.mp4").also(::remember) }
        val list = File(playlists, "videos.m3u8")
        list.writeText(files.joinToString("\n") { it.path })
        fs.beforeDelete = { if (it == files.last().path()) throw IOException("stop") }
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }
            DeleteFileJob(files.map { it.path() }, permanently = true).runJobOk(prompts)
            assertEquals(1, prompts.errors.size)
            assertEquals(listOf(false, false, true), files.map { it.exists() })
            assertEquals(files.last().path, list.readText())
            val left = remembered()
            assertTrue(left.values.all { "2.mp4" in it.toString() })
            assertTrue(left.values.none { "0.mp4" in it.toString() || "1.mp4" in it.toString() })
            verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
        }
    }

    @Test
    fun deletingFromAViewerAlsoForgetsTheFile() {
        val clip = file("clip.mp4").also(::remember)
        kotlinx.coroutines.runBlocking {
            me.zhanghai.android.files.viewer.deleteViewerFile(clip.path(), permanently = true)
        }
        assertFalse(clip.exists())
        assertTrue(remembered().values.none { "clip.mp4" in it.toString() })

        val picture = file("picture.jpg").also(::remember)
        val model = me.zhanghai.android.files.viewer.image.ImageViewerPathsViewModel()
        model.ensure(listOf(picture.path()))
        model.delete(picture.path(), permanently = true)
        me.zhanghai.android.files.testing.idleMainUntil { model.paths.value?.isEmpty() == true }
        assertFalse(picture.exists())
        assertTrue(remembered().values.none { "picture.jpg" in it.toString() })
    }

    @Test
    fun permanentDeleteForgetsOnlyRemovedFilesAndTheirPlaylistEntries() {
        val film = file("docs/private.mp4")
        val kept = file("private.mp4-2")
        remember(film)
        remember(kept)
        val list = File(playlists, "mix.m3u8").apply { writeText(film.path + "\n" + kept.path + "\n") }
        val copy = File(context.cacheDir, "shared-edits/old/private-bearbeitet.jpg")
        copy.parentFile!!.mkdirs()
        copy.writeText("pixels")
        DeleteFileJob(listOf(film.parentFile!!.path()), permanently = true).runJobOk()
        assertFalse(film.exists())
        assertFalse(copy.exists())
        assertEquals(kept.path + "\n", list.readText())
        val left = remembered()
        assertEquals(10, left.values.count { "private.mp4-2" in "$it" })
        assertTrue(left.values.none { "/docs/private.mp4" in "$it" })
    }

    @Test
    @Config(application = CountingApplication::class)
    fun aVaultBatchCleansOnceAndKeepsEachFilesOwnDetails() {
        val first = file("first.mp4").also(::remember)
        val second = file("second.mp4").also(::remember)
        val list = File(playlists, "both.m3u8")
        list.writeText("${first.path}\n${second.path}\n")
        val cache = thumbnailCache()
        val frame = byteArrayOf(7, 8)
        cache.write(first.path, true, frame)
        assertArrayEquals(frame, cache.read(first.path, true))
        assertEquals(2, PlayHistoryStore(context).read().size)
        val reads = (context as CountingApplication).reads
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            reads.clear()
            moveToVault(first, second)
            assertEquals(1, reads["music_play_history/history"])
            assertTrue(PlayHistoryStore(context).read().isEmpty())
            assertTrue(LongFormPositionStore(context).read().isEmpty())
            assertEquals(null, cache.read(first.path, true))
            verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
            assertEquals("", list.readText())
            val entries = Vault.store.entries()
            assertEquals(2, entries.size)
            for (entry in entries) {
                val data = Vault.store.kept(entry)
                assertTrue(data.getValue("playlist/both.m3u8").contains(entry.name))
                assertEquals(1, data.keys.count { it.startsWith("preference/video_watched/") })
                assertTrue(data.keys.any { it.startsWith("preference/video_watched/${entry.originalPath}|") })
            }
            restoreAll()
            assertEquals(setOf(first.path, second.path), list.readLines().toSet())
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
        }
    }

    private val traceDirectory get() = File(context.noBackupFilesDir, "vault-traces")

    @Test
    fun aPrivateRecipeHiddenByAnAdjacentOneAlsoLeavesWithThePicture() {
        val picture = editedPicture()
        val store = EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath())
        val privateEdit = store.privateSidecarFor(picture.toPath()).toFile()
        privateEdit.parentFile!!.mkdirs()
        privateEdit.writeText("previous private edit")
        File(privateEdit.path + ".bak").writeText("previous private backup")
        val before = store.filesFor(picture.toPath(), includeShadowed = true)
        val contents = before.mapValues { it.value.toFile().readText() }
        assertEquals(4, before.size)

        moveToVault(picture)
        assertFalse(picture.exists())
        assertTrue(before.values.none { it.toFile().exists() })
        assertEquals(1, Vault.store.entries().size)

        restoreAll()
        val after = store.filesFor(picture.toPath(), includeShadowed = true)
        assertEquals(contents, after.mapValues { it.value.toFile().readText() })
        assertTrue(Vault.store.entries().isEmpty())
    }

    @Test
    fun aChangedEditStopsTheMoveBeforeTheJournalIsWritten() {
        val picture = editedPicture()
        val edit = File(picture.path + EditRecipeStore.SUFFIX)
        val saved = edit.readText()
        var changed = false
        fs.beforeReadAttributes = { path ->
            if (path == picture.path() && !changed && LinuxCopyMove.nameLock.isHeldByCurrentThread) {
                val entry = Vault.store.entries().single()
                assertEquals(saved, Vault.store.kept(entry)["edit"])
                assertTrue(traceDirectory.list().isNullOrEmpty())
                edit.writeText("a later edit")
                changed = true
            }
        }
        val prompts = skipErrors()
        moveToVault(edit, picture, prompts = prompts)

        assertTrue(changed)
        assertEquals(1, prompts.errors.size)
        assertEquals("picture", picture.readText())
        assertEquals("a later edit", edit.readText())
        assertTrue(File(edit.path + ".bak").isFile)
        assertTrue(traceDirectory.list().isNullOrEmpty())
        assertEquals(saved, Vault.store.kept(Vault.store.entries().single())["edit"])
    }

    @Test
    fun oneJournalRecordPrecedesUnlinkOfThePictureAndBothRecipes() {
        val picture = editedPicture()
        val edit = File(picture.path + EditRecipeStore.SUFFIX)
        val backup = File(edit.path + ".bak")
        val removed = mutableListOf<Path>()
        fs.beforeDelete = { path ->
            assertTrue(LinuxCopyMove.nameLock.isHeldByCurrentThread)
            assertTrue(Thread.holdsLock(EditRecipeStore.operationLock))
            assertEquals(1, traceDirectory.listFiles()!!.size)
            if (path == picture.path()) {
                val kept = Vault.store.kept(Vault.store.entries().single())
                assertEquals(edit.readText(), kept["edit"])
                assertEquals(backup.readText(), kept["edit.bak"])
            }
            removed.add(path)
        }

        moveToVault(backup, edit, picture, picture)

        assertEquals(listOf(picture.path(), edit.path(), backup.path()), removed)
        assertTrue(traceDirectory.list().isNullOrEmpty())
        assertTrue(tree(folder.root).isEmpty())
    }

    @Test
    fun onlyASuccessfulVaultMoveDropsTheRenamedFolderTrackFromTheSavedQueue() {
        val song = file("Album/Secret.mp3")
        val other = file("Album 2/Secret.mp3")
        val store = PlaybackStateStore(context)
        store.writeQueue(listOf(song.path().toUri().toString(), other.path().toUri().toString()))
        RenameFileJob(song.parentFile!!.path(), "New").runJobOk()
        val renamed = File(folder.root, "New/Secret.mp3")
        assertTrue(renamed.exists())
        fs.beforeDelete = { if (it == renamed.path()) throw IOException("Read-only") }
        moveToVault(renamed, prompts = skipErrors())
        assertTrue(renamed.exists())
        assertEquals(2, store.read()!!.paths.size)
        fs.beforeDelete = {}
        ShadowToast.reset()
        moveToVault(renamed)
        assertFalse(renamed.exists())
        assertEquals(listOf(other.path().toUri().toString()), store.read()!!.paths)
    }

    @Test
    fun vaultMoveClosesBothPdfWindowsAfterRename() {
        me.zhanghai.android.files.viewer.pdf.useFakePdfService()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val pdf = file("private.pdf", "secret")
        PdfViewerScreenTest.document = pdf
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, "test.documents")
        val screens = List(2) {
            val intent = Intent(context, PdfViewerActivity::class.java).apply {
                data = android.net.Uri.parse("content://test.documents/${pdf.name}")
                extraPath = pdf.path()
                FileListOrigin.stamp(this)
            }
            Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        }
        try {
            idleMainUntil { screens.all { it.get().findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.viewPager).adapter != null } }
            screens.forEach { it.pause().stop() }
            val renamed = File(pdf.parent, "renamed.pdf")
            ShadowToast.reset()
            RenameFileJob(pdf.path(), renamed.name).runJobOk()
            assertTrue(renamed.exists())
            moveToVault(renamed)
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(renamed.exists())
            assertEquals(2, screens.count { it.get().isFinishing })
        } finally {
            me.zhanghai.android.files.viewer.pdf.resetFakePdfService()
            screens.forEach { it.destroy() }
        }
    }

    @Test
    fun cardRenameKeepsBothTextMemoriesUnderTheDirectName() {
        val old = file("notes.md", "old").path()
        val document = file("document.md", "tree").path()
        val direct = file("new.md", "new").path()
        val lines = TextPlaceStore(context)
        val views = TextViewStore(context)
        mockkObject(VolumeAccess)
        mockkStatic(::pathUriExists)
        try {
            every { pathUriExists(any()) } returns true
            every { document.isLinuxPath } returns false
            every { VolumeAccess.directPath(document) } returns direct
            lines.save(old.toUri().toString(), 12)
            views.save(old.toUri().toString(), 2)
            TextMemory.moved(old, document)
            assertEquals(12, lines.read(direct.toUri().toString()))
            assertEquals(2, views.read(direct.toUri().toString()))
        } finally {
            unmockkStatic(::pathUriExists)
            unmockkObject(VolumeAccess)
        }
    }

    @Test
    fun vaultMoveTakesTheRecordedBackupAndLeavesNothingToPutBack() = moveWithBackup(false)

    @Test
    fun vaultMoveAlsoTakesTheBackupAfterStartupFoundBothFiles() = moveWithBackup(true)

    private fun moveWithBackup(afterStartup: Boolean) {
        val current = file("notes.txt", "new")
        val old = file(".notes.txt.ordo-bak-0123456789abcdef", "older")
        val journal = checkNotNull(replaceJournal)
        val record = PartFileJournal.replaceRecord(current.path, old.path)
        journal.recordRequired(record)
        journal.release(record)
        if (afterStartup) {
            // Startup found both files. It must keep the association without resurrecting anything.
            journal.putBack({ File(it).exists() }) { _, _ -> error("both versions exist") }
            journal.putBack({ it == old.path }) { _, _ -> error("detached backup") }
        }
        moveToVault(current)
        assertFalse(current.exists())
        assertFalse(old.exists())
        assertEquals(2, Vault.store.entries().size)
        journal.putBack({ it == old.path }) { _, _ -> error("stale replacement") }
        restoreAll()
        assertEquals("new", current.readText())
        assertEquals("older", File(current.parent, "notes (Original).txt").readText())
    }

    @Test
    fun vaultMoveWithMissingBackupRetiresTheRecordBeforeUnlink() {
        val current = file("notes.txt", "new")
        val backup = File(current.parent, ".ordo-bak-0123456789abcdef")
        val journal = checkNotNull(replaceJournal)
        val record = PartFileJournal.replaceRecord(current.path, backup.path)
        journal.recordRequired(record)
        journal.release(record)
        moveToVault(current)
        assertFalse(current.exists())
        assertEquals(1, Vault.store.entries().size)
        journal.putBack({ it == backup.path }) { _, _ -> error("stale replacement") }
    }

    @Test
    fun vaultMoveCannotRaceALiveReplacement() {
        val current = file("notes.txt", "new")
        val old = file(".ordo-bak-0123456789abcdef", "older")
        val journal = checkNotNull(replaceJournal)
        val record = PartFileJournal.replaceRecord(current.path, old.path)
        journal.recordRequired(record)
        try {
            val prompts = skipErrors()
            moveToVault(current, prompts = prompts)
            assertEquals(1, prompts.errors.size)
            assertEquals("new", current.readText())
            assertEquals("older", old.readText())
            assertTrue(Vault.store.entries().isEmpty())
        } finally {
            journal.forget(record)
        }
    }

    @Test
    fun vaultMoveRefusesAmbiguousOldReplacementWithoutTouchingEitherFile() {
        val current = file("notes.txt", "new")
        val old = file(".notes.txt.ordo-bak", "older")
        val journal = checkNotNull(replaceJournal)
        val record = PartFileJournal.replaceRecord(current.path, old.path)
        journal.recordRequired(record)
        journal.release(record)
        val prompts = ScriptedPrompts().apply {
            onError = { _, message ->
                assertTrue(message, context.getString(R.string.file_job_reason_pending_replacement) in message)
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }
        try {
            moveToVault(current, prompts = prompts)
            assertEquals(1, prompts.errors.size)
            assertEquals("new", current.readText())
            assertEquals("older", old.readText())
            assertTrue(Vault.store.entries().isEmpty())
        } finally {
            // The refused move deliberately leaves this job pending. Do not leak it into the next test's startup.
            journal.recordRequired(record)
            journal.forget(record)
        }
    }

    @Test
    fun vaultMoveClosesAStoppedPdfOnlyAfterSuccessfulRemoval() {
        me.zhanghai.android.files.viewer.pdf.useFakePdfService()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val pdf = file("private.pdf", "secret")
        PdfViewerScreenTest.document = pdf
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, "test.documents")
        val intent = Intent(context, PdfViewerActivity::class.java).apply {
            data = android.net.Uri.parse("content://test.documents/${pdf.name}")
            extraPath = pdf.path()
            FileListOrigin.stamp(this)
        }
        val screen = Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        val viewer = screen.get()
        val pager = viewer.findViewById<androidx.viewpager2.widget.ViewPager2>(R.id.viewPager)!!
        try {
            idleMainUntil { pager.adapter != null }
            // Robolectric cannot draw the page, and its message is not one of the job.
            idleMainUntil { ShadowToast.shownToastCount() > 0 }
            ShadowToast.reset()
            fs.beforeDelete = { if (it == pdf.path()) throw IOException("Read-only") }
            moveToVault(pdf, prompts = skipErrors())
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(pager.isShown)
            assertFalse(viewer.isFinishing)
            fs.beforeDelete = {}
            screen.pause().stop()
            ShadowToast.reset()
            moveToVault(pdf)
            VaultSession.lock()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(pdf.exists())
            assertFalse(pager.isShown)
            assertTrue(viewer.isFinishing)
        } finally {
            me.zhanghai.android.files.viewer.pdf.resetFakePdfService()
            screen.destroy()
        }
    }

    @Test
    fun vaultMoveCoversAStoppedEditorButDoesNotDiscardADraft() {
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        for (dirty in listOf(false, true)) {
            val text = file("private-$dirty.txt", "secret")
            val path = text.path()
            every { Paths.get(path.toUri()) } returns path
            val intent = Intent(context, TextEditorActivity::class.java).apply { extraPath = path }
            TextEditorActivity.markInternal(intent)
            val controller = Robolectric.buildActivity(TextEditorActivity::class.java, intent).setup()
            val editor = controller.get()
            idleMainUntil { editor.findViewById<EditText>(R.id.textEdit)?.text.toString() == "secret" }
            val field = editor.findViewById<EditText>(R.id.textEdit)!!
            if (dirty) field.append(" draft")
            else {
                fs.beforeDelete = { if (it == path) throw IOException("Read-only") }
                val failure = skipErrors()
                moveToVault(text, prompts = failure)
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(1, failure.errors.size)
                assertFalse(editor.isFinishing)
                assertTrue(field.isEnabled && field.isShown)
                fs.beforeDelete = {}
            }
            controller.pause().stop()
            try {
                val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }
                moveToVault(text, prompts = prompts)
                VaultSession.lock()
                shadowOf(Looper.getMainLooper()).idle()
                if (dirty) {
                    assertEquals(1, prompts.errors.size)
                    assertEquals("secret", text.readText())
                    assertEquals("secret draft", field.text.toString())
                    assertFalse(editor.isFinishing)
                } else {
                    assertTrue(prompts.errors.isEmpty())
                    assertFalse(text.exists())
                    assertFalse(field.isShown)
                    assertTrue(editor.isFinishing)
                }
            } finally {
                controller.destroy()
            }
        }
    }

    @Test
    fun restartAfterUnlinkRemovesOnlyUnchangedRecipes() {
        val picture = editedPicture("card/holiday.jpg")
        val edit = File(picture.path + EditRecipeStore.SUFFIX)
        val backup = File(edit.path + ".bak")
        class Killed : Error()
        fs.afterDelete = { if (it == picture.path()) throw Killed() }
        org.junit.Assert.assertThrows(Killed::class.java) { moveToVault(picture) }
        assertFalse(picture.exists())
        assertTrue(edit.isFile && backup.isFile)
        val record = traceDirectory.listFiles()!!.single()
        assertFalse(record.readBytes().decodeToString().contains(picture.name))
        backup.writeText("new backup")

        val card = picture.parentFile!!
        val offline = File(folder.root, "offline")
        assertTrue(card.renameTo(offline))
        Vault.cleanUp()
        assertTrue(record.isFile)
        assertTrue(File(offline, edit.name).isFile)
        assertTrue(offline.renameTo(card))

        Vault.cleanUp()

        assertFalse(edit.exists())
        assertEquals("new backup", backup.readText())
        assertTrue(traceDirectory.list().isNullOrEmpty())
        assertEquals("{\"version\":99}", Vault.store.kept(Vault.store.entries().single())["edit.bak"])
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun timedFlushStillCleansEveryTwentiethMove() {
        val clock = TestCoroutineScheduler()
        val files = List(21) { file("timed-$it.mp3") }
        val list = File(playlists, "timed.m3u8")
        list.writeText(files.joinToString("\n") { it.path })
        VaultTraceBatch(StandardTestDispatcher(clock)).use { batch ->
            for ((index, file) in files.withIndex()) {
                val path = file.path()
                val traces = VaultTraces(path)
                batch.move(path, traces, traces::deleteOriginal)
                if (index == 4) {
                    clock.advanceTimeBy(1_999)
                    clock.runCurrent()
                    assertEquals(21, list.readLines().size)
                    clock.advanceTimeBy(1)
                    clock.runCurrent()
                    assertEquals(files.drop(5).map { it.path }, list.readLines())
                }
                if (index == 19) assertEquals(listOf(files.last().path), list.readLines())
            }
        }
        assertTrue(list.readText().isEmpty())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun cancelledBatchCleansOnlyFinishedMoves() {
        val completed = file("completed.mp3")
        val kept = file("kept.mp3")
        val list = File(playlists, "cancelled.m3u8")
        list.writeText("${completed.path}\n${kept.path}\n")
        assertThrows(InterruptedIOException::class.java) {
            VaultTraceBatch(StandardTestDispatcher()).use { batch ->
                val traces = VaultTraces(completed.path())
                batch.move(completed.path(), traces, traces::deleteOriginal)
                batch.move(kept.path(), VaultTraces(kept.path())) { record ->
                    record()
                    throw InterruptedIOException()
                }
            }
        }
        assertFalse(completed.exists())
        assertTrue(kept.exists())
        assertEquals(listOf(kept.path), list.readLines())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun theTwentiethVaultFileIsCleanBeforeTheNextCopy() {
        val files = List(21) { file("part-$it.mp3") }
        val list = File(playlists, "batch.m3u8")
        list.writeText(files.joinToString("\n") { it.path })
        var checked = false
        fs.beforeRead = {
            if (it == files.last().path()) {
                assertEquals(listOf(files.last().path), list.readLines())
                checked = true
            }
        }
        moveToVault(*files.toTypedArray())
        assertTrue(checked)
        assertTrue(list.readText().isEmpty())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun aSlowCopyCannotHoldThePreviousVaultFilesTraces() {
        val first = file("quick.mp3").also(::remember)
        val second = file("slow.mp3").also(::remember)
        val list = File(playlists, "slow.m3u8")
        list.writeText("${first.path}\n${second.path}\n")
        var checked = false
        fs.beforeRead = {
            if (it == second.path()) {
                // The worker is blocked in the next copy. No new file boundary can start a flush.
                idleMainUntil {
                    traceDirectory.list().isNullOrEmpty() && list.readLines() == listOf(second.path) &&
                        PlayHistoryStore(context).read().size == 1
                }
                assertEquals(second.path().toUri().toString(), PlayHistoryStore(context).read().single().pathUri)
                checked = true
            }
        }
        moveToVault(first, second)
        assertTrue(checked)
        assertTrue(PlayHistoryStore(context).read().isEmpty())
    }

    @Test
    fun aVaultQuestionWaitsOnlyAfterCleaningCompletedMoves() {
        val first = file("finished.mp4").also(::remember)
        val second = file("failed.mp4").also(::remember)
        val list = File(playlists, "prompt.m3u8")
        list.writeText("${first.path}\n${second.path}\n")
        fs.beforeDelete = { if (it == second.path()) throw IOException("Read-only") }
        val prompts = ScriptedPrompts().apply {
            onError = { _, _ ->
                assertEquals(listOf(second.path), list.readLines())
                assertEquals(second.path().toUri().toString(), PlayHistoryStore(context).read().single().pathUri)
                assertTrue(traceDirectory.list().isNullOrEmpty())
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        }
        moveToVault(first, second, prompts = prompts)
        assertEquals(1, prompts.errors.size)
        assertTrue(second.exists())
        assertEquals(first.path, Vault.store.entries().single().originalPath)
    }

    @Test
    fun restartAfterTheThirdOfThirtyVaultFilesCleansOnlyThoseThree() {
        val files = List(30) { file("private-track-$it.mp4") }
        val list = File(playlists, "interrupted.m3u8")
        val queue = PlaybackStateStore(context)
        val cache = thumbnailCache()
        val frame = byteArrayOf(9, 8, 7)
        fun seed() {
            list.writeText(files.joinToString("\n") { it.path })
            files.forEach(::remember)
            queue.writeQueue(files.map { it.path().toUri().toString() })
            cache.write(files.first().path, true, frame)
        }
        seed()
        // Capture the disk immediately after unlink, before even the third delete has returned.
        // Unwinding a Kotlin exception alone would still run the job's finally block.
        class Killed : Error()
        lateinit var disk: DiskSteps.State
        fs.afterDelete = {
            if (it == files[2].path()) {
                disk = DiskSteps(listOf(context.noBackupFilesDir)).take()
                throw Killed()
            }
        }
        org.junit.Assert.assertThrows(Killed::class.java) { moveToVault(*files.toTypedArray()) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        disk.putBack()
        seed()
        assertEquals(30, PlayHistoryStore(context).read().size)
        assertArrayEquals(frame, cache.read(files.first().path, true))
        assertEquals(3, Vault.store.entries().size)
        assertEquals(files.drop(3), files.filter { it.exists() })
        val records = traceDirectory.listFiles().orEmpty()
        assertEquals(3, records.size)
        for (record in records) {
            assertFalse("private-track" in record.name)
            assertFalse("private-track" in record.readBytes().decodeToString())
        }

        Vault.cleanUp()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val remaining = files.drop(3).map { it.path().toUri().toString() }
        assertEquals(files.drop(3).map { it.path }, list.readLines())
        assertEquals(remaining.toSet(), PlayHistoryStore(context).read().map { it.pathUri }.toSet())
        assertEquals(remaining.toSet(), LongFormPositionStore(context).read().map { it.pathUri }.toSet())
        assertEquals(remaining, queue.read()!!.paths)
        for (file in files.take(3)) assertTrue(remembered().values.none { file.name in it.toString() })
        assertEquals(null, cache.read(files.first().path, true))
        assertTrue(traceDirectory.list().isNullOrEmpty())
        // Replaying the same start cannot take anything from a new file under the old name.
        val replacement = file(files.first().name).also(::remember)
        Vault.cleanUp()
        assertTrue(PlayHistoryStore(context).read().any { it.pathUri == replacement.path().toUri().toString() })
    }

    @Test
    fun startupLeavesAnActiveMoveToItsJob() {
        val song = file("playing.mp3").also(::remember)
        var checked = false
        fs.beforeDelete = {
            Vault.cleanUp()
            assertEquals(1, traceDirectory.listFiles().orEmpty().size)
            assertEquals(song.path().toUri().toString(), PlayHistoryStore(context).read().single().pathUri)
            checked = true
        }
        moveToVault(song)
        assertTrue(checked)
        assertTrue(PlayHistoryStore(context).read().isEmpty())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    @Config(application = CountingApplication::class)
    fun theJournalWaitsForVideoRemovalEvenWhenThePlayerAlreadyClearedTheKeyInMemory() {
        val app = context as CountingApplication
        val film = file("private.mp4").also(::remember)
        fs.beforeDelete = {
            // letGo's apply() has already removed both keys by the time the batch reads the stores.
            preferences("video_resume").edit().clear().apply()
            preferences("video_watched").edit().clear().apply()
            app.failFlushOf = "video_watched"
        }
        moveToVault(film)
        assertFalse(film.exists())
        assertEquals(1, traceDirectory.listFiles().orEmpty().size)
        app.failFlushOf = null
        Vault.cleanUp()
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun aFailedCleanupStaysInTheJournalUntilThePlaylistCanBeRead() {
        val song = file("private.mp3").also(::remember)
        val list = File(playlists, "retry.m3u8")
        val content = "${song.path}\n/other.mp3\n"
        list.writeText(content)
        // The playlist becomes too large for the store after collecting the encrypted metadata.
        fs.beforeDelete = { java.io.RandomAccessFile(list, "rw").use { it.setLength(9L * 1024 * 1024) } }
        val log = logOf { moveToVault(song) }
        assertTrue("VaultTraces" in log)
        assertFalse(song.exists())
        assertTrue(PlayHistoryStore(context).read().isEmpty())
        assertEquals(1, traceDirectory.listFiles().orEmpty().size)
        list.writeText(content)
        Vault.cleanUp()
        assertEquals("/other.mp3\n", list.readText())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun aKillBeforeUnlinkLeavesTheOriginalsHistoryAlone() {
        val source = file("still-here.mp3").also(::remember)
        val before = remembered()
        lateinit var disk: DiskSteps.State
        fs.beforeDelete = {
            disk = DiskSteps(listOf(context.noBackupFilesDir)).take()
            throw IOException("No permission")
        }
        moveToVault(source, prompts = skipErrors())
        disk.putBack()
        assertTrue(source.exists())
        assertEquals(1, traceDirectory.listFiles().orEmpty().size)
        Vault.cleanUp()
        assertEquals(before, remembered())
        assertTrue(traceDirectory.list().isNullOrEmpty())
    }

    @Test
    fun failureToRecordCleanupKeepsTheOriginalAndAsks() {
        val source = file("cannot-record.mp3").also(::remember)
        val before = remembered()
        traceDirectory.writeText("occupied")
        val prompts = skipErrors()
        moveToVault(source, prompts = prompts)
        assertEquals(1, prompts.errors.size)
        assertTrue(source.exists())
        assertTrue(Vault.store.entries().isEmpty())
        assertEquals(before, remembered())
    }

    @Test
    fun playlistPositionsCountSkippedTracksAndTracksMovedLater() {
        val skip = file("skip.mp3")
        val first = file("first.mp3")
        val second = file("second.mp3")
        val list = File(playlists, "order.m3u8")
        val before = "#EXTM3U\n${skip.path}\n#EXTINF:3,Second\n${second.path}\n${first.path}\n/other.mp3\n"
        list.writeText(before)
        fs.beforeDelete = { if (it == skip.path()) throw IOException("read-only") }
        moveToVault(skip, first, second, prompts = skipErrors())
        assertEquals("#EXTM3U\n${skip.path}\n/other.mp3\n", list.readText())
        val entries = Vault.store.entries().associateBy { it.name }
        RestoreVaultJob(listOf(entries.getValue(second.name), entries.getValue(first.name))).runJobOk()
        assertEquals(before, list.readText())
    }

    @Test
    fun movingIntoVaultRemovesAnEarlierRenderedShare() {
        val photo = file("private.jpg")
        val copy = File(context.cacheDir, "shared-edits/old/private-bearbeitet.jpg")
        copy.parentFile!!.mkdirs()
        copy.writeText("pixels")
        moveToVault(photo)
        assertFalse(copy.exists())
    }

    @Test
    fun whatOrdoRemembersOfAFileIsForgottenOnceItIsInTheVault() {
        val film = file("film.mp4")
        remember(film)
        val kept = file("film.mp4-2")
        remember(kept)

        moveToVault(film)

        val left = remembered()
        assertEquals("$left", emptyList<String>(), left.values.flatMap { it.toList() }.map { "$it" }
            .filter { "film.mp4" in it.replace("film.mp4-2", "") })
        assertEquals("$left", 10, left.values.count { "film.mp4-2" in "$it" })

        restoreAll()

        // What the user chose for the film is back; the history is not.
        assertEquals(5L, remembered().getValue("video_watched")["${film.path}|${film.length()}"])
        assertEquals("choice", remembered().getValue("video_subtitles")["film|${film.path().toUri()}"])
        assertEquals("bright", remembered().getValue("video_picture_adjust")["film|${film.path().toUri()}"])
        assertEquals("56:1", remembered().getValue("pdf_pages")["${film.path().toUri()}"])
    }

    @Test
    fun movingToVaultRemovesTheLoudnessCacheWrittenByThePlayer() {
        val song = file("secret.mp3", "undecodable audio")
        val other = file("secret.mp3|17|23", "other audio")
        val analysis = LoudnessAnalysis(context)
        analysis.measure(song)
        analysis.measure(other)
        val cache = preferences(LoudnessAnalysis.CACHE_NAME)
        assertTrue(cache.contains(song.path))
        assertTrue(cache.contains(other.path))
        val legacyKey = "${song.path}|${song.length()}|${song.lastModified()}"
        cache.edit().putString(legacyKey, "-3.0;1.0").commit()
        val before = cache.all.toMap()

        moveToVault(song)

        assertFalse(cache.contains(song.path))
        assertFalse(cache.contains(legacyKey))
        assertTrue(cache.contains(other.path))
        assertEquals(before[other.path], cache.getString(other.path, null))
        val kept = Vault.store.kept(Vault.store.entries().single())
        assertTrue(kept.containsKey("preference/audio_loudness/${song.path}"))
        assertTrue(kept.containsKey("preference/audio_loudness/$legacyKey"))
        assertFalse(kept.containsKey("preference/audio_loudness/${other.path}"))

        restoreAll()

        assertEquals(before, cache.all)
        assertEquals("undecodable audio", song.readText())
        assertEquals("other audio", other.readText())
    }

    /** Beside the file list a PDF can stay open while it goes into the vault: its page must not name it outside. */
    @Test
    fun aPdfThatIsReadDuringTheMoveLeavesNoPage() {
        val pdf = file("secret.pdf")
        val uri = pdf.path().toUri().toString()
        val pages = PdfPageStore(context)
        mockkStatic(::pathUriExists)
        try {
            every { pathUriExists(uri) } answers { pdf.exists() }
            // Saved after the traces were collected, while the file is still there.
            fs.beforeDelete = {
                pages.save(uri, 56)
                assertEquals(56, pages.read(uri))
            }

            moveToVault(pdf)
            assertEquals(emptyMap<String, Any>(), preferences("pdf_pages").all)

            // The screen is only left now.
            pages.save(uri, 57)
            assertEquals(emptyMap<String, Any>(), preferences("pdf_pages").all)
        } finally {
            unmockkStatic(::pathUriExists)
        }
    }

    /** The player keeps a store of its own open: its next save must not bring the forgotten file back. */
    @Test
    fun aPositionForgottenElsewhereStaysForgotten() {
        val players = LongFormPositionStore(context)
        players.save("file:///book.mp3", 600_000L, 3_600_000L, 1L)
        LongFormPositionStore(context).forget("file:///book.mp3")

        players.save("file:///other.mp3", 600_000L, 3_600_000L, 2L)

        assertEquals(listOf("file:///other.mp3"), LongFormPositionStore(context).read().map { it.pathUri })
    }

    /** The player and a move into the vault each open the stores for themselves, at the same time. */
    @Test
    fun twoStoresOfTheSameListLoseNothing() {
        val start = CountDownLatch(1)
        val threads = (0..1).map { thread ->
            val history = PlayHistoryStore(context)
            val positions = LongFormPositionStore(context)
            Thread {
                start.await()
                repeat(140) {
                    history.record("file:///$thread-$it.mp3", 1L)
                    positions.save("file:///$thread-$it.mp3", 600_000L, 3_600_000L, 1L)
                }
            }.apply { start() }
        }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(280, PlayHistoryStore(context).read().size)
        assertEquals(280, LongFormPositionStore(context).read().size)
    }

    /** "a.mp4|2" is a name of its own, and its keys look like those of "a.mp4". */
    @Test
    fun anotherFileWhoseNameGoesOnWithALineKeepsWhatIsRemembered() {
        val other = file("a.mp4|2")
        remember(other)
        val before = remembered()

        moveToVault(file("a.mp4"))

        assertEquals(before, remembered())
    }

    /** Else a photo moves to today in the gallery, and the place in a film is not found again. */
    @Test
    fun aFileComesBackWithItsDate() {
        val film = file("film.mp4").apply { setLastModified(1_600_000_000_000) }
        remember(film)
        val remembered = remembered().filterKeys { it.startsWith("video_") || it == "audio_loudness" }

        moveToVault(film)
        restoreAll()

        assertEquals(1_600_000_000_000, film.lastModified())
        assertEquals(remembered, remembered().filterKeys { it in remembered })
    }

    @Test
    fun aFileWhoseDateCannotBeSetComesBackAnyway() {
        val file = file("a.txt")
        moveToVault(file)
        fs.beforeSetTimes = { throw IOException("Not on this card: $it") }

        val log = logOf { restoreAll() }

        assertEquals("a.txt", file.readText())
        assertEquals(emptyList<Any>(), Vault.store.entries())
        assertTrue(log, "VaultTraces" in log)
        assertFalse(log, "a.txt" in log)
    }

    private fun assertAFailedMoveChangesNothing(prompts: ScriptedPrompts?, prepare: (File) -> Unit) {
        val picture = editedPicture()
        remember(picture)
        File(playlists, "Favorites.m3u8").writeText("#EXTM3U\n${picture.path}\n")
        val files = tree(folder.root)
        val lists = tree(playlists)
        val remembered = remembered()
        prepare(picture)

        MoveToVaultJob(listOf(picture.path())).runJobOk(prompts ?: ScriptedPrompts())
        Thread.interrupted()

        assertEquals(files, tree(folder.root))
        assertEquals(lists, tree(playlists))
        assertEquals(remembered, remembered())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    @Test
    fun aMoveThatFailsLeavesEveryTraceAsItWas() = assertAFailedMoveChangesNothing(skipErrors()) {
        fs.beforeDelete = { throw IOException("Read-only") }
    }

    @Test
    fun aMoveCancelledHalfwayLeavesEveryTraceAsItWas() = assertAFailedMoveChangesNothing(null) {
        fs.wrapInput = { input -> input.also { Thread.currentThread().interrupt() } }
    }

    /** Cancel in the moment after the file went: it is in the vault, so its traces must go too. */
    @Test
    fun aCancelRightAfterTheMoveStillCleansUp() {
        val picture = editedPicture()
        File(playlists, "Favorites.m3u8").writeText("#EXTM3U\n${picture.path}\n")
        fs.afterDelete = { Thread.currentThread().interrupt() }

        moveToVault(picture)
        Thread.interrupted()

        assertEquals(1, Vault.store.entries().size)
        assertEquals(emptyMap<String, String>(), tree(folder.root))
        assertEquals("#EXTM3U\n", File(playlists, "Favorites.m3u8").readText())
    }

    /** Runs [block] and returns what it wrote to logcat, where Android sends System.err too. */
    private fun logOf(block: () -> Unit): String {
        ShadowLog.reset()
        val error = System.err
        val written = ByteArrayOutputStream()
        System.setErr(PrintStream(written, true))
        try {
            block()
        } finally {
            System.setErr(error)
        }
        return written.toString() +
            ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg}\n${it.throwable?.stackTraceToString().orEmpty()}" }
    }

    @Test
    fun aTraceThatCannotBeRemovedNeitherUndoesTheMoveNorGoesUnnoticed() {
        val song = file("secret.mp3", "song")
        val list = File(playlists, "Favorites.m3u8").apply { writeText("#EXTM3U\n${song.path}\n") }
        playlists.setWritable(false)
        assumeLocked(playlists.canWrite())

        val log = logOf { moveToVault(song) }

        assertFalse(song.exists())
        assertEquals(1, Vault.store.entries().size)
        assertEquals("#EXTM3U\n${song.path}\n", list.readText())
        assertTrue(log, "VaultTraces" in log)
        assertFalse(log, "secret" in log)
    }

    @Test
    fun errorsOfVaultJobsReachLogcatWithoutTheName() {
        val file = file("secret.txt")
        val moveLog = logOf {
            fs.beforeDelete = { throw IOException("Cannot delete $it") }
            moveToVault(file, prompts = skipErrors())
        }
        fs.beforeDelete = {}
        moveToVault(file)
        val restoreLog = logOf {
            folder.root.setWritable(false)
            assumeLocked(folder.root.canWrite())
            restoreAll(skipErrors())
        }

        for (log in listOf(moveLog, restoreLog)) {
            assertTrue(log, "Exception" in log)
            assertFalse(log, "secret" in log)
        }
    }
}
