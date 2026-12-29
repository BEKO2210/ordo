/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Intent
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.*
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

@RunWith(RobolectricTestRunner::class)
class HomeEditedShareTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var controller: ActivityController<AppCompatActivity>

    @Before fun setUp() {
        useRobolectricApplication()
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        mockkConstructor(HomeRepository::class)
        every { anyConstructed<HomeRepository>().loadQuickAccess() } returns emptyList()
        every { anyConstructed<HomeRepository>().loadStorages() } returns emptyList()
        every { anyConstructed<HomeRepository>().load(any(), any()) } returns HomeState(isLoading = false)
        every { anyConstructed<HomeRepository>().loadCounts(any()) } answers { firstArg() }
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
    }

    @After fun tearDown() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        unmockkConstructor(HomeRepository::class)
    }

    @Test fun recentOpenWithAllowsSavingTheOriginal() {
        val path = Paths.get(folder.newFile("report.docx").path)
        val file = mockk<FileItem>()
        every { file.path } returns path
        every { file.mimeType } returns MimeType.ANY
        val fragment = HomeFragment()
        val activity = controller.get()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        val action = HomeFragment::class.java.getDeclaredMethod("onRecentFileAction", Int::class.javaPrimitiveType, FileItem::class.java)
            .apply { isAccessible = true }
        assertEquals(true, action.invoke(fragment, R.id.action_open_with, file))
        val view = shadowOf(activity).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(path.fileProviderUri, view.data)
        assertTrue(view.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    @Test fun recentFileShareCannotHandOutAnEditedOriginalWithoutTheChoice() {
        val image = folder.newFile("private.png")
        File(image.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        val path = Paths.get(image.path)
        val file = mockk<FileItem>()
        every { file.path } returns path
        every { file.mimeType } returns MimeType("image/png")
        val fragment = HomeFragment()
        val activity = controller.get()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        val action = HomeFragment::class.java.getDeclaredMethod("onRecentFileAction", Int::class.javaPrimitiveType, FileItem::class.java)
            .apply { isAccessible = true }
        assertEquals(true, action.invoke(fragment, R.id.action_share, file))
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.listView?.adapter?.count == 2 }
        assertNull(shadowOf(activity).nextStartedActivity)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(0, dialog.listView.checkedItemPosition)
        dialog.listView.performItemClick(null, 1, 1)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        var chooser: Intent? = null
        idleMainUntil { chooser = chooser ?: shadowOf(activity).nextStartedActivity; chooser != null }
        assertEquals(path.fileProviderUri, chooser!!.clipData!!.getItemAt(0).uri)
    }
}
