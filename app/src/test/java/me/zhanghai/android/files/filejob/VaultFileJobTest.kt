/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java.io.IOException
import java8.nio.file.Path
import kotlin.random.Random
import me.zhanghai.android.files.coil.VideoThumbnailCache
import me.zhanghai.android.files.coil.VideoThumbnailFetcher
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.clearVault
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Use the very same disk cache as the fetcher. Opening a second instance on its directory is unsafe.
internal fun thumbnailCache(): VideoThumbnailCache {
    val field = VideoThumbnailFetcher::class.java.getDeclaredField("cache\$delegate")
    field.isAccessible = true
    return (field.get(null) as Lazy<*>).value as VideoThumbnailCache
}

/** Moving into the vault: the file is there encrypted, and the original is gone only once the copy is safe. */
class VaultFileJobTest : FileJobTestBase() {
    @Before
    fun emptyVault() = clearVault()

    @After
    fun emptyVaultAfter() = clearVault()

    @Test
    fun moveToVaultStoresTheContentAndRemovesTheOriginal() {
        val bytes = Random(9).nextBytes(70_000)
        val source = File(folder.root, "secret.bin").apply { writeBytes(bytes) }

        MoveToVaultJob(listOf(source.path())).runJobOk()

        val entry = Vault.store.entries().single()
        assertEquals(source.path, entry.originalPath)
        assertArrayEquals(bytes, Vault.store.open(entry).use { it.readBytes() })
        assertFalse(source.exists())
    }

    @Test
    fun originalThatCannotBeDeletedStaysAndLeavesNoVaultCopy() {
        val parent = File(folder.root, "locked").apply { mkdirs() }
        val source = File(parent, "secret.txt").apply { writeText("secret") }
        parent.setWritable(false)
        assumeLocked(parent.canWrite())
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        MoveToVaultJob(listOf(source.path())).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertTrue(source.exists())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    @Test
    fun aFilmLeavesNoThumbnailOutsideTheVault() {
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        mockkObject(VideoThumbnailFetcher.Companion)
        try {
            every { any<Path>().isLinuxPath } returns true
            val film = file("film.ts").apply {
                writeBytes(ByteArray(564) { if (it % 188 == 0) 0x47 else 0 })
            }
            val cache = thumbnailCache()
            val frame = byteArrayOf(1, 2, 3)
            cache.write(film.path, true, frame)
            assertArrayEquals(frame, cache.read(film.path, true))

            MoveToVaultJob(listOf(film.path())).runJobOk()

            assertFalse(film.exists())
            assertEquals(film.path, Vault.store.entries().single().originalPath)
            assertEquals(null, cache.read(film.path, true))
            verify(exactly = 1) { VideoThumbnailFetcher.clearCache() }
        } finally {
            unmockkObject(VideoThumbnailFetcher.Companion)
            unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        }
    }

    /** The server deleted the original, but its answer never came: the vault now has the only copy. */
    @Test
    fun theVaultCopyStaysWhenTheOriginalIsGoneAlthoughItsDeleteReportedAnError() {
        val source = File(folder.root, "secret.txt").apply { writeText("only copy") }
        fs.afterDelete = { throw IOException("Connection lost") }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        MoveToVaultJob(listOf(source.path())).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertFalse(source.exists())
        val entry = Vault.store.entries().single()
        assertEquals("only copy", Vault.store.open(entry).use { it.readBytes().decodeToString() })
    }

    @Test
    fun aShortReadKeepsTheOriginalAndLeavesNoVaultCopy() {
        val source = File(folder.root, "secret.txt").apply { writeText("all of it") }
        fs.wrapInput = { input -> input.use { it.readBytes().copyOf(3).inputStream() } }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        MoveToVaultJob(listOf(source.path())).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("all of it", source.readText())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** Another app replaces the file (or writes on) while Ordo reads the old one: neither version may be lost. */
    @Test
    fun aFileThatChangesWhileItIsCopiedIsNotDeletedAndTheOldVersionStaysInTheVault() {
        // Only local files are compared, and the ones of the test file system count as local here.
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        try {
            every { any<Path>().isLinuxPath } returns true
            val source = File(folder.root, "secret.txt").apply { writeText("old version") }
            source.setLastModified(1_000_000)
            fs.wrapInput = { input ->
                val new = File(folder.root, "new").apply { writeText("the new version") }
                assertTrue(new.renameTo(source))
                input
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

            MoveToVaultJob(listOf(source.path())).runJobOk(prompts)

            assertEquals(1, prompts.errors.size)
            assertEquals("the new version", source.readText())
            val entry = Vault.store.entries().single()
            assertEquals("old version", Vault.store.open(entry).use { it.readBytes().decodeToString() })
        } finally {
            unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        }
    }

    @Test
    fun missingFileIsSkippedAndTheRestMoved() {
        val missing = File(folder.root, "gone.txt")
        val present = File(folder.root, "here.txt").apply { writeText("here") }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        MoveToVaultJob(listOf(missing.path(), present.path())).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals(listOf("here.txt"), Vault.store.entries().map { it.name })
        assertFalse(present.exists())
    }

    @Test
    fun cancelOnAVaultErrorStopsTheJob() {
        val missing = File(folder.root, "gone.txt")
        val present = File(folder.root, "here.txt").apply { writeText("here") }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }

        MoveToVaultJob(listOf(missing.path(), present.path())).runJobOk(prompts)

        assertTrue(present.exists())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }
}
