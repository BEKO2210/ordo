/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.trash

import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.mutate
import me.zhanghai.android.files.testing.legalName
import me.zhanghai.android.files.util.isValidNewFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashTest {

    @Test(timeout = 9000)
    fun corruptedRecordsNeverSupplyAnInvalidPath() {
        val root = "/storage/emulated/0"
        val valid = "path=$root/a\ndeletedAt=1\n".toByteArray()
        val file = java.io.File.createTempFile("record", ".info")
        try {
            draws(12607, checkMemory = true, edges = listOf("path=$root/\\u0000\ndeletedAt=1".toByteArray()),
                generate = { mutate(valid) }) { bytes ->
                file.writeBytes(bytes)
                val properties = Trash.readInfo(file) ?: return@draws
                val entry = Trash.parseInfo("id", root, properties) ?: return@draws
                check(entry.originalPath.startsWith("$root/"))
                check('\u0000' !in entry.originalPath)
                check(entry.originalPath.split('/').drop(1).none { it.isEmpty() || it == "." || it == ".." })
            }
        } finally {
            check(file.delete())
        }
    }

    @Test(timeout = 9000)
    fun restoreFindsAnUnusedSibling() {
        draws(12608, generate = { legalName().toByteArray() }) { input ->
            val leaf = input.decodeToString()
            if (!leaf.isValidNewFileName) return@draws
            val used = mutableSetOf("/d/$leaf")
            repeat(4) {
                val next = Trash.restoreTarget("/d/$leaf", exists = used::contains)
                check(next.startsWith("/d/") && next.removePrefix("/d/").isValidNewFileName && used.add(next))
            }
        }
    }

    @Test
    fun retentionDays_zeroAndInvalidMeanNever() {
        assertEquals(30, trashRetentionDays("30"))
        assertNull(trashRetentionDays("0"))
        assertNull(trashRetentionDays("invalid"))
    }

    @Test
    fun rootOf_sharedStorage() {
        assertEquals("/storage/emulated/0", Trash.rootOf("/storage/emulated/0/DCIM/a.jpg"))
        assertEquals("/storage/emulated/10", Trash.rootOf("/storage/emulated/10/x"))
        assertEquals("/storage/1A2B-3C4D", Trash.rootOf("/storage/1A2B-3C4D/Music/b.mp3"))
    }

    @Test
    fun rootOf_notTrashable() {
        assertNull(Trash.rootOf("/storage/emulated/0"))
        assertNull(Trash.rootOf("/storage/emulated/0/.OrdoTrash"))
        assertNull(Trash.rootOf("/storage/emulated/0/.OrdoTrash/files/1-a"))
        assertNull(Trash.rootOf("/storage/self/primary/a"))
        assertNull(Trash.rootOf("/data/local/tmp/a"))
        assertNull(Trash.rootOf("/system/app"))
        assertNull(Trash.rootOf("/storage/emulated/0/Android/data/com.example/a"))
        assertNull(Trash.rootOf("/storage/emulated/0/Android/obb/com.example"))
        assertNull(Trash.rootOf("/storage/1A2B-3C4D/Android/media/x"))
        assertNull(Trash.rootOf("/storage/emulated/0/android/DATA/com.example/a"))
        assertNull(Trash.rootOf("/storage/emulated/0/.ordotrash/files/1"))
        assertEquals("/storage/emulated/0", Trash.rootOf("/storage/emulated/0/Android/datax"))
    }

    @Test
    fun isSystemTrash_onlyAndroidsTrashAtAVolumeRoot() {
        assertTrue(Trash.isSystemTrash("/storage/emulated/0/.trash-storage"))
        assertTrue(Trash.isSystemTrash("/storage/emulated/0/.trash-storage/DCIM/Camera/.trashed-1790000000-a.jpg"))
        assertTrue(Trash.isSystemTrash("/storage/emulated/10/.trash-storage/Download/.trashed-1790000000-b.pdf"))
        assertTrue(Trash.isSystemTrash("/storage/1A2B-3C4D/.trash-storage/Pictures/.trashed-1790000000-c.jpg"))
        assertTrue(Trash.isSystemTrash("/storage/1A2B-3C4D/.Trash-Storage/x"))
        assertFalse(Trash.isSystemTrash("/storage/emulated/0/.trash-storagex/a"))
        assertFalse(Trash.isSystemTrash("/storage/emulated/0/DCIM/.trash-storage/a"))
        assertFalse(Trash.isSystemTrash("/storage/emulated/0/DCIM/a.jpg"))
        assertFalse(Trash.isSystemTrash("/data/local/tmp/.trash-storage/a"))
    }

    @Test
    fun resolveAlias_primaryStorageAliases() {
        val root = "/storage/emulated/0"
        for (alias in listOf("/sdcard", "/mnt/sdcard", "/storage/self/primary")) {
            val resolved = Trash.resolveAlias("$alias/Download/a.txt", root)
            assertEquals("/storage/emulated/0/Download/a.txt", resolved)
            assertEquals(root, Trash.rootOf(resolved))
        }
        assertEquals("/storage/emulated/10/a", Trash.resolveAlias("/sdcard/a", "/storage/emulated/10"))
        // App-private folders stay out of the trash through the alias too.
        assertNull(Trash.rootOf(Trash.resolveAlias("/sdcard/Android/data/com.example/a", root)))
        assertNull(Trash.rootOf(Trash.resolveAlias("/sdcard/.OrdoTrash/files/1-a", root)))
    }

    @Test
    fun resolveAlias_leavesOtherPathsAlone() {
        val root = "/storage/emulated/0"
        for (path in listOf(
            "/sdcard2/x", "/sdcardx", "/sdcard", "/mnt/sdcard2/x", "/storage/self/primary2/x",
            "/storage/self/other/x", "/data/sdcard/x", "/data/local/tmp/a", "/storage/emulated/0/sdcard/x"
        )) {
            assertEquals(path, Trash.resolveAlias(path, root))
        }
        for (path in listOf("/sdcard2/x", "/sdcardx", "/sdcard", "/data/local/tmp/a")) {
            assertNull(path, Trash.rootOf(Trash.resolveAlias(path, root)))
        }
    }

    @Test
    fun aliasOfThePrimaryVolumeIsLookedUpOnce() {
        val calls = mutableListOf<String>()
        val resolver = PrimaryAliasResolver("/storage/emulated/0", listOf("/sdcard", "/not-primary")) { path ->
            calls += path
            if (path == "/not-primary") path else "/storage/emulated/0"
        }

        assertEquals("/storage/emulated/0/DCIM/a.jpg", resolver.resolve("/sdcard/DCIM/a.jpg"))
        assertEquals("/storage/emulated/0/Download/c.pdf", resolver.resolve("/sdcard/Download/c.pdf"))
        assertEquals("/data/x", resolver.resolve("/data/x"))
        assertEquals(listOf("/storage/emulated/0", "/sdcard"), calls)
        assertEquals("/not-primary/x", resolver.resolve("/not-primary/x"))
    }

    @Test
    fun aFailedAliasLookupIsTriedAgain() {
        var ready = false
        val resolver = PrimaryAliasResolver("/storage/emulated/0", listOf("/sdcard")) {
            if (ready) "/storage/emulated/0" else null
        }

        assertEquals("/sdcard/a.txt", resolver.resolve("/sdcard/a.txt"))
        ready = true
        assertEquals("/storage/emulated/0/a.txt", resolver.resolve("/sdcard/a.txt"))
    }

    @Test
    fun parseInfo_rejectsForgedPaths() {
        val root = "/storage/emulated/0"
        for (path in listOf(
            "/storage/emulated/0/../../data/system/x", "/storage/emulated/0/a/./b",
            "/storage/emulated/0//a", "/data/local/tmp/x", "/storage/1A2B-3C4D/a",
            "/storage/emulated/0/Android/data/com.example/x", "relative/a"
        )) {
            assertNull(path, Trash.parseInfo("1", root, Trash.formatInfo(path, 1L)))
        }
    }

    @Test
    fun readInfo_skipsCorruptEscape() {
        val file = java.io.File.createTempFile("trash", ".info")
        try {
            file.writeText("path=\\uZZZZ\n")
            assertNull(Trash.readInfo(file))
            file.writeText("path=/a\ndeletedAt=1\n")
            assertEquals("/a", Trash.readInfo(file)?.getProperty("path"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rootOf_similarNameIsTrashable() {
        assertEquals("/storage/emulated/0", Trash.rootOf("/storage/emulated/0/.OrdoTrashX/a"))
    }

    @Test
    fun info_roundTrip() {
        val path = "/storage/emulated/0/Dir with = and : and\nnewline/ä.txt"
        val entry = Trash.parseInfo("1-ab", "/storage/emulated/0", Trash.formatInfo(path, 42L))!!
        assertEquals(path, entry.originalPath)
        assertEquals(42L, entry.deletedAt)
        assertEquals("ä.txt", entry.name)
    }

    @Test
    fun info_missingFieldsIsNull() {
        assertNull(Trash.parseInfo("1", "/r", java.util.Properties()))
    }

    @Test
    fun restoreTarget_findsFreeName() {
        val taken = setOf("/a/b.txt", "/a/b (1).txt")
        assertEquals("/a/c.txt", Trash.restoreTarget("/a/c.txt") { it in taken })
        assertEquals("/a/b (2).txt", Trash.restoreTarget("/a/b.txt") { it in taken })
        assertEquals("/a/dir (1)", Trash.restoreTarget("/a/dir") { it == "/a/dir" })
        assertEquals("/a/.hidden (1)", Trash.restoreTarget("/a/.hidden") { it == "/a/.hidden" })
        val long = "/a/${"ü".repeat(125)}.jpg"
        assertEquals("/a/${"ü".repeat(123)} (1).jpg", Trash.restoreTarget(long) { it == long })
    }

    @Test
    fun isExpired() {
        val day = 24L * 60 * 60 * 1000
        val entry = TrashEntry("1", "/r", "/r/a", 20_000 * day)
        assertFalse(Trash.isExpired(entry, 30, 20_030 * day))
        assertTrue(Trash.isExpired(entry, 30, 20_030 * day + 1))
        assertFalse(Trash.isExpired(entry, 0, 21_000 * day))
    }

    @Test
    fun deleteTree_removesALinkButNotWhatItPointsTo() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val outside = root.resolve("outside").apply { mkdirs() }
            outside.resolve("keep.txt").writeText("keep")
            val trashed = root.resolve("trashed").apply { resolve("sub").mkdirs() }
            trashed.resolve("sub/a.txt").writeText("a")
            java.nio.file.Files.createSymbolicLink(trashed.resolve("sub/link").toPath(), outside.toPath())

            assertTrue(trashed.deleteTree())

            assertFalse(trashed.exists())
            assertEquals("keep", outside.resolve("keep.txt").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun entrySize_sumsFolderContents() {
        val root = kotlin.io.path.createTempDirectory().toFile()
        try {
            val entry = TrashEntry("1-a", root.path, "/x/a", 0)
            val dir = entry.file.apply { resolve("sub").mkdirs() }
            dir.resolve("a.bin").writeBytes(ByteArray(100))
            dir.resolve("sub/b.bin").writeBytes(ByteArray(50))
            assertEquals(150L, entry.size)
            val single = TrashEntry("2-b", root.path, "/x/b", 0)
            single.file.writeBytes(ByteArray(7))
            assertEquals(7L, single.size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun summaryIsReusedOnlyForTheSameInfoFolderTime() {
        val stored = Trash.formatSummary(Trash.Summary(15000, 189_792_256), 1_794_998_766_451)
        assertEquals(Trash.Summary(15000, 189_792_256), Trash.parseSummary(stored, 1_794_998_766_451))
        assertNull(Trash.parseSummary(stored, 1_794_998_766_452))
        assertNull(Trash.parseSummary(null, 1))
        assertNull(Trash.parseSummary("garbage", 1))
        assertNull(Trash.parseSummary("1:x:2", 1))
    }
}
