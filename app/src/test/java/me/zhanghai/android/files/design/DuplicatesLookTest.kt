/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.design

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.AnalysisActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@Config(shadows = [ShadowSyscall::class], instrumentedPackages = [SYSCALL_PACKAGE])
class DuplicatesLookTest : NewDesignScreens() {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun pageAndPermanentQuestionInBothDesigns() {
        val root = folder.newFolder("storage")
        for (place in listOf("Download", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents")) {
            File(root, "$place/OrdoFall.apk").apply {
                parentFile!!.mkdirs()
                writeBytes(ByteArray(1024) { 42 })
                setLastModified(1_750_000_000_000L)
            }
        }
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            onEach(Look.LIGHT, Look.DARK, Look.PHONE_320, Look.LARGE, Look.RTL) { look ->
                val activity = launch<AnalysisActivity>(
                    AnalysisActivity.createIntent(RuntimeEnvironment.getApplication(), root.path, "duplicates")
                )
                val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
                idleMainUntil { list.isVisible && list.adapter?.itemCount == 4 }
                shoot(activity, "$design-duplicates", look)
                list.scrollToPosition(3)
                settle(activity)
                val sent = checkNotNull(list.findViewHolderForAdapterPosition(3)).itemView
                assertEquals("OrdoFall.apk", sent.findViewById<TextView>(R.id.nameText).text.toString())
                assertTrue(sent.findViewById<TextView>(R.id.descriptionText).text.contains("WhatsApp"))
                assertTrue(sent.performLongClick())
                settle(activity)
                activity.findViewById<View>(R.id.deleteButton).performClick()
                idleMainUntil { ShadowDialog.getLatestDialog()?.isShowing == true }
                val dialog = ShadowDialog.getLatestDialog()
                try {
                    assertEquals(activity.getString(R.string.duplicate_permanent),
                        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!.text.toString())
                    val rows = dialog.findViewById<RecyclerView>(R.id.recyclerView)!!
                    assertEquals(3, rows.adapter!!.itemCount)
                    shoot(activity, "$design-duplicates-question", look, checkNotNull(dialog.window))
                    assertTrue(rows.height > 0)
                    assertTrue(rows.getChildAt(0).contentDescription.contains("Download"))
                    rows.scrollToPosition(1)
                    settle(activity)
                    val away = checkNotNull(rows.findViewHolderForAdapterPosition(1)).itemView
                    val documents = activity.getString(R.string.navigation_standard_directory_documents)
                    assertEquals("WhatsApp › $documents", away.findViewById<TextView>(R.id.descriptionText).text.toString())
                } finally {
                    dialog.dismiss()
                }
            }
        }
    }
}
