/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.os.Environment
import android.util.Log
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java8.nio.file.LinkOption
import java8.nio.file.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.editor.image.MAX_RECIPE_FILE_BYTES
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.isDirectory
import me.zhanghai.android.files.provider.common.notExists
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.stackTraceWithoutMessages
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import org.json.JSONObject

/** Like PartFileJournal, publish a complete record before unlink and leave live jobs alone at startup.
 * The name itself is private. Keep it encrypted even if the vault entry is removed before cleanup. */
internal object VaultTraceJournal {
    private val directory get() = File(application.noBackupFilesDir, "vault-traces")
    private val live = mutableSetOf<File>()

    @Synchronized
    fun record(path: Path, traces: VaultTraces): File {
        val dir = directory
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create vault trace journal")
        val record = File(dir, UUID.randomUUID().toString())
        val temp = File(dir, "${record.name}.new")
        try {
            // toJournalString is one line, even for names containing line breaks. Keep the
            // original single-line format unless unlinking the picture also removes recipes.
            val source = path.toJournalString()
            val payload = if (traces.pendingEdits.isEmpty()) source else "$source\n${JSONObject(traces.pendingEdits)}"
            Vault.store.writeTrace(temp, record.name, payload, traces.video)
            if (!temp.renameTo(record)) throw IOException("Cannot publish vault trace record")
            LinuxCopyMove.syncDirectoryOf(record.path)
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

    // ENOENT can also mean the card is out. Even the mount point itself can remain as an empty directory.
    private fun sourceAvailable(path: Path): Boolean {
        if (!path.isLinuxPath) return true
        val parent = path.parent ?: return false
        if (!parent.isDirectory(LinkOption.NOFOLLOW_LINKS)) return false
        if (!parent.toString().startsWith("/storage/")) return true
        return Environment.getExternalStorageState(parent.toFile()) == Environment.MEDIA_MOUNTED
    }

    // A kill between unlinking the picture and its recipes must not strand a readable sidecar.
    // A replacement picture or a changed recipe belongs to someone else.
    private fun recoverEdits(path: Path, edits: JSONObject): Boolean {
        for (name in edits.keys()) {
            val file = File(name)
            val attributes = try {
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                if (!sourceAvailable(path)) return false
                continue
            }
            if (!attributes.isRegularFile || attributes.size() > MAX_RECIPE_FILE_BYTES) continue
            val before = DuplicateStamp.read(file) ?: throw IOException("Cannot check recipe")
            if (ImageFileUnits.store.contentHash(file.toPath()) != edits.getString(name)) continue
            ImageFileUnits.withCheckedNames {
                if (!sourceAvailable(path)) return false
                if (!path.notExists(LinkOption.NOFOLLOW_LINKS)) throw IOException("Cannot confirm missing picture")
                if (DuplicateStamp.read(file) == before) {
                    val recipe = java8.nio.file.Paths.get(name)
                    if (VolumeAccess.volumeOf(recipe) == null) Files.delete(file.toPath())
                    else java8.nio.file.Files.delete(VolumeAccess.writablePath(recipe))
                    EditRecipeStore.invalidateLookup()
                }
            }
        }
        return true
    }

    fun recover() {
        val records = synchronized(this) {
            val dir = directory
            if (!dir.exists()) return
            val files = dir.listFiles() ?: throw IOException("Cannot list vault trace journal")
            files.filter { it !in live }.also { live.addAll(it) }
        }
        val pending = mutableListOf<File>()
        val retry = mutableListOf<File>()
        val batch = DeletedFiles()
        for (record in records) {
            try {
                if (record.name.endsWith(".new")) {
                    finish(listOf(record), true)
                    continue
                }
                val (source, video) = Vault.store.readTrace(record)
                val path = source.substringBefore('\n').toJournalPath()
                when {
                    !sourceAvailable(path) -> retry.add(record)
                    // Killed before unlink, or a new file under that name. Keep its history.
                    path.exists(LinkOption.NOFOLLOW_LINKS) -> finish(listOf(record), true)
                    path.notExists(LinkOption.NOFOLLOW_LINKS) -> {
                        if ('\n' in source && !recoverEdits(path, JSONObject(source.substringAfter('\n')))) {
                            retry.add(record)
                            continue
                        }
                        batch.vaulted(path, video)
                        pending.add(record)
                    }
                    else -> throw IOException("Cannot check vault source")
                }
            } catch (e: Exception) {
                retry.add(record)
                Log.w("VaultTraces", e.stackTraceWithoutMessages())
            }
        }
        finish(pending, batch.cleanVaultFiles())
        finish(retry, false)
    }
}

/** A slow next copy must not postpone cleanup of the previous one. Only the job thread touches the
 * snapshot. The timer only sees completed moves and a flush waits for any earlier flush to finish. */
internal class VaultTraceBatch(
    private val timerDispatcher: CoroutineDispatcher = Dispatchers.IO
) : Closeable {
    private var batch = DeletedFiles()
    private val records = mutableListOf<File>()
    private val retry = mutableListOf<File>()
    private var timer: Job? = null
    private var sinceBoundary = 0

    // The job records the move under the source locks, after checking the picture and its edit.
    // Wait for earlier batches and clean up only after releasing both locks.
    fun move(path: Path, traces: VaultTraces, delete: (record: () -> Unit) -> Unit) {
        var record: File? = null
        var deleted = false
        TextEditorActivity.prepareVaultMove(path, traces.notIts)
        try {
            delete { record = VaultTraceJournal.record(path, traces) }
            deleted = true
        } finally {
            val gone = deleted || record != null && path.notExists(LinkOption.NOFOLLOW_LINKS)
            TextEditorActivity.finishVaultMove(path, gone)
            record?.let { file ->
                val retryEdits = traces.pendingEdits.isNotEmpty()
                when {
                    deleted -> moved(file, retryEdits) { traces.remove(it) }
                    // A server can lose the reply even though the file is gone.
                    gone -> moved(file, retryEdits) { it.vaulted(path, traces.video) }
                    else -> VaultTraceJournal.finish(listOf(file), path.exists(LinkOption.NOFOLLOW_LINKS))
                }
            }
        }
    }

    @Synchronized
    private fun moved(record: File, retryEdits: Boolean, collect: (DeletedFiles) -> Unit) {
        collect(batch)
        if (retryEdits) retry.add(record) else records.add(record)
        // An intermediate flush must not postpone the next 20-file boundary.
        if (++sinceBoundary == LIMIT) {
            sinceBoundary = 0
            flush()
        } else if (records.size + retry.size == 1) {
            val current = batch
            timer = CoroutineScope(timerDispatcher).launch {
                delay(2_000)
                synchronized(this@VaultTraceBatch) {
                    if (current === batch) flush()
                }
            }
        }
    }

    @Synchronized
    fun flush() {
        if (records.isEmpty() && retry.isEmpty()) return
        timer?.cancel()
        timer = null
        VaultTraceJournal.finish(records, batch.cleanVaultFiles())
        VaultTraceJournal.finish(retry, false)
        records.clear()
        retry.clear()
        batch = DeletedFiles()
    }

    override fun close() = flush()

    private companion object {
        const val LIMIT = 20
    }
}
