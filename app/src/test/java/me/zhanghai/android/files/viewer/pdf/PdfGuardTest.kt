/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SharedMemory
import java.nio.ByteBuffer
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
        fake.onOpen = { it.done(PDF_INVALID, 0) }
        val client = PdfClient(PdfMarks(context)) { fake }
        assertThrows(PdfInvalid::class.java) { client.open(input(), key) }
        assertTrue(PdfMarks(context).blocked(key))
        assertNull(client.preview(key, 0, 0, { error("should not open") }) { _, _ -> 1 to 1 })
        fake.onOpen = { it.done(3, 0) }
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
        fake.onSize = { inside.countDown(); leave.await(); it.done(PDF_INVALID, 0) }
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
                pixels: Bundle, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int, color: Int,
        preview: Boolean, reply: IPdfReply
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
                reply.done(1, 0)
            }
        }
        link.onSize = { it.done(60, 80) }
        val client = PdfClient(PdfMarks(context)) { link }
        client.open(input(), key).use { pages ->
            val first = client.render(pages, 0, false, -1) { w, h -> PdfPart.whole(w * 2 to h * 2) }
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
        val engine = FakePdfEngine()
        var available = false
        val worker = PdfWorker(engine) { if (available) PdfLimits(PdfMemory(80, 30), it) else null }
        fun open(file: ParcelFileDescriptor) = worker.run(0, file) { worker.open(file, null) }
        assertEquals(PDF_UNAVAILABLE, open(input()))
        assertFalse(engine.opened)
        available = true
        assertEquals(1, open(input()))
        assertTrue(engine.opened)
    }

    @Test fun measuringTheNextPageKeepsTheBudgetOfTheDrawnOne() {
        val asked = mutableListOf<Int>()
        val worker = PdfWorker(FakePdfEngine()) { asked += it; PdfLimits(PdfMemory(80, 30), it) }
        listOf(0, 1000, 0, 400).forEach { worker.run(it, null) { 1 } }
        assertEquals(listOf(0, 1000, 1000, 1000), asked)
    }

    /** Remembers whether anybody has unpacked it. */
    class Trap() : android.os.Parcelable {
        override fun describeContents() = 0
        override fun writeToParcel(out: android.os.Parcel, flags: Int) = Unit
        companion object {
            var isSprung = false
            @JvmField val CREATOR = object : android.os.Parcelable.Creator<Trap> {
                override fun createFromParcel(source: android.os.Parcel) = Trap().also { isSprung = true }
                override fun newArray(size: Int) = arrayOfNulls<Trap>(size)
            }
        }
    }

    /** The process that reads the file may be somebody else's by now: what it answers is numbers, and nothing is unpacked. */
    @Test fun anAnswerIsTwoNumbersWhateverElseComesWithIt() {
        val fake = FakePdfLink()
        fake.onOpen = { reply ->
            val data = android.os.Parcel.obtain()
            data.writeInterfaceToken(IPdfReply.DESCRIPTOR)
            data.writeInt(3)
            data.writeInt(0)
            data.writeBundle(Bundle().apply { putParcelable("height", Trap()); putByteArray("more", ByteArray(5_000_000)) })
            data.setDataPosition(0)
            runCatching { reply.asBinder().transact(android.os.IBinder.FIRST_CALL_TRANSACTION, data, null, android.os.IBinder.FLAG_ONEWAY) }
            reply.done(3, 0)
        }
        PdfClient(PdfMarks(context)) { fake }.open(input(), key).use { assertEquals(3, it.count) }
        assertFalse(Trap.isSprung)
        // Nobody adds a parcel to it by the way.
        val methods = IPdfReply::class.java.declaredMethods.filterNot { it.isSynthetic }
        assertEquals(listOf(listOf(Int::class.java, Int::class.java)), methods.map { it.parameterTypes.toList() })
    }

    @Test fun aNumberThatNothingRealHasIsAnError() {
        val fake = FakePdfLink()
        val client = PdfClient(PdfMarks(context)) { fake }
        for ((result, height) in listOf(0 to 0, -99 to 0, Int.MIN_VALUE to 0, Int.MAX_VALUE to 0, 3 to -1, 3 to Int.MAX_VALUE)) {
            fake.onOpen = { it.done(result, height) }
            assertThrows("$result, $height", PdfInvalid::class.java) { client.open(input(), null) }
        }
        fake.onOpen = { it.done(PDF_MAX_REPLY, 0) }
        client.open(input(), null).use { assertEquals(PDF_MAX_PAGES, it.count) }
    }

    @Test fun aLockedFileIsNoBrokenOneAndItsPasswordClearsAnOldMark() {
        val fake = FakePdfLink()
        val client = PdfClient(PdfMarks(context)) { fake }
        fake.onOpen = { it.done(PDF_PASSWORD, 0) }
        assertThrows(PdfPasswordNeeded::class.java) { client.open(input(), key) }
        assertFalse(PdfMarks(context).blocked(key))
        // Left by a version that could not ask for one.
        assertThrows(IllegalStateException::class.java) { PdfMarks(context).run(key) { error("died") } }
        fake.onOpen = { it.done(3, 0) }
        client.open(input(), key, "geheim").close()
        assertFalse(PdfMarks(context).blocked(key))
    }

    @Test fun aFileWithOtherPagesAfterARestartIsNotMixedWithTheOldOne() {
        var fake = FakePdfLink()
        val client = PdfClient(PdfMarks(context)) { fake }
        val pages = client.open(input(), null)
        var told = 0
        pages.onReplaced = { told++ }
        fake.onSize = { it.done(PDF_STOPPED, 0) }
        assertNull(pages.render(0, 10, 10))
        fake = FakePdfLink().apply { onOpen = { it.done(7, 0) } }
        assertNull(pages.render(1, 10, 10))
        assertEquals(emptyList<Int>(), fake.sizes)
        assertEquals(1, told)
        pages.close()
    }

    /** The end of the process may have had another reason, but not every time. */
    @Test fun textThatCouldNotBeReadIsAskedForAgainButNotForEver() {
        var asked = 0
        val fake = object : FakePdfLink() {
            override fun text(index: Int, memory: Bundle, reply: IPdfReply) {
                asked++
                reply.done(PDF_STOPPED, 0)
            }
        }
        PdfClient(PdfMarks(context)) { fake }.open(input(), null).use { pages ->
            repeat(9) { assertNull(pages.text(0)) }
            assertEquals(3, asked)
            assertEquals(3, pages.stopsInARow)
        }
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
    var onOpen: (IPdfReply) -> Unit = { it.done(2, 0) }
    var onSize: (IPdfReply) -> Unit = { it.done(PDF_INVALID, 0) }
    override fun open(file: ParcelFileDescriptor, password: ByteArray?, preview: Boolean, reply: IPdfReply) {
        ++opens
        onOpen(reply)
    }
    override fun pageSize(index: Int, preview: Boolean, reply: IPdfReply) {
        sizes += index
        onSize(reply)
    }
    override fun draw(pixels: Bundle, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int, color: Int,
        preview: Boolean, reply: IPdfReply) {
        error("no pixels expected")
    }
    override fun links(memory: Bundle, reply: IPdfReply) = reply.done(1, 0)
    override fun sizes(memory: Bundle, reply: IPdfReply) = reply.done(PDF_INVALID, 0)
    override fun outline(memory: Bundle, reply: IPdfReply) = reply.done(1, 0)
    override fun text(index: Int, memory: Bundle, reply: IPdfReply) = reply.done(PDF_INVALID, 0)
    override fun release(reply: IPdfReply) = reply.done(1, 0)
    override fun abort() { aborted = true }
    override fun close() { closed = true }
}

