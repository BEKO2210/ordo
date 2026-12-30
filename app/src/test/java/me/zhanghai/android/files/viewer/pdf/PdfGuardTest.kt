/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import android.os.SharedMemory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PdfGuardTest {
    @get:Rule val folder = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val key = pdfKey("file:///private.pdf", 42, 123)
    private fun input() = ParcelFileDescriptor.open(folder.newFile(), ParcelFileDescriptor.MODE_READ_ONLY)

    @Test fun interruptedDrawSurvivesRestartButNotAChangedFile() {
        val marks = PdfMarks(context)
        marks.run(key) {
            assertTrue(PdfMarks(context).blocked(key))
            assertFalse(marks.blocked(pdfKey("file:///private.pdf", 43, 123)))
            assertFalse(marks.blocked(pdfKey("file:///private.pdf", 42, 124)))
            assertFalse(key.contains("private"))
        }
        assertFalse(marks.blocked(key))
        assertThrows(IllegalStateException::class.java) { marks.run(key) { error("died") } }
        marks.run(key) { /* a different page succeeded */ }
        assertTrue(PdfMarks(context).blocked(key))
    }

    @Test fun passwordIsAnOrdinaryErrorAndOnlyBlocksAutomaticOpens() {
        val fake = FakePdfLink()
        fake.onOpen = { it.send(PDF_INVALID, null) }
        val client = PdfClient(PdfMarks(context)) { fake }
        assertThrows(PdfInvalid::class.java) { client.open(input(), key) }
        assertTrue(PdfMarks(context).blocked(key))
        assertNull(client.preview(key, 0, 0, { error("should not open") }) { _, _ -> 1 to 1 })
        fake.onOpen = { it.send(3, null) }
        client.open(input(), key).use { assertEquals(3, it.count) }
    }

    @Test fun deathOrTimeoutDropsBindingAndNextGoodFileCanOpen() {
        for (death in listOf(true, false)) {
            var fake = FakePdfLink()
            val old = fake
            fake.onOpen = { if (death) old.died() }
            val client = PdfClient(PdfMarks(context), 80) { fake }
            assertThrows(PdfStopped::class.java) { client.open(input(), key) }
            assertTrue(old.closed)
            assertTrue(old.aborted)
            fake = FakePdfLink()
            client.open(input(), "good").use { assertEquals(2, it.count) }
        }
    }

    @Test fun otherPreviewsNeverOpenAndOnlyOneViewerRunsAtATime() {
        val fake = FakePdfLink()
        val client = PdfClient(PdfMarks(context)) { fake }
        val first = client.open(input(), key)
        assertNull(client.preview("other", 0, 0, { error("should not open") }) { _, _ -> 1 to 1 })
        val inside = CountDownLatch(1)
        val leave = CountDownLatch(1)
        fake.onSize = { inside.countDown(); leave.await(); it.send(PDF_INVALID, null) }
        val drawing = thread { first.render(0, 40, 50) }
        assertTrue(inside.await(5, TimeUnit.SECONDS))
        val next = thread { client.open(input(), "other").close() }
        try {
            Thread.sleep(100)
            assertEquals(1, fake.opens)
        } finally {
            leave.countDown()
            drawing.join()
            next.join()
            first.close()
        }
        assertEquals(2, fake.opens)
    }

    @Suppress("DEPRECATION")
    @Test fun pagingAndPreviewOfTheSameFileReuseTheOpenDocument() {
        val link = object : FakePdfLink() {
            override fun draw(
                pixels: Bundle, width: Int, height: Int, color: Int, preview: Boolean, reply: ResultReceiver
            ) {
                // In-process test Binder shares the sender's handle. Only unmap our own view.
                val memory = checkNotNull(pixels.getParcelable<SharedMemory>("memory"))
                assertEquals(width * height * 4, memory.size)
                val data = memory.mapReadWrite()
                try {
                    while (data.hasRemaining()) data.putInt(-1)
                } finally {
                    SharedMemory.unmap(data)
                }
                reply.send(1, null)
            }
        }
        link.onSize = { it.send(60, Bundle().apply { putInt("height", 80) }) }
        val client = PdfClient(PdfMarks(context)) { link }
        client.open(input(), key).use { pages ->
            val first = client.render(pages, 0, false, -1) { w, h -> w * 2 to h * 2 }
            assertEquals(120, first.width)
            assertEquals(160, first.height)
            val small = client.preview(key, 0, 0, { error("already open") }) { _, _ -> 12 to 16 }
            assertEquals(12, small?.width)
            assertNotNull(pages.render(1, 60, 80))
            assertEquals(1, link.opens)
        }
    }

    @Test fun failedPageIsNotRetriedButItsNeighbourStillOpens() {
        val fake = FakePdfLink()
        val client = PdfClient(PdfMarks(context)) { fake }
        client.open(input(), key).use {
            repeat(2) { _ -> assertNull(it.render(0, 40, 50)) }
            assertNull(it.render(1, 40, 50))
            assertEquals(listOf(0, 1), fake.sizes)
        }
    }

    @Test fun unavailableGuardNeverOpensTheEngine() {
        var opened = false
        val engine = object : PdfEngine {
            override fun open(file: ParcelFileDescriptor): Int { opened = true; return 1 }
            override fun pageSize(index: Int) = 10 to 20
            override fun draw(bitmap: Bitmap) = Unit
            override fun close() = Unit
        }
        var available = false
        val worker = PdfWorker(engine) { if (available) PdfLimits(PdfMemory(80, 30), it) else null }
        fun open(file: ParcelFileDescriptor) = worker.run(0, file) { worker.open(file) }
        assertEquals(PDF_UNAVAILABLE, open(input()))
        assertFalse(opened)
        available = true
        assertEquals(1, open(input()))
        assertTrue(opened)
    }

    @Test fun measuringTheNextPageKeepsTheBudgetOfTheDrawnOne() {
        val asked = mutableListOf<Int>()
        val worker = PdfWorker(AndroidPdfEngine()) { asked += it; PdfLimits(PdfMemory(80, 30), it) }
        listOf(0, 1000, 0, 400).forEach { worker.run(it, null) { 1 } }
        assertEquals(listOf(0, 1000, 1000, 1000), asked)
    }

    @Test fun pixelCountCannotWrapOrExceedSixteenMillion() {
        assertEquals(64_000_000, pixelBytes(4000, 4000))
        assertThrows(IllegalArgumentException::class.java) { pixelBytes(-1, -1) }
        assertThrows(IllegalArgumentException::class.java) { pixelBytes(Int.MAX_VALUE, Int.MAX_VALUE) }
        assertThrows(IllegalArgumentException::class.java) { pixelBytes(4001, 4000) }
        assertThrows(IllegalArgumentException::class.java) { pixelBytes(4096, 4096) }
    }
}

