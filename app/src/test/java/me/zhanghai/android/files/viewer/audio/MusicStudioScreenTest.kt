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
import android.util.TypedValue
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioSettingsStore
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.assertLibrary
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.checkLibraryTitle
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.tapAction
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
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
        Song("Salt and Sand", "Sandglass", "Desert Bloom", "desert", 19), Song("Night Caravan", "Sandglass", "Desert Bloom", "desert", 18),
        Song("Mirage", "Sandglass", "Desert Bloom", "desert", 17), Song("Paper Planes at the End of a Very Long Summer", "Juno Park and the Quiet Orchestra", "Paper", "blue", 10)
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
        wav = File(temp.root, "song.wav").apply { writeBytes(silence(seconds = 187)) }
        val folder = temp.newFolder("Musik")
        files = songs.indices.map { index -> File(folder, "$index.mp3").apply { createNewFile() } }
        MusicLauncherScreenTest.FakeMediaStore.songs = songs.mapIndexed { index, song ->
            mapOf(
                MediaStore.Audio.Media.DATA to files[index].path, MediaStore.Audio.Media.TITLE to song.title,
                MediaStore.Audio.Media.ARTIST to song.artist, MediaStore.Audio.Media.ALBUM to song.album,
                MediaStore.Audio.Media.ALBUM_ID to song.album.hashCode().toLong(), MediaStore.Audio.Media.DURATION to 187_000L,
                MediaStore.Audio.Media.TRACK to songs.take(index + 1).count { it.album == song.album }, MediaStore.Audio.Media.MIME_TYPE to "audio/mpeg",
                MediaStore.Audio.Media.DATE_ADDED to 1_700_000_000L + song.added, MediaStore.Audio.Media.SIZE to 4_000_000L
            )
        }
        val factory = Fetcher.Factory<SongCover> { data, options, _ ->
            Fetcher {
                val song = songs[files.indexOfFirst { it.path == data.path }]
                DrawableResult(BitmapDrawable(options.context.resources, picture(song)), false, DataSource.MEMORY)
            }
        }
        // The albums' pictures: MediaStore's album URIs, as the library asks for them.
        val albums = Fetcher.Factory<Uri> { data, options, _ ->
            songs.find { it.album.hashCode().toLong().toString() == data.lastPathSegment }?.let { song ->
                Fetcher { DrawableResult(BitmapDrawable(options.context.resources, picture(song)), false, DataSource.MEMORY) }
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
        controllers.clear()
        // Pictures lie outside the Java heap: without this a run of many screens filled 9 GB before Java saw a reason to clean up.
        System.gc()
        System.runFinalization()
    }

    // ---- Songs with a cover, made here -------------------------------------------------------------------------------

    /** 8 kHz, 8 bit, mono: small enough to be read at once. */
    private fun silence(seconds: Int): ByteArray {
        val data = 8_000 * seconds
        return ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(8_000).putInt(8_000).putShort(1).putShort(8).put("data".toByteArray()).putInt(data)
            .put(ByteArray(data) { 128.toByte() }).array()
    }

    private fun cover(song: Song): ByteArray {
        shots?.resolve("covers/${song.cover}.jpg")?.takeIf { it.exists() }?.let { return it.readBytes() }
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(song.cover.hashCode() or 0xFF000000.toInt())
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private val pictures = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    private fun picture(song: Song): Bitmap = pictures.getOrPut(song.cover) {
        cover(song).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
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
        // On a slow machine the song would end before the screens are done; the pictures for a person show it playing.
        if (shots == null) player.pause()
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
            val upper = picture(sheet)
            drawBitmap(upper, 0f, 0f, null)
            upper.recycle()
        }
        folder.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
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
    @Config(qualifiers = PHONE_DARK)
    fun onAPhoneInTheDark() = everyScreenWorks("dark")

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-port-notnight-xhdpi")
    fun onAPhoneInTheLight() = everyScreenWorks("light")

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-night-xhdpi")
    fun onASmallPhone() = everyScreenWorks("small")

    @Test
    @Config(qualifiers = "de-w800dp-h360dp-land-night-xhdpi")
    fun onAPhoneOnItsSide() = everyScreenWorks("side")

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-mdpi")
    fun onATablet() = everyScreenWorks("tablet")

    @Test
    @Config(qualifiers = "de-sw800dp-w800dp-h1280dp-port-notnight-mdpi")
    fun onATabletUpright() = everyScreenWorks("tablet-up")

    @Test
    @Config(qualifiers = "de-w360dp-h800dp-port-night-xhdpi")
    fun withTheLargestLetters() {
        RuntimeEnvironment.setFontScale(2f)
        everyScreenWorks("letters")
    }

    private fun everyScreenWorks(name: String) {
        play()
        startPage(name)
        val player = player()
        playerControls(player, name)
        sheets(player, name)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-night-xhdpi")
    fun libraryTitle() {
        RuntimeEnvironment.setFontScale(1.3f)
        library().findViewById<Toolbar>(R.id.toolbar).checkLibraryTitle(R.string.launcher_music_label)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-night-xhdpi")
    fun libraryDark() = libraryMenu("night")

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-notnight-xhdpi")
    fun libraryLight() = libraryMenu("notnight")

    private fun libraryMenu(mode: String) {
        play()
        val activity = library()
        waitFor("the mini player") { activity.shown(R.id.miniPlayer) }
        settle(activity)
        saveScreenshot(activity, "musik-home-$mode")
        val sheet = activity.findViewById<Toolbar>(R.id.toolbar).openMore()
        settle(activity)
        saveScreenshot(activity, "musik-mehr-$mode", sheet.window)
        sheet.assertLibrary(R.string.launcher_music_label)
        sheet.assertActions(R.id.actionShowAsList, R.id.actionSettings, R.id.action_home)
        sheet.dismiss()
        val player = player()
        val menu = player.findViewById<Toolbar>(R.id.toolbar).openMore()
        settle(player)
        saveScreenshot(player, "musik-mehr-player-$mode", menu.window)
        menu.assertActions(R.id.actionQueue, R.id.actionEditTags, R.id.actionShowInFolder, R.id.actionDelete)
        val session = player.queuePlayer()!!
        val before = session.currentMediaItem!!.mediaId
        session.seekToNextMediaItem()
        waitFor("another track") { session.currentMediaItem?.mediaId != before }
        menu.tapAction(R.id.actionDelete)
        assertFalse(ShadowDialog.getLatestDialog().isShowing)
    }

    private fun startPage(name: String) {
        val activity = library()
        waitFor("the mini player") { activity.shown(R.id.miniPlayer) }
        settle(activity)
        // One album each; a phone on its side shows the songs at once.
        val covers = activity.findViewById<RecyclerView>(R.id.recentCovers)
        assertEquals(if (name == "side") null else 5, covers?.adapter?.itemCount)
        // Either the list or the tabs, never both and never none.
        val phone = activity.resources.configuration.screenWidthDp < 600
        assertEquals(phone, activity.shown(R.id.areas))
        assertEquals(!phone, activity.findViewById<View>(R.id.tabs).isShown)
        if (phone) activity.assertReachable(*AREAS.keys.toIntArray())
        activity.assertReachable(R.id.playPause)
        shot("library-$name", activity)
        activity.list().scrollBy(0, (420 * activity.resources.displayMetrics.density).toInt())
        settle(activity)
        shot("library-$name-songs", activity)
    }

    private fun playerControls(activity: AudioPlayerActivity, name: String) {
        assertTrue(activity.findViewById<View>(R.id.seekBar) is WaveformSeekSlider)
        activity.assertReachable(
            R.id.actionCast, R.id.actionSound, R.id.queueChip, R.id.shuffle, R.id.previous, R.id.playPause,
            R.id.next, R.id.repeat, R.id.seekBar, R.id.artworkCard, R.id.actionFavorite, R.id.speed
        )
        val timeRow = activity.findViewById<View>(R.id.speed).parent as ViewGroup
        assertEquals("$name time row", "", layoutProblems(timeRow).joinToString("\n"))
        assertSpeedTextReadable(activity, name)
        // The album is named once: above the title, or on a phone on its side beside the artist.
        val above = activity.findViewById<TextView>(R.id.playingFrom)
        if (name == "side") {
            assertFalse(above.isShown)
            assertEquals("Sandglass · Desert Bloom", activity.findViewById<TextView>(R.id.artist).text.toString())
        } else {
            assertEquals(activity.getString(R.string.music_playing_from, "Desert Bloom"), above.text.toString())
            assertEquals("Sandglass", activity.findViewById<TextView>(R.id.artist).text.toString())
        }
        shot("player-$name", activity)
        // One entry for every place to play on, the system's outputs among them.
        activity.findViewById<View>(R.id.actionCast).performClick()
        settle(activity)
        val chooser = activity.supportFragmentManager.findFragmentByTag(CastChooserSheet.TAG) as CastChooserSheet
        assertTrue(chooser.requireView().findViewById<View>(R.id.systemOutput).isClickable)
        shot("play-on-$name", activity, dialogWindow(activity, CastChooserSheet.TAG))
        chooser.dismissNow()
    }

    private fun sheets(activity: AudioPlayerActivity, name: String) {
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
        plainControls(view)
        shot("sound-$name", activity, sheetWindow)
        val scroll = view.findViewById<View>(R.id.klangRightPane) ?: view
        for (page in 1..2) {
            scroll.scrollBy(0, (scroll.height * 0.8f).toInt())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            shot("sound-$name-$page", activity, sheetWindow)
        }
        sheet.dismissNow()
    }

    /** "+" beside "Bass" lifts the four lowest bands and switches the equalizer on; the curve waits under "Fine-tune". */
    private fun plainControls(sheet: View) {
        val before = AudioSettingsStore.read()
        val card = sheet.findViewById<android.view.ViewGroup>(R.id.toneCard)
        assertEquals(3, card.childCount)
        card.getChildAt(0).findViewById<View>(R.id.stepPlus).performClick()
        val after = AudioSettingsStore.read()
        assertTrue(after.equalizerEnabled)
        assertEquals(KlangMath.shiftTone(before.bandGainsDb, KlangMath.Tone.BASS, 1), after.bandGainsDb)
        assertTrue(sheet.findViewById<View>(R.id.fineTuneContent).let { it === sheet.findViewById<View>(R.id.equalizerStage).parent })
        AudioSettingsStore.write(before)
    }

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun theArtistsNameLeadsToTheArtist() {
        play()
        val player = player()
        val name = player.findViewById<TextView>(R.id.artist)
        assertTrue(name.isClickable && name.height >= (47.5 * player.resources.displayMetrics.density).toInt())
        name.performClick()
        val intent = shadowOf(player).nextStartedActivity
        val controller = Robolectric.buildActivity(MusicLauncherActivity::class.java, intent).setup()
        controllers += controller
        val library = controller.get()
        waitFor("the artist's page") {
            library.list().findViewById<View>(R.id.play)?.isShown == true
        }
        assertEquals("Sandglass", library.list().findViewById<TextView>(R.id.title).text.toString())
        assertEquals(2, library.findViewById<TabLayout>(R.id.tabs).selectedTabPosition)
        shot("library-artist", library)
        // A name the library does not know shows all artists.
        controller.newIntent(MusicLauncherActivity.createArtistIntent(library, "Nobody"))
        settle(library)
        assertNull(library.list().findViewById<View>(R.id.play))
        assertEquals(2, library.findViewById<TabLayout>(R.id.tabs).selectedTabPosition)
    }

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun theListOpensTheTabsAndBackReturns() {
        play()
        val activity = library()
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
        activity.findViewById<View>(R.id.areaRecent).performClick()
        settle(activity)
        assertEquals(activity.getString(R.string.music_nav_recent), activity.findViewById<Toolbar>(R.id.toolbar).title)
        activity.onBackPressedDispatcher.onBackPressed()
        settle(activity)
        for ((name, tab) in listOf("artists" to 2, "albums" to 1)) {
            tabs.getTabAt(tab)!!.select()
            settle(activity)
            shot("library-$name", activity)
        }
        // "Desert Bloom": its page starts in the cover's tone.
        activity.list().getChildAt(2).performClick()
        settle(activity)
        assertNotNull(activity.list().findViewById<View>(R.id.play))
        shot("library-album-page", activity)
        val bar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(bar.menu.findItem(R.id.actionEditAll).isVisible)
        bar.openMore().apply {
            assertActions(R.id.actionEditAll, R.id.actionSettings, R.id.action_home)
            dismiss()
        }
    }

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun aSearchShowsOnlySongs() {
        val activity = library()
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch)
        item.expandActionView()
        (item.actionView as androidx.appcompat.widget.SearchView).setQuery("Dune", false)
        waitFor("only the results") { activity.list().findViewById<View>(R.id.recentCovers) == null }
        settle(activity)
        // Albums and artists can be searched as well: the tabs are back.
        assertTrue(activity.findViewById<View>(R.id.tabs).isShown)
        shot("library-search", activity)
    }

    // ---- The classic design stays as it was --------------------------------------------------------------------------

    @Test
    @Config(qualifiers = PHONE_DARK)
    fun theClassicScreensHaveNoneOfIt() = classicScreens("classic")

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-port-notnight-xhdpi")
    fun theClassicScreensInTheLight() = classicScreens("classic-light")

    @Test
    @Config(qualifiers = "de-w800dp-h360dp-land-night-xhdpi")
    fun theClassicScreensOnTheirSide() = classicScreens("classic-side")

    private fun classicScreens(name: String) {
        Settings.DESIGN.putValue("classic")
        play()
        val library = library()
        assertNull(library.findViewById<View>(R.id.recentCovers))
        assertNotNull(library.findViewById<View>(R.id.appBar).background)
        assertEquals(songs.size + 1, library.list().adapter!!.itemCount)
        shot("$name-library", library)
        val player = player()
        assertFalse(player.findViewById<View>(R.id.seekBar) is WaveformSeekSlider)
        assertNull(player.findViewById<View>(R.id.studioScroll))
        val menu = player.findViewById<Toolbar>(R.id.toolbar).menu
        for (id in listOf(R.id.actionCast, R.id.actionOutput, R.id.actionSound)) assertTrue(menu.findItem(id).isVisible)
        player.assertReachable(R.id.speed)
        val timeRow = player.findViewById<View>(R.id.speed).parent as ViewGroup
        assertEquals("$name time row", "", layoutProblems(timeRow).joinToString("\n"))
        assertSpeedTextReadable(player, name)
        shot("$name-player", player)
        player.findViewById<View>(R.id.queueChip).performClick()
        settle(player)
        shot("$name-queue", player, dialogWindow(player, PlayerQueueSheet.TAG))
    }

    private fun assertSpeedTextReadable(activity: AudioPlayerActivity, name: String) {
        val speed = activity.findViewById<MaterialButton>(R.id.speed)
        val metrics = activity.resources.displayMetrics
        val minimum = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, metrics)
        assertTrue("$name speed text is ${speed.textSize / metrics.scaledDensity}sp",
            speed.textSize + 0.01f >= minimum)
    }

    private companion object {
        const val AUTHORITY = "me.zhanghai.android.files.studio.test"
        lateinit var wav: File
        const val PHONE_DARK = "de-w412dp-h915dp-port-night-xhdpi"
        val AREAS = mapOf(
            R.id.areaFavorites to 4, R.id.areaArtists to 2, R.id.areaPlaylists to 3, R.id.areaFolders to 5, R.id.areaAlbums to 1
        )
    }
}
