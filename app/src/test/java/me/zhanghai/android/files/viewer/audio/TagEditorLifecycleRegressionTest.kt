/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.textfield.TextInputLayout
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.json.JSONObject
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class TagEditorLifecycleRegressionTest {
    @get:Rule val folder = TemporaryFolder()
    private val controllers = mutableListOf<ActivityController<MusicTagEditorActivity>>()
    private lateinit var file: File
    private val tags = SongTags(TagField.entries.associateWith { if (it == TagField.TITLE) "Original" else "" },
        Cover(byteArrayOf(1, 2, 3), "image/png"))

    @Before fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        file = folder.newFile("song.mp3")
        mockkObject(SongTagIo)
        every { SongTagIo.read(any()) } returns tags
    }

    @After fun tearDown() {
        controllers.forEach { it.pause().stop().destroy() }
        unmockkObject(SongTagIo)
    }

    @Test fun fieldsAreEditableWhileHashingAndSaveWaitsForTheOriginal() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val original = SongFileStamp.capture(file)
        mockkObject(SongFileStamp.Companion)
        try {
            every { SongFileStamp.capture(file) } answers {
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
                original
            }
            val controller = launch()
            await { entered.count == 0L }
            val activity = controller.get()
            assertTrue(activity.field(TagField.TITLE).isEnabled)
            activity.field(TagField.TITLE).editText!!.setText("Draft")
            activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionSave, 0)
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertLocked(activity)
            io.mockk.verify(exactly = 0) { SongTagIo.write(any(), any(), any(), any(), any()) }
            every { SongTagIo.read(file) } returns SongTags(tags.fields + (TagField.TITLE to "Outside"), tags.cover)
            release.countDown()
            await { activity.findViewById<View>(R.id.notice).isShown }
            assertEquals("Draft", activity.field(TagField.TITLE).editText!!.text.toString())
            io.mockk.verify(exactly = 0) { SongTagIo.write(any(), any(), any(), any(), any()) }
        } finally {
            release.countDown()
            unmockkObject(SongFileStamp.Companion)
        }
    }

    @Test fun closingTheEditorInterruptsTheBackgroundRead() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        mockkObject(SongFileStamp.Companion)
        try {
            every { SongFileStamp.capture(file) } answers {
                entered.countDown()
                try {
                    check(release.await(15, TimeUnit.SECONDS))
                    callOriginal()
                } finally {
                    stopped.countDown()
                }
            }
            val controller = launch()
            await { entered.count == 0L }
            controller.get().finish()
            destroy(controller)
            assertTrue(stopped.await(5, TimeUnit.SECONDS))
        } finally {
            release.countDown()
            unmockkObject(SongFileStamp.Companion)
        }
    }

    @Test fun rotationWhileHashingKeepsTheDraftAndTheSameRead() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val original = SongFileStamp.capture(file)
        mockkObject(SongFileStamp.Companion)
        try {
            every { SongFileStamp.capture(file) } answers {
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
                original
            }
            val controller = launch()
            await { entered.count == 0L }
            controller.get().field(TagField.TITLE).editText!!.setText("Draft")
            controller.recreate()
            val restored = controller.get()
            await { restored.field(TagField.TITLE).isEnabled }
            assertEquals("Draft", restored.field(TagField.TITLE).editText!!.text.toString())
            release.countDown()
            val model = ViewModelProvider(restored)[TagEditorWriteViewModel::class.java]
            await { model.revision != null }
            io.mockk.verify(exactly = 1) { SongFileStamp.capture(file) }
        } finally {
            release.countDown()
            unmockkObject(SongFileStamp.Companion)
        }
    }

    @Test fun savingLocksEveryEditorAcrossRotationAndFailureUnlocksIt() {
        val controller = launch()
        val activity = controller.get()
        await { activity.field(TagField.TITLE).isEnabled }
        activity.field(TagField.TITLE).editText!!.setText("Draft")
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { SongTagIo.write(any(), any(), any(), any(), any()) } answers {
            entered.countDown()
            check(release.await(15, TimeUnit.SECONDS))
            throw IOException("Full volume")
        }
        try {
            activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionSave, 0)
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            // AlertDialog posts its listener to the main looper; deliver it before waiting on the worker.
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            assertLocked(activity)
            val preview = ShadowDialog.getLatestDialog()
            activity.onBackPressedDispatcher.onBackPressed()
            assertSame("Back must not offer to discard a confirmed save", preview, ShadowDialog.getLatestDialog())
            val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
            (0 until toolbar.childCount).map(toolbar::getChildAt)
                .single { it.contentDescription == activity.getString(R.string.close) }.performClick()
            assertSame("The toolbar must also wait for the save", preview, ShadowDialog.getLatestDialog())
            assertFalse(activity.isFinishing)
            controller.recreate()
            val restored = controller.get()
            await { restored.field(TagField.TITLE).editText!!.text.toString() == "Draft" }
            assertLocked(restored)
            release.countDown()
            await { restored.field(TagField.TITLE).isEnabled }
            assertTrue(restored.findViewById<View>(R.id.changeCover).isEnabled)
            assertTrue(restored.findViewById<View>(R.id.removeCover).isEnabled)
            assertEquals("Draft", restored.field(TagField.TITLE).editText!!.text.toString())
            assertFalse(restored.isFinishing)
        } finally { release.countDown() }
    }

    @Test fun anotherRecreationBeforeLoadingFinishesKeepsTextAndCoverRemoval() {
        val first = launch()
        await { first.get().field(TagField.TITLE).isEnabled }
        first.get().field(TagField.TITLE).editText!!.setText("Unwritten title")
        first.get().findViewById<View>(R.id.removeCover).performClick()
        val saved = Bundle()
        first.saveInstanceState(saved)
        destroy(first)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { SongTagIo.read(any()) } answers {
            entered.countDown()
            check(release.await(15, TimeUnit.SECONDS))
            tags
        }
        val savedAgain = Bundle()
        try {
            val early = launch(saved)
            await { entered.count == 0L }
            early.saveInstanceState(savedAgain)
            destroy(early)
        } finally { release.countDown() }
        val restored = launch(savedAgain).get()
        await { restored.field(TagField.TITLE).isEnabled }
        assertEquals("Unwritten title", restored.field(TagField.TITLE).editText!!.text.toString())
        assertFalse(restored.findViewById<View>(R.id.removeCover).isEnabled)
        restored.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionSave, 0)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString()
            .contains(restored.getString(R.string.music_tag_preview_cover_removed)))
        dialog.dismiss()
    }

    @Test fun aCoverReadInProgressSurvivesRotationAndKeepsSavingDisabled() {
        coverFile = folder.newFile("picked.png").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        coverEntered = CountDownLatch(1)
        coverRelease = CountDownLatch(1)
        Robolectric.setupContentProvider(CoverProvider::class.java, "test.tag.cover")
        val controller = launch()
        await { controller.get().field(TagField.TITLE).isEnabled }
        val model = ViewModelProvider(controller.get())[TagEditorWriteViewModel::class.java]
        try {
            model.loadCover(android.net.Uri.parse("content://test.tag.cover/image"))
            await { coverEntered.count == 0L }
            assertLocked(controller.get())
            controller.recreate()
            assertLocked(controller.get())
            coverRelease.countDown()
            await { controller.get().field(TagField.TITLE).isEnabled && model.coverResult.value?.isSuccess == true }
            val saved = Bundle()
            controller.saveInstanceState(saved)
            assertEquals(2, saved.getInt("coverKind"))
            assertArrayEquals(coverFile.readBytes(), File(saved.getString("coverFile")!!).readBytes())
        } finally { coverRelease.countDown() }
    }

    @Test fun aReplacementCoverReferenceSurvivesAnEarlySecondRecreation() {
        val cover = folder.newFile("cover.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val saved = Bundle().apply {
            putInt("coverKind", 2)
            putString("coverFile", cover.path)
            putString("coverType", "image/png")
        }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        every { SongTagIo.read(any()) } answers {
            entered.countDown()
            check(release.await(15, TimeUnit.SECONDS))
            tags
        }
        val savedAgain = Bundle()
        try {
            val early = launch(saved)
            await { entered.count == 0L }
            early.saveInstanceState(savedAgain)
            destroy(early)
        } finally { release.countDown() }
        val restored = launch(savedAgain)
        await { restored.get().field(TagField.TITLE).isEnabled }
        val finalState = Bundle()
        restored.saveInstanceState(finalState)
        assertEquals(2, finalState.getInt("coverKind"))
        assertEquals(cover.path, finalState.getString("coverFile"))
        assertArrayEquals(byteArrayOf(4, 5, 6), cover.readBytes())
    }

    @Test fun largeEditedLyricsStayOutsideTheParcelAndReturnAfterProcessRecreation() {
        val first = launch()
        await { first.get().field(TagField.TITLE).isEnabled }
        val lyrics = "Eine lange Zeile\n".repeat(40_000)
        first.get().field(TagField.LYRICS).editText!!.setText(lyrics)
        first.get().field(TagField.TITLE).editText!!.setText("Changed")
        val saved = Bundle()
        val savingThread = Thread.currentThread()
        mockkObject(TagEditorDrafts)
        try {
            every { TagEditorDrafts.replace(any(), any()) } answers {
                assertSame("Saved state must wait for its draft", savingThread, Thread.currentThread())
                callOriginal()
            }
            first.saveInstanceState(saved)
            io.mockk.verify(exactly = 1) { TagEditorDrafts.replace(any(), any()) }
        } finally { unmockkObject(TagEditorDrafts) }
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(saved)
            assertTrue("${parcel.dataSize()} bytes", parcel.dataSize() < 128 * 1024)
        } finally { parcel.recycle() }
        val name = requireNotNull(saved.getString("draft"))
        val draft = JSONObject(File(RuntimeEnvironment.getApplication().cacheDir, "music-tag-drafts/$name").readText())
        assertEquals(lyrics, draft.getString(TagField.LYRICS.name))
        assertEquals("Changed", draft.getString(TagField.TITLE.name))
        destroy(first)
        val restored = launch(saved).get()
        await { restored.field(TagField.TITLE).isEnabled }
        assertEquals(lyrics, restored.field(TagField.LYRICS).editText!!.text.toString())
        assertEquals("Changed", restored.field(TagField.TITLE).editText!!.text.toString())
    }

    @Test fun anEvictedCoverKeepsRestoredTextEditableAndTheOriginalCover() {
        val cover = File(RuntimeEnvironment.getApplication().cacheDir, "tag-cover-state-gone")
        cover.writeBytes(byteArrayOf(4, 5, 6))
        val saved = Bundle().apply {
            putBundle("inputs", Bundle().apply {
                TagField.entries.forEach { putString(it.name, if (it == TagField.TITLE) "Draft" else "") }
            })
            putInt("coverKind", 2)
            putString("coverFile", cover.path)
            putString("coverType", "image/png")
        }
        assertTrue(cover.delete())

        val restored = launch(saved)
        await { restored.get().field(TagField.TITLE).isEnabled }

        assertRecoveredEditor(restored.get(), "Draft")
        val next = Bundle()
        restored.saveInstanceState(next)
        assertEquals(0, next.getInt("coverKind"))
        assertNull(next.getString("coverFile"))
        destroy(restored)
        val again = launch(next).get()
        await { again.field(TagField.TITLE).isEnabled }
        assertEquals("Draft", again.field(TagField.TITLE).editText!!.text.toString())
        assertFalse(again.findViewById<View>(R.id.notice).isShown)
    }

    @Test fun anEvictedOrBrokenLargeDraftFallsBackToEditableOriginalValues() {
        for (broken in listOf(false, true)) {
            val first = launch()
            await { first.get().field(TagField.TITLE).isEnabled }
            first.get().field(TagField.TITLE).editText!!.setText("Draft")
            first.get().field(TagField.LYRICS).editText!!.setText("x".repeat(50_001))
            val saved = Bundle()
            first.saveInstanceState(saved)
            val name = requireNotNull(saved.getString("draft"))
            assertNull(saved.getBundle("inputs"))
            destroy(first)
            if (broken) TagEditorDrafts.replace(name, "broken") else TagEditorDrafts.delete(name)
            saved.putInt("coverKind", 2)
            saved.putString("coverFile", File(RuntimeEnvironment.getApplication().cacheDir, "missing-cover").path)
            saved.putString("coverType", "image/png")

            val restored = launch(saved)
            await { restored.get().field(TagField.TITLE).isEnabled }

            assertRecoveredEditor(restored.get(), "Original")
            assertEquals("", restored.get().field(TagField.LYRICS).editText!!.text.toString())
            val next = Bundle()
            restored.saveInstanceState(next)
            assertEquals(0, next.getInt("coverKind"))
            destroy(restored)
            val again = launch(next)
            await { again.get().field(TagField.TITLE).isEnabled }
            assertFalse(again.get().findViewById<View>(R.id.notice).isShown)
            destroy(again)
            TagEditorDrafts.delete(name)
        }
    }

    private fun assertRecoveredEditor(activity: MusicTagEditorActivity, title: String) {
        assertEquals(title, activity.field(TagField.TITLE).editText!!.text.toString())
        assertTrue(activity.findViewById<View>(R.id.removeCover).isEnabled)
        assertTrue(activity.findViewById<View>(R.id.changeCover).isEnabled)
        val menu = activity.findViewById<Toolbar>(R.id.toolbar).menu
        assertTrue(menu.findItem(R.id.actionSave).isVisible)
        assertTrue(menu.findItem(R.id.actionSave).isEnabled)
        val notices = arrayListOf<View>()
        activity.window.decorView.findViewsWithText(notices, activity.getString(R.string.music_tag_read_failed),
            View.FIND_VIEWS_WITH_TEXT)
        assertEquals(1, notices.count { it.isShown })
        activity.field(TagField.TITLE).editText!!.setText("Ready to save")
        menu.performIdentifierAction(R.id.actionSave, 0)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals("Title: Original → Ready to save",
            dialog.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString())
        dialog.dismiss()
        activity.field(TagField.TITLE).editText!!.setText(title)
    }

    class CoverProvider : android.content.ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor {
            coverEntered.countDown()
            check(coverRelease.await(15, TimeUnit.SECONDS))
            return android.os.ParcelFileDescriptor.open(coverFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        }
        override fun getType(uri: android.net.Uri) = "image/png"
        override fun query(uri: android.net.Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun insert(uri: android.net.Uri, values: android.content.ContentValues?) = null
        override fun delete(uri: android.net.Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: android.net.Uri, values: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
    }

    companion object {
        private lateinit var coverFile: File
        private lateinit var coverEntered: CountDownLatch
        private lateinit var coverRelease: CountDownLatch
    }

    private fun assertLocked(activity: MusicTagEditorActivity) {
        TagField.entries.forEach { assertFalse(it.name, activity.field(it).editText!!.isEnabled) }
        for (id in listOf(R.id.changeCover, R.id.removeCover, R.id.editCopy)) assertFalse(activity.findViewById<View>(id).isEnabled)
        assertFalse(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSave).isEnabled)
    }

    private fun MusicTagEditorActivity.field(field: TagField): TextInputLayout = window.decorView.findViewWithTag(field.name)

    private fun launch(saved: Bundle? = null): ActivityController<MusicTagEditorActivity> =
        Robolectric.buildActivity(MusicTagEditorActivity::class.java,
            MusicTagEditorActivity.createIntent(RuntimeEnvironment.getApplication(), listOf(file.path)))
            .create(saved).start().resume().visible().also { controllers += it }

    private fun destroy(controller: ActivityController<MusicTagEditorActivity>) {
        controller.pause().stop().destroy()
        controllers.remove(controller)
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "Editor state did not arrive" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
}
