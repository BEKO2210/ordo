/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.recyclerview.widget.RecyclerView
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.settings.SettingsPreferenceFragment
import me.zhanghai.android.files.settings.SettingsSearch
import me.zhanghai.android.files.settings.VisualListPreferenceDialogFragment
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog

/** The settings of Ordo Images, in both designs. */
class GallerySettingsTest : NewDesignScreens() {
    private val pictures = listOf("Camera" to 7, "Screenshots" to 3, "Urlaub am See" to 5, "WhatsApp Images" to 12)
        .flatMap { (folder, count) ->
            List(count) {
                GalleryImage(
                    "content://media/external/images/media/${folder.hashCode()}$it", "img$it.jpg", "image/jpeg", 9_000L - it, 0,
                    bucketId = folder.hashCode().toString(), bucketDisplayName = folder, relativePath = "Pictures/$folder/",
                    volumeName = "external_primary"
                )
            }
        }
    private val albums = groupGalleryAlbums(pictures).associateBy { it.name }

    @Before
    fun setUp() {
        mockkConstructor(GalleryRepository::class)
        every { anyConstructed<GalleryRepository>().load() } answers { pictures }
        Settings.GALLERY_HIDDEN_ALBUMS.putValue(emptySet())
    }

    @After
    fun tearDown() {
        closeAll()
        unmockkConstructor(GalleryRepository::class)
        Settings.GALLERY_HIDDEN_ALBUMS.putValue(emptySet())
    }

    private fun hide(vararg names: String) = names.forEach { setGalleryAlbumHidden(albums.getValue(it).key, it, true) }

    private fun open(): SettingsActivity = launch(SettingsActivity.createIntent(SettingsActivity.SECTION_PICTURES))

    private fun SettingsActivity.page(): SettingsPreferenceFragment =
        supportFragmentManager.fragments.single().childFragmentManager.fragments.single() as SettingsPreferenceFragment