internal open class FakePdfLink : IPdfService.Stub(), PdfLink {
    override val remote get() = this
    override var died: () -> Unit = {}
    var closed = false
    var aborted = false
    var opens = 0
    val sizes = mutableListOf<Int>()
    var onOpen: (ResultReceiver) -> Unit = { it.send(2, null) }
    var onSize: (ResultReceiver) -> Unit = { it.send(PDF_INVALID, null) }
    override fun open(file: ParcelFileDescriptor, preview: Boolean, reply: ResultReceiver) {
        ++opens
        onOpen(reply)
    }
    override fun pageSize(index: Int, preview: Boolean, reply: ResultReceiver) {
        sizes += index
        onSize(reply)
    }
    override fun draw(pixels: Bundle, width: Int, height: Int, color: Int, preview: Boolean, reply: ResultReceiver) {
        error("no pixels expected")
    }
    override fun release(reply: ResultReceiver) = reply.send(1, null)
    override fun abort() { aborted = true }
    override fun close() { closed = true }
}

// Robolectric cannot start an isolated service. Keep the existing renderer shadows behind the same protocol.
internal fun useShadowPdfService() {
    val context = RuntimeEnvironment.getApplication()
    val engine = AndroidPdfEngine()
    val link = object : FakePdfLink() {
        override fun open(file: ParcelFileDescriptor, preview: Boolean, reply: ResultReceiver) {
            engine.close()
            reply.send(engine.open(file), null)
        }
        override fun pageSize(index: Int, preview: Boolean, reply: ResultReceiver) {
            try {
                val (width, height) = engine.pageSize(index)
                reply.send(width, Bundle().apply { putInt("height", height) })
            } catch (_: IllegalStateException) {
                reply.send(PDF_INVALID, null)
            }
        }
        override fun release(reply: ResultReceiver) {
            engine.close()
            reply.send(1, null)
        }
    }
    val client = PdfClient(PdfMarks(context)) { link }
    io.mockk.mockkObject(PdfClient.Companion)
    io.mockk.every { PdfClient.get(any()) } returns client
}

internal fun resetShadowPdfService() = io.mockk.unmockkObject(PdfClient.Companion)
