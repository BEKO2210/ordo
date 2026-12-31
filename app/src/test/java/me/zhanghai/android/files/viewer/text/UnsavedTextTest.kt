/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.time.Duration
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java8.nio.file.Paths
import java8.nio.file.attribute.FileTime
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.ai.jvmFileKey
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.DeleteFileJob
import me.zhanghai.android.files.filejob.FileJobConflictAction
import me.zhanghai.android.files.filejob.FileJobErrorAction
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.KillTestBase
import me.zhanghai.android.files.filejob.MoveFileJob
import me.zhanghai.android.files.filejob.MoveToVaultJob
import me.zhanghai.android.files.filejob.RenameFileJob
import me.zhanghai.android.files.filejob.ScriptedPrompts
import me.zhanghai.android.files.filejob.writeStamp
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import org.junit.Assert.assertNull
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.home.TextLibrary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import kotlin.random.Random

/** What was typed and not saved, on the way through windows, file jobs, the vault and the end of the process. */
class UnsavedTextTest : KillTestBase() {
    private val controllers = mutableListOf<ActivityController<TextEditorActivity>>()

    private val keptIn get() = File(application.noBackupFilesDir, "text-drafts")
    private val cachedIn get() = File(application.cacheDir, "text-editor-drafts")

    @Before
    fun setUpEditor() {
        NightModeHelper.initialize(application)
        if (FileSystemProvider.installedProviders().none { it.scheme == "content" }) FileSystemProvider.installProvider(ContentFileSystemProvider)
    }

