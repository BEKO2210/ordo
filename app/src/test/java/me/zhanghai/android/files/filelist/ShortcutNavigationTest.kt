/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager
import me.zhanghai.android.files.file.MimeType
import kotlinx.coroutines.runBlocking
import android.os.Parcel
import android.app.Activity
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.content.pm.ActivityInfo
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java8.nio.file.Paths
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import me.zhanghai.android.files.home.HomeActivity
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.extraPath
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ShortcutNavigationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        useRobolectricApplication()
        me.zhanghai.android.files.theme.night.NightModeHelper.initialize(context)
    }

    private fun openFolder(name: String): Intent {
        val controller = Robolectric.buildActivity(FileListLaunchActivity::class.java,
            FileListActivity.createLaunchIntent(Paths.get(name))).create()
        try {
            idleMainUntil { controller.get().isFinishing }
            return checkNotNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(sdk = [28])
    fun foldersHaveDistinctDocumentIdentitiesAndFreshOneTimeStamps() {
        val first = openFolder("/storage/emulated/0/Pictures")
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = first
            numActivities = 1
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        val second = openFolder("/storage/emulated/0/Documents")
        assertNotEquals(first.data, second.data)
        verify(exactly = 0) { task.moveToFront() }
        for (intent in listOf(first, second)) {
            assertEquals(FileListActivity::class.java.name, intent.component!!.className)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
            assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS)
            assertEquals(0, intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
            assertTrue(FileListOrigin.admit(intent).second)
            assertFalse(FileListOrigin.admit(intent).second)
        }
    }

    @Test
    @Config(sdk = [28])
    fun theSamePinnedFolderBringsItsWholeWindowBackWithoutClearingAnEditor() {
        val path = "/storage/emulated/0/Pictures"
        val root = openFolder(path)
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = root
            numActivities = 2
            topActivity = ComponentName(context, "me.zhanghai.android.files.viewer.text.TextEditorActivity")
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        val oldShortcut = Intent(context, FileListLaunchActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply { extraPath = Paths.get(path) }
        val controller = Robolectric.buildActivity(FileListLaunchActivity::class.java, oldShortcut).create()
        try {
            idleMainUntil { controller.get().isFinishing }
            verify(exactly = 1) { task.moveToFront() }
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(sdk = [28])
    fun aFinishedDocumentIsOpenedWithAFreshStampInsteadOfReplayingItsOldIntent() {
        val path = "/storage/emulated/0/Pictures"
        val old = openFolder(path)
        assertTrue(FileListOrigin.admit(old).second)
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = old
            numActivities = 0
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        val opened = openFolder(path)
        assertEquals(old.data, opened.data)
        assertNotEquals(old.getStringExtra(FileListOrigin.EXTRA), opened.getStringExtra(FileListOrigin.EXTRA))
        assertTrue(FileListOrigin.admit(opened).second)
        assertFalse(FileListOrigin.admit(opened).second)
        verify(exactly = 0) { task.moveToFront() }
    }

    @Test
    @Config(sdk = [28])
    fun anotherAppsIntentIsNotStartedAgainAsItCame() {
        val foreign = Intent(context, FileListActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("file:///storage/emulated/0/Pictures"), "inode/directory")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            .putExtra("anything", Intent("evil"))
            .apply { clipData = ClipData.newRawUri(null, Uri.parse("content://other/1")) }
        val controller = Robolectric.buildActivity(FileListActivity::class.java, foreign).create()
        try {
            idleMainUntil { controller.get().isFinishing }
            val started = checkNotNull(shadowOf(controller.get()).nextStartedActivity)
            assertEquals(Paths.get("/storage/emulated/0/Pictures"), started.extraPath)
            assertFalse(started.hasExtra("anything"))
            assertNull(started.clipData)
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, started.flags and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            assertFalse(FileListOrigin.admit(started).second)
        } finally {
            controller.destroy()
        }
    }

    /**
     * Android 7 crashed here while a "file exists" dialog stood in a window of its own: before Android 13 the first look into
     * the extras of a window's intent reads all of them, and the system does not know Ordo's own classes (29.12.2026).
     */
    @Test
    @Config(sdk = [24, 28, 31])
    fun aDialogWithDataOfItsOwnDoesNotStandInTheWayOfAFolder() {
        fun window(intent: Intent): ActivityManager.AppTask {
            val parcel = Parcel.obtain()
            intent.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val task = mockk<ActivityManager.AppTask>(relaxed = true)
            every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
                baseIntent = Intent.CREATOR.createFromParcel(parcel)
                    .apply { setExtrasClassLoader(object : ClassLoader(null) {}) }
                numActivities = 1
            }
            return task
        }
        val key = "folder:file:///storage/emulated/0/Pictures"
        val folder = window(Intent().putExtra(ShortcutTasks.EXTRA_KEY, key))
        val dialog = window(Intent().putExtra("question", MimeType.GENERIC))
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(dialog, folder))
        val controller = Robolectric.buildActivity(Activity::class.java)
        assertTrue(runBlocking { ShortcutTasks.resume(controller.get(), key) })
        verify(exactly = 1) { folder.moveToFront() }
    }

    /** Folder A, folder B and A again from another app: A must be seen, not B (Galaxy S21 and Tab S9, 29.12.2026). */
    @Test
    @Config(sdk = [28])
    fun aFolderAnotherAppAsksForAgainIsShownAndNotOnlyItsOldWindow() {
        fun ask(tasks: List<ActivityManager.AppTask>): Intent? {
            shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(tasks)
            val controller = Robolectric.buildActivity(FileListActivity::class.java,
                Intent(context, FileListActivity::class.java).setAction(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("file:///storage/emulated/0/Pictures"), "inode/directory")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).create()
            try {
                idleMainUntil { controller.get().isFinishing }
                return shadowOf(controller.get()).nextStartedActivity
            } finally {
                controller.destroy()
            }
        }
        val first = checkNotNull(ask(emptyList()))
        assertTrue(first.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = first
            numActivities = 2
        }
        assertNull(ask(listOf(task)))
        val shown = slot<Intent>()
        verify(exactly = 1) { task.startActivity(any(), capture(shown), null) }
        verify(exactly = 0) { task.moveToFront() }
        assertEquals(Paths.get("/storage/emulated/0/Pictures"), shown.captured.extraPath)
        assertEquals(0, shown.captured.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        assertFalse(FileListOrigin.admit(shown.captured).second)
        // What is started there is the folder itself, not another way round.
        val controller = Robolectric.buildActivity(FileListActivity::class.java, shown.captured).create()
        try {
            assertFalse(controller.get().isFinishing)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(sdk = [24, 25, 28])
    fun foreignTaskFlagsCannotResumeTheEditorAboveAPinnedFolder() {
        val path = Paths.get("/storage/emulated/0/Pictures")
        val key = "folder:${path.toUri()}"
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = Intent(context, FileListActivity::class.java).putExtra(ShortcutTasks.EXTRA_KEY, key)
            topActivity = ComponentName(context, "me.zhanghai.android.files.viewer.text.TextEditorActivity")
            numActivities = 2
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        fun route(intent: Intent) {
            val controller = Robolectric.buildActivity(FileListActivity::class.java, intent).create()
            try {
                idleMainUntil { controller.get().isFinishing }
                assertNull(shadowOf(controller.get()).nextStartedActivity)
            } finally {
                controller.destroy()
            }
        }
        val foreign = Intent(context, FileListActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            .apply { extraPath = path }
        route(foreign)
        val shown = slot<Intent>()
        verify(exactly = 1) { task.startActivity(any(), capture(shown), null) }
        assertEquals(path, shown.captured.extraPath)
        assertFalse(FileListOrigin.admit(shown.captured).second)
        verify(exactly = 0) { task.moveToFront() }

        if (android.os.Build.VERSION.SDK_INT < 26) {
            val other = FileListActivity.createLaunchIntent(Paths.get("/storage/emulated/0/Other"))
            route(other.apply { extraPath = path })
            verify(exactly = 0) { task.moveToFront() }
            val pin = FileListActivity.createLaunchIntent(path)
            route(Intent(pin))
            route(Intent(pin))
            verify(exactly = 2) { task.moveToFront() }
            assertFalse(FileListOrigin.admit(pin).second)
        }
    }

    @Test
    @Config(sdk = [24])
    fun oldPinnedShortcutsAreRoutedOnAndroidSevenWithoutBecomingTrusted() {
        val path = Paths.get("/storage/emulated/0/Pictures")
        val oldShortcut = Intent(context, FileListActivity::class.java).setAction(Intent.ACTION_VIEW)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply { extraPath = path }
        val controller = Robolectric.buildActivity(FileListActivity::class.java, oldShortcut).create()
        try {
            idleMainUntil { controller.get().isFinishing }
            val opened = shadowOf(controller.get()).nextStartedActivity!!
            assertEquals(path, opened.extraPath)
            assertNotNull(opened.data)
            assertTrue(opened.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
            assertEquals(0, opened.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
            assertFalse(FileListOrigin.admit(opened).second)
            val newShortcut = FileListActivity.createLaunchIntent(path)
            assertEquals(FileListActivity::class.java.name, newShortcut.component!!.className)
            assertFalse(newShortcut.hasExtra(FileListOrigin.EXTRA))
            assertEquals(0, newShortcut.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
        } finally {
            controller.destroy()
        }
    }

    @Test
    @Config(sdk = [24])
    fun rotationDuringLegacyShortcutRoutingStillOpensExactlyOneUntrustedWindow() {
        val entered = AtomicBoolean()
        val release = CountDownLatch(1)
        val unrelated = mockk<ActivityManager.AppTask>()
        every { unrelated.taskInfo } answers {
            entered.set(true)
            check(release.await(10, TimeUnit.SECONDS))
            ActivityManager.RecentTaskInfo().apply { baseIntent = Intent() }
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(unrelated))
        val controller = Robolectric.buildActivity(FileListActivity::class.java,
            FileListActivity.createLaunchIntent(Paths.get("/storage/emulated/0/Pictures"))).setup()
        try {
            idleMainUntil { entered.get() }
            controller.recreate()
            release.countDown()
            idleMainUntil { controller.get().isFinishing }
            val opened = shadowOf(controller.get()).nextStartedActivity!!
            assertFalse(FileListOrigin.admit(opened).second)
            assertTrue(opened.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {
            release.countDown()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun mainAliasesShareTheHomeTaskAndShortcutEntrypointsCannotClaimItsAffinity() {
        val manager = context.packageManager
        val home = manager.getActivityInfo(ComponentName(context, HomeActivity::class.java), 0)
        assertEquals("${context.packageName}.home", home.taskAffinity)
        for (name in listOf("Alias", "Teal", "Green", "Amber", "Red", "Pink", "Violet", "Graphite")) {
            val alias = manager.getActivityInfo(ComponentName(context,
                "me.zhanghai.android.files.launcher.Home$name"), android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS)
            assertEquals(HomeActivity::class.java.name, alias.targetActivity)
            assertEquals(home.taskAffinity, alias.taskAffinity)
        }
        for (type in listOf(FileListActivity::class.java, FileListLaunchActivity::class.java, OpenFileActivity::class.java)) {
            val info = manager.getActivityInfo(ComponentName(context, type), 0)
            assertTrue(info.taskAffinity.isNullOrEmpty())
            if (type != OpenFileActivity::class.java) assertEquals(ActivityInfo.DOCUMENT_LAUNCH_NONE, info.documentLaunchMode)
        }
    }
}
