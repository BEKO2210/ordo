/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.vault.clearVault
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class VideoPlaylistVaultTest : FileJobTestBase() {
    @Before fun localFiles() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        clearVault()
        VaultSession.unlock {}
    }

    @After fun cleanUp() {
        VaultSession.lock()
        PlaylistStore.music().dir.deleteRecursively()
        PlaylistStore.video().dir.deleteRecursively()
        unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        unmockkStatic(Paths::class)
        clearVault()
    }

    @Test fun movingAVideoIntoTheVaultRemovesBothKindsOfListAndRestoresTheirOwnEntries() {
        val video = file("Concert.mp4", "video")
        val stores = listOf(PlaylistStore.music(), PlaylistStore.video())
        val files = stores.mapIndexed { index, store ->
            store.dir.mkdirs()
            File(store.dir, "Mix.m3u8").apply {
                writeText("#EXTM3U\n#EXTINF:12,Concert $index\n${video.path}\n/other/$index.mp4\n")
            }
        }
        val before = files.map { it.readBytes() }
        MoveToVaultJob(listOf(video.path())).runJobOk()
        assertFalse(video.exists())
        files.forEach { assertFalse(it.readText().contains(video.path)) }
        RestoreVaultJob(Vault.store.entries()).runJobOk()
        assertTrue(video.exists())
        files.forEachIndexed { index, file -> assertArrayEquals(before[index], file.readBytes()) }
    }

    @Test fun undoCannotPutAVaultVideoBackIntoADeletedList() {
        val video = file("Private.mp4", "video")
        val stores = listOf(PlaylistStore.music(), PlaylistStore.video())
        val undos = stores.map { store ->
            store.dir.mkdirs()
            File(store.dir, "Mix.m3u8").writeText("#EXTM3U\n${video.path}\n/other.mp4\n")
            store.deleteWithUndo("Mix.m3u8")
        }
        MoveToVaultJob(listOf(video.path())).runJobOk()
        undos.forEach { it.restore() }
        stores.forEach { assertEquals(listOf("/other.mp4"), it.read("Mix.m3u8")) }
    }

    @Test fun listsRenamedOrCreatedDuringAMoveAreScrubbedToo() {
        val video = file("Private.mp4", "video")
        val stores = listOf(PlaylistStore.music(), PlaylistStore.video())
        stores.forEach { it.write("Mix.m3u8", listOf(video.path)) }
        val traces = VaultTraces(video.path())
        stores.forEach {
            it.rename("Mix.m3u8", "Renamed")
            it.write("New.m3u8", listOf(video.path))
        }
        assertTrue(video.delete())
        traces.remove()
        stores.forEach { store ->
            assertEquals(emptyList<String>(), store.read("Renamed.m3u8"))
            assertEquals(emptyList<String>(), store.read("New.m3u8"))
        }
    }
}
