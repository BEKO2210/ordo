/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import java.io.File
import java8.nio.file.Paths
import javax.xml.parsers.DocumentBuilderFactory
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.home.HomeRepositoryLoadTest.FakeMedia
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.viewer.pdf.home.PdfFilter
import me.zhanghai.android.files.viewer.pdf.home.PdfRow
import me.zhanghai.android.files.viewer.pdf.home.pdfRows
import me.zhanghai.android.files.viewer.text.TextMemory
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
class PdfLibraryTest {
    @get:Rule val temp = TemporaryFolder()
    private val context get() = RuntimeEnvironment.getApplication()
    private val shelf get() = PdfShelf(context)
    private fun file(name: String) = File(temp.root, name).apply { parentFile!!.mkdirs(); writeText("pdf") }
    private val File.uri get() = Paths.get(path).toUri().toString()
    private fun index(vararg files: File) {
        FakeMedia.rows = files.mapIndexed { i, file -> arrayOf(i + 1L, file.path, file.name, null, file.length(), 100L + i) }
    }
    private fun picture() = PdfPreview(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888), 3)

    @Before fun setUp() {
        useRobolectricApplication()
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
        Settings.PDF_REMEMBER.putValue(true)
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(true)
    }

    @After fun reset() {
        Settings.FILE_LIST_SHOW_HIDDEN_FILES.putValue(false)
        PdfPreviews.clear()
    }

    @Test fun sortingTheListKeepsRecentAndContinueInReadingOrder() {
        val files = listOf(
            PdfFile("/docs/B.pdf", 20, 8, true, 10, 4, 8),
            PdfFile("/docs/C.pdf", 10, 7, false, 20, 1, 6),
            PdfFile("/docs/A.pdf", 30, 9, true, 30, 0, 7)
        )
        val size = FileSortOptions(FileSortOptions.By.SIZE, FileSortOptions.Order.ASCENDING, false)
        fun names(filter: PdfFilter, order: FileSortOptions = size) =
            pdfRows(files, filter, null, "", order).filterIsInstance<PdfRow.Book>().map { it.pdf.name }
        assertEquals(listOf("C.pdf", "C.pdf", "B.pdf", "A.pdf"), names(PdfFilter.ALL))
        assertEquals(listOf("A.pdf", "C.pdf", "B.pdf"), names(PdfFilter.RECENT))
        assertEquals(listOf("A.pdf", "B.pdf"), names(PdfFilter.PINNED, size.copy(order = FileSortOptions.Order.DESCENDING)))
    }

    @Test fun noPrivateHiddenTrashedOrMissingFileEvenWhenTheFileListShowsHiddenFiles() {
        val shown = file("OK.PDF")
        val hidden = file("private/hide.pdf")
        val blocked = listOf(hidden, file(".hidden/hidden.pdf"), file("a/.dot.pdf"),
            file("${Trash.DIRECTORY_NAME}/old.pdf"), File(context.filesDir, "copy.pdf").apply { writeText("pdf") },
            File(temp.root, "gone.pdf"))
        HiddenFromView.add(listOf(Paths.get(hidden.parent!!)))
        // HiddenFromView publishes on its own worker.
        val until = System.nanoTime() + 5_000_000_000
        while (!HiddenFromView.contains(Paths.get(hidden.parent!!))) {
            check(System.nanoTime() < until)
            Thread.sleep(5)
        }
        index(shown, file("ignored.txt"), *blocked.toTypedArray())
        for (file in blocked) {
            shelf.leave(file.uri, 3, 10)
            assertNull(PdfPreviews.cache.load(file, true) { error("must not render") })
        }
        shelf.pin(blocked.map { it.uri }, true)
        assertTrue(shelf.recent.readAll().isEmpty())
        assertTrue(shelf.pins.readAll().isEmpty())
        assertTrue(PdfPageStore(context).readAll().isEmpty())
        assertEquals(listOf(shown.path), shelf.files().map { it.path })
        assertEquals(0, PdfPreviews.cache.bytes)
    }

    @Test fun aVaultMoveErasesEveryTraceAndAnInFlightPictureCannotComeBack() {
        val file = file("vault.pdf")
        val uri = file.uri
        shelf.leave(uri, 3, 17)
        shelf.pin(listOf(uri), true)
        index(file)
        val before = shelf.files().single()
        assertTrue(before.pinned)
        assertEquals(3, before.page)
        assertEquals(17, before.count)
        assertNotNull(PdfPreviews.cache.load(file, true) { picture() })
        file.appendText("new")
        assertNull(PdfPreviews.cache.load(file, true) {
            assertTrue(file.delete())
            DeletedFiles().use { it.vaulted(Paths.get(file.path), false) }
            shelf.leave(uri, 4, 17)
            PdfPageStore.drain()
            file.writeText("new contents")
            picture()
        })
        assertNull(PdfPageStore(context).read(uri))
        assertTrue(shelf.recent.readAll().isEmpty())
        assertTrue(shelf.pins.readAll().isEmpty())
        assertEquals(0, PdfPreviews.cache.bytes)
    }

    @Test fun firstPageIsRecentAndFolderMovesKeepPinsAndPageCountsWithTheRightFile() {
        val file = file("a/book.pdf")
        val other = file("ab/book.pdf")
        shelf.leave(file.uri, 0, 7)
        shelf.leave(other.uri, 2, 5)
        shelf.pin(listOf(file.uri), true)
        assertNull(PdfPageStore(context).read(file.uri))
        val moved = File(temp.root, "b")
        assertTrue(file.parentFile!!.renameTo(moved))
        TextMemory.moved(Paths.get(file.parent!!), Paths.get(moved.path))
        index(File(moved, file.name), other)
        val docs = shelf.files().associateBy { it.folder }
        val book = docs.getValue(moved.path)
        assertTrue(book.pinned)
        assertEquals(7, book.count)
        assertEquals(0, book.page)
        assertFalse(docs.getValue(other.parent!!).pinned)
        assertEquals(2, docs.getValue(other.parent!!).page)
        Settings.PDF_REMEMBER.putValue(false)
        shelf.clearHistory()
        shelf.leave(other.uri, 3, 5)
        assertTrue(shelf.recent.readAll().isEmpty())
        assertTrue(PdfPageStore(context).readAll().isEmpty())
        assertEquals(1, shelf.pins.readAll().size)
    }

    @Test fun previewsHaveABudgetAndCannotSurviveTrimmingOrChanges() {
        assertFalse(pdfPreviewDefault(true))
        assertTrue(pdfPreviewDefault(false))
        assertTrue(pdfPreviewBytes(true, 64) < pdfPreviewBytes(false, 128))
        assertTrue(pdfPreviewBytes(false, 128) < pdfPreviewBytes(false, 512))
        val cache = PdfPreviewCache(60_000)
        val first = file("a.pdf")
        val second = file("b.pdf")
        assertNull(cache.load(first, false) { error("off") })
        val original = cache.load(first, true) { picture() }
        assertNotNull(original)
        assertSame(original, cache.load(first, true) { error("cached") })
        cache.load(second, true) { picture() }
        assertTrue(cache.bytes in 1..60_000)
        assertNotSame(original, cache.load(first, true) { picture() })
        assertNull(cache.load(second, true) { cache.clear(); picture() })
        assertEquals(0, cache.bytes)
        assertNull(cache.load(first, true) { first.appendText("changed"); picture() })
        assertNull(cache.load(first, true) { throw OutOfMemoryError() })
        first.appendText("new")
        assertNull(cache.load(first, true) { throw PdfInvalid() })
        java.io.RandomAccessFile(second, "rw").use { it.setLength(1L shl 30) }
        assertNull(cache.load(second, true) { error("too large") })
    }

    @Test fun aFileRemovedOutsideOrdoAlsoLeavesTheCache() {
        val file = file("outside.pdf")
        index(file)
        assertNotNull(PdfPreviews.cache.load(file, true) { picture() })
        assertEquals(1, shelf.files().size)
        assertTrue(PdfPreviews.cache.bytes > 0)
        assertTrue(file.renameTo(File(temp.root, ".outside.pdf")))
        assertTrue(shelf.files().isEmpty())
        assertEquals(0, PdfPreviews.cache.bytes)
    }

    @Test fun onlyPageZeroIsRequestedAndNoServiceIsCalledWhileOff() {
        val pages = mutableListOf<Int>()
        val fake = FakePdf()
        val path = file("page.pdf").path
        val prefs = me.zhanghai.android.files.app.defaultSharedPreferences
        val key = "key_pdf_previews"
        useFakePdfService(onPage = { pages += it }, picture = { picture().picture }, more = fake)
        try {
            prefs.edit().putBoolean(key, false).commit()
            kotlinx.coroutines.runBlocking {
                assertNull(PdfPreviews.firstPage(path))
                assertTrue(pages.isEmpty())
                prefs.edit().putBoolean(key, true).commit()
                assertNotNull(PdfPreviews.firstPage(path))
                assertNotNull(PdfPreviews.firstPage(path))
                assertEquals(listOf(0), pages)
                assertTrue(fake.parts.single().let { it.width <= 256 && it.height <= 256 })
                PdfPreviews.onTrimMemory(80)
                assertEquals(0, PdfPreviews.cache.bytes)
            }
        } finally {
            prefs.edit().remove(key).commit()
            resetFakePdfService()
        }
    }

    @Test fun vaultReaderAndPreviewsNeverUseTheOrdinaryReaderProcess() {
        val services = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("service")
        val pdf = (0 until services.length).map { services.item(it) as Element }
            .filter { ".viewer.pdf." in it.getAttribute("android:name") }
        assertEquals(3, pdf.map { it.getAttribute("android:process") }.distinct().size)
        for (service in pdf) {
            assertEquals("true", service.getAttribute("android:isolatedProcess"))
            assertEquals("false", service.getAttribute("android:exported"))
        }
    }
}