private class FakePdfEngine : PdfEngine {
    var opened = false
    override fun open(file: ParcelFileDescriptor, password: ByteArray?): Int { opened = true; return 1 }
    override fun pageSize(index: Int) = 10 to 20
    override val count = 1
    override fun links(out: ByteBuffer) = 0
    override fun draw(pixels: ByteBuffer, part: PdfPart, color: Int) = Unit
    override fun sizes(out: ByteBuffer) = Unit
    override fun outline(out: ByteBuffer) = 0
    override fun text(index: Int, out: ByteBuffer) = 0
    override fun close() = Unit
}

// Robolectric cannot start an isolated service: a document of [count] pages behind the same protocol. Those with a [picture] are
// drawn, and those with a [text] can be read.
internal fun useFakePdfService(
    onPage: (Int) -> Unit = {}, text: (Int) -> String? = { null }, picture: (Int) -> Bitmap? = { null },
    more: FakePdf = FakePdf(), count: () -> Int = { 120 }
) {
    val link = object : FakePdfLink() {
        private var page: Bitmap? = null
        override fun open(file: ParcelFileDescriptor, password: ByteArray?, preview: Boolean, reply: IPdfReply) =
            reply.done(if (more.password == password?.decodeToString()) count() else PDF_PASSWORD, 0)
        private var index = 0
        private fun list(memory: Bundle, reply: IPdfReply, entries: List<List<Any>>) {
            @Suppress("DEPRECATION") val data = checkNotNull(memory.getParcelable<SharedMemory>("memory")).mapReadWrite()
            val units = data.order(java.nio.ByteOrder.nativeOrder()).asCharBuffer()
            for (value in entries.flatten()) if (value is String) units.put(value) else units.put((value as Int).toChar())
            SharedMemory.unmap(data)
            reply.done(entries.size + 1, 0)
        }
        override fun links(memory: Bundle, reply: IPdfReply) = list(memory, reply, more.links[index].orEmpty())
        override fun outline(memory: Bundle, reply: IPdfReply) {
            more.drawnBeforeOutline = more.parts.size
            list(memory, reply, more.outline)
        }
        override fun sizes(memory: Bundle, reply: IPdfReply) = list(memory, reply, List(count()) { listOf(1190, 1684) })
        override fun pageSize(index: Int, preview: Boolean, reply: IPdfReply) {
            onPage(index)
            this.index = index
            page = picture(index) ?: return reply.done(PDF_INVALID, 0)
            reply.done(page!!.width, page!!.height)
        }
        @Suppress("DEPRECATION")
        override fun draw(pixels: Bundle, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int, color: Int,
        preview: Boolean, reply: IPdfReply) {
            val data = checkNotNull(pixels.getParcelable<SharedMemory>("memory")).mapReadWrite()
            more.parts += PdfPart(width, height, x, y, fullWidth, fullHeight)
            val whole = Bitmap.createScaledBitmap(page!!, fullWidth, fullHeight, true)
            (if (width == fullWidth && height == fullHeight) whole else Bitmap.createBitmap(whole, x, y, width, height)).copyPixelsToBuffer(data)
            SharedMemory.unmap(data)
            reply.done(1, 0)
        }
        @Suppress("DEPRECATION")
        override fun text(index: Int, memory: Bundle, reply: IPdfReply) {
            val chars = text(index) ?: return reply.done(PDF_INVALID, 0)
            if (chars == STOPS_THE_PROCESS) return reply.done(PDF_STOPPED, 0)
            // In-process the memory is the client's own: only the view of it goes.
            val data = checkNotNull(memory.getParcelable<SharedMemory>("memory")).mapReadWrite()
            fakeText(chars, data)
            SharedMemory.unmap(data)
            reply.done(chars.length + 1, 0)
        }
    }
    val client = PdfClient(PdfMarks(RuntimeEnvironment.getApplication())) { link }
    io.mockk.mockkObject(PdfClient.Companion)
    io.mockk.every { PdfClient.get(any()) } returns client
}

