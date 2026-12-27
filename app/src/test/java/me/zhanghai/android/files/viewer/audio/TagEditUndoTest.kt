/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import java.io.File
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.busyWorkers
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * "Info saved · Undo" after the tag editor: Undo puts the original file back from its backup, letting the bar go
 * deletes the backup, and backups older than a day are cleaned up.
 */
@RunWith(RobolectricTestRunner::class)
class TagEditUndoTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity: AppCompatActivity get() = controller.get()
    private lateinit var anchor: FrameLayout
    private var changes = 0

    @Before
    fun setUp() {
        useRobolectricApplication()
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        controller.setup()
        anchor = FrameLayout(activity)
        activity.setContentView(anchor)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    private fun idleFor(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            idleFor(50)
            Thread.sleep(5)
        }
    }

    /** An edited song and the backup of how it was. */
    private fun edited(): Pair<File, File> {
        val song = File(temp.root, "Lied.mp3").apply { writeText("edited") }
        val backup = File(temp.newFolder(), "Lied.mp3").apply { writeText("original") }
        return song to backup
    }

    private fun shownTexts(): List<String> {
        val texts = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView && view.isShown) texts += view.text.toString()
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(activity.window.decorView)
        return texts
    }

    private fun button(text: String): View {
        fun find(view: View): View? = when {
            view is TextView && view.text.toString() == text && view.isShown -> view
            view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        return find(activity.window.decorView)!!
    }

    @Test
    fun undoPutsTheOriginalBack() {
        val (song, backup) = edited()
        TagEditUndo.offer(activity, anchor, activity.lifecycleScope, TagEditUndo.resultIntent(listOf(SongEdit(song, backup)))) {
            changes++
        }
        idleFor(100)
        assertEquals(1, changes)
        assertTrue(activity.getString(R.string.music_tag_saved) in shownTexts())
        button(activity.getString(R.string.music_tag_undo)).performClick()
        waitFor("the original back") { changes == 2 }
        assertEquals("original", song.readText())
        assertFalse(backup.exists())
        waitFor("the message") { activity.getString(R.string.music_tag_undone) in shownTexts() }
    }

    /** Another app (or a sync) wrote the song after Ordo: that newer file must not make way for the old backup. */
    @Test
    fun undoLeavesASongChangedSinceAlone() {
        val (song, backup) = edited()
        TagEditUndo.offer(activity, anchor, activity.lifecycleScope, TagEditUndo.resultIntent(listOf(SongEdit(song, backup)))) {
            changes++
        }
        idleFor(100)
        song.writeText("newer, by another app")
        button(activity.getString(R.string.music_tag_undo)).performClick()
        waitFor("the message") { failure() in shownTexts() || activity.getString(R.string.music_tag_undone) in shownTexts() }
        assertEquals("newer, by another app", song.readText())
        assertTrue(failure() in shownTexts())
    }

    /** Android may clear the cache at any time: then nothing was undone, and the message must say so. */
    @Test
    fun undoWithoutTheBackupSaysItFailed() {
        val (song, backup) = edited()
        val other = File(temp.root, "Anderes.mp3").apply { writeText("edited") }
        val otherBackup = File(backup.parentFile, "Anderes.mp3").apply { writeText("original") }
        TagEditUndo.offer(activity, anchor, activity.lifecycleScope,
            TagEditUndo.resultIntent(listOf(SongEdit(song, backup), SongEdit(other, otherBackup)))) { changes++ }
        idleFor(100)
        assertTrue(backup.delete())
        button(activity.getString(R.string.music_tag_undo)).performClick()
        waitFor("the message") { failure() in shownTexts() || activity.getString(R.string.music_tag_undone) in shownTexts() }
        assertTrue(failure() in shownTexts())
        assertEquals("edited", song.readText())
        // The other song is back, so the library reads it again.
        assertEquals("original", other.readText())
        waitFor("the library reloads") { changes == 2 }
    }

    /** Android passes about 1 MB between activities; thousands of paths are more and ended the app. */
    @Test
    fun thousandsOfSongsFitIntoTheIntents() {
        val paths = List(5_000) { "/storage/emulated/0/Music/An Artist With A Name/An Album With A Name/Song $it.mp3" }
        val request = MusicTagEditorActivity.createIntent(activity, paths)
        val result = TagEditUndo.resultIntent(paths.map { SongEdit(File(it), File("/cache/tag-backups", it)) })
        for (intent in listOf(request, result)) {
            val parcel = android.os.Parcel.obtain()
            intent.writeToParcel(parcel, 0)
            assertTrue("${parcel.dataSize()}", parcel.dataSize() < 100_000)
            parcel.recycle()
        }
        val editor = Robolectric.buildActivity(MusicTagEditorActivity::class.java, request).setup()
        assertEquals(activity.resources.getQuantityString(R.plurals.music_song_count, 5_000, 5_000),
            editor.get().findViewById<TextView>(R.id.fileInfo).text.toString())
        editor.pause().stop().destroy()
    }

    private fun failure() =
        activity.getString(R.string.music_tag_failed, activity.getString(R.string.music_tag_restore_error))

    @Test
    fun withoutUndoTheBackupGoesWithTheBar() {
        val (song, backup) = edited()
        TagEditUndo.offer(activity, anchor, activity.lifecycleScope, TagEditUndo.resultIntent(listOf(SongEdit(song, backup)))) {
            changes++
        }
        idleFor(11_000)
        waitFor("the backup deleted") { !backup.exists() }
        assertEquals("edited", song.readText())
        assertEquals(1, changes)
    }

    @Test
    fun noResultOffersNothing() {
        TagEditUndo.offer(activity, anchor, activity.lifecycleScope, null) { changes++ }
        idleFor(100)
        assertEquals(0, changes)
        assertFalse(activity.getString(R.string.music_tag_saved) in shownTexts())
    }

    @Test
    fun backupsOlderThanADayAreCleanedUp() {
        val dir = TagEditUndo.backupDir(activity).apply { mkdirs() }
        val old = File(dir, "alt.mp3").apply { writeText("x"); setLastModified(System.currentTimeMillis() - 25 * 3_600_000L) }
        val fresh = File(dir, "neu.mp3").apply { writeText("x") }
        TagEditUndo.cleanUp(activity)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }
}
