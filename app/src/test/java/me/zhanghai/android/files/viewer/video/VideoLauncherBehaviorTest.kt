/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.AppOpsManager
import android.content.Intent
import android.os.Looper
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.net.URI
import java.text.Collator
import java.time.Duration
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.player.AudioQueueRequests
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.tapAction
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.library.ContinueCard
import me.zhanghai.android.files.viewer.video.library.VideoShelves
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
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

/** Video-library cards, shelves, selection and playback, using the screen's real private adapter. */
@RunWith(RobolectricTestRunner::class)
class VideoLauncherBehaviorTest {
    private lateinit var controller: ActivityController<VideoLauncherActivity>
    private lateinit var activity: VideoLauncherActivity
    private lateinit var oldView: String
    private var oldContinue = true
    private var oldCameraNames = true
    private lateinit var oldBookmarks: List<BookmarkDirectory>

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        oldView = Settings.VIDEO_VIEW.valueCompat
        oldContinue = Settings.VIDEO_SHOW_CONTINUE.valueCompat
        oldCameraNames = Settings.VIDEO_CAMERA_NAMES.valueCompat
        oldBookmarks = Settings.BOOKMARK_DIRECTORIES.valueCompat
        Settings.VIDEO_VIEW.putValue("grid")
        Settings.VIDEO_SHOW_CONTINUE.putValue(true)
        Settings.VIDEO_CAMERA_NAMES.putValue(false)
        ShadowEnvironment.addExternalDir("emulated")
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", context.applicationInfo.uid, context.packageName,
            AppOpsManager.MODE_ALLOWED
        )
        controller = Robolectric.buildActivity(VideoLauncherActivity::class.java).setup()
        activity = controller.get()
        waitFor("the initial library") { activity.library != null }
    }

    @After
    fun tearDown() {
        Settings.VIDEO_VIEW.putValue(oldView)
        Settings.VIDEO_SHOW_CONTINUE.putValue(oldContinue)
        Settings.VIDEO_CAMERA_NAMES.putValue(oldCameraNames)
        Settings.BOOKMARK_DIRECTORIES.putValue(oldBookmarks)
        runCatching { controller.pause().stop().destroy() }
    }

    private fun video(
        path: String, duration: Long = 3_600_000, size: Long = 100, added: Long = System.currentTimeMillis()
    ) = VideoItem(path, path.substringAfterLast('/').substringBeforeLast('.'), duration, size, added)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.yield()
        }
    }

    private fun install(
        videos: List<VideoItem>, positions: Map<String, Long> = emptyMap(), watched: Map<String, Long> = emptyMap(),
        cards: List<ContinueCard> = emptyList()
    ) {
        val collator = Collator.getInstance(Locale.US)
        activity.library = VideoLibrary(videos, true, collator)
        activity.shelves = VideoShelves(videos, collator)
        activity.positions = positions
        activity.watched = watched
        activity.continueCards = cards
        activity.render()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun renderedCards(): List<View> {
        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(12_000, View.MeasureSpec.EXACTLY)
        )
        list.layout(0, 0, 1080, 12_000)
        val result = mutableListOf<View>()
        fun collect(view: View) {
            if (view.isClickable && view.findViewById<TextView>(R.id.title) != null) result += view
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) collect(view.getChildAt(index))
            }
        }
        collect(list)
        return result
    }

    private fun card(title: String): View = renderedCards().first { view ->
        view.findViewById<TextView>(R.id.title)?.text?.toString() == title
    }

    private fun select(vararg titles: String) {
        titles.forEach { assertTrue(card(it).performLongClick()) }
    }

    private fun launchRequest(intent: Intent): AudioQueueRequests.Request =
        intent.extras!!.keySet().mapNotNull { key -> AudioQueueRequests.from(intent.getStringExtra(key)) }.single()

    @Test
    fun rotationRestoresTheSelectionAfterTheLibraryLoads() {
        val film = video("/storage/emulated/0/Movies/Only.mp4")
        install(listOf(film))
        select("Only")
        io.mockk.mockkStatic(::queryVideos)
        try {
            io.mockk.every { queryVideos(any()) } returns listOf(film)
            controller.recreate()
            activity = controller.get()
            waitFor("the restored library") { activity.library != null }
            val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
            assertTrue(toolbar.menu.findItem(R.id.actionInfoSelection).isVisible)
            assertTrue(toolbar.menu.findItem(R.id.actionShowInFolderSelection).isVisible)
        } finally {
            io.mockk.unmockkStatic(::queryVideos)
        }
    }

    @Test
    fun folderChipKeepsOnlyVideosStillShownAndUpdatesSelectionMenu() {
        val camera = video("/storage/emulated/0/Camera/Photo.mp4")
        val movie = video("/storage/emulated/0/Movies/Film.mp4")
        install(listOf(camera, movie))
        select("Photo", "Film")
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        val chips = activity.findViewById<ViewGroup>(R.id.folders)
        chips.findViewWithTag<View>(camera.folder).performClick()
        assertTrue(toolbar.menu.findItem(R.id.actionShowInFolderSelection).isVisible)
        assertEquals(activity.resources.getQuantityString(R.plurals.video_library_selected_format, 1, 1), toolbar.title)
        chips.findViewWithTag<View>(movie.folder).performClick()
        assertNotNull(toolbar.menu.findItem(R.id.actionSearch))
    }

    @Test
    fun cardsShowProgressWatchedAndUnwatchedStatesAndStartTheChosenFilm() {
        val fresh = video("/storage/emulated/0/Movies/Fresh.mp4", duration = 120_000)
        val inProgress = video("/storage/emulated/0/Movies/Started.mp4", duration = 120_000)
        val watched = video("/storage/emulated/0/Movies/Done.mp4", duration = 120_000)
        install(
            listOf(fresh, inProgress, watched),
            positions = mapOf(inProgress.path to 30_000),
            watched = mapOf(VideoShelves.watchedKey(watched) to 1L)
        )

        val freshCard = card("Fresh")
        val startedCard = card("Started")
        val watchedCard = card("Done")
        assertTrue(
            freshCard.contentDescription.toString()
                .contains(activity.getString(R.string.video_library_unwatched))
        )
        assertEquals(View.VISIBLE, startedCard.findViewById<View>(R.id.progress).visibility)
        assertTrue(startedCard.contentDescription.toString().contains(
            activity.getString(R.string.video_library_left_format, "1:30")
        ))
        assertTrue(
            watchedCard.contentDescription.toString()
                .contains(activity.getString(R.string.video_library_watched))
        )
        val watchedProgress = watchedCard
            .findViewById<com.google.android.material.progressindicator.LinearProgressIndicator>(R.id.progress)
        assertEquals(View.VISIBLE, watchedProgress.visibility)
        assertEquals(1000, watchedProgress.progress)

        startedCard.performClick()
        val intent = shadowOf(activity).nextStartedActivity
        assertNotNull(intent)
        assertEquals(VideoPlayerActivity::class.java.name, intent.component?.className)
        val request = launchRequest(intent)
        assertEquals("Started.mp4", request.paths[request.startIndex].fileName.toString())
    }

    @Test
    fun aLongPressSelectsACardAndBackLeavesSelectionBeforeLeavingTheScreen() {
        val film = video("/storage/emulated/0/Movies/Selected.mp4")
        install(listOf(film))
        assertTrue(card("Selected").performLongClick())

        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(toolbar.title.toString().contains("1"))
        assertNotNull(toolbar.menu.findItem(R.id.actionPlaySelection))
        assertTrue(toolbar.menu.findItem(R.id.actionInfoSelection).isVisible)
        assertTrue(toolbar.menu.findItem(R.id.actionShowInFolderSelection).isVisible)

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(activity.getString(R.string.launcher_video_label), toolbar.title)
        assertNotNull(toolbar.menu.findItem(R.id.actionSearch))
        assertFalse(activity.isFinishing)
    }

    @Test
    fun selectingHitsKeepsTheSearchAndLeavingTheSelectionReturnsToIt() {
        install(listOf("Urlaub am See", "Urlaub im Schnee", "Garten").map { video("/storage/emulated/0/Movies/$it.mp4") })
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        fun search() = toolbar.menu.findItem(R.id.actionSearch)
        fun titles() = renderedCards().map { it.findViewById<TextView>(R.id.title).text.toString() }.toSet()
        val hits = setOf("Urlaub am See", "Urlaub im Schnee")
        search().expandActionView()
        (search().actionView as SearchView).setQuery("Urlaub", false)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(hits, titles())

        select("Urlaub am See")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(hits, titles())
        card("Urlaub im Schnee").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(toolbar.title.toString(), toolbar.title.contains("2"))
        assertEquals(hits, titles())

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(search().isActionViewExpanded)
        assertEquals("Urlaub", (search().actionView as SearchView).query.toString())
        assertEquals(hits, titles())
        // The user's own way out of the search still ends it.
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(hits + "Garten", titles())
    }

    @Test
    fun seriesShelfShowsItsCountsAndOpensTheSeasonsPage() {
        val first = video("/storage/emulated/0/Series/Dark/Season 1/Dark.S01E01.mkv", added = 10)
        val second = video("/storage/emulated/0/Series/Dark/Season 1/Dark.S01E02.mkv", added = 20)
        val third = video("/storage/emulated/0/Series/Dark/Season 2/Dark.S02E01.mkv", added = 30)
        install(listOf(first, second, third), watched = mapOf(VideoShelves.watchedKey(first) to 1L))

        val series = card("Dark")
        assertEquals(
            activity.getString(
                R.string.video_library_series_info_format,
                activity.resources.getQuantityString(R.plurals.video_library_seasons_format, 2, 2),
                activity.resources.getQuantityString(R.plurals.video_library_episodes_format, 3, 3)
            ),
            series.findViewById<TextView>(R.id.info).text
        )
        assertEquals(View.VISIBLE, series.findViewById<View>(R.id.unwatchedDot).visibility)
        assertFalse(series.isLongClickable)
        series.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Dark", activity.findViewById<Toolbar>(R.id.toolbar).title)
        val titles = renderedCards().mapNotNull { it.findViewById<TextView>(R.id.title)?.text?.toString() }
        assertTrue(titles.containsAll(listOf("Dark.S01E01", "Dark.S01E02", "Dark.S02E01")))
        assertNotNull(activity.findViewById<Toolbar>(R.id.toolbar).navigationIcon)
    }

    @Test
    fun continueShelfDistinguishesAPlaceFromTheNextEpisode() {
        val first = video("/storage/emulated/0/Series/Dark/Season 1/Dark.S01E01.mkv")
        val second = video("/storage/emulated/0/Series/Dark/Season 1/Dark.S01E02.mkv")
        val shelves = VideoShelves(listOf(first, second), Collator.getInstance(Locale.US))
        val nextTag = shelves.episodeOf(second)!!
        install(
            listOf(first, second),
            cards = listOf(
                ContinueCard(first, 60_000, shelves.episodeOf(first), 2),
                ContinueCard(second, null, nextTag, 1)
            )
        )

        val place = card("Dark.S01E01")
        val next = card("Dark.S01E02")
        assertEquals(
            activity.getString(R.string.video_library_left_format, "59:00"),
            place.findViewById<TextView>(R.id.info).text
        )
        assertEquals(
            activity.getString(R.string.video_library_next_episode_format, 1, 2),
            next.findViewById<TextView>(R.id.info).text
        )
        assertTrue(next.contentDescription.toString().contains(
            activity.getString(R.string.video_library_next_episode_description_format, 1, 2)
        ))
    }

    @Test
    fun tappingAnAudioOnlyWebmInTheLibraryPlaysJustThatFileInMusic() {
        val song = video("/storage/emulated/0/Movies/Song.webm")
        val format = android.media.MediaFormat.createAudioFormat("audio/opus", 48000, 2)
        org.robolectric.shadows.ShadowMediaExtractor.addTrack(
            org.robolectric.shadows.util.DataSource.toDataSource(song.path), format, byteArrayOf()
        )
        install(listOf(song, video("/storage/emulated/0/Movies/Film.mp4")))
        card("Song").performClick()
        waitFor("the player") { shadowOf(activity).peekNextStartedActivity() != null }
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(me.zhanghai.android.files.viewer.audio.AudioPlayerActivity::class.java.name, intent.component?.className)
        assertEquals(listOf(Paths.get(song.path)), launchRequest(intent).paths)
    }

    @Test
    fun playSelectionStartsAtTheFirstSelectedVideoAndClosesSelectionMode() {
        val first = video("/storage/emulated/0/Movies/A.mp4", duration = 120_000, added = 0)
        val second = video("/storage/emulated/0/Movies/B.mp4", duration = 120_000, added = 0)
        install(listOf(first, second))
        select("A", "B")

        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(toolbar.menu.performIdentifierAction(R.id.actionPlaySelection, 0))
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(VideoPlayerActivity::class.java.name, started.component?.className)
        // Played like a playlist, so the repeat button offers off, all and one (#633).
        assertTrue(launchRequest(started).playlist)
        assertNotNull(toolbar.menu.findItem(R.id.actionSearch))
        assertFalse(activity.isFinishing)
    }

    @Test
    fun aSingleSelectedVideoKeepsTheSettingForTheEnd() {
        install(listOf(video("/storage/emulated/0/Movies/A.mp4", duration = 120_000, added = 0)))
        select("A")
        assertTrue(activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.actionPlaySelection, 0))
        assertFalse(launchRequest(shadowOf(activity).nextStartedActivity).playlist)
    }

    @Test
    fun shareSelectionStartsAChooserAndReturnsToTheLibraryMenu() {
        val first = video("/storage/emulated/0/Movies/A.mp4", duration = 120_000, added = 0)
        val second = video("/storage/emulated/0/Movies/B.mp4", duration = 120_000, added = 0)
        install(listOf(first, second))
        select("A", "B")

        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(toolbar.menu.performIdentifierAction(R.id.actionShareSelection, 0))
        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertNotNull(toolbar.menu.findItem(R.id.actionSearch))
    }

    @Test
    fun listSettingUsesOneColumnAndTheRowCardLayout() {
        Settings.VIDEO_VIEW.putValue("list")
        activity.updateWidths()
        install(listOf(video("/storage/emulated/0/Movies/Row.mp4", duration = 120_000, added = 0)))

        val recycler = activity.findViewById<RecyclerView>(R.id.recyclerView)
        assertEquals(1, (recycler.layoutManager as GridLayoutManager).spanCount)
        @Suppress("UNCHECKED_CAST")
        val adapter = recycler.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
        val videoPosition = (0 until adapter.itemCount).first { adapter.getItemViewType(it) == 3 }
        val holder = adapter.createViewHolder(recycler, 3)
        adapter.bindViewHolder(holder, videoPosition)
        assertEquals("Row", holder.itemView.findViewById<TextView>(R.id.title).text.toString())
        assertNotNull(holder.itemView.findViewById<View>(R.id.info))
    }

    @Test
    fun cameraNamesShowTheTakenTimeButKeepTheFileNameForTalkBack() {
        Settings.VIDEO_CAMERA_NAMES.putValue(true)
        val camera = video(
            "/storage/emulated/0/DCIM/Camera/VID_20261118_141941.mp4", duration = 120_000, added = 0
        )
        install(listOf(camera))

        val view = renderedCards().first {
            it.contentDescription?.toString()?.contains("VID_20261118_141941") == true
        }
        val shown = view.findViewById<TextView>(R.id.title).text.toString()
        val taken = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.NOVEMBER, 18, 14, 19)
        }.timeInMillis
        assertEquals(
            activity.getString(
                R.string.video_library_camera_title_format,
                DateUtils.formatDateTime(
                    activity, taken, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
                ),
                DateFormat.getTimeFormat(activity).format(Date(taken))
            ),
            shown
        )
        assertTrue(view.contentDescription.toString().contains(camera.title))
    }

    @Test
    fun settingsAndShowInFolderOpenTheirDedicatedScreens() {
        val film = video("/storage/emulated/0/Movies/Only.mp4", duration = 120_000, added = 0)
        install(listOf(film))
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        toolbar.openMore().tapAction(R.id.actionSettings)
        assertTrue(shadowOf(activity).nextStartedActivity.component?.className.orEmpty().endsWith("SettingsActivity"))

        select("Only")
        assertTrue(toolbar.menu.performIdentifierAction(R.id.actionShowInFolderSelection, 0))
        assertTrue(shadowOf(activity).nextStartedActivity.component?.className.orEmpty().endsWith("FileListActivity"))
        assertNotNull(toolbar.menu.findItem(R.id.actionSearch))
    }

    @Test
    fun trashSelectionUsesThePermanentDeleteQuestionWhenTheFileCannotBeTrashed() {
        val film = video("/storage/emulated/0/Movies/Missing.mp4", duration = 120_000, added = 0)
        install(listOf(film))
        select("Missing")

        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(toolbar.menu.performIdentifierAction(R.id.actionTrashSelection, 0))
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        assertTrue(dialog.findViewById<TextView>(android.R.id.message)!!.text.isNotBlank())
        assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.isNotBlank())
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        assertNotNull(toolbar.menu.findItem(R.id.actionTrashSelection))
    }
}
