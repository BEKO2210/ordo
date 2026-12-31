/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.defaultSharedPreferences

private const val MIB = 1024 * 1024
private const val MAX_BYTES = 32L * MIB
private const val SIDE = 256

internal data class PdfPreview(val picture: Bitmap, val count: Int)

internal fun pdfPreviewDefault(lowRam: Boolean) = !lowRam
internal fun pdfPreviewBytes(lowRam: Boolean, memoryClass: Int) =
    (if (lowRam) 1 else (memoryClass / 32).coerceIn(2, 8)) * MIB

/** No disk cache. Invalidation and committing a result share a lock, never held over IO or Binder. */
internal class PdfPreviewCache(maxBytes: Int) {
    private data class Entry(val version: PdfVersion, val preview: PdfPreview?)
    private val cache = object : LruCache<String, Entry>(maxBytes) {
        // Count failed documents too: scrolling back should not immediately retry a broken page.
        override fun sizeOf(key: String, value: Entry) = value.preview?.picture?.allocationByteCount ?: 4096
    }
    val bytes get() = cache.size()
    @Volatile var generation = 0L
        private set

    @Synchronized fun clear() {
        generation++
        cache.evictAll()
    }

    @Synchronized fun retain(paths: Set<String>) {
        for (path in cache.snapshot().keys) if (path !in paths) cache.remove(path)
    }

    private fun version(file: File): PdfVersion? {
        if (!file.isPublicPdfFile() || file.length() !in 1..MAX_BYTES) return null
        val stat = runCatching { android.system.Os.stat(file.path) }.getOrNull()
        return PdfVersion(file.length(), file.lastModified(), stat?.let { it.st_dev to it.st_ino })
    }

    fun load(file: File, enabled: Boolean, draw: (PdfVersion) -> PdfPreview): PdfPreview? {
        if (!enabled) return null
        val before = generation
        val version = version(file)
        synchronized(this) {
            if (before != generation) return null
            val old = cache.get(file.path)
            if (old != null && old.version == version) return old.preview
            if (old != null) cache.remove(file.path)
        }
        if (version == null) return null
        val picture = try {
            draw(version)
        } catch (_: OutOfMemoryError) {
            clear()
            return null
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
        if (version(file) != version) return null
        synchronized(this) {
            if (before != generation) return null
            cache.put(file.path, Entry(version, picture))
            return picture
        }
    }
}

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal object PdfPreviews : ComponentCallbacks2 {
    private val manager by lazy { application.getSystemService(ActivityManager::class.java) }
    private val previewsByDefault by lazy { pdfPreviewDefault(manager.isLowRamDevice) }
    val enabled get() = defaultSharedPreferences.getBoolean(
        application.getString(R.string.pref_key_pdf_previews), previewsByDefault
    )

    val viewMode: String get() = defaultSharedPreferences.getString(
        application.getString(R.string.pref_key_pdf_view), null
    ) ?: if (enabled) "grid" else "list"

    private val holder = lazy {
        application.registerComponentCallbacks(this)
        PdfPreviewCache(pdfPreviewBytes(manager.isLowRamDevice, manager.memoryClass))
    }
    val cache get() = holder.value
    fun clear() { if (holder.isInitialized()) cache.clear() }
    fun retain(files: List<PdfFile>) {
        if (holder.isInitialized()) cache.retain(files.mapTo(hashSetOf()) { it.path })
    }
    override fun onLowMemory() = clear()
    override fun onTrimMemory(level: Int) = clear()
    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    private val gate = Mutex()

    /** Called only by attached rows. A queued row is cancellable before it binds a service or opens a descriptor. */
    suspend fun firstPage(path: String): PdfPreview? {
        if (!enabled) return null
        val generation = cache.generation
        return gate.withLock {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val file = File(path)
                cache.load(file, enabled && generation == cache.generation) { version ->
                    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    // Validate the open file as well. A rename may have replaced it since the first check.
                    try {
                        require(descriptor.statSize == version.size && file.isPublicPdfFile())
                        val stat = android.system.Os.fstat(descriptor.fileDescriptor)
                        require(version.fileKey == (stat.st_dev to stat.st_ino))
                    } catch (failure: Throwable) {
                        descriptor.close()
                        throw failure
                    }
                    val client = PdfClient.previews(application)
                    client.open(descriptor).use { pages ->
                        require(!pages.truncated && pages.count <= 5_000)
                        val bitmap = client.render(pages, 0, Color.WHITE) { w, h ->
                            require(w in 1..14_400 && h in 1..14_400 && w.toDouble() / h in 0.05..20.0)
                            PdfPart.whole(pdfRenderSize(w, h, pdfFitWidth(w, h, SIDE, SIDE), SIDE.toLong() * SIDE))
                        }
                        PdfPreview(bitmap, pages.count)
                    }
                }
            }
        }?.takeIf { enabled && generation == cache.generation }
    }
}
