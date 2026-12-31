/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.os.Looper
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MultilineTextInputLayoutTest {
    @Test
    fun privateKeyWrapsBeforeTheFileButton() =
        checkField(R.layout.edit_sftp_server_fragment, R.id.privateKeyEdit)

    @Test
    fun bookmarkPathWrapsBeforeTheDropdown() =
        checkField(R.layout.edit_bookmark_directory_dialog, R.id.pathText)

    private fun checkField(layout: Int, id: Int) {
        useRobolectricApplication()
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        val activity = controller.get()
        activity.setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
        val form = activity.layoutInflater.inflate(layout, null)
        val edit = form.findViewById<EditText>(id)!!
        edit.setText("abcdefghijklmnopqrstuvwxyz".repeat(4))
        val widths = mutableSetOf<Pair<Int, Int>>()
        edit.viewTreeObserver.addOnPreDrawListener {
            if (edit.isShown) {
                widths += edit.layout.width to (edit.width - edit.compoundPaddingLeft - edit.compoundPaddingRight)
            }
            true
        }
        activity.setContentView(form)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        controller.pause().stop().destroy()
        assertTrue("layout and visible widths: $widths", widths.isNotEmpty() && widths.all { it.first == it.second })
    }
}
