/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreTest {
    @Test
    fun mapsNormalEntryUnderStorageRoot() {
        val root = Files.createTempDirectory("ordo-restore-test").toFile()
        val entry = restoreEntryPath("DCIM/Camera/photo.jpg")

        assertFalse(entry.isVault)
        assertEquals(
            root.resolve("DCIM/Camera/photo.jpg").canonicalFile,
            resolveRestoreFile(root, entry.relativePath)
        )
    }

    @Test
    fun vaultIndexLeadsEachNumberedEntryBackToItsPath() {
        val paths = listOf("DCIM/Camera/photo.jpg", "Docs/Steuer 2026.pdf", "DCIM/Camera/photo.jpg")
        val index = parseVaultIndex(vaultIndexText(paths))

        assertEquals(paths, (1..3).map { index["$BACKUP_VAULT_FOLDER/$it"] })
        assertTrue(index.keys.all { restoreEntryPath(it).isVault })
        assertTrue(restoreEntryPath(BACKUP_VAULT_INDEX).isVault)
        assertEquals(emptyMap<String, String>(), parseVaultIndex(vaultIndexText(emptyList())))
    }

    @Test
    fun vaultFilesNamedFromTheSdcardAliasGoBackToTheirFolder() {
        val index = parseVaultIndex(vaultIndexText(listOf("sdcard/Download/a.txt", "Download/b.txt")))
        assertEquals("Download/a.txt", vaultFileRestorePath("$BACKUP_VAULT_FOLDER/1", index))
        assertEquals("Download/b.txt", vaultFileRestorePath("$BACKUP_VAULT_FOLDER/2", index))
        assertEquals("Download/c.txt", vaultFileRestorePath("$BACKUP_VAULT_FOLDER/sdcard/Download/c.txt", null))
    }

    @Test
    fun vaultFilesOfBackupsBeforeTheIndexAreStillRecognized() {
        assertTrue(restoreEntryPath("$BACKUP_VAULT_FOLDER/DCIM/photo.jpg").isVault)
    }

    @Test
    fun recognizesBothVaultFolderNamesFromExistingBackups() {
        assertTrue(restoreEntryPath("Vault/photo.jpg", isLegacyBackup = true).isVault)
        assertTrue(restoreEntryPath("Tresor/photo.jpg", isLegacyBackup = true).isVault)
    }

    @Test
    fun userFolderNamedLikeTheVaultIsRestoredFromNewerBackups() {
        assertFalse(restoreEntryPath("Vault/notes.md").isVault)
        assertFalse(restoreEntryPath("Tresor/scan.pdf").isVault)
        assertTrue(restoreEntryPath(".ordo-vault/DCIM/photo.jpg").isVault)
        assertTrue(restoreEntryPath(".ordo-vault/DCIM/photo.jpg", isLegacyBackup = true).isVault)
        assertFalse(restoreEntryPath(".Ordo-Vault/a.txt").isVault)
    }

    @Test
    fun formatMarkerIsTheVaultFolderEntry() {
        assertTrue(isBackupFormatMarker(".ordo-vault/", isDirectory = true))
        assertTrue(isBackupFormatMarker(".ordo-vault", isDirectory = true))
        assertFalse(isBackupFormatMarker(".ordo-vault", isDirectory = false))
        assertFalse(isBackupFormatMarker("Tresor/", isDirectory = true))
        assertFalse(isBackupFormatMarker("DCIM/a.jpg", isDirectory = false))
    }

    @Test
    fun rejectsAbsoluteAndTraversalPaths() {
        assertRejected("/DCIM/photo.jpg")
        assertRejected("/evil.txt")
        assertRejected("C:/DCIM/photo.jpg")
        assertRejected("D:/Windows/evil.txt")
        assertRejected("../evil.txt")
        assertRejected("DCIM/../Secrets/file.txt")
        assertRejected("DCIM/../../outside.txt")
        assertRejected("DCIM/./photo.jpg")
        assertRejected("DCIM//photo.jpg")
    }

    @Test
    fun rejectsBackslashesAndControlCharacters() {
        assertRejected("DCIM\\photo.jpg")
        assertRejected("DCIM/bad\u0000name.jpg")
        assertRejected("DCIM/bad\u0085name.jpg")
    }

    @Test
    fun rejectsProtectedAndroidFolders() {
        assertRejected("Android/data/app/file")
        assertRejected("android/OBB/app/file")
    }

    @Test
    fun canonicalCheckRejectsExistingSymlinkOutsideStorageRoot() {
        val root = Files.createTempDirectory("ordo-restore-root").toFile()
        val outside = Files.createTempDirectory("ordo-restore-outside")
        Files.createSymbolicLink(root.resolve("Pictures").toPath(), outside)

        assertThrows(IllegalArgumentException::class.java) {
            resolveRestoreFile(root, "Pictures/photo.jpg")
        }
    }

    @Test
    fun samePathAndSizeIsSkipped() {
        val states = mapOf(
            "DCIM/photo.jpg" to RestoreDestinationState.ExistingFile(42)
        )

        assertEquals(
            RestoreDestination.Skip,
            chooseRestoreDestination("DCIM/photo.jpg", 42) {
                states[it] ?: RestoreDestinationState.Missing
            }
        )
    }

    @Test
    fun differentSizeGetsClearSuffixBeforeExtension() {
        val states = mapOf(
            "DCIM/photo.jpg" to RestoreDestinationState.ExistingFile(41)
        )

        assertEquals(
            RestoreDestination.Write("DCIM/photo (restored).jpg"),
            chooseRestoreDestination("DCIM/photo.jpg", 42) {
                states[it] ?: RestoreDestinationState.Missing
            }
        )
    }

    @Test
    fun existingDirectoryIsNotReplaced() {
        assertEquals(
            RestoreDestination.Write("Pictures/Camera (restored)"),
            chooseRestoreDestination("Pictures/Camera", 42) {
                if (it == "Pictures/Camera") {
                    RestoreDestinationState.ExistingOther
                } else {
                    RestoreDestinationState.Missing
                }
            }
        )
    }

    @Test
    fun restoringTwiceAddsNoSecondCopy() {
        val states = mapOf(
            "Documents/report.txt" to RestoreDestinationState.ExistingFile(18),
            "Documents/report (restored).txt" to RestoreDestinationState.ExistingFile(5)
        )

        assertEquals(
            RestoreDestination.Skip,
            chooseRestoreDestination("Documents/report.txt", 5) { states[it] ?: RestoreDestinationState.Missing }
        )
    }

    @Test
    fun occupiedSuffixIsNumberedAndNeverReused() {
        val states = mapOf(
            "Documents/report.txt" to RestoreDestinationState.ExistingFile(1),
            "Documents/report (restored).txt" to RestoreDestinationState.ExistingFile(2),
            "Documents/report (restored 2).txt" to RestoreDestinationState.ExistingOther
        )

        assertEquals(
            RestoreDestination.Write("Documents/report (restored 3).txt"),
            chooseRestoreDestination("Documents/report.txt", 3) {
                states[it] ?: RestoreDestinationState.Missing
            }
        )
    }

    @Test
    fun hiddenFileSuffixStaysReadable() {
        assertEquals(
            RestoreDestination.Write("Download/.nomedia (restored)"),
            chooseRestoreDestination("Download/.nomedia", 1) {
                if (it == "Download/.nomedia") {
                    RestoreDestinationState.ExistingFile(2)
                } else {
                    RestoreDestinationState.Missing
                }
            }
        )
    }

    @Test
    fun vaultFilePathComesFromTheIndexOrFromTheEntryName() {
        val index = parseVaultIndex(vaultIndexText(listOf("DCIM/s.jpg")))
        assertEquals("DCIM/s.jpg", vaultFileRestorePath("$BACKUP_VAULT_FOLDER/1", index))
        // Backups without index named the entry after the path, in the vault folder of their time.
        assertEquals("DCIM/s.jpg", vaultFileRestorePath("$BACKUP_VAULT_FOLDER/DCIM/s.jpg", null))
        assertEquals("Docs/t.pdf", vaultFileRestorePath("Tresor/Docs/t.pdf", null))
        // Taking a file out of the vault writes to this path, so it is held to the rules of every entry.
        for (path in listOf("../escape", "/etc/passwd", "Android/data/app/x", "")) {
            assertThrows(IllegalArgumentException::class.java) {
                vaultFileRestorePath("$BACKUP_VAULT_FOLDER/1", mapOf("$BACKUP_VAULT_FOLDER/1" to path))
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            vaultFileRestorePath("$BACKUP_VAULT_FOLDER/Android/data/app/x", null)
        }
    }

    private fun assertRejected(name: String) {
        assertThrows(IllegalArgumentException::class.java) { restoreEntryPath(name) }
    }
}