    private fun inBothDesigns(show: (String) -> Unit) {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            show(design)
            closeAll()
        }
    }

    private fun PreferenceGroup.rows(): List<Preference> =
        (0 until preferenceCount).map { getPreference(it) }.flatMap { if (it is PreferenceGroup) it.rows() else listOf(it) }

    @Test
    fun aHiddenAlbumKeepsItsNameAndIsFoundAgain() {
        // Before Android 10 there is only the bucket; a folder may lie several folders deep.
        val keys = listOf(GalleryAlbumKey("-12", "", ""), GalleryAlbumKey("7", "Pictures/Urlaub/Tag 1/", "1a2b-3c4d"))
        keys.forEach { setGalleryAlbumHidden(it, "Tag 1", true) }
        assertEquals(keys.associateWith { "Tag 1" }, hiddenGalleryAlbums())
        // Hidden under another name since: still one album.
        setGalleryAlbumHidden(keys[1], "Tag eins", true)
        assertEquals(setOf("Tag 1", "Tag eins"), hiddenGalleryAlbums().values.toSet())
        setGalleryAlbumHidden(keys[1], "Tag 1", false)
        assertEquals(setOf(keys[0]), hiddenGalleryAlbums().keys)
        assertEquals(emptyMap<GalleryAlbumKey, String>(), hiddenGalleryAlbums(setOf("", "from another version")))
    }

    @Test
    fun thePageCountsTheHiddenAlbumsAndOneTapShowsOneAgain() = inBothDesigns { design ->
        hide("Camera", "WhatsApp Images")
        val activity = open()
        val screen = activity.page().preferenceScreen
        val choose = screen.findPreference<Preference>(activity.getString(R.string.pref_key_gallery_hidden_albums))!!
        assertEquals("Ausgeblendet: 2", choose.summary.toString())
        val group = screen.findPreference<PreferenceGroup>("pictures_hidden")!!
        val camera = if (design == "golden") "Kamera" else "Camera"
        assertEquals(listOf("Alben ausblenden", camera, "WhatsApp Images"), group.rows().map { it.title.toString() })

        group.rows()[1].performClick()
        assertEquals("Ausgeblendet: 1", choose.summary.toString())
        assertEquals(listOf("Alben ausblenden", "WhatsApp Images"), group.rows().map { it.title.toString() })
        assertEquals(setOf(albums.getValue("WhatsApp Images").key), hiddenGalleryAlbums().keys)
        group.rows()[1].performClick()
        assertEquals("Alle Alben sind zu sehen", choose.summary.toString())
        assertEquals(1, group.preferenceCount)
    }

    private fun openChoice(activity: SettingsActivity): AlertDialog {
        val fragment = activity.page()
        fragment.preferenceScreen.findPreference<Preference>(activity.getString(R.string.pref_key_gallery_hidden_albums))!!
            .performClick()
        val dialog = (fragment.childFragmentManager.fragments.single { it is HiddenAlbumsDialogFragment } as HiddenAlbumsDialogFragment)
            .requireDialog() as AlertDialog
        idleMainUntil { dialog.findViewById<RecyclerView>(R.id.albums)!!.adapter != null }
        return dialog
    }

    @Test
    fun aTickHidesAnAlbumAtOnce() = onEach(Look.DARK, Look.LIGHT, Look.LARGE, Look.TABLET, Look.LANDSCAPE) { look ->
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            Settings.GALLERY_HIDDEN_ALBUMS.putValue(emptySet())
            hide("WhatsApp Images")
            val activity = open()
            val dialog = openChoice(activity)
            shoot(activity, "pictures-hide-$design", look, dialog.window)
            val list = dialog.findViewById<RecyclerView>(R.id.albums)!!
            assertEquals(5, list.adapter!!.itemCount)
            fun row(name: String): View {
                list.scrollToPosition(1 + groupGalleryAlbums(pictures).indexOfFirst { it.name == name })
                settle(activity)
                return list.children.first { it.contentDescription?.startsWith("$name, ") == true }
            }
            val density = activity.resources.displayMetrics.density
            assertTrue(row("Urlaub am See").let { it.height >= 48 * density && it.isClickable })
            assertEquals("Urlaub am See, 5 Bilder · Pictures/Urlaub am See", row("Urlaub am See").contentDescription.toString())
            row("Urlaub am See").performClick()
            assertTrue(row("Urlaub am See").createAccessibilityNodeInfo().isChecked)
            assertEquals(setOf("Urlaub am See", "WhatsApp Images"), hiddenGalleryAlbums().values.toSet())
            row("WhatsApp Images").performClick()
            assertFalse(row("WhatsApp Images").findViewById<CheckBox>(R.id.check).isChecked)
            assertEquals(setOf("Urlaub am See"), hiddenGalleryAlbums().values.toSet())
            closeAll()
        }
    }

    @Test
    fun thePage() = onEach { look ->
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            hide("Camera", "WhatsApp Images")
            val activity = open()
            shoot(activity, "pictures-$design", look, sound = design == "golden")
            activity.findViewById<RecyclerView>(androidx.preference.R.id.recycler_view).scrollBy(0, 5000)
            shoot(activity, "pictures-$design-end", look, sound = false)
            closeAll()
        }
    }

    /** House rule: never text alone. Each row has a sign, each choice a picture of its own, each summary says the choice. */
    @Test
    fun everyChoiceHasAPictureAndEveryRowSaysItsValue() = onEach(Look.DARK, Look.LIGHT, Look.LARGE) { look ->
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            val count = open().page().preferenceScreen.rows().onEach {
                assertNotNull("${it.title}", it.icon)
                assertFalse("${it.title}", it.summary.isNullOrEmpty())
            }.count { it is ListPreference }
            closeAll()
            for (index in 0 until count) {
                val activity = open()
                val fragment = activity.page()
                val preference = fragment.preferenceScreen.rows().filterIsInstance<ListPreference>()[index]
                assertEquals(preference.entry, preference.summary)
                preference.performClick()
                idleMainUntil { fragment.parentFragmentManager.fragments.any { it is VisualListPreferenceDialogFragment } }
                val dialog = ShadowDialog.getLatestDialog() as AlertDialog
                shoot(activity, "pictures-choice-$index-$design", look, dialog.window)
                val rows = (dialog.window!!.decorView as ViewGroup).descendants.filter { it.id == R.id.choice_root }.toList()
                assertEquals(preference.entries.map { it.toString() }, rows.map { it.contentDescription.toString() })
                assertEquals(rows.size, rows.map { it.findViewById<android.widget.ImageView>(R.id.choice_pictogram).pixels() }.distinct().size)
                closeAll()
            }
        }
    }

    private fun android.widget.ImageView.pixels(): Int {
        val bitmap = android.graphics.Bitmap.createBitmap(178, 110, android.graphics.Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 178, 110)
        drawable.draw(android.graphics.Canvas(bitmap))
        return IntArray(178 * 110).also { bitmap.getPixels(it, 0, 178, 0, 0, 178, 110) }.contentHashCode()
    }

    @Test
    fun theSettingsSearchFindsItsRows() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        val index = SettingsSearch.index(activity, null)
        val rows = activity.page().preferenceScreen.rows()
        assertTrue(rows.isNotEmpty())
        for (row in rows) {
            val hits = SettingsSearch.search(index, row.title.toString()).filter { it.section == SettingsActivity.SECTION_PICTURES }
            assertTrue("${row.title}", hits.any { it.key == row.key })
        }
        // The page's own name on the hit.
        assertEquals("Ordo Bilder", activity.getString(SettingsActivity.titleRes(SettingsActivity.SECTION_PICTURES)))
    }
}
