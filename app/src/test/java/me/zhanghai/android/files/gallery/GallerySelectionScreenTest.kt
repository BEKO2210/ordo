/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.time.Duration
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.LoadedRecipe
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

/** What is selected in the gallery is what the grid shows: Delete never covers a picture that left it. */
@RunWith(RobolectricTestRunner::class)
open class GallerySelectionScreenTest {
    // Recent, not 1970: on January 1 the memories row would push the last picture off the screen.
    private val now = System.currentTimeMillis()
    private val images = listOf("alpha", "beta", "gamma").mapIndexed { i, name ->
        GalleryImage("content://media/external/images/media/$i", "$name.jpg", "image/jpeg", now - i, 0,
            bucketId = "1", bucketDisplayName = "Camera", filePath = "/storage/emulated/0/DCIM/$name.jpg")
    }
    private val controller by lazy { Robolectric.buildActivity(GalleryActivity::class.java) }
    private val activity get() = controller.get()

    protected open val design = "classic"

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.DESIGN.putValue(design)
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        mockkConstructor(GalleryRepository::class)
        every { anyConstructed<GalleryRepository>().load() } returns images
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        controller.setup()
        idleMainUntil { tile("alpha") != null }
        tile("alpha")!!.performLongClick()
        idle()
        tile("beta")!!.performClick()
        idle()
        assertEquals(selectedTitle(2), activity.title)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        idle()
        unmockkConstructor(GalleryRepository::class)
        unmockkConstructor(EditRecipeStore::class)
        Settings.DESIGN.putValue("classic")
    }

    @Test
    fun homeIsHiddenUntilTheSelectionEndsEvenAfterTheMenuIsRebuilt() {
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        val home = toolbar.menu.findItem(R.id.action_home)
        assertFalse(home.isVisible)

        activity.invalidateOptionsMenu()
        idleMainUntil { toolbar.menu.findItem(R.id.action_home)?.let { it !== home } == true }
        assertFalse(toolbar.menu.findItem(R.id.action_home).isVisible)
        assertEquals(selectedTitle(2), activity.title)

        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(toolbar.menu.findItem(R.id.action_home).isVisible)
        toolbar.openMore().apply {
            assertTrue(findViewById<View>(R.id.action_home).isClickable)
            dismiss()
        }
        assertFalse(activity.findViewById<View>(R.id.selectionBar).isVisible)
        assertFalse(activity.isFinishing)
    }

    @Test
    fun aSearchKeepsOnlyThePicturesItShowsSelected() {
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_search)
        item.expandActionView()
        (item.actionView as SearchView).setQuery("beta", false)
        idleMainUntil { tile("alpha") == null }
        assertEquals(selectedTitle(1), activity.title)
        assertDeleteAsksFor(1)
        // Back in the full list, the picture that was out of sight is not selected either.
        item.collapseActionView()
        idleMainUntil { tile("alpha") != null }
        assertFalse(tile("alpha")!!.isSelected)
        assertEquals(selectedTitle(1), activity.title)
    }

    @Test
    fun selectingAHitKeepsTheSearchAndLeavingTheSelectionReturnsToIt() {
        activity.onBackPressedDispatcher.onBackPressed()
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_search)
        item.expandActionView()
        (item.actionView as SearchView).setQuery("a.jpg", false)
        idleMainUntil { tile("alpha") != null && tile("beta") != null }
        (item.actionView as SearchView).setQuery("ta.jpg", false)
        idleMainUntil { tile("alpha") == null }
        tile("beta")!!.performLongClick()
        idle()
        assertEquals(selectedTitle(1), activity.title)
        assertEquals(null, tile("alpha"))
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertTrue(item.isActionViewExpanded)
        assertEquals("ta.jpg", (item.actionView as SearchView).query.toString())
        assertFalse(tile("beta")!!.isSelected)
        assertEquals(null, tile("alpha"))
    }

    @Test
    fun theAlbumsShowNoPicturesSoNothingStaysSelected() {
        activity.findViewById<TabLayout>(R.id.tabs).getTabAt(1)!!.select()
        idle()
        assertFalse(activity.findViewById<View>(R.id.selectionBar).isVisible)
        assertEquals(activity.getString(R.string.home_category_images), activity.title)
    }

    @Test
    fun aRotationKeepsTheSelection() {
        controller.recreate()
        // The pictures and the toolbar's menu come back one after the other.
        idleMainUntil {
            tile("alpha") != null &&
                activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_home) != null
        }
        assertEquals(selectedTitle(2), activity.title)
        assertFalse(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_home).isVisible)
        assertEquals(listOf(true, true, false), listOf("alpha", "beta", "gamma").map { tile(it)!!.isSelected })
        assertDeleteAsksFor(2)
    }

    @Test
    fun sharingAnEditedSelectionAsksAndKeepsTheSelectionAcrossRotation() {
        mockkConstructor(EditRecipeStore::class)
        every { anyConstructed<EditRecipeStore>().load(any()) } answers {
            assertTrue(Looper.myLooper() != Looper.getMainLooper())
            LoadedRecipe(EditRecipe(listOf(ExposureOperation(1f))), emptyList())
        }
        activity.findViewById<View>(R.id.selectionShareButton).performClick()
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.listView?.adapter?.count == 2 }
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        assertEquals(selectedTitle(2), activity.title)
        assertEquals(0, (ShadowDialog.getLatestDialog() as AlertDialog).listView.checkedItemPosition)
        controller.recreate()
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.isShowing == true }
        assertEquals(selectedTitle(2), activity.title)
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idle()
        assertEquals(null, shadowOf(activity).nextStartedActivity)
        assertEquals(selectedTitle(2), activity.title)
    }

    private fun assertDeleteAsksFor(count: Int) {
        activity.findViewById<View>(R.id.selectionDeleteButton).performClick()
        idle()
        val message = (ShadowDialog.getLatestDialog() as AlertDialog)
            .findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertEquals(count.toString(), Regex("\\d+").find(message)?.value ?: "1")
        ShadowDialog.getLatestDialog().dismiss()
        idle()
    }

    private fun selectedTitle(count: Int) = activity.getString(R.string.file_list_select_title_format, count)

    private fun tile(name: String): View? = activity.findViewById<RecyclerView>(R.id.recyclerView).children
        .find { it.contentDescription?.startsWith("$name.jpg") == true }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
}

/** The same rules in the new design, which has its own bars around them. */
class GallerySelectionNewDesignTest : GallerySelectionScreenTest() {
    override val design = "golden"
}
