/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import android.util.Base64
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.atomic.AtomicInteger

// Remains off until the limits and recovery have been measured on devices.
internal const val PDF_PREVIEWS = false

internal class PdfInvalid : IOException()
internal class PdfUnavailable : IOException()
internal class PdfStopped : IOException()

internal fun pdfKey(uri: String, size: Long, modified: Long): String =
    Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(
        "$uri|$size|$modified".toByteArray()
    ), Base64.NO_WRAP)

internal class PdfMarks(context: Context) {
    private val prefs = context.getSharedPreferences("pdf_failures", Context.MODE_PRIVATE)

    fun blocked(key: String) = prefs.contains(key)

    // Serialized by PdfClient. Persist before handing off, so even process death leaves a marker.
    // Success on a neighbouring page must never clear a previous failure.
    fun <T> run(key: String?, action: () -> T): T {
        if (key == null || blocked(key)) return action()
        if (!prefs.edit().putBoolean(key, true).commit()) throw PdfUnavailable()
        return action().also { prefs.edit().remove(key).apply() }
    }
}

internal interface PdfLink : Closeable {
    val remote: IPdfService
    var died: () -> Unit
}

private class Binding(private val context: Context) : PdfLink, ServiceConnection, IBinder.DeathRecipient {
    private val connected = CountDownLatch(1)
    @Volatile private var binder: IBinder? = null
    @Volatile override var died: () -> Unit = {}
    override val remote: IPdfService

    init {
        // Verify the legacy descriptor accessor and native mapping before handing a document over.
        if (Build.VERSION.SDK_INT < 27) {
            try {
                readPixels(1, 1) {}.recycle()
            } catch (_: LinkageError) {
                throw PdfUnavailable()
            }
        }
        try {
            if (!bind()) throw PdfUnavailable()
            if (!connected.await(5_000, MILLISECONDS)) throw PdfUnavailable()
            val service = binder ?: throw PdfUnavailable()
            service.linkToDeath(this, 0)
            remote = IPdfService.Stub.asInterface(service)
        } catch (_: Exception) {
            runCatching { close() }
            throw PdfUnavailable()
        }
    }

    // A name of its own each time: Android delays the restart of a service that was just stopped, and the next, healthy
    // document would wait for that.
    private fun bind(): Boolean {
        val intent = Intent(context, PdfService::class.java)
        return if (Build.VERSION.SDK_INT >= 29) {
            context.bindIsolatedService(
                intent, Context.BIND_AUTO_CREATE, "r${readers.incrementAndGet()}", context.mainExecutor, this
            )
        } else {
            context.bindService(intent, this, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        binder = service
        connected.countDown()
    }

    override fun binderDied() {
        connected.countDown()
        died()
    }

    override fun onServiceDisconnected(name: ComponentName) = binderDied()
    override fun onNullBinding(name: ComponentName) = binderDied()
    override fun onBindingDied(name: ComponentName) = binderDied()

    override fun close() {
        runCatching { binder?.unlinkToDeath(this, 0) }
        context.unbindService(this)
    }

    companion object {
        private val readers = AtomicInteger()
    }
}

// Only IO workers take this lock. The Binder callbacks never wait for the worker they wake up.
internal class PdfClient(
    private val marks: PdfMarks,
    private val timeoutMs: Long = pdfTimeout(false) + 500,
    private val connect: () -> PdfLink
) {
    private var link: PdfLink? = null
    private var current: PdfPages? = null
    private val viewers = mutableSetOf<PdfPages>()
    private var idle: ScheduledFuture<*>? = null

    private fun disconnect(abort: Boolean) {
        val old = link
        link = null
        current = null
        if (abort) runCatching { old?.remote?.abort() }
        runCatching { old?.close() }
    }

    private fun request(preview: Boolean, send: IPdfService.(ResultReceiver) -> Unit): Pair<Int, Int> {
        val service = link ?: try {
            connect().also { link = it }
        } catch (_: Exception) {
            throw PdfUnavailable()
        }
        val result = ArrayBlockingQueue<Pair<Int, Int>>(1)
        val reply = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                result.offer(resultCode to (resultData?.getInt("height") ?: 0))
            }
        }
        service.died = { result.offer(PDF_STOPPED to 0) }
        val answer = try {
            service.remote.send(reply)
            result.poll(if (preview) pdfTimeout(true) + 500 else timeoutMs, MILLISECONDS)
        } catch (_: Exception) {
            null
        } finally {
            service.died = {}
        }
        return when (answer?.first) {
            PDF_INVALID -> throw PdfInvalid()
            PDF_UNAVAILABLE -> { disconnect(false); throw PdfUnavailable() }
            PDF_STOPPED, null -> { disconnect(true); throw PdfStopped() }
            else -> answer.also { if (it.first <= 0) throw PdfInvalid() }
        }
    }

