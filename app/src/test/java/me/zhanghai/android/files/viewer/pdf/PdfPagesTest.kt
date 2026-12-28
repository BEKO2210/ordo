/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class PdfPagesTest {
    private val fileDescriptor = mockk<ParcelFileDescriptor>(relaxed = true)
    private val page = mockk<PdfRenderer.Page>(relaxed = true) {
        every { width } returns 60
        every { height } returns 80
    }
    private val renderer = mockk<PdfRenderer>(relaxed = true) {
        every { pageCount } returns 3
        every { openPage(any()) } returns page
    }
    private val pages = PdfPages(renderer, fileDescriptor)

    @Before
    fun setUp() {
        mockkStatic(Bitmap::class)
        every { Bitmap.createBitmap(any<Int>(), any<Int>(), any<Bitmap.Config>()) } returns mockk(relaxed = true)
    }

    @After
    fun tearDown() = unmockkAll()

    /** Leaving the viewer while a page is drawn: PdfRenderer refuses to close then, which ended the app. */
    @Test(timeout = 20_000)
    fun closingWaitsForThePageThatIsBeingDrawn() {
        val drawing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        var isPageOpen = false
        every { renderer.openPage(0) } answers { page.also { isPageOpen = true } }
        every { page.render(any(), any<Rect>(), any<Matrix>(), any<Int>()) } answers {
            drawing.countDown()
            goOn.await()
        }
        every { page.close() } answers { isPageOpen = false }
        var wasOpenAtClose: Boolean? = null
        every { renderer.close() } answers { wasOpenAtClose = isPageOpen }

        val render = thread { pages.render(0, 100, 100) }
        drawing.await()
        val close = thread { pages.close() }
        Thread.sleep(100)
        goOn.countDown()
        render.join()
        close.join()

        assertEquals(false, wasOpenAtClose)
        assertNull("a page asked for too late", pages.render(1, 100, 100))
        verify(exactly = 0) { renderer.openPage(1) }
        pages.close()
        verify(exactly = 1) { fileDescriptor.close() }
    }

    @Test
    fun aDamagedPageOrTooLittleMemoryIsNoReasonToEndTheApp() {
        every { renderer.openPage(0) } throws IllegalStateException("cannot load page")
        assertNull(pages.render(0, 100, 100))
        every { page.render(any(), any<Rect>(), any<Matrix>(), any<Int>()) } throws OutOfMemoryError()
        assertNull(pages.render(1, 100, 100))
        every { page.render(any(), any<Rect>(), any<Matrix>(), any<Int>()) } returns Unit
        assertNotNull(pages.render(2, 100, 100))
        assertEquals(3, pages.count)
    }

    @Test(timeout = 20_000)
    fun aRenderThatBecameUnwantedWhileWaitingIsNotStarted() {
        val drawing = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        every { page.render(any(), any<Rect>(), any<Matrix>(), any<Int>()) } answers {
            drawing.countDown()
            goOn.await()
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
        verify(exactly = 0) { renderer.openPage(1) }
    }

    @Test
    fun aPageThatFinishesAfterItWasCancelledGivesItsBitmapBack() {
        val bitmap = mockk<Bitmap>(relaxed = true)
        every { Bitmap.createBitmap(any<Int>(), any<Int>(), any<Bitmap.Config>()) } returns bitmap
        val active = AtomicBoolean(true)
        every { page.render(any(), any<Rect>(), any<Matrix>(), any<Int>()) } answers { active.set(false) }

        assertNull(pages.render(0, 100, 100) { active.get() })
        verify(exactly = 1) { bitmap.recycle() }
    }
}
