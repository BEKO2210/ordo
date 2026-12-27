/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.os.Build
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.SwitchPreferenceCompat
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.ImageLoader
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportOptionsStore
import me.zhanghai.android.files.editor.image.ImageExportSize
import me.zhanghai.android.files.editor.image.decodeImageExportOptions
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.settings.SettingsPreferenceFragment
import me.zhanghai.android.files.settings.SettingsSearch
import me.zhanghai.android.files.settings.VisualListPreferenceDialogFragment
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.screenshotPhotos
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The settings of Ordo Images, in both designs. */
class GallerySettingsTest : NewDesignScreens() {
    private val pictures = listOf("Camera" to 7, "Screenshots" to 3, "Urlaub am See" to 5, "WhatsApp Images" to 12)
        .flatMap { (folder, count) ->
            List(count) {
                val photo = screenshotPhotos.ifEmpty { null }?.let { photos -> photos[(folder.length + it) % photos.size].toURI() }
                GalleryImage(
                    "${photo ?: "content://media/external/images/media"}?$folder$it", "img$it.jpg", "image/jpeg", 9_000L - it, 0,
                    bucketId = folder.hashCode().toString(), bucketDisplayName = folder, relativePath = "Pictures/$folder/",
                    volumeName = "external_primary"
                )
            }
        }
    private val albums = groupGalleryAlbums(pictures).associateBy { it.name }

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        setAccess(true)
        Coil.setImageLoader(ImageLoader.Builder(RuntimeEnvironment.getApplication()).allowHardware(false).build())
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