    @After
    fun closeEditors() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        ShadowDialog.reset()
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
        TextDrafts.drain()
        shadowOf(Looper.getMainLooper()).idle()
        // What the editor says is no complaint of a job.
        ShadowToast.reset()
    }

    private fun text(name: String, content: String): File =
        File(storage, name).apply { parentFile!!.mkdirs(); writeText(content) }

    private fun launch(file: File, state: Bundle? = null): ActivityController<TextEditorActivity> {
        val intent = Intent(application, TextEditorActivity::class.java)
        intent.extraPath = file.linux
        TextEditorActivity.markInternal(intent)
        val controller = Robolectric.buildActivity(TextEditorActivity::class.java, intent)
        controllers += controller
        if (state == null) controller.setup() else controller.setup(state)
        return controller
    }

    private val ActivityController<TextEditorActivity>.field get() = get().findViewById<EditText>(R.id.textEdit)
    private val ActivityController<TextEditorActivity>.shown get() = field.text.toString()

    private fun open(file: File, state: Bundle? = null) = launch(file, state).also {
        idleMainUntil { it.field?.isShown == true }
        idle()
    }

    /** What was typed belongs to another version of the file, or to none any more: it asks. */
    private fun openDraft(file: File, text: String) = launch(file).also { window ->
        answer(AlertDialog.BUTTON_POSITIVE)
        idleMainUntil { window.field?.isShown == true && window.shown == text }
        idle()
    }

    private fun ActivityController<TextEditorActivity>.type(text: String) {
        field.setText(text)
        idle()
    }

    private fun ActivityController<TextEditorActivity>.leave() = apply {
        pause().stop()
        idle()
    }

    // After start() alone Robolectric would leave out the next onStop().
    private fun ActivityController<TextEditorActivity>.comeBack() = apply { restart().resume() }

    /** The card is swiped away, or the process ends: nobody asks about the text. */
    private fun ActivityController<TextEditorActivity>.end() {
        leave()
        destroy()
        idle()
    }

    private fun ActivityController<TextEditorActivity>.save() {
        get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
        val service = Robolectric.buildService(FileJobService::class.java).create()
        idleMainUntil { FileJobService.runningJobCount == 0 && !get().title.startsWith("*") }
        service.destroy()
        idle()
    }

    private fun ActivityController<TextEditorActivity>.discard() {
        (get().supportFragmentManager.fragments.first() as TextEditorFragment).finish()
        end()
    }

    /** All that lies in Ordo's own folders in plain sight. */
    private fun copiesOf(marker: String): List<String> = listOf(application.noBackupFilesDir, application.cacheDir).flatMap { root ->
        root.walkTopDown().filter { it.isFile && marker in it.readText() }.map { it.relativeTo(root).path }.toList()
    }

    private fun listed(): List<String> {
        TextDrafts.drain()
        return TextLibrary.drafts().map { it.path }
    }

    private fun dialogText(): String? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }
        ?.findViewById<android.widget.TextView>(android.R.id.message)?.text?.toString()

    @Test
    fun f01_aSecondWindowLeavesTheTextOfTheFirstAlone() {
        for (saves in listOf(true, false)) {
            val file = text("a$saves.txt", "Anfang")
            val first = open(file)
            val second = open(file)
            first.type("Anfang mit wichtigem Absatz $saves")
            first.end()
            second.type("Anfang!")
            second.leave()
            second.comeBack()
            if (saves) second.save() else second.discard()
            assertTrue("saved: $saves", copiesOf("wichtigem Absatz $saves").isNotEmpty())
            assertTrue(file.path in listed())
        }
    }

    /** It is not lost if another window takes it, but it is not that one's either. */
    @Test
    fun f01_theTextOfAnOpenWindowIsLeftToItAndSaid() {
        val file = text("a.txt", "eins")
        val first = open(file)
        first.type("eins und mehr")
        first.leave()
        val second = launch(file)
        idleMainUntil { second.field?.isShown == true }
        assertEquals("eins", second.shown)
        assertEquals(application.getString(R.string.text_editor_draft_more), ShadowToast.getTextOfLatestToast())
        second.discard()
        first.comeBack()
        assertEquals("eins und mehr", first.shown)
        first.end()
        assertEquals("eins und mehr", open(file).shown)
    }

    @Test
    fun f02_backWhileTheFileIsReadKeepsTheDraft() {
        val file = text("a.txt", "eins")
        open(file).run { type("unersetzlich"); end() }
        val gate = CountDownLatch(1)
        val reached = CountDownLatch(1)
        mockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
        try {
            every { any<java8.nio.file.Path>().writeStamp() } answers { reached.countDown(); gate.await(); callOriginal() }
            val next = launch(file)
            idleMainUntil { reached.count == 0L }
            next.get().onBackPressedDispatcher.onBackPressed()
            idle()
            assertTrue(next.get().isFinishing)
        } finally {
            gate.countDown()
            unmockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
        }
        idle()
        assertTrue(copiesOf("unersetzlich").isNotEmpty())
        assertEquals(listOf(file.path), listed())
    }

    /** A text whose file is gone, at the point where a new name has been chosen: the function takes it. */
    private fun saveAs(window: ActivityController<TextEditorActivity>, target: File) {
        window.get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
        idleMainUntil { shadowOf(window.get()).peekNextStartedActivityForResult() != null }
        val picker = shadowOf(window.get()).nextStartedActivityForResult
        shadowOf(window.get()).receiveResult(picker.intent, Activity.RESULT_OK, Intent().apply { extraPath = target.linux })
        idle()
    }

    @Test
    fun f03_saveAsLeavesTheDraftOfTheOtherFileAlone() {
        val a = text("a.txt", "Apfel")
        val b = text("b.txt", "Birne")
        open(a).run { type("Apfel neu"); end() }
        open(b).run { type("Birne neu"); end() }
        assertTrue(a.delete() && b.delete())
        val window = openDraft(a, "Apfel neu")
        saveAs(window, b)
        // Not the number of jobs: a second service here would count none while the save still runs in the first (red on GitHub, 30.12.2026).
        idleMainUntil { b.exists() && !window.model.isTextChanged.value }
        idle()
        assertEquals("the file; ${stateOf(window)}", "Apfel neu", b.readText())
        assertEquals("only the draft of the other file is left; ${stateOf(window)}", listOf(b.path to "Birne neu"), drafts())
    }

    private fun drafts(): List<Pair<String, String>> = TextDrafts.list().map { it.file.toString() to TextDrafts.read(it.id)!!.text }

    /** For a message that tells what is wrong, not only that something is. */
    private fun stateOf(window: ActivityController<TextEditorActivity>): String =
        "window at ${window.model.file.value}, changed ${window.model.isTextChanged.value}, save ${window.model.writeFileState.value.javaClass.simpleName}, " +
            "draft ${window.model.draftId}, drafts ${drafts()}"

    /**
     * Saved, and left before the window has heard of it: at once, or in the background, where it hears of nothing until it is seen again. What is in the file is not
     * listed as unsaved.
     */
    @Test
    fun aTextThatIsSavedIsNoDraftWhateverBecomesOfTheWindow() {
        for (isStopped in listOf(false, true)) {
            val file = text("$isStopped.txt", "eins")
            val window = open(file)
            window.type("eins zwei")
            val gate = CountDownLatch(1)
            mockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
            try {
                // The look at the file after the save takes its time.
                if (!isStopped) every { any<java8.nio.file.Path>().writeStamp() } answers { gate.await(); callOriginal() }
                io.mockk.mockkObject(InPlaceWriteJournal.Companion) {
                    val written = CountDownLatch(1)
                    val reached = CountDownLatch(1)
                    every { InPlaceWriteJournal.withReservation<Unit>(any(), any()) } answers { reached.countDown(); written.await(); callOriginal() }
                    window.get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
                    idleMainUntil { reached.count == 0L }
                    if (isStopped) window.leave()
                    written.countDown()
                    idleMainUntil { FileJobService.runningJobCount == 0 }
                }
                idle()
                assertEquals("eins zwei", file.readText())
                val before = stateOf(window)
                window.end()
                assertEquals("stopped before: $isStopped; $before", emptyList<Pair<String, String>>(), drafts())
            } finally {
                gate.countDown()
                unmockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
            }
            discardListed()
        }
    }

    @Test
    fun f03_saveAsDoesNotReplaceAFileThatCameAfterTheNameWasChosen() {
        val a = text("a.txt", "Apfel")
        open(a).run { type("Apfel neu"); end() }
        assertTrue(a.delete())
        val window = openDraft(a, "Apfel neu")
        val target = text("neu.txt", "fremd")
        saveAs(window, target)
        val service = Robolectric.buildService(FileJobService::class.java).create()
        repeat(50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(5) }
        assertEquals("fremd", target.readText())
        service.destroy()
    }

    @Test
    fun f06_aDraftThatCouldNotBeWrittenIsNotTakenForKept() {
        val file = text("a.txt", "eins")
        val window = open(file)
        window.type("alt")
        window.leave()
        window.comeBack()
        window.type("neu und wichtig")
        val aside = File(keptIn.parentFile, "aside")
        assertTrue(keptIn.renameTo(aside))
        keptIn.writeText("no folder: nothing can be written into it")
        window.leave()
        assertTrue(keptIn.delete() && aside.renameTo(keptIn))
        assertEquals("not kept while it cannot be", emptyList<String>(), copiesOf("neu und wichtig"))
        assertTrue("the last good one stays", copiesOf("alt").isNotEmpty())
        window.comeBack()
        window.end()
        assertTrue(copiesOf("neu und wichtig").isNotEmpty())
    }

    @Test
    fun f07_aFileThatReplacedAnotherDoesNotShowTheOthersDraftUnasked() {
        val a = text("A/a.txt", "Apfel")
        val b = text("B/a.txt", "Birne")
        open(a).run { type("Apfel neu"); end() }
        open(b).run { type("Birne neu"); end() }
        MoveFileJob(listOf(a.linux), File(storage, "B").linux)
            .runJobOk(ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) })
        idle()
        assertEquals("Apfel", b.readText())
        val window = open(b)
        assertTrue(window.shown, window.shown != "Birne neu")
        assertTrue(copiesOf("Apfel neu").isNotEmpty() && copiesOf("Birne neu").isNotEmpty())
        assertEquals("both are at the file", listOf(b.path, b.path), listed())
    }

    @Test
    fun f08_anOpenWindowFollowsItsFileAndIsClosedForTheVault() {
        val file = text("Arbeit/geheim.txt", "Patient")
        val window = open(file)
        window.leave()
        RenameFileJob(File(storage, "Arbeit").linux, "Archiv").runJobOk()
        val moved = File(storage, "Archiv/geheim.txt")
        assertEquals("Patient", moved.readText())
        MoveToVaultJob(listOf(moved.linux)).runJobOk()
        idle()
        assertFalse(moved.exists())
        assertTrue("the window with the text is closed", window.get().isFinishing)
    }

    @Test
    fun f08_whatIsTypedAfterARenameIsKeptAtTheNewName() {
        val file = text("alt.txt", "eins")
        val window = open(file)
        RenameFileJob(file.linux, "neu.txt").runJobOk()
        idle()
        window.type("eins zwei")
        window.end()
        assertEquals(listOf(File(storage, "neu.txt").path), listed())
    }

    private fun commands() = CommandRunner(
        storage, cameraNamed = false, fileKey = ::jvmFileKey,
        trash = { CommandRunner.Trashed(it, Trash.moveToTrash(it.linux)) },
        untrash = { entry ->
            Trash.putBack(File(entry.handle.toString()), entry.original)
        },
        onMoved = { from, to -> TextMemory.moved(from.linux, to.linux) }
    )

    @Test
    fun f09_undoOfACommandBringsTheDraftBack() {
        for (action in listOf("delete", "move")) {
            val file = text("$action/a.txt", "eins $action")
            open(file).run { type("getippt $action"); end() }
            val plan = CommandPlan(action, action, "Ziel")
            val seen = mapOf(file.path to CommandFiles.Seen(file.length(), file.lastModified(), jvmFileKey(file)))
            val journal = commands().run(plan, file.parentFile!!, File(storage, "Ziel"), listOf(file), emptyMap(), seen)
            assertEquals(1, journal.done)
            assertFalse(file.exists())
            assertEquals(1, commands().undo(journal))
            assertTrue(file.exists())
            idle()
            assertTrue("$action: ${listed()}", file.path in listed())
        }
    }

    /** The process ends between the move of a file to another volume and that of its draft. */
    @Test
    fun f10_aDraftLeftBehindIsFoundAtItsFileAndNotAtAnother() {
        val old = text("Briefe/a.txt", "Brief")
        open(old).run { type("Brief weiter"); end() }
        val new = File(card, "a.txt")
        old.copyTo(new)
        assertTrue(old.delete())
        old.writeText("ganz anders")
        val other = open(old)
        assertEquals("ganz anders", other.shown)
        other.end()
        // It could be a copy just as well: the text stays under its last name.
        assertEquals("Brief", open(new).shown)
        assertEquals(listOf(old.path), listed())
        assertTrue(old.delete())
        openDraft(new, "Brief weiter")
    }

    @Test
    fun f10_aDraftKnownByAnAliasFollowsItsFile() {
        val file = text("a.txt", "eins")
        val alias = Paths.get("/sdcard/a.txt")
        open(file).run { type("getippt"); end() }
        assertTrue(file.renameTo(File(storage, "b.txt")))
        TextMemory.moved(alias, Paths.get("/sdcard/b.txt"))
        idle()
        assertEquals(listOf(File(storage, "b.txt").path), listed())
    }

    @Test
    fun f11_noOlderCopyIsLeftBesideTheVault() {
        val marker = "Patient Müller\n"
        val file = text("geheim.txt", "eins")
        val window = open(file)
        window.type(marker.repeat(8_000))
        window.pause().stop().saveInstanceState(Bundle())
        idle()
        window.destroy()
        // As "Discard" on the first page of Ordo Text, for all it lists.
        discardListed()
        MoveToVaultJob(listOf(file.linux)).runJobOk()
        idle()
        assertFalse(file.exists())
        assertEquals(emptyList<String>(), copiesOf(marker))
    }

    private fun discardListed() {
        TextDrafts.drain()
        TextDrafts.list().forEach { TextDrafts.forget(it.id) }
        TextDrafts.drain()
    }

    // The journal of the app's first test would write into that test's folder.
    private fun InPlaceWriteJournal.moveTo(directory: File) =
        InPlaceWriteJournal::class.java.getDeclaredField("directory").apply { isAccessible = true }.set(this, directory)

    @Test
    fun f12_theRecoveryCopyOfACutOffSaveGoesIntoTheVaultToo() {
        val file = text("geheim.txt", "Pat")
        val journal = File(application.noBackupFilesDir, "in-place-writes").apply { mkdirs() }
        inPlaceWrites.moveTo(journal)
        File(journal, "save-1.old").writeText("Patient Müller")
        File(journal, "save-1.old.record").outputStream().use {
            Properties().apply {
                setProperty("target", file.path); setProperty("size", "15"); setProperty("time", "0")
                setProperty("old", "15:00"); setProperty("new", "9:00"); setProperty("kept", "true")
            }.store(it, null)
        }
        // Moved since, it is still known whose copy it is.
        RenameFileJob(file.linux, "umbenannt.txt").runJobOk()
        MoveToVaultJob(listOf(File(storage, "umbenannt.txt").linux)).runJobOk()
        idle()
        assertFalse(File(storage, "umbenannt.txt").exists())
        assertEquals(emptyList<String>(), copiesOf("Patient Müller"))
        val vault = me.zhanghai.android.files.vault.Vault.store
        assertEquals(setOf("umbenannt.txt", "umbenannt (Original).txt"), vault.entries().map { File(it.originalPath).name }.toSet())
        assertEquals(setOf("Pat", "Patient Müller"), vault.entries().map { entry -> vault.open(entry).use { it.readBytes().decodeToString() } }.toSet())
    }

    @Test
    fun f14_anOlderStateDoesNotReplaceANewerDraft() {
        val file = text("a.txt", "null")
        val first = open(file)
        first.type("eins")
        val state = Bundle()
        first.pause().stop().saveInstanceState(state)
        idle()
        first.destroy()
        val second = open(file)
        second.type("eins zwei drei")
        second.end()
        val again = open(file, state)
        again.type(again.shown + " vier")
        again.end()
        assertTrue("the newer text is still there", copiesOf("eins zwei drei").isNotEmpty())
    }

    /** The state of Ordo 1.4.0, which had no digest in every case. */
    private fun stateOf140(file: File, text: String?, fileName: String? = null, stamp: Pair<FileTime, Long>) = Bundle().also { state ->
        // The fragment's part of it is made by the editor, and then changed to what 1.4.0 wrote.
        open(file).run { pause().stop().saveInstanceState(state); idle(); destroy() }
        val saved = fragmentState(state)
        saved.putString("encoding", "UTF-8")
        text?.let { saved.putString("unsaved_text", it) }
        fileName?.let { saved.putString("unsaved_text_file", it) }
        saved.putLong("draft_stamp_millis", stamp.first.toMillis())
        saved.putLong("draft_stamp_size", stamp.second)
    }

    @Suppress("DEPRECATION")
    private fun fragmentState(state: Bundle): Bundle {
        fun find(bundle: Bundle): Bundle? {
            bundle.classLoader = javaClass.classLoader
            if (bundle.containsKey("encoding")) return bundle
            return bundle.keySet().toList().firstNotNullOfOrNull { key -> (bundle.get(key) as? Bundle)?.let(::find) }
        }
        return find(state)!!
    }

    @Test
    fun f15_anOldDraftWithoutADigestNeverReplacesANewerFileUnasked() {
        val file = text("a.txt", "ABC")
        assertTrue(file.setLastModified(1_700_000_000_000))
        val stamp = file.linux.writeStamp()!!
        val state = stateOf140(file, "ABC!", stamp = stamp)
        file.writeText("XYZ")
        assertTrue(file.setLastModified(stamp.first.toMillis()))
        assertEquals(stamp, file.linux.writeStamp())
        val window = open(file, state)
        assertEquals("it asks first", "XYZ", window.shown)
        assertTrue(dialogText() != null)
        assertTrue("both are there", copiesOf("ABC!").isNotEmpty())
    }

    @Test
    fun f17_whatWasRememberedDoesNotComeBackOnceThatIsOff() {
        val file = text("a.txt", "eins")
        TextPlaceStore.leave(file.linux, edited = true) { 3 }
        FilePlaceStore.drain()
        MoveToVaultJob(listOf(file.linux)).runJobOk()
        try {
            Settings.TEXT_REMEMBER_EDITED.putValue(false)
            val entries = me.zhanghai.android.files.vault.Vault.store.entries()
            me.zhanghai.android.files.filejob.RestoreVaultJob(entries).runJobOk()
            assertTrue(file.exists())
            assertEquals(emptyList<String>(), TextLibrary.edited().map { it.path })
        } finally {
            Settings.TEXT_REMEMBER_EDITED.putValue(true)
        }
    }

    @Test
    fun f17_theLastEditedComesFirstAlsoAfterTheClockWasSetBack() {
        val store = TextPlaceStore(application)
        val tomorrow = System.currentTimeMillis() + 86_400_000
        val files = (0..8).map { text("$it.txt", "x") }
        for (i in 0..7) store.save(files[i].linux.toUri().toString(), i, tomorrow + i)
        store.save(files[8].linux.toUri().toString(), 8, tomorrow - 86_400_000)
        assertEquals("8.txt", TextLibrary.edited().first().name)
        assertEquals("7.txt", TextLibrary.edited()[1].name)
    }

    @Test
    fun f19_forgettingWhatWasEditedDoesNotWaitForTheDisk() {
        val gate = CountDownLatch(1)
        val store = TextPlaceStore(application)
        store.save(text("a.txt", "x").linux.toUri().toString(), 1)
        val busy = Thread { store.saveAll(gate) }.apply { start() }
        val cleared = Thread { store.clear() }.apply { start() }
        cleared.join(2_000)
        val waited = cleared.isAlive
        gate.countDown()
        busy.join()
        cleared.join()
        assertFalse(waited)
    }

    private fun FilePlaceStore.saveAll(gate: CountDownLatch) = scheduleRename { gate.await(); me.zhanghai.android.files.viewer.Renamed.Same }

    private fun draft(file: File, text: String): () -> TextDraft {
        val place = TextPlace(file.linux)
        return { TextDraft(TextOrigin(place.name, place.node, null, place.size, place.digest), "UTF-8", 0, text) }
    }

    /**
     * The process ends before each single change that [action] makes on the disk, or the power goes. What is found then, by the drafts and by looking into
     * the files, are texts in [allowed], one of them at least; and nothing lies there that the drafts do not know of.
     */
    private fun atEveryStep(what: String, allowed: Set<List<String>>, start: () -> Unit, action: () -> Unit) {
        for (powerCut in listOf(false, true)) {
            start()
            val states = TextDrafts.onWorker {
                val steps = DiskSteps(listOf(application.noBackupFilesDir, storage), powerCut)
                steps.record(action)
            }
            assertTrue("$what: ${states.size}", states.size > 1)
            for ((i, state) in states.withIndex()) {
                state.putBack()
                TextDrafts.startAgain()
                val found = TextDrafts.list().map { "${it.file.fileName}=${TextDrafts.read(it.id)?.text}" }.sorted()
                assertTrue("$what, power cut $powerCut, step $i, before ${state.before}: $found", found in allowed)
                assertEquals("$what, step $i: nothing unknown lies there", found.size, keptIn.list()!!.size)
            }
            TextDrafts.list().forEach { TextDrafts.forget(it.id) }
        }
    }

    @Test
    fun f05_whenTheProcessEndsAtAnyStepADraftIsThereWholeOrNotYet() {
        val (a, b) = text("a.txt", "Apfel") to File(storage, "b.txt")
        fun kept(vararg texts: String) = texts.toList()
        fun first() = TextDrafts.keep("a", draft = draft(a, "eins"))
        atEveryStep("the first one", setOf(kept(), kept("a.txt=eins")), {}) { first() }
        atEveryStep("the next one", setOf(kept("a.txt=eins"), kept("a.txt=zwei \ud83d")), ::first) { TextDrafts.keep("a", draft = draft(a, "zwei \ud83d")) }
        atEveryStep("renamed", setOf(kept("a.txt=eins"), kept("b.txt=eins")), ::first) { TextMemory.moved(a.linux, b.linux) }
        atEveryStep("forgotten", setOf(kept("a.txt=eins"), kept()), ::first) { TextDrafts.forget("a") }
    }

    /** Large text of Ordo 1.4.0 lay in the cache, its name in the state of the window. */
    @Test
    fun aTextOfOrdo140ComesBackAndStaysOutOfTheWayOfTheVault() {
        val (small, large) = text("klein.txt", "eins") to text("gross.txt", "eins")
        for (file in listOf(small, large)) assertTrue(file.setLastModified(1_700_000_000_000))
        val typed = "Zeile äöü\n".repeat(20_000)
        val name = "0b1c2d3e-0000-4000-8000-000000000000.draft"
        val stamp = small.linux.writeStamp()!!
        val states = listOf(stateOf140(small, "getippt", stamp = stamp), stateOf140(large, null, name, stamp))
        cachedIn.mkdirs()
        File(cachedIn, name).writeText(typed)
        TextDrafts.startAgain()
        // Nobody knows yet whose it is: it could be this one's.
        val picture = text("bild.jpg", "x")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }
        MoveToVaultJob(listOf(small.linux, picture.linux)).runJobOk(prompts)
        assertEquals(1, prompts.errors.size)
        assertTrue(small.exists() && !picture.exists())
        assertEquals(1, listed().size)
        for ((file, state, text) in listOf(Triple(small, states[0], "getippt"), Triple(large, states[1], typed))) {
            // Without a digest it asks.
            val window = open(file, state)
            assertEquals("eins", window.shown)
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            idleMainUntil { window.shown == text }
            window.end()
        }
        assertEquals(setOf(small.path, large.path), listed().toSet())
        discardListed()
        MoveToVaultJob(listOf(small.linux, large.linux)).runJobOk()
        assertFalse(small.exists() || large.exists())
        assertEquals(emptyList<String>(), copiesOf("getippt") + copiesOf("Zeile äöü"))
    }

    /** The vault says why it does not take a file, and leads to the text that is in its way. */
    @Test
    fun theVaultLeadsToTheUnsavedText() {
        val file = text("a.txt", "eins")
        open(file).run { type("getippt"); end() }
        val draft = TextDrafts.list().single().id
        val prompts = ScriptedPrompts()
        prompts.onError = { _, message ->
            assertTrue(message, application.getString(R.string.file_job_reason_unsaved_text) in message)
            me.zhanghai.android.files.filejob.ErrorResult(FileJobErrorAction.POSITIVE, false)
        }
        MoveToVaultJob(listOf(file.linux)).runJobOk(prompts)
        assertTrue(file.exists())
        val intent = shadowOf(application as android.app.Application).nextStartedActivity
        assertEquals(TextEditorActivity::class.java.name, intent.component!!.className)
        controllers += Robolectric.buildActivity(TextEditorActivity::class.java, intent)
        val window = controllers.last().setup()
        idleMainUntil { window.field?.isShown == true && window.shown == "getippt" }
        idle()
        assertEquals("it belongs to this window now", draft, window.model.ownDraft)
        window.discard()
        MoveToVaultJob(listOf(file.linux)).runJobOk()
        assertFalse(file.exists())
    }

    /** The proof is the save of this very window, not that the file holds the same (k3). */
    @Test
    fun whoSavesAndIsGoneBeforeTheEditorHearsOfItLeavesNoDraft() {
        val file = text("a.txt", "eins")
        val window = open(file)
        window.type("eins zwei")
        val gate = CountDownLatch(1)
        val reached = CountDownLatch(1)
        val service = Robolectric.buildService(FileJobService::class.java).create()
        io.mockk.mockkObject(InPlaceWriteJournal.Companion) {
            every { InPlaceWriteJournal.withReservation<Unit>(any(), any()) } answers { reached.countDown(); gate.await(); callOriginal() }
            window.get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
            idleMainUntil { reached.count == 0L }
            window.end()
            assertEquals(listOf("eins zwei"), onDisk())
            gate.countDown()
            idleMainUntil { FileJobService.runningJobCount == 0 }
        }
        assertEquals("eins zwei", file.readText())
        service.destroy()
        idle()
        assertEquals(emptyList<String>(), onDisk())
    }

    /** In the trash it is not listed, but it is there again with the file, under another name it is asked about; deleted for good, the text stays. */
    @Test
    fun theTrashAndBack() {
        val file = text("a.txt", "eins")
        open(file).run { type("getippt"); end() }
        fun trash(file: File): File {
            DeleteFileJob(listOf(file.linux)).runJobOk()
            idle()
            return Trash.entries().single().file
        }
        val payload = trash(file)
        assertEquals(emptyList<String>(), listed())
        open(text("a.txt", "neu")).run {
            assertEquals("another file under the name is another file", "neu", shown)
            end()
        }
        val other = File(storage, "b.txt")
        // As by another app, or when the process ended right after the move.
        assertTrue(payload.renameTo(other))
        assertEquals("it has no other name than the old one now", listOf(file.path), listed())
        openDraft(other, "getippt").run { type("getippt!"); end() }
        assertEquals(listOf(other.path), listed())
        Trash.entries().forEach { Trash.removeInfo(it.infoFile) }
        val again = trash(other)
        DeleteFileJob(listOf(again.linux), permanently = true).runJobOk()
        idle()
        assertEquals("what was typed was not deleted with it", listOf(other.path), listed())
    }

    /** 100 drafts and 100 moves: the folder is read once, the drafts of the other files never. */
    @Test
    fun f18_theDraftsAreNotReadAgainForEveryMove() {
        val files = (0 until 100).map { text("d$it.txt", "x$it") }
        files.forEachIndexed { i, file -> TextDrafts.keep("$i", draft = draft(file, "t$i")) }
        TextDrafts.startAgain()
        val calls = mutableListOf<String>()
        TextDrafts.onWorker {
            DiskSteps.watch({ if (keptIn.path in "$it" || it.isRead) calls += "$it" }) {
                for (i in 0 until 100) TextMemory.moved(File(storage, "x$i").linux, File(storage, "y$i").linux)
                repeat(100) { TextDrafts.list() }
            }
        }
        assertTrue("${calls.size}: ${calls.take(5)}", calls.size < 3 * 100)
        TextDrafts.onWorker { calls.clear(); DiskSteps.watch({ calls += "$it" }) { TextMemory.moved(files[7].linux, File(storage, "neu.txt").linux) } }
        assertTrue("only the one that moved: $calls", calls.size < 12)
        assertEquals("t7", TextDrafts.read(TextDrafts.find(File(storage, "neu.txt").linux).single().id)!!.text)
    }

    /**
     * Two windows, and whatever one can do with them and the file, in any order. After every step each text that was typed and neither saved nor thrown away is
     * in a window that is open, or in the list, or with its file in the trash.
     */
    @Test
    fun whateverHappensNoTypedTextIsLost() {
        for (seed in 1..SEEDS) {
            val random = Random(seed)
            val log = mutableListOf<String>()
            var file = text("s$seed/a.txt", "Anfang $seed")
            var trashed: File? = null
            val windows = arrayOfNulls<ActivityController<TextEditorActivity>>(2)
            // What each window or draft holds that nobody may lose.
            val precious = mutableSetOf<String>()
            var count = 0
            fun settle() {
                ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.let { dialog ->
                    // Asked which text is wanted.
                    val answer = if (random.nextBoolean()) AlertDialog.BUTTON_POSITIVE else AlertDialog.BUTTON_NEGATIVE
                    (dialog as AlertDialog).getButton(answer)?.takeIf { it.visibility == android.view.View.VISIBLE }?.performClick() ?: dialog.dismiss()
                    log += "answer $answer"
                }
                idle()
                Thread.sleep(20)
                idle()
            }
            repeat(25) {
                val i = random.nextInt(2)
                val window = windows[i]
                when (random.nextInt(10)) {
                    0, 1 -> if (window == null && file.exists()) {
                        log += "open $i"
                        windows[i] = open(file)
                        settle()
                    }
                    2, 3, 4 -> if (window != null) {
                        val before = window.shown
                        val text = "Text ${++count} von $seed"
                        log += "type $i: $text for $before"
                        window.type(text)
                        // Typed over by the user's own hand.
                        precious -= before
                        precious += text
                    }
                    5 -> if (window != null && file.exists() && window.get().title.startsWith("*")) {
                        log += "save $i"
                        val text = window.shown
                        window.trySave()
                        if (file.exists() && file.readText() == text) precious -= text
                    }
                    6 -> if (window != null) {
                        log += "discard $i"
                        if (window.get().title.startsWith("*")) precious -= window.shown
                        window.discard()
                        windows[i] = null
                    }
                    7 -> if (file.exists()) {
                        val name = "${random.nextInt(1000)}.txt"
                        log += "rename $name"
                        RenameFileJob(file.linux, name).runJobOk()
                        file = File(file.parentFile, name)
                        idle()
                    } else trashed?.let { payload ->
                        log += "restore"
                        assertTrue(Trash.putBack(payload, file))
                        trashed = null
                        idle()
                    }
                    8 -> if (file.exists() && trashed == null) {
                        log += "trash"
                        trashed = File(Trash.moveToTrash(file.linux).toString())
                        idle()
                    }
                    9 -> {
                        log += "end of the process"
                        val states = windows.map { it?.let { window -> Bundle().also { window.pause().stop().saveInstanceState(it) } } }
                        idle()
                        windows.forEachIndexed { n, it ->
                            it?.destroy()
                            windows[n] = null
                        }
                        idle()
                        TextDrafts.startAgain()
                        for (n in 0..1) if (states[n] != null && random.nextBoolean() && file.exists()) {
                            log += "window $n comes back"
                            windows[n] = open(file, states[n])
                            settle()
                        }
                    }
                }
                val found = windows.filterNotNull().map { it.shown } +
                    TextDrafts.onWorker { keptIn.list().orEmpty().toList() }.map { TextDrafts.read(it.removeSuffix(".draft"))!!.text }
                assertEquals("seed $seed after ${log.joinToString("; ")}", emptySet<String>(), precious - found.toSet())
                if (trashed == null) {
                    val open = windows.filterNotNull().map { it.shown }
                    val listedTexts = TextDrafts.list().map { TextDrafts.read(it.id)!!.text }
                    assertEquals("in sight, seed $seed after ${log.joinToString("; ")}", emptySet<String>(), precious - open.toSet() - listedTexts.toSet())
                }
            }
            windows.forEach { it?.end() }
            TextDrafts.list().forEach { TextDrafts.forget(it.id) }
        }
    }

    /** Saves; asked whether to replace what is there by now, it does. */
    private fun ActivityController<TextEditorActivity>.trySave() {
        get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
        val service = Robolectric.buildService(FileJobService::class.java).create()
        val end = System.nanoTime() + 1_500_000_000
        while (System.nanoTime() < end && get().title.startsWith("*")) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        service.destroy()
        idle()
    }

    // The findings of the second review (30.12.2026).

    private val ActivityController<TextEditorActivity>.fragment get() = get().supportFragmentManager.fragments.first() as TextEditorFragment
    private val ActivityController<TextEditorActivity>.model get() = androidx.lifecycle.ViewModelProvider(fragment)[TextEditorViewModel::class.java]

    private fun answer(button: Int) {
        idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Holds up the worker until the function returned is called. */
    private fun holdWorker(): () -> Unit {
        val gate = CountDownLatch(1)
        val worker = TextDrafts::class.java.getDeclaredField("worker").apply { isAccessible = true }.get(TextDrafts) as java.util.concurrent.ExecutorService
        worker.execute { gate.await() }
        return gate::countDown
    }

    /** Every text that a new process would find. */
    private fun onDisk(): List<String> {
        TextDrafts.startAgain()
        return TextDrafts.list().map { TextDrafts.read(it.id)!!.text }.sorted()
    }

    private fun whileKeepingFails(block: () -> Unit) {
        TextDrafts.drain()
        val aside = File(keptIn.parentFile, "aside")
        val wasThere = keptIn.exists()
        if (wasThere) assertTrue(keptIn.renameTo(aside))
        keptIn.writeText("no folder: nothing can be written into it")
        block()
        TextDrafts.drain()
        assertTrue(keptIn.delete())
        if (wasThere) assertTrue(aside.renameTo(keptIn))
    }

    @Test
    fun k1_whatIsTypedWhileADraftIsTakenReplacesNothing() {
        val file = text("a.txt", "alt")
        open(file).run { type("unersetzlich"); end() }
        file.writeText("heutiger Stand")
        val window = open(file)
        val release = holdWorker()
        answer(AlertDialog.BUTTON_POSITIVE)
        val types = window.field.isEnabled
        if (types) window.field.setText("heutiger Stand mit Ergänzung")
        window.pause().stop()
        release()
        // The process ends before the main thread hears of anything.
        assertEquals(if (types) listOf("heutiger Stand mit Ergänzung", "unersetzlich") else listOf("unersetzlich"), onDisk())
    }

    /** Typed before the question came up: a draft of its own. */
    @Test
    fun k1_whatWasTypedBeforeTheAnswerStays() {
        val file = text("a.txt", "alt")
        open(file).run { type("unersetzlich"); end() }
        file.writeText("heutiger Stand")
        val window = open(file)
        window.type("schon getippt")
        answer(AlertDialog.BUTTON_POSITIVE)
        idleMainUntil { window.shown == "unersetzlich" }
        assertTrue(window.field.isEnabled)
        window.end()
        assertEquals(listOf("schon getippt", "unersetzlich"), onDisk())
    }

    @Test
    fun k2_aCopyDoesNotTakeTheDraftOfAFileThatIsGone() {
        val a = text("Arbeit/Vertrag.txt", "Standardvertrag")
        val b = text("Privat/Vorlage.txt", "Standardvertrag")
        open(a).run { type("Standardvertrag für Frau Müller"); end() }
        assertTrue(a.delete())
        assertEquals("Standardvertrag", open(b).shown)
        assertEquals(listOf(a.path), listed())
    }

    @Test
    fun k2_theNumberOfAFileIsNoProof() {
        val b = text("b.txt", "anders")
        TextDrafts.keep("a") { TextDraft(TextOrigin(nameOf(File(storage, "weg.txt").linux), TextPlace(b.linux).node, null, 0, null), "UTF-8", 0, "fremd") }
        assertEquals("anders", open(b).shown)
        mockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
        try {
            every { any<java8.nio.file.Path>().writeStamp() } answers { throw java.io.IOException("unreadable") }
            val window = launch(b)
            idleMainUntil { window.model.textState.value is me.zhanghai.android.files.util.DataState.Error }
            idle()
            assertTrue(window.shown, window.shown != "fremd")
        } finally {
            unmockkStatic("me.zhanghai.android.files.filejob.FileJobsKt")
        }
    }

    @Test
    fun k3_aDraftDoesNotGoBecauseAFileHoldsTheSame() {
        val a = text("a.txt", "Entwurfsvorlage")
        open(a).run { type("fertig"); end() }
        assertTrue(a.renameTo(File(storage, "b.txt")))
        a.writeText("fertig")
        open(a).end()
        assertEquals(listOf("fertig"), onDisk())
    }

    @Test
    fun k4_deletingAFileLeavesTheDraftUnderNotSaved() {
        val a = text("A/Brief.txt", "Brief")
        open(a).run { type("Brief weiter"); end() }
        assertTrue(a.renameTo(File(storage, "Brief.txt")))
        a.writeText("ganz anders")
        DeleteFileJob(listOf(a.linux), permanently = true).runJobOk()
        idle()
        assertFalse(a.exists())
        assertEquals(listOf(a.path), listed())
        assertEquals(listOf("Brief weiter"), onDisk())
    }

    @Test
    fun h1_aMoveThatIsCancelledEarlyHoldsNothingBack() {
        val file = text("a.txt", "eins")
        val release = holdWorker()
        var error: Throwable? = null
        val job = Thread { error = runCatching { TextEditorActivity.prepareVaultMove(file.linux) }.exceptionOrNull() }.apply { start() }
        while (job.state != Thread.State.WAITING && job.isAlive) Thread.sleep(5)
        job.interrupt()
        job.join(5_000)
        release()
        assertTrue("$error", error is java.io.InterruptedIOException)
        TextDrafts.keep("a", draft = draft(file, "getippt"))
        assertEquals(listOf("getippt"), onDisk())
        TextDrafts.forget("a")
        TextEditorActivity.prepareVaultMove(file.linux)
        TextEditorActivity.finishVaultMove(file.linux, false)
    }

    @Test
    fun h2_whatWaitsForTheVaultIsNotTakenForKept() {
        val file = text("a.txt", "eins")
        TextEditorActivity.prepareVaultMove(file.linux)
        val told = mutableListOf<Boolean>()
        TextDrafts.keep("a", { told += it }, draft = draft(file, "zwei"))
        idle()
        assertEquals("not yet", emptyList<Boolean>(), told)
        whileKeepingFails { TextEditorActivity.finishVaultMove(file.linux, false); idle() }
        assertEquals(listOf(false), told)
    }

    @Test
    fun h3_theLastStateWinsAlsoWhenItIsTheOneBefore() {
        val file = text("a.txt", "null")
        val window = open(file)
        window.type("eins")
        window.leave().comeBack()
        val release = holdWorker()
        window.field.setText("eins zwei")
        window.pause().stop()
        window.comeBack()
        window.field.setText("eins")
        window.pause().stop()
        release()
        assertEquals(listOf("eins"), onDisk())
    }

    @Test
    fun h4_anOlderStateIsNotTakenForTheLastOne() {
        val file = text("a.txt", "null")
        val window = open(file)
        window.type("alt")
        window.leave().comeBack()
        window.type("neu und wichtig")
        val state = Bundle()
        Thread.sleep(5)
        whileKeepingFails { window.pause().stop().saveInstanceState(state); idle(); window.destroy() }
        TextDrafts.startAgain()
        ShadowDialog.reset()
        val again = open(file, state)
        assertEquals("alt", again.shown)
        assertTrue("it is said that something newer is lost", dialogText() != null)
    }

    @Test
    fun h5_anotherDraftIsNotTakenForTheOneThatIsGone() {
        val file = text("a.txt", "null")
        val (first, second) = open(file) to open(file)
        first.type("A")
        second.type("B")
        val state = Bundle()
        first.pause().stop().saveInstanceState(state)
        idle()
        first.destroy()
        second.end()
        TextDrafts.list().filter { TextDrafts.read(it.id)!!.text == "A" }.forEach { TextDrafts.forget(it.id) }
        assertEquals("null", open(file, state).shown)
        assertEquals(listOf("B"), onDisk())
    }

    @Test
    fun h6_reloadingLeavesADraftThatIsOnItsWay() {
        val file = text("a.txt", "eins")
        open(file).run { type("unersetzlich"); end() }
        val gate = CountDownLatch(1)
        mockkStatic("me.zhanghai.android.files.viewer.text.TextEditorViewModelKt")
        try {
            every { decodeText(any(), any()) } answers { gate.await(); callOriginal() }
            val window = launch(file)
            idleMainUntil { window.model.takenDraft.value != null }
            window.fragment.reload()
            TextDrafts.drain()
            assertTrue(copiesOf("unersetzlich").isNotEmpty())
        } finally {
            gate.countDown()
            unmockkStatic("me.zhanghai.android.files.viewer.text.TextEditorViewModelKt")
        }
    }

    @Test
    fun h7_aTextOfOrdo140IsShownAndStaysWhenTheDiskIsFull() {
        val file = text("a.txt", "Vorlage")
        val old = stateOf140(file, "Bitte unbedingt heute überweisen", stamp = file.linux.writeStamp()!!)
        val state = Bundle()
        TextDrafts.startAgain()
        whileKeepingFails {
            val window = open(file, old)
            answer(AlertDialog.BUTTON_POSITIVE)
            idleMainUntil { window.shown == "Bitte unbedingt heute überweisen" }
            window.pause().stop().saveInstanceState(state)
            idle()
            window.destroy()
        }
        TextDrafts.startAgain()
        val again = open(file, state)
        answer(AlertDialog.BUTTON_POSITIVE)
        idleMainUntil { again.shown == "Bitte unbedingt heute überweisen" }
        again.end()
        assertEquals(listOf("Bitte unbedingt heute überweisen"), onDisk())
    }

    @Test
    fun h7_aLargeTextOfOrdo140ThatCannotBeMovedIsKnown() {
        val file = text("a.txt", "eins")
        val name = "0b1c2d3e-0000-4000-8000-000000000001.draft"
        cachedIn.mkdirs()
        File(cachedIn, name).writeText("groß")
        TextDrafts.startAgain()
        TextDrafts.onWorker {
            DiskSteps.watch({ if (it.renameTarget != null) it.fail(java.io.IOException("No space left on device")) }) { TextDrafts.list() }
        }
        assertEquals(listOf("groß"), TextDrafts.list().map { TextDrafts.read(it.id)!!.text })
        assertTrue(refusedByVault(file))
    }

    private fun refusedByVault(file: File): Boolean {
        val prompts = ScriptedPrompts().apply { onError = { _, _ -> me.zhanghai.android.files.filejob.ErrorResult(FileJobErrorAction.NEUTRAL, false) } }
        MoveToVaultJob(listOf(file.linux)).runJob(prompts)
        ShadowToast.reset()
        return prompts.errors.size == 1 && file.exists()
    }

    /** As the builds between 29. and 30.12.2026 kept it. */
    @Test
    fun h8_aDraftInTwoFilesBecomesOne() {
        val file = text("a.txt", "eins")
        val key = "ab".repeat(32)
        keptIn.mkdirs()
        File(keptIn, "$key.draft").writeText("getippt\nzwei")
        File(keptIn, "$key-a.draft").writeText(org.json.JSONObject().put("path", file.path).put("time", 5L).put("encoding", "UTF-16LE").put("line", 1)
            .put("stampMillis", 7L).put("stampSize", 4L).put("digest", TextPlace(file.linux).digest!!.base64()).toString())
        repeat(2) {
            TextDrafts.startAgain()
            val entry = TextDrafts.list().single()
            assertEquals(file.path, entry.file.toString())
            TextDrafts.read(entry.id)!!.run { assertEquals(listOf("getippt\nzwei", "UTF-16LE", 1, TextPlace(file.linux).digest),
                listOf(text, encoding, line, origin.digest)) }
        }
    }

    @Test
    fun h9_aDraftOfTheSameFileUnderAForeignAddressIsAskedAbout() {
        val file = text("Documents/Arztbrief.txt", "Befund")
        val other = text("Documents/Zettel.txt", "Milch")
        val foreign = "content://com.example.documents/document/primary%3ADocuments%2FArztbrief.txt"
        for ((size, digest) in listOf(6L to TextPlace(file.linux).digest, 3L to null)) {
            TextDrafts.keep("a") { TextDraft(TextOrigin(foreign, null, null, size, digest), "UTF-8", 0, "Patient Müller") }
            assertTrue(refusedByVault(file))
            assertEquals("a", TextDrafts.list().single().id)
        }
        assertFalse("not every file", refusedByVault(other))
    }

    @Test
    fun h10_aDraftThatCannotBeDeletedStaysInTheWayOfTheVault() {
        val file = text("a.txt", "eins")
        TextDrafts.keep("a", draft = draft(file, "Patient Müller"))
        TextDrafts.onWorker {
            DiskSteps.watch({ if (it.method == "io.File.delete") it.fail(java.io.IOException("I/O error")) }) { TextDrafts.forget("a") }
        }
        assertTrue(copiesOf("Patient Müller").isNotEmpty())
        assertTrue(refusedByVault(file))
        TextDrafts.forget("a")
        assertFalse(refusedByVault(file))
    }

    @Test
    fun h10_aFolderThatCannotBeReadIsNotEmpty() {
        val file = text("a.txt", "eins")
        TextDrafts.keep("a", draft = draft(file, "Patient Müller"))
        TextDrafts.startAgain()
        org.junit.Assume.assumeTrue(keptIn.setReadable(false) && keptIn.list() == null)
        try {
            assertTrue(refusedByVault(file))
        } finally {
            keptIn.setReadable(true)
        }
        assertEquals(listOf(file.path), listed())
    }

    @Test
    fun h11_theVaultAsksAlsoWhenTheOldNameHoldsTheSameAgain() {
        val old = text("Briefe/a.txt", "Vorlage")
        open(old).run { type("vertraulich"); end() }
        val new = File(card, "a.txt")
        old.copyTo(new)
        assertTrue(old.delete())
        old.writeText("Vorlage")
        assertTrue(refusedByVault(new))
        assertEquals("but opening it shows what it is", "Vorlage", open(new).shown)
    }

    @Test
    fun h12_theRecoveryCopyIsKnownByEveryNameOfTheFile() {
        val file = text("geheim.txt", "Pat")
        val journal = File(application.noBackupFilesDir, "in-place-writes").apply { mkdirs() }
        inPlaceWrites.moveTo(journal)
        File(journal, "save-1.old").writeText("Patient Müller")
        File(journal, "save-1.old.record").outputStream().use {
            Properties().apply {
                setProperty("target", "/sdcard/geheim.txt"); setProperty("size", "15"); setProperty("time", "0")
                setProperty("old", "15:00"); setProperty("new", "9:00"); setProperty("kept", "true")
            }.store(it, null)
        }
        MoveToVaultJob(listOf(file.linux)).runJobOk()
        assertFalse(file.exists())
        assertEquals(emptyList<String>(), copiesOf("Patient Müller"))
    }

    @Test
    fun h13_aNamelessTextIsAskedAboutWhateverTheFileHasBecome() {
        cachedIn.mkdirs()
        File(cachedIn, "0b1c2d3e-0000-4000-8000-000000000002.draft").writeText("Patient Müller")
        TextDrafts.startAgain()
        assertTrue(refusedByVault(text("geheim.dat", "x")))
        assertTrue(refusedByVault(text("gross.txt", "x".repeat(1_100_000))))
        assertFalse("a picture was never written on", refusedByVault(text("bild.jpg", "x")))
    }

    @Test
    fun h14_aHiddenNameInAForeignAddressIsNotListed() {
        fun keep(id: String, name: String) = TextDrafts.keep(id) { TextDraft(TextOrigin(name, null, null, 0, null), "UTF-8", 0, id) }
        keep("a", "content://com.example.documents/document/primary%3ADocuments%2F.geheim.txt")
        keep("b", "content://com.example.documents/document/primary%3ADocuments%2FBrief%20an%20M.txt")
        TextDrafts.drain()
        assertEquals(listOf("Brief an M.txt"), TextLibrary.drafts().map { it.name })
    }

    @Test
    fun m1_twoDraftsOfTheSameLineAreToldApart() {
        val file = text("a.txt", "Vertrag")
        TextDrafts.keep("a", draft = draft(file, "Vertrag genehmigt"))
        TextDrafts.keep("b", draft = draft(file, "Vertrag abgelehnt"))
        val window = open(file)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        fun buttons(view: android.view.View): List<android.widget.RadioButton> = when (view) {
            is android.widget.RadioButton -> listOf(view)
            is android.view.ViewGroup -> (0 until view.childCount).flatMap { buttons(view.getChildAt(it)) }
            else -> emptyList()
        }
        val choices = buttons(dialog.window!!.decorView)
        assertEquals(2, choices.size)
        val wanted = choices.single { "Vertrag genehmigt" in it.text }
        wanted.isChecked = true
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idleMainUntil { window.shown == "Vertrag genehmigt" }
    }

    @Test
    fun m2_anOpenWindowFollowsItsFileOutOfTheTrashUnderAnotherName() {
        val file = text("a.txt", "eins")
        val window = open(file)
        DeleteFileJob(listOf(file.linux)).runJobOk()
        file.writeText("eine andere")
        me.zhanghai.android.files.filejob.RestoreTrashJob(Trash.entries()).runJob(ScriptedPrompts())
        ShadowToast.reset()
        val restored = storage.listFiles()!!.single { it.isFile && it.readText() == "eins" }
        assertTrue(restored.name, restored.name != "a.txt")
        assertEquals(restored.path, window.model.file.value.toString())
    }

    /** Nobody leaves the window: the process could end at any moment. */
    @Test
    fun whatIsTypedIsKeptWhileItIsTyped() {
        val window = open(text("a.txt", "eins"))
        window.field.setText("eine Zeile")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertEquals(listOf("eine Zeile"), onDisk())
        // Without a pause it is kept, too, from time to time.
        for (i in 1..20) {
            window.field.setText("Zeile $i")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
        val kept = onDisk().single()
        assertTrue(kept, kept.removePrefix("Zeile ").toInt() >= 5)
    }

    @Test
    fun readingPositionSurvivesProcessDeathWithoutMakingADraftOrALastEdit() {
        val file = text("length.log", "x".repeat(1 shl 20) + "last")
        fun ActivityController<TextEditorActivity>.rows(): androidx.recyclerview.widget.RecyclerView {
            val frame = get().findViewById<android.widget.FrameLayout>(R.id.pageFrame)
            idleMainUntil { frame.getChildAt(0) is androidx.recyclerview.widget.RecyclerView }
            return frame.getChildAt(0) as androidx.recyclerview.widget.RecyclerView
        }
        val remember = Settings.TEXT_REMEMBER_EDITED.valueCompat
        try {
            Settings.TEXT_REMEMBER_EDITED.putValue(true)
            val first = launch(file)
            val list = first.rows()
            list.scrollToPosition(400)
            idleMainUntil { list.layoutManager!!.findViewByPosition(400) != null }
            first.end()
            val name = nameOf(file.linux)
            assertTrue(TextViewStore.readingOffset(name) > 0)
            assertNull(TextPlaceStore(application).read(name))
            val restored = launch(file).rows()
            idleMainUntil { restored.layoutManager!!.findViewByPosition(400) != null }
            assertTrue(listed().isEmpty())
        } finally {
            Settings.TEXT_REMEMBER_EDITED.putValue(remember)
        }
    }

    /** What can be saved can be opened again, and nothing is cut off. */
    @Test
    fun savingAndEditingHaveTheSameLimit() {
        for ((unit, fits) in listOf("a" to true, "ä" to true, "a" to false, "ä" to false)) {
            val bytes = unit.toByteArray().size
            val file = text("$unit$fits.txt", "eins")
            val typed = unit.repeat((1 shl 20) / bytes) + if (fits) "" else "a"
            val window = open(file)
            window.field.setText(typed)
            window.trySave()
            if (fits) {
                assertEquals(1L shl 20, file.length())
                window.end()
                assertTrue(open(file).shown == typed)
            } else {
                assertEquals("eins", file.readText())
                assertTrue(window.shown == typed)
                assertTrue("it is said", dialogText() != null)
                window.end()
                assertTrue(onDisk().single() == typed)
            }
            ShadowDialog.reset()
            discardListed()
        }
    }

    /** "Not its": the draft stays where it is, and the file goes into the vault. */
    @Test
    fun theVaultLetsOneSayThatATextBelongsElsewhere() {
        val files = listOf("a", "b").map { text("$it.txt", "Vorlage") }
        val other = text("c.txt", "Vorlage")
        open(other).run { type("getippt"); end() }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE, all = true) }
        MoveToVaultJob(files.map { it.linux }).runJobOk(prompts)
        assertEquals("asked once for all", 1, prompts.errors.size)
        assertTrue(files.none { it.exists() })
        assertEquals(2, me.zhanghai.android.files.vault.Vault.store.entries().size)
        assertEquals(listOf("getippt"), onDisk())
    }

    // The findings of the third review (30.12.2026).

    @Test
    fun a1_whatIsTypedIntoATextWithoutItsFileIsKeptWhileItIsTyped() {
        val file = text("a.txt", "eins")
        open(file).run { type("eins zwei"); end() }
        assertTrue(file.delete())
        val window = openDraft(file, "eins zwei")
        window.field.setText("eins zwei drei")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertEquals(listOf("eins zwei drei"), onDisk())
    }

    /** Two files of one template, each with a text of its own: the answer about one says nothing of the other. */
    @Test
    fun a2_eachTextIsAskedAboutByItself() {
        val (a, b) = text("A/a.txt", "Vorlage") to text("B/b.txt", "Vorlage")
        open(a).run { type("Vertrag für Müller"); end() }
        open(b).run { type("Vertrag für Schmidt"); end() }
        val asked = mutableListOf<String>()
        val prompts = ScriptedPrompts()
        // Whichever is shown: only what is Schmidt's does not belong to a.txt.
        prompts.onError = { _, message ->
            asked += message
            me.zhanghai.android.files.filejob.ErrorResult(
                if ("Schmidt" in message) FileJobErrorAction.NEGATIVE else FileJobErrorAction.NEUTRAL, false
            )
        }
        MoveToVaultJob(listOf(a.linux)).runJobOk(prompts)
        assertTrue("$asked", a.exists())
        assertTrue("its own first, with its name and place, and that there is another: $asked",
            listOf("Vertrag für Müller", "a.txt", "/A", "1").all { it in asked.first() })
        // The other one is asked about once this one is said to be elsewhere, too.
        prompts.onError = { _, message ->
            asked += message
            me.zhanghai.android.files.filejob.ErrorResult(FileJobErrorAction.NEGATIVE, false)
        }
        asked.clear()
        MoveToVaultJob(listOf(a.linux)).runJobOk(prompts)
        assertEquals(2, asked.size)
        assertTrue("$asked", "Vertrag für Schmidt" in asked[1] && "b.txt" in asked[1])
        assertFalse(a.exists())
    }

    @Test
    fun b2_aTextThatIsNotOnTheDiskIsTriedAgainByTheNextWindow() {
        val file = text("a.txt", "eins")
        whileKeepingFails {
            open(file).run { type("nur im Speicher"); end() }
            assertEquals("nur im Speicher", open(file).shown)
        }
        controllers.last().end()
        assertEquals(listOf("nur im Speicher"), onDisk())
    }

    /** Typed on while it is saved under another name, and kept meanwhile: that text belongs to the new file by now. */
    @Test
    fun b4_theSameTextIsKeptAgainWhenItsFileIsAnotherOne() {
        val file = text("a.txt", "eins")
        open(file).run { type("zwei"); end() }
        assertTrue(file.delete())
        val window = openDraft(file, "zwei")
        val target = File(storage, "neu.txt")
        val gate = CountDownLatch(1)
        val reached = CountDownLatch(1)
        val service = Robolectric.buildService(FileJobService::class.java).create()
        io.mockk.mockkObject(InPlaceWriteJournal.Companion) {
            every { InPlaceWriteJournal.withReservation<Unit>(any(), any()) } answers { reached.countDown(); gate.await(); callOriginal() }
            saveAs(window, target)
            idleMainUntil { reached.count == 0L }
            window.type("zwei drei")
            window.leave()
            gate.countDown()
            idleMainUntil { FileJobService.runningJobCount == 0 && window.model.file.value.toString() == target.path }
        }
        service.destroy()
        window.comeBack()
        window.end()
        assertEquals("zwei", target.readText())
        assertEquals(listOf(target.path to "zwei drei"), TextDrafts.list().map { it.file.toString() to TextDrafts.read(it.id)!!.text })
    }

    @Test
    fun h7_anOldTextThatWasNotChosenStaysInTheStateToo() {
        val file = text("a.txt", "Vorlage")
        val old = stateOf140(file, "Bitte unbedingt heute überweisen", stamp = file.linux.writeStamp()!!)
        val state = Bundle()
        TextDrafts.startAgain()
        lateinit var window: ActivityController<TextEditorActivity>
        whileKeepingFails {
            window = open(file, old)
            answer(AlertDialog.BUTTON_NEGATIVE)
        }
        window.type("Vorlage und mehr")
        window.leave().saveInstanceState(state)
        window.destroy()
        TextDrafts.startAgain()
        open(file, state).end()
        assertEquals(listOf("Bitte unbedingt heute überweisen", "Vorlage und mehr"), onDisk())
    }

    /** The state of a window as the published 1.4.0 (a71335331) and a build before it (7adf077d5) wrote it: their own code made these files. */
    @Test
    fun aStateWrittenByOrdo140IsRead() {
        val file = File("/tmp/ordo-fixture/a.txt").apply { parentFile!!.mkdirs(); writeText("eins"); setLastModified(1_700_000_000_000) }
        val large = "Zeile äöü\n".repeat(20_000)
        for (build in listOf("67", "66")) for ((size, typed) in listOf("klein" to "Bitte unbedingt heute überweisen", "gross" to large)) {
            val bytes = javaClass.getResourceAsStream("/text/state-1.4.0-$build-$size")!!.use { it.readBytes() }
            val parcel = android.os.Parcel.obtain()
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            val state = parcel.readBundle(javaClass.classLoader)!!
            if (size == "gross") {
                val name = Regex("[0-9a-f-]{36}\\.draft").find(bytes.toString(Charsets.ISO_8859_1))!!.value
                cachedIn.mkdirs()
                File(cachedIn, name).writeText(large)
            }
            TextDrafts.startAgain()
            val window = launch(file, state)
            idleMainUntil { window.field?.isShown == true }
            idle()
            if (dialogText() != null) answer(AlertDialog.BUTTON_POSITIVE)
            idleMainUntil { window.shown == typed }
            assertEquals("a.txt", window.model.file.value.fileName.toString())
            window.discard()
            assertEquals("$build $size", emptyList<String>(), onDisk())
        }
    }

    private companion object {
        const val SEEDS = 40
    }
}
