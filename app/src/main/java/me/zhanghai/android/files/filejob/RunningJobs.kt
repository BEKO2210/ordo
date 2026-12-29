/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString

/**
 * The copies and moves that are running, one file each. A process that is killed (by the system, an update, an empty
 * battery) leaves its files behind, and the next start tells the user, who else takes the half copy for a whole one.
 */
internal class RunningJobs(private val directory: File) {
    fun started(id: Int, targetDirectory: Path) {
        try {
            directory.mkdirs()
            File(directory, id.toString()).writeText(targetDirectory.toJournalString())
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    // No names and no success count. A kill between unlink and recording its result
    // cannot be distinguished from a kill just before unlink.
    fun deleting(id: Int) {
        try {
            directory.mkdirs()
            FileOutputStream(File(directory, "delete-$id")).use { it.fd.sync() }
        } catch (e: IOException) {
            // The cleanup itself may be what makes space for a marker again.
            e.printStackTrace()
        }
    }

    fun deletionReported(id: Int) {
        File(directory, "delete-$id").delete()
    }

    fun takeInterruptedDeletion(startedAt: Long): Boolean {
        val records = directory.listFiles { file ->
            file.name.startsWith("delete-") && file.lastModified() < startedAt
        }.orEmpty()
        records.forEach { it.delete() }
        return records.isNotEmpty()
    }

    fun ended(id: Int) {
        File(directory, id.toString()).delete()
    }

    /** The target folders of the jobs that were cut off before [startedAt], when this process began. Told only once. */
    fun takeInterrupted(startedAt: Long): List<Path> =
        directory.listFiles { file ->
            !file.name.startsWith("delete-") && file.lastModified() < startedAt
        }.orEmpty().mapNotNull { file ->
            val target = runCatching { file.readText().toJournalPath() }.getOrNull()
            file.delete()
            target
        }.distinct()
}

internal val runningJobs: RunningJobs
    get() = RunningJobs(File(application.noBackupFilesDir, "running-jobs"))
