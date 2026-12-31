/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.DialogInterface
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.textfield.TextInputLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.ShowFileListLiveData
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.SimpleActivityLifecycleCallbacks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration

/**
 * The command sheet on a real activity: setup and download, a preset plan through preview, confirm and Undo, the
 * questions and refusals, and model answers given from outside (debug builds), so no model runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class CommandSheetFragmentTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val root: File = Environment.getExternalStorageDirectory()
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var sheet: CommandSheetFragment

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.TRASH_ENABLED.putValue(false)
        root.mkdirs()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized && !activity.isDestroyed) runCatching { controller.pause().stop().destroy() }
        Settings.DESIGN.putValue("classic")
        Settings.TRASH_ENABLED.putValue(false)
        Settings.TRASH_RETENTION_DAYS.putValue("30")
    }

    private val activity get() = controller.get()

    private fun open(fragment: CommandSheetFragment): CommandSheetFragment {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        activity.setTheme(R.style.Theme_MaterialFiles)
        controller.setup()
        sheet = fragment
        fragment.show(activity.supportFragmentManager, CommandSheetFragment.TAG)
        return fragment
    }

    /** Idles the main looper with its clock moving (the sheet polls and delays) until [condition] holds. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            if (condition()) return
            check(System.currentTimeMillis() < end) { "timed out waiting for $what\n${busyWorkers()}" }
            Thread.sleep(5)
        }
    }

    private fun <T : View> find(id: Int): T? = sheet.view?.findViewById(id)
    private fun shown(id: Int) = find<View>(id)?.isVisible == true
    private fun text(id: Int) = find<TextView>(id)!!.text.toString()
    private fun chips(id: Int) = find<ChipGroup>(id)!!.let { group -> (0 until group.childCount).map { group.getChildAt(it) as Chip } }
    private fun click(id: Int) = find<View>(id)!!.performClick()

    private fun waitForMessage(titleRes: Int) {
        waitFor("message ${context.getString(titleRes)}") { shown(R.id.messageLayout) && text(R.id.messageTitle) == context.getString(titleRes) }
    }

    private fun file(path: String, content: String = path) = File(root, path).apply { parentFile!!.mkdirs(); writeText(content) }
    private fun folder(path: String) = File(root, path).apply { mkdirs() }

    private fun snackbarText(): String? = activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()

    /** A model that passed its hash check, without 2.5 GB on disk: a sparse file of the right size. */
    private fun readyModel(): File {
        val model = CommandModel.file(context).apply { parentFile!!.mkdirs() }
        RandomAccessFile(model, "rw").use { it.setLength(CommandModel.SIZE) }
        context.getSharedPreferences("command_model", Context.MODE_PRIVATE).edit().putBoolean("verified", true)
            .putString("stamp", "${model.length()}:${model.lastModified()}").commit()
        return model
    }

    private fun assertFieldOutlineShows() {
        open(moveSheet())
        waitFor("the sheet") { find<View>(R.id.commandLayout) != null }
        val field = find<TextInputLayout>(R.id.commandLayout)!!.apply { isVisible = true }
        shadowOf(Looper.getMainLooper()).idle()
        val edit = field.editText!!.apply { clearFocus() }
        field.refreshDrawableState()
        assertFalse(edit.isFocused)
        val surface = MaterialColors.getColor(field, com.google.android.material.R.attr.colorSurface)
        val outline = (edit.background as MaterialShapeDrawable).strokeColor!!.defaultColor
        val contrast = ColorUtils.calculateContrast(ColorUtils.compositeColors(outline, surface), surface)
        assertTrue("$contrast", contrast >= 3)
    }

    @Test
    fun theFieldHasAnOutlineInLight() = assertFieldOutlineShows()

    @Test
    @Config(qualifiers = "night")
    fun theFieldHasAnOutlineInDark() = assertFieldOutlineShows()

    private fun moveSheet() = CommandSheetFragment.withPlan(
        "Verschiebe die PDFs aus Download nach Documents",
        CommandPlan("move", "Download", "Documents", extensions = listOf("pdf"))
    )

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun commandWrapsBeforeTheSendArrow() {
        file("Lissabon/Alfama.jpg")
        folder("Reisefotos")
        val command = "Verschiebe alle Fotos aus Lissabon nach Reisefotos"
        val plan = CommandPlan("move", "Lissabon", "Reisefotos", kinds = listOf("image"))
        val errors = mutableSetOf<String>()
        for (dp in listOf(320, 360, 411)) for (scale in listOf(1f, 1.3f)) {
            RuntimeEnvironment.setQualifiers("de-w${dp}dp-h800dp-xxhdpi")
            RuntimeEnvironment.setFontScale(scale)
            for (design in listOf("classic", "golden")) for (preset in listOf(true, false)) {
                Settings.DESIGN.putValue(design)
                val case = "${dp}dp font=$scale $design preset=$preset"
                open(CommandSheetFragment.withPlan(if (preset) command else "", plan))
                var drawn = false
                // Check before every draw. By the time the preview settles a second layout can hide the bug.
                sheet.viewLifecycleOwnerLiveData.observe(activity) { owner ->
                    if (owner == null) return@observe
                    val edit = find<EditText>(R.id.commandEdit)!!
                    val icon = find<View>(com.google.android.material.R.id.text_input_end_icon)!!
                    edit.viewTreeObserver.addOnPreDrawListener {
                        if (edit.isShown && edit.text.toString() == command) {
                            drawn = true
                            val visible = edit.width - edit.compoundPaddingLeft - edit.compoundPaddingRight
                            val layout = edit.layout
                            if (!icon.isShown || icon.width == 0 || edit.compoundPaddingEnd < icon.width ||
                                layout.width != visible) {
                                errors += "$case layout=${layout.width} visible=$visible " +
                                    "padding=${edit.compoundPaddingEnd} icon=${icon.width}"
                            }
                        }
                        true
                    }
                }
                waitFor("the preview: $case") {
                    shown(R.id.previewCard) && find<EditText>(R.id.commandEdit)?.isLaidOut == true
                }
                if (!preset) find<EditText>(R.id.commandEdit)!!.setText(command)
                waitFor("the command: $case") { drawn }
                controller.pause().stop().destroy()
            }
        }
        RuntimeEnvironment.setFontScale(1f)
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test
    fun aPresetMoveIsPreviewedDoneAndUndone() {
        val pdfs = listOf(file("Download/a.pdf"), file("Download/b.pdf"))
        file("Download/notes.txt")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(context.getString(R.string.ai_action_move), text(R.id.actionTitle))
        assertTrue(text(R.id.routeText).contains("Download") && text(R.id.routeText).contains("Documents"))
        assertEquals("a.pdf\nb.pdf", text(R.id.fileListText).lines().sorted().joinToString("\n"))
        assertEquals(1, chips(R.id.filterChips).size)
        assertFalse(pdfs.any { File(root, "Documents/${it.name}").exists() })

        click(R.id.confirmButton)
        waitFor("the result") { snackbarText() != null }
        assertTrue(pdfs.none { it.exists() })
        assertTrue(pdfs.all { File(root, "Documents/${it.name}").exists() })
        assertTrue(File(root, "Download/notes.txt").exists())
        assertFalse(sheet.isAdded)

        undoFromTheSnackbar(*pdfs.toTypedArray())
    }

    /** The trash is off in these tests, and a copy needs none: its Undo must work all the same. */
    @Test
    fun aCopyIsUndoneWithTheTrashOff() {
        val pdf = file("Download/a.pdf")
        folder("Documents")
        open(CommandSheetFragment.withPlan(
            "Kopiere die PDFs aus Download nach Documents",
            CommandPlan("copy", "Download", "Documents", extensions = listOf("pdf"))
        ))
        waitFor("the preview") { shown(R.id.previewCard) }
        click(R.id.confirmButton)
        waitFor("the result") { snackbarText() != null }
        assertTrue(File(root, "Documents/a.pdf").exists())

        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        val done = context.resources.getQuantityString(R.plurals.ai_done_copy, 1, 1)
        waitFor("the undo") { snackbarText().let { it != null && it != done } }
        assertEquals(context.resources.getQuantityString(R.plurals.ai_undone, 1, 1), snackbarText())
        assertFalse(File(root, "Documents/a.pdf").exists())
        assertTrue(pdf.exists())
    }

    private fun undoFromTheSnackbar(vararg pdfs: File) {
        val done = context.resources.getQuantityString(R.plurals.ai_done_move, pdfs.size, pdfs.size)
        assertEquals(done, snackbarText())
        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        // moveFile reserves the old name with an empty file before renaming. Only the result follows undo().
        waitFor("the undo result") { snackbarText()?.let { it != done } == true }
        assertEquals(context.resources.getQuantityString(R.plurals.ai_undone, pdfs.size, pdfs.size), snackbarText())
        for (pdf in pdfs) {
            assertEquals("Download/${pdf.name}", pdf.readText())
            assertFalse(File(root, "Documents/${pdf.name}").exists())
        }
    }

    @Test
    fun theResultAndItsUndoSurviveARotationWhileTheCommandRuns() {
        val pdf = file("Download/a.pdf")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }

        click(R.id.confirmButton)
        controller.recreate()

        waitFor("the result") { snackbarText() != null }
        assertFalse(pdf.exists())
        // the sheet neither covers it nor asks for the command a second time
        assertEquals(null, activity.supportFragmentManager.findFragmentByTag(CommandSheetFragment.TAG))
        undoFromTheSnackbar(pdf)
    }

    @Test
    fun undoStaysWhenTheScreenTurnsWhileItIsOffered() = undoStaysAfterATurn()

    @Test
    fun inTheNewDesignTooUndoStaysWhenTheScreenTurns() {
        Settings.DESIGN.putValue("golden")
        undoStaysAfterATurn()
    }

    private fun undoStaysAfterATurn() {
        val pdf = file("Download/a.pdf")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        click(R.id.confirmButton)
        waitFor("the result") { snackbarText() != null }

        // It waits until the message of the old screen is gone, and Material keeps a waiting one only weakly.
        val collecting = object : SimpleActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = System.gc()
        }
        application.registerActivityLifecycleCallbacks(collecting)
        controller.recreate()
        application.unregisterActivityLifecycleCallbacks(collecting)

        waitFor("the result on the turned screen") { snackbarText() != null }
        undoFromTheSnackbar(pdf)
        // taken: it does not come up once more
        controller.recreate()
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
        assertEquals(null, snackbarText())
    }

    @Test
    fun theResultAndItsUndoWaitForTheNextScreenWhenOrdoIsLeft() {
        val pdf = file("Download/a.pdf")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }

        click(R.id.confirmButton)
        controller.pause()
        waitFor("the move") { !pdf.exists() && File(root, "Documents/a.pdf").exists() }
        // the message is ready by now, but nobody would see it
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(5) }
        assertEquals(null, snackbarText())

        controller.resume()
        waitFor("the result") { snackbarText() != null }
        undoFromTheSnackbar(pdf)
    }

    @Test
    fun closingAFilterChipWidensThePreview() {
        file("Download/a.pdf")
        file("Download/notes.txt")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals("a.pdf", text(R.id.fileListText))
        assertTrue(shown(R.id.showAllFilesButton))
        assertEquals(context.resources.getQuantityString(R.plurals.ai_show_all_files, 1, 1), text(R.id.showAllFilesButton))
        chips(R.id.filterChips).single().performCloseIconClick()
        waitFor("the wider preview") { text(R.id.fileListText).lines().size == 2 }
        assertEquals(context.resources.getQuantityString(R.plurals.ai_show_all_files, 2, 2), text(R.id.showAllFilesButton))
        click(R.id.showAllFilesButton)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(2, dialog.listView.adapter.count)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        assertFalse(shown(R.id.filterChips))
        // "Edit" goes back to the command, with the text kept.
        click(R.id.editButton)
        assertTrue(shown(R.id.commandLayout))
        assertFalse(shown(R.id.previewCard))
        assertEquals("Verschiebe die PDFs aus Download nach Documents", text(R.id.commandEdit))
    }

    @Test
    fun organizeSortsIntoFoldersAndListsOnlyTheFirstFive() {
        (1..4).forEach { file("Download/foto$it.jpg") }
        (1..3).forEach { file("Download/lied$it.mp3") }
        open(CommandSheetFragment.withPlan("Sortiere Download nach Typ", CommandPlan("organize", "Download", groupBy = "type")))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(context.getString(R.string.ai_action_organize), text(R.id.actionTitle))
        assertEquals(5, text(R.id.fileListText).lines().size)
        click(R.id.confirmButton)
        waitFor("the result") { snackbarText() != null }
        val folders = File(root, "Download").listFiles()!!.filter { it.isDirectory }
        assertEquals(2, folders.size)
        assertEquals(7, folders.sumOf { it.list()!!.size })
    }

    @Test
    fun allNineFilesCanBeReviewedAndClosedWithoutConfirming() {
        val pdfs = (1..9).map { file("Download/file$it.pdf") }
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        val confirm = context.getString(R.string.ai_confirm_format, context.getString(R.string.ai_action_move), 9)
        assertEquals(confirm, text(R.id.confirmButton))
        assertEquals(5, text(R.id.fileListText).lines().size)
        val button = find<TextView>(R.id.showAllFilesButton)!!
        assertEquals(context.resources.getQuantityString(R.plurals.ai_show_all_files, 9, 9), button.text.toString())
        assertTrue(button.isClickable)
        assertTrue(button.minimumHeight >= 48 * context.resources.displayMetrics.density)

        click(R.id.showAllFilesButton)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val adapter = dialog.listView.adapter
        assertEquals(9, adapter.count)
        assertEquals(pdfs.map { it.path }, (0 until adapter.count).map { (adapter.getItem(it) as File).path })
        assertFalse(dialog.getButton(DialogInterface.BUTTON_NEGATIVE).isVisible)
        assertFalse(dialog.getButton(DialogInterface.BUTTON_NEUTRAL).isVisible)
        assertEquals(context.getString(R.string.close), dialog.getButton(DialogInterface.BUTTON_POSITIVE).text.toString())
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialog.isShowing)
        assertTrue(shown(R.id.previewCard))
        assertEquals(confirm, text(R.id.confirmButton))
        assertTrue(pdfs.all { it.exists() })
        assertTrue(File(root, "Documents").list()!!.isEmpty())

        // A dialog must not outlive the command sheet that owns its preview.
        click(R.id.showAllFilesButton)
        val reopened = ShadowDialog.getLatestDialog() as AlertDialog
        sheet.dismiss()
        waitFor("the dismissed sheet") { !sheet.isAdded }
        assertFalse(reopened.isShowing)
    }

    @Test
    fun aDeleteWithTheTrashOffIsRefused() {
        val pdf = file("Download/a.pdf")
        open(CommandSheetFragment.withPlan("Lösche die PDFs in Download", CommandPlan("delete", "Download", extensions = listOf("pdf"))))
        waitForMessage(R.string.ai_refused_trash_off_title)
        assertTrue(pdf.exists())
    }

    @Test
    fun duplicatesPreviewNamesTheKeeperAndCannotBeWidenedToTheWholeFolder() {
        Settings.TRASH_ENABLED.putValue(true)
        file("Download/old.apk", "same").setLastModified(1_000_000L)
        file("Download/new.apk", "same").setLastModified(2_000_000L)
        file("Download/other.apk", "unique")
        open(CommandSheetFragment.withPlan("Lösche die Duplikate in Download", CommandPlan("delete", "Download")))
        waitFor("the duplicates preview") { shown(R.id.previewCard) }
        val chip = chips(R.id.filterChips).single()
        assertFalse(chip.isCloseIconVisible)
        chip.performCloseIconClick()
        shadowOf(Looper.getMainLooper()).idle()
        val preview = text(R.id.fileListText)
        val away = context.getString(R.string.duplicate_in, "new.apk", "Download") +
            " (${context.getString(R.string.trash_title)})"
        val kept = context.getString(R.string.duplicate_in, "old.apk", "Download")
        assertTrue(preview.contains(context.getString(R.string.duplicate_away, away)))
        assertTrue(preview.contains(context.getString(R.string.duplicate_stays, kept)))
        assertFalse(preview.contains("other.apk"))
    }

    @Test
    fun duplicateCopyListsOnlyTheExtraWithoutDeletionWording() {
        duplicatePreview("Kopiere die Duplikate aus Download nach Documents",
            CommandPlan("copy", "Download", "Documents"))
    }

    @Test
    fun duplicateOrganizationListsOnlyTheExtraWithoutDeletionWording() {
        duplicatePreview("Sortiere die Duplikate in Download nach Typ",
            CommandPlan("organize", "Download", groupBy = "type"))
    }

    private fun duplicatePreview(command: String, plan: CommandPlan) {
        file("Download/original.pdf", "same").setLastModified(1_000_000)
        file("Download/extra.pdf", "same").setLastModified(2_000_000)
        file("Download/unrelated.pdf", "unique")
        folder("Documents")
        open(CommandSheetFragment.withPlan(command, plan))
        waitFor("the extras only") { shown(R.id.previewCard) }
        assertEquals("extra.pdf", text(R.id.fileListText))
        assertEquals(context.getString(R.string.analysis_cleanup_duplicates), chips(R.id.filterChips).single().text.toString())
    }

    @Test
    fun partialDuplicateMoveDescribesTheMoveAndSkipWithoutDeleteOrKeeperLabels() {
        file("Download/original.pdf", "same").setLastModified(1_000_000)
        val moved = file("Download/extra.pdf", "same").apply { setLastModified(2_000_000) }
        val skipped = file("Download/busy.pdf", "same").apply { setLastModified(3_000_000) }
        file("Documents/busy.pdf", "other")
        open(CommandSheetFragment.withPlan("Verschiebe die Duplikate aus Download nach Documents",
            CommandPlan("move", "Download", "Documents")))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(setOf(moved.name, skipped.name), text(R.id.fileListText).lines().toSet())
        click(R.id.confirmButton)
        me.zhanghai.android.files.testing.runStartedFileJobs()
        waitFor("the partial result") { snackbarText() != null }
        val done = context.resources.getQuantityString(R.plurals.ai_done_move, 1, 1)
        val skippedText = context.resources.getQuantityString(R.plurals.ai_skipped, 1, 1)
        assertEquals("$done · $skippedText", snackbarText())
        assertFalse(moved.exists())
        assertTrue(skipped.exists())
        assertEquals("other", File(root, "Documents/busy.pdf").readText())
    }

    @Test
    fun aWholeFolderDeleteAsksASecondTime() {
        Settings.TRASH_ENABLED.putValue(true)
        val files = listOf(file("Download/a.pdf"), file("Download/b.txt"))
        open(CommandSheetFragment.withPlan("Lösche alles in Download", CommandPlan("delete", "Download")))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(context.getString(R.string.ai_action_delete), text(R.id.actionTitle))
        assertTrue(shown(R.id.noteText))
        click(R.id.confirmButton)
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(files.all { it.exists() })
        assertTrue(shown(R.id.previewCard))
    }

    @Test
    fun aDeleteNoteWithTrashRetentionNeverDoesNotSayZeroDays() {
        Settings.TRASH_ENABLED.putValue(true)
        Settings.TRASH_RETENTION_DAYS.putValue("0")
        file("Download/a.pdf")
        open(CommandSheetFragment.withPlan("Lösche die PDFs in Download", CommandPlan("delete", "Download", extensions = listOf("pdf"))))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(context.getString(R.string.ai_note_trash_never), text(R.id.noteText))
        assertFalse(text(R.id.noteText).contains("0"))
    }

    @Test
    fun noMatchingFilesSaySo() {
        file("Download/notes.txt")
        folder("Documents")
        open(moveSheet())
        waitForMessage(R.string.ai_no_files_title)
        assertTrue(text(R.id.messageText).contains("Download"))
    }

    @Test
    fun aProtectedFolderIsRefused() {
        file("Android/data/x.pdf")
        open(CommandSheetFragment.withPlan("Verschiebe die PDFs aus Android nach Documents",
            CommandPlan("move", File(root, "Android/data").path, "Documents", extensions = listOf("pdf"))))
        waitForMessage(R.string.ai_refused_protected_title)
        assertTrue(File(root, "Android/data/x.pdf").exists())
    }

    @Test
    fun aMissingDestinationIsAskedForWithTheFolders() {
        file("Download/a.pdf")
        folder("Documents")
        folder("Music")
        folder(".hidden")
        open(CommandSheetFragment.withPlan("Verschiebe die PDFs aus Download",
            CommandPlan("move", "Download", "hier", extensions = listOf("pdf"))))
        waitForMessage(R.string.ai_ask_destination)
        val folders = chips(R.id.folderChips)
        assertEquals(listOf("Documents", "Download", "Music"), folders.map { it.text.toString() })
        folders.first().performClick()
        waitFor("the preview") { shown(R.id.previewCard) }
        assertTrue(text(R.id.routeText).contains("Documents"))
    }

    @Test
    fun showOpensTheListAndNothingFoundSaysSo() {
        file("Download/a.pdf")
        open(CommandSheetFragment.withPlan("Zeig mir die PDFs in Download", CommandPlan("show", "Download", extensions = listOf("pdf"),
            sort = "size", limit = 3)))
        waitFor("the list") { !sheet.isAdded }
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        controller.pause().stop().destroy()

        open(CommandSheetFragment.withPlan("Zeig mir die Videos in Download", CommandPlan("show", "Download", kinds = listOf("video"))))
        waitForMessage(R.string.ai_no_files_title)
        assertEquals(null, shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun aSearchThatEndsBehindAnotherAppOpensTheListLater() {
        file("Download/a.pdf")
        // The search waits until Ordo is behind the other app, however fast or slow this computer is.
        val isBehind = java.util.concurrent.CountDownLatch(1)
        val hasEnded = java.util.concurrent.CountDownLatch(1)
        mockkObject(CommandFiles)
        try {
            every { CommandFiles.show(any(), any(), any(), any(), any(), any()) } answers {
                isBehind.await()
                callOriginal().also { hasEnded.countDown() }
            }
            open(CommandSheetFragment.withPlan("Zeig mir die PDFs in Download", CommandPlan("show", "Download", extensions = listOf("pdf"))))
            waitFor("the search") { shown(R.id.loadingLayout) }
            controller.pause().stop().saveInstanceState(android.os.Bundle())
            isBehind.countDown()
            assertTrue(hasEnded.await(20, java.util.concurrent.TimeUnit.SECONDS))
            repeat(20) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                Thread.sleep(10)
            }
            assertEquals(null, shadowOf(activity).nextStartedActivity)

            controller.restart().start().resume()
            waitFor("the list") { !sheet.isAdded }
            assertEquals(FileListActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        } finally {
            isBehind.countDown()
            unmockkObject(CommandFiles)
        }
    }

    @Test
    fun theListTitleSaysWhatOrdoUnderstood() {
        file("Download/Rechnung-Telekom.pdf")
        open(CommandSheetFragment.withPlan("Zeig mir die drei größten Rechnungs-PDFs in Download", CommandPlan(
            "show", "Download", extensions = listOf("pdf"), nameContains = "Rechnung", newerThan = 2, ageUnit = "weeks",
            sort = "size", limit = 3, excludeKinds = listOf("video"), minBytes = 1, dateFrom = "2020-01-01"
        )))
        waitFor("the list") { !sheet.isAdded }
        val request = ShowFileListLiveData.Request.from(shadowOf(activity).nextStartedActivity)!!
        assertEquals(context.getString(R.string.ai_show_extension, "PDF"), request.title)
        for (part in listOf(
            context.getString(R.string.ai_show_named, "Rechnung"), context.getString(R.string.ai_show_in, "Download"),
            context.getString(R.string.ai_show_largest_first), context.getString(R.string.ai_kind_video),
            context.resources.getQuantityString(R.plurals.ai_show_newer_weeks, 2, 2),
            context.resources.getQuantityString(R.plurals.ai_show_top, 3, 3)
        )) {
            assertTrue("$part in ${request.detail}", request.detail.contains(part))
        }
    }

    @Test
    fun everyFilterIsAChipThatCanBeDropped() {
        file("Download/telekom.pdf", "Rechnung der Telekom")
        folder("Documents")
        open(CommandSheetFragment.withPlan("Verschiebe die neuen Telekom-Dokumente aus Download nach Documents", CommandPlan(
            "move", "Download", "Documents", kinds = listOf("document"), contentContains = "Telekom", today = true,
            newerThan = 3, ageUnit = "months", maxBytes = 1_000_000, excludeExtensions = listOf("txt"), sort = "oldest",
            limit = 5, dateFrom = "2020-01-01T08:00"
        )))
        waitFor("the preview") { shown(R.id.previewCard) }
        val labels = chips(R.id.filterChips).map { it.text.toString() }
        for (label in listOf(
            context.getString(R.string.ai_kind_document), context.getString(R.string.ai_filter_word, "Telekom"),
            context.getString(R.string.ai_filter_today),
            context.resources.getQuantityString(R.plurals.ai_filter_newer_months, 3, 3),
            context.resources.getQuantityString(R.plurals.ai_filter_limit_oldest, 5, 5)
        )) {
            assertTrue("$label in $labels", label in labels)
        }
        assertEquals(8, labels.size)
        assertEquals("telekom.pdf", text(R.id.fileListText))
        // Each dropped filter widens the plan; the file still matches.
        repeat(labels.size) {
            chips(R.id.filterChips).first().performCloseIconClick()
            waitFor("one chip less") { chips(R.id.filterChips).size == labels.size - 1 - it }
        }
        assertEquals("telekom.pdf", text(R.id.fileListText))
    }

    // ---- Model answers given from outside (debug builds) ---------------------------------------

    @Test
    fun theGuardedDesignRefusesWhatOrdoCannotDoBeforeTheModel() {
        CommandDesign.setDesign(context, "guarded")
        open(CommandSheetFragment.withModelAnswer("Pack alle Fotos in eine ZIP Datei", "{}"))
        waitForMessage(R.string.ai_refused_unsupported_title)
        assertEquals(context.getString(R.string.ai_net_refuse_archive), text(R.id.messageText))
        // A tap on the hint goes back to the command.
        click(R.id.messageLayout)
        assertTrue(shown(R.id.commandLayout))
        assertFalse(shown(R.id.messageLayout))
    }

    @Test
    fun theGuardedDesignAsksBackOnAVagueCommand() {
        CommandDesign.setDesign(context, "guarded")
        open(CommandSheetFragment.withModelAnswer("Verschieb die alten Sachen", """{"action":"move"}"""))
        waitForMessage(R.string.ai_net_ask_title)
        assertTrue(text(R.id.messageText).startsWith(context.getString(R.string.ai_net_ask_vague_time, "alten")))
        assertTrue(shown(R.id.messageIcon))
    }

    /** A word the app can do nothing with: one tap goes on without it, up to a preview that says so (#522). */
    @Test
    fun aQuestionAboutAWordOffersToGoOnWithoutIt() {
        Settings.TRASH_ENABLED.putValue(true)
        CommandDesign.setDesign(context, "guarded")
        file("Download/podcast_1.mp3")
        file("Download/podcast_2.mp3")
        file("Download/song.mp3")
        open(CommandSheetFragment.withModelAnswer("Lösch die podcast folgen in Download",
            """{"action":"delete","source":"Download","destination":"","name_contains":"podcast"}"""))
        waitForMessage(R.string.ai_net_ask_title)
        val word = context.getString(R.string.ai_net_quoted, "folgen")
        val chip = chips(R.id.folderChips).single()
        assertEquals(context.getString(R.string.ai_net_ask_without, word), chip.text.toString())
        assertTrue(File(root, "Download/podcast_1.mp3").exists())

        chip.performClick()
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals("podcast_1.mp3\npodcast_2.mp3", text(R.id.fileListText))
        assertTrue(shown(R.id.leftOutText))
        assertEquals(context.getString(R.string.ai_net_left_out, word), text(R.id.leftOutText))
        // still only a preview
        assertTrue(File(root, "Download/podcast_1.mp3").exists())
    }

    /** Confirm does what the preview shows, also when a wider list was found but is not shown yet. */
    @Test
    fun confirmTakesOnlyTheFilesThePreviewShows() {
        val pdf = file("Download/a.pdf")
        val note = file("Download/notes.txt")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals("a.pdf", text(R.id.fileListText))
        chips(R.id.filterChips).single().performCloseIconClick()
        // The list without the filter is ready in the background, the screen still shows the old one; only when the
        // look was over before the tap ended does it show the new one already.
        Thread.sleep(500)
        val shown = text(R.id.fileListText).lines()
        // a second tap neither stops the command nor starts it again
        repeat(2) { click(R.id.confirmButton) }
        waitFor("the result") { snackbarText() != null }
        assertEquals(context.resources.getQuantityString(R.plurals.ai_done_move, shown.size, shown.size), snackbarText())
        assertTrue(pdf.name in shown)
        for (file in listOf(pdf, note)) assertEquals("${file.name}, shown: $shown", file.name !in shown, file.exists())
    }

    /** Cancel right after the tap stops the look for files: no late preview over the command being typed. */
    @Test
    fun cancelStopsGoingOnWithoutTheWord() {
        Settings.TRASH_ENABLED.putValue(true)
        CommandDesign.setDesign(context, "guarded")
        file("Download/podcast_1.mp3")
        file("Download/song.mp3")
        open(CommandSheetFragment.withModelAnswer("Lösch die podcast folgen in Download",
            """{"action":"delete","source":"Download","destination":"","name_contains":"podcast"}"""))
        waitForMessage(R.string.ai_net_ask_title)
        chips(R.id.folderChips).single().performClick()
        click(R.id.cancelButton)
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(20)
        }
        assertFalse(shown(R.id.previewCard))
        assertTrue(shown(R.id.commandLayout))
    }

    @Test
    fun theGuardedDesignPreviewsTheNetsPlan() {
        CommandDesign.setDesign(context, "guarded")
        file("Download/telekom-rechnung.pdf")
        file("Download/urlaub.pdf")
        folder("Documents")
        open(CommandSheetFragment.withModelAnswer("Verschiebe die Telekom PDFs aus Download nach Documents",
            """{"action":"move","source":"Download","destination":"Documents","name_contains":"Telekom"}"""))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals("telekom-rechnung.pdf", text(R.id.fileListText))
        assertTrue(chips(R.id.filterChips).any { it.text.contains("Telekom", ignoreCase = true) })
    }

    @Test
    fun theGuardedDesignKeepsNestedSourceAndDestinationNamedInTheText() {
        CommandDesign.setDesign(context, "guarded")
        repeat(3) { file("Download/OrdoKiTest/foto$it.jpg") }
        folder("Download/OrdoKiZiel")
        open(CommandSheetFragment.withModelAnswer(
            "Verschiebe die Bilder aus Download/OrdoKiTest nach Download/OrdoKiZiel",
            """{"action":"move","source":"Download/OrdoKiTest","destination":"Download/OrdoKiZiel","kinds":["image"]}"""
        ))

        waitFor("the nested-folder preview") { shown(R.id.previewCard) }
        assertEquals("foto0.jpg\nfoto1.jpg\nfoto2.jpg", text(R.id.fileListText))
        assertTrue(text(R.id.routeText), text(R.id.routeText).contains("Download/OrdoKiTest"))
        assertTrue(text(R.id.routeText), text(R.id.routeText).contains("Download/OrdoKiZiel"))
    }

    @Test
    fun theGuardedDesignKeepsNestedSourceNamedInTheTextWithATopLevelDestination() {
        CommandDesign.setDesign(context, "guarded")
        repeat(3) { file("Download/OrdoKiTest/foto$it.jpg") }
        folder("Pictures")
        open(CommandSheetFragment.withModelAnswer(
            "Verschiebe die Bilder aus Download/OrdoKiTest nach Pictures",
            """{"action":"move","source":"Download/OrdoKiTest","destination":"Pictures","kinds":["image"]}"""
        ))

        waitFor("the nested-source preview") { shown(R.id.previewCard) }
        assertEquals("foto0.jpg\nfoto1.jpg\nfoto2.jpg", text(R.id.fileListText))
        assertTrue(text(R.id.routeText), text(R.id.routeText).contains("Download/OrdoKiTest"))
        assertTrue(text(R.id.routeText), text(R.id.routeText).contains("Pictures"))
    }

    @Test
    fun theOlderDesignsOpenAScreenForStorageQuestions() {
        CommandDesign.setDesign(context, "kr")
        open(CommandSheetFragment.withModelAnswer("Was kann ich löschen?", "{}"))
        waitFor("the analysis") { !sheet.isAdded }
        assertEquals(AnalysisActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
    }

    @Test
    fun theOlderDesignsHintWhatOrdoCannotKnowAndOfferTheClosestList() {
        CommandDesign.setDesign(context, "kr")
        val old = file("alt.pdf").apply { setLastModified(System.currentTimeMillis() - 90L * 24 * 3600 * 1000) }
        open(CommandSheetFragment.withModelAnswer("Lösche die Dateien, die ich lange nicht geöffnet habe", "{}"))
        waitForMessage(R.string.ai_hint_title)
        assertEquals(context.getString(R.string.ai_hint_opened), text(R.id.messageText))
        assertTrue(shown(R.id.hintActionButton))
        click(R.id.hintActionButton)
        waitFor("the list") { !sheet.isAdded }
        assertEquals(FileListActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        assertTrue(old.exists())
    }

    @Test
    fun theOlderDesignsCopyWhatTheModelPlanned() {
        val pdf = file("Download/a.pdf")
        folder("Documents")
        open(CommandSheetFragment.withModelAnswer("Kopiere die PDFs aus Download nach Documents",
            """{"action":"copy","source":"Download","destination":"Documents","extensions":["pdf"]}"""))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals(context.getString(R.string.ai_action_copy), text(R.id.actionTitle))
        click(R.id.confirmButton)
        waitFor("the copy") { snackbarText() != null }
        assertTrue(pdf.exists())
        assertEquals(pdf.readText(), File(root, "Documents/a.pdf").readText())
    }

    @Test
    fun anInjectedAnswerRunsThroughTheShippedDesign() {
        // The shipped design (Guarded since 21.12.2026): the answer is not rewritten by K+R (which once turned it into a refusal).
        file("Download/OrdoKiTest/a.jpg")
        folder("Download/OrdoKiZiel")
        open(CommandSheetFragment.withModelAnswer("Verschiebe die Bilder aus Download/OrdoKiTest nach Download/OrdoKiZiel",
            """{"action":"move","source":"Download/OrdoKiTest","destination":"Download/OrdoKiZiel","kinds":["image"]}"""))
        waitFor("the preview") { shown(R.id.previewCard) }
        assertEquals("a.jpg", text(R.id.fileListText))
    }

    @Test
    fun anAnswerThatIsNoPlanIsRefused() {
        // the shipped design (Guarded) names "show" too
        open(CommandSheetFragment.withModelAnswer("Verschiebe die Fotos", "kein json"))
        waitForMessage(R.string.ai_refused_unsupported_title)
        assertEquals(context.getString(R.string.ai_net_none), text(R.id.messageText))
    }

    @Test
    fun anAnswerThatIsNoPlanIsRefusedByToday() {
        CommandDesign.setDesign(context, "today")
        open(CommandSheetFragment.withModelAnswer("Verschiebe die Fotos", "kein json"))
        waitForMessage(R.string.ai_refused_unsupported_title)
        assertEquals(context.getString(R.string.ai_refused_unsupported_text), text(R.id.messageText))
    }

    // ---- Setup, download and the model ------------------------------------------------------------

    @Test
    fun aDeviceWithoutTheEngineCannotStartTheDownload() {
        open(CommandSheetFragment())
        waitFor("the setup") { shown(R.id.setupLayout) }
        assertEquals(context.getString(R.string.ai_check_device_bad), text(R.id.checkDevice))
        // the button leads to something that works on this device
        assertTrue(find<View>(R.id.setupButton)!!.isEnabled)
        assertEquals(context.getString(R.string.home_tile_analysis), text(R.id.setupButton))
        assertTrue(context.getString(R.string.ai_needs_instead) in find<View>(R.id.subtitleText)!!.contentDescription.toString())
        assertFalse(shown(R.id.mobileDataButton))
    }

    /** Said before anything is downloaded, in the numbers on the box: what the phone has and what the AI needs. */
    @Test
    fun aPhoneWithTooLittleMemoryIsToldSoInOneSentence() {
        shadowOf(context.getSystemService(android.app.ActivityManager::class.java))
            .setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = 3_700_000_000L })
        open(CommandSheetFragment())
        waitFor("the setup") { shown(R.id.setupLayout) }
        val least = DeviceMemory.boxGigabytes(CommandModel.minRam)
        assertEquals(context.getString(R.string.ai_ram_short), text(R.id.subtitleText))
        val full = find<View>(R.id.subtitleText)!!.contentDescription.toString()
        assertTrue(full.replace('\u00a0', ' ').contains("Your device has 4 GB of memory (RAM), but this needs at least $least GB."))
        find<View>(R.id.hintInfo)!!.performClick()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(sheet.isShowing)
        assertEquals(full, sheet.findViewById<TextView>(android.R.id.message)!!.text.toString())
        sheet.dismiss()
        assertEquals("Memory: 4 GB (needs $least GB)", text(R.id.checkRam).replace('\u00a0', ' '))
        assertTrue(text(R.id.checkSpace).startsWith("Free space:"))
    }

    @Test
    fun tooLittleFreeMemoryIsExplainedWithNumbers() {
        readyModel()
        shadowOf(context.getSystemService(android.app.ActivityManager::class.java)).setMemoryInfo(
            android.app.ActivityManager.MemoryInfo().apply { totalMem = 11_500_000_000L; availMem = 1_800_000_000L })
        open(CommandSheetFragment())
        waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
        find<EditText>(R.id.commandEdit)!!.run {
            setText("Verschiebe die PDFs aus Download nach Documents")
            onEditorAction(EditorInfo.IME_ACTION_GO)
        }
        waitForMessage(R.string.ai_start_failed_title)
        val message = text(R.id.messageText)
        assertTrue(message, "1.8" in message && "3.2" in message)
        assertTrue(shown(R.id.retryButton))
    }

    @Test
    fun aRunningDownloadIsFollowedAndAFailureOffersARetry() {
        val manager = context.getSystemService(DownloadManager::class.java)
        val id = manager.enqueue(DownloadManager.Request(Uri.parse("https://example.org/model.gguf")))
        context.getSharedPreferences("command_model", Context.MODE_PRIVATE).edit().putLong("download_id", id)
            .putString("download_for", CommandModel.FILE_NAME).commit()
        val request = shadowOf(shadowOf(manager).getRequest(id))
        request.status = DownloadManager.STATUS_RUNNING
        request.bytesSoFar = CommandModel.SIZE / 4
        open(CommandSheetFragment())
        waitFor("the progress") { shown(R.id.percentText) && text(R.id.percentText).startsWith("25") }
        assertTrue(shown(R.id.downloadProgress))
        assertFalse(shown(R.id.setupButton))

        request.status = DownloadManager.STATUS_FAILED
        waitFor("the failure") { shown(R.id.setupButton) }
        assertEquals(context.getString(R.string.ai_download_failed), text(R.id.downloadText))
        assertEquals(context.getString(R.string.ai_setup_retry), text(R.id.setupButton))

        // "Use mobile data" queues the download again, now allowed over metered networks.
        click(R.id.mobileDataButton)
        waitFor("the new download") { shadowOf(manager).requestCount == 1 && shown(R.id.downloadProgress) }
        assertEquals(null, shadowOf(manager).getRequest(id))
        val newId = context.getSharedPreferences("command_model", Context.MODE_PRIVATE).getLong("download_id", -1)
        assertTrue(shadowOf(shadowOf(manager).getRequest(newId)).allowedOverMetered)
    }

    /** The sheet opens on a download that waits for Wi-Fi: "Use mobile data" is there without the setup page before it. */
    @Test
    fun aDownloadWaitingForWifiCanGoOnOverMobileData() {
        // Robolectric's download service cannot say what a download waits for.
        mockkObject(CommandModel)
        try {
            every { CommandModel.state(any(), any()) } returns
                CommandModel.State.Downloading(1, CommandModel.SIZE, paused = true, waitingForWifi = true)
            every { CommandModel.startDownload(any(), any<Boolean>(), any<CommandDesign>()) } returns true
            open(CommandSheetFragment())
            waitFor("the offer") { shown(R.id.mobileDataButton) }

            click(R.id.mobileDataButton)
            waitFor("the start") { runCatching { verify(exactly = 1) { CommandModel.startDownload(any(), true, any<CommandDesign>()) } }.isSuccess }
        } finally {
            unmockkObject(CommandModel)
        }
    }

    @Test
    fun aReadyModelThatCannotLoadSaysSoAndOffersARetry() {
        readyModel()
        open(CommandSheetFragment())
        waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
        assertTrue(chips(R.id.exampleChips).isNotEmpty())
        val edit = find<EditText>(R.id.commandEdit)!!
        edit.setText("Verschiebe die PDFs aus Download nach Documents")
        edit.onEditorAction(EditorInfo.IME_ACTION_GO)
        waitForMessage(R.string.ai_start_failed_title)
        assertTrue(shown(R.id.retryButton))
        click(R.id.retryButton)
        waitForMessage(R.string.ai_start_failed_title)
    }

    /** Google's crash data, 26.12.2026: the model gave up only after the sheet was closed, and its message had no screen. */
    @Test
    fun aModelThatFailsAfterTheSheetWasClosedSaysNothing() {
        readyModel()
        val gate = CompletableDeferred<Unit>()
        var isAsked = false
        // A coroutine reports its crash here instead of throwing it into the test.
        var crash: Throwable? = null
        val thread = Thread.currentThread()
        val handler = thread.uncaughtExceptionHandler
        thread.setUncaughtExceptionHandler { _, e -> crash = e }
        mockkObject(CommandEngine)
        try {
            coEvery { CommandEngine.warmUp(any(), any()) } returns Unit
            coEvery { CommandEngine.answer(any(), any(), any()) } coAnswers {
                isAsked = true
                // Native code does not notice a cancel.
                withContext(NonCancellable) { gate.await() }
                throw IllegalStateException("The model is gone")
            }
            open(CommandSheetFragment())
            waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
            find<EditText>(R.id.commandEdit)!!.setText("Verschiebe die PDFs aus Download nach Documents")
            find<EditText>(R.id.commandEdit)!!.onEditorAction(EditorInfo.IME_ACTION_GO)
            waitFor("the model") { isAsked }
            sheet.dismiss()
            waitFor("the sheet to close") { !sheet.isAdded }
            gate.complete(Unit)
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(crash)
        } finally {
            thread.uncaughtExceptionHandler = handler
            unmockkObject(CommandEngine)
        }
    }

    @Test
    fun theGuardedDesignNeedsNoModelForARefusal() {
        readyModel()
        CommandDesign.setDesign(context, "guarded")
        open(CommandSheetFragment())
        waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
        find<EditText>(R.id.commandEdit)!!.setText("Pack alle Fotos in eine ZIP Datei")
        find<EditText>(R.id.commandEdit)!!.onEditorAction(EditorInfo.IME_ACTION_GO)
        waitForMessage(R.string.ai_refused_unsupported_title)
        assertEquals(context.getString(R.string.ai_net_refuse_archive), text(R.id.messageText))
    }

    @Test
    fun theTypedCommandSurvivesARotation() {
        readyModel()
        open(CommandSheetFragment())
        waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
        find<EditText>(R.id.commandEdit)!!.setText("Sortiere Download")
        controller.recreate()
        sheet = activity.supportFragmentManager.findFragmentByTag(CommandSheetFragment.TAG) as CommandSheetFragment
        waitFor("the restored input") { shown(R.id.commandLayout) && text(R.id.commandEdit) == "Sortiere Download" }
    }

    @Test
    fun shouldReportInterrupted_onlyForAForeignProcessId() {
        assertFalse(CommandSheetFragment.shouldReportInterrupted(null, "live"))
        assertFalse(CommandSheetFragment.shouldReportInterrupted("live", "live"))
        assertTrue(CommandSheetFragment.shouldReportInterrupted("dead", "live"))
    }

    @Test
    fun aPresetPlanSurvivesARotationWithoutAModel() {
        file("Download/a.pdf")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        controller.recreate()
        sheet = activity.supportFragmentManager.findFragmentByTag(CommandSheetFragment.TAG) as CommandSheetFragment
        waitFor("the preview again") { shown(R.id.previewCard) }
        assertFalse(shown(R.id.setupLayout))
        assertEquals(context.getString(R.string.ai_action_move), text(R.id.actionTitle))
    }

    @Test
    fun aKilledProcessDuringARunShowsInterruptedInsteadOfResubmitting() {
        file("Download/a.pdf")
        folder("Documents")
        open(moveSheet())
        waitFor("the preview") { shown(R.id.previewCard) }
        CommandSheetFragment::class.java.getDeclaredField("executing").apply { isAccessible = true }
            .setBoolean(sheet, true)
        val saved = activity.supportFragmentManager.saveFragmentInstanceState(sheet)!!
        val mState = saved.javaClass.getDeclaredField("mState").apply { isAccessible = true }
        val bundle = mState.get(saved) as android.os.Bundle
        // New process: the UUID written by the dead one no longer matches.
        (bundle.getBundle("savedInstanceState") ?: bundle).putString("executing", "dead-process-id")
        sheet.dismiss()
        waitFor("the sheet to close") { activity.supportFragmentManager.findFragmentByTag(CommandSheetFragment.TAG) == null }

        val restored = moveSheet()
        restored.setInitialSavedState(saved)
        restored.show(activity.supportFragmentManager, CommandSheetFragment.TAG)
        sheet = restored
        waitForMessage(R.string.ai_interrupted_title)
        assertEquals(context.getString(R.string.ai_interrupted_text), text(R.id.messageText))
        assertFalse(shown(R.id.previewCard))
        assertFalse(shown(R.id.setupLayout))
        assertTrue(File(root, "Download/a.pdf").exists())
    }

    @Test
    fun removingTheModelDeletesItAfterAConfirmation() {
        val model = readyModel()
        open(CommandSheetFragment())
        waitFor("the input") { shown(R.id.commandLayout) && !shown(R.id.setupLayout) }
        click(R.id.removeModelButton)
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        waitFor("the removal") { !model.exists() && snackbarText() == context.getString(R.string.ai_removed) }
        assertFalse(sheet.isAdded)
    }

    @Test
    fun duplicateCommandShowsBytesAndCancelsWhileWaitingForTheNameLock() {
        val keep = file("Download/original.pdf", "same").apply { setLastModified(1_000_000) }
        val extra = file("Download/extra.pdf", "same").apply { setLastModified(2_000_000) }
        folder("Documents")
        open(CommandSheetFragment.withPlan("Verschiebe die Duplikate aus Download nach Documents",
            CommandPlan("move", "Download", "Documents")))
        waitFor("the preview") { shown(R.id.previewCard) }
        val service = Robolectric.buildService(me.zhanghai.android.files.filejob.FileJobService::class.java).create()
        try {
            me.zhanghai.android.files.provider.linux.LinuxCopyMove.withNameLock {
                click(R.id.confirmButton)
                waitFor("bytes checked") {
                    // Which number is shown depends on how far the worker gets between two looks. Both faces of the switcher count:
                    // on a slow machine Robolectric leaves the old one in front (seen on one core, 29.12.2026).
                    val faces = find<android.widget.TextSwitcher>(R.id.loadingText)!!
                    val checking = context.getString(R.string.duplicate_checking)
                    (0 until faces.childCount).any { face ->
                        val text = (faces.getChildAt(face) as TextView).text
                        text.startsWith(checking) && text.removePrefix(checking).any { it in '1'..'9' }
                    }
                }
                assertTrue(shown(R.id.cancelButton))
                click(R.id.cancelButton)
                waitFor("cancelled result") { snackbarText()?.contains(context.getString(R.string.analysis_cancelled)) == true }
            }
            assertTrue(keep.exists() && extra.exists())
            assertFalse(File(root, "Documents/extra.pdf").exists())
        } finally {
            service.destroy()
        }
    }
}
