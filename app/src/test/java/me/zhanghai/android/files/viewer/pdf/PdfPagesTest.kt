/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PdfPagesTest {
    private val fileDescriptor = mockk<ParcelFileDescriptor>(relaxed = true)
    private val bitmap = mockk<Bitmap>(relaxed = true)
    private val client = mockk<PdfClient>(relaxed = true) {
        every { render(any(), any(), any(), any(), any(), any()) } returns bitmap
    }
    private val pages = PdfPages(client, fileDescriptor, null, null).apply { count = 3 }

    @After
    fun tearDown() = unmockkAll()

    /** Leaving the viewer while a page is drawn: closing the document under it ended the app. */
    @Test(timeout = 20_000)
    fun closingWaitsForThePageThatIsBeingDrawn() {
        val drawing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        var isPageOpen = false
        every { client.render(any(), any(), any(), any(), any(), any()) } answers {
            isPageOpen = true
            drawing.countDown()
            goOn.await()
            isPageOpen = false
            bitmap
        }
        var wasOpenAtClose: Boolean? = null
        every { client.close(any()) } answers { wasOpenAtClose = isPageOpen }

        val render = thread { pages.render(0, 100, 100) }
        drawing.await()
        val close = thread { pages.close() }
        Thread.sleep(100)
        goOn.countDown()
        render.join()
        close.join()

        assertEquals(false, wasOpenAtClose)
        assertNull("a page asked for too late", pages.render(1, 100, 100))
        verify(exactly = 0) { client.render(any(), 1, any(), any(), any(), any()) }
        pages.close()
        verify(exactly = 1) { fileDescriptor.close() }
    }

    @Test
    fun aDamagedPageOrTooLittleMemoryIsNoReasonToEndTheApp() {
        every { client.render(any(), 0, any(), any(), any(), any()) } throws IllegalStateException("cannot load page")
        assertNull(pages.render(0, 100, 100))
        every { client.render(any(), 1, any(), any(), any(), any()) } throws OutOfMemoryError()
        assertNull(pages.render(1, 100, 100))
        assertNotNull(pages.render(2, 100, 100))
        assertEquals(3, pages.count)
    }

    @Test(timeout = 20_000)
    fun aRenderThatBecameUnwantedWhileWaitingIsNotStarted() {
        val drawing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        every { client.render(any(), any(), any(), any(), any(), any()) } answers {
            drawing.countDown()
            goOn.await()
            bitmap
        }

        val first = thread { pages.render(0, 100, 100) }
        drawing.await()
        val active = AtomicBoolean(true)
        val checked = CountDownLatch(1)
        val checks = AtomicBoolean(false)
        var result: Bitmap? = null
        val second = thread {
            result = pages.render(1, 100, 100) {
                if (checks.compareAndSet(false, true)) checked.countDown()
                active.get()
            }
        }
        checked.await()
        active.set(false)
        goOn.countDown()
        first.join()
        second.join()

        assertNull(result)
        verify(exactly = 0) { client.render(any(), 1, any(), any(), any(), any()) }
    }

    @Test
    fun aPageThatFinishesAfterItWasCancelledGivesItsBitmapBack() {
        val active = AtomicBoolean(true)
        every { client.render(any(), any(), any(), any(), any(), any()) } answers { active.set(false); bitmap }

        assertNull(pages.render(0, 100, 100) { active.get() })
        verify(exactly = 1) { bitmap.recycle() }
    }
}
