/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.ImageLoader
import com.google.android.material.tabs.TabLayout
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.assertLibrary
import me.zhanghai.android.files.testing.checkLibraryTitle
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.screenshotPhotos
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.testing.tapAction
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.getArgsOrNull
import me.zhanghai.android.files.util.extraPathList
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerLaunches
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

/** Ordo Images on the screen, in both designs: the same rows, descriptions, ids and actions, the new design in its own layout. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp-420dpi")
class GalleryScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<GalleryActivity>
    private val activity: GalleryActivity get() = controller.get()
    private val list: RecyclerView get() = activity.findViewById(R.id.recyclerView)
    private val toolbar: Toolbar get() = activity.findViewById(R.id.toolbar)
    private val selectionBar: View get() = activity.findViewById(R.id.selectionBar)

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private var library = emptyList<GalleryImage>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        val application = RuntimeEnvironment.getApplication()
        NightModeHelper.initialize(application)
        shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", application.applicationInfo.uid, application.packageName, AppOpsManager.MODE_ALLOWED
        )
        ShadowEnvironment.addExternalDir("emulated")
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        Coil.setImageLoader(ImageLoader.Builder(application).allowHardware(false).build())
        mockkConstructor(GalleryRepository::class)
        every { anyConstructed<GalleryRepository>().load() } answers { library }
    }

    @After
    fun tearDown() {
        try {
            if (::controller.isInitialized) {
                controller.pause().stop().destroy()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            }
        } finally {
            unmockkConstructor(GalleryRepository::class)
            Settings.DESIGN.putValue("classic")
            Settings.GALLERY_START.putValue("timeline")
            Settings.GALLERY_PICTURE_SIZE.putValue("normal")
            Settings.GALLERY_HIDDEN_ALBUMS.putValue(emptySet())
            Settings.GALLERY_LEFT_AT_ALBUMS.putValue(false)
            resetSnackbarManager()
        }
    }

    private val colours = listOf(0xFF3E7C59, 0xFF1F6F8B, 0xFF6D4C41, 0xFFE0A458, 0xFF455A64, 0xFFB5525C).map { it.toInt() }

    private fun file(index: Int): File {
        if (screenshotPhotos.isNotEmpty()) return screenshotPhotos[index % screenshotPhotos.size]
        return File(temp.root, "p${index % colours.size}.png").apply {
            if (exists()) return this
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(colours[index % colours.size])
            outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** [counts] pictures per day, going back from today, in three folders. */
    private fun fill(vararg counts: Int, memories: List<Int> = emptyList()) {
        var number = 0
        fun image(date: LocalDate) = file(number).let { file ->
            val folder = listOf("Camera", "Screenshots", "Urlaub am See", "WhatsApp Images")[if (number < 9) 0 else number % 4]
            GalleryImage(
                "${file.toURI()}?$number", "img${number}.jpg", "image/jpeg",
                date.atTime(20, 0).minusMinutes((number++ % 600).toLong()).atZone(zone).toInstant().toEpochMilli(), 0,
                bucketId = folder, bucketDisplayName = folder, relativePath = "DCIM/$folder/"
            )
        }
        library = counts.flatMapIndexed { day, count -> List(count) { image(today.minusDays(day.toLong())) } } +
            memories.flatMap { years -> List(3) { image(today.minusYears(years.toLong())).copy(relativePath = "DCIM/Camera/") } }
    }

    private fun launch(design: String) {
        Settings.DESIGN.putValue(design)
        controller = Robolectric.buildActivity(GalleryActivity::class.java).setup()
        showSystemBars(activity)
        idleMainUntil { (list.adapter?.itemCount ?: 0) > 0 }
        settle()
    }

    private fun settle() {
        // Coil decodes on its own threads and posts back.
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
            Thread.sleep(if (screenshotPhotos.isEmpty()) 5 else 250)
        }
        settleLayout(activity)
    }

    /** The list passes under what floats over it, so each is looked at for itself. */
    private fun assertSound() {
        for (id in listOf(R.id.appBar, R.id.swipeRefreshLayout, R.id.switchBar, R.id.selectionBar)) {
            val view = activity.findViewById<ViewGroup>(id)
            if (view.isShown) assertEquals("", layoutProblems(view).joinToString("\n"))
        }
    }

    private fun tile(name: String): View =
        list.children.first { it.contentDescription?.startsWith("$name,") == true }

    private fun descriptions(): List<String> = list.children.sortedBy { list.getChildAdapterPosition(it) }
        .mapNotNull { it.contentDescription?.toString() }.toList()

    @Test
    fun theClassicDesignKeepsItsEqualGrid() {
        fill(7, 4)
        launch("classic")
        val grid = list.layoutManager as GridLayoutManager
        assertEquals(3, grid.spanCount)
        val pictures = list.children.filter { it.findViewById<View>(R.id.imageView) != null }.toList()
        assertTrue(pictures.maxOf { it.width } - pictures.minOf { it.width } <= 1)
        assertEquals("Heute", list.getChildAt(0).findViewById<android.widget.TextView>(R.id.titleText).text.toString())
        assertEquals(null, activity.findViewById<View>(R.id.switchBar))
        assertEquals("img0.jpg, Heute", descriptions().first())
        saveScreenshot(activity, "gallery-classic")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        saveScreenshot(activity, "gallery-classic-albums")
    }

    @Test
    fun theNewDesignLaysOutAMosaic() {
        fill(6, 4, 11, 2, 1, 8, memories = listOf(1, 3))
        launch("golden")
        assertSound()
        val large = tile("img0.jpg")
        val small = tile("img1.jpg")
        assertTrue("${large.width} beside ${small.width}", large.width > small.width * 2)
        assertEquals(large.top, small.top)
        assertEquals(large.bottom, tile("img2.jpg").bottom)
        // The same words as in the classic design: the device tests find a picture by them.
        assertEquals("img0.jpg, Heute", large.contentDescription.toString())
        assertTrue(activity.findViewById<View>(R.id.switchBar).isShown)
        saveScreenshot(activity, "gallery-light")
        list.scrollBy(0, 1500)
        settle()
        saveScreenshot(activity, "gallery-light-scrolled")
    }

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-night-420dpi")
    fun theNewDesignInTheDark() {
        fill(6, 4, 11, 2, 1, 8)
        launch("golden")
        assertSound()
        saveScreenshot(activity, "gallery-dark")
        list.scrollBy(0, 900)
        settle()
        saveScreenshot(activity, "gallery-dark-scrolled")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        assertSound()
        saveScreenshot(activity, "albums-dark")
    }

    @Test
    fun theHeaderOfTheDayStaysOnTopUntilTheNextOnePushesItOut() {
        fill(30, 30)
        launch("golden")
        fun header(name: String) = list.children.firstOrNull { it.contentDescription == "$name, 30 Bilder" }
        assertFalse(header("Heute")!!.isActivated)
        list.scrollBy(0, 800)
        assertEquals(list.paddingTop, header("Heute")!!.top)
        assertTrue(header("Heute")!!.isActivated)
        val rest = header("Gestern")?.top ?: list.height
        list.scrollBy(0, rest)
        while (header("Heute") != null) list.scrollBy(0, 40)
        assertEquals(list.paddingTop, header("Gestern")!!.top)
        // Down to the end and back: every picture is there once, nothing is left behind.
        list.scrollBy(0, 100_000)
        assertFalse(list.canScrollVertically(1))
        assertEquals("img59.jpg, Gestern", descriptions().last())
        assertEquals(descriptions().distinct(), descriptions())
        list.scrollBy(0, -100_000)
        assertFalse(list.canScrollVertically(-1))
        assertEquals("Heute, 30 Bilder", descriptions().first())
    }

    @Test
    fun aLongPressSelectsInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            fill(9, 5)
            launch(design)
            assertTrue(tile("img0.jpg").performLongClick())
            tile("img3.jpg").performClick()
            settle()
            assertEquals("2 ausgewählt", activity.title.toString())
            assertEquals("img3.jpg, Heute, Ausgewählt", tile("img3.jpg").contentDescription.toString())
            assertTrue(tile("img3.jpg").findViewById<View>(R.id.selectionOverlay).isShown)
            assertTrue(selectionBar.isShown)
            assertTrue(selectionBar.findViewById<View>(R.id.selectionShareButton).isShown)
            assertTrue(selectionBar.findViewById<View>(R.id.selectionDeleteButton).isShown)
            // One way out: the classic design has it in the bar, the new one at the top.
            assertEquals(design == "classic", selectionBar.findViewById<View>(R.id.selectionMoreButton).isShown)
            assertEquals(design == "golden", toolbar.navigationContentDescription == activity.getString(android.R.string.cancel))
            if (design == "golden") {
                assertFalse(activity.findViewById<View>(R.id.switchBar).isShown)
                assertSound()
                assertTrue(tile("img1.jpg").findViewById<View>(R.id.selectionHint).isShown)
                assertFalse(tile("img3.jpg").findViewById<View>(R.id.selectionHint).isShown)
                val bar = selectionBar as ViewGroup
                // The glass fills the bar, and the bar has come to rest.
                assertEquals(listOf(0, bar.height, 0f), listOf(bar.getChildAt(0).top, bar.getChildAt(0).bottom, bar.translationY))
                saveScreenshot(activity, "gallery-selection")
                toolbar.menu.performIdentifierAction(R.id.action_select_all, 0)
                assertEquals("14 ausgewählt", activity.title.toString())
                assertFalse(selectionBar.findViewById<View>(R.id.selectionMoveButton).isShown)
                (0 until toolbar.childCount).map { toolbar.getChildAt(it) }
                    .first { it.contentDescription == activity.getString(android.R.string.cancel) }.performClick()
            } else {
                selectionBar.findViewById<View>(R.id.selectionMoreButton).performClick()
            }
            settle()
            if (design == "golden") {
                assertTrue(toolbar.menu.findItem(R.id.action_search).isVisible)
                assertFalse(tile("img1.jpg").findViewById<View>(R.id.selectionHint).isShown)
            }
            assertFalse(selectionBar.isVisible)
            assertEquals("img3.jpg, Heute", tile("img3.jpg").contentDescription.toString())
            if (design == "classic") controller.pause().stop().destroy()
        }
    }

    @Test
    fun libraryTitle() {
        RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-night-xhdpi")
        RuntimeEnvironment.setFontScale(1.3f)
        fill(4)
        launch("golden")
        toolbar.checkLibraryTitle(R.string.launcher_images_label)
    }

    @Test
    fun libraryChoices() {
        for (mode in listOf("night", "notnight")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$mode-xhdpi")
            Settings.GALLERY_START.putValue("timeline")
            Settings.GALLERY_PICTURE_SIZE.putValue("normal")
            fill(7, 5, 6)
            launch("golden")
            saveScreenshot(activity, "bilder-home-$mode")
            fun choose(title: Int, label: Int, shot: Boolean = false) {
                val sheet = toolbar.openMore()
                settle()
                if (shot) saveScreenshot(activity, "bilder-mehr-$mode", sheet.window)
                sheet.assertLibrary(R.string.launcher_images_label)
                val root = sheet.window!!.decorView as ViewGroup
                val prefix = activity.getString(title) + ", "
                val cards = root.descendants.filter { it.contentDescription?.startsWith(prefix) == true }.toList()
                assertEquals(3, cards.size)
                assertEquals(1, cards.count { it.isSelected })
                cards.single { it.contentDescription == prefix + activity.getString(label) }.performClick()
                settle()
                assertFalse(sheet.isShowing)
            }
            choose(R.string.settings_pictures_size, R.string.settings_pictures_size_large, true)
            assertEquals("large", Settings.GALLERY_PICTURE_SIZE.valueCompat)
            choose(R.string.settings_pictures_start, R.string.settings_pictures_start_last)
            assertEquals("last", Settings.GALLERY_START.valueCompat)
            if (mode == "night") controller.pause().stop().destroy()
        }
    }

    @Test
    fun theWordSelectStartsASelectionWithoutALongPress() {
        fill(9, 5)
        launch("golden")
        saveScreenshot(activity, "gallery-light-day")
        toolbar.openMore().apply {
            assertActions(R.id.action_select_pictures, R.id.action_show_as_list, R.id.action_settings, R.id.action_home)
            tapAction(R.id.action_select_pictures)
        }
        settle()
        assertSound()
        assertEquals("0 ausgewählt", activity.title.toString())
        assertFalse(toolbar.menu.findItem(R.id.action_home).isVisible)
        assertFalse(selectionBar.isShown)
        assertTrue(tile("img4.jpg").findViewById<View>(R.id.selectionHint).isShown)
        tile("img4.jpg").performClick()
        assertEquals("1 ausgewählt", activity.title.toString())
        assertTrue(selectionBar.isShown)
        // Back ends it, also with nothing chosen.
        tile("img4.jpg").performClick()
        assertFalse(selectionBar.isShown)
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals("Bilder", activity.title.toString())
        assertTrue(toolbar.menu.findItem(R.id.library_more).isVisible)
        // There is nothing to choose among the albums.
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        toolbar.openMore().apply {
            assertActions(R.id.action_show_as_list, R.id.action_settings, R.id.action_home)
            dismiss()
        }
    }

    @Test
    fun backLeadsFromTheAlbumsToTheTimelineAndThenOut() {
        fill(9, 8, 20)
        launch("golden")
        val tabs = activity.findViewById<TabLayout>(R.id.tabs)
        tabs.getTabAt(1)!!.select()
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(0, tabs.selectedTabPosition)
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
    }

    /** Back leads to the tab the gallery starts with; "As you left it" has none, so Back leaves from where one is. */
    @Test
    fun theGalleryStartsWithTheChosenTab() {
        fill(9, 8, 20)
        val application = RuntimeEnvironment.getApplication()
        fun tab() = activity.findViewById<TabLayout>(R.id.tabs).selectedTabPosition
        fun show(tab: Int) = activity.findViewById<TabLayout>(R.id.tabs).getTabAt(tab)!!.select()
        fun back() = activity.onBackPressedDispatcher.onBackPressed()
        fun close() = controller.pause().stop().destroy()
        fun albums() = list.children.any { it.contentDescription?.startsWith("Urlaub am See, ") == true }
        for (design in listOf("classic", "golden")) {
            assertEquals("timeline", application.getString(R.string.pref_default_value_gallery_start))
            Settings.GALLERY_START.putValue("albums")
            launch(design)
            assertEquals("$design", 1, tab())
            assertTrue(albums())
            show(0)
            settle()
            assertFalse(albums())
            back()
            // The classic design leaves at once, as before.
            assertEquals(design == "classic", activity.isFinishing)
            if (design == "golden") {
                assertEquals(1, tab())
                back()
                assertTrue(activity.isFinishing)
            }
            close()

            Settings.GALLERY_START.putValue("last")
            for (last in listOf(1, 0, 1)) {
                launch(design)
                show(last)
                back()
                assertTrue(activity.isFinishing)
                assertEquals(last, tab())
                close()
                launch(design)
                assertEquals("$design after $last", last, tab())
                assertEquals(last == 1, albums())
                close()
            }
            Settings.GALLERY_START.putValue("timeline")
            launch(design)
            assertEquals(0, tab())
            if (design == "classic") close()
        }
    }

    /** Left out of the timeline and the albums only, and never without a word when nothing else is left. */
    @Test
    fun aHiddenAlbumIsLeftOutAndTheSearchStillFindsIt() {
        fun title() = activity.findViewById<android.widget.TextView>(R.id.emptyText)
        fun changeSettings(change: () -> Unit) {
            controller.pause().stop()
            change()
            controller.restart().resume()
            settle()
        }
        fun hide(vararg folders: String, hidden: Boolean = true) = folders.forEach { folder ->
            for (album in groupGalleryAlbums(library)) if (album.name == folder) setGalleryAlbumHidden(album.key, album.name, hidden)
        }
        for (design in listOf("classic", "golden")) {
            // 0 to 8 are the camera's, then every fourth one belongs to one of the folders.
            fill(9, 8)
            launch(design)
            fun shows(name: String): Boolean {
                list.scrollBy(0, -100_000)
                while (true) {
                    if (list.children.any { it.contentDescription?.startsWith("$name,") == true }) return true
                    if (!list.canScrollVertically(1)) return false
                    list.scrollBy(0, 300)
                }
            }
            fun tab(index: Int) = activity.findViewById<TabLayout>(R.id.tabs).run { getTabAt(index)!!.select(); settle() }
            assertTrue(shows("img10.jpg"))
            changeSettings { hide("Urlaub am See") }
            assertFalse(shows("img10.jpg"))
            assertTrue(shows("img9.jpg") && shows("img0.jpg"))
            tab(1)
            assertFalse(shows("Urlaub am See"))
            assertTrue(shows("Screenshots"))
            tab(0)

            val item = toolbar.menu.findItem(R.id.action_search)
            item.expandActionView()
            (item.actionView as androidx.appcompat.widget.SearchView).setQuery("img10", false)
            settle()
            assertTrue(shows("img10.jpg"))
            item.collapseActionView()
            settle()
            assertFalse(shows("img10.jpg"))

            changeSettings { hide(*groupGalleryAlbums(library).map { it.name }.toTypedArray()) }
            assertTrue(title().isShown)
            assertEquals(activity.getString(R.string.gallery_all_hidden), title().text.toString())
            saveScreenshot(activity, "gallery-all-hidden-$design")
            changeSettings { hide(*groupGalleryAlbums(library).map { it.name }.toTypedArray(), hidden = false) }
            assertTrue(shows("img10.jpg"))
            assertFalse(title().isShown)
            if (design == "classic") controller.pause().stop().destroy()
        }
    }

    /** Chosen in the settings while the gallery waits below: the grid changes, the place in it stays. */
    @Test
    fun theSizeOfThePicturesChangesTheGridOnly() {
        // Without what an animation still takes away.
        fun columns() = list.layoutManager!!.run { (0 until childCount).map { getChildAt(it)!! } }
            .filter { it.contentDescription?.startsWith("img") == true }.groupBy { it.top }.values.maxOf { it.size }
        for (design in listOf("classic", "golden")) {
            fill(40, 40)
            launch(design)
            assertEquals(3, columns())
            for ((size, expected) in listOf("small" to 4, "large" to 2, "normal" to 3)) {
                list.scrollBy(0, -100_000)
                list.scrollBy(0, 1500)
                controller.pause().stop()
                Settings.GALLERY_PICTURE_SIZE.putValue(size)
                controller.restart().resume()
                settle()
                assertEquals("$design $size", expected, columns())
                assertTrue("$design $size", list.canScrollVertically(-1))
                if (design == "golden") assertSound()
                saveScreenshot(activity, "gallery-size-$size-$design")
                list.scrollBy(0, -100_000)
                settle()
                saveScreenshot(activity, "gallery-size-$size-$design-top")
            }
            if (design == "classic") controller.pause().stop().destroy()
        }
    }

    @Test
    fun theAlbumsAreCardsAndOpen() {
        fill(9, 8, 20)
        launch("golden")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        assertSound()
        val cards = list.children.toList()
        assertTrue(cards[0].contentDescription.startsWith("Kamera, "))
        assertEquals(4, cards.size)
        assertTrue(cards[0].width > cards[1].width * 1.9)
        saveScreenshot(activity, "albums-light")
        cards.first { it.contentDescription.startsWith("Urlaub am See") }.performClick()
        idleMainUntil { activity.title == "Urlaub am See" && list.childCount > 1 }
        showSystemBars(activity)
        settle()
        assertFalse(activity.findViewById<View>(R.id.switchBar).isShown)
        saveScreenshot(activity, "album-open")
        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertEquals(4, list.adapter!!.itemCount)
    }

    @Test
    fun theMenuOpensTheSettingsOfOrdoImages() {
        for (design in listOf("classic", "golden")) {
            fill(4)
            launch(design)
            toolbar.openMore().apply {
                if (design == "classic") assertActions(R.id.action_show_as_list, R.id.action_settings, R.id.action_home)
                tapAction(R.id.action_settings)
            }
            val started = shadowOf(activity).nextStartedActivity
            assertEquals(SettingsActivity::class.java.name, started.component!!.className)
            assertEquals(SettingsActivity.SECTION_PICTURES, started.extras!!.getArgsOrNull<SettingsActivity.Args>()!!.section)
            if (design == "classic") controller.pause().stop().destroy()
        }
    }

    @Test
    fun openingAnAlbumPictureKeepsItsNeighboursAndTheAlbumBehindIt() {
        fill(4)
        library = library.mapIndexed { index, image -> image.copy(filePath = file(index).path) }
        launch("golden")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        list.children.first { it.contentDescription?.startsWith("Kamera, ") == true }.performClick()
        idleMainUntil { activity.title == "Kamera" && list.childCount > 1 }
        settle()
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
        try {
            tile("img1.jpg").performClick()
            idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(ImageViewerActivity::class.java.name, intent.component!!.className)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
            assertEquals(0, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
            assertTrue(ImageViewerLaunches.acceptsPathExtras(intent))
            assertEquals(library.map { it.filePath }, intent.extraPathList.map { it.toString() })
            assertEquals("Kamera", activity.title)
            assertFalse(activity.isFinishing)
            ImageViewerLaunches.release(intent)
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        }
    }

    @Test
    fun aMemoryOpensThePicturesOfThatDay() {
        fill(4, memories = listOf(2))
        launch("golden")
        val card = activity.findViewById<ViewGroup>(R.id.memoriesList).getChildAt(0)
        assertEquals("Vor 2 Jahren, 3 Bilder", card.contentDescription.toString())
        card.performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(ImageViewerActivity::class.java.name, started.component!!.className)
    }

    @Test
    fun aRotationKeepsThePlace() {
        fill(40, 40)
        launch("golden")
        list.scrollBy(0, 2600)
        val before = (list.layoutManager as GalleryLayoutManager).firstVisiblePosition
        controller.recreate()
        idleMainUntil { (list.adapter?.itemCount ?: 0) > 0 }
        settle()
        assertEquals(before, (list.layoutManager as GalleryLayoutManager).firstVisiblePosition)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h740dp-night-xhdpi")
    fun largeTextFits() {
        RuntimeEnvironment.setFontScale(2f)
        fill(7, 4, 5, 6, memories = listOf(1))
        launch("golden")
        assertSound()
        saveScreenshot(activity, "gallery-font200")
        tile("img0.jpg").performLongClick()
        settle()
        assertSound()
        saveScreenshot(activity, "gallery-font200-selection")
        selectionBar.findViewById<View>(R.id.selectionMoreButton).performClick()
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        assertSound()
        saveScreenshot(activity, "albums-font200")
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-land-night-hdpi")
    fun aTabletShowsMoreColumns() {
        fill(20, 14, 1, 2, memories = listOf(1, 2, 5))
        launch("golden")
        assertSound()
        saveScreenshot(activity, "gallery-tablet")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        saveScreenshot(activity, "albums-tablet")
    }

    @Test
    @Config(qualifiers = "de-sw800dp-w800dp-h1280dp-port-hdpi")
    fun aTabletUprightHasItsOwnGrid() {
        fill(20, 14, 1, 2, memories = listOf(1, 2, 5))
        launch("golden")
        assertSound()
        saveScreenshot(activity, "gallery-tablet-up")
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        settle()
        saveScreenshot(activity, "albums-tablet-up")
    }
}
