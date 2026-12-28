/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.app.AppOpsManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.tabs.TabLayout
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * New design, phone: once the start-page area tiles scroll under the bar, a slim pill row of the same areas stays
 * under the title; it opens the same pages, and "Titel" scrolls to the first song without jumping the list.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w412dp-h915dp-port-night-xxhdpi")
class MusicAreasStayTest {
    @get:Rule
    val temp = TemporaryFolder()

    class FakeMediaStore : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?
        ): Cursor {
            val columns = projection ?: arrayOf(MediaStore.Audio.Media.DATA)
            return MatrixCursor(columns).apply {
                if (uri.pathSegments.takeLast(2) == listOf("audio", "media")) {
                    songs.forEach { song -> addRow(columns.map { song[it] ?: 0 }) }
                }
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

        companion object {
            var songs: List<Map<String, Any?>> = emptyList()
        }
    }

    private val controllers = mutableListOf<ActivityController<MusicLauncherActivity>>()
    private lateinit var oldDesign: String

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        oldDesign = Settings.DESIGN.valueCompat
        Settings.DESIGN.putValue("golden")
        ShadowEnvironment.addExternalDir("emulated")
        RuntimeEnvironment.getApplication().let {
            shadowOf(it).setComponentNameAndServiceForBindService(
                android.content.ComponentName(it, me.zhanghai.android.files.player.AudioPlaybackService::class.java),
                android.os.Binder()
            )
        }
        Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        val album = temp.newFolder("Musik", "Album")
        fun song(file: String, title: String, artist: String, albumName: String, albumId: Long, track: Int) = mapOf(
            MediaStore.Audio.Media.DATA to java.io.File(album, file).apply { createNewFile() }.path,
            MediaStore.Audio.Media.TITLE to title, MediaStore.Audio.Media.ARTIST to artist,
            MediaStore.Audio.Media.ALBUM to albumName, MediaStore.Audio.Media.ALBUM_ID to albumId,
            MediaStore.Audio.Media.DURATION to 185_000L, MediaStore.Audio.Media.TRACK to track,
            MediaStore.Audio.Media.MIME_TYPE to "audio/mpeg", MediaStore.Audio.Media.YEAR to 2020,
            MediaStore.Audio.Media.DATE_ADDED to 1_700_000_000L, MediaStore.Audio.Media.DATE_MODIFIED to 1_700_000_000L,
            MediaStore.Audio.Media.SIZE to 4_000_000L, MediaStore.Audio.Media.GENRE to "Pop"
        )
        // Enough rows that the list can scroll ~520 dp past the area tiles on this phone (h915dp); three songs
        // leave the start page short of the viewport, so scrollBy is a no-op and the pills never appear.
        FakeMediaStore.songs = listOf(
            song("01.mp3", "Erstes Lied", "Anna", "Sommer", 1, 1),
            song("02.mp3", "Zweites Lied", "Anna", "Sommer", 1, 2),
            song("03.mp3", "Drittes Lied", "Ben", "Winter", 2, 1)
        ) + (4..40).map { n ->
            song("%02d.mp3".format(n), "Lied $n", "Chor", "Sammlung", 3L, n)
        }
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", RuntimeEnvironment.getApplication().applicationInfo.uid,
            RuntimeEnvironment.getApplication().packageName, AppOpsManager.MODE_ALLOWED
        )
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        FakeMediaStore.songs = emptyList()
        Settings.DESIGN.putValue(oldDesign)
    }

    private fun eventually(condition: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + 20_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (condition()) return true
            if (System.currentTimeMillis() > end) return false
            Thread.sleep(5)
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

    private fun waitFor(what: String, condition: () -> Boolean) =
        check(eventually(condition)) { "timed out: $what\n${busyWorkers()}" }

    private fun launch(): MusicLauncherActivity {
        val controller = Robolectric.buildActivity(MusicLauncherActivity::class.java).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("songs") { activity.list().adapter?.itemCount ?: 0 > 2 }
        settleLayout(activity)
        return activity
    }

    private fun MusicLauncherActivity.list() = findViewById<RecyclerView>(R.id.recyclerView)

    private fun MusicLauncherActivity.areasStay(): View? = findViewById(R.id.musicAreasStay)

    private fun MusicLauncherActivity.areasStayShown(): Boolean =
        areasStay()?.let { it.isShown && (it.parent as View).isShown && (it.parent as View).alpha > 0.5f } == true

    private fun MusicLauncherActivity.scrollPastTiles() {
        list().scrollBy(0, (520 * resources.displayMetrics.density).toInt())
        idle()
        settleLayout(this)
        waitFor("areas stay") { areasStayShown() }
    }

    private fun View.chip(text: String): Chip? = when {
        this is Chip && this.text.toString() == text -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).chip(text) }
        else -> null
    }

    private fun MusicLauncherActivity.row(text: String): View {
        waitFor(text) {
            list().findViewWithText(text) != null
        }
        var view: View = list().findViewWithText(text)!!
        while (view.parent !== list()) view = view.parent as View
        return view
    }

    private fun View.findViewWithText(text: String): View? = when {
        this is TextView && this.text.toString() == text -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findViewWithText(text) }
        else -> null
    }

    @Test
    fun thePillsAreAbsentAtTheTopAndAppearAfterTheTiles() {
        val activity = launch()
        assertTrue(activity.findViewById<View>(R.id.areas).isShown)
        assertFalse(activity.areasStayShown())
        activity.scrollPastTiles()
        assertTrue(activity.areasStayShown())
        assertEquals("Titel", activity.areasStay()!!.chip("Titel")!!.text.toString())
        assertTrue(activity.areasStay()!!.chip("Titel")!!.isChecked)
    }

    @Test
    fun aTapOnAlbenOpensAlbums() {
        val activity = launch()
        activity.scrollPastTiles()
        activity.areasStay()!!.chip("Alben")!!.performClick()
        idle()
        settleLayout(activity)
        assertEquals(1, activity.findViewById<TabLayout>(R.id.tabs).selectedTabPosition)
        assertTrue(activity.findViewById<View>(R.id.tabs).isShown)
        assertFalse(activity.areasStayShown())
    }

    @Test
    fun titelScrollsToTheFirstSongAndTheRowStays() {
        val activity = launch()
        activity.scrollPastTiles()
        activity.list().scrollBy(0, (800 * activity.resources.displayMetrics.density).toInt())
        idle()
        settleLayout(activity)
        assertTrue(activity.areasStayShown())
        activity.areasStay()!!.chip("Titel")!!.performClick()
        idle()
        settleLayout(activity)
        assertTrue(activity.areasStayShown())
        val first = activity.row("Erstes Lied")
        assertTrue(first.top >= 0)
        assertTrue(first.getGlobalVisibleRect(android.graphics.Rect()))
    }

    @Test
    fun thePillsStayHiddenInSearchSelectionAndClassic() {
        val activity = launch()
        activity.scrollPastTiles()
        assertTrue(activity.areasStayShown())
        val search = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.actionSearch)
        search.expandActionView()
        idle()
        assertFalse(activity.areasStayShown())
        search.collapseActionView()
        idle()
        activity.scrollPastTiles()
        activity.areasStay()!!.chip("Titel")!!.performClick()
        idle()
        settleLayout(activity)
        activity.row("Erstes Lied").performLongClick()
        idle()
        assertFalse(activity.areasStayShown())
        activity.onBackPressedDispatcher.onBackPressed()
        idle()

        Settings.DESIGN.putValue("classic")
        controllers.single().recreate()
        val classic = controllers.single().get()
        waitFor("classic songs") { classic.list().adapter?.itemCount ?: 0 > 0 }
        settleLayout(classic)
        classic.list().scrollBy(0, (520 * classic.resources.displayMetrics.density).toInt())
        idle()
        assertFalse(classic.areasStayShown())
        assertTrue(classic.findViewById<View>(R.id.tabs).isShown)
    }

    @Test
    fun theListOffsetDoesNotJumpWhenThePillsAppear() {
        val activity = launch()
        val list = activity.list()
        val padBefore = list.paddingTop
        activity.scrollPastTiles()
        // The row lies over the list on the bar's ground: it must not pad the list (that would jump the songs).
        assertEquals(padBefore, list.paddingTop)
        assertTrue(activity.areasStayShown())
    }
}
