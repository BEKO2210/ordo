/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Environment
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.recyclerview.widget.RecyclerView
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.MusicLauncherScreenTest.FakeMediaStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * One back leads from every tile of the home screen to the home screen again, in both designs. A category lies on the default
 * folder without showing it: back walked up from there, one level at a time, and each time the same list loaded again (#621).
 */
class CategoryBackTest : NewDesignScreens() {
    private val context get() = RuntimeEnvironment.getApplication()
    private val titles = HomeCategory.entries.map { it.titleRes } +
        listOf(R.string.navigation_apps, R.string.navigation_trash)

    private lateinit var oldDefault: Path

    @Before
    fun setUp() {
        oldDefault = Settings.FILE_LIST_DEFAULT_DIRECTORY.valueCompat
        @Suppress("DEPRECATION")
        val storage = Paths.get(Environment.getExternalStorageDirectory().absolutePath)
        Settings.FILE_LIST_DEFAULT_DIRECTORY.putValue(storage.resolve("DCIM").resolve("Camera"))
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", true).commit()
        // Robolectric connects every bound service with a null name, which Media3 rejects; this one never answers.
        shadowOf(context).setComponentNameAndServiceForBindService(
            ComponentName(context, AudioPlaybackService::class.java), Binder()
        )
        Robolectric.setupContentProvider(FakeMediaStore::class.java, MediaStore.AUTHORITY)
        FakeMediaStore.songs = listOf(
            mapOf(
                MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/a.mp3", MediaStore.Audio.Media.TITLE to "A",
                MediaStore.Audio.Media.ARTIST to "B", MediaStore.Audio.Media.ALBUM to "C",
                MediaStore.Audio.Media.MIME_TYPE to "audio/mpeg", MediaStore.Audio.Media.DURATION to 185_000L
            )
        )
    }

    @After
    fun tearDown() {
        Settings.FILE_LIST_DEFAULT_DIRECTORY.putValue(oldDefault)
        FakeMediaStore.songs = emptyList()
    }

    private fun setStorageAccess(allowed: Boolean) =
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", context.applicationInfo.uid, context.packageName,
            if (allowed) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED
        )

    /** What each tile starts, by the tile's name. */
    private fun tileIntents(design: String): Map<String, Intent> {
        Settings.DESIGN.putValue(design)
        val home = launch<HomeActivity>(Intent(context, HomeActivity::class.java).setAction(HomeActivity.ACTION_HOME))
        fun tiles() = (home.findViewById<RecyclerView>(R.id.categoryList)?.adapter as? TileAdapter)?.items.orEmpty()
        idleMainUntil { tiles().map { it.titleRes }.containsAll(titles) }
        shadowOf(home).clearNextStartedActivities()
        return titles.associate { title ->
            tiles().first { it.titleRes == title }.onClick()
            context.getString(title) to shadowOf(home).nextStartedActivity
        }.also { closeAll() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    /** How many backs each tile's screen takes, loaded and untouched, by the tile's name. */
    private fun backs(design: String, returned: Boolean = false): Map<String, Int> =
        tileIntents(design).mapValues { (_, intent) ->
            val type = Class.forName(intent.component!!.className).asSubclass(Activity::class.java)
            val controller = Robolectric.buildActivity(type, intent).setup().also { controllers += it }
            val activity = controller.get() as ComponentActivity
            repeat(10) {
                idle()
                Thread.sleep(10)
            }
            if (returned) {
                controller.pause().stop().restart().start().resume()
                idle()
            }
            var backs = 0
            while (!activity.isFinishing && backs < 10) {
                activity.onBackPressedDispatcher.onBackPressed()
                backs++
                idle()
            }
            closeAll()
            backs
        }

    private val once get() = titles.associate { context.getString(it) to 1 }

    @Test
    fun oneBackLeavesEveryCategoryInTheNewDesign() = assertEquals(once, backs("golden"))

    @Test
    fun oneBackLeavesEveryCategoryInTheClassicDesign() = assertEquals(once, backs("classic"))

    @Test
    fun oneBackLeavesEveryCategoryAfterAnotherAppWasInFront() {
        for (design in listOf("golden", "classic")) assertEquals(design, once, backs(design, returned = true))
    }

    @Test
    fun oneBackLeavesEveryCategoryWithoutStorageAccess() {
        setStorageAccess(false)
        for (design in listOf("golden", "classic")) assertEquals(design, once, backs(design))
    }
}
