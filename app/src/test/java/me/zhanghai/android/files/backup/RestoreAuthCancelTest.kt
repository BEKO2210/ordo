/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back at the unlock prompt must not start a restore by itself. */
class RestoreAuthCancelTest {
    private val fragment =
        File("src/main/java/me/zhanghai/android/files/backup/BackupFragment.kt").readText()

    @Test
    fun authenticationErrorOffersRestoreWithoutVaultInsteadOfStartingIt() {
        val body = fragment.substringAfter("override fun onAuthenticationError")
            .substringBefore("private fun dressPageParts")
        assertTrue(body.contains("offerRestoreWithoutVault"))
        assertFalse(
            Regex("""startRestore\(\s*preview\s*,\s*false\s*\)""")
                .containsMatchIn(body.substringBefore("fun offerRestoreWithoutVault"))
        )
        assertTrue(fragment.contains("R.string.restore_without_vault_action"))
    }

    @Test
    fun restoreConfirmDisablesTheButtonAndGuardsAgainstASecondStart() {
        val preview = fragment.substringAfter("is BackupStatus.RestorePreview ->")
            .substringBefore("is BackupStatus.RestoreRunning")
        assertTrue(preview.contains("it.isEnabled = false"))
        assertTrue(
            fragment.contains("if (BackupStatusLiveData.value !is BackupStatus.RestorePreview) return")
        )
    }
}
