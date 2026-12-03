/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VideoThumbnailCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `same file revision and rendering reuses key across rebind and restart`() {
        fun key() = thumbnailKey("file:///storage/emulated/0/a.mp4", 100, 1234, "128x128:FILL")
        assertEquals(key(), key())
        val original = key()
        assertNotEquals(original, thumbnailKey("file:///storage/emulated/0/b.mp4", 100, 1234, "128x128:FILL"))
        assertNotEquals(original, thumbnailKey("file:///storage/emulated/0/a.mp4", 101, 1234, "128x128:FILL"))
        assertNotEquals(original, thumbnailKey("file:///storage/emulated/0/a.mp4", 100, 1235, "128x128:FILL"))
        assertNotEquals(original, thumbnailKey("file:///storage/emulated/0/a.mp4", 100, 1234, "512x288:FILL"))
        assertNotEquals(original, thumbnailKey("file:///storage/emulated/0/a.mp4", 100, 1234, "128x128:FIT"))
        assertNotEquals(original, thumbnailKey("content://vault/a.mp4", 100, 1234, "128x128:FILL"))
    }

    @Test fun `vault and decrypted private files including public symlinks are never persisted`() {
        val public = temporary.newFolder("storage")
        val private = temporary.newFolder("private")
        val vault = File(private, "no_backup/vault/video").apply { parentFile.mkdirs(); writeText("encrypted") }
        val decrypted = File(private, "cache/vault-open/video.mp4").apply { parentFile.mkdirs(); writeText("plain") }
        val link = File(public, "alias.mp4")
        Files.createSymbolicLink(link.toPath(), decrypted.toPath())
        val sibling = temporary.newFolder("storage-other")
        val cacheDirectory = File(private, "cache/thumbnails")
        val cache = VideoThumbnailCache(cacheDirectory)
        listOf(vault, decrypted, link, File(private, "cache/other.mp4"), File(sibling, "a.mp4"),
            File(public, "Android/data/app/cache/decrypted.mp4"), File(public, "vault/a.mp4"),
            File(public, "../private/cache/vault-open/video.mp4")
        ).forEach { file ->
            val allowed = canPersistVideoThumbnail(file, listOf(public))
            assertFalse(file.path, allowed)
            cache.write(file.path, allowed, byteArrayOf(1, 2, 3))
            assertNull(cache.read(file.path, allowed))
        }
        // Non-Linux paths (VaultProvider, documents, archives, network) are passed as null by the fetcher.
        val providerAllowed = canPersistVideoThumbnail(null, listOf(public))
        assertFalse(providerAllowed)
        cache.write("content://app.vault/token", providerAllowed, byteArrayOf(4, 5, 6))
        assertNull(cache.read("content://app.vault/token", providerAllowed))
        assertFalse(cacheDirectory.exists())
        assertTrue(canPersistVideoThumbnail(File(public, "Movies/a.mp4"), listOf(public)))
        assertTrue(canPersistVideoThumbnail(File(public, "Movies/vault-holiday.mp4"), listOf(public)))
    }

    @Test fun `disk entry survives a new cache instance and changed metadata misses`() {
        val directory = temporary.newFolder("cache")
        val key = thumbnailKey("file:///a.mp4", 100, 1, "128x128:FILL")
        val bytes = byteArrayOf(1, 2, 3)
        VideoThumbnailCache(directory).write(key, true, bytes)
        // The first instance is no longer used, as when a process exits after a committed write.
        val restarted = VideoThumbnailCache(directory)
        assertArrayEquals(bytes, restarted.read(key, true))
        assertNull(restarted.read(thumbnailKey("file:///a.mp4", 100, 2, "128x128:FILL"), true))
        assertNull(restarted.read(key, false))
    }

    @Test fun `disk cache evicts old entries when its byte budget is exhausted`() = runTest {
        val cache = VideoThumbnailCache(temporary.newFolder("bounded"), 8, StandardTestDispatcher(testScheduler))
        cache.write("old", true, ByteArray(6) { 1 })
        cache.write("new", true, ByteArray(6) { 2 })
        runCurrent()
        assertNull(cache.read("old", true))
        assertArrayEquals(ByteArray(6) { 2 }, cache.read("new", true))
    }

    @Test fun `stale or ambiguous MediaStore revisions fall back to the file`() {
        assertTrue(isCurrentVideoThumbnail(100, 4, 100, 4000))
        assertFalse(isCurrentVideoThumbnail(99, 4, 100, 4000))
        assertFalse(isCurrentVideoThumbnail(100, 3, 100, 4000))
        assertFalse(isCurrentVideoThumbnail(100, 5, 100, 4000))
        assertFalse(isCurrentVideoThumbnail(100, 4, 100, 4001))
        assertFalse(isCurrentVideoThumbnail(100, -1, 100, -1000))
    }

    @Test fun `only two jobs decode and a cancelled queued row never starts`() = runTest {
        val work = VideoThumbnailWork()
        val finish = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        var started = 0
        val jobs = List(8) {
            launch {
                work.run {
                    started++
                    active++
                    peak = maxOf(peak, active)
                    try { finish.await() } finally { active-- }
                }
            }
        }
        runCurrent()
        assertEquals(2, started)
        jobs.last().cancel()
        finish.complete(Unit)
        jobs.forEach { it.join() }
        assertEquals(2, peak)
        assertEquals(7, started)
        assertEquals(0, active)
    }

    @Test fun `cancelled running request releases its permit for later rows`() = runTest {
        val work = VideoThumbnailWork(1)
        val running = launch { work.run { CompletableDeferred<Unit>().await() } }
        runCurrent()
        var ran = false
        val next = launch { work.run { ran = true } }
        runCurrent()
        assertFalse(ran)
        running.cancel()
        next.join()
        assertTrue(ran)
    }
}
