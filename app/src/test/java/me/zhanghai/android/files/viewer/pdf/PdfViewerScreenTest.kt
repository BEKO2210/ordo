/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import androidx.appcompat.widget.Toolbar
import java.io.File
import java.io.FileNotFoundException
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The PDF viewer's start: a missing, unreadable or broken document shows the error line instead of pages. */
@RunWith(RobolectricTestRunner::class)
class PdfViewerScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val link = FakePdfLink()
    private val controllers = mutableListOf<ActivityController<PdfViewerActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        document = temp.newFile("Rechnung.pdf")
        Robolectric.setupContentProvider(DocumentProvider::class.java, AUTHORITY)
        Robolectric.setupContentProvider(DocumentProvider::class.java, ownAuthority())
        opens = 0
        link.onOpen = { it.done(PDF_INVALID, 0) }
        val client = PdfClient { link }
        io.mockk.mockkObject(PdfClient.Companion)
        io.mockk.every { PdfClient.get(any()) } returns client
        io.mockk.every { PdfClient.vault(any()) } returns client
        io.mockk.every { PdfClient.previews(any()) } returns client
    }

    @After
    fun tearDown() {
        resetFakePdfService()
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    // Another app hands over its document with a read grant, as a share or "open with" does.
    private fun launch(data: Uri?, flags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION, own: Boolean = false):
        PdfViewerActivity {
        val intent = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java).setData(data)
            .addFlags(flags)
        if (own) FileListOrigin.stamp(intent)
        return Robolectric.buildActivity(PdfViewerActivity::class.java, intent).setup().also { controllers += it }.get()
    }

    private fun PdfViewerActivity.showsError(): Boolean =
        findViewById<View>(R.id.errorText).isShown && !findViewById<View>(R.id.viewPager).isShown

    @Test
    fun onlyVaultDocumentsGoToTheVaultReader() {
        val authority = RuntimeEnvironment.getApplication().packageName + ".vault"
        Robolectric.setupContentProvider(DocumentProvider::class.java, authority)
        val isolated = FakePdfLink().apply { onOpen = { it.done(PDF_INVALID, 0) } }
        val privateReader = PdfClient { isolated }
        io.mockk.every { PdfClient.vault(any()) } returns privateReader
        val session = VaultSession.unlock {}
        try {
            val vault = launch(Uri.parse("content://$authority/${document.name}"), own = true)
            waitFor("vault service") { vault.showsError() }
            assertEquals(1, isolated.opens)
            assertEquals(0, link.opens)
            val outside = launch(Uri.parse("content://$AUTHORITY/${document.name}"))
            waitFor("ordinary service") { outside.showsError() }
            assertEquals(1, isolated.opens)
            assertEquals(1, link.opens)
        } finally {
            VaultSession.lockIfCurrent(session)
        }
    }

    @Test
    fun homeInTheReaderOpensOrdoPdfAndOrdoHasItsOwnMenuEntry() {
        val activity = launch(Uri.parse("content://$AUTHORITY/${document.name}"))
        waitFor("the menu") { activity.showsError() }
        val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        assertEquals(activity.getString(R.string.text_open_ordo), menu.findItem(R.id.action_open_ordo).title)
        assertTrue(menu.performIdentifierAction(R.id.action_home, 0))
        assertEquals(PdfLauncherActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun passwordGuardFailureAndServiceDeathHaveDifferentMessages() {
        for ((code, text) in listOf(
            PDF_INVALID to R.string.pdf_viewer_error,
            PDF_UNAVAILABLE to R.string.pdf_viewer_unavailable,
            PDF_STOPPED to R.string.pdf_viewer_stopped
        )) {
            link.onOpen = { it.done(code, 0) }
            val screen = launch(Uri.parse("content://$AUTHORITY/${document.name}"))
            waitFor("the PDF error") { screen.showsError() }
            assertEquals(screen.getString(text), screen.findViewById<android.widget.TextView>(R.id.errorText).text)
        }
        assertEquals(3, link.opens)
    }

    @Test
    fun withoutADocumentTheErrorShows() {
        val activity = launch(null)
        waitFor("the error") { activity.showsError() }
    }

    @Test
    fun aDocumentThatCannotBeOpenedShowsTheError() {
        val activity = launch(Uri.parse("content://$AUTHORITY/missing.pdf"))
        waitFor("the error") { activity.showsError() }
    }

    @Test
    fun anotherAppsGrantedDocumentIsOpened() {
        launch(Uri.parse("content://$AUTHORITY/${document.name}"))
        waitFor("the open") { opens == 1 }
    }

    @Test
    fun anotherAppCannotPointTheViewerAtOrdosOwnProviderOrWithoutAGrant() {
        for (activity in listOf(
            launch(Uri.parse("content://${ownAuthority()}/${document.name}")),
            launch(Uri.parse("content://$AUTHORITY/${document.name}"), flags = 0),
            launch(Uri.fromFile(document))
        )) {
            waitFor("the error") { activity.showsError() }
        }
        assertEquals(0, opens)
    }

    @Test
    fun ordosOwnStartOpensItsOwnProvider() {
        launch(Uri.parse("content://${ownAuthority()}/${document.name}"), flags = 0, own = true)
        waitFor("the open") { opens == 1 }

        // A forged or reused stamp counts as another app.
        val forged = Intent(RuntimeEnvironment.getApplication(), PdfViewerActivity::class.java)
            .setData(Uri.parse("content://${ownAuthority()}/${document.name}"))
            .putExtra(FileListOrigin.EXTRA, "forged")
        val activity2 = Robolectric.buildActivity(PdfViewerActivity::class.java, forged).setup()
            .also { controllers += it }.get()
        waitFor("the error") { activity2.showsError() }
        assertEquals(1, opens)
    }

    @Test
    fun anOrdinaryDocumentIsNotSecuredAndUpCloses() {
        val activity = launch(Uri.parse("content://$AUTHORITY/missing.pdf"))
        waitFor("the error") { activity.showsError() }
        assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        (0 until toolbar.childCount).map(toolbar::getChildAt).first { it is ImageButton }.performClick()
        assertTrue(activity.isFinishing)
    }

    /** Serves [document]; any other name is missing. */
    class DocumentProvider : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            opens++
            if (isTakenBack) throw SecurityException("Permission Denial")
            if (uri.lastPathSegment != document.name) throw FileNotFoundException(uri.toString())
            return ParcelFileDescriptor.open(document, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = "application/pdf"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    companion object {
        private const val AUTHORITY = "test.documents"
        lateinit var document: File
        @Volatile var isTakenBack = false
        @Volatile var opens = 0

        /** Starts with Ordo's package name, as Ordo's own providers do. */
        private fun ownAuthority() = RuntimeEnvironment.getApplication().packageName + ".test"
    }
}
