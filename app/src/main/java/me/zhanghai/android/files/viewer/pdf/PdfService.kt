/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.ResultReceiver
import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.MILLISECONDS
import me.zhanghai.android.files.BuildConfig

internal const val PDF_INVALID = -1
internal const val PDF_UNAVAILABLE = -2
internal const val PDF_STOPPED = -3
internal const val PDF_PASSWORD = -4
internal fun pdfTimeout(preview: Boolean) = if (preview) 2_000L else 5_000L

internal interface PdfEngine : Closeable {
    val count: Int
    fun open(file: ParcelFileDescriptor, password: ByteArray?): Int
    fun pageSize(index: Int): Pair<Int, Int>
    /** Of the page measured last, see [PdfPageLink.read]; how many. */
    fun links(out: ByteBuffer): Int
    /** RGBA; the page measured last. */
    fun draw(pixels: ByteBuffer, part: PdfPart, color: Int)
    /** Four bytes for each page, see [PdfPages.shapes]. */
    fun sizes(out: ByteBuffer)
    /** See [PdfHeading.read]; how many. */
    fun outline(out: ByteBuffer): Int
    /** Fills [PDF_TEXT_BYTES], see [PdfText.read]; the number of characters. */
    fun text(index: Int, out: ByteBuffer): Int
}

internal class PdfWorker(val engine: PdfEngine, private val guard: (Int) -> PdfLimits?) {
    private var budget = 0

    fun run(bytes: Int, file: ParcelFileDescriptor?, action: (PdfLimits) -> Int): Int {
        // What a drawn page took is not all given back: measuring the next one with the small budget stopped the
        // process on every second page.
        budget = maxOf(budget, bytes)
        val limits = guard(budget)
        if (limits == null) {
            file?.close()
            return PDF_UNAVAILABLE
        }
        return action(limits)
    }

    fun open(file: ParcelFileDescriptor, password: ByteArray?): Int {
        engine.close()
        return try {
            engine.open(file, password)
        } catch (e: Exception) {
            engine.close()
            file.close()
            if (e is PdfPasswordNeeded) PDF_PASSWORD else PDF_INVALID
        }
    }
}

class PdfService : Service() {
    private val queue = Executors.newSingleThreadExecutor()
    // Sampling must never hold up the deadline.
    private val timers = Executors.newScheduledThreadPool(2)
    private val start by lazy {
        try {
            val isolated = if (Build.VERSION.SDK_INT >= 28) Process.isIsolated()
                else Process.myUid() % 100000 in 99000..99999
            if (!isolated) null else pdfMemory("start").takeIf {
                PdfNative.limit(it.vmKiB * 1024 + PDF_MAX_AS_BYTES, install = true)
            }
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }
    }
    private val worker = PdfWorker(PdfiumEngine()) { bytes ->
        start?.let { PdfLimits(it, bytes) }?.takeIf {
            PdfNative.limit(it.addressLimit, install = false)
        }
    }

    private fun stopProcess() = Process.killProcess(Process.myPid())

    private fun runJob(
        phase: String, preview: Boolean, reply: ResultReceiver,
        file: ParcelFileDescriptor? = null, bytes: Int = 0, action: (Bundle) -> Int
    ) {
        queue.execute {
            val deadline = timers.schedule({ stopProcess() }, pdfTimeout(preview), MILLISECONDS)
            try {
                val data = Bundle()
                val result = worker.run(bytes, file) { limits ->
                    if (BuildConfig.DEBUG && phase == "draw") {
                        Log.i("PdfGuard", "draw bytes=$bytes rssKiB=${limits.rssGrowthKiB} " +
                            "asBytes=${limits.addressLimit}")
                    }
                    fun checkMemory(label: String) {
                        try {
                            if (limits.exceeded(pdfMemory(label))) stopProcess()
                        } catch (_: Throwable) {
                            stopProcess()
                        }
                    }
                    checkMemory("${phase}Begin")
                    // A late sample from size must never apply its smaller budget to draw.
                    var active = true
                    val monitor = timers.scheduleWithFixedDelay({
                        synchronized(limits) { if (active) checkMemory(phase) }
                    }, 50, 50, MILLISECONDS)
                    try {
                        action(data)
                    } finally {
                        monitor.cancel(false)
                        synchronized(limits) { active = false }
                        // Also check short calls that finish between samples.
                        checkMemory("${phase}End")
                    }
                }
                reply.send(result, data)
            } catch (_: LinkageError) {
                reply.send(PDF_UNAVAILABLE, null)
            } catch (_: OutOfMemoryError) {
                stopProcess()
            } catch (_: Exception) {
                reply.send(PDF_INVALID, null)
            } finally {
                deadline.cancel(false)
            }
        }
    }

    private val binder = object : IPdfService.Stub() {
        override fun open(file: ParcelFileDescriptor, password: ByteArray?, preview: Boolean, reply: ResultReceiver) =
            runJob("open", preview, reply, file) { worker.open(file, password) }

        override fun pageSize(index: Int, preview: Boolean, reply: ResultReceiver) =
            runJob("size", preview, reply) { data ->
                val (width, height) = worker.engine.pageSize(index)
                data.putInt("height", height)
                width
            }

        override fun links(memory: Bundle, reply: ResultReceiver) = runJob("links", false, reply) {
            writeShared(memory, PDF_LINK_BYTES) { worker.engine.links(it) } + 1
        }

        override fun draw(
            pixels: Bundle, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int, color: Int,
            preview: Boolean, reply: ResultReceiver
        ) =
            runJob("draw", preview, reply, bytes = pixelBytes(width, height)) {
                writeShared(pixels, pixelBytes(width, height)) { worker.engine.draw(it, PdfPart(width, height, x, y, fullWidth, fullHeight), color) }
                1
            }

        override fun sizes(memory: Bundle, reply: ResultReceiver) = runJob("sizes", false, reply) {
            writeShared(memory, worker.engine.count * 4) { worker.engine.sizes(it) }
            1
        }

        override fun outline(memory: Bundle, reply: ResultReceiver) = runJob("outline", false, reply) {
            writeShared(memory, PDF_TEXT_BYTES) { worker.engine.outline(it) } + 1
        }

        override fun text(index: Int, memory: Bundle, reply: ResultReceiver) = runJob("text", false, reply) {
            writeShared(memory, PDF_TEXT_BYTES) { worker.engine.text(index, it) } + 1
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
