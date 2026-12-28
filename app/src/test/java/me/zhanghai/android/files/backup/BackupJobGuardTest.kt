/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupJobGuardTest {
    @Test
    fun screenShowsOnlyTheSameJob() {
        assertTrue(screenStillShowsJob(7, 7))
        assertFalse(screenStillShowsJob(8, 7))
        assertFalse(screenStillShowsJob(null, 7))
    }

    @Test
    fun backupScreenIsSecureLikeTheVault() {
        for (name in listOf("backup/BackupActivity.kt", "vault/VaultActivity.kt")) {
            val activity = File("src/main/java/me/zhanghai/android/files/$name").readText()
            val secure = activity.substringAfter("if (!BuildConfig.DEBUG) {").substringBefore("}")
            assertTrue(name, secure.contains("window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
        }
    }

    @Test
    fun restorePasswordDialogSetsSecureOnItsOwnWindow() {
        val fragment = File("src/main/java/me/zhanghai/android/files/backup/BackupFragment.kt").readText()
        val dialog = fragment.substringAfter("private fun showRestorePasswordDialog").substringBefore("private fun offerRestoreWithoutVault")
        assertTrue(dialog.contains("dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)"))
    }
}
