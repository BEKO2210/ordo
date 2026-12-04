/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.isSupportedArchive
import me.zhanghai.android.files.provider.content.resolver.Resolver

/**
 * Checks the archive and, for a content URI, copies it into the app cache. The copy runs while
 * [ExtractActivity] is still in the history, which is what keeps the other app's read grant alive.
 */
class ExtractViewModel : ViewModel() {
    sealed class Phase {
        data object Idle : Phase()
        class Copying(val name: String, val copied: Long, val total: Long?) : Phase()
        class Pick(val name: String) : Phase()
        class Failed(val noSpace: Boolean) : Phase()
        data object Cancelled : Phase()
    }

    private val _phase = MutableLiveData<Phase>(Phase.Idle)
    val phase: LiveData<Phase> = _phase

    private var work: Job? = null
    private var started = false
    private var closed = false
    private var handedOff = false
    var pickerLaunched = false
        private set

    @Volatile private var archive: Path? = null
    @Volatile private var cacheFile: File? = null
    @Volatile var displayName: String = "archive"
        private set

    private val openStream = AtomicReference<InputStream?>(null)
    private var lastProgress = 0L

    val archivePath: Path?
        get() = archive

    fun cachePath(): String? = cacheFile?.absolutePath

    fun start(context: Context, intent: Intent) {
        if (started) return
        started = true
        val app = context.applicationContext
        val uri = intent.data
        val mime = intent.type
        work = viewModelScope.launch {
            val outcome = try {
                prepare(app, uri, mime)
            } catch (e: CancellationException) {
                dropCache()
                Phase.Cancelled
            }
            publish(outcome)
            if (outcome is Phase.Cancelled) throw CancellationException()
        }
    }

    /** After a process death the copy is already in the cache and the picker may still be up. */
    fun restore(archivePath: String, cachePath: String?, name: String?, picker: Boolean) {
        if (started) return
        started = true
        archive = Paths.get(archivePath)
        displayName = ExtractOpen.displayName(name)
        pickerLaunched = picker
        cachePath?.let {
            val file = File(it)
            cacheFile = file
            ExtractCopies.hold(file)
        }
        publish(Phase.Pick(displayName))
    }

    fun markPickerLaunched() {
        pickerLaunched = true
    }

    fun cancel() {
        work?.cancel()
        try {
            openStream.getAndSet(null)?.close()
        } catch (e: Exception) {
            // Closing unblocks the copy.
        }
    }

    /** The extract job deletes the copy when it ends. Until then a later start must leave it. */
    fun handOff(): File? {
        handedOff = true
        return cacheFile.also { cacheFile = null }
    }

    fun discard() {
        val file = cacheFile ?: return
        cacheFile = null
        Thread({ ExtractCopies.drop(file) }, "extract-cache").start()
    }

    override fun onCleared() {
        cancel()
        val job = work
        val file = if (handedOff) null else cacheFile.also { cacheFile = null }
        if (file != null) {
            Thread({
                runBlocking { job?.join() }
                ExtractCopies.drop(file)
            }, "extract-cache").start()
        }
        super.onCleared()
    }

    private suspend fun prepare(app: Context, uri: Uri?, mime: String?): Phase {
        if (uri == null || mime?.asMimeTypeOrNull()?.isSupportedArchive != true) {
            return Phase.Failed(false)
        }
        return when (ExtractOpen.kind(uri.scheme)) {
            ExtractKind.FILE -> prepareFile(app, uri.path)
            ExtractKind.CONTENT -> prepareContent(app, uri)
            ExtractKind.REJECT -> Phase.Failed(false)
        }
    }

    private suspend fun prepareFile(app: Context, path: String?): Phase {
        withContext(Dispatchers.IO) { ExtractCopies.deleteStale(cacheDir(app)) }
        val canonical = withContext(Dispatchers.IO) { ExtractOpen.acceptedFile(path) }
            ?: return Phase.Failed(false)
        displayName = ExtractOpen.displayName(File(canonical).name)
        archive = Paths.get(canonical)
        return Phase.Pick(displayName)
    }

    private suspend fun prepareContent(app: Context, uri: Uri): Phase {
        displayName = ExtractOpen.displayName(uri.lastPathSegment)
        publish(Phase.Copying(displayName, 0, null))
        return withContext(Dispatchers.IO) {
            ExtractCopies.deleteStale(cacheDir(app))
            val resolved = runCatching { Resolver.getDisplayName(uri) }.getOrNull()
            val size = runCatching { Resolver.getSize(uri) }.getOrNull()?.takeIf { it > 0L }
            if (!resolved.isNullOrEmpty()) displayName = ExtractOpen.displayName(resolved)
            publish(Phase.Copying(displayName, 0, size))
            val input = try {
                app.contentResolver.openInputStream(uri)
            } catch (e: Exception) {
                null
            } ?: return@withContext Phase.Failed(false)
            openStream.set(input)
            val file = File(cacheDir(app), ExtractOpen.cacheFileName(displayName))
            // Held before the file exists, so a second extract's stale sweep cannot delete it.
            ExtractCopies.hold(file)
            cacheFile = file
            val copying = this
            try {
                input.use {
                    val parent = file.parentFile
                    if (parent?.isDirectory != true && parent?.mkdirs() != true) {
                        cacheFile = null
                        ExtractCopies.drop(file)
                        return@withContext Phase.Failed(false)
                    }
                    val result = ExtractCache.copy(
                        it, file, size,
                        spaceLeft = { file.parentFile?.usableSpace ?: 0L },
                        onProgress = { copied, total -> report(copied, total) },
                        isCancelled = { !copying.isActive }
                    )
                    if (!ExtractCache.retain(result, file)) {
                        cacheFile = null
                        return@withContext when (result) {
                            is CopyResult.NoSpace -> Phase.Failed(true)
                            is CopyResult.Cancelled -> Phase.Cancelled
                            is CopyResult.Done -> Phase.Failed(false)
                        }
                    }
                    archive = Paths.get(file.absolutePath)
                    Phase.Pick(displayName)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                cacheFile?.let { ExtractCopies.drop(it) }
                cacheFile = null
                Phase.Failed(false)
            } finally {
                openStream.compareAndSet(input, null)
            }
        }
    }

    private fun report(copied: Long, total: Long?) {
        val now = SystemClock.elapsedRealtime()
        if (copied != total && now - lastProgress < 100L) return
        lastProgress = now
        val name = displayName
        viewModelScope.launch(Dispatchers.Main.immediate) {
            if (!closed) _phase.value = Phase.Copying(name, copied, total)
        }
    }

    private fun publish(phase: Phase) {
        // Progress is reported from the copy thread. A late Copying must not cover Pick or Failed.
        viewModelScope.launch(Dispatchers.Main.immediate) {
            if (phase !is Phase.Copying) closed = true
            if (closed && phase is Phase.Copying) return@launch
            _phase.value = phase
        }
    }

    private suspend fun dropCache() {
        val file = cacheFile ?: return
        cacheFile = null
        withContext(NonCancellable + Dispatchers.IO) { ExtractCopies.drop(file) }
    }

    /** Internal cache. The external cache dir is readable by other apps. */
    private fun cacheDir(context: Context): File = File(context.cacheDir, ExtractCache.DIRECTORY)
}
