/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.util.Log
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.UUID
import java8.nio.file.LinkOption
import java8.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.notExists
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.util.stackTraceWithoutMessages

/** Like PartFileJournal, publish a complete record before unlink and leave live jobs alone at startup.
 * The name itself is private. Keep it encrypted even if the vault entry is removed before cleanup. */
internal object VaultTraceJournal {
    private val directory get() = File(application.noBackupFilesDir, "vault-traces")
    private val live = mutableSetOf<File>()

    @Synchronized
    fun record(path: Path, video: Boolean): File {
        val dir = directory
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create vault trace journal")
        val record = File(dir, UUID.randomUUID().toString())
        val temp = File(dir, "${record.name}.new")
        try {
            Vault.store.writeTrace(temp, record.name, path.toJournalString(), video)
            if (!temp.renameTo(record)) throw IOException("Cannot publish vault trace record")
        } finally {
            if (temp.exists()) discard(temp)
        }
        live.add(record)
        return record
    }

    private fun discard(file: File) {
        if (!file.delete() && file.exists()) Log.w("VaultTraces", "Cannot remove vault trace record")
    }

    @Synchronized
    fun finish(records: Collection<File>, cleaned: Boolean) {
        for (record in records) {
            live.remove(record)
            if (cleaned) discard(record)
        }
    }

    fun recover() {
        val records = synchronized(this) {
            val dir = directory
            if (!dir.exists()) return
            val files = dir.listFiles() ?: throw IOException("Cannot list vault trace journal")
            files.filter { it !in live }.also { live.addAll(it) }
        }
        val pending = mutableListOf<File>()
        val batch = DeletedFiles()
        for (record in records) {
            try {
                if (record.name.endsWith(".new")) {
                    finish(listOf(record), true)
                    continue
                }
                val (source, video) = Vault.store.readTrace(record)
                val path = source.toJournalPath()
                when {
                    // Killed before unlink, or a new file under that name. Keep its history.
                    path.exists(LinkOption.NOFOLLOW_LINKS) -> finish(listOf(record), true)
                    path.notExists(LinkOption.NOFOLLOW_LINKS) -> {
                        batch.deleted(path, video)
                        pending.add(record)
                    }
                    else -> throw IOException("Cannot check vault source")
                }
            } catch (e: Exception) {
                finish(listOf(record), false)
                Log.w("VaultTraces", e.stackTraceWithoutMessages())
            }
        }
        if (pending.isNotEmpty()) finish(pending, batch.cleanVaultFiles())
    }
}

/** A slow next copy must not postpone cleanup of the previous one. Only the job thread touches the
 * snapshot. The timer only sees completed moves and a flush waits for any earlier flush to finish. */
internal class VaultTraceBatch : Closeable {
    private var batch = DeletedFiles()
    private val records = mutableListOf<File>()
    private var timer: Job? = null

    fun move(path: Path, traces: VaultTraces, delete: () -> Unit) {
        val record = VaultTraceJournal.record(path, traces.video)
        var deleted = false
        try {
            delete()
            deleted = true
        } finally {
            when {
                deleted -> moved(record) { traces.remove(it) }
                // A failed delete can have lost just the reply. Never run side-file operations on a failed move.
                path.notExists(LinkOption.NOFOLLOW_LINKS) -> moved(record) { it.deleted(path, traces.video) }
                else -> VaultTraceJournal.finish(listOf(record), path.exists(LinkOption.NOFOLLOW_LINKS))
            }
        }
    }

    @Synchronized
    private fun moved(record: File, collect: (DeletedFiles) -> Unit) {
        collect(batch)
        records.add(record)
        if (records.size == LIMIT) {
            flush()
        } else if (records.size == 1) {
            val current = batch
            timer = CoroutineScope(Dispatchers.IO).launch {
                delay(2_000)
                synchronized(this@VaultTraceBatch) {
                    if (current === batch) flush()
                }
            }
        }
    }

    @Synchronized
    fun flush() {
        if (records.isEmpty()) return
        timer?.cancel()
        timer = null
        VaultTraceJournal.finish(records, batch.cleanVaultFiles())
        records.clear()
        batch = DeletedFiles()
    }

    override fun close() = flush()

    private companion object {
        const val LIMIT = 20
    }
}
