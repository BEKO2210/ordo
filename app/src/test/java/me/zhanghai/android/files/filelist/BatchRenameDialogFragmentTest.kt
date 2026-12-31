/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.graphics.Color
import android.graphics.Rect
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.provider.sftp.SftpFileSystem
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.sftp.client.Authority
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.picture
import me.zhanghai.android.files.testing.resetFileJobService
import me.zhanghai.android.files.testing.runStartedFileJobs
import me.zhanghai.android.files.testing.screenshotFolder
import me.zhanghai.android.files.testing.startJournalsAgain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])
class BatchRenameDialogFragmentTest : NewDesignScreens() {
    @get:Rule val folder = TemporaryFolder()

    class HostActivity : AppActivity()

    class Host : Fragment(android.R.layout.simple_list_item_1), BatchRenameDialogFragment.Listener {
        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            bindRenameUndo(view) {}
        }
        var received: List<Pair<FileItem, String>>? = null
        override fun fileNames(): List<String> = listOf("occupied.txt")
        override fun renameFiles(renames: List<Pair<FileItem, String>>) { received = renames }
    }

    private val dialog: Dialog get() = ShadowDialog.getLatestDialog()
    private val list get() = dialog.findViewById<RecyclerView>(R.id.renameList)!!
    private val edit get() = dialog.findViewById<EditText>(R.id.patternEdit)!!
    private val ok get() = dialog.findViewById<TextView>(R.id.renameAccept)!!
    private fun tap(id: Int) { dialog.findViewById<View>(id)!!.performClick() }
    private fun waitForRows(count: Int) = idleMainUntil { list.adapter!!.itemCount == count + 1 }

    private fun show(names: List<String>, remote: Boolean = false): Host {
        Settings.ROOT_STRATEGY.putValue(RootStrategy.NEVER)
        val server = if (remote) SftpFileSystem(io.mockk.mockk<SftpFileSystemProvider>(), Authority("host", 22, "user")) else null
        val files = names.mapTo(FileItemSet()) {
            val item = Paths.get(folder.newFile(it).apply { writeText(it) }.path).loadFileItem()
            if (server == null) item else item.copy(path = server.getPath("/$it"))
        }
        val controller = Robolectric.buildActivity(HostActivity::class.java)
        controllers += controller
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        val activity = controller.setup().get()
        val host = Host()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, host, "host").commitNow()
        BatchRenameDialogFragment.show(files, host)
        settle(activity)
        waitForRows(names.size)
        return host
    }

    @Test fun allRowsAreReachableAndErrorsAwayFromTheScreenDisableRename() {
        show((1..301).map { "a$it.txt" })
        folder.newFile("taken301.txt")
        // Refresh the directory snapshot when a new sheet is created.
        controllers.first().recreate()
        settle(controllers.first().get())
        val issues = dialog.findViewById<TextView>(R.id.renameIssues)
        for (prefix in listOf("tak", "taken", "other", "taken")) edit.setText(prefix)
        idleMainUntil { issues.isShown && issues.text == dialog.context.getString(R.string.batch_issues, 1) }
        assertFalse(ok.isEnabled)
        assertEquals(302, list.adapter!!.itemCount)
        assertTrue(list.childCount < 301)
        tap(R.id.renameIssues)
        settle(controllers.first().get())
        val last = list.findViewHolderForAdapterPosition(301)?.itemView
        assertNotNull("The jump must show the last row", last)
        assertTrue(last!!.findViewById<TextView>(R.id.newName).text.contains("taken301.txt"))
        assertTrue(last.findViewById<TextView>(R.id.problem).isShown)
        dialog.cancel()
        assertEquals(302, folder.root.listFiles()!!.size)
    }

    @Test fun changesOnlyCountMatchesAndNeverSubmitOnCancel() {
        val host = show(listOf("one.txt", "two.txt"))
        tap(R.id.modeReplace)
        edit.setText("one")
        idleMainUntil { dialog.findViewById<View>(R.id.renameIssues).visibility == View.VISIBLE }
        assertFalse(ok.isEnabled)
        dialog.findViewById<EditText>(R.id.otherEdit).setText("new")
        idleMainUntil { ok.isEnabled }
        assertEquals(dialog.context.getString(R.string.batch_confirm, 1), ok.text.toString())
        tap(R.id.renameCancel)
        assertNull(host.received)
        assertEquals(setOf("one.txt", "two.txt"), folder.root.list()!!.toSet())
    }

    @Test fun invalidNamesAndDuplicatesNeverStartAJob() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h740dp-port-notnight-xhdpi")
        show(listOf("a.txt", "a.md"))
        edit.setText("a/b")
        assertFalse(ok.isEnabled)
        tap(R.id.modeExtension)
        edit.setText(".md")
        idleMainUntil { dialog.findViewById<View>(R.id.renameIssues).visibility == View.VISIBLE }
        if (screenshotFolder != null) {
            shoot(controllers.first().get(), "konflikt", Look.PHONE_360, dialog.window, sound = false)
        }
        ok.performClick()
        assertTrue(dialog.isShowing)
        assertFalse(ok.isEnabled)
        assertEquals(setOf("a.txt", "a.md"), folder.root.list()!!.toSet())
    }

    @Test fun restoreFieldsAndCompanionsAfterRecreation() {
        show(listOf("a.jpg", "a.jpg.ordo-edit.json", "a.jpg.ordo-edit.json.bak"))
        edit.setText("Trip")
        tap(R.id.startPlus)
        tap(R.id.digitsPlus)
        tap(R.id.frontButton)
        controllers.first().recreate()
        settle(controllers.first().get())
        waitForRows(3)
        assertEquals("Trip", edit.text.toString())
        assertEquals("2", dialog.findViewById<EditText>(R.id.startValue).text.toString())
        assertTrue(dialog.findViewById<View>(R.id.frontButton).isSelected)
        assertEquals(dialog.context.getString(R.string.batch_confirm, 1), ok.text.toString())
    }

    @Test fun networkRetainsNumberingOnlyAndPassesOriginalPaths() {
        val host = show(listOf("a.txt", "b.txt"), remote = true)
        assertFalse(dialog.findViewById<View>(R.id.modeExtension).isShown)
        edit.setText("Trip_{n}")
        idleMainUntil { ok.isEnabled }
        ok.performClick()
        assertEquals(listOf("Trip_01.txt", "Trip_02.txt"), host.received!!.map { it.second })
        assertFalse(dialog.isShowing)
    }

    @Test fun actualJobFollowsDisplayOrderAndOffersOneUndoAcrossRotation() {
        startJournalsAgain()
        try {
            show(listOf("b.txt", "a.txt"))
            edit.setText("Part")
            idleMainUntil { ok.isEnabled }
            val button = ok
            repeat(2) { button.performClick() }
            runStartedFileJobs()
            assertEquals(setOf("Part01.txt", "Part02.txt"), folder.root.list()!!.toSet())
            assertEquals("b.txt", folder.root.resolve("Part01.txt").readText())
            val controller = controllers.first()
            controller.recreate()
            val action = com.google.android.material.R.id.snackbar_action
            idleMainUntil { controller.get().findViewById<View>(action)?.isShown == true }
            controller.get().findViewById<View>(action).performClick()
            runStartedFileJobs()
            assertEquals(setOf("a.txt", "b.txt"), folder.root.list()!!.toSet())
            assertEquals("a.txt", folder.root.resolve("a.txt").readText())
        } finally {
            resetFileJobService()
        }
    }

    @Test fun blankPatternsAndUnmatchedReplacementsCannotSubmit() {
        show(listOf("a.txt", "b.txt"))
        edit.setText("  ")
        idleMainUntil { dialog.findViewById<View>(R.id.renameIssues).isShown }
        assertFalse(ok.isEnabled)
        tap(R.id.modeReplace)
        edit.setText("absent")
        idleMainUntil { ok.text.toString() == dialog.context.getString(R.string.batch_confirm, 0) }
        assertFalse(ok.isEnabled)
        ok.performClick()
        assertTrue(dialog.isShowing)
    }

    @Test fun typingAfterClearingAllFiveNamesKeepsTheEditorAndKeyboard() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h390dp-port-notnight-xhdpi")
        show((1..5).map { "a$it.txt" })
        val activity = controllers.first().get()
        val ime = dialog.context.getSystemService(InputMethodManager::class.java)
        val issues = dialog.findViewById<View>(R.id.renameIssues)
        fun checkField(mode: Int, id: Int, value: String) {
            val field = dialog.findViewById<EditText>(id)!!
            field.setText(value)
            idleMainUntil { ok.isEnabled }
            settle(activity)
            assertTrue(field.requestFocus())
            ime.showSoftInput(field, 0)
            settle(activity)
            assertTrue(field.hasFocus())
            assertTrue(shadowOf(ime).isSoftInputVisible)
            val input = field.onCreateInputConnection(EditorInfo())!!
            val lost = mutableListOf<View?>()
            val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { previous, next ->
                if (previous === field && next !== field) lost.add(next)
            }
            list.viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
            var top: Int? = null
            fun checkEditor() {
                assertSame("focus lost to $lost", field, dialog.currentFocus)
                val visible = Rect(0, 0, field.width, field.height)
                list.offsetDescendantRectToMyCoords(field, visible)
                val state = "mode $mode field $id bounds $visible list ${list.height}"
                if (top == null) top = visible.top
                assertEquals(state, top, visible.top)
                assertTrue("focus lost to $lost", lost.isEmpty())
                assertTrue(state, visible.top >= 0 && visible.bottom <= list.height)
                assertTrue(state, shadowOf(ime).isSoftInputVisible)
            }
            checkEditor()
            fun clear() {
                field.selectAll()
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                assertEquals("", field.text.toString())
            }
            fun typeAgain() {
                input.commitText(value, 1)
                idleMainUntil { ok.isEnabled }
                settle(activity)
                assertEquals(value, field.text.toString())
                checkEditor()
            }
            clear()
            typeAgain()
            clear()
            idleMainUntil {
                when {
                    mode == R.id.modeNumber -> issues.isShown
                    id == R.id.otherEdit -> ok.isEnabled
                    else -> ok.text.toString() == dialog.context.getString(R.string.batch_confirm, 0)
                }
            }
            settle(activity)
            for (key in listOf(KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_MOVE_HOME)) {
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                settle(activity)
            }
            checkEditor()
            typeAgain()
            list.viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        }
        for (mode in listOf(R.id.modeNumber, R.id.modeExtension, R.id.modeAdd, R.id.modeReplace)) {
            tap(mode)
            checkField(mode, R.id.patternEdit, "a")
            when (mode) {
                R.id.modeNumber -> {
                    checkField(mode, R.id.startValue, "1")
                    checkField(mode, R.id.digitsValue, "2")
                }
                R.id.modeAdd, R.id.modeReplace -> checkField(mode, R.id.otherEdit, "Z")
            }
        }
    }

    @Test fun bothTextFieldsStayLiveAndLongFileNamesAreComplete() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h740dp-port-night-xhdpi")
        val stem = "Sommerurlaub an der Nordsee – Ansicht vom alten Leuchtturm 2026"
        show(listOf("$stem.jpg", "Reise.jpg"))
        tap(R.id.modeAdd)
        edit.setText("Vorher ")
        dialog.findViewById<EditText>(R.id.otherEdit).setText(" fertig")
        idleMainUntil { ok.isEnabled }
        val activity = controllers.first().get()
        settle(activity)
        val first = list.findViewHolderForAdapterPosition(1)!!.itemView
        assertTrue(first.findViewById<TextView>(R.id.oldName).text.contains("$stem.jpg"))
        assertTrue(first.findViewById<TextView>(R.id.newName).text.contains("Vorher $stem fertig.jpg"))
        for (id in listOf(R.id.oldName, R.id.newName)) {
            val label = first.findViewById<TextView>(id)
            assertTrue(label.width <= list.width)
            assertTrue("${label.lineCount} lines at ${label.width} px: ${label.text}", label.lineCount in 2..3)
        }
        tap(R.id.modeReplace)
        edit.setText("SOMMER")
        dialog.findViewById<EditText>(R.id.otherEdit).setText("Winter")
        idleMainUntil { ok.isEnabled }
        assertEquals(dialog.context.getString(R.string.batch_confirm, 1), ok.text.toString())
        if (screenshotFolder != null) shoot(activity, "ersetzen", Look.PHONE_360, dialog.window, sound = false)
        tap(R.id.matchCase)
        idleMainUntil { ok.text.toString() == dialog.context.getString(R.string.batch_confirm, 0) }
        assertFalse(ok.isEnabled)
        tap(R.id.modeAdd)
        assertEquals("Vorher ", edit.text.toString())
        assertEquals(" fertig", dialog.findViewById<EditText>(R.id.otherEdit).text.toString())
    }

    @Test fun veryLongNamesKeepTheChangedMiddleAndTheExtensionInView() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h740dp-port-notnight-xhdpi")
        val prefix = "Berlin ".repeat(17)
        val suffix = " Reise".repeat(18) + ".mkv"
        show(listOf("${prefix}Sommer$suffix", "Reise.jpg"))
        tap(R.id.modeReplace)
        edit.setText("Sommer")
        dialog.findViewById<EditText>(R.id.otherEdit).setText("Winter")
        idleMainUntil { ok.isEnabled }
        val activity = controllers.first().get()
        shoot(activity, "lange-namen", Look.PHONE_360, dialog.window, sound = false)
        val first = list.findViewHolderForAdapterPosition(1)!!.itemView
        for ((id, change) in listOf(R.id.oldName to "Sommer", R.id.newName to "Winter")) {
            val label = first.findViewById<TextView>(id)
            assertTrue(label.width <= list.width)
            assertTrue("${label.lineCount} lines at ${label.width} px: ${label.text}", label.lineCount in 2..3)
            assertTrue(label.text.contains(change) && label.text.contains(".mkv") && label.text.contains("…"))
            assertTrue(label.text.toString(), label.text.contains(" … "))
            assertTrue(label.contentDescription.contains(prefix + change + suffix))
            for (line in 0 until label.lineCount) assertTrue(label.layout.getLineRight(line) <= label.width + 1)
        }
        val longName = first.findViewById<TextView>(R.id.newName)
        assertTrue(longName.performClick())
        settle(activity)
        assertTrue(longName.text.contains(prefix + "Winter" + suffix))
    }

    @Test fun sheetInBothDesigns() {
        for (design in listOf("golden", "classic")) for (tablet in listOf(false, true)) for (night in listOf(false, true)) {
            Settings.DESIGN.putValue(design)
            val size = if (tablet) "sw800dp-w800dp-h1280dp" else "w360dp-h740dp"
            val light = if (night) "night" else "notnight"
            RuntimeEnvironment.setQualifiers("de-$size-port-$light-xhdpi")
            show(listOf("Clip_14.mkv", "Clip_16.mkv", "Clip_18.mkv", "Clip_20.mkv"))
            edit.setText("TV Show S04E")
            idleMainUntil { ok.isEnabled }
            val activity = controllers.first().get()
            shoot(activity, "umbenennen-$design-$size-$light", if (tablet) Look.TABLET_UP else Look.PHONE_360,
                dialog.window, sound = false)
            // Measure the rendered fill with the same renderer as the reference screenshots.
            val rendered = picture(dialog.window!!)
            val position = IntArray(2)
            ok.getLocationInWindow(position)
            val fill = rendered.getPixel(position[0] + ok.width / 2, position[1] + ok.height / 4)
            rendered.recycle()
            assertEquals(255, Color.alpha(fill))
            val ratio = ColorUtils.calculateContrast(ok.currentTextColor, fill)
            assertTrue("$design $size $light contrast $ratio text ${ok.currentTextColor} fill $fill", ratio >= 4.5)
            closeAll()
            folder.root.listFiles()!!.forEach { it.delete() }
        }
    }
}
