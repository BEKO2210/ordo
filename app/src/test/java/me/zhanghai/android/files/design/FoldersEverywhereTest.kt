/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.os.Environment
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.home.QuickAccessAdapter
import me.zhanghai.android.files.home.QuickAccessItem
import me.zhanghai.android.files.home.QuickAccessKind
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Outside of the file list a folder is the same picture, and the classic design has none of it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w412dp-h915dp-night-420dpi")
class FoldersEverywhereTest {
    @Suppress("DEPRECATION")
    private val storage: File = Environment.getExternalStorageDirectory()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        for (name in listOf("DCIM", "Download", "Projekte")) File(storage, "$name/a.txt").apply { parentFile!!.mkdirs(); writeText("a") }
    }

    @After
    fun tearDown() {
        Settings.DESIGN.putValue("classic")
        storage.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun pictures(view: View): List<ImageView> = when (view) {
        is ImageView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { pictures(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun folders(view: View) = pictures(view).count { it.drawable is FolderDrawable }

    private fun withActivity(design: String, test: (Activity) -> Unit) {
        Settings.DESIGN.putValue(design)
        val controller = Robolectric.buildActivity(BackupActivity::class.java).setup()
        try {
            test(controller.get())
        } finally {
            controller.pause().stop().destroy()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
    }

    @Test
    fun backup() {
        for (design in listOf("golden", "classic")) withActivity(design) { activity ->
            val list = activity.findViewById<ViewGroup>(R.id.itemList)
            idleMainUntil { list.childCount > 3 }
            settleLayout(activity)
            if (design == "golden") {
                assertTrue(folders(list) >= 3)
                saveScreenshot(activity, "backup-dark")
            } else {
                assertFalse(folders(list) > 0)
            }
        }
    }

    @Test
    fun quickAccessOfTheHomeScreen() = withActivity("golden") { activity ->
        val list = RecyclerView(activity)
        list.layoutManager = GridLayoutManager(activity, 3)
        list.adapter = QuickAccessAdapter(onClick = {}, onLongClick = { _, _ -> }).apply {
            items = listOf(
                "DCIM" to R.drawable.camera_icon_white_24dp, "Download" to R.drawable.download_icon_white_24dp,
                "Projekte" to R.drawable.directory_icon_white_24dp
            ).map { (name, icon) ->
                val kind = if (name == "Projekte") {
                    QuickAccessKind.Bookmark(me.zhanghai.android.files.navigation.BookmarkDirectory(name, Paths.get("${storage.path}/$name")))
                } else {
                    QuickAccessKind.Standard(name)
                }
                QuickAccessItem(name, Paths.get("${storage.path}/$name"), icon, kind)
            }
        }
        activity.setContentView(list)
        settleLayout(activity)
        assertTrue(folders(list) == 3)
        saveScreenshot(activity, "quick-access-dark")
    }
}
