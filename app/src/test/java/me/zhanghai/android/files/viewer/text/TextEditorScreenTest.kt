/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.testing.saveScreenshot
import org.robolectric.annotation.GraphicsMode
import android.net.Uri
import android.os.Looper
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.util.DataState
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The text editor on real files (read and written through [NioTestFileSystem]): reading, typing, saving through the
 * write job, the guards against losing typed text or file content, encodings, a recreate and refused launches.
 */
@RunWith(RobolectricTestRunner::class)
class TextEditorScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<TextEditorActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun nio(file: File): Path = Paths.get(URI.create("$SCHEME://${file.absolutePath}"))

    private fun textFile(name: String, bytes: ByteArray): File = temp.newFile(name).apply { writeBytes(bytes) }

    private fun launch(intent: Intent): ActivityController<TextEditorActivity> =
        Robolectric.buildActivity(TextEditorActivity::class.java, intent).setup().also { controllers += it }

    private fun open(file: File): TextEditorActivity {
        val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        intent.extraPath = nio(file)
        TextEditorActivity.markInternal(intent)
        val activity = launch(intent).get()
        waitFor("the text") { activity.textEdit()?.isShown == true }
        return activity
    }

    private fun TextEditorActivity.textEdit(): EditText? = findViewById(R.id.textEdit)
    private fun TextEditorActivity.menu() = findViewById<Toolbar>(R.id.toolbar).menu

    private fun TextEditorActivity.action(id: Int) {
        menu().performIdentifierAction(id, 0)
        idle()
    }

    private fun latestDialog(): AlertDialog = ShadowDialog.getLatestDialog() as AlertDialog

    private fun dialogMessage(): String =
        latestDialog().findViewById<TextView>(android.R.id.message)!!.text.toString()

    /**
     * Runs the write the editor handed to FileJobService (Robolectric starts no service). The service stays until
     * [done] too: the editor encodes the text on a worker first, so on the slow CI runner the job itself came after a job
     * count of 0 and nobody ran it.
     */
    private fun runStartedJobs(done: () -> Boolean) {
        val service = Robolectric.buildService(FileJobService::class.java).create()
        idleMainUntil { FileJobService.runningJobCount == 0 && done() }
        service.destroy()
        idle()
    }

    @Test
    fun sixteenMiBInOneLineCanBeReadAndSearchedWithoutEnteringTheEditor() {
        val file = temp.newFile("long.json")
        val block = ByteArray(8192) { 'a'.code.toByte() }
        file.outputStream().use { out ->
            repeat(2047) { out.write(block) }
            out.write(block, 0, block.size - 6)
            out.write("FINISH".toByteArray())
        }
        val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        intent.extraPath = nio(file)
        TextEditorActivity.markInternal(intent)
        val activity = launch(intent).get()
        val fragment = activity.supportFragmentManager.fragments.filterIsInstance<TextEditorFragment>().single()
        val model = ViewModelProvider(fragment)[TextEditorViewModel::class.java]
        waitFor("large file") { model.textState.value !is DataState.Loading }
        val frame = activity.findViewById<FrameLayout>(R.id.pageFrame)
        val list = frame.getChildAt(0) as? RecyclerView
        assertTrue("16 MiB must open for reading", list != null && list.isShown)
        assertFalse(activity.menu().findItem(R.id.action_save).isEnabled)
        assertFalse(activity.textEdit()!!.isShown)
        assertEquals(0, activity.textEdit()!!.length())
        activity.action(R.id.action_find)
        activity.findViewById<EditText>(R.id.findEdit).setText("finish")
        waitFor("last block") {
            (0 until list!!.childCount).any {
                val row = list.getChildAt(it) as TextView
                row.isTextSelectable && row.text.endsWith("FINISH")
            }
        }
        assertFalse(model.isTextChanged.value)
        assertEquals(16L shl 20, file.length())
        activity.action(R.id.action_save)
        model.writeFile("must not replace", activity)
        idle()
        assertTrue(model.writeFileState.value is me.zhanghai.android.files.util.ActionState.Ready)
        assertEquals(16L shl 20, file.length())
        activity.findViewById<View>(R.id.findCloseButton).performClick()
        idle()
        val window = controllers.last()
        window.pause().stop()
        assertNull("an off-screen card must release its blocks", model.largeText)
        assertEquals(0, frame.childCount)
        window.restart().resume()
        waitFor("reading position after returning") {
            val rows = frame.getChildAt(0) as? RecyclerView
            rows != null && (0 until rows.childCount).any { (rows.getChildAt(it) as TextView).text.endsWith("FINISH") }
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun readingAndFindingInBothDesigns() {
        val file = temp.newFile("Reisebericht.txt")
        file.bufferedWriter().use { out ->
            repeat(14000) { i ->
                out.write("Tag ${i + 1} am See\nWir gehen am Ufer entlang. Auf der anderen Seite des Sees liegt noch Schnee.\n\n")
            }
        }
        try {
            for (design in listOf("classic", "golden")) for (mode in listOf("night", "notnight")) {
                RuntimeEnvironment.setQualifiers("de-w360dp-h740dp-port-$mode-xhdpi")
                Settings.DESIGN.putValue(design)
                val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
                intent.extraPath = nio(file)
                TextEditorActivity.markInternal(intent)
                val controller = launch(intent)
                val activity = controller.get()
                waitFor("reader") { activity.findViewById<View>(R.id.readOnlyHint)?.isShown == true }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
                saveScreenshot(activity, "B-$design-$mode")
                assertTrue(activity.findViewById<View>(R.id.action_find).performClick())
                activity.findViewById<EditText>(R.id.findEdit).setText("Tag 13999")
                waitFor("one hit") { activity.findViewById<TextView>(R.id.findCountText).text == "1/1" }
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
                saveScreenshot(activity, "B-$design-$mode-Suche")
                controller.pause().stop().destroy()
            }
        } finally {
            Settings.DESIGN.putValue("classic")
        }
    }

    @Test
    fun aBlankLineBeforeAWindowsLineBreakSurvivesTheBlockBoundary() {
        val first = "x".repeat(LargeText.BLOCK - 3) + "\n"
        val file = temp.newFile("lines.txt")
        file.bufferedWriter().use {
            it.write(first + "\r\n")
            it.write("y".repeat(1 shl 20))
        }
        val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        intent.extraPath = nio(file)
        TextEditorActivity.markInternal(intent)
        val activity = launch(intent).get()
        val frame = activity.findViewById<FrameLayout>(R.id.pageFrame)
        fun firstRow() = (frame.getChildAt(0) as? RecyclerView)?.getChildAt(0) as? TextView
        waitFor("the first block") { firstRow() != null }
        assertEquals(first, firstRow()!!.text.toString())
    }

    @Test
    fun aDraftSurvivesItsFileGrowingBeyondTheEditLimit() {
        val file = textFile("draft.txt", "old".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText("keep this")
        idle()
        val state = android.os.Bundle()
        controllers.last().pause().stop().saveInstanceState(state).destroy()
        TextDrafts.drain()
        file.writeText("a".repeat((1 shl 20) + 1))
        val next = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
            .also { controllers += it }.setup(state).get()
        waitFor("the recovered draft") { next.textEdit()?.isShown == true && next.textEdit()?.text.toString() == "keep this" }
        assertEquals(next.getString(R.string.save_as_title), next.menu().findItem(R.id.action_save).title)
        assertEquals((1L shl 20) + 1, file.length())
    }

    @Test
    fun typingWhileSavingStaysInTheFieldAndCanBeSavedAgain() {
        val file = textFile("draft.txt", "old".toByteArray())
        val activity = open(file)
        val edit = activity.textEdit()!!
        val fragment = activity.supportFragmentManager.fragments.filterIsInstance<TextEditorFragment>().single()
        val model = ViewModelProvider(fragment)[TextEditorViewModel::class.java]
        var reloading = false
        val observer = fragment.lifecycleScope.launch(Dispatchers.Unconfined) {
            model.textState.collect { if (it is DataState.Loading) reloading = true }
        }
        edit.setText("saved")
        idle()
        activity.action(R.id.action_save)
        edit.append(" later")
        runStartedJobs { file.readText() == "saved" && activity.menu().findItem(R.id.action_save).isEnabled }
        waitFor("the saved baseline") { model.textState.value.data == "saved" }
        observer.cancel()
        assertFalse("Saving must never disable the text watcher", reloading)
        assertEquals("saved later", edit.text.toString())
        assertEquals("*draft.txt", activity.title.toString())
        activity.action(R.id.action_save)
        runStartedJobs { activity.title.toString() == "draft.txt" }
        assertEquals("saved later", file.readText())
        controllers.last().recreate()
        val restored = controllers.last().get()
        waitFor("saved text") { restored.textEdit()?.text?.toString() == "saved later" }
    }

    @Test
    fun vaultTextExpiresWhileTheEditorIsInTheBackground() {
        val session = me.zhanghai.android.files.vault.VaultSession
        session.unlock {}
        try {
            val context = RuntimeEnvironment.getApplication()
            val intent = Intent(context, TextEditorActivity::class.java)
                .setData(Uri.parse("content://${context.packageName}.vault/token"))
            // A readable fixture stands in for Android's proxy descriptor.
            intent.extraPath = nio(textFile("notes.txt", "private".toByteArray()))
            TextEditorActivity.markInternal(intent)
            val controller = launch(intent)
            waitFor("the text") { controller.get().textEdit()?.text.toString() == "private" }
            assertFalse(controller.get().isFinishing)
            controller.pause().stop()
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3))
            controller.restart().start().resume()
            assertTrue(controller.get().isFinishing)
        } finally {
            session.lock()
        }
    }

    @Test
    fun theFileIsReadAndTitled() {
        val activity = open(textFile("notes.txt", "Einkauf\nMilch".toByteArray()))
        assertEquals("Einkauf\nMilch", activity.textEdit()!!.text.toString())
        assertEquals("notes.txt", activity.title.toString())
        assertTrue(activity.menu().findItem(R.id.action_save).isEnabled)
    }

    /** Like the picture and PDF viewers: no screenshots and an empty recent-apps preview for text from the vault. */
    @Test
    fun aVaultTextIsHiddenFromScreenshotsAndOthersAreNot() {
        me.zhanghai.android.files.vault.VaultSession.unlock {}
        mockkStatic("me.zhanghai.android.files.viewer.image.ImageViewerActivityKt")
        try {
            // As in a release build: debug builds never set the flag.
            every { shouldSecureViewer(true, any(), any()) } answers { shouldSecureViewer(false, secondArg(), thirdArg()) }
            fun isSecure(activity: TextEditorActivity) =
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            assertFalse(isSecure(open(textFile("notes.txt", "x".toByteArray()))))

            val context = RuntimeEnvironment.getApplication()
            val intent = Intent(context, TextEditorActivity::class.java)
                .setData(Uri.parse("content://${context.packageName}.vault/1/notes.txt"))
            TextEditorActivity.markInternal(intent)
            assertTrue(isSecure(launch(intent).get()))
        } finally {
            me.zhanghai.android.files.vault.VaultSession.lock()
            unmockkStatic("me.zhanghai.android.files.viewer.image.ImageViewerActivityKt")
        }
    }

    /** The vault takes no changes: what was typed could never be saved. */
    @Test
    fun aVaultTextIsOnlyRead() {
        val file = textFile("notes.txt", "x".toByteArray())
        io.mockk.mockkObject(VaultProvider)
        try {
            every { VaultProvider.isVault(any()) } returns true
            val activity = open(file)
            assertFalse(activity.menu().findItem(R.id.action_save).isVisible)
            assertNull("no keyboard", activity.textEdit()!!.keyListener)
            assertTrue("but it can be copied", activity.textEdit()!!.isTextSelectable)
        } finally {
            io.mockk.unmockkObject(VaultProvider)
        }
        val own = open(file)
        assertTrue(own.menu().findItem(R.id.action_save).isVisible)
        assertNotNull(own.textEdit()!!.keyListener)
    }

    @Test
    fun typingMarksTheTitleAndSaveWritesTheFile() {
        val file = textFile("notes.txt", "alt".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText("neu äöü")
        idle()
        assertEquals("*notes.txt", activity.title.toString())
        val button = activity.menu().findItem(R.id.action_save).actionView as TextView
        assertEquals(activity.getString(R.string.save), button.text.toString())
        assertTrue(button.performClick())
        idle()
        runStartedJobs { activity.title.toString() == "notes.txt" }
        assertEquals("neu äöü", file.readText())
        assertEquals(activity.getString(R.string.text_editor_save_success), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun backWithChangesAsksAndKeepEditingStays() {
        val activity = open(textFile("a.txt", "x".toByteArray()))
        activity.textEdit()!!.setText("y")
        idle()
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals(activity.getString(R.string.text_editor_close_message), dialogMessage())
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertFalse(activity.isFinishing)
        assertEquals("y", activity.textEdit()!!.text.toString())
        // Up asks the same.
        activity.onSupportNavigateUp()
        idle()
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun backWithoutChangesJustCloses() {
        val activity = open(textFile("a.txt", "x".toByteArray()))
        // Not only after the first letter: that callback would lie above the keyboard's (Android 13 and newer).
        assertTrue(activity.onBackPressedDispatcher.hasEnabledCallbacks())
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun reloadWithChangesAsksAndReadsTheFileAgain() {
        val file = textFile("a.txt", "eins".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText("getippt")
        idle()
        file.writeText("zwei")
        activity.action(R.id.action_reload)
        assertEquals(activity.getString(R.string.text_editor_reload_message), dialogMessage())
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        waitFor("the reloaded text") { activity.textEdit()!!.text.toString() == "zwei" }
        assertEquals("a.txt", activity.title.toString())
    }

    @Test
    fun reloadWithoutChangesReadsAtOnce() {
        val file = textFile("a.txt", "eins".toByteArray())
        val activity = open(file)
        file.writeText("zwei")
        activity.action(R.id.action_reload)
        waitFor("the reloaded text") { activity.textEdit()!!.text.toString() == "zwei" }
    }

    @Test
    fun aFileThatIsNotUtf8AsksBeforeSaving() {
        // Latin-1 "Grüße": not valid UTF-8, so a save would write U+FFFD instead of the bytes on disk.
        val bytes = "Grüße".toByteArray(Charsets.ISO_8859_1)
        val file = textFile("latin.txt", bytes)
        val activity = open(file)
        activity.action(R.id.action_save)
        assertEquals(activity.getString(R.string.text_editor_lossy_save_message), dialogMessage())
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertArrayEquals(bytes, file.readBytes())

        activity.action(R.id.action_save)
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        runStartedJobs { !file.readBytes().contentEquals(bytes) }
    }

    @Test
    fun confirmedLossySaveShowsTheBytesActuallyWritten() {
        val file = textFile("latin.txt", "Grüße".toByteArray(Charsets.ISO_8859_1))
        val activity = open(file)
        val latin = activity.menu().findItem(R.id.action_encoding).subMenu!!.let { menu ->
            (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "ISO-8859-1" }
        }
        activity.supportFragmentManager.fragments.first().onOptionsItemSelected(latin)
        waitFor("Latin-1") { activity.textEdit()!!.text.toString() == "Grüße" }
        activity.textEdit()!!.append(" €")
        activity.action(R.id.action_save)
        assertEquals(activity.getString(R.string.text_editor_lossy_save_message), dialogMessage())
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        runStartedJobs { activity.title.toString() == "latin.txt" && file.readText(Charsets.ISO_8859_1) == "Grüße ?" }
        waitFor("the actual saved text") { activity.textEdit()!!.text.toString() == "Grüße ?" }
        // The next lossy save produces the same bytes. StateFlow need not emit a new text state.
        activity.textEdit()!!.setText("Grüße €")
        idle()
        activity.action(R.id.action_save)
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        runStartedJobs { activity.title.toString() == "latin.txt" }
        assertEquals("Grüße ?", activity.textEdit()!!.text.toString())
    }

    @Test
    fun choosingTheRightEncodingShowsTheTextAndSavesWithoutAsking() {
        val bytes = "Grüße".toByteArray(Charsets.ISO_8859_1)
        val file = textFile("latin.txt", bytes)
        val activity = open(file)
        val latin = activity.menu().findItem(R.id.action_encoding).subMenu!!.let { menu ->
            (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "ISO-8859-1" }
        }
        // Every encoding shares one id; the fragment reads the chosen one from the item.
        activity.supportFragmentManager.fragments.first().onOptionsItemSelected(latin)
        waitFor("the decoded text") { activity.textEdit()!!.text.toString() == "Grüße" }
        activity.textEdit()!!.setText("Grüße!")
        idle()
        activity.action(R.id.action_save)
        runStartedJobs { file.readBytes().contentEquals("Grüße!".toByteArray(Charsets.ISO_8859_1)) }
    }

    @Test
    fun anUnreadableFileShowsWhyAndCannotBeSaved() {
        val activity = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java).let { intent ->
            intent.extraPath = nio(File(temp.root, "gone.txt"))
            TextEditorActivity.markInternal(intent)
            launch(intent).get()
        }
        val error = { activity.findViewById<TextView>(R.id.errorText) }
        waitFor("the error") { error()?.isShown == true }
        assertEquals(activity.getString(R.string.file_job_reason_gone), error().text.toString())
        assertFalse(activity.menu().findItem(R.id.action_save).isEnabled)
    }

    /** Android ends the process in the background: only the saved state is left, and that holds no large text. */
    @Test
    fun typedTextSurvivesTheEndOfTheProcessWhateverItsSize() {
        val drafts = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "text-drafts")
        for ((name, typed) in listOf("small.txt" to "getippt", "large.txt" to "Zeile\n".repeat(50_000))) {
            val file = textFile(name, "eins".toByteArray())
            val activity = open(file)
            activity.textEdit()!!.setText(typed)
            idle()
            val state = android.os.Bundle()
            controllers.last().pause().stop().saveInstanceState(state).destroy()
            val parcel = android.os.Parcel.obtain()
            state.writeToParcel(parcel, 0)
            assertTrue("${parcel.dataSize()}", parcel.dataSize() < 300_000)
            parcel.recycle()

            val next = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
                .also { controllers += it }.setup(state).get()
            waitFor("the text of $name") { next.textEdit()?.text?.toString() == typed }
            assertEquals("*$name", next.title.toString())
            assertEquals("eins", file.readText())

            (next.supportFragmentManager.fragments.first() as TextEditorFragment).finish()
            controllers.last().pause().stop().destroy()
            TextDrafts.drain()
            assertEquals(emptyList<String>(), drafts.list().orEmpty().toList())
        }
    }

    @Test
    fun aDraftWhoseFileDisappearedCanBeSavedAsANewFile() {
        val original = textFile("notes.txt", "alt".toByteArray())
        val activity = open(original)
        activity.textEdit()!!.setText("gerettet")
        idle()
        val state = android.os.Bundle()
        controllers.last().pause().stop().saveInstanceState(state).destroy()
        assertTrue(original.delete())

        val next = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
            .also { controllers += it }.setup(state).get()
        waitFor("the recovered text") {
            next.textEdit()?.isShown == true && next.textEdit()?.text?.toString() == "gerettet"
        }
        val saveItem = next.menu().findItem(R.id.action_save)
        assertTrue(saveItem.isEnabled)
        assertEquals(next.getString(R.string.save_as_title), saveItem.title)
        assertEquals(saveItem.title, (saveItem.actionView as TextView).text.toString())

        next.action(R.id.action_save)
        val picker = shadowOf(next).nextStartedActivityForResult
        assertNotNull(picker)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.action)
        assertEquals("text/plain", picker.intent.type)
        assertEquals("notes.txt", picker.intent.getStringExtra(Intent.EXTRA_TITLE))
        assertFalse(original.exists())

        val newFile = File(temp.root, "gerettet.txt")
        shadowOf(next).receiveResult(
            picker.intent, android.app.Activity.RESULT_OK,
            Intent().apply { extraPath = nio(newFile) }
        )
        idle()
        runStartedJobs { newFile.exists() && newFile.readText() == "gerettet" }
        waitFor("the new file") {
            next.title.toString() == "gerettet.txt" && next.menu().findItem(R.id.action_save).isEnabled
        }
        assertEquals(next.getString(R.string.save), saveItem.title)

        next.textEdit()!!.setText("weiter")
        idle()
        next.action(R.id.action_save)
        runStartedJobs { newFile.readText() == "weiter" }
        assertFalse(original.exists())
        waitFor("the saved new file") {
            next.title.toString() == "gerettet.txt" && next.menu().findItem(R.id.action_save).isEnabled &&
                next.textEdit()?.text?.toString() == "weiter"
        }

        val reopenedState = android.os.Bundle()
        controllers.last().pause().stop().saveInstanceState(reopenedState).destroy()
        val reopened = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
            .also { controllers += it }.setup(reopenedState).get()
        waitFor("the new file after process death") {
            reopened.title.toString() == "gerettet.txt" &&
                reopened.textEdit()?.text?.toString() == "weiter"
        }
    }

    /** No room for a new draft: the one before is better than none, but not once the text was saved after it. */
    @Test
    fun aDraftOlderThanTheSavedTextNeverComesBack() {
        val drafts = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "text-drafts")
        val file = textFile("a.txt", "eins".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText("alt\n".repeat(50_000))
        idle()
        controllers.last().pause().stop().saveInstanceState(android.os.Bundle())
        TextDrafts.drain()
        assertEquals(1, drafts.list().orEmpty().size)

        controllers.last().restart().resume()
        activity.textEdit()!!.setText("gespeichert")
        idle()
        activity.action(R.id.action_save)
        runStartedJobs { file.readText() == "gespeichert" && activity.title == "a.txt" }
        activity.textEdit()!!.setText("neu\n".repeat(50_000))
        idle()
        val aside = File(drafts.parentFile, "aside")
        assertTrue(drafts.renameTo(aside))
        drafts.writeText("no folder, so nothing can be written into it")
        val state = android.os.Bundle()
        controllers.last().pause().stop().saveInstanceState(state)
        TextDrafts.drain()
        idle()
        assertEquals("it is said", activity.getString(R.string.text_editor_draft_failed), ShadowToast.getTextOfLatestToast())
        controllers.last().destroy()
        drafts.delete()
        aside.renameTo(drafts)
        TextDrafts.startAgain()

        val next = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
            .also { controllers += it }.setup(state).get()
        waitFor("the text") { next.textEdit()?.isShown == true }
        assertEquals("gespeichert", next.textEdit()!!.text.toString())
        assertEquals(next.getString(R.string.text_editor_draft_lost), dialogMessage())
    }

    @Test
    fun aDraftWrittenWhileTheFileIsSavedStays() {
        val file = textFile("a.txt", "eins".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText("gespeichert")
        idle()
        activity.action(R.id.action_save)
        // The write has not run yet: the user types on and leaves the app for a moment.
        activity.textEdit()!!.setText("neu\n".repeat(50_000))
        idle()
        controllers.last().pause().stop().saveInstanceState(android.os.Bundle())
        controllers.last().restart().resume()

        // The message comes in the same step as the clean-up of the drafts.
        runStartedJobs { ShadowToast.getTextOfLatestToast() == activity.getString(R.string.text_editor_save_success) }
        idle()

        TextDrafts.drain()
        assertEquals("neu\n".repeat(50_000), TextDrafts.read(TextDrafts.find(nio(file)).single().id)!!.text)
    }

    /** Half of an emoji: UTF-8 has no bytes for it. */
    @Test
    fun aLargeDraftKeepsEveryCharacter() {
        val typed = "a".repeat(100_000) + "\uD83D"
        val file = textFile("a.txt", "eins".toByteArray())
        val activity = open(file)
        activity.textEdit()!!.setText(typed)
        idle()
        val state = android.os.Bundle()
        controllers.last().pause().stop().saveInstanceState(state).destroy()
        val next = Robolectric.buildActivity(TextEditorActivity::class.java, activity.intent)
            .also { controllers += it }.setup(state).get()
        waitFor("the text") { next.textEdit()?.isShown == true }
        assertTrue(next.textEdit()!!.text.toString() == typed)
    }

    @Test
    fun aSaveKeepsTheByteOrderAndItsMark() {
        val marks = mapOf("UTF-16LE" to byteArrayOf(-1, -2), "UTF-16BE" to byteArrayOf(-2, -1))
        val files = marks.flatMap { (order, mark) -> listOf(order to mark, order to byteArrayOf()) }
        for ((index, entry) in files.withIndex()) {
            val (order, mark) = entry
            // Without a mark generic UTF-16 is read as big endian.
            if (mark.isEmpty() && order == "UTF-16LE") continue
            fun bytes(text: String) = mark + text.toByteArray(charset(order))
            val file = textFile("$index.txt", bytes("A\r\n"))
            val activity = open(file)
            val utf16 = activity.menu().findItem(R.id.action_encoding).subMenu!!.let { menu ->
                (0 until menu.size()).map(menu::getItem).first { it.titleCondensed == "UTF-16" }
            }
            activity.supportFragmentManager.fragments.first().onOptionsItemSelected(utf16)
            waitFor("the decoded text") { activity.textEdit()!!.text.toString() == "A\r\n" }
            activity.textEdit()!!.append("ä")
            idle()
            activity.action(R.id.action_save)
            runStartedJobs { !activity.title.startsWith("*") }
            assertArrayEquals("$order ${mark.size}", bytes("A\r\nä"), file.readBytes())
            activity.textEdit()!!.append("!")
            idle()
            activity.action(R.id.action_save)
            runStartedJobs { !activity.title.startsWith("*") }
            assertArrayEquals("again: $order ${mark.size}", bytes("A\r\nä!"), file.readBytes())
        }
    }

    /** A window that shows text from the vault keeps none, whatever happens. */
    @Test
    fun textFromTheVaultIsNeverKeptOutsideIt() {
        val file = nio(textFile("a.txt", "eins".toByteArray()))
        val model = TextEditorViewModel(file, null, keepsDrafts = false) { null }
        waitFor("the text") { model.textState.value is me.zhanghai.android.files.util.DataState.Success }
        model.isTextChanged.value = true
        model.keep("eins zwei", 0)
        TextDrafts.drain()
        assertEquals(emptyList<String>(), TextDrafts.list().map { it.id })
        TextEditorViewModel.windows -= model
    }

    @Test
    fun aRecreateKeepsTheTypedText() {
        val file = textFile("a.txt", "eins".toByteArray())
        open(file).textEdit()!!.setText("getippt")
        idle()
        val controller = controllers.last()
        controller.recreate()
        val recreated = controller.get()
        waitFor("the text") { recreated.textEdit()?.text?.toString() == "getippt" }
        assertEquals("*a.txt", recreated.title.toString())
        assertEquals("eins", file.readText())
    }

    @Test
    fun aForeignFileUriIntoTheAppDataIsRefused() {
        val context = RuntimeEnvironment.getApplication()
        val private = Uri.fromFile(File(context.applicationInfo.dataDir, "shared_prefs/secret.xml"))
        val intent = Intent(Intent.ACTION_EDIT, private, context, TextEditorActivity::class.java)
        val activity = launch(intent).get()
        waitFor("the refusal") { ShadowDialog.getLatestDialog()?.isShowing == true }
        assertEquals(activity.getString(R.string.text_editor_external_refused), dialogMessage())
        assertTrue(activity.supportFragmentManager.fragments.isEmpty())
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aPathExtraWithoutTheTokenIsDropped() {
        val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
        intent.extraPath = nio(textFile("a.txt", "x".toByteArray()))
        val activity = launch(intent).get()
        waitFor("the refusal") { ShadowDialog.getLatestDialog()?.isShowing == true }
        assertTrue(activity.supportFragmentManager.fragments.isEmpty())
        latestDialog().cancel()
        idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun fileListDocumentGetsThePrivateEditorLaunchAndBackDoesNotOpenTheTextLibrary() {
        val context = RuntimeEnvironment.getApplication()
        val path = nio(textFile("notes.txt", "hello".toByteArray()))
        val intent = Intent(context, TextEditorInternalActivity::class.java).setAction(Intent.ACTION_VIEW)
        intent.extraPath = path
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
        try {
            var started: Intent? = null
            runBlocking { OwnWindow.launch(context, path, intent, "notes.txt") { started = it } }
            val document = checkNotNull(started)
            assertEquals(TextEditorActivity::class.java.name, document.component!!.className)
            val activity = launch(document).get()
            waitFor("the text") { activity.textEdit()?.text?.toString() == "hello" }
            assertTrue(activity.isDocument)
            activity.leave()
            assertTrue(activity.isFinishing)
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        }
    }

    @Test
    fun theInternalEntryHandsTheEditorItsToken() {
        val context = RuntimeEnvironment.getApplication()
        val intent = Intent(context, TextEditorInternalActivity::class.java)
        intent.extraPath = nio(textFile("a.txt", "x".toByteArray()))
        val entry = Robolectric.buildActivity(TextEditorInternalActivity::class.java, intent).create().get()
        assertTrue(entry.isFinishing)
        val forwarded = shadowOf(entry).nextStartedActivity
        assertEquals(TextEditorActivity::class.java.name, forwarded.component!!.className)
        val activity = launch(forwarded).get()
        waitFor("the text") { activity.textEdit()?.isShown == true }
        assertEquals("x", activity.textEdit()!!.text.toString())
    }

    @Test
    fun overflowOffersShowInFolderForAFileOnDisk() {
        val activity = open(temp.newFile("note.txt").apply { writeText("hi") })
        assertTrue(activity.menu().findItem(R.id.action_show_in_folder).isVisible)
    }

    @Test
    fun theOwnChooserLeavesOutTheExportedEditor() {
        val context = RuntimeEnvironment.getApplication()
        val intent = Intent(Intent.ACTION_CHOOSER).withoutExportedTextEditor(context)
        @Suppress("DEPRECATION")
        val excluded = intent.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!
        assertEquals(TextEditorActivity::class.java.name, (excluded.single() as android.content.ComponentName).className)
    }

    companion object {
        private const val SCHEME = "nio-test"
    }
}
