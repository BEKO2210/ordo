/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.GravityCompat
import androidx.core.view.children
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.RandomAccessFile
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.ai.CommandSheetFragment
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.home.HomeActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.storage.StorageListActivity
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.util.getColorByAttr
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowStatFs

/** The classic design by day and by night, on a phone. */
class ClassicLookTest : NewDesignScreens() {
    @Suppress("DEPRECATION")
    private val root: File = Environment.getExternalStorageDirectory()

    @Before
    fun setUpClassic() {
        Settings.DESIGN.putValue("classic")
        for (name in listOf("DCIM", "Documents", "Download", "Movies", "Music", "Pictures")) File(root, name).mkdirs()
        for ((name, kilobytes) in listOf("Mietvertrag.pdf" to 1_840, "Haushalt.xlsx" to 48, "Fotos.zip" to 318_000, "Musik.mp3" to 4_100,
            "Notiz.txt" to 2, "Film.mp4" to 912_000)) {
            RandomAccessFile(File(root, name), "rw").use { it.setLength(kilobytes * 1_000L) }
        }
        RuntimeEnvironment.getApplication().getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", true).commit()
        ShadowStatFs.registerStats(root, 31_250_000, 10_000_000, 10_000_000)
    }

    private fun latest(): Dialog = ShadowDialog.getLatestDialog()

    private fun classic(name: String, activity: Activity, look: Look, window: Window? = null, sound: Boolean = false) =
        shoot(activity, "classic-$name", look, window, sound)

    @Test
    fun home() = onEach(Look.LIGHT, Look.DARK) { look ->
        val activity = launch<HomeActivity>()
        idleMainUntil { activity.findViewById<View>(R.id.scrollView) != null }
        idleMainUntil { (activity.findViewById<RecyclerView>(R.id.storageList).adapter?.itemCount ?: 0) > 0 }
        // The pictures show the grid as it is once it has come in.
        activity.findViewById<RecyclerView>(R.id.categoryList).run { layoutAnimation = null; clearAnimation() }
        classic("home", activity, look)
        activity.findViewById<View>(R.id.scrollView).scrollBy(0, 5_000)
        classic("home-end", activity, look)
    }

    @Test
    fun drawer() = onEach(Look.LIGHT, Look.DARK) { look ->
        val activity = launch<FileListActivity>(FileListActivity.createViewIntent(Paths.get(root.path)))
        settle(activity)
        activity.findViewById<View>(R.id.navigationFragment).findViewById<RecyclerView>(R.id.recyclerView).scrollToPosition(0)
        fun find(view: View): DrawerLayout? = view as? DrawerLayout
            ?: (view as? ViewGroup)?.children?.firstNotNullOfOrNull(::find)
        find(activity.window.decorView)!!.openDrawer(GravityCompat.START, false)
        settle(activity)
        classic("drawer", activity, look)
    }

    @Test
    fun settings() = onEach(Look.LIGHT, Look.DARK) { look ->
        classic("settings", launch<SettingsActivity>(), look)
        for (section in listOf(SettingsActivity.SECTION_APPEARANCE)) {
            classic("settings-$section", launch<SettingsActivity>(SettingsActivity.createIntent(section)), look)
        }
    }

    @Test
    fun assistant() {
        File(root, "Download/Rechnung.pdf").writeText("x")
        reportMemory(3_700_000_000L)
        onEach(Look.LIGHT, Look.DARK, Look.PHONE_320, Look.LARGE, Look.LANDSCAPE) { look ->
            val activity = launch<AboutActivity>()
            CommandSheetFragment().show(activity.supportFragmentManager, "setup")
            idleMainUntil { latest().findViewById<TextView>(R.id.checkRam)?.text?.isNotEmpty() == true }
            classic("assistant-setup", activity, look, latest().window)
            val surface = activity.getColorByAttr(com.google.android.material.R.attr.colorSurface)
            for (id in listOf(R.id.checkRam, R.id.checkSpace, R.id.checkDevice)) {
                for (icon in latest().findViewById<TextView>(id).compoundDrawablesRelative.filterNotNull()) {
                    val pixels = IntArray(48 * 48).also { icon.toBitmap(48, 48).getPixels(it, 0, 48, 0, 0, 48, 48) }
                    val contrast = pixels.filter { Color.alpha(it) == 255 }.maxOf { ColorUtils.calculateContrast(it, surface) }
                    assertTrue("$look: $contrast", contrast >= 3)
                }
            }
            latest().dismiss()
            val sheet = CommandSheetFragment.withPlan(
                "Verschiebe die PDFs aus Download nach Dokumente", CommandPlan("move", "Download", "Documents", extensions = listOf("pdf"))
            )
            sheet.show(activity.supportFragmentManager, CommandSheetFragment.TAG)
            idleMainUntil { sheet.view?.findViewById<View>(R.id.previewCard)?.isShown == true }
            sheet.requireView().findViewById<View>(R.id.previewCard).requestLayout()
            classic("assistant-preview", activity, look, latest().window)
        }
    }

    @Test
    fun dialogsAndPages() = onEach(Look.LIGHT, Look.DARK) { look ->
        val activity = launch<AboutActivity>()
        classic("about", activity, look)
        MaterialAlertDialogBuilder(activity).setTitle(R.string.trash_empty_action)
            .setMessage(activity.resources.getQuantityString(R.plurals.trash_delete_message_format, 4, 4))
            .setPositiveButton(R.string.trash_delete_permanently_action, null)
            .setNegativeButton(android.R.string.cancel, null).show()
        classic("dialog", activity, look, latest().window)
        latest().dismiss()
        classic("storages", launch<StorageListActivity>(), look)
        classic("trash", launch<TrashActivity>(), look)
    }
}
