/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.ResultReceiver
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import me.zhanghai.android.files.BuildConfig

internal const val PDF_INVALID = -1
internal const val PDF_UNAVAILABLE = -2
internal const val PDF_STOPPED = -3
internal fun pdfTimeout(preview: Boolean) = if (preview) 2_000L else 5_000L

internal interface PdfEngine : Closeable {
    fun open(file: ParcelFileDescriptor): Int
    fun pageSize(index: Int): Pair<Int, Int>
    fun draw(bitmap: Bitmap)
}

internal class AndroidPdfEngine : PdfEngine {
    private var document: PdfRenderer? = null
    private var page: PdfRenderer.Page? = null

    override fun open(file: ParcelFileDescriptor): Int {
        val renderer = PdfRenderer(file)
        document = renderer
        return renderer.pageCount.also { require(it > 0) }
    }

    override fun pageSize(index: Int): Pair<Int, Int> {
        page?.close()
        page = null
        val current = checkNotNull(document).openPage(index)
        page = current
        return current.width to current.height
    }

    override fun draw(bitmap: Bitmap) {
        val current = checkNotNull(page)
        page = null
        current.use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
    }

    override fun close() {
        page?.close()
        page = null
        document?.close()
        document = null
    }
}

// Provisional test values. AS includes the runtime's existing reservations and the two pixel mappings.
internal class PdfLimits(
    private val allowanceBytes: Long = 192L * 1024 * 1024,
    private val rssKiB: Long = 256L * 1024
) {
    fun addressLimit(vmKiB: Long): Long {
        require(vmKiB > 0 && vmKiB <= (Long.MAX_VALUE - allowanceBytes) / 1024)
        return vmKiB * 1024 + allowanceBytes
    }

    fun install(): Boolean {
        val (vm, rss) = pdfMemory("start")
        return !exceeded(rss, 0) && PdfNative.limit(addressLimit(vm))
    }

    fun exceeded(rss: Long, pss: Long) = rss <= 0 || rss > rssKiB || pss > rssKiB
}

internal fun pdfMemory(phase: String): Pair<Long, Long> {
    val status = File("/proc/self/status").readText()
    fun kib(field: String) = status.substringAfter("\n$field:").trimStart().takeWhile(Char::isDigit).toLong()
    val vm = kib("VmSize")
    val rss = kib("VmRSS")
    if (BuildConfig.DEBUG) {
        Log.i("PdfGuard", "$phase pid=${Process.myPid()} t=${SystemClock.elapsedRealtime()} " +
            "VmSize=$vm VmPeak=${kib("VmPeak")} VmRSS=$rss VmHWM=${kib("VmHWM")}")
    }
    return vm to rss
}

internal class PdfWorker(val engine: PdfEngine, private val guarded: () -> Boolean) {
    fun open(file: ParcelFileDescriptor): Int {
        if (!guarded()) {
            file.close()
            return PDF_UNAVAILABLE
        }
        engine.close()
        return try {
            engine.open(file)
        } catch (_: Exception) {
            engine.close()
            file.close()
            PDF_INVALID
        }
    }
}

class PdfService : Service() {
    private val queue = Executors.newSingleThreadExecutor()
    // Sampling (including getPss) must never hold up the deadline.
    private val timers = Executors.newScheduledThreadPool(2)
    private val limits = PdfLimits()
    private val ready by lazy {
        try {
            val isolated = if (Build.VERSION.SDK_INT >= 28) Process.isIsolated()
                else Process.myUid() % 100000 in 99000..99999
            isolated && limits.install()
        } catch (_: Exception) {
            false
        } catch (_: LinkageError) {
            false
        }
    }
    private val worker = PdfWorker(AndroidPdfEngine()) { ready }

    private fun stopProcess() = Process.killProcess(Process.myPid())

    private fun runJob(phase: String, preview: Boolean, reply: ResultReceiver, action: (Bundle) -> Int) {
        queue.execute {
            val deadline = timers.schedule({ stopProcess() }, pdfTimeout(preview), MILLISECONDS)
            val monitor = timers.scheduleWithFixedDelay({
                try {
                    if (limits.exceeded(pdfMemory(phase).second, Debug.getPss())) stopProcess()
                } catch (_: Throwable) {
                    stopProcess()
                }
            }, 50, 50, MILLISECONDS)
            val data = Bundle()
            try {
                if (BuildConfig.DEBUG) pdfMemory("${phase}Begin")
                val result = action(data)
                // A short call can finish between samples with resident allocations still held.
                if (result != PDF_UNAVAILABLE && limits.exceeded(pdfMemory("${phase}End").second, 0)) stopProcess()
                reply.send(result, data)
            } catch (_: LinkageError) {
                reply.send(PDF_UNAVAILABLE, null)
            } catch (_: OutOfMemoryError) {
                stopProcess()
            } catch (_: Exception) {
                reply.send(PDF_INVALID, null)
            } finally {
                monitor.cancel(false)
                deadline.cancel(false)
            }
        }
    }

    private val binder = object : IPdfService.Stub() {
        override fun open(file: ParcelFileDescriptor, preview: Boolean, reply: ResultReceiver) =
            runJob("open", preview, reply) { worker.open(file) }

        override fun pageSize(index: Int, preview: Boolean, reply: ResultReceiver) =
            runJob("size", preview, reply) {
                val (width, height) = worker.engine.pageSize(index)
                it.putInt("height", height)
                width
            }

        override fun draw(pixels: Bundle, width: Int, height: Int, color: Int, preview: Boolean, reply: ResultReceiver) =
            runJob("draw", preview, reply) {
                writePixels(pixels, width, height) { bitmap ->
                    bitmap.eraseColor(color)
                    worker.engine.draw(bitmap)
                }
                1
            }

        override fun release(reply: ResultReceiver) = runJob("release", false, reply) {
            worker.engine.close()
            1
        }

        override fun abort() = stopProcess()
    }

    override fun onBind(intent: Intent) = binder
    override fun onDestroy() {
        super.onDestroy()
        stopProcess()
    }
}
