/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.analysis

import android.os.Looper
import android.view.MotionEvent
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import me.zhanghai.android.files.trash.Trash
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.io.RandomAccessFile
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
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
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowDialog

internal fun android.app.Dialog.confirmationRows(): List<View> {
    val list = findViewById<RecyclerView>(R.id.recyclerView)!!
    list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY))
    list.layout(0, 0, 1080, 6000)
    return list.children.toList()
}

/**
 * Storage analysis through [AnalysisActivity]: scanning a temp tree, overview results, cleanup pages,
 * cancel/rescan, and rotation keeping the done state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class AnalysisFragmentTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var controller: ActivityController<AnalysisActivity>
    private lateinit var root: File

    private val activity: AnalysisActivity
        get() = controller.get()

    private val fragment: AnalysisFragment
        get() = activity.supportFragmentManager.fragments.filterIsInstance<AnalysisFragment>().single()

    private val viewModel: AnalysisViewModel
        get() = ViewModelProvider(fragment)[AnalysisViewModel::class.java]

    private val overview: View
        get() = fragment.requireView().findViewById(R.id.overview)

    private val recycler: RecyclerView
        get() = fragment.requireView().findViewById(R.id.recyclerView)

    private val scanView: View
        get() = fragment.requireView().findViewById(R.id.scanView)

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.MOTION.putValue("off")
        root = folder.newFolder("storage")
        seed(root)
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) {
            controller.pause().stop().destroy()
        }
    }

    private fun seed(dir: File) {
        val day = 24L * 60 * 60 * 1000
        val dup = ByteArray(2048) { 3 }
        File(dir, "Download").mkdirs()
        File(dir, "Download/a.bin").writeBytes(dup)
        File(dir, "Download/b.bin").writeBytes(dup)
        File(dir, "Download/app.apk").writeBytes(ByteArray(120))
        File(dir, "Download/stale.txt").also {
            it.writeText("stale")
            assertTrue(it.setLastModified(System.currentTimeMillis() - 200 * day))
        }
        RandomAccessFile(File(dir, "Download/big.bin"), "rw").use {
            it.setLength(StorageAnalysis.LARGE_FILE_SIZE)
        }
        File(dir, "DCIM").mkdirs()
        File(dir, "DCIM/photo.jpg").writeBytes(ByteArray(64))
        File(dir, "JunkEmpty").mkdirs()
    }

    private fun launch(page: String? = null, storage: File = root) {
        val intent = AnalysisActivity.createIntent(RuntimeEnvironment.getApplication(), storage.path, page)
        controller = Robolectric.buildActivity(AnalysisActivity::class.java, intent).setup()
        idleMainUntil {
            val state = viewModel.state.value
            state is AnalysisState.Done || state is AnalysisState.Failed
        }
        shadowOf(Looper.getMainLooper()).idle()
        layOut()
    }

    private fun layOut() {
        val content = fragment.requireView()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        content.layout(0, 0, 1080, 4000)
        if (recycler.isVisible) {
            recycler.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
            )
            recycler.layout(0, 0, 1080, 4000)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun toolbarTitle(): String =
        (activity.supportActionBar?.title ?: fragment.requireView().findViewById<Toolbar>(R.id.toolbar).title)
            .toString()

    private fun cardRows(listId: Int): List<MaterialCardView> {
        val list = fragment.requireView().findViewById<ViewGroup>(listId)
        return (0 until list.childCount).map { list.getChildAt(it) }.filterIsInstance<MaterialCardView>()
    }

    private fun cardNamed(listId: Int, label: String): MaterialCardView =
        cardRows(listId).single { it.contentDescription?.toString()?.contains(label) == true }

    private fun rowName(position: Int): String =
        recycler.findViewHolderForAdapterPosition(position)!!.itemView
            .findViewById<TextView>(R.id.nameText).text.toString()

    @Test
    @Suppress("DEPRECATION")
    fun upDropsSelectionAndSelectExtrasUnchecksTheKeeper() {
        launch(page = "duplicates")
        layOut()
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        val group = (viewModel.state.value as AnalysisState.Done).result.duplicates.single()
        // Even a stale Select all action from another page cannot select the keeper.
        assertEquals(setOf(group.files.last().path), viewModel.selectedPaths)
        // A selection restored from an older version might already contain both.
        viewModel.replaceSelection(group.files.map { it.path })
        assertEquals(2, viewModel.selectedPaths.size)
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all_but_newest))
        assertEquals(setOf(group.files.last().path), viewModel.selectedPaths)
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        assertTrue(viewModel.selectedPaths.isEmpty())
        assertFalse(fragment.requireView().findViewById<View>(R.id.actionBar).isVisible)
    }

    private fun duplicateRow(name: String): View {
        // After the action bar appears the window can lay out a smaller viewport again.
        // Look up positions in the adapter, scrolling off-screen rows into the real RecyclerView.
        val positions = (0 until recycler.adapter!!.itemCount).filter { position ->
            val row = recycler.findViewHolderForAdapterPosition(position)?.itemView
                ?: scrollToRow(position)
            row.findViewById<TextView?>(R.id.nameText)?.text?.toString() == name
        }
        val position = positions.single()
        return recycler.findViewHolderForAdapterPosition(position)?.itemView ?: scrollToRow(position)
    }

    private fun scrollToRow(position: Int): View {
        (recycler.layoutManager as androidx.recyclerview.widget.LinearLayoutManager)
            .scrollToPositionWithOffset(position, 0)
        recycler.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)
        return checkNotNull(recycler.findViewHolderForAdapterPosition(position)) {
            "No row at $position after scrolling"
        }.itemView
    }

    @Test
    @Suppress("DEPRECATION")
    fun bulkSelectionPlusTapAndLongPressCannotAddTheLastCopy() {
        launch(page = "duplicates")
        val group = (viewModel.state.value as AnalysisState.Done).result.duplicates.single()
        val rule = recycler.findViewHolderForAdapterPosition(0)!!.itemView as TextView
        assertEquals(activity.getString(R.string.duplicate_rule) + " " +
            activity.getString(R.string.duplicate_which), rule.text.toString())
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all_but_newest))
        layOut()
        val first = duplicateRow(group.files.first().name)
        assertEquals(activity.getString(R.string.duplicate_kept), first.findViewById<TextView>(R.id.keptText).text)
        assertTrue(first.findViewById<View>(R.id.keptText).isVisible)
        first.performClick()
        assertEquals(setOf(group.files.last().path), viewModel.selectedPaths)
        first.performLongClick()
        assertEquals(setOf(group.files.last().path), viewModel.selectedPaths)
        duplicateRow(group.files.last().name).performClick()
        layOut()
        duplicateRow(group.files.first().name).performLongClick()
        assertEquals(setOf(group.files.first().path), viewModel.selectedPaths)
        layOut()
        assertFalse(duplicateRow(group.files.first().name).findViewById<View>(R.id.keptText).isVisible)
        assertTrue(duplicateRow(group.files.last().name).findViewById<View>(R.id.keptText).isVisible)
    }

    @Test
    @Suppress("DEPRECATION")
    fun earlierVisitAndAnotherPageLeaveNoSelectionEvenForTheSameFile() {
        launch(page = "duplicates")
        duplicateRow("a.bin").performLongClick()
        assertEquals(setOf(File(root, "Download/a.bin").path), viewModel.selectedPaths)
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        layOut()
        viewModel.selectedPaths += File(root, "Download/b.bin").path
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_duplicates)).performClick()
        layOut()
        assertTrue(viewModel.selectedPaths.isEmpty())
        assertFalse(fragment.requireView().findViewById<View>(R.id.actionBar).isVisible)
    }

    @Test
    fun returningToTheActivityCannotReuseAnEarlierSelection() {
        launch(page = "duplicates")
        duplicateRow("a.bin").performLongClick()
        assertEquals(1, viewModel.selectedPaths.size)
        controller.pause().stop().restart().start().resume().visible()
        layOut()
        assertTrue(viewModel.selectedPaths.isEmpty())
        assertFalse(fragment.requireView().findViewById<View>(R.id.actionBar).isVisible)
    }

    @Test
    fun rebindDuringPressCancelsTheGestureAndTheSingletonOpensItsFolder() {
        launch(page = "duplicates")
        val group = (viewModel.state.value as AnalysisState.Done).result.duplicates.single()
        val remove = group.files.first()
        val keep = group.files.last()
        val old = duplicateRow(remove.name)
        fun touch(action: Int) {
            val event = MotionEvent.obtain(0, 0, action, 2f, 2f, 0)
            old.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        assertTrue(File(remove.path).delete())
        viewModel.removeDeleted(setOf(remove.path))
        idleMainUntil { (viewModel.state.value as AnalysisState.Done).result.duplicates.single().files.size == 1 }
        layOut()
        touch(MotionEvent.ACTION_UP)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.selectedPaths.isEmpty())
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        assertEquals(activity.getString(R.string.duplicate_only),
            (recycler.findViewHolderForAdapterPosition(1)!!.itemView as TextView).text.toString())
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        layOut()
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_duplicates)).performClick()
        layOut()
        val row = duplicateRow(keep.name)
        assertTrue(row.findViewById<View>(R.id.keptText).isVisible)
        row.performLongClick()
        assertTrue(viewModel.selectedPaths.isEmpty())
        row.performClick()
        val intent = shadowOf(activity).nextStartedActivity!!
        assertTrue(intent.getStringExtra(FileListActivity.EXTRA_FOCUS_PATH)!!.endsWith(keep.name))
        assertTrue(File(keep.path).exists())
    }

    @Test
    fun deleteDialogShowsTheSelectedAndRemainingPlacesBeforeAnyChange() {
        val keep = File(root, "Download/base.apk").apply { writeText("same") }
        val sent = File(root, "WhatsApp/Media/WhatsApp Documents/base.apk").apply {
            parentFile!!.mkdirs()
            writeText("same")
        }
        launch(page = "duplicates")
        val copies = (viewModel.state.value as AnalysisState.Done).result.duplicates.single { it.files.first().name == "base.apk" }
        assertEquals(keep.path, copies.files.first().path)
        val index = (0 until recycler.adapter!!.itemCount).single { i ->
            val row = recycler.findViewHolderForAdapterPosition(i)?.itemView ?: return@single false
            row.findViewById<TextView?>(R.id.nameText)?.text?.toString() == "base.apk" &&
                row.findViewById<TextView>(R.id.descriptionText).text.contains("WhatsApp")
        }
        recycler.findViewHolderForAdapterPosition(index)!!.itemView.performLongClick()
        assertEquals(setOf(sent.path), viewModel.selectedPaths)
        fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
        idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog()
        assertEquals(activity.getString(R.string.duplicate_permanent),
            dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
        val rows = dialog.confirmationRows()
        assertEquals(listOf(R.string.duplicate_kept, R.string.duplicate_remove, R.string.duplicate_undo_brief)
            .map { activity.getString(it) }, rows.map { it.findViewById<TextView>(R.id.labelText).text.toString() })
        val places = listOf("Download", "WhatsApp › " + activity.getString(R.string.navigation_standard_directory_documents))
        for ((index, place) in places.withIndex()) {
            val row = rows[index]
            val name = row.findViewById<TextView>(R.id.nameText)
            val label = row.findViewById<TextView>(R.id.labelText)
            val location = row.findViewById<TextView>(R.id.descriptionText)
            assertEquals("base.apk", name.text.toString())
            assertEquals(place, location.text.toString())
            assertEquals(label.currentTextColor, location.currentTextColor)
            assertTrue(name.currentTextColor != label.currentTextColor)
            assertEquals("${label.text}, " + activity.getString(R.string.duplicate_in, "base.apk", place),
                row.contentDescription.toString())
            for (child in listOf(label, name, location)) {
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, child.importantForAccessibility)
            }
        }
        dialog.dismiss()
        assertEquals("same", keep.readText())
        assertEquals("same", sent.readText())
    }

    @Test
    fun coarseDuplicatesWithoutTrashRequireExplicitConfirmation() {
        launch(page = "duplicates")
        mockkObject(DuplicateStamp.Companion, Trash)
        try {
            every { Trash.isEnabled } returns false
            every { DuplicateStamp.reliable(any()) } returns false
            duplicateRow("a.bin").performLongClick()
            fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
            idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
            val dialog = ShadowDialog.getLatestDialog()
            assertEquals(activity.getString(R.string.duplicate_permanent),
                dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
            val confirm = dialog.findViewById<TextView>(android.R.id.button1)!!
            assertTrue(confirm.isVisible)
            assertEquals(activity.getString(R.string.trash_delete_permanently_action), confirm.text.toString())
            assertEquals(listOf("b.bin", "a.bin"), dialog.confirmationRows().take(2).map {
                it.findViewById<TextView>(R.id.nameText).text.toString()
            })
            assertEquals(false, viewModel.deleteBusy.value)
            dialog.dismiss()
            for (name in listOf("a.bin", "b.bin")) {
                assertTrue(File(root, "Download/$name").readBytes().contentEquals(ByteArray(2048) { 3 }))
            }
        } finally {
            unmockkObject(DuplicateStamp.Companion, Trash)
        }
    }

    @Test
    fun leavingWithAnOpenQuestionClosesItBeforeTheSelectionIsCleared() {
        launch(page = "duplicates")
        duplicateRow("a.bin").performLongClick()
        fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
        idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        controller.pause().stop()
        assertFalse(dialog.isShowing)
        controller.restart().start().resume().visible()
        assertTrue(viewModel.selectedPaths.isEmpty())
        assertTrue(File(root, "Download/a.bin").exists())
    }

    @Test
    @Suppress("DEPRECATION")
    fun folderSelectAllWarnsFirstByNameForAnEntireGroupAndForItsLastCopy() {
        launch()
        cardNamed(R.id.folderList, "Download").performClick()
        layOut()
        fun confirm() {
            fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
            val group = (viewModel.state.value as AnalysisState.Done).result.duplicates.single()
            assertTrue(group.files.all { it.path in viewModel.selectedPaths })
            fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
            val dialog = ShadowDialog.getLatestDialog()
            val question = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
            val last = DuplicateText.list(activity, root.path, group.files, viewModel.selectedPaths)
            assertTrue(question.startsWith(activity.getString(R.string.duplicate_last_warning, last)))
            dialog.dismiss()
        }
        confirm()
        val removed = File(root, "Download/b.bin")
        assertTrue(removed.delete())
        viewModel.removeDeleted(setOf(removed.path))
        idleMainUntil { (viewModel.state.value as AnalysisState.Done).result.duplicates.single().files.size == 1 }
        layOut()
        confirm()
        assertTrue(File(root, "Download/a.bin").exists())
    }

    @Test
    fun staleWholeGroupSelectionOnATypePageAlsoWarnsBeforeTheQuestion() {
        val other = File(root, "DCIM/copy.jpg").apply { writeBytes(ByteArray(64)) }
        launch()
        cardNamed(R.id.filesList, activity.getString(R.string.analysis_kind_image)).performClick()
        layOut()
        duplicateRow(other.name).performLongClick()
        viewModel.selectedPaths += File(root, "DCIM/photo.jpg").path
        fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
        val dialog = ShadowDialog.getLatestDialog()
        val question = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertTrue(question.startsWith(activity.getString(R.string.duplicate_last_warning, "")))
        assertTrue(question.substringBefore("\n").contains(other.name))
        dialog.dismiss()
    }

    @Test
    fun questionAndResultNameTheExactCopiesAndBoundLongLists() {
        launch(page = "duplicates")
        val keep = ScannedFile(root.path + "/Download/base.apk", 1, 0)
        val sent = ScannedFile(root.path + "/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents/base.apk", 1, 1)
        val selection = DuplicateSelection(root.path, listOf(DuplicateGroup(listOf(keep, sent))), setOf(sent.path))
        val document = activity.getString(R.string.navigation_standard_directory_documents)
        val away = activity.getString(R.string.duplicate_in, "base.apk", "WhatsApp › $document")
        val stays = activity.getString(R.string.duplicate_in, "base.apk", "Download")
        val keptLine = activity.getString(R.string.duplicate_stays, stays)
        assertEquals(activity.getString(R.string.duplicate_away, away) + " · " + keptLine,
            DuplicateText.question(activity, selection))
        assertEquals(keptLine, DuplicateText.result(activity, selection, setOf(sent.path)))
        assertEquals(activity.getString(R.string.duplicate_unsafe), DuplicateText.result(activity, selection, emptySet()))
        val files = (1..7).map { ScannedFile(root.path + "/Work/copy-$it", 1, 0) }
        val many = DuplicateSelection(root.path, listOf(DuplicateGroup(files + keep)), files.map { it.path }.toSet())
        val message = DuplicateText.question(activity, many)
        assertTrue(message.contains("copy-5"))
        assertFalse(message.contains("copy-6"))
        assertTrue(message.contains("+2"))
        assertTrue(message.contains(keptLine))
    }

    @Test
    fun trashAndPermanentTitlesAndNotesFollowTheSelection() {
        launch()
        val keep = ScannedFile("${root.path}/Download/OrdoFall.apk", 1, 0)
        val away = ScannedFile("${root.path}/WhatsApp/OrdoFall.apk", 1, 0)
        val plan = DuplicateSelection(root.path, listOf(DuplicateGroup(listOf(keep, away))), setOf(away.path))
        assertEquals(activity.getString(R.string.duplicate_trash), DuplicateText.title(activity, 1, 0, false))
        for ((count, id) in listOf(0 to R.plurals.duplicate_trash_many, 1 to R.plurals.duplicate_mixed,
            2 to R.plurals.duplicate_permanent_many)) {
            assertEquals(activity.resources.getQuantityString(id, 2, 2), DuplicateText.title(activity, 2, count, false))
        }
        val rows = DuplicateText.rows(activity, plan, emptySet())
        assertEquals(listOf(keep, away, null), rows.map { it.file })
        assertEquals(activity.getString(R.string.duplicate_space), rows.last().label)
        for (permanent in 0..1) {
            assertEquals(activity.getString(R.string.duplicate_deleted, keep.name, "Download"),
                DuplicateText.deleted(activity, plan, setOf(away.path), permanent))
        }
    }

    @Test
    fun threeGroupsShowKeepersFirstAndEveryPermanentFileIsNamedEvenBeyondThePreview() {
        launch()
        val groups = (1..7).map { index ->
            DuplicateGroup(listOf("keep", "trash", "forever", "also").map {
                ScannedFile("${root.path}/Download/$it-$index", 1, 0)
            })
        }
        val chosen = groups.flatMap { it.files.drop(1) }.mapTo(hashSetOf()) { it.path }
        val permanent = groups.flatMap { it.files.drop(2) }.mapTo(hashSetOf()) { it.path }
        val plan = DuplicateSelection(root.path, groups, chosen)
        val rows = DuplicateText.rows(activity, plan, permanent)
        assertEquals(listOf("keep-1", "forever-1", "also-1", "trash-1"), rows.take(4).map { it.file?.name })
        assertEquals(3, rows.count { it.label == activity.getString(R.string.duplicate_kept) })
        assertEquals(activity.resources.getQuantityString(R.plurals.duplicate_more, 4, 4), rows[12].label)
        val named = rows.filter { it.label.endsWith(activity.getString(R.string.analysis_permanent)) }
        assertEquals(permanent.sorted(), named.map { it.file!!.path }.sorted())
        assertEquals(3, rows.count { it.label.endsWith(activity.getString(R.string.trash_title)) })
        assertEquals(activity.getString(R.string.duplicate_undo_brief), rows.last().label)
        val trashOnly = DuplicateText.rows(activity, plan, emptySet())
        assertEquals(14, trashOnly.size)
        assertEquals(activity.getString(R.string.duplicate_space), trashOnly.last().label)
    }

    @Test
    @Suppress("DEPRECATION")
    fun selectAllUsesVisibleRowsAndSkipsSharedMediaEvenWhenManuallySelectable() {
        val chat = File(root, "Android/media/app/video.mp4")
        val hidden = File(root, "Download/.hidden.bin")
        for (file in listOf(chat, hidden)) {
            file.parentFile!!.mkdirs()
            RandomAccessFile(file, "rw").use { it.setLength(StorageAnalysis.LARGE_FILE_SIZE + 1) }
        }
        launch(page = "large")
        assertEquals(2, recycler.adapter!!.itemCount)
        duplicateRow(chat.name).performLongClick()
        assertEquals(setOf(chat.path), viewModel.selectedPaths)
        viewModel.selectedPaths += hidden.path
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        assertEquals(setOf(File(root, "Download/big.bin").path), viewModel.selectedPaths)
    }

    @Test
    @Suppress("DEPRECATION")
    fun apkPageSelectAllAlsoProtectsTheKeeperAndNamesItAlongsideUnrelatedFiles() {
        val original = File(root, "Download/original.apk").apply { writeText("same") }
        val sent = File(root, "WhatsApp/sent.apk").apply { parentFile!!.mkdirs(); writeText("same") }
        launch()
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_apks)).performClick()
        layOut()
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        layOut()
        val chosen = setOf(sent.path, File(root, "Download/app.apk").path)
        assertEquals(chosen, viewModel.selectedPaths)
        duplicateRow(original.name).performClick()
        assertEquals(chosen, viewModel.selectedPaths)
        fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
        idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
        val dialog = ShadowDialog.getLatestDialog()
        val rows = dialog.confirmationRows()
        assertEquals(listOf("original.apk", "sent.apk", "app.apk"),
            rows.mapNotNull { it.findViewById<TextView>(R.id.nameText).text.toString().ifEmpty { null } })
        assertTrue(rows.first().contentDescription.contains(activity.getString(R.string.duplicate_kept)))
        assertTrue(rows.first().contentDescription.contains("Download"))
        assertTrue(rows.any { it.contentDescription.contains(activity.getString(R.string.analysis_permanent)) })
        dialog.dismiss()
    }

    // Select all on Duplicates reserves one copy. Exercise the full mixed selection in a folder.
    private fun openMixedFolder(extra: Int) {
        val mixed = File(root, "Mixed").apply { mkdir() }
        File(mixed, "a.bin").writeText("one")
        File(mixed, "b.bin").writeText("two")
        repeat(extra) { File(mixed, "c$it.bin").writeText("file$it") }
        launch()
        cardNamed(R.id.folderList, "Mixed").performClick()
    }

    @Test
    fun mixedDeletionNamesAllPermanentPathsEvenAfterTwenty() {
        openMixedFolder(24)
        layOut()
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        layOut()
        assertEquals(26, viewModel.selectedPaths.size)
        mockkObject(Trash)
        try {
            every { Trash.isEnabled } returns true
            every { Trash.canTrash(any()) } answers { firstArg<java8.nio.file.Path>().toString().endsWith("a.bin") }
            fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
            idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
            val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            val message = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
            val permanent = (viewModel.state.value as AnalysisState.Done).result.files
                .filter { it.path in viewModel.selectedPaths && !it.path.endsWith("a.bin") }
            assertEquals(permanent.map { it.path }, message.lines().filter { it.endsWith(".bin") })
            assertFalse(message.contains("a.bin"))
            assertEquals(25, permanent.size)
        } finally {
            unmockkObject(Trash)
        }
    }

    @Test
    fun mixedDeletionNamesBothOutcomesAndThePermanentFile() {
        openMixedFolder(0)
        layOut()
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        layOut()
        assertEquals(2, viewModel.selectedPaths.size)
        mockkObject(Trash)
        try {
            every { Trash.isEnabled } returns true
            every { Trash.canTrash(any()) } answers { firstArg<java8.nio.file.Path>().toString().endsWith("a.bin") }
            fragment.requireView().findViewById<View>(R.id.deleteButton).performClick()
            idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
            val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            val message = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
            assertTrue(message, message.contains("b.bin"))
            assertFalse(message, message.contains("a.bin"))
            assertEquals(activity.getString(R.string.delete), dialog.getButton(-1).text.toString())
        } finally {
            unmockkObject(Trash)
        }
    }

    @Test
    fun activityHostsFragmentAndShowsOverviewAfterScan() {
        launch()
        assertTrue(viewModel.state.value is AnalysisState.Done)
        assertFalse(scanView.isVisible)
        assertTrue(overview.isVisible)
        assertFalse(recycler.isVisible)
        assertEquals(activity.getString(R.string.analysis_title), toolbarTitle())
        val done = (viewModel.state.value as AnalysisState.Done).result
        assertTrue(done.duplicates.isNotEmpty())
        assertTrue(done.large.isNotEmpty())
        assertTrue(done.apks.isNotEmpty())
        assertTrue(done.old.isNotEmpty())
    }

    @Test
    fun emptyStorageShowsOverviewWithoutCleanupRows() {
        val empty = folder.newFolder("blank")
        launch(storage = empty)
        assertTrue(overview.isVisible)
        assertTrue(cardRows(R.id.cleanupList).isEmpty())
        assertEquals(0, (viewModel.state.value as AnalysisState.Done).result.files.size)
    }

    @Test
    fun tappingCleanupOpensMatchingList() {
        launch()
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_duplicates)).performClick()
        layOut()
        assertEquals(listOf(AnalysisPage.Cleanup("duplicates")), viewModel.pages)
        assertTrue(recycler.isVisible)
        assertFalse(overview.isVisible)
        assertEquals(activity.getString(R.string.analysis_cleanup_duplicates), toolbarTitle())
        assertTrue(recycler.adapter!!.itemCount > 1)
        assertTrue((0 until recycler.adapter!!.itemCount).any { pos ->
            val holder = recycler.findViewHolderForAdapterPosition(pos) ?: return@any false
            holder.itemView.findViewById<TextView?>(R.id.nameText)?.text?.toString() in setOf("a.bin", "b.bin")
        })

        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        layOut()
        assertTrue(viewModel.pages.isEmpty())
        assertTrue(overview.isVisible)

        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_large)).performClick()
        layOut()
        assertEquals(AnalysisPage.Cleanup("large"), viewModel.pages.single())
        assertEquals(activity.getString(R.string.analysis_cleanup_large), toolbarTitle())
        assertEquals("big.bin", rowName(0))

        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_apks)).performClick()
        layOut()
        assertEquals("app.apk", rowName(0))

        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_old)).performClick()
        layOut()
        assertEquals("stale.txt", rowName(0))
    }

    @Test
    fun tappingKindRowOpensKindPageAndFileOpensViewer() {
        launch()
        cardNamed(R.id.filesList, activity.getString(R.string.analysis_kind_image)).performClick()
        layOut()
        assertEquals(AnalysisPage.Kind("image"), viewModel.pages.single())
        assertEquals(activity.getString(R.string.analysis_kind_image), toolbarTitle())
        assertEquals("photo.jpg", rowName(0))
        recycler.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val started = shadowOf(activity).nextStartedActivity!!
        assertEquals(OpenFileActivity::class.java.name, started.component!!.className)
    }

    @Test
    fun intentPageOpensCleanupOnTopOfOverview() {
        launch(page = "large")
        assertEquals(listOf(AnalysisPage.Cleanup("large")), viewModel.pages)
        assertTrue(recycler.isVisible)
        assertFalse(overview.isVisible)
        assertEquals("big.bin", rowName(0))
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home))
        layOut()
        assertTrue(viewModel.pages.isEmpty())
        assertTrue(overview.isVisible)
    }

    @Test
    fun rescanShowsProgressThenResultsAgain() {
        launch()
        assertTrue(overview.isVisible)
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_rescan))
        idleMainUntil { viewModel.state.value is AnalysisState.Scanning || viewModel.state.value is AnalysisState.Done }
        // A fresh scan clears pages and chart picks.
        assertTrue(viewModel.pages.isEmpty())
        idleMainUntil { viewModel.state.value is AnalysisState.Done }
        shadowOf(Looper.getMainLooper()).idle()
        layOut()
        assertTrue(overview.isVisible)
        assertFalse(scanView.isVisible)
    }

    @Test
    fun chooseStorageDialogListsVolumes() {
        launch()
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_storage))
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        dialog.dismiss()
    }

    @Test
    fun rotationKeepsDoneResultsAndOpenPage() {
        launch()
        cardNamed(R.id.cleanupList, activity.getString(R.string.analysis_cleanup_apks)).performClick()
        layOut()
        val before = (viewModel.state.value as AnalysisState.Done).result.files.size
        assertEquals(AnalysisPage.Cleanup("apks"), viewModel.pages.single())
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        idleMainUntil { viewModel.state.value is AnalysisState.Done }
        layOut()
        assertEquals(before, (viewModel.state.value as AnalysisState.Done).result.files.size)
        assertEquals(listOf(AnalysisPage.Cleanup("apks")), viewModel.pages)
        assertTrue(recycler.isVisible)
        assertEquals("app.apk", rowName(0))
    }

    @Test
    fun selectAllOnCleanupPageFillsSelectionBar() {
        // Only "large" and "duplicates" are start pages; the large list holds just the sparse big.bin.
        launch(page = "large")
        layOut()
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        layOut()
        assertEquals(setOf(File(root, "Download/big.bin").path), viewModel.selectedPaths)
        assertTrue(fragment.requireView().findViewById<View>(R.id.actionBar).isVisible)
    }

    @Test
    fun selectExtrasOnDuplicates() {
        launch(page = "duplicates")
        layOut()
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all_but_newest))
        assertEquals(1, viewModel.selectedPaths.size)
        val selectedName = File(viewModel.selectedPaths.single()).name
        assertTrue(selectedName == "a.bin" || selectedName == "b.bin")
    }

    @Test
    fun missingRootShowsFailedState() {
        val missing = File(folder.root, "not-mounted")
        launch(storage = missing)
        assertTrue(viewModel.state.value is AnalysisState.Failed)
        assertFalse(scanView.isVisible)
        assertFalse(overview.isVisible)
    }
}