    private fun scheduleIdle() {
        if (viewers.isEmpty() && link != null) {
            idle?.cancel(false)
            idle = timer.schedule({
                synchronized(this) { if (viewers.isEmpty()) disconnect(false) }
            }, 10_000, MILLISECONDS)
        }
    }

    private fun select(pages: PdfPages, preview: Boolean): Int {
        if (link?.remote?.asBinder()?.isBinderAlive == false) disconnect(false)
        if (current === pages) return pages.count
        current = null
        val count = request(preview) { open(pages.file, preview, it) }.first
        current = pages
        return count
    }

    @Synchronized
    fun open(file: ParcelFileDescriptor, key: String?): PdfPages {
        val pages = PdfPages(this, file, key)
        try {
            pages.count = marks.run(key) { select(pages, false) }
            viewers += pages
            return pages
        } catch (e: Throwable) {
            file.close()
            scheduleIdle()
            throw e
        }
    }

    @Synchronized
    fun render(
        pages: PdfPages, index: Int, preview: Boolean, color: Int,
        size: (Int, Int) -> Pair<Int, Int>
    ): Bitmap = marks.run(pages.key) {
        select(pages, preview)
        val (w, h) = request(preview) { pageSize(index, preview, it) }
        require(w > 0 && h > 0)
        val (width, height) = size(w, h)
        readPixels(width, height) { pixels ->
            request(preview) { draw(pixels, width, height, color, preview, it) }
        }
    }

    /** Without a mark: those are for previews, which only draw. */
    @Synchronized
    fun text(pages: PdfPages, index: Int): PdfText {
        select(pages, false)
        var count = 0
        return readShared(PDF_TEXT_BYTES, { memory -> count = request(false) { text(index, memory, it) }.first - 1 }) {
            PdfText.read(count, it)
        }
    }

    @Synchronized
    fun preview(
        key: String, index: Int, color: Int, input: () -> ParcelFileDescriptor,
        size: (Int, Int) -> Pair<Int, Int>
    ): Bitmap? {
        if (marks.blocked(key)) return null
        if (viewers.isNotEmpty()) {
            val pages = current?.takeIf { it.key == key } ?: return null
            return render(pages, index, true, color, size)
        }
        return PdfPages(this, input(), key).use { render(it, index, true, color, size) }
    }

    @Synchronized
    fun close(pages: PdfPages) {
        viewers.remove(pages)
        if (current === pages) {
            current = null
            try {
                request(false) { release(it) }
            } catch (_: Exception) {
                disconnect(true)
            }
        }
        scheduleIdle()
    }

    companion object {
        private val timer = Executors.newSingleThreadScheduledExecutor()
        private var instance: PdfClient? = null

        @Synchronized
        fun get(context: Context): PdfClient {
            val app = context.applicationContext
            return instance ?: PdfClient(PdfMarks(app)) { Binding(app) }.also { instance = it }
        }
    }
}
