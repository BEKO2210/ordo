/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.AppOpsManager
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.ChipGroup
import java.io.File
import java.text.Collator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.tapAction
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
class VideoPlaylistLibraryTest {
    private lateinit var screen: ActivityController<VideoLauncherActivity>
    private val activity get() = screen.get()
    private val store get() = PlaylistStore.video()
    private val paths = listOf("/clips/b.mp4", "/clips/a.mp4", "/clips/gone.mp4")
    private val toolbar get() = activity.findViewById<Toolbar>(R.id.toolbar)

    @Before fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        ShadowEnvironment.addExternalDir("emulated")
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage",
            context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED)
        store.dir.mkdirs()
        File(store.dir, "Mix.m3u8").writeText("#EXTM3U\n" + paths.joinToString("\n"))
        screen = Robolectric.buildActivity(VideoLauncherActivity::class.java).setup()
        await { activity.library != null }
    }

    @After fun tearDown() {
        screen.pause().stop().destroy()
        store.dir.deleteRecursively()
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Library state did not arrive" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
    }

    private fun openList() {
        val videos = paths.take(2).map { VideoItem(it, File(it).nameWithoutExtension, 120_000L, 100, 0) }
        activity.library = VideoLibrary(videos, true, Collator.getInstance())
        activity.shelves = VideoShelves(videos, Collator.getInstance())
        activity.render()
        val chips = activity.findViewById<ChipGroup>(R.id.folders)
        (0 until chips.childCount).map(chips::getChildAt).single { it.tag == "ordo:playlists" }.performClick()
        toolbar.openMore().apply {
            assertActions(R.id.actionNewPlaylist, R.id.actionSettings, R.id.actionUnwatchedOnly, R.id.action_home)
            dismiss()
        }
        row("Mix").performClick()
    }

    private fun rows(): List<View> {
        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
        @Suppress("UNCHECKED_CAST")
        val adapter = list.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
        return (0 until adapter.itemCount).map { index ->
            adapter.createViewHolder(list, adapter.getItemViewType(index)).also { adapter.bindViewHolder(it, index) }.itemView
        }
    }

    private fun row(title: String) = rows().single {
        it.findViewById<TextView>(R.id.title)?.text?.toString() == title
    }

    private fun request(intent: Intent) = intent.extras!!.keySet().mapNotNull { key ->
        (intent.extras!!.get(key) as? String)?.let(AudioQueueRequests::from)
    }.single()

    @Test fun playlistsKeepSavedOrderSkipMissingFilesAndCanPlayAsMusic() {
        openList()
        row("a").performClick()
        val videoIntent = shadowOf(activity).nextStartedActivity
        assertEquals(VideoPlayerActivity::class.java.name, videoIntent.component!!.className)
        val queue = request(videoIntent)
        assertTrue(queue.playlist)
        assertEquals(paths.take(2), queue.paths.map { it.toString() })
        assertEquals(1, queue.startIndex)
        toolbar.openMore().apply {
            assertActions(R.id.actionPlayAsMusic, R.id.actionAddToMusicPlaylist, R.id.actionRenamePlaylist,
                R.id.actionDeletePlaylist, R.id.actionReorderPlaylist, R.id.actionSettings, R.id.actionUnwatchedOnly, R.id.action_home)
            tapAction(R.id.actionPlayAsMusic)
        }
        val musicIntent = shadowOf(activity).nextStartedActivity
        assertEquals(AudioPlayerActivity::class.java.name, musicIntent.component!!.className)
        assertEquals(paths.take(2), request(musicIntent).paths.map { it.toString() })
    }

    @Test fun renameAndDeleteWithUndoUseTheSharedDialogsAndKeepTheFiles() {
        openList()
        toolbar.openMore().tapAction(R.id.actionRenamePlaylist)
        val naming = ShadowDialog.getLatestDialog() as AlertDialog
        fun input(view: View): EditText? = when (view) {
            is EditText -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { input(view.getChildAt(it)) }
            else -> null
        }
        input(naming.window!!.decorView)!!.setText("Evening")
        screen.recreate()
        await { activity.library != null }
        val restored = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals("Evening", input(restored.window!!.decorView)!!.text.toString())
        restored.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        await { File(store.dir, "Evening.m3u8").isFile && toolbar.title.toString() == "Evening" }
        assertFalse(File(store.dir, "Mix.m3u8").exists())
        toolbar.openMore().tapAction(R.id.actionDeletePlaylist)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        await { !File(store.dir, "Evening.m3u8").exists() }
        await {
            activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true
        }
        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        await { File(store.dir, "Evening.m3u8").isFile }
        assertEquals(paths, store.read("Evening.m3u8"))
    }

    @Test fun reorderingSurvivesRotationAndChangesTheSavedListOnlyOnSave() {
        openList()
        toolbar.openMore().tapAction(R.id.actionReorderPlaylist)
        fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog
        await {
            (ShadowDialog.getLatestDialog() as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled == true
        }
        fun list(view: View): RecyclerView? = when (view) {
            is RecyclerView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { list(view.getChildAt(it)) }
            else -> null
        }
        val rows = list(dialog().window!!.decorView)!!
        rows.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
        rows.layout(0, 0, 800, 1200)
        assertTrue(ViewCompat.performAccessibilityAction(rows.findViewHolderForAdapterPosition(0)!!.itemView,
            R.id.queue_move_down, null))
        assertEquals(paths, store.read("Mix.m3u8"))
        val before = dialog()
        screen.recreate()
        await { dialog() !== before && dialog().getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled == true }
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        await { store.read("Mix.m3u8") == listOf(paths[1], paths[0], paths[2]) }
    }

    @Test fun removingASelectionCanBeUndoneAfterRotation() {
        openList()
        row("a").performLongClick()
        toolbar.menu.performIdentifierAction(R.id.actionRemoveFromPlaylist, 0)
        await { store.read("Mix.m3u8") == listOf(paths[0], paths[2]) }
        await { activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true }
        screen.recreate()
        await { activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true }
        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        await { store.read("Mix.m3u8") == paths }
    }
}
