/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.result.ActivityResultLauncher
import androidx.lifecycle.ViewModelProvider
import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import java8.nio.file.Paths
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class ImageEditorLutImportTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<ImageEditorActivity>

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) runCatching { controller.pause().stop().destroy() }
    }

    class ThrowingProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = throw SecurityException("The provider refused the query")
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            throw SecurityException("The provider refused the open")
    }

    @Test
    fun aProviderThatThrowsDuringLutImportShowsAnImportError() {
        Robolectric.setupContentProvider(ThrowingProvider::class.java, AUTHORITY)
        val picture = temp.newFile("picture.png")
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(picture.path))
        controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        val fragment = controller.get().supportFragmentManager.fragments.single() as ImageEditorFragment
        val model = ViewModelProvider(fragment)[ImageEditorViewModel::class.java]
        idleMainUntil { !model.uiState.value.loading }

        val launcher = ImageEditorFragment::class.java.getDeclaredField("openLut")
            .apply { isAccessible = true }.get(fragment) as ActivityResultLauncher<Intent>
        launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT))
        val request = shadowOf(controller.get()).nextStartedActivityForResult!!
        shadowOf(controller.get()).receiveResult(
            request.intent, Activity.RESULT_OK, Intent().setData(Uri.parse("content://$AUTHORITY/look.cube"))
        )

        idleMainUntil {
            ShadowToast.getTextOfLatestToast() == controller.get().getString(R.string.image_editor_lut_import_error)
        }
        assertEquals(
            controller.get().getString(R.string.image_editor_lut_import_error),
            ShadowToast.getTextOfLatestToast()
        )
    }

    private companion object {
        const val AUTHORITY = "ordo.test.lut-import"
    }
}
