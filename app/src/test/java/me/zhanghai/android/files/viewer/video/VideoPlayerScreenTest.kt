/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video

import android.content.Context
import android.content.Intent
import me.zhanghai.android.files.file.loadFileItem
import android.os.Looper
import android.view.KeyEvent
import android.view.Menu
import android.view.View
import android.view.WindowManager
import androidx.appcompat.widget.Toolbar
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.Player
import androidx.media3.common.MediaMetadata
import me.zhanghai.android.files.vault.VaultSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.player.cast.CastManager
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.video.library.VideoWatchedStore
import me.zhanghai.android.files.viewer.video.background.VideoBackgroundPrefs
import me.zhanghai.android.files.viewer.video.background.VideoBackground
import me.zhanghai.android.files.viewer.video.background.VideoPlaybackService
import me.zhanghai.android.files.viewer.video.vault.VaultVideos
import me.zhanghai.android.files.viewer.text.TextMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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

/** The video player screen on its real ExoPlayer: the start, its controls, the More entries, keys and a recreate. */
@RunWith(RobolectricTestRunner::class)
class VideoPlayerScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<VideoPlayerActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
    }

    @org.junit.After
    fun tearDown() {
        VaultSession.lock()
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Idles the main thread until [condition] holds: the stores load and the player works on threads of their own. */
    private fun waitFor(what: String, condition: () -> Boolean) =
        check(eventually(condition)) { "timed out waiting for $what\n${busyWorkers()}" }

    // The clock moves with the main looper: the player's thread waits on it.
    private fun eventually(condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + 20_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            if (condition()) return true
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(5)
        }
    }

    private fun intent() = Intent(RuntimeEnvironment.getApplication(), VideoPlayerActivity::class.java)

    private fun launch(intent: Intent): VideoPlayerActivity {
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the player") { activity.player() != null }
        return activity
    }

    private fun launchFilms(vararg names: String, start: Int = 0): VideoPlayerActivity {
        val paths = names.map { Paths.get(temp.newFile(it).path) }
        return launch(intent().also { VideoPlayerActivity.putExtras(it, paths, start) })
    }

    private fun VideoPlayerActivity.player(): Player? = findViewById<PlayerView>(R.id.playerView).player

    private fun VideoPlayerActivity.moreMenu(): Menu = moreMenu

    private fun VideoPlayerActivity.click(id: Int) {
        findViewById<View>(id).performClick()
        idle()
    }

    private fun VideoPlayerActivity.key(code: Int) {
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        idle()
    }

    @Test
    fun vaultSessionFiltersMetadataChangesAndArtwork() {
        VaultSession.unlock {}
        val activity = launch(intent().also { VideoPlayerActivity.putVaultExtras(it, listOf(VaultVideos.uri("v1")), 0) })
        val player = activity.player()!!
        val exposed = activity.background!!.session.player
        val privateTags = MediaMetadata.Builder().setArtist("private").setAlbumTitle("album")
            .setArtworkData(byteArrayOf(1, 2, 3), MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
        player.playlistMetadata = privateTags
        player.replaceMediaItem(0, player.currentMediaItem!!.buildUpon().setMediaMetadata(privateTags).build())
        idle()
        assertEquals("private", player.playlistMetadata.artist)
        for (tags in listOf(exposed.mediaMetadata, exposed.playlistMetadata, exposed.currentMediaItem!!.mediaMetadata)) {
            assertEquals(activity.getString(R.string.video_library_vault_title), tags.title)
            assertEquals(null, tags.artist)
            assertEquals(null, tags.albumTitle)
            assertEquals(null, tags.artworkData)
        }
    }

    @Test
    fun openingTheCurrentFilmInAnotherAppAllowsSavingTheOriginal() {
        val activity = launchFilms("a.mp4")
        val film = io.mockk.mockk<me.zhanghai.android.files.file.FileItem>()
        io.mockk.every { film.mimeType } returns me.zhanghai.android.files.file.MimeType("video/mp4")
        val fileItem = "me.zhanghai.android.files.file.FileItemKt"
        io.mockk.mockkStatic(fileItem)
        try {
            io.mockk.every { any<java8.nio.file.Path>().loadFileItem(any()) } returns film
            VideoPlayerActivity::class.java.getDeclaredMethod("openWithOtherApp")
                .apply { isAccessible = true }.invoke(activity)
            var chooser: Intent? = null
            waitFor("the chooser") {
                chooser = shadowOf(activity).nextStartedActivity
                chooser?.action == Intent.ACTION_CHOOSER
            }
            val view = chooser!!.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
            assertTrue(view.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        } finally {
            io.mockk.unmockkStatic(fileItem)
        }
    }

    @Test
    fun theTokenHandsOverTheWholeFolderFromTheChosenFilm() {
        val activity = launchFilms("a.mp4", "b.mp4", "c.mp4", start = 1)
        val player = activity.player()!!
        assertEquals(3, player.mediaItemCount)
        assertEquals(1, player.currentMediaItemIndex)
        activity.click(R.id.next)
        assertEquals(2, player.currentMediaItemIndex)
        activity.click(R.id.previous)
        activity.click(R.id.previous)
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test
    fun aQueuedSaveCannotBringBackTheRenamedFilmAfterLetGo() = delayedProgress(removedByPlayer = true)

    @Test
    fun savingProgressForAFileThatDisappearedLeavesNeitherMark() = delayedProgress(removedByPlayer = false)

    private fun delayedProgress(removedByPlayer: Boolean) {
        val activity = launchFilms("before.mp4")
        val original = java.io.File(temp.root, "before.mp4")
        val renamed = java.io.File(temp.root, "after.mp4")
        val id = Paths.get(original.path).toUri().toString()
        val type = VideoPlayerActivity::class.java
        @Suppress("UNCHECKED_CAST")
        val keys = type.getDeclaredField("resumeKeys").apply { isAccessible = true }
            .get(activity) as MutableMap<String, String>
        keys[id] = VideoResumeStore.key(id, original.length(), original.lastModified())
        assertTrue(original.renameTo(renamed))
        TextMemory.moved(Paths.get(original.path), Paths.get(renamed.path))
        FilePlaceStore.drain()
        val release = CountDownLatch(1)
        FilePlaceStore.enqueue { check(release.await(10, TimeUnit.SECONDS)) }
        try {
            type.getDeclaredField("trackedMediaId").apply { isAccessible = true }.set(activity, id)
            type.getDeclaredField("trackedDuration").apply { isAccessible = true }.setLong(activity, 120_000L)
            for (position in listOf(119_000L, 65_000L)) {
                type.getDeclaredField("trackedPosition").apply { isAccessible = true }.setLong(activity, position)
                type.getDeclaredMethod("saveResume").apply { isAccessible = true }.invoke(activity)
            }
            // Either the player is told first (the path may already exist again), or the file goes first.
            if (removedByPlayer) VideoPlayerActivity.forget(setOf(Paths.get(renamed.path).toUri().toString()))
            else assertTrue(renamed.delete())
        } finally {
            release.countDown()
        }
        FilePlaceStore.drain()
        assertEquals(emptyList<VideoResumeStore.Entry>(), VideoResumeStore(activity).readAll())
        assertTrue(VideoWatchedStore(activity).all().isEmpty())
    }

    /** Behind the file list the film plays on: in the vault it must neither show its name nor save its place again. */
    @Test
    fun aFilmThatWentIntoTheVaultLeavesTheRunningPlayer() {
        val activity = launchFilms("a.mp4", "b.mp4", "c.mp4", start = 1)
        val player = activity.player()!!
        val places = RuntimeEnvironment.getApplication().getSharedPreferences("video_resume", Context.MODE_PRIVATE)
        @Suppress("UNCHECKED_CAST")
        val keys = VideoPlayerActivity::class.java.getDeclaredField("resumeKeys").apply { isAccessible = true }
            .get(activity) as MutableMap<String, String>
        fun goIntoTheVault(name: String) {
            val path = Paths.get(java.io.File(temp.root, name).path)
            val traces = VaultTraces(path)
            // The player saves every few seconds, so also in the moment of the move. It reads size and time for the key
            // through the native Linux calls, which a test does not have.
            keys[path.toUri().toString()] = VideoResumeStore.key(path.toUri().toString(), 0, 1)
            places.edit().putString(keys[path.toUri().toString()], "60000:1").commit()
            traces.remove()
            idle()
            assertEquals(emptySet<String>(), places.all.keys.filter { name in it }.toSet())
            assertFalse(path.toUri().toString() in keys)
        }

        goIntoTheVault("b.mp4")

        assertEquals(2, player.mediaItemCount)
        assertTrue(player.currentMediaItem!!.mediaId.endsWith("c.mp4"))
        assertFalse(activity.isFinishing)

        // Nothing comes after it: the player closes, as after deleting the last film.
        goIntoTheVault("c.mp4")

        assertTrue(activity.isFinishing)
    }

    @Test
    fun vaultMoveAlsoShortensAStoppedPlayersPendingQueue() {
        val first = Paths.get(temp.newFile("first.mp4").path)
        val next = Paths.get(temp.newFile("next.mp4").path)
        val request = intent().also { VideoPlayerActivity.putExtras(it, listOf(first, next), 0) }
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, request).create()
        controllers += controller
        VaultTraces(first).remove()
        idle()
        val screen = controller.start().resume().visible().get()
        waitFor("the pending player") { screen.player() != null }
        assertEquals(1, screen.player()!!.mediaItemCount)
        assertEquals(next.toUri().toString(), screen.player()!!.currentMediaItem!!.mediaId)
    }

    @Test
    fun vaultMoveRemovesTheOldMediaIdAfterTwoRenames() {
        val activity = launchFilms("private.mp4", "next.mp4")
        val player = activity.player()!!
        activity.onPictureInPictureModeChanged(true, activity.resources.configuration)
        val original = Paths.get(temp.root.path, "private.mp4")
        val renamed = original.resolveSibling("new.mp4")
        val final = renamed.resolveSibling("final.mp4")
        TextMemory.moved(original, renamed)
        TextMemory.moved(renamed, final)
        VaultTraces(final).remove()
        idle()
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.currentMediaItem!!.mediaId.endsWith("next.mp4"))
        assertFalse(activity.isFinishing)
    }

    @Test
    fun vaultRenameBackRemovesTheFilmAndKeepsTheNextOne() {
        val player = launchFilms("a.mp4", "next.mp4").player()!!
        val a = Paths.get(temp.root.path, "a.mp4")
        val b = a.resolveSibling("b.mp4")
        TextMemory.moved(a, b)
        TextMemory.moved(b, a)
        VaultTraces(a).remove()
        idle()
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.currentMediaItem!!.mediaId.endsWith("next.mp4"))
    }

    @Test
    fun vaultRenameReusedPathCannotHideAQueuedFilm() {
        val player = launchFilms("a.mp4", "next.mp4").player()!!
        val a = Paths.get(temp.root.path, "a.mp4")
        val b = a.resolveSibling("b.mp4")
        val item = player.currentMediaItem!!
        TextMemory.moved(a, b)
        // The decoder holds A (now B). A new film at A has the same ID.
        player.addMediaItem(item.buildUpon().build())
        VaultTraces(a).remove()
        idle()
        assertEquals(1, player.mediaItemCount)
        assertTrue(player.currentMediaItem!!.mediaId.endsWith("next.mp4"))
    }

    @Test
    fun vaultRenameRemovedFilmCannotClaimItsReplacement() {
        val player = launchFilms("a.mp4", "next.mp4").player()!!
        val a = Paths.get(temp.root.path, "a.mp4")
        val b = a.resolveSibling("b.mp4")
        val item = player.currentMediaItem!!
        TextMemory.moved(a, b)
        player.removeMediaItem(0)
        idle()
        player.addMediaItem(item.buildUpon().build())
        VaultTraces(b).remove()
        idle()
        assertEquals(2, player.mediaItemCount)
        assertEquals(a.toUri().toString(), player.getMediaItemAt(1).mediaId)
    }

    @Test
    fun vaultMoveEndsOnlyTheAffectedStreamAndEmptiesTheLastPlayerImmediately() {
        val activity = launchFilms("stream.mp4")
        val player = activity.player()!!
        val cast = activity.castController
        cast.castMediaId = player.currentMediaItem!!.mediaId
        cast.phase = CastManager.Phase.CASTING
        VaultTraces(Paths.get(temp.newFile("other.mp4").path)).remove()
        idle()
        assertTrue(cast.isCasting)
        VaultTraces(Paths.get(temp.root.path, "stream.mp4")).remove()
        idle()
        assertFalse(cast.isCasting)
        assertEquals(0, player.mediaItemCount)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aBatchRemovingTheWholeQueueClosesThePlayer() {
        val activity = launchFilms("a.mp4", "b.mp4")
        val player = activity.player()!!
        VideoPlayerActivity.forget((0 until player.mediaItemCount).mapTo(hashSetOf()) { player.getMediaItemAt(it).mediaId })
        idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aForeignStartWithoutContentCloses() {
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent()).create()
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun aForeignUriIsRefused() {
        // From another app only a content:// URI it grants may open a film: a file:// path or an ungranted URI not.
        val film = temp.newFile("x.mp4")
        for (data in listOf(
            android.net.Uri.fromFile(film), android.net.Uri.parse("content://other.app/film.mp4"),
            android.net.Uri.parse("content://user@other.app/film.mp4")
        )) {
            val intent = intent().setData(data)
            if (data.scheme == "content" && data.userInfo != null) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).create()
            assertTrue(data.toString(), controller.get().isFinishing)
        }
    }

    @Test
    fun aMixedVaultQueueCannotExportFramesEvenWhenTheFirstItemIsPublic() {
        VaultSession.unlock {}
        val films = listOf(temp.newFile("first.mp4").toURI().toString(), VaultVideos.uri("v1"))
        val activity = launch(intent().also { VideoPlayerActivity.putVaultExtras(it, films, 0) })
        val menu = activity.moreMenu()
        assertFalse((0 until menu.size()).map(menu::getItem).any {
            it.isVisible && it.title == activity.getString(R.string.video_seek_snapshot)
        })
    }

    @Test
    fun aVaultFilmStaysOutOfScreenshotsAndNeverLeavesOrdo() {
        VaultSession.unlock {}
        val activity = launch(intent().also { VideoPlayerActivity.putVaultExtras(it, listOf(VaultVideos.uri("v1")), 0) })
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        assertFalse(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionCast).isVisible)
        assertFalse(activity.moreMenu().findItem(R.id.actionOpenWith).isVisible)
        // Its name never shows: the item has the neutral title.
        assertEquals(
            activity.getString(R.string.video_library_vault_title),
            activity.player()!!.currentMediaItem!!.mediaMetadata.title.toString()
        )
        // Without its screen a vault film does not go on.
        controllers.single().pause().stop()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aVaultFilmStopsAnEarlierSoundOnlyPlayback() {
        VaultSession.unlock {}
        val background = VideoBackgroundPrefs.BACKGROUND.valueCompat
        VideoBackgroundPrefs.BACKGROUND.putValue(VideoBackgroundPrefs.BACKGROUND_AUDIO)
        try {
            launch(intent().also { VideoPlayerActivity.putVaultExtras(it, listOf(VaultVideos.uri("v1")), 0) })

            assertEquals(
                VideoPlaybackService::class.java.name,
                shadowOf(RuntimeEnvironment.getApplication()).nextStoppedService?.component?.className
            )
        } finally {
            VideoBackgroundPrefs.BACKGROUND.putValue(background)
        }
    }

    @Test
    fun theResizeButtonCyclesThePictureFormat() {
        val activity = launchFilms("a.mp4")
        val view = activity.findViewById<PlayerView>(R.id.playerView)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, view.resizeMode)
        activity.click(R.id.resize)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, view.resizeMode)
        activity.click(R.id.resize)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FILL, view.resizeMode)
        activity.click(R.id.resize)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, view.resizeMode)
    }

    @Test
    fun theRepeatButtonCyclesAndIsRemembered() {
        val activity = launchFilms("a.mp4", "b.mp4")
        val seen = mutableListOf(Settings.VIDEO_END.valueCompat)
        repeat(VideoRepeatMode.entries.size) {
            activity.click(R.id.repeat)
            seen += Settings.VIDEO_END.valueCompat
        }
        assertEquals(VideoRepeatMode.entries.map { it.name }.toSet(), seen.drop(1).toSet())
        // Three presses go round once.
        assertEquals(seen.first(), seen.last())
    }

    @Test
    fun keysPlayPauseAndToggleTheControls() {
        val activity = launchFilms("a.mp4")
        val player = activity.player()!!
        assertTrue(player.playWhenReady)
        activity.key(KeyEvent.KEYCODE_SPACE)
        assertFalse(player.playWhenReady)
        activity.key(KeyEvent.KEYCODE_K)
        assertTrue(player.playWhenReady)
        // Seeking, volume, mute, frame steps and the controls key are all taken by the player.
        for (code in listOf(
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_F,
            KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_COMMA
        )) {
            assertTrue("key $code", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            idle()
        }
    }

    @Test
    fun theLockTakesTheKeysAway() {
        val activity = launchFilms("a.mp4")
        activity.click(R.id.lock)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.unlock).visibility)
        val player = activity.player()!!
        val playing = player.playWhenReady
        activity.key(KeyEvent.KEYCODE_SPACE)
        assertEquals(playing, player.playWhenReady)
    }

    @Test
    fun theCentreButtonsPlayAndJump() {
        val activity = launchFilms("a.mp4")
        val player = activity.player()!!
        // VideoPicture prepares after probing the film (up to 400 ms): an idle player's button can only mean "play".
        waitFor("the player prepared") { player.playbackState != Player.STATE_IDLE }
        activity.click(R.id.playPause)
        assertFalse(player.playWhenReady)
        activity.click(R.id.playPause)
        assertTrue(player.playWhenReady)
        activity.click(R.id.forward)
        activity.click(R.id.rewind)
        activity.click(R.id.elapsed)
        assertTrue(player.currentPosition >= 0L)
    }

    private fun opensSomething(activity: FragmentActivity, action: () -> Unit): Boolean {
        val fragments = activity.supportFragmentManager.fragments.size
        val dialog = ShadowDialog.getLatestDialog()
        action()
        // Some sheets read the file first, off the main thread.
        return eventually {
            val newDialog = ShadowDialog.getLatestDialog()
            activity.supportFragmentManager.fragments.size > fragments ||
                (newDialog != null && newDialog !== dialog && newDialog.isShowing)
        }
    }

    @Test
    fun everyMoreEntryOpensItsSheet() {
        val activity = launchFilms("a.mp4")
        val menu = activity.moreMenu()
        for (id in listOf(
            R.id.actionSound, R.id.actionAudioTrack, R.id.actionSubtitles, R.id.actionPictureAdjust,
            // File info reads the file's attributes through native code first: not on the JVM.
            R.id.actionSpeed, R.id.actionSleepTimer
        )) {
            assertTrue(activity.resources.getResourceEntryName(id), opensSomething(activity) {
                menu.performIdentifierAction(id, 0)
            })
            // Each sheet closes again before the next one.
            activity.supportFragmentManager.fragments.forEach {
                (it as? androidx.fragment.app.DialogFragment)?.dismissAllowingStateLoss()
            }
            ShadowDialog.getLatestDialog()?.dismiss()
            idle()
        }
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(opensSomething(activity) { toolbar.menu.performIdentifierAction(R.id.actionMore, 0) })
    }

    @Test
    fun pictureEnhanceTogglesItsCheck() {
        val activity = launchFilms("a.mp4")
        val item = activity.moreMenu().findItem(R.id.actionPictureEnhance)
        val before = item.isChecked
        activity.moreMenu().performIdentifierAction(R.id.actionPictureEnhance, 0)
        idle()
        assertEquals(!before, item.isChecked)
        activity.moreMenu().performIdentifierAction(R.id.actionPictureEnhance, 0)
        idle()
        assertEquals(before, item.isChecked)
    }

    @Test
    fun aRecreatedScreenKeepsTheFilmAndItsFormat() {
        val activity = launchFilms("a.mp4", "b.mp4", start = 1)
        activity.click(R.id.resize)
        val controller = controllers.single()
        controller.recreate()
        val recreated = controller.get()
        waitFor("the new player") { recreated.player() != null }
        assertNotEquals(activity, recreated)
        assertEquals(1, recreated.player()!!.currentMediaItemIndex)
        assertEquals(
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM, recreated.findViewById<PlayerView>(R.id.playerView).resizeMode
        )
    }

    @Test
    fun closingThePlayerReleasesItsSessionExactlyOnce() {
        launchFilms("a.mp4")
        val session = checkNotNull(VideoBackground.session)
        val controller = controllers.single()
        mockkObject(session)
        try {
            controller.pause().stop().destroy()
            controllers.remove(controller)

            verify(exactly = 1) { session.release() }
            assertEquals(null, VideoBackground.session)
            assertEquals(null, VideoBackground.mediaKeySession)
        } finally {
            unmockkObject(session)
        }
    }

    @Test
    fun pictureInPictureHidesThePreviewAndBackComes() {
        val activity = launchFilms("a.mp4")
        activity.onPictureInPictureModeChanged(true, activity.resources.configuration)
        activity.onPictureInPictureModeChanged(false, activity.resources.configuration)
        activity.onMultiWindowModeChanged(true, activity.resources.configuration)
        idle()
        assertNotNull(activity.player())
    }

    /** Taps the entry with [text] in the sheet on top. */
    private fun clickInSheet(text: String) {
        val root = ShadowDialog.getLatestDialog()!!.window!!.decorView
        fun find(view: View): View? = when {
            view is android.widget.TextView && view.text.toString() == text -> view
            view is android.view.ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        var view = checkNotNull(find(root)) { "no \"$text\" in the sheet" }
        while (!view.isClickable) view = view.parent as View
        view.performClick()
        idle()
    }

    private fun sheetTexts(): List<String> {
        val texts = mutableListOf<String>()
        fun collect(view: View) {
            if (view is android.widget.TextView) texts += view.text.toString()
            if (view is android.view.ViewGroup) (0 until view.childCount).forEach { collect(view.getChildAt(it)) }
        }
        collect(ShadowDialog.getLatestDialog()!!.window!!.decorView)
        return texts
    }

    @Test
    fun theSpeedSheetSetsTheSpeedAndARecreateKeepsIt() {
        val activity = launchFilms("a.mp4")
        activity.click(R.id.speed)
        clickInSheet(activity.getString(R.string.video_player_speed_format, java.text.NumberFormat.getInstance().format(1.5)))
        assertEquals(1.5f, activity.player()!!.playbackParameters.speed)
        controllers.single().recreate()
        val recreated = controllers.single().get()
        waitFor("the new player") { recreated.player() != null }
        assertEquals(1.5f, recreated.player()!!.playbackParameters.speed)
    }

    @Test
    fun theSpeedSheetGoesUpToThreeAndARecreateKeepsIt() = threeTimesTheSpeedAndARecreateKeepsIt()

    @Test
    fun inTheNewDesignTooTheSpeedSheetGoesUpToThree() {
        Settings.DESIGN.putValue("golden")
        try {
            threeTimesTheSpeedAndARecreateKeepsIt()
        } finally {
            Settings.DESIGN.putValue("classic")
        }
    }

    private fun threeTimesTheSpeedAndARecreateKeepsIt() {
        val activity = launchFilms("a.mp4")
        activity.click(R.id.speed)
        clickInSheet("3×")
        assertEquals(3f, activity.player()!!.playbackParameters.speed)
        controllers.single().recreate()
        val recreated = controllers.single().get()
        waitFor("the new player") { recreated.player() != null }
        assertEquals(3f, recreated.player()!!.playbackParameters.speed)
    }

    @Test
    fun theSleepTimerCanStopAtTheEndOfTheFilmAndOutlivesARecreate() {
        val activity = launchFilms("a.mp4")
        activity.moreMenu().performIdentifierAction(R.id.actionSleepTimer, 0)
        idle()
        clickInSheet(activity.getString(R.string.video_sleep_end_of_video))
        controllers.single().recreate()
        val recreated = controllers.single().get()
        waitFor("the new player") { recreated.player() != null }
        recreated.moreMenu().performIdentifierAction(R.id.actionSleepTimer, 0)
        idle()
        assertTrue(recreated.getString(R.string.video_sleep_remaining_end) in sheetTexts())
        // Off again.
        clickInSheet(recreated.getString(R.string.video_sleep_off))
        recreated.moreMenu().performIdentifierAction(R.id.actionSleepTimer, 0)
        idle()
        assertFalse(recreated.getString(R.string.video_sleep_remaining_end) in sheetTexts())
    }

    @Test
    fun theSubtitleSheetStoresItsStyle() {
        val activity = launchFilms("a.mp4")
        activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionSubtitles, 0)
        idle()
        val colors = activity.resources.getStringArray(R.array.video_subtitles_color_names)
        val fonts = activity.resources.getStringArray(R.array.video_subtitles_font_names)
        clickInSheet(colors[1])
        clickInSheet(fonts[1])
        val style = kotlinx.coroutines.runBlocking {
            me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore.load(activity).style
        }
        assertEquals(me.zhanghai.android.files.viewer.video.subtitles.SubtitleStyle.Color.values()[1], style.color)
        assertEquals(me.zhanghai.android.files.viewer.video.subtitles.SubtitleStyle.Font.values()[1], style.font)
    }
}
