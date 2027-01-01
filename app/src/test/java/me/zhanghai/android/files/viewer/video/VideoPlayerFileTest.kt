/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video

import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.rateHintSuccesses
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleChoice
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore
import me.zhanghai.android.files.viewer.video.subtitles.VideoSubtitles
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.ViewerDeleteResult
import me.zhanghai.android.files.viewer.ViewerDeleteViewModel
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The video player on real files ([NioTestFileSystem]; the Linux provider is native): "Continue watching" going to
 * the saved place, "Video info" with the file's size and folder, and "Delete", after which the next film plays
 * or the player closes.
 */
@RunWith(RobolectricTestRunner::class)
class VideoPlayerFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<VideoPlayerActivity>>()
    private val locale = java.util.Locale.getDefault()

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
        java.util.Locale.setDefault(locale)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.yield()
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

    private fun film(name: String): File = File(temp.root, name).apply { writeBytes(ByteArray(1_000)) }

    private fun nio(file: File): Path = Paths.get(URI.create("$SCHEME://${file.absolutePath}"))

    private fun launch(vararg films: File, resume: Boolean = false): VideoPlayerActivity {
        val intent = Intent(RuntimeEnvironment.getApplication(), VideoPlayerActivity::class.java)
        VideoPlayerActivity.putExtras(intent, films.map(::nio), 0, resume)
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the player") { activity.player() != null }
        return activity
    }

    private fun VideoPlayerActivity.player(): Player? = findViewById<PlayerView>(R.id.playerView).player

    private fun VideoPlayerActivity.moreMenu(): Menu = moreMenu

    private fun remember(file: File, positionMs: Long) {
        val key = VideoResumeStore.key(nio(file).toUri().toString(), file.length(), file.lastModified())
        VideoResumeStore(RuntimeEnvironment.getApplication()).write(key, positionMs, 120_000)
    }

    @Test
    fun continueWatchingGoesToTheSavedPlaceAtOnce() {
        val urlaub = film("Urlaub.mp4")
        remember(urlaub, 45_000)
        val activity = launch(urlaub, resume = true)
        waitFor("the saved place") { activity.player()!!.currentPosition == 45_000L }
        assertFalse(activity.findViewById<View>(R.id.resumePill).isShown)
    }

    @Test
    fun aPlayingVideoSavesUnderItsNewNameWithTheNewFileTime() {
        val original = film("old.mp4")
        val moved = File(temp.newFolder("card"), "new.mp4")
        val oldKey = VideoResumeStore.key(nio(original).toUri().toString(), original.length(), original.lastModified())
        remember(original, 45_000)
        val activity = launch(original, resume = true)
        waitFor("the saved place") { activity.player()!!.currentPosition == 45_000L }
        assertTrue(original.renameTo(moved))
        assertTrue(moved.setLastModified(1_700_000_000_000))
        TextMemory.moved(nio(original), nio(moved))
        // The dummy file has no real duration. Supply the progress normally reported by the decoder.
        val type = VideoPlayerActivity::class.java
        assertEquals(nio(moved), type.getDeclaredMethod("currentPath").apply { isAccessible = true }.invoke(activity))
        type.getDeclaredField("trackedDuration").apply { isAccessible = true }.setLong(activity, 120_000)
        type.getDeclaredField("trackedPosition").apply { isAccessible = true }.setLong(activity, 65_000)
        type.getDeclaredMethod("saveResume").apply { isAccessible = true }.invoke(activity)
        FilePlaceStore.drain()
        val store = VideoResumeStore(RuntimeEnvironment.getApplication())
        assertEquals(null, store.read(oldKey))
        assertEquals(65_000L, store.read(VideoResumeStore.key(nio(moved).toUri().toString(), moved.length(), moved.lastModified())))
        // After unlink the rounded time cannot be recovered from either the decoder or the file.
        assertTrue(moved.delete())
        VideoPlayerActivity.forget(setOf(nio(moved).toUri().toString()))
        FilePlaceStore.drain()
        assertTrue(store.readAll().isEmpty())
    }

    @Test
    fun theOpenFilmCannotResaveAVaultedSubtitle() = removeOpenSubtitle(vaulted = true)

    @Test
    fun aBatchDeletionAlsoClearsTheOpenPlayersSubtitleChoice() = removeOpenSubtitle(vaulted = false)

    @Test
    fun removingTheCurrentFilmAndTheNextFilmsSubtitleTogetherDoesNotReloadTheChoice() {
        val first = film("first.mp4")
        val next = film("next.mp4")
        val sub = film("private.srt")
        val id = nio(next).toUri().toString()
        val store = runBlocking { SubtitleStore.load(RuntimeEnvironment.getApplication()) }
        store.write(id, SubtitleStore.Entry(SubtitleChoice.File(nio(sub).toUri().toString()), 100))
        val activity = launch(first, next)
        DeletedFiles().use { batch ->
            for (file in listOf(first, sub)) {
                assertTrue(file.delete())
                batch.deleted(nio(file), file == first)
            }
        }
        assertEquals(id, activity.player()?.currentMediaItem?.mediaId)
        assertEquals(SubtitleStore.Entry(null, 100), store.read(id))
        val subtitles = VideoPlayerActivity::class.java.getDeclaredField("subtitles")
            .apply { isAccessible = true }.get(activity) as VideoSubtitles
        subtitles.changeDelay(200)
        FilePlaceStore.drain()
        assertEquals(SubtitleStore.Entry(null, 300), store.read(id))
    }

    private fun removeOpenSubtitle(vaulted: Boolean) {
        val film = film("film.mp4")
        val sub = File(temp.root, "private.srt").apply { writeText("1\n00:00:00,000 --> 00:00:01,000\nHello\n") }
        val id = nio(film).toUri().toString()
        val store = runBlocking { SubtitleStore.load(RuntimeEnvironment.getApplication()) }
        val choice = SubtitleChoice.File(nio(sub).toUri().toString())
        store.write(id, SubtitleStore.Entry(choice, 100))
        val activity = launch(film)
        val subtitles = VideoPlayerActivity::class.java.getDeclaredField("subtitles")
            .apply { isAccessible = true }.get(activity) as VideoSubtitles
        // The dummy movie has no tracks, so select the remembered file explicitly.
        waitFor("the list of subtitle files") { subtitles.file(choice) != null }
        subtitles.choose(choice)
        waitFor("the external subtitle") { subtitles.activeFile?.uri == choice.uri }
        assertTrue(sub.delete())
        val batch = DeletedFiles(fromPlayer = !vaulted)
        if (vaulted) {
            batch.vaulted(nio(sub), false)
            assertTrue(batch.cleanVaultFiles())
        } else {
            batch.deleted(nio(sub), false)
            batch.close()
        }
        assertEquals(null, store.read(id)?.choice)
        subtitles.changeDelay(200)
        FilePlaceStore.drain()
        assertEquals(SubtitleStore.Entry(null, 300), store.read(id))
        assertEquals(null, subtitles.activeFile)
    }

    @Test
    fun lockingWhileResumeIsOfferedDoesNotForgetTheSavedPlace() {
        val urlaub = film("Urlaub.mp4")
        remember(urlaub, 45_000)
        val key = VideoResumeStore.key(nio(urlaub).toUri().toString(), urlaub.length(), urlaub.lastModified())
        val fs = nio(urlaub).fileSystem as NioTestFileSystem
        val release = java.util.concurrent.CountDownLatch(1)
        // The dummy bytes are not a film. Hold the loader so a decoder error cannot hide the offer
        // before the test presses Lock. Metadata (and therefore the saved place) remains readable.
        fs.beforeChannelRead = { path ->
            if (path == nio(urlaub)) check(release.await(30, java.util.concurrent.TimeUnit.SECONDS))
        }
        try {
            val activity = launch(urlaub, resume = false)
            waitFor("the resume pill") { activity.findViewById<View>(R.id.resumePill).isShown }
            activity.findViewById<View>(R.id.lock).performClick()
            idle()
            assertFalse(activity.findViewById<View>(R.id.resumePill).isShown)
            // onStop saves the place; with the pill only hidden, the undecided flag must keep 45 seconds.
            release.countDown()
            controllers.single().pause().stop()
            idle()
            assertEquals(45_000L, VideoResumeStore(RuntimeEnvironment.getApplication()).read(key))
        } finally {
            release.countDown()
            fs.beforeChannelRead = {}
        }
    }

    @Test
    fun videoInfoNamesTheFilesFolder() {
        val activity = launch(film("Urlaub.mp4"))
        activity.moreMenu().performIdentifierAction(R.id.actionFileInfo, 0)
        waitFor("the info sheet") { ShadowDialog.getLatestDialog()?.isShowing == true }
        val texts = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView && view.isShown) texts += view.text.toString()
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(ShadowDialog.getLatestDialog().window!!.decorView)
        assertTrue(texts.toString(), texts.any { it == temp.root.absolutePath })
    }

    private fun delete(activity: VideoPlayerActivity) {
        activity.moreMenu().performIdentifierAction(R.id.actionDelete, 0)
        idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        // Deliver AlertDialog's posted listener before callers wait for a background delete.
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun deletingAFilmPlaysTheNextOneAndTheLastClosesThePlayer() {
        val first = film("a.mp4")
        val second = film("b.mp4")
        val activity = launch(first, second)
        val player = activity.player()!!
        delete(activity)
        waitFor("the file gone") { !first.exists() }
        waitFor("the next film") { player.mediaItemCount == 1 }
        assertEquals(nio(second).toUri().toString(), player.currentMediaItem!!.mediaId)
        assertTrue(player.playWhenReady)

        delete(activity)
        waitFor("the last file gone") { !second.exists() }
        waitFor("the player closed") { activity.isFinishing }
    }

    @Test
    fun overlappingDeletesFollowMediaIdsAndKeepTheNewSelection() {
        val first = film("a.mp4")
        val second = film("b.mp4")
        val third = film("c.mp4")
        val activity = launch(first, second, third)
        val player = activity.player()!!
        val fs = nio(first).fileSystem as NioTestFileSystem
        val entered = List(2) { java.util.concurrent.CountDownLatch(1) }
        val release = List(2) { java.util.concurrent.CountDownLatch(1) }
        fs.beforeDelete = { path ->
            val index = listOf("a.mp4", "b.mp4").indexOf(path.fileName.toString())
            if (index >= 0) {
                entered[index].countDown()
                check(release[index].await(10, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
        try {
            delete(activity)
            assertTrue(entered[0].await(10, java.util.concurrent.TimeUnit.SECONDS))
            player.seekToNextMediaItem()
            delete(activity)
            assertTrue(entered[1].await(10, java.util.concurrent.TimeUnit.SECONDS))
            release[0].countDown()
            awaitDeleteState { player.mediaItemCount == 2 }
            assertEquals(nio(second).toUri().toString(), player.currentMediaItem!!.mediaId)
            release[1].countDown()
            awaitDeleteState { player.mediaItemCount == 1 }
            assertEquals(nio(third).toUri().toString(), player.currentMediaItem!!.mediaId)
            assertFalse(activity.isFinishing)
            assertTrue(third.exists())
            assertFalse(first.exists())
            assertFalse(second.exists())
        } finally {
            release.forEach { it.countDown() }
            fs.beforeDelete = {}
        }
    }

    private fun awaitDeleteState(condition: () -> Boolean) {
        val end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15)
        while (!condition()) {
            check(System.nanoTime() < end) { "Delete did not complete" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test
    fun queuedDeleteFailuresAreShownOnceWhenThePlayerIsCreated() {
        val first = film("a.mp4")
        val second = film("b.mp4")
        val intent = Intent(RuntimeEnvironment.getApplication(), VideoPlayerActivity::class.java)
        VideoPlayerActivity.putExtras(intent, listOf(nio(first), nio(second)), 0, false)
        // createPlayer waits for STARTED. Results retained over recreation can already be queued then.
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).create()
        controllers += controller
        val activity = controller.get()
        val model = androidx.lifecycle.ViewModelProvider(activity)[me.zhanghai.android.files.viewer.ViewerDeleteViewModel::class.java]
        val results = model.results as androidx.lifecycle.MutableLiveData<List<me.zhanghai.android.files.viewer.ViewerDeleteResult>>
        results.value = listOf(first, second).map { file ->
            me.zhanghai.android.files.viewer.ViewerDeleteResult(nio(file).toUri().toString(), nio(file), false,
                java.io.IOException("Trash unavailable"))
        }
        val before = ShadowDialog.getShownDialogs().size

        controller.start().resume().visible()
        waitFor("queued failures delivered") { activity.player() != null && model.results.value.orEmpty().isEmpty() }

        val dialogs = ShadowDialog.getShownDialogs().drop(before)
        assertEquals(2, dialogs.size)
        assertTrue(dialogs.all { it is AlertDialog })
        assertTrue(first.exists())
        assertTrue(second.exists())
        assertEquals(2, activity.player()!!.mediaItemCount)
    }

    @Test
    fun allDeleteResultsWaitingWhileStoppedAreShownExactlyOnce() {
        val first = film("a.mp4")
        val second = film("b.mp4")
        val activity = launch(first, second)
        val controller = controllers.single()
        val model = ViewModelProvider(activity)[ViewerDeleteViewModel::class.java]
        val results = model.results as MutableLiveData<List<ViewerDeleteResult>>
        controller.pause().stop()
        ShadowToast.reset()
        for (file in listOf(first, second)) {
            results.value = results.value.orEmpty() + ViewerDeleteResult(nio(file).toUri().toString(), nio(file),
                true, java.io.IOException("Cannot delete ${file.name}"))
        }
        assertEquals(0, ShadowToast.shownToastCount())

        controller.start().resume()
        idleMainUntil { results.value.orEmpty().isEmpty() }

        assertEquals(2, ShadowToast.shownToastCount())
        assertEquals(2, activity.player()!!.mediaItemCount)
        assertTrue(first.exists() && second.exists())
        controller.recreate()
        idleMainUntil { controller.get().player() != null }
        assertEquals(2, ShadowToast.shownToastCount())
    }

    @Test
    fun rotatingDuringADeleteDoesNotOpenTheFilmAndHandlesSuccessOrFailure() {
        val picture = Settings.VIDEO_PICTURE.valueCompat
        Settings.VIDEO_PICTURE.putValue("off")
        try {
            for (fail in listOf(false, true)) {
                val first = film("a-$fail.mp4")
                val second = film("b-$fail.mp4")
                val activity = launch(first, second)
                val controller = controllers.last()
                val path = nio(first)
                val fs = path.fileSystem as NioTestFileSystem
                val entered = java.util.concurrent.CountDownLatch(1)
                val release = java.util.concurrent.CountDownLatch(1)
                waitFor("the failed open") { activity.player()!!.playerError != null }
                fs.beforeDelete = {
                    if (it == path) {
                        entered.countDown()
                        check(release.await(20, java.util.concurrent.TimeUnit.SECONDS))
                        if (fail) throw java8.nio.file.AccessDeniedException(it.toString())
                    }
                }
                try {
                    delete(activity)
                    assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))

                    controller.recreate()
                    val restored = controller.get()
                    waitFor("the player after the turn") { restored.player() != null }
                    val player = restored.player()!!

                    assertEquals(path.toUri().toString(), player.currentMediaItem!!.mediaId)
                    assertEquals(Player.STATE_IDLE, player.playbackState)
                    assertTrue(first.exists())
                    restored.findViewById<View>(R.id.playPause).performClick()
                    assertEquals(Player.STATE_IDLE, player.playbackState)
                    ShadowToast.reset()
                    release.countDown()
                    val model = ViewModelProvider(restored)[ViewerDeleteViewModel::class.java]
                    waitFor("the end of the delete") { !model.isDeleting(path.toUri().toString()) }
                    if (fail) {
                        waitFor("the message") { ShadowToast.shownToastCount() == 1 }
                        assertTrue(first.exists())
                        assertEquals(2, player.mediaItemCount)
                        assertEquals(path.toUri().toString(), player.currentMediaItem!!.mediaId)
                    } else {
                        assertFalse(first.exists())
                        assertEquals(1, player.mediaItemCount)
                        assertEquals(nio(second).toUri().toString(), player.currentMediaItem!!.mediaId)
                    }
                    assertFalse(restored.isFinishing)
                } finally {
                    release.countDown()
                    fs.beforeDelete = {}
                    controller.pause().stop().destroy()
                    controllers.remove(controller)
                }
            }
        } finally {
            Settings.VIDEO_PICTURE.putValue(picture)
        }
    }

    @Test
    fun cancellingTheDeleteKeepsTheFilm() {
        val urlaub = film("Urlaub.mp4")
        val activity = launch(urlaub)
        activity.moreMenu().performIdentifierAction(R.id.actionDelete, 0)
        idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        assertTrue(urlaub.exists())
        // The question paused the film.
        assertFalse(activity.player()!!.playWhenReady)
    }

    private fun sheetView(text: String): View {
        fun find(view: View): View? = when {
            view is TextView && view.text.toString() == text -> view
            view is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        var view = find(ShadowDialog.getLatestDialog().window!!.decorView) ?: error("\"$text\" not in the sheet")
        while (!view.isClickable) view = view.parent as View
        return view
    }

    @Test
    fun theSubtitleSheetChoosesAFileStepsTheDelayAndOpensThePicker() {
        val urlaub = film("Urlaub.mp4")
        File(temp.root, "Urlaub.de.srt").writeText("1\n00:00:00,000 --> 00:00:05,000\nHallo\n")
        java.util.Locale.setDefault(java.util.Locale.US)
        val activity = launch(urlaub)
        val subtitles = VideoPlayerActivity::class.java.getDeclaredField("subtitles").apply { isAccessible = true }
            .get(activity) as me.zhanghai.android.files.viewer.video.subtitles.VideoSubtitles
        waitFor("the subtitle file found") { subtitles.choices().size == 2 }
        activity.moreMenu().performIdentifierAction(R.id.actionSubtitles, 0)
        idle()
        sheetView("German · Urlaub.de.srt").performClick()
        waitFor("the file on screen") { subtitles.activeFile != null }

        // The delay's steps, in the device's number format.
        sheetView("+1 s").performClick()
        idle()
        assertEquals(1_000L, subtitles.delayMs)
        sheetView("−0.1 s").performClick()
        idle()
        assertEquals(900L, subtitles.delayMs)

        sheetView(activity.getString(R.string.video_subtitles_load)).performClick()
        idle()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadowOf(activity).nextStartedActivityForResult.intent.action)
    }

    @Test
    fun aVideoThatPlaysCountsOnceForTheRatingHint() {
        // These files are no films and never play, so the test makes the player's report of playback itself.
        val activity = launch(film("a.mp4"), film("b.mp4"))
        val listener = VideoPlayerActivity::class.java.getDeclaredField("playerListener").apply { isAccessible = true }
            .get(activity) as Player.Listener
        waitFor("the failed open") { activity.player()!!.playerError != null }
        assertEquals(0, rateHintSuccesses())

        listener.onIsPlayingChanged(true)
        waitFor("the first film") { rateHintSuccesses() == 1 }
        // Playing again after a pause or a seek is the same film.
        listener.onIsPlayingChanged(false)
        listener.onIsPlayingChanged(true)
        activity.player()!!.seekToNextMediaItem()
        waitFor("the next film") { activity.player()!!.currentMediaItemIndex == 1 }
        assertEquals(1, rateHintSuccesses())
        listener.onIsPlayingChanged(true)
        waitFor("the second film") { rateHintSuccesses() == 2 }
    }

    companion object {
        private const val SCHEME = "nio-test"
    }
}