/** As the text of a page: reading it ends the isolated process. */
internal const val STOPS_THE_PROCESS = "\u0000stop"

/** What else a document of the tests has; the lists as ordopdf.c writes them. */
internal class FakePdf {
    var password: String? = null
    var links = emptyMap<Int, List<List<Any>>>()
    var outline = emptyList<List<Any>>()
    @Volatile var drawnBeforeOutline = -1
    /** What was drawn. */
    val parts: MutableList<PdfPart> = java.util.Collections.synchronizedList(mutableListOf())
}

/** What ordopdf.c writes: every line of [chars] on a row of its own, see [fakeBox]. */
internal fun fakeText(chars: String, out: ByteBuffer) {
    val units = out.order(java.nio.ByteOrder.nativeOrder()).asCharBuffer()
    units.put(chars)
    units.position(PDF_MAX_CHARS)
    chars.indices.forEach { i -> fakeBox(chars, i).forEach { units.put((it * 65535).toInt().toChar()) } }
}

/** 40 characters fit into a row, 20 rows onto a page; a line break has no width. */
internal fun fakeBox(chars: String, index: Int): List<Float> {
    val line = chars.substring(0, index).count { it == '\n' }
    val column = index - (chars.lastIndexOf('\n', index - 1) + 1)
    val left = 0.1f + column * 0.02f
    return listOf(left, 0.1f + line * 0.04f, left + if (chars[index] == '\n') 0f else 0.02f, 0.135f + line * 0.04f)
}

internal fun resetFakePdfService() = io.mockk.unmockkObject(PdfClient.Companion)
