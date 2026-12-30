/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.system.ErrnoException
import android.system.OsConstants
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.common.SMBRuntimeException
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileJobMessagesTest : FileJobTestBase() {
    private fun reason(errno: Int) = IOException(ErrnoException("write", errno)).userMessageRes()

    @Test
    fun noMessageNamesAClass() {
        assertEquals(R.string.file_job_reason_read_only, UnsupportedOperationException("WRITE").userMessageRes())
        assertEquals("Odd", IllegalStateException("Odd").toUserMessage(org.robolectric.RuntimeEnvironment.getApplication()))
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        assertEquals(app.getString(R.string.file_job_reason_unknown), IllegalStateException().toUserMessage(app))
    }

    @Test
    fun theUsualTroublesHaveWords() {
        assertEquals(R.string.file_job_reason_full, reason(OsConstants.ENOSPC))
        assertEquals(R.string.file_job_reason_full, IOException("write failed: ENOSPC (No space left)").userMessageRes())
        assertEquals(R.string.file_job_reason_full, IOException("No space left on device").userMessageRes())
        assertEquals(R.string.file_job_reason_too_big, reason(OsConstants.EFBIG))
        assertEquals(R.string.file_job_reason_drive, reason(OsConstants.EIO))
        assertEquals(R.string.file_job_reason_access, AccessDeniedException("a").userMessageRes())
        assertEquals(R.string.file_job_reason_gone, NoSuchFileException("a").userMessageRes())
        assertEquals(R.string.file_job_reason_name, InvalidFileNameException("a").userMessageRes())
        assertEquals(R.string.file_job_reason_in_use, FileInUseException("a").userMessageRes())
        assertEquals(R.string.file_job_reason_connection, IOException(ConnectException()).userMessageRes())
        // A bookmark or a running job on a server that was removed from the storages (#620).
        for (text in listOf("No password found for u@nas", "No authentication found for u@nas")) {
            assertEquals(R.string.file_job_reason_server_removed, IOException(IOException(text)).userMessageRes())
        }
        val fullShare = SMBApiException(NtStatus.STATUS_DISK_FULL.value, SMB2MessageCommandCode.SMB2_WRITE, null)
        assertEquals(R.string.file_job_reason_full, IOException(fullShare).userMessageRes())
        // sshj, smbj and OkHttp.
        for (e in listOf(
            net.schmizz.sshj.transport.TransportException("Broken transport; encountered EOF"),
            SMBRuntimeException(TransportException("EOF while reading packet")),
            SMBRuntimeException("DiskShare has already been closed"), ProtocolException("unexpected end of stream"),
            SMBRuntimeException("STATUS_NETWORK_NAME_DELETED (0xc00000c9): Create failed")
        )) {
            assertEquals(R.string.file_job_reason_connection, IOException(e).userMessageRes())
        }
        assertNull(IOException("something else").userMessageRes())
    }

    @Test
    fun namesChangeOnlyWhereTheyMust() {
        assertEquals("Notiz 12_30.txt", adaptFileName("Notiz 12:30.txt"))
        assertEquals("a_b_c_d_e_f_g_h", adaptFileName("a\"b*c<d>e?f\\g|h"))
        assertNull(adaptFileName("Größe (1) – 日本.txt"))
    }

    @Test
    fun spaceIsOnlyShortWhenItIsKnown() {
        assertEquals(7L, missingSpace(12, 5))
        assertNull(missingSpace(5, 5))
        assertNull(missingSpace(12, 0))
    }

    @Test
    fun aJobThatWasCutOffIsToldOnce() {
        val jobs = RunningJobs(File(folder.root, "running"))
        val now = System.currentTimeMillis()
        jobs.started(1, Paths.get("/storage/emulated/0/Ziel"))
        jobs.started(2, Paths.get("/storage/emulated/0/Fertig"))
        jobs.ended(2)

        // Of this process: still running.
        assertTrue(jobs.takeInterrupted(now - 60_000).isEmpty())
        assertEquals(listOf("Ziel"), jobs.takeInterrupted(now + 60_000).map { it.fileName.toString() })
        assertTrue(jobs.takeInterrupted(now + 60_000).isEmpty())
    }

    @Test
    fun skippedFilesAreNamedAtTheEnd() {
        val source = dir("source")
        file("a.txt", "new", source)
        file("b.txt", "new", source)
        val target = dir("target")
        file("a.txt", "old", target)
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.SKIP) }
        val job = CopyFileJob(source.listFiles()!!.map { it.path() }, target.path())

        job.runJob(prompts)

        assertEquals("1 file copied. 1 skipped.", job.summary())
        assertEquals(mapOf("a.txt" to "old", "b.txt" to "new"), tree(target))
    }

    @Test
    fun cleanupWarningAlsoCoversACompletedJobWithAnUnseenResult() {
        val starts = mapOf(
            "en" to "Ordo closed before it could show the result of the cleanup.",
            "de" to "Ordo wurde beendet, bevor das Ergebnis des Aufräumens zu sehen war.",
            "zh-CN" to "Ordo 关闭前未能显示清理结果。",
            "zh-TW" to "Ordo 關閉前未能顯示清理結果。",
            "ja" to "クリーンアップの結果を表示する前に Ordo が終了しました。",
            "hi" to "सफ़ाई का नतीजा दिखाने से पहले Ordo बंद हो गया।",
            "id" to "Ordo ditutup sebelum sempat menampilkan hasil pembersihan.",
            "es" to "Ordo se cerró antes de mostrar el resultado de la limpieza.",
            "ru" to "Ordo закрылся до того, как удалось показать результат очистки.",
            "fr" to "Ordo s’est fermé avant de pouvoir afficher le résultat du nettoyage.",
            "bn" to "পরিষ্কারের ফলাফল দেখানোর আগেই Ordo বন্ধ হয়ে গেছে।",
            "pt" to "O Ordo foi fechado antes de mostrar o resultado da limpeza."
        )
        val app = controller.get()
        for ((language, start) in starts) {
            val config = android.content.res.Configuration(app.resources.configuration)
            config.setLocale(java.util.Locale.forLanguageTag(language))
            val text = app.createConfigurationContext(config).getString(R.string.analysis_interrupted_deletion)
            assertTrue("$language: $text", text.startsWith(start) && text.length > start.length)
        }
    }

    @Test
    fun interruptedDeletionIsNotAnInterruptedCopyAndOnlyUnreportedJobsLeaveAWarning() {
        val directory = File(folder.root, "running")
        val now = System.currentTimeMillis()
        val jobs = RunningJobs(directory)
        jobs.deleting(1)
        jobs.deleting(2)
        jobs.deletionReported(2)
        assertEquals(1, directory.list()!!.size)
        val next = RunningJobs(directory)
        assertTrue(!next.takeInterruptedDeletion(now - 60_000))
        assertTrue(next.takeInterrupted(now + 60_000).isEmpty())
        assertTrue(next.takeInterruptedDeletion(now + 60_000))
        assertTrue(!next.takeInterruptedDeletion(now + 60_000))
    }
}
