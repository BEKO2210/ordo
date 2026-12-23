/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * A −/+ step can still arrive after the Look is gone: the button's repeat keeps running when the "None" tile is
 * tapped under a second finger. With no Look there is no strength to set; it used to throw "Required value was null."
 */
@RunWith(RobolectricTestRunner::class)
class LookStrengthWithoutLookTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSnackbarManager()
    }

    @Test
    fun stepWithoutALookDoesNothing() {
        useRobolectricApplication()
        resetSnackbarManager()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("look.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .also { controller = it }.setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<ViewGroup>(R.id.toolRow).children.single { it.tag.toString() == "LOOKS" }
            .performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val plus = activity.findViewById<View>(R.id.plus)
        // No Look is chosen on a fresh picture, so the button rests.
        assertFalse(plus.isEnabled)

        // What the held button's repeat does on its next turn.
        plus.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
