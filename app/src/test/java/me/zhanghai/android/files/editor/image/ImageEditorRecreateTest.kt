/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.os.Looper
import java8.nio.file.Paths
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * A configuration change (display zoom, font size, rotation) can destroy the editor before the work it posted while
 * creating its view has run. That work must notice and do nothing instead of crashing (S21, 21.12.2026).
 */
@RunWith(RobolectricTestRunner::class)
class ImageEditorRecreateTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun workPostedBeforeADestroyDoesNotCrash() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("recreate.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        // The posted tool-width and crop work is still queued; the activity goes away first.
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
