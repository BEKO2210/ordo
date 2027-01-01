/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.Activity
import android.app.AppOpsManager
import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.Collator
import java.time.Duration
import java.util.Locale
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.assertLibrary
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.PlayerSeekSlider
import me.zhanghai.android.files.viewer.video.library.ContinueCard
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import me.zhanghai.android.files.viewer.video.seek.SeekBarMarks
import me.zhanghai.android.files.viewer.video.seek.SeekThumbnails
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.util.ReflectionHelpers

/**
 * Ordo Video in the new design, on real layouts: the library, the player and its sheets in the dark and in the light, upright,
 * across and with a large font, and that the classic design has none of it. With the environment variable ORDO_SHOTS naming a
 * folder every screen is also written there as a picture, to be looked at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE_DARK)
class VideoLookTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<out Activity>>()
    private lateinit var oldDesign: String

    @Before
    fun setUp() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        oldDesign = Settings.DESIGN.valueCompat
        Settings.DESIGN.putValue("golden")
        ShadowEnvironment.addExternalDir("emulated")
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED
        )
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        Settings.DESIGN.putValue(oldDesign)
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    // ---- The library ----

    private fun film(name: String, minutes: Long, folder: String = "Movies") = VideoItem(
        "/storage/emulated/0/$folder/$name.mp4", name, minutes * 60_000 + 14_000, 100, System.currentTimeMillis()
    )

    private fun library(started: Collection<Int> = listOf(1), known: Boolean = true): VideoLauncherActivity {
        val controller = Robolectric.buildActivity(VideoLauncherActivity::class.java).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the library") { activity.library != null }
        val films = listOf(
            film("Tears of Steel (2012)", 12), film("Sintel (2010)", 14), film("Big Buck Bunny (2008)", 9, "Download"),
            film("Sommer am See", 48, "DCIM"), film("Cosmos Laundromat", 52), film("Spring", 7, "Download")
        )
        val collator = Collator.getInstance(Locale.GERMAN)
        activity.library = VideoLibrary(films, true, collator)
        activity.shelves = VideoShelves(films, collator)
        activity.positions = mapOf(films[1].path to 300_000L, films[3].path to 1_500_000L)
        activity.watched = mapOf(VideoShelves.watchedKey(films[4]) to 1L)
        activity.continueCards = listOf(ContinueCard(films[3], 1_500_000, null, 9)) +
            films.filterIndexed { index, _ -> index in started && index != 4 }.map { ContinueCard(it, 300_000, null, 1) }
        // No film here has a picture, so each would make room for the next one: known from the start, the first one stays.
        if (known) films.mapTo(activity.withoutPicture) { VideoShelves.watchedKey(it) }
        activity.render()
        settleLayout(activity)
        return activity
    }

    private fun Activity.heroes() = findViewById<RecyclerView>(R.id.recyclerView).tree().filter { it.id == R.id.videoHero }.toList()

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-night-xhdpi")
    fun libraryDark() = libraryMenu("night")

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-notnight-xhdpi")
    fun libraryLight() = libraryMenu("notnight")

    private fun libraryMenu(mode: String) {
        val activity = library()
        showSystemBars(activity)
        settleLayout(activity)
        activity.pictures()
        saveScreenshot(activity, "video-home-$mode")
        val sheet = activity.findViewById<Toolbar>(R.id.toolbar).openMore()
        dialog()
        saveScreenshot(activity, "video-mehr-$mode", sheet.window)
        sheet.assertLibrary(R.string.launcher_video_label)
        sheet.assertActions(R.id.actionShowAsList, R.id.actionUnwatchedOnly, R.id.actionSettings, R.id.action_home)
        sheet.dismiss()
        if (shots != null) showMore("player-$mode")
    }

    private fun showLibrary(name: String, started: Collection<Int> = listOf(1)): VideoLauncherActivity {
        val activity = library(started)
        activity.pictures()
        val hero = activity.heroes().first()
        assertEquals("Sommer am See", hero.findViewById<TextView>(R.id.title).text.toString())
        // It reaches from the upper edge of the screen, and from side to side.
        assertEquals(0, hero.top)
        assertEquals(activity.findViewById<View>(R.id.recyclerView).width, hero.width)
        assertEquals(activity.getString(R.string.video_library_continue), hero.findViewById<TextView>(R.id.heroPlay).text.toString())
        assertTrue(hero.findViewById<View>(R.id.progress).isVisible)
        // What is left of the film stands under its name, so its length does not stand on the picture too.
        assertEquals(activity.getString(R.string.video_library_left_format, "23:14"), hero.findViewById<TextView>(R.id.info).text.toString())
        assertEquals(View.GONE, hero.findViewById<View>(R.id.duration).visibility)
        // Names of films may be shortened, as in the classic library; nothing else.
        assertEquals(emptyList<String>(), layoutProblems(activity.findViewById(android.R.id.content))
            .filterNot { " title " in it || " info " in it || "Section" in it })
        shoot(name, activity.window)
        return activity
    }

    @Test
    fun theLibraryInTheDark() {
        val activity = showLibrary("library-dark")
        activity.findViewById<RecyclerView>(R.id.recyclerView).scrollBy(0, 1_400)
        settleLayout(activity)
        activity.pictures()
        shoot("library-dark-2", activity.window)
    }

    @Test
    @Config(qualifiers = PHONE_LIGHT)
    fun theLibraryInTheLight() {
        val activity = showLibrary("library-light")
        // The film goes on where it was left.
        activity.heroes().single().performClick()
        assertEquals(VideoPlayerActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
        // A long press selects it, and the toolbar turns into the selection's.
        activity.heroes().single().performLongClick()
        settleLayout(activity)
        activity.pictures()
        assertTrue(activity.heroes().single().findViewById<View>(R.id.selectedCheck).isVisible)
        assertTrue(activity.findViewById<View>(R.id.recyclerView).paddingLeft > 0)
        shoot("library-light-selected", activity.window)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-night-xhdpi")
    fun theLibraryWithALargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        showLibrary("library-font-200")
    }

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-night-xxhdpi")
    fun theLibraryOnASmallPhone() {
        showLibrary("library-360")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-hdpi")
    fun theLibraryOnATablet() {
        showLibrary("library-tablet", listOf(0, 1, 2, 4, 5))
    }

    @Test
    @Config(qualifiers = TABLET_UP)
    fun theLibraryOnATabletUpright() {
        showLibrary("library-tablet-up", listOf(0, 1, 2, 4, 5))
    }

    /** Without a picture the big one is a cover from the name; with one, the most recent film that has it. */
    @Test
    fun aFilmWithoutAPictureMakesRoomForOneThatHasOne() {
        val activity = library()
        assertTrue(activity.heroes().single().findViewById<ImageView>(R.id.thumbnail).drawable is
            me.zhanghai.android.files.design.TitleCoverDrawable)
        shoot("library-no-picture", activity.window)
        fun hero() = activity.heroes().single().findViewById<TextView>(R.id.title).text.toString()
        assertEquals("Sommer am See", hero())
        val sintel = activity.library!!.videos.first { it.title.startsWith("Sintel") }
        activity.withoutPicture -= VideoShelves.watchedKey(sintel)
        activity.render()
        activity.findViewById<RecyclerView>(R.id.recyclerView).let {
            it.measure(View.MeasureSpec.makeMeasureSpec(it.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(it.height, View.MeasureSpec.EXACTLY))
            it.layout(0, 0, it.width, it.height)
        }
        assertEquals(sintel.title, hero())
        // It has none either, as the look at the file shows: back to the first.
        waitFor("the first film again") { settleLayout(activity); activity.heroes().singleOrNull() != null && hero() == "Sommer am See" }
    }

    /** The Sound sheet: the curve comes with the equalizer, a preset switches it on with one tap, and there are no units. */
    @Test
    fun theSoundSheetInPlainWords() {
        val activity = player()
        activity.moreMenu.performIdentifierAction(R.id.actionSound, 0)
        shadowOf(Looper.getMainLooper()).idle()
        val sheet = activity.supportFragmentManager.fragments.last().requireView()
        val curve = sheet.findViewById<View>(R.id.equalizerCurve)
        assertFalse(curve.isShown)
        val presets = sheet.findViewById<ViewGroup>(R.id.presets)
        val bass = activity.getString(R.string.audio_preset_bass)
        presets.tree().filterIsInstance<TextView>().first { it.text.toString() == bass }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.videoSound!!.settings.klang.equalizerEnabled)
        assertEquals(View.VISIBLE, curve.visibility)
        val words = sheet.tree().filterIsInstance<TextView>().map { it.text.toString() }.toList()
        assertEquals(emptyList<String>(), words.filter { Regex("\\bLUF?S?\\b|\\bms\\b|\\bdB\\b").containsMatchIn(it) })
    }

    /** A few films to go on with: small cards under the wide one, and the edge of the next one shows. */
    @Test
    fun severalStartedFilms() {
        val activity = library()
        val films = activity.library!!.videos
        activity.continueCards = films.take(5).mapIndexed { index, film -> ContinueCard(film, 120_000L + index * 60_000, null, 9L - index) }
        activity.render()
        settleLayout(activity)
        activity.pictures()
        shoot("library-several", activity.window)
        val look = me.zhanghai.android.files.viewer.video.library.VideoLibraryLook(
            activity, me.zhanghai.android.files.databinding.VideoLauncherActivityBinding.inflate(activity.layoutInflater)
        )
        val density = activity.resources.displayMetrics.density
        val screen = (411 * density).toInt()
        val side = (21 * density).toInt()
        val gap = (13 * density).toInt()
        // All fit: they fill the row. One more than fits: it looks in by 56 dp.
        assertEquals(screen - 2 * side, look.shelfCardWidth(screen, side, 1, small = false))
        assertEquals(screen - 2 * side, 2 * look.shelfCardWidth(screen, side, 2, small = true) + gap, 2)
        val card = look.shelfCardWidth(screen, side, 4, small = true)
        assertEquals((56 * density).toInt(), screen - side - 2 * (card + gap), 3)
    }

    /** The heading of a shelf that shows only a part of it opens all of it; back returns. */
    @Test
    fun aShelfOpensAsAPage() {
        val activity = library()
        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
        list.layoutParams = list.layoutParams.apply { height = 9_000 }
        activity.window.decorView.let { decor ->
            list.measure(View.MeasureSpec.makeMeasureSpec(decor.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(9_000, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, decor.width, 9_000)
        }
        val name = activity.getString(R.string.video_library_recent)
        list.tree().filterIsInstance<TextView>().first { it.text.toString() == name }.performClick()
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertEquals(name, toolbar.title)
        assertEquals(activity.library!!.videos.size, list.adapter!!.itemCount)
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(activity.getString(R.string.launcher_video_label), toolbar.title)
        assertFalse(activity.isFinishing)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("$actual instead of $expected", kotlin.math.abs(expected - actual) <= tolerance)

    @Test
    fun anEmptyLibrary() {
        val controller = Robolectric.buildActivity(VideoLauncherActivity::class.java).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the empty text") { activity.findViewById<View>(R.id.emptyGroup).isShown }
        settleLayout(activity)
        shoot("library-empty", activity.window)
    }

    @Test
    @Config(qualifiers = PHONE_LIGHT)
    fun theClassicLibraryInTheLight() {
        Settings.DESIGN.putValue("classic")
        val activity = library()
        activity.pictures()
        shoot("library-classic-light", activity.window)
    }

    @Test
    fun theClassicLibraryKeepsItsShelf() {
        Settings.DESIGN.putValue("classic")
        val activity = library()
        assertEquals(0, activity.heroes().size)
        val texts = activity.findViewById<RecyclerView>(R.id.recyclerView).tree().filterIsInstance<TextView>().map { it.text.toString() }
        assertTrue(activity.getString(R.string.video_library_continue) in texts)
        assertTrue(activity.findViewById<View>(R.id.toolbar).tree().none { it.background is RoundButtonDrawable })
        activity.pictures()
        shoot("library-classic", activity.window)
    }

    // ---- The player ----

    private fun player(): VideoPlayerActivity {
        val folder = temp.newFolder()
        val paths = listOf("Sommer am See.mp4", "Sintel.mp4").map { Paths.get(File(folder, it).apply { createNewFile() }.path) }
        val intent = Intent(RuntimeEnvironment.getApplication(), VideoPlayerActivity::class.java)
        VideoPlayerActivity.putExtras(intent, paths, 0)
        val controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the player") { activity.findViewById<PlayerView>(R.id.playerView).player != null }
        settleLayout(activity)
        return activity
    }

    /** A picture where the film would be, and its colours for the backdrop and the sheets. */
    private fun VideoPlayerActivity.film(photo: String = "beach.jpg", fill: Boolean = false, tall: Boolean = false): Bitmap? {
        // The error of the empty test file is not what this looks at.
        findViewById<View>(R.id.errorPanel).isVisible = false
        findViewById<View>(R.id.centerControls).isVisible = true
        val picture = photo(photo) ?: return null
        val root = findViewById<ViewGroup>(R.id.root)
        val w = if (tall) 720 else 1280
        val h = if (tall) 1280 else 720
        val film = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { target ->
            val scale = maxOf(w.toFloat() / picture.width, h.toFloat() / picture.height)
            Canvas(target).apply { translate((w - picture.width * scale) / 2, (h - picture.height * scale) / 2); scale(scale, scale) }
                .drawBitmap(picture, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        root.addView(ImageView(this).apply {
            setImageBitmap(film)
            scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        }, root.indexOfChild(findViewById(R.id.playerView)) + 1, FrameLayout.LayoutParams(-1, -1))
        findViewById<PlayerView>(R.id.playerView).visibility = View.INVISIBLE
        findViewById<TextView>(R.id.elapsed).text = "25:00"
        findViewById<TextView>(R.id.duration).text = "−23:14"
        findViewById<com.google.android.material.slider.Slider>(R.id.seekBar).value = 520f
        look?.showShape(w.toFloat() / h)
        settleLayout(this)
        findViewById<View>(R.id.centerControls).isVisible = true
        findViewById<View>(R.id.errorPanel).isVisible = false
        return film
    }

    private fun showPlayer(name: String, photo: String = "beach.jpg"): VideoPlayerActivity {
        val activity = player()
        activity.film(photo)
        assertNotNull(activity.look)
        val controls = activity.findViewById<ViewGroup>(R.id.controls)
        val problems = layoutProblems(controls).filterNot { "shortened with an ellipsis" in it }
        shoot(name, activity.window)
        assertEquals(emptyList<String>(), problems)
        // The end-to-end scripts tap the bar between the two times, at their height.
        val elapsed = activity.findViewById<View>(R.id.elapsed)
        val seekBar = activity.findViewById<View>(R.id.seekBar)
        assertTrue((elapsed.top + elapsed.bottom) / 2 in seekBar.top..seekBar.bottom)
        assertTrue(activity.findViewById<View>(R.id.duration).left - elapsed.right > seekBar.width / 2)
        val density = activity.resources.displayMetrics.density
        for (id in CONTROLS) {
            // A tablet has no button to turn itself.
            val view = activity.findViewById<View?>(id) ?: continue
            if (!view.isVisible) continue
            assertTrue("${activity.resources.getResourceEntryName(id)} ${view.width}x${view.height}",
                view.width >= 48 * density - 1 && view.height >= 48 * density - 1)
        }
        // ToolbarGeometryTest checks the combined ink of each icon and word. Check the words alone too.
        val tools = mutableListOf(R.id.speed, R.id.resize, R.id.repeat, R.id.lock)
        if (activity.resources.configuration.smallestScreenWidthDp < 600) tools.add(R.id.rotate)
        val labels = tools.map {
            (activity.findViewById<View>(it).parent as ViewGroup).getChildAt(1) as TextView
        }
        fun top(label: TextView) = IntArray(2).also(label::getLocationInWindow)[1].toFloat()
        assertEquals(1, labels.map { it.textSize }.distinct().size)
        for (line in listOf(labels.map { top(it) + it.height / 2f }, labels.map { top(it) + it.baseline })) {
            assertTrue(line.toString(), line.max() - line.min() <= density)
        }
        return activity
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-port-night-xhdpi")
    fun snapshotDark() = snapshotPictures("dunkel")

    @Test
    @Config(qualifiers = "de-w360dp-h780dp-port-notnight-xhdpi")
    fun snapshotLight() = snapshotPictures("hell")

    @Test
    @Config(qualifiers = "de-w640dp-h320dp-land-night-xhdpi")
    fun snapshotAcross() = snapshotPictures("quer", short = true)

    private fun snapshotPictures(mode: String, short: Boolean = false) {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            val activity = seekPlayer()
            val player = activity.findViewById<PlayerView>(R.id.playerView).player!!
            waitFor("paused") { player.playbackState == androidx.media3.common.Player.STATE_READY }
            val frame = activity.film() ?: Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
            val controls = activity.findViewById<ViewGroup>(R.id.controls)
            val pro = activity.seekPro!!
            val ui = pro.snapshotUi
            player.seekTo(23000)
            waitFor("seek finished") { player.playbackState == androidx.media3.common.Player.STATE_READY }
            // The test source is audio-only. Supply the frame size after preparation and refresh as on PiP exit.
            ReflectionHelpers.setField(player, "videoSize", VideoSize(1280, 720))
            pro.setPip(false)
            activity.findViewById<Toolbar>(R.id.toolbar).title = "Urlaub"
            settleLayout(activity)
            val name = "standbild-$design-$mode"
            fun checkClear() {
                controls.viewTreeObserver.dispatchOnPreDraw()
                if (!short) assertTrue("$name ${ui.button.visibility} y=${ui.button.y} h=${ui.button.height} " +
                    "state=${player.playbackState} play=${player.playWhenReady} size=${player.videoSize.width} " +
                    "centre=${activity.findViewById<View>(R.id.centerControls).y} " +
                    "bar=${activity.findViewById<View>(R.id.bottomBar).y}", ui.button.isShown)
                if (ui.button.isShown) {
                    assertTrue(ui.button.y > activity.findViewById<View>(R.id.toolbar).bottom)
                    assertTrue(ui.button.y + ui.button.height < activity.findViewById<View>(R.id.centerControls).y)
                    assertTrue(ui.button.compoundDrawablesRelative[0] != null)
                    assertEquals(activity.getString(R.string.video_seek_snapshot), ui.button.text.toString())
                }
            }
            shoot("$name-pause", activity.window)
            checkClear()
            controls.isVisible = false
            assertFalse(ui.button.isShown)
            controls.isVisible = true
            val menu = activity.moreMenu
            val step = (0 until menu.size()).map(menu::getItem).first {
                it.title.toString() == activity.getString(R.string.video_seek_frame_mode)
            }
            menu.performIdentifierAction(step.itemId, 0)
            settleLayout(activity)
            checkClear()
            shoot("$name-einzelbild", activity.window)
            activity.onBackPressedDispatcher.onBackPressed()
            val uri = android.net.Uri.parse("content://media/external_primary/images/media/17")
            ui.show(me.zhanghai.android.files.viewer.video.seek.SavedFrame(uri), frame)
            settleLayout(activity)
            shoot("$name-vorschau", activity.window)
            assertFalse(ui.button.isShown)
            assertTrue(ui.preview.isShown)
            assertTrue(name, ui.preview.y + ui.preview.height <= activity.findViewById<View>(R.id.centerControls).y)
            assertEquals(emptyList<String>(), layoutProblems(ui.preview))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))
            assertFalse(ui.showing)
            pro.setCasting(true)
            assertFalse(menu.findItem(R.id.actionVideoSnapshot).isVisible)
            assertFalse(ui.button.isShown)
            pro.setCasting(false)
            pro.setPip(true)
            assertFalse(ui.button.isShown)
            pro.setPip(false)
            if (shots != null) {
                activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionMore, 0)
                val more = dialog()
                val sheet = more.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)
                val label = sheet.tree().filterIsInstance<TextView>().first {
                    it.text.toString() == activity.getString(R.string.video_seek_snapshot)
                }
                label.requestRectangleOnScreen(android.graphics.Rect(0, 0, label.width,
                    label.height + sheet.height / 3), true)
                shoot("$name-datei", activity.window, more)
                more.dismiss()
            }
        }
    }

    @Test
    fun seekUpright() = seekPictures("hoch")

    @Test
    @Config(qualifiers = "de-w891dp-h411dp-land-night-xxhdpi")
    fun seekAcross() = seekPictures("quer")

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-hdpi")
    fun seekOnTabletFromRightToLeft() = seekPictures("tablet-rtl")

    @Test
    @Config(sdk = [35], qualifiers = "de-w384dp-h853dp-night-450dpi")
    fun seekAfterLayoutDrawsTheRingOnTheTrackAsControlsAppear() {
        val activity = seekPlayer()
        val frame = activity.film(tall = true)
        val bar = activity.findViewById<PlayerSeekSlider>(R.id.seekBar)
        val controls = ReflectionHelpers.getField<VideoControls>(activity, "controls")
        val gestures = ReflectionHelpers.getField<VideoControls.GestureHandler>(activity, "gestureHandler")
        showSystemBars(activity)
        settleLayout(activity)
        controls.setShown(false)
        settleLayout(activity)
        assertFalse(bar.isShown)
        // The player can attach after the bar has already been laid out. No second layout before the first draw.
        val pro = activity.seekPro!!
        val accent = activity.videoTone.light
        ReflectionHelpers.setField(pro, "marks", SeekBarMarks(bar, accent))
        // Give the silent test source a portrait size and a local file whose frame is still outstanding.
        val player = activity.findViewById<PlayerView>(R.id.playerView).player!!
        ReflectionHelpers.setField(player, "videoSize", VideoSize(1080, 1920))
        ReflectionHelpers.getField<SeekThumbnails>(pro, "thumbnails").setSource(temp.newFile().path)
        gestures.begin(VideoGestures.Mode.SEEK)
        showSystemBars(activity)
        gestures.update(VideoGestures.Mode.SEEK, activity.findViewById<View>(R.id.root).width / 5f, 0f)
        assertTrue(bar.isShown)
        val image = Bitmap.createBitmap(bar.width, bar.height, Bitmap.Config.ARGB_8888)
        bar.draw(Canvas(image))
        val x = bar.trackSidePadding + bar.trackWidth / 2
        val ring = (0 until bar.height).filter { image.getPixel(x, it) == accent }
        val track = (0 until bar.height).filter { Color.alpha(image.getPixel(x + bar.trackWidth / 4, it)) > 0 }
        assertTrue(ring.isNotEmpty() && track.isNotEmpty())
        assertEquals((track.first() + track.last()) / 2f, (ring.first() + ring.last()) / 2f, 1f)
        settleLayout(activity)
        val time = ReflectionHelpers.getField<TextView>(pro, "previewTime")
        fun top(view: View) = IntArray(2).also(view::getLocationInWindow)[1]
        assertTrue(top(time) + time.height < top(bar) + ring.first())
        assertTrue(pro.previewImage.isShown)
        shoot("spulen-s21-platzhalter", activity.window)
        val placeholderTop = top(pro.preview)
        if (frame != null) {
            pro.showFrame(frame)
            settleLayout(activity)
            shoot("spulen-s21-vorschau", activity.window)
            assertEquals(placeholderTop, top(pro.preview))
        }
        gestures.end(VideoGestures.Mode.SEEK, 0f, 0f)
    }

    private fun seekPlayer(): VideoPlayerActivity {
        val activity = player()
        val player = activity.findViewById<PlayerView>(R.id.playerView).player as ExoPlayer
        player.pause()
        player.setMediaSource(SilenceMediaSource(60_000_000))
        player.prepare()
        waitFor("duration") { player.duration == 60_000L }
        return activity
    }

    private fun seekPictures(name: String) {
        val activity = seekPlayer()
        val player = activity.findViewById<PlayerView>(R.id.playerView).player!!
        val frame = activity.film(tall = name == "hoch")
        player.seekTo(30_000)
        settleLayout(activity)
        val bar = activity.findViewById<PlayerSeekSlider>(R.id.seekBar)
        val elapsed = activity.findViewById<TextView>(R.id.elapsed)
        val remaining = activity.findViewById<TextView>(R.id.duration)
        val rtl = name == "tablet-rtl"
        if (rtl) {
            activity.findViewById<View>(R.id.root).layoutDirection = View.LAYOUT_DIRECTION_RTL
            settleLayout(activity)
            assertEquals(View.LAYOUT_DIRECTION_RTL, bar.layoutDirection)
        }
        val gestures = ReflectionHelpers.getField<VideoControls.GestureHandler>(activity, "gestureHandler")
        val controls = ReflectionHelpers.getField<VideoControls>(activity, "controls")
        controls.setShown(false)
        settleLayout(activity)
        val pro = activity.seekPro!!
        for ((seconds, label) in listOf(45 to "vor", 15 to "zurueck", 0 to "links", 60 to "rechts")) {
            val physical = if (rtl) 60 - seconds else seconds
            val dx = activity.findViewById<View>(R.id.root).width * (physical - 30) / 150f
            gestures.begin(VideoGestures.Mode.SEEK)
            gestures.update(VideoGestures.Mode.SEEK, dx, 0f)
            if (frame != null) pro.showFrame(frame)
            settleLayout(activity)
            val shot = if (physical == 0) "links" else if (physical == 60) "rechts" else label
            shoot("spulen-$name-$shot", activity.window)
            assertTrue(bar.isShown)
            assertEquals(remaining.text.length, remaining.layout.getLineVisibleEnd(0))
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_NONE, activity.findViewById<View>(R.id.hint).accessibilityLiveRegion)
            assertEquals(500f, bar.value, 0.1f)
            if (frame != null) {
                val card = pro.preview
                val edge = IntArray(2).also(bar::getLocationInWindow)[0]
                val center = edge + bar.trackSidePadding + bar.trackWidth * physical / 60f
                val x = IntArray(2).also(card::getLocationInWindow)[0]
                assertTrue(x >= edge && x + card.width <= edge + bar.width)
                if (seconds in 1..59) assertEquals(center, x + card.width / 2f, 1f)
            }
            assertEquals("%02d:%02d".format(seconds / 60, seconds % 60), elapsed.text.toString())
            assertEquals("−%02d:%02d".format((60 - seconds) / 60, (60 - seconds) % 60), remaining.text.toString())
            gestures.end(VideoGestures.Mode.SEEK, 0f, 0f)
            assertEquals("00:30", elapsed.text.toString())
            assertFalse(pro.preview.isVisible)
        }
        fun touch(action: Int) {
            val x = bar.trackSidePadding + bar.trackWidth * (if (rtl) 0.25f else 0.75f)
            val event = MotionEvent.obtain(0, 0, action, x, bar.height / 2f, 0)
            bar.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PlayerSeekSlider.HOLD_MS + 10))
        if (frame != null) pro.showFrame(frame)
        settleLayout(activity)
        shoot("spulen-$name-leiste", activity.window)
        assertEquals(bar.thumbHeight, bar.thumbWidth)
        assertEquals("−00:15", remaining.text.toString())
        touch(MotionEvent.ACTION_CANCEL)
        assertFalse(pro.preview.isVisible)
        assertEquals(30_000L, player.currentPosition)
        assertEquals(500f, bar.value, 0.1f)
    }

    @Test
    fun thePlayerUpright() {
        val activity = showPlayer("player")
        val look = activity.look!!
        // The seek line stands right under the film, not at the lower edge.
        val density = activity.resources.displayMetrics.density
        val root = activity.findViewById<View>(R.id.root)
        val filmBottom = (root.height + root.width * 9 / 16) / 2
        assertEquals((5 * density).toInt(), activity.findViewById<View>(R.id.bottomBar).top - filmBottom, 3)
        // There is room for the buttons too: they leave the film free.
        val pause = activity.findViewById<View>(R.id.playPause)
        val place = IntArray(2).also(pause::getLocationInWindow)
        assertTrue(place[1] > filmBottom && place[1] + pause.height < root.height)
        // Previous and next stay when an error or the end takes the middle.
        activity.findViewById<View>(R.id.centerControls).visibility = View.INVISIBLE
        assertTrue(activity.findViewById<View>(R.id.previous).isShown && activity.findViewById<View>(R.id.next).isShown)
        activity.findViewById<View>(R.id.centerControls).visibility = View.VISIBLE
        // Every tool says its name.
        val names = activity.findViewById<View>(R.id.bottomBar).tree().filterIsInstance<TextView>().map { it.text.toString() }.toList()
        for (name in listOf(R.string.video_player_speed, R.string.video_player_resize, R.string.video_player_repeat, R.string.video_look_lock)) {
            assertTrue(activity.getString(name) in names)
        }
        val hint = activity.findViewById<TextView>(R.id.hint)
        activity.findViewById<View>(R.id.controls).isVisible = false
        hint.text = activity.getString(R.string.video_player_brightness_format, 64)
        look.hint(hint.text.toString(), 0.64f, R.drawable.settings_video_brightness_icon_white_24dp)
        hint.isVisible = true
        settleLayout(activity)
        shoot("player-brightness", activity.window)
        // The value fades out as it is; the next word has neither line nor symbol.
        val bubble = hint.background as LevelBubbleDrawable
        look.hint(hint.text.toString(), null, 0)
        assertEquals(0.64f, bubble.level)
        look.hint("+10 s", null, 0)
        assertNull(bubble.level)
        assertNull(hint.compoundDrawablesRelative[0])
    }

    /** The device may be light; the player is dark all the same. */
    @Test
    @Config(qualifiers = "de-w360dp-h740dp-notnight-xxhdpi")
    fun thePlayerOnASmallLightPhone() {
        val activity = showPlayer("player-360-light", "cliffs.jpg")
        activity.findViewById<View>(R.id.centerControls).isVisible = false
        activity.findViewById<View>(R.id.endPanel).isVisible = true
        activity.findViewById<View>(R.id.endNext).isVisible = true
        activity.findViewById<View>(R.id.resumePill).isVisible = true
        activity.findViewById<TextView>(R.id.resumePill).text = activity.getString(R.string.video_player_resume_format, "12:07")
        settleLayout(activity)
        shoot("player-end", activity.window)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-night-xhdpi")
    fun thePlayerWithALargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        showPlayer("player-font-200")
    }

    @Test
    @Config(qualifiers = "de-w891dp-h411dp-land-night-xxhdpi")
    fun thePlayerAcross() {
        val activity = showPlayer("player-land")
        // The seek line lies at the lower edge, over the film.
        val bar = activity.findViewById<View>(R.id.bottomBar)
        assertEquals(0, (bar.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin)
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-hdpi")
    fun thePlayerOnATablet() {
        showPlayer("player-tablet")
    }

    @Test
    @Config(qualifiers = TABLET_UP)
    fun thePlayerOnATabletUpright() {
        val activity = showPlayer("player-tablet-up")
        // Under the film the tools stand below the buttons that move it, not on them.
        fun View.place() = android.graphics.Rect().also { getGlobalVisibleRect(it) }
        assertTrue(activity.findViewById<View>(R.id.speed).place().top >= activity.findViewById<View>(R.id.playPause).place().bottom)
    }

    /** In the player's own theme the panel's seek bar found no wave and the screen crashed, in both designs. */
    @Test
    fun theFilmOnATv() {
        val activity = player()
        activity.castController.showPanel()
        settleLayout(activity)
        assertTrue(activity.findViewById<View>(R.id.castPlayPause).background is RoundButtonDrawable)
        shoot("player-cast", activity.window)
        Settings.DESIGN.putValue("classic")
        val classic = player()
        classic.castController.showPanel()
        assertFalse(classic.findViewById<View>(R.id.castPlayPause).background is RoundButtonDrawable)
    }

    @Test
    fun theClassicPlayerIsUntouched() {
        Settings.DESIGN.putValue("classic")
        val activity = player()
        assertNull(activity.look)
        assertTrue(activity.findViewById<View>(R.id.controls).tree().none { it.background is RoundButtonDrawable })
        assertEquals(activity.findViewById<View>(R.id.elapsed).parent, activity.findViewById<View>(R.id.seekBar).parent)
        activity.film()
        shoot("player-classic", activity.window)
        activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionMore, 0)
        shoot("sheet-more-classic", activity.window, dialog())
    }

    // ---- The sheets ----

    private fun dialog(): Dialog {
        // In steps, so that the sheet's spring sees its frames.
        repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30)) }
        return ShadowDialog.getLatestDialog()!!.also {
            // The spring of a second sheet in one test run gets no frames here: where it lands is what counts.
            val sheet = it.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return@also
            sheet.translationY = 0f
            (sheet.parent as ViewGroup).overlay.clear()
        }
    }

    private fun showSheets(suffix: String) {
        val activity = player()
        activity.film()
        for ((name, id) in listOf(
            "sound" to R.id.actionSound, "subtitles" to R.id.actionSubtitles, "picture" to R.id.actionPictureAdjust,
            "speed" to R.id.actionSpeed, "timer" to R.id.actionSleepTimer, "tracks" to R.id.actionAudioTrack
        )) {
            activity.moreMenu.performIdentifierAction(id, 0)
            val dialog = dialog()
            val sheet = dialog.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)
            shoot("sheet-$name$suffix", activity.window, dialog)
            val cards = sheet.tree().filterIsInstance<com.google.android.material.card.MaterialCardView>().toList()
            // The empty test film has no sound track, so that sheet has no card.
            assertTrue(name, (cards.isNotEmpty() || name == "tracks") && cards.all { it.background is android.graphics.drawable.GradientDrawable })
            // The player is dark on a light phone as well: a card in the phone's colours would be white under white words.
            assertEquals(name, emptyList<String>(), cards.map { (it.background as android.graphics.drawable.GradientDrawable).color!!.defaultColor }
                .filter { it != activity.videoRaised }.map { "%08X".format(it) })
            assertEquals(name, emptyList<String>(), sheet.tree().filter { it.context.isDarkScreen != activity.isDarkScreen && it !== sheet }
                .map { it.javaClass.simpleName }.distinct().toList())
            activity.supportFragmentManager.fragments.forEach { (it as? androidx.fragment.app.DialogFragment)?.dismissAllowingStateLoss() }
            dialog.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun theSheetsOverAFilm() = showSheets("")

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-notnight-xhdpi")
    fun theSheetsOnASmallLightPhone() = showSheets("-360")

    private fun showMore(name: String) {
        val activity = player()
        activity.film()
        activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionMore, 0)
        val dialog = dialog()
        val sheet = dialog.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet)
        shoot(name, activity.window, dialog)
        assertEquals(emptyList<String>(), layoutProblems(sheet).filterNot { "cut off" in it })
        // Every entry of the menu has its tile.
        val texts = sheet.tree().filterIsInstance<TextView>().map { it.text.toString() }.toSet()
        val menu = activity.moreMenu
        val items = (0 until menu.size()).map { menu.getItem(it) }.filter { it.isVisible }
        assertEquals(emptyList<String>(), items.map { it.title.toString() }.filterNot { it in texts })
        // A tile does what the entry does.
        val speed = menu.findItem(R.id.actionSpeed).title.toString()
        var tile: View = sheet.tree().filterIsInstance<TextView>().first { it.text.toString() == speed }
        while (!tile.isClickable) tile = tile.parent as View
        tile.performClick()
        assertFalse(dialog.isShowing)
        assertTrue(dialog().isShowing)
    }

    @Test
    fun moreAsTiles() = showMore("sheet-more")

    @Test
    fun backInASheetFromMoreLeadsToMoreAndThenToTheFilm() {
        val activity = player()
        activity.film()
        val menu = activity.moreMenu
        fun title() = dialog().findViewById<TextView>(R.id.sheetTitle)?.text?.toString()
        fun open(id: Int) {
            activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionMore, 0)
            var tile: View = dialog().window!!.decorView.tree().filterIsInstance<TextView>()
                .first { it.text.toString() == menu.findItem(id).title.toString() }
            while (!tile.isClickable) tile = tile.parent as View
            tile.performClick()
            shadowOf(Looper.getMainLooper()).idle()
        }
        fun back() {
            (dialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed()
            shadowOf(Looper.getMainLooper()).idle()
        }
        val more = activity.getString(R.string.video_more_title)
        for (id in listOf(R.id.actionSpeed, R.id.actionSound, R.id.actionSubtitles)) {
            open(id)
            assertNotEquals(more, title())
            back()
            assertEquals(more, title())
            assertTrue(dialog().isShowing)
            back()
            assertFalse(dialog().isShowing)
        }
        // Opened by its own button, it has nothing behind it.
        menu.performIdentifierAction(R.id.actionSpeed, 0)
        back()
        assertFalse(dialog().isShowing)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-night-xhdpi")
    fun moreAsTilesWithALargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        showMore("sheet-more-font-200")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w1280dp-h800dp-land-night-hdpi")
    fun moreAsTilesOnATablet() = showMore("sheet-more-tablet")

    /** From the library, in the light, there is no film to take colours from. */
    @Test
    @Config(qualifiers = PHONE_LIGHT)
    fun theVideoInfoInTheLight() {
        val activity = library()
        activity.pictures()
        activity.showVideoInfo(
            VideoInfo("Sommer am See", "Sommer am See.mp4", 2_894_000, size = 812_000_000, folder = "/storage/emulated/0/DCIM"), null
        )
        shoot("sheet-info-light", activity.window, dialog())
    }

    @Test
    fun whiteReadsOnTheGlassOverAWhiteFilm() {
        val white = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        val context = RuntimeEnvironment.getApplication().let { androidx.appcompat.view.ContextThemeWrapper(it, R.style.Theme_MaterialFiles_Immersive) }
        val glass = filmGlass(context, 20f).apply { setBounds(0, 0, 200, 200) }
        glass.draw(Canvas(white))
        for (y in listOf(20, 100, 180)) {
            val ratio = androidx.core.graphics.ColorUtils.calculateContrast(-1, white.getPixel(100, y) or 0xFF000000.toInt())
            assertTrue("at $y: $ratio", ratio >= 4.5)
        }
        // The title over the edge's veil, below a status bar of 24 to 40 dp.
        val density = context.resources.displayMetrics.density
        val screen = Bitmap.createBitmap(200, (800 * density).toInt(), Bitmap.Config.ARGB_8888).apply { eraseColor(-1) }
        androidx.core.content.ContextCompat.getDrawable(context, R.drawable.video_look_scrim)!!
            .apply { setBounds(0, 0, 200, screen.height) }.draw(Canvas(screen))
        for (dp in listOf(56, 72, 800 - 75, 800 - 123)) {
            val ratio = androidx.core.graphics.ColorUtils.calculateContrast(-1, screen.getPixel(100, (dp * density).toInt()) or 0xFF000000.toInt())
            assertTrue("title or time at $dp dp: $ratio", ratio >= 4.5)
        }
    }

    // ---- Pictures ----

    private fun photo(name: String): Bitmap? =
        File("../utils/store-images/art/photos/$name").takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    /** The test's MediaStore has no films, so the cards get photographs. */
    private fun Activity.pictures() {
        if (shots == null) return
        val names = mapOf(
            "Sommer" to "beach.jpg", "Sintel" to "bridge.jpg", "Tears" to "tram.jpg", "Big" to "cliffs.jpg", "Cosmos" to "alley.jpg",
            "Spring" to "rooftops.jpg"
        )
        for (view in findViewById<View>(R.id.recyclerView).tree().filter { it.id == R.id.thumbnail }.toList()) {
            var card = view
            while (card.findViewById<View?>(R.id.title) == null) card = card.parent as View
            val title = card.findViewById<TextView>(R.id.title).text.toString()
            (view as ImageView).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                imageTintList = null
                setImageBitmap(photo(names.entries.firstOrNull { title.startsWith(it.key) }?.value ?: continue))
            }
        }
        settleLayout(this)
    }

    private fun shoot(name: String, window: Window, dialog: Dialog? = null) {
        val folder = shots ?: return
        val shot = copy(window)
        dialog?.window?.let {
            val canvas = Canvas(shot)
            canvas.drawColor(0x99000000.toInt())
            it.setBackgroundDrawable(ColorDrawable(0))
            canvas.drawBitmap(copy(it), 0f, 0f, null)
        }
        File(folder, "video-$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun copy(window: Window): Bitmap {
        val decor = window.decorView
        val shot = Bitmap.createBitmap(maxOf(1, decor.width), maxOf(1, decor.height), Bitmap.Config.ARGB_8888)
        PixelCopy.request(window, shot, {}, Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
        return shot
    }

    private companion object {
        val shots = System.getenv("ORDO_SHOTS")?.let(::File)?.takeIf { it.isDirectory }
        val CONTROLS = listOf(
            R.id.playPause, R.id.rewind, R.id.forward, R.id.speed, R.id.resize, R.id.repeat, R.id.lock, R.id.rotate, R.id.previous,
            R.id.next, R.id.elapsed, R.id.seekBar
        )
    }
}

private const val PHONE_DARK = "de-w411dp-h891dp-night-xxhdpi"
private const val PHONE_LIGHT = "de-w411dp-h891dp-notnight-xxhdpi"
const val TABLET_UP = "de-sw800dp-w800dp-h1280dp-port-night-hdpi"
