/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.github.chrisbanes.photoview.PhotoView
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [PdfPageRecyclingTest.FakePdfRenderer::class])
class PdfPageRecyclingTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<PdfViewerActivity>>()

    @Before
    fun setUp() {
        useShadowPdfService()
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        PdfViewerScreenTest.document = temp.newFile("Recycling.pdf")
        Robolectric.setupContentProvider(PdfViewerScreenTest.DocumentProvider::class.java, AUTHORITY)
        Settings.PDF_DARK_PAGES.putValue(false)
    }

    @After
    fun tearDown() {
        resetShadowPdfService()
        onOpenPage = null
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    @Test(timeout = 20_000)
    fun aRecycledPageGivesItsBitmapBackAndLeavesTheViewerList() {
        val activity = launch()
        settleLayout(activity)
        val recycler = activity.recycler()
        val adapter = activity.adapter(recycler)
        val holder = adapter.createViewHolder(recycler, 0)
        adapter.bindViewHolder(holder, 10)
        val view = holder.itemView as PhotoView
        view.setImageBitmap(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        val pageViews = activity.pageViews()

        assertTrue(view in pageViews)
        adapter.onViewRecycled(holder)

        assertNull(view.drawable)
        assertFalse(view in pageViews)
    }

    @Test(timeout = 20_000)
    fun aPageReboundWhileWaitingForItsTurnIsNotRendered() {
        val pageZeroStarted = CountDownLatch(1)
        val pageZeroRelease = CountDownLatch(1)
        val replacementStarted = CountDownLatch(1)
        val opened = Collections.synchronizedList(mutableListOf<Int>())
        onOpenPage = { index ->
            opened += index
            when (index) {
                0 -> {
                    pageZeroStarted.countDown()
                    pageZeroRelease.await()
                }
                21 -> replacementStarted.countDown()
            }
            throw IllegalStateException("page $index is not drawn")
        }
        val executor = Executors.newSingleThreadExecutor { thread ->
            Thread(thread, "pdf-page-recycling").also { it.isDaemon = true }
        }
        val dispatcher = executor.asCoroutineDispatcher()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns dispatcher
        try {
            val activity = launch()
            settleLayout(activity)
            pageZeroStarted.await()
            val recycler = activity.recycler()
            val adapter = activity.adapter(recycler)
            val holder = adapter.createViewHolder(recycler, 0)
            adapter.bindViewHolder(holder, 20)
            adapter.onViewRecycled(holder)
            adapter.bindViewHolder(holder, 21)
            pageZeroRelease.countDown()
            replacementStarted.await()

            val pagesThatOpened = synchronized(opened) { opened.toList() }
            assertFalse("page 20 was rendered after it was recycled", 20 in pagesThatOpened)
            assertTrue(21 in pagesThatOpened)
        } finally {
            pageZeroRelease.countDown()
            unmockkStatic(Dispatchers::class)
            dispatcher.close()
        }
    }

    private fun launch(): PdfViewerActivity {
        val intent = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java)
            .setData(Uri.parse("content://$AUTHORITY/${PdfViewerScreenTest.document.name}"))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val controller = Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup()
        controllers += controller
        return controller.get().also { it.waitForPages() }
    }

    private fun PdfViewerActivity.waitForPages() {
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        val end = System.nanoTime() + 20_000_000_000L
        while (toolbar.subtitle == null) {
            check(System.nanoTime() < end) { "timed out opening the PDF" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
    }

    private fun PdfViewerActivity.recycler() =
        findViewById<ViewPager2>(R.id.viewPager).getChildAt(0) as RecyclerView

    @Suppress("UNCHECKED_CAST")
    private fun PdfViewerActivity.adapter(recycler: RecyclerView) =
        recycler.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>

    @Suppress("UNCHECKED_CAST")
    private fun PdfViewerActivity.pageViews() =
        PdfViewerActivity::class.java.getDeclaredField("pageViews").apply { isAccessible = true }.get(this) as Collection<*>

    @Implements(PdfRenderer::class)
    class FakePdfRenderer {
        @Implementation
        @Suppress("TestFunctionName", "FunctionName", "UNUSED_PARAMETER")
        fun __constructor__(input: ParcelFileDescriptor) = Unit

        @Implementation
        fun getPageCount() = PAGE_COUNT

        @Implementation
        fun openPage(index: Int): PdfRenderer.Page {
            onOpenPage?.invoke(index)
            throw IllegalStateException("page $index is not drawn")
        }

        @Implementation
        fun close() = Unit
    }

    companion object {
        private const val AUTHORITY = "test.documents"
        private const val PAGE_COUNT = 120
        @Volatile
        private var onOpenPage: ((Int) -> Unit)? = null
    }
}
