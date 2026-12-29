/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import java.io.File
import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.legalName
import me.zhanghai.android.files.testing.mutate
import me.zhanghai.android.files.util.isValidNewFileName
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RestoreLawTest {
    @get:Rule val folder = TemporaryFolder()

    @Test(timeout = 9000)
    fun occupiedNamesStillFit() {
        draws(12601, edges = listOf("a".repeat(245), "a." + "x".repeat(253)).map { it.toByteArray() },
            generate = { legalName().toByteArray() }) { bytes ->
            val leaf = bytes.decodeToString()
            if (!leaf.isValidNewFileName) return@draws
            val original = "dir.with.dot/$leaf"
            val taken = mutableSetOf(original)
            repeat(3) {
                val name = freeRestorePath(original, taken::contains)
                check(name.substringBeforeLast('/') == "dir.with.dot")
                check(name.substringAfterLast('/').isValidNewFileName)
                check(taken.add(name))
            }
        }
        var attempts = 0
        assertThrows(IllegalStateException::class.java) {
            freeRestorePath("a") { attempts++; true }
        }
        check(attempts == 10_001)
    }

    @Test(timeout = 9000)
    fun numberedIndexAndEntryStayInsideRoot() {
        val root = folder.newFolder().canonicalFile
        val valid = vaultIndexText(listOf("a/b", "c/d")).toByteArray()
        draws(12602, checkMemory = true, edges = listOf("1\t../x", "1\t/x", "1\ta\u0000", "1\ta\\b", "1\t" + "a/".repeat(10000) + "x")
            .map { it.toByteArray() }, generate = { mutate(valid) }) { input ->
            val index = try {
                parseVaultIndex(input.decodeToString())
            } catch (_: IllegalArgumentException) {
                return@draws
            }
            for ((i, key) in index.keys.withIndex()) {
                check(key == ".ordo-vault/${i + 1}")
                val path = try {
                    vaultFileRestorePath(key, index)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                check(path.isNotEmpty() && !File(path).isAbsolute && '\u0000' !in path && '\\' !in path)
                check(path.split('/').none { it == ".." || it == "." || it.isEmpty() })
                check(resolveRestoreFile(root, path).toPath().startsWith(root.toPath()))
            }
        }
    }

    @Test
    fun indexAndPathBoundaries() {
        for (invalid in listOf("2\ta", "1\ta\n1\tb", "1\t", "1")) {
            assertThrows(IllegalArgumentException::class.java) { parseVaultIndex(invalid) }
        }
        val longest = "a".repeat(4096)
        check(restoreEntryPath(longest).relativePath == longest)
        assertThrows(IllegalArgumentException::class.java) { restoreEntryPath(longest + "a") }
        check(restoreEntryPath("a\tb").relativePath == "a\tb")
    }
}
