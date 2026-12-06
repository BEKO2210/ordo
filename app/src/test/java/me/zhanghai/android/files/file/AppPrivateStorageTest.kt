/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.file

import me.zhanghai.android.files.viewer.image.canonicalizeAbsolutePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class AppPrivateStorageTest {
    @get:Rule val temp = TemporaryFolder()

    private val data = "/data/user/0/com.beko2210.ordo"
    private val names = listOf("com.beko2210.ordo")
    private val shareable = listOf("$data/cache/open_cache", "$data/cache/ordo-messwerte.csv")

    private fun isPrivate(path: String) = AppPrivateStorage.isPrivate(path, listOf(data), names, shareable)

    @Test fun ordosDataDirectoriesArePrivate() {
        for (dir in listOf("files", "cache", "code_cache", "no_backup", "no_backup/vault", "shared_prefs", "databases")) {
            assertTrue(dir, isPrivate("$data/$dir/x"))
        }
        assertTrue(isPrivate(data))
    }

    @Test fun aSiblingWithTheSameStartIsNotPrivate() {
        assertFalse(isPrivate("${data}2/files/x"))
        assertFalse(isPrivate("/data/user/0/com.other.app/files/x"))
        assertFalse(isPrivate("/storage/emulated/0/Download/x"))
        assertFalse(isPrivate("/"))
    }

    @Test fun externalAppSpecificFoldersArePrivateOnEveryVolume() {
        assertTrue(isPrivate("/storage/emulated/0/Android/data/com.beko2210.ordo/files/x"))
        assertTrue(isPrivate("/storage/1234-ABCD/Android/obb/com.beko2210.ordo/main.obb"))
        assertTrue(isPrivate("/storage/emulated/0/android/MEDIA/com.beko2210.ordo"))
        assertFalse(isPrivate("/storage/emulated/0/Android/data/com.beko2210.ordo2/files"))
        assertFalse(isPrivate("/storage/emulated/0/Android/data/com.other/files"))
        assertFalse(isPrivate("/storage/emulated/0/Android/data"))
        assertFalse(isPrivate("/storage/emulated/0/Download/com.beko2210.ordo"))
    }

    @Test fun onlyTheFilesMadeForOtherAppsAreLetThrough() {
        assertFalse(isPrivate("$data/cache/open_cache/report.pdf"))
        assertFalse(isPrivate("$data/cache/ordo-messwerte.csv"))
        assertTrue(isPrivate("$data/cache/open_cache2/report.pdf"))
        assertTrue(isPrivate("$data/cache/other.csv"))
        assertTrue(isPrivate("$data/cache/ordo-messwerte.csv.bak"))
        assertTrue(isPrivate("$data/files/open_cache/x"))
    }

    @Test fun aSymlinkIntoPrivateStorageResolvesToPrivate() {
        val secret = temp.newFolder("private").also { File(it, "prefs.xml").writeText("x") }
        val shared = temp.newFolder("shared")
        val link = File(shared, "link")
        Files.createSymbolicLink(link.toPath(), secret.toPath())
        val roots = listOf(canonicalizeAbsolutePath(secret.path))
        val resolved = canonicalizeAbsolutePath(File(link, "prefs.xml").canonicalPath)
        assertEquals(canonicalizeAbsolutePath(File(secret, "prefs.xml").path), resolved)
        assertTrue(AppPrivateStorage.isPrivate(resolved, roots, names, emptyList()))
        // The unresolved name does not show it, which is why the check resolves first.
        assertFalse(AppPrivateStorage.isPrivate(File(link, "prefs.xml").path, roots, names, emptyList()))
    }

    @Test fun ownProvidersAreRefusedForOtherAppsExceptTheFileProvider() {
        val fileProvider = "com.beko2210.ordo.file_provider"
        fun rejected(authority: String?) = ownContentAuthorityRejected(authority, names, fileProvider)
        assertFalse(rejected("com.beko2210.ordo.file_provider"))
        assertTrue(rejected("com.beko2210.ordo.documents"))
        assertTrue(rejected("com.beko2210.ordo.vault"))
        assertTrue(rejected("com.beko2210.ordo.app_provider"))
        assertTrue(rejected("0@com.beko2210.ordo.vault"))
        assertTrue(rejected("0@com.beko2210.ordo.file_provider"))
        assertTrue(rejected("COM.BEKO2210.ORDO.vault"))
        assertFalse(rejected("com.android.providers.downloads.documents"))
        assertFalse(rejected(null))
        assertFalse(rejected(""))
    }
}
