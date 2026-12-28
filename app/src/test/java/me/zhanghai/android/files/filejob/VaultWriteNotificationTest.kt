/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Progress while writing a vault file must not put the vault name in the notification title. */
class VaultWriteNotificationTest {
    @Test
    fun postWriteNotificationUsesAGenericTitleForVaultFiles() {
        val source = File("src/main/java/me/zhanghai/android/files/filejob/FileJobs.kt").readText()
        val body = source.substringAfter("private fun FileJob.postWriteNotification")
            .substringBefore("\nclass RestoreTrashJob")
        assertTrue(body.contains("namesVaultFiles"))
        assertTrue(body.contains("file_job_write_notification_title)"))
        assertFalse(
            Regex("""getString\(\s*R\.string\.file_job_write_notification_title_format""")
                .containsMatchIn(body.substringBefore("} else {"))
        )
    }
}
