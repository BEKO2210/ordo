/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class AppsViewModelTest {
    @Test
    fun backupFileName() {
        assertEquals("Maps 1.2 (com.maps)", AppsViewModel.backupFileName("Maps", "com.maps", "1.2"))
        assertEquals("Maps (com.maps)", AppsViewModel.backupFileName("Maps", "com.maps", null))
        assertEquals("a_b_c_d 1_2 (a.b)", AppsViewModel.backupFileName("a/b:c*d", "a.b", "1/2"))
        assertEquals("(a.b)", AppsViewModel.backupFileName(" ", "a.b", ""))
        assertEquals("(a.b)", AppsViewModel.backupFileName("..", "a.b", null))
        assertEquals("hidden (a.b)", AppsViewModel.backupFileName(".hidden", "a.b", null))
        // Two apps with the same label and version get two files.
        assertNotEquals(
            AppsViewModel.backupFileName("Notes", "com.one", "1.0"),
            AppsViewModel.backupFileName("Notes", "com.two", "1.0")
        )
    }

    @Test
    fun failedSplitBackupLeavesNoPartialFolder() {
        val dir = Files.createTempDirectory("apks").toFile()
        try {
            val base = File(dir, "base.apk").apply { writeText("base") }
            val missing = File(dir, "split_config.de.apk")
            val out = File(dir, "out")
            try {
                AppsViewModel.writeBackup(listOf(base, missing), out, "Notes 1.0 (com.one)")
                fail("expected an exception")
            } catch (e: Exception) {
            }
            assertFalse(File(out, "Notes 1.0 (com.one)").exists())
            val saved = AppsViewModel.writeBackup(listOf(base, base.copyTo(File(dir, "split.apk"))), out, "N")
            assertEquals(setOf("base.apk", "split.apk"), saved.list()!!.toSet())

            // The same version again, with another part: nothing of the first set stays, but what the user put there does.
            File(saved, "notes.txt").writeText("mine")
            AppsViewModel.writeBackup(listOf(base, base.copyTo(File(dir, "split_config.en.apk"))), out, "N")
            assertEquals(setOf("base.apk", "split_config.en.apk", "notes.txt"), saved.list()!!.toSet())

            // One part cannot be read: nothing of the set before has changed.
            val before = saved.listFiles()!!.associate { it.name to it.readText() }
            base.writeText("newer")
            try {
                AppsViewModel.writeBackup(listOf(base, missing), out, "N")
                fail("expected an exception")
            } catch (e: Exception) {
            }
            assertEquals(before, saved.listFiles()!!.associate { it.name to it.readText() })
            base.writeText("base")
            assertEquals(listOf("N"), out.list()!!.toList())

            // A failed copy over an earlier backup leaves that one whole.
            val single = AppsViewModel.writeBackup(listOf(base), out, "One")
            try {
                AppsViewModel.writeBackup(listOf(missing), out, "One")
                fail("expected an exception")
            } catch (e: Exception) {
            }
            assertEquals("base", single.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun replacingASplitBackupSwapsInACompleteFolder() {
        val dir = Files.createTempDirectory("apks").toFile()
        try {
            val source = File(dir, "source").apply { mkdirs() }
            val base = File(source, "base.apk").apply { writeText("old") }
            val split = base.copyTo(File(source, "split_config.en.apk"))
            val out = File(dir, "out")
            val first = AppsViewModel.writeBackup(listOf(base, split), out, "N")
            File(first, "notes.txt").writeText("mine")
            val oldFolderKey = Files.readAttributes(
                first.toPath(), BasicFileAttributes::class.java
            ).fileKey()

            base.writeText("new")
            val saved = AppsViewModel.writeBackup(listOf(base, split), out, "N")
            val newFolderKey = Files.readAttributes(
                saved.toPath(), BasicFileAttributes::class.java
            ).fileKey()

            assertNotEquals(oldFolderKey, newFolderKey)
            assertEquals("new", File(saved, "base.apk").readText())
            assertEquals("mine", File(saved, "notes.txt").readText())
            assertEquals(setOf("base.apk", "split_config.en.apk", "notes.txt"), saved.list()!!.toSet())
            assertEquals(listOf("N"), out.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun anInterruptedReplacementRestoresTheOldUserFilesBeforeWriting() {
        val dir = Files.createTempDirectory("apks").toFile()
        try {
            val source = File(dir, "source").apply { mkdirs() }
            val base = File(source, "base.apk").apply { writeText("new") }
            val split = base.copyTo(File(source, "split_config.en.apk"))
            val out = File(dir, "out")
            val work = AppsViewModel.backupWorkDirectory(out, "N")
            val old = File(work, "old").apply { mkdirs() }
            File(old, "notes.txt").writeText("mine")
            File(work, "new").mkdirs()

            val saved = AppsViewModel.writeBackup(listOf(base, split), out, "N")

            assertEquals("mine", File(saved, "notes.txt").readText())
            assertEquals(setOf("base.apk", "split_config.en.apk", "notes.txt"), saved.list()!!.toSet())
            assertEquals(listOf("N"), out.list()!!.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun splitBackupRefusesFilesAndLinksWithoutMovingThem() {
        val dir = Files.createTempDirectory("apks").toFile()
        try {
            val base = File(dir, "base.apk").apply { writeText("base") }
            val split = File(dir, "split.apk").apply { writeText("split") }
            val out = File(dir, "out").apply { mkdirs() }
            val target = File(out, "N")
            target.writeText("only copy")
            org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                AppsViewModel.writeBackup(listOf(base, split), out, "N")
            }
            assertEquals("only copy", target.readText())
            assertEquals(listOf("N"), out.list()!!.toList())
            target.delete()
            for (destination in listOf(File(dir, "missing"), File(dir, "folder").apply { mkdirs() })) {
                Files.createSymbolicLink(target.toPath(), destination.toPath())
                org.junit.Assert.assertThrows(java.io.IOException::class.java) {
                    AppsViewModel.writeBackup(listOf(base, split), out, "N")
                }
                assertEquals(destination.toPath(), Files.readSymbolicLink(target.toPath()))
                Files.delete(target.toPath())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun matchesQuery() {
        fun matches(query: String) = AppsViewModel.matchesQuery("Über Eats", "com.Ubercab.eats", query)
        assertTrue(matches(""))
        assertTrue(matches("  "))
        assertTrue(matches("eats"))
        assertTrue(matches("ÜBER e"))
        assertTrue(matches("uber"))
        assertTrue(matches("über"))
        assertTrue(matches(" Eats "))
        assertTrue(matches("ubercab"))
        assertTrue(matches("COM.UBER"))
        assertTrue(AppsViewModel.matchesQuery("Cafe", "a.b", "café"))
        assertFalse(matches("maps"))
        assertFalse(AppsViewModel.matchesQuery("Maps", "com.example.maps", "über"))
    }
}
