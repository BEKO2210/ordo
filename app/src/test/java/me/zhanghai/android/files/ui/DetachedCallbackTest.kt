/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.os.Looper
import android.view.View
import android.widget.EditText
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandSheetFragment
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Work a screen posts to its view can run after a configuration change has destroyed the screen. It must notice and do
 * nothing instead of asking the detached fragment for its context (see ImageEditorRecreateTest).
 */
@RunWith(RobolectricTestRunner::class)
class DetachedCallbackTest {
    @Test
    fun backupFormFocusRevealPostedBeforeADestroyDoesNotCrash() {
        useRobolectricApplication()
        val controller = Robolectric.buildActivity(BackupActivity::class.java).setup()
        val root = controller.get().supportFragmentManager.fragments.first().requireView()
        // The bar's layout listener posts the reveal once a field has focus.
        root.findViewById<EditText>(R.id.passwordEdit)?.requestFocus()
        root.findViewById<View>(R.id.startBar).requestLayout()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun commandSheetKeyboardPostedBeforeADestroyDoesNotCrash() {
        useRobolectricApplication()
        val controller = Robolectric.buildActivity(BackupActivity::class.java).setup()
        val sheet = CommandSheetFragment()
        sheet.show(controller.get().supportFragmentManager, CommandSheetFragment.TAG)
        shadowOf(Looper.getMainLooper()).idle()
        // The sheet asks for the keyboard in a post of its own; the activity goes away first.
        CommandSheetFragment::class.java.getDeclaredMethod("showInput").apply { isAccessible = true }.invoke(sheet)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
