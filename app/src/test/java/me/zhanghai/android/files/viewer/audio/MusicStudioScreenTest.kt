/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.View
import android.view.Window
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import com.google.android.material.tabs.TabLayout
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlaybackServicePlayingTest
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * Ordo Music in the new design on the real playback service, dark and light, on a phone, on its side and on a tablet: the start
 * page, the player and the Sound sheet; and that the classic design has none of it. With ORDO_SHOTS set to a folder every screen
 * is written there as a picture, with the covers from its folder "covers".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicStudioScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    class SongProvider : ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(wav, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun getType(uri: Uri) = "audio/wav"
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private val context = RuntimeEnvironment.getApplication()
    private val shots = System.getenv("ORDO_SHOTS")?.let(::File)
    private lateinit var service: ServiceController<AudioPlaybackService>
    private val controllers = mutableListOf<ActivityController<out AppActivity>>()
    private lateinit var files: List<File>

    private class Song(val title: String, val artist: String, val album: String, val cover: String, val added: Long)

    private val songs = listOf(
        Song("Golden Hour", "Sandglass", "Desert Bloom", "desert", 40), Song("Midnight Tide", "Okeanos", "Open Water", "sea", 90),
        Song("Aurora Drift", "Nordlicht", "Aurora", "aurora", 80), Song("Neon Harbour", "Mara Lind", "Blue Hours", "blue", 70),
        Song("First Light", "Nordlicht", "Aurora", "aurora", 30), Song("Dune Walk", "Sandglass", "Desert Bloom", "desert", 20),
        Song("Paper Planes at the End of a Very Long Summer", "Juno Park and the Quiet Orchestra", "Paper", "blue", 10)
    )

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(context)
        Settings.DESIGN.putValue("golden")
        ShadowEnvironment.addExternalDir("emulated")
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED
        )
        Robolectric.setupContentProvider(MusicLauncherScreenTest.FakeMediaStore::class.java, MediaStore.AUTHORITY)
        Robolectric.setupContentProvider(SongProvider::class.java, AUTHORITY)
        wav = File(temp.root, "song.wav").apply { writeBytes(AudioPlaybackServicePlayingTest.tone(seconds = 187)) }
        val folder = temp.newFolder("Musik")
        files = songs.indices.map { index -> File(folder, "$index.mp3").apply { createNewFile() } }
        MusicLauncherScreenTest.FakeMediaStore.songs = songs.mapIndexed { index, song ->
            mapOf(
                MediaStore.Audio.Media.DATA to files[index].path, MediaStore.Audio.Media.TITLE to song.title,
                MediaStore.Audio.Media.ARTIST to song.artist, MediaStore.Audio.Media.ALBUM to song.album,
                MediaStore.Audio.Media.ALBUM_ID to song.album.hashCode().toLong(), MediaStore.Audio.Media.DURATION to 187_000L,
                MediaStore.Audio.Media.TRACK to index + 1, MediaStore.Audio.Media.MIME_TYPE to "audio/mpeg",
                MediaStore.Audio.Media.DATE_ADDED to 1_700_000_000L + song.added, MediaStore.Audio.Media.SIZE to 4_000_000L
            )
        }
        val factory = Fetcher.Factory<SongCover> { data, options, _ ->
            Fetcher {
                val song = songs[files.indexOfFirst { it.path == data.path }]
                val bytes = cover(song)
                val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                DrawableResult(BitmapDrawable(options.context.resources, bitmap), false, DataSource.MEMORY)
            }
        }
        // The albums' pictures: MediaStore's album URIs, as the library asks for them.
        val albums = Fetcher.Factory<Uri> { data, options, _ ->
            songs.find { it.album.hashCode().toLong().toString() == data.lastPathSegment }?.let { song ->
                Fetcher {
                    val bytes = cover(song)
                    val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    DrawableResult(BitmapDrawable(options.context.resources, bitmap), false, DataSource.MEMORY)
                }
            }
        }
        Coil.setImageLoader(ImageLoader.Builder(context).components { add(factory); add(albums) }.build())
        service = Robolectric.buildService(AudioPlaybackService::class.java).create()
        val component = ComponentName(context, AudioPlaybackService::class.java)
        val binder = service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(component))
        shadowOf(context).setComponentNameAndServiceForBindService(component, binder)
    }

    @After
    fun tearDown() {
        Settings.DESIGN.putValue("classic")
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        runCatching { service.destroy() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        MusicLauncherScreenTest.FakeMediaStore.songs = emptyList()
        Coil.reset()
    }

    // ---- Songs with a cover, made here -------------------------------------------------------------------------------

    private fun cover(song: Song): ByteArray {
        shots?.resolve("covers/${song.cover}.jpg")?.takeIf { it.exists() }?.let { return it.readBytes() }
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(song.cover.hashCode() or 0xFF000000.toInt())
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    // ---- Helpers -----------------------------------------------------------------------------------------------------

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
    }

    /** Under the song's own id, with its tags; what sounds is one silent WAV, the only format Robolectric plays. */
    private fun item(index: Int): MediaItem {
        val song = songs[index]
        val id = files[index].toURI().toString()
        return MediaItem.Builder().setMediaId(id).setUri("content://$AUTHORITY/$index.wav").setMediaMetadata(
            MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setAlbumTitle(song.album)
                .setArtworkData(cover(song), MediaMetadata.PICTURE_TYPE_FRONT_COVER).build()
        ).build()
    }

    private fun play(index: Int = 0, positionMs: Long = 67_000) {
        val own = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            context.packageName, 0, 10_000, 1_000_000, 1, false, android.os.Bundle.EMPTY, true
        )
        val player: Player = service.get().onGetSession(own)!!.player
        player.setMediaItems(songs.indices.map(::item), index, positionMs)
        player.prepare()
        player.play()
        waitFor("playing") { player.isPlaying }
    }

    private fun library(): MusicLauncherActivity {
        val controller = Robolectric.buildActivity(MusicLauncherActivity::class.java).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the songs") { (activity.list().adapter?.itemCount ?: 0) >= songs.size && activity.list().childCount > 0 }
        settle(activity)
        return activity
    }

    private fun player(): AudioPlayerActivity {
        val controller =
            Robolectric.buildActivity(AudioPlayerActivity::class.java, AudioPlayerActivity.createResumeIntent(context)).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the song") {
            activity.findViewById<TextView>(R.id.title).text.toString() in songs.map { it.title }
        }
        settle(activity)
        return activity
    }

    /** Covers and colours come from worker threads: real time has to pass too. */
    private fun settle(activity: AppActivity) = repeat(3) {
        showSystemBars(activity)
        Thread.sleep(150)
        settleLayout(activity)
    }

    /** 24 dp of status bar and of gesture bar, which Robolectric's windows lack. */
    private fun showSystemBars(activity: AppActivity) {
        val height = (24 * activity.resources.displayMetrics.density).toInt()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, height, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.systemBars(), true).build()
        ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
    }

    private fun MusicLauncherActivity.list() = findViewById<RecyclerView>(R.id.recyclerView)

    private fun AppActivity.shown(id: Int): Boolean = findViewById<View>(id)?.isShown == true

    /** Everything the finger needs is on the screen and not squeezed. */
    private fun AppActivity.assertReachable(vararg ids: Int) {
        val width = window.decorView.width
        val minimum = (47.5 * resources.displayMetrics.density).toInt()
        for (id in ids) {
            val name = resources.getResourceEntryName(id)
            val view = findViewById<View>(id)
            val place = IntArray(2).also(view::getLocationInWindow)
            assertTrue("$name is hidden", view.isShown)
            assertTrue("$name ${view.width}x${view.height}", view.width >= minimum && view.height >= minimum)
            assertTrue("$name at ${place[0]}", place[0] >= 0 && place[0] + view.width <= width)
        }
    }

    /** Through the renderer of a device: the software canvas knows neither round clips nor the player's shader. */
    private fun picture(window: Window): Bitmap {
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        PixelCopy.request(window, bitmap, {}, Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
        return bitmap
    }

    private fun shot(name: String, activity: AppActivity, sheet: Window? = null) {
        val folder = shots?.takeIf { it.isDirectory } ?: return
        val bitmap = picture(activity.window)
        if (sheet != null) Canvas(bitmap).apply {
            drawColor(0x66000000)
            drawBitmap(picture(sheet), 0f, 0f, null)
        }
        folder.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun dialogWindow(activity: AppActivity, tag: String): Window {
        val dialog = (activity.supportFragmentManager.findFragmentByTag(tag) as androidx.fragment.app.DialogFragment).requireDialog()
        val window = dialog.window!!
        val decor = window.decorView
        val metrics = activity.resources.displayMetrics
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        return window
    }

    // ---- The new design ----------------------------------------------------------------------------------------------

    @Test
    fun theStartPageShowsTheNewestCoversAndTheWaysIn() {
        play()
        for ((name, qualifiers) in SCREENS) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            val activity = library()
            waitFor("$name: the start page") { activity.shown(R.id.recentCovers) }
            waitFor("$name: the mini player") { activity.shown(R.id.miniPlayer) }
            settle(activity)
            // One album each, the newest first.
            assertEquals(5, activity.findViewById<RecyclerView>(R.id.recentCovers).adapter!!.itemCount)
            // Either the list or the tabs, never both and never none.
            val phone = activity.resources.configuration.screenWidthDp < 600
            assertEquals(name, phone, activity.shown(R.id.areas))
            assertEquals(name, !phone, activity.findViewById<View>(R.id.tabs).isShown)
            if (phone) activity.assertReachable(*AREAS.keys.toIntArray())
            activity.assertReachable(R.id.playPause)
            shot("library-$name", activity)
            activity.list().scrollBy(0, (420 * activity.resources.displayMetrics.density).toInt())
            settle(activity)
            shot("library-$name-songs", activity)
        }
    }

    @Test
    fun theListOpensTheTabsAndBackReturns() {
        play()
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val activity = library()
        waitFor("the start page") { activity.shown(R.id.areaAlbums) }
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        for ((area, tab) in AREAS) {
            activity.findViewById<View>(area).performClick()
            settle(activity)
            assertEquals(tab, tabs.selectedTabPosition)
            assertTrue(tabs.isShown)
            activity.onBackPressedDispatcher.onBackPressed()
            settle(activity)
            assertEquals(0, tabs.selectedTabPosition)
            assertTrue(activity.shown(R.id.areas))
            assertFalse(activity.isFinishing)
        }
        for ((name, tab) in listOf("artists" to 2, "albums" to 1)) {
            tabs.getTabAt(tab)!!.select()
            settle(activity)
            shot("library-$name", activity)
        }
        activity.list().getChildAt(0).performClick()
        settle(activity)
        assertNotNull(activity.list().findViewById<View>(R.id.play))
        shot("library-album-page", activity)
    }

    @Test
    fun aSearchShowsOnlySongs() {
        play()
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val activity = library()
        waitFor("the start page") { activity.shown(R.id.recentCovers) }
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch)
        item.expandActionView()
        (item.actionView as androidx.appcompat.widget.SearchView).setQuery("Dune", false)
        waitFor("no start page") { activity.list().findViewById<View>(R.id.recentCovers) == null }
        settle(activity)
        shot("library-search", activity)
    }

    @Test
    fun thePlayerKeepsEveryControlOnEveryScreen() {
        play()
        for ((name, qualifiers) in SCREENS) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            val activity = player()
            assertTrue(name, activity.findViewById<View>(R.id.seekBar) is WaveformSeekSlider)
            activity.assertReachable(
                R.id.actionCast, R.id.actionOutput, R.id.actionSound, R.id.queueChip, R.id.shuffle, R.id.previous, R.id.playPause,
                R.id.next, R.id.repeat, R.id.seekBar, R.id.artworkCard, R.id.actionFavorite
            )
            assertEquals(
                activity.getString(R.string.music_playing_from, "Desert Bloom"),
                activity.findViewById<TextView>(R.id.playingFrom).text.toString()
            )
            waitFor("the cover") { activity.findViewById<android.widget.ImageView>(R.id.artwork).drawable != null }
            settle(activity)
            shot("player-$name", activity)
        }
    }

    @Test
    fun thePillsOpenTheirSheets() {
        play()
        for ((name, qualifiers) in SCREENS) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            val activity = player()
            activity.findViewById<View>(R.id.queueChip).performClick()
            settle(activity)
            assertNotNull(activity.supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG))
            shot("queue-$name", activity, dialogWindow(activity, PlayerQueueSheet.TAG))
            (activity.supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG) as PlayerQueueSheet).dismissNow()
            activity.findViewById<View>(R.id.actionSound).performClick()
            settle(activity)
            val sheet = activity.supportFragmentManager.findFragmentByTag(AudioSoundSettingsSheet.TAG) as AudioSoundSettingsSheet
            val view = sheet.requireView()
            view.findViewById<android.view.ViewGroup>(R.id.presets).getChildAt(1).performClick()
            view.findViewById<android.widget.CompoundButton>(R.id.equalizerEnabled).isChecked = true
            val sheetWindow = dialogWindow(activity, AudioSoundSettingsSheet.TAG)
            shot("sound-$name", activity, sheetWindow)
            val scroll = view.findViewById<View>(R.id.klangRightPane) ?: view
            for (page in 1..3) {
                scroll.scrollBy(0, (scroll.height * 0.8f).toInt())
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
                shot("sound-$name-$page", activity, sheetWindow)
            }
            sheet.dismissNow()
        }
    }

    // ---- The classic design stays as it was --------------------------------------------------------------------------

    @Test
    fun theClassicScreensHaveNoneOfIt() {
        Settings.DESIGN.putValue("classic")
        play()
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val library = library()
        assertNull(library.findViewById<View>(R.id.recentCovers))
        assertNotNull(library.findViewById<View>(R.id.appBar).background)
        assertEquals(songs.size + 1, library.list().adapter!!.itemCount)
        shot("classic-library", library)
        val player = player()
        assertFalse(player.findViewById<View>(R.id.seekBar) is WaveformSeekSlider)
        assertNull(player.findViewById<View>(R.id.studioScroll))
        val menu = player.findViewById<Toolbar>(R.id.toolbar).menu
        for (id in listOf(R.id.actionCast, R.id.actionOutput, R.id.actionSound)) assertTrue(menu.findItem(id).isVisible)
        shot("classic-player", player)
    }

    private companion object {
        const val AUTHORITY = "me.zhanghai.android.files.studio.test"
        lateinit var wav: File
        const val PHONE_DARK = "de-w412dp-h915dp-port-night-xhdpi"
        val AREAS = mapOf(
            R.id.areaFavorites to 4, R.id.areaArtists to 2, R.id.areaPlaylists to 3, R.id.areaFolders to 5, R.id.areaAlbums to 1
        )
        val SCREENS = listOf(
            "dark" to PHONE_DARK, "light" to "de-w412dp-h915dp-port-notnight-xhdpi",
            "small" to "de-w360dp-h640dp-port-night-xhdpi", "side" to "de-w800dp-h360dp-land-night-xhdpi",
            "tablet" to "de-w1280dp-h800dp-land-night-mdpi", "tablet-up" to "de-w800dp-h1280dp-port-notnight-mdpi"
        )
    }
}
