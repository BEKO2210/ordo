/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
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
import java.nio.ByteBuffer
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.player.AudioPlaybackService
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
        val folder = temp.newFolder("Musik")
        files = songs.mapIndexed { index, song -> File(folder, "$index.mp3").apply { writeBytes(mp3(song)) } }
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
        Coil.setImageLoader(ImageLoader.Builder(context).components { add(factory) }.build())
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

    private fun mp3(song: Song): ByteArray {
        fun frame(name: String, data: ByteArray) =
            name.toByteArray() + ByteBuffer.allocate(4).putInt(data.size).array() + byteArrayOf(0, 0) + data
        fun text(value: String) = byteArrayOf(0) + value.toByteArray(Charsets.ISO_8859_1)
        val body = frame("TIT2", text(song.title)) + frame("TPE1", text(song.artist)) + frame("TALB", text(song.album)) +
            frame("APIC", byteArrayOf(0) + "image/png".toByteArray() + byteArrayOf(0, 3, 0) + cover(song))
        val size = body.size
        val header = "ID3".toByteArray() + byteArrayOf(3, 0, 0) +
            byteArrayOf((size shr 21 and 127).toByte(), (size shr 14 and 127).toByte(), (size shr 7 and 127).toByte(), (size and 127).toByte())
        val silence = byteArrayOf(0xff.toByte(), 0xfb.toByte(), 0x90.toByte(), 0) + ByteArray(413)
        val out = ByteArrayOutputStream()
        out.write(header + body)
        repeat(187 * 44_100 / 1_152) { out.write(silence) }
        return out.toByteArray()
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

    private fun play(index: Int = 0, positionMs: Long = 67_000) {
        val own = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            context.packageName, 0, 10_000, 1_000_000, 1, false, android.os.Bundle.EMPTY, true
        )
        val player: Player = service.get().onGetSession(own)!!.player
        player.setMediaItems(files.map { AudioPlaybackService.mediaItem(it.toURI().toString(), it.name) }, index, positionMs)
        player.prepare()
        player.play()
        waitFor("playing") { player.isPlaying && player.mediaMetadata.title == songs[index].title }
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
        Thread.sleep(150)
        settleLayout(activity)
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

    private fun shot(name: String, vararg roots: View) {
        val folder = shots?.takeIf { it.isDirectory } ?: return
        val size = roots.first()
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        for (root in roots) {
            if (root !== size) canvas.drawColor(0x66000000)
            canvas.save()
            canvas.translate((size.width - root.width) / 2f, (size.height - root.height).toFloat())
            root.draw(canvas)
            canvas.restore()
        }
        folder.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun dialogRoot(activity: AppActivity, tag: String): View {
        val dialog = (activity.supportFragmentManager.findFragmentByTag(tag) as androidx.fragment.app.DialogFragment).requireDialog()
        val decor = dialog.window!!.decorView
        val metrics = activity.resources.displayMetrics
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY)
            )
            decor.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
        }
        return decor
    }

    // ---- The new design ----------------------------------------------------------------------------------------------

    @Test
    fun theStartPageShowsTheSongTheTilesAndTheNewestCovers() {
        play()
        for ((name, qualifiers) in SCREENS) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            val activity = library()
            waitFor("$name: the card") { activity.shown(R.id.hero) }
            settle(activity)
            assertEquals("Golden Hour", activity.findViewById<TextView>(R.id.heroTitle).text.toString())
            assertTrue(name, activity.findViewById<TextView>(R.id.heroInfo).text.contains("Sandglass · "))
            activity.assertReachable(
                R.id.heroPlay, R.id.tileFavorites, R.id.tileAlbums, R.id.tileArtists, R.id.tilePlaylists, R.id.playPause
            )
            shot("library-$name", activity.window.decorView)
            activity.list().scrollBy(0, (420 * activity.resources.displayMetrics.density).toInt())
            settle(activity)
            shot("library-$name-songs", activity.window.decorView)
        }
    }

    @Test
    fun theTilesOpenTheTabsAndAlbumsHaveTheirPages() {
        play()
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val activity = library()
        waitFor("the start page") { activity.shown(R.id.tileAlbums) }
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        for ((tile, tab) in listOf(R.id.tileFavorites to 4, R.id.tileArtists to 2, R.id.tilePlaylists to 3, R.id.tileAlbums to 1)) {
            tabs.getTabAt(0)!!.select()
            settle(activity)
            activity.findViewById<View>(tile).performClick()
            assertEquals(tab, tabs.selectedTabPosition)
            assertTrue(tabs.isShown)
        }
        settle(activity)
        shot("library-albums", activity.window.decorView)
        activity.list().getChildAt(0).performClick()
        settle(activity)
        assertNotNull(activity.list().findViewById<View>(R.id.play))
        shot("library-album-page", activity.window.decorView)
    }

    @Test
    fun aSearchShowsOnlySongs() {
        play()
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val activity = library()
        waitFor("the start page") { activity.shown(R.id.hero) }
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch)
        item.expandActionView()
        (item.actionView as androidx.appcompat.widget.SearchView).setQuery("Dune", false)
        waitFor("no start page") { activity.list().findViewById<View>(R.id.hero) == null }
        settle(activity)
        shot("library-search", activity.window.decorView)
    }

    @Test
    fun withoutAnythingPlayedThereIsNoCard() {
        RuntimeEnvironment.setQualifiers(PHONE_DARK)
        val activity = library()
        waitFor("the tiles") { activity.shown(R.id.tileAlbums) }
        assertFalse(activity.shown(R.id.hero))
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
                R.id.next, R.id.repeat, R.id.seekBar, R.id.artworkCard
            )
            assertEquals(
                activity.getString(R.string.music_playing_from, "Desert Bloom"),
                activity.findViewById<TextView>(R.id.playingFrom).text.toString()
            )
            waitFor("the cover") { activity.findViewById<android.widget.ImageView>(R.id.artwork).drawable != null }
            settle(activity)
            shot("player-$name", activity.window.decorView)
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
            shot("queue-$name", activity.window.decorView, dialogRoot(activity, PlayerQueueSheet.TAG))
            (activity.supportFragmentManager.findFragmentByTag(PlayerQueueSheet.TAG) as PlayerQueueSheet).dismissNow()
            activity.findViewById<View>(R.id.actionSound).performClick()
            settle(activity)
            val sheet = activity.supportFragmentManager.findFragmentByTag(AudioSoundSettingsSheet.TAG) as AudioSoundSettingsSheet
            val view = sheet.requireView()
            view.findViewById<android.view.ViewGroup>(R.id.presets).getChildAt(1).performClick()
            view.findViewById<android.widget.CompoundButton>(R.id.equalizerEnabled).isChecked = true
            val decor = dialogRoot(activity, AudioSoundSettingsSheet.TAG)
            shot("sound-$name", activity.window.decorView, decor)
            val scroll = view.findViewById<View>(R.id.klangRightPane) ?: view
            for (page in 1..3) {
                scroll.scrollBy(0, (scroll.height * 0.8f).toInt())
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
                shot("sound-$name-$page", activity.window.decorView, decor)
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
        assertNull(library.findViewById<View>(R.id.tiles))
        assertNotNull(library.findViewById<View>(R.id.appBar).background)
        assertEquals(songs.size + 1, library.list().adapter!!.itemCount)
        shot("classic-library", library.window.decorView)
        val player = player()
        assertFalse(player.findViewById<View>(R.id.seekBar) is WaveformSeekSlider)
        assertNull(player.findViewById<View>(R.id.coverGlow))
        val menu = player.findViewById<Toolbar>(R.id.toolbar).menu
        for (id in listOf(R.id.actionCast, R.id.actionOutput, R.id.actionSound)) assertTrue(menu.findItem(id).isVisible)
        shot("classic-player", player.window.decorView)
    }

    private companion object {
        const val PHONE_DARK = "de-w412dp-h915dp-port-night-xhdpi"
        val SCREENS = listOf(
            "dark" to PHONE_DARK, "light" to "de-w412dp-h915dp-port-notnight-xhdpi",
            "small" to "de-w360dp-h640dp-port-night-xhdpi", "side" to "de-w800dp-h360dp-land-night-xhdpi",
            "tablet" to "de-w1280dp-h800dp-land-night-mdpi", "tablet-up" to "de-w800dp-h1280dp-port-notnight-mdpi"
        )
    }
}