    private fun setAccess(granted: Boolean) {
        val application = RuntimeEnvironment.getApplication()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
                "android:manage_external_storage", application.applicationInfo.uid, application.packageName,
                if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
            )
        }
        if (granted) shadowOf(application).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else shadowOf(application).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }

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
        // The covers, where there are photos to look at: Coil decodes on its own threads.
        if (screenshotPhotos.isNotEmpty()) repeat(4) {
            settle(activity)
            Thread.sleep(300)
        }
        return dialog
    }

    private fun choiceHint(dialog: AlertDialog): String {
        val list = dialog.findViewById<RecyclerView>(R.id.albums)!!
        val adapter = list.adapter!!
        return (adapter.createViewHolder(list, adapter.getItemViewType(0)).itemView as TextView).text.toString()
    }

    @Test
    @Config(sdk = [28, 34])
    fun withoutAccessTheChoiceRequestsPermissionAndKeepsHiddenAlbums() = inBothDesigns {
        setAccess(false)
        hide("WhatsApp Images")
        every { anyConstructed<GalleryRepository>().load() } throws SecurityException("No access")
        val activity = open()
        val dialog = openChoice(activity)
        val list = dialog.findViewById<RecyclerView>(R.id.albums)!!
        assertTrue(list.isVisible)
        assertFalse(dialog.findViewById<View>(R.id.progress)!!.isVisible)
        assertEquals(activity.getString(R.string.gallery_permission_message), choiceHint(dialog))
        assertEquals(2, list.adapter!!.itemCount)
        assertEquals(setOf("WhatsApp Images"), hiddenGalleryAlbums().values.toSet())
        val request = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        assertTrue(request.isVisible)
        assertEquals(activity.getString(R.string.home_permission_action), request.text.toString())
        request.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        val chooser = activity.page().childFragmentManager.fragments.single() as HiddenAlbumsDialogFragment
        val rationale = chooser.childFragmentManager.fragments.single()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertTrue(rationale is ShowRequestAllFilesAccessRationaleDialogFragment)
        } else {
            assertTrue(rationale is ShowRequestStoragePermissionRationaleDialogFragment)
        }
        verify(exactly = 0) { anyConstructed<GalleryRepository>().load() }
    }

    @Test
    @Config(sdk = [34])
    fun grantingAccessLoadsAlbumsInTheOpenChoiceAfterADeniedRequest() = inBothDesigns {
        setAccess(false)
        hide("WhatsApp Images")
        var loads = 0
        every { anyConstructed<GalleryRepository>().load() } answers { ++loads; pictures }
        val activity = open()
        val dialog = openChoice(activity)
        repeat(2) { attempt ->
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val rationale = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(activity.getString(R.string.all_files_access_rationale_message),
                rationale.findViewById<TextView>(android.R.id.message)!!.text.toString())
            rationale.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val started = shadowOf(activity).nextStartedActivityForResult
            assertEquals("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", started.intent.action)
            if (attempt == 1) setAccess(true)
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_CANCELED, null)
            shadowOf(Looper.getMainLooper()).idle()
            if (attempt == 0) {
                assertEquals(activity.getString(R.string.gallery_permission_message), choiceHint(dialog))
                assertEquals(0, loads)
            }
        }
        idleMainUntil { !dialog.findViewById<View>(R.id.progress)!!.isVisible }
        assertTrue(dialog.isShowing)
        assertFalse(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isVisible)
        assertEquals(activity.getString(R.string.settings_pictures_hide_hint), choiceHint(dialog))
        assertEquals(5, dialog.findViewById<RecyclerView>(R.id.albums)!!.adapter!!.itemCount)
        assertEquals(setOf("WhatsApp Images"), hiddenGalleryAlbums().values.toSet())
    }

    @Test
    @Config(sdk = [28, 34])
    fun returningWithAccessReloadsTheOpenChoiceAndKeepsAnUnavailableHiddenAlbum() = inBothDesigns {
        setAccess(false)
        hide("WhatsApp Images")
        every { anyConstructed<GalleryRepository>().load() } returns pictures.filter { it.bucketDisplayName != "WhatsApp Images" }
        val activity = open()
        val dialog = openChoice(activity)
        controllers.single().pause().stop()
        setAccess(true)
        controllers.single().start().resume().visible()
        idleMainUntil { !dialog.findViewById<View>(R.id.progress)!!.isVisible }
        assertTrue(dialog.isShowing)
        assertFalse(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isVisible)
        assertEquals(activity.getString(R.string.settings_pictures_hide_hint), choiceHint(dialog))
        assertEquals(5, dialog.findViewById<RecyclerView>(R.id.albums)!!.adapter!!.itemCount)
        assertEquals(setOf("WhatsApp Images"), hiddenGalleryAlbums().values.toSet())
    }

    @Test
    @Config(sdk = [34])
    fun selectedPicturesAloneUseTheSameAccessGateAsTheGallery() = inBothDesigns {
        setAccess(false)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        val activity = open()
        val dialog = openChoice(activity)
        assertEquals(activity.getString(R.string.gallery_permission_message), choiceHint(dialog))
        assertTrue(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isVisible)
        verify(exactly = 0) { anyConstructed<GalleryRepository>().load() }
    }

    @Test
    fun aLoadFailureWithAccessStillShowsAnError() = inBothDesigns {
        every { anyConstructed<GalleryRepository>().load() } throws IllegalStateException("MediaStore failed")
        val activity = open()
        val dialog = openChoice(activity)
        assertEquals(activity.getString(R.string.gallery_load_error), choiceHint(dialog))
        assertFalse(dialog.getButton(AlertDialog.BUTTON_NEUTRAL).isVisible)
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
                val summaries = if (it is SwitchPreferenceCompat) listOf(it.summaryOn, it.summaryOff) else listOf(it.summary)
                assertTrue("${it.title}", summaries.none { summary -> summary.isNullOrEmpty() })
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

    /** The page and the export dialog write the same settings, so each value of the page has to be one the dialog knows. */
    @Test
    fun theExportSettingsAreTheDialogsOwn() {
        val screen = open().page().preferenceScreen
        fun list(key: Int) = screen.findPreference<ListPreference>(screen.context.getString(key))!!
        val format = list(R.string.pref_key_image_export_format)
        val size = list(R.string.pref_key_image_export_size)
        val strip = screen.findPreference<SwitchPreferenceCompat>(
            screen.context.getString(R.string.pref_key_image_export_strip_metadata)
        )!!
        assertEquals(
            listOf(null) + ImageExportFormat.entries,
            format.entryValues.map { decodeImageExportOptions(it.toString(), "", true).format }
        )
        assertEquals(ImageExportSize.entries.toList(), size.entryValues.map { decodeImageExportOptions("", it.toString(), true).size })
        assertEquals(listOf("ORIGINAL", "EDGE_4096", "EDGE_2048", "EDGE_1080"), size.entryValues.map { it.toString() })

        val before = ImageExportOptionsStore.read()
        try {
            for (options in listOf(
                ImageExportOptions(ImageExportFormat.WEBP, ImageExportSize.EDGE_2048, false), ImageExportOptions()
            )) {
                ImageExportOptionsStore.write(options)
                // What the dialog stored, in the words of the page.
                val stored = Settings.IMAGE_EXPORT_FORMAT.valueCompat to Settings.IMAGE_EXPORT_SIZE.valueCompat
                assertTrue("$stored", format.findIndexOfValue(stored.first) >= 0 && size.findIndexOfValue(stored.second) >= 0)
                assertEquals(options, decodeImageExportOptions(stored.first, stored.second, Settings.IMAGE_EXPORT_STRIP_METADATA.valueCompat))
            }
        } finally {
            ImageExportOptionsStore.write(before)
        }
        assertEquals("Die Kopie verrät nicht, wo und womit das Bild entstand", strip.summaryOn.toString())
        assertEquals("Die Kopie behält Standort und Kameradaten", strip.summaryOff.toString())
    }

    @Test
    fun theSettingsSearchFindsItsRows() {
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
