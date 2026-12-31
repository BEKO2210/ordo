/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerLaunches
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class OwnWindowTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(ActivityManager::class.java)
    private val file get() = Paths.get("/storage/emulated/0/DCIM/a.jpg")

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
    }

    @After
    fun tearDown() {
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        shadowOf(manager).setAppTasks(emptyList())
    }

    private fun open(intent: Intent, path: Path = file): Intent? = runBlocking {
        var started: Intent? = null
        OwnWindow.launch(context, path, intent, path.name) { started = it }
        started
    }

    private fun image(uri: Uri) = Intent(Intent.ACTION_VIEW, uri, context, ImageViewerActivity::class.java)

    private fun task(intent: Intent): ActivityManager.AppTask {
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = intent
            numActivities = 1
        }
        return task
    }

    @Test
    fun galleryAndFileProviderUseOneWindowButEqualNamesInOtherFoldersDoNot() {
        val gallery = image(Uri.parse("content://media/external/images/media/17"))
        ImageViewerActivity.putExtras(gallery, listOf(file), 0)
        val root = open(gallery)!!
        assertSame(gallery, root)
        assertTrue(ImageViewerLaunches.acceptsPathExtras(root))
        assertTrue(OwnWindow.isDocument(root))
        val window = task(root)
        shadowOf(manager).setAppTasks(listOf(window))
        assertNull(open(image(file.fileProviderUri)))
        verify(exactly = 1) { window.moveToFront() }
        val other = Paths.get("/storage/emulated/0/Download/a.jpg")
        val second = open(image(other.fileProviderUri), other)!!
        assertNotEquals(root.getStringExtra(ShortcutTasks.EXTRA_KEY), second.getStringExtra(ShortcutTasks.EXTRA_KEY))
        val unrelated = task(second)
        shadowOf(manager).setAppTasks(listOf(window, unrelated))
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        OwnWindow.forget(context, setOf(file.toUri().toString()))
        verify(exactly = 1) { window.finishAndRemoveTask() }
        verify(exactly = 0) { unrelated.finishAndRemoveTask() }
        ImageViewerLaunches.release(root)
    }

    @Test
    @Config(sdk = [28])
    @Suppress("DEPRECATION")
    fun onlyAFileDocumentGetsTheFileNameAndViewerIcon() {
        val intent = image(file.fileProviderUri)
        assertNull(OwnWindow.description(context, intent))
        val root = open(intent)!!
        val description = OwnWindow.description(context, root)!!
        assertEquals("a.jpg", description.label)
        assertNotNull(description.icon)
        val vault = Uri.parse("content://${context.packageName}.vault/private-token")
        assertNull(OwnWindow.description(context, Intent(root).setData(vault)))
    }

    @Test
    fun neitherVaultDataNorAVaultNeighbourNorAWrappedGrantBecomesADocument() {
        val vault = "content://${context.packageName}.vault/private-token"
        val wrapped = Uri.Builder().scheme("content").authority(BuildConfig.FILE_PROVIDIER_AUTHORITY)
            .path(Uri.encode(vault)).build()
        val neighbour = image(file.fileProviderUri)
            .putExtra("${BuildConfig.APPLICATION_ID}.extra.PATH_URI_LIST", arrayListOf(file.toUri(), URI(vault)))
        ImageViewerLaunches.register(neighbour)
        val editor = Intent(Intent.ACTION_VIEW, Uri.parse(vault), context, TextEditorInternalActivity::class.java)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        for (intent in listOf(editor, image(Uri.parse(vault)), neighbour, image(wrapped),
            image(Uri.parse("content://0@${context.packageName}.vault/token")), image(Uri.parse("ordo-vault:///id")))) {
            val before = Intent(intent)
            assertSame(intent, open(intent))
            assertEquals(before.component, intent.component)
            assertEquals(before.flags, intent.flags)
            assertEquals(before.data, intent.data)
            assertFalse(intent.hasExtra(ShortcutTasks.EXTRA_KEY))
        }
        assertTrue(ImageViewerLaunches.acceptsPathExtras(neighbour))
        ImageViewerLaunches.release(neighbour)
    }

    @Test
    fun noViewerExtrasOrNewTaskForOtherAppsAndChoosers() {
        val view = Intent(Intent.ACTION_VIEW, file.fileProviderUri)
        val foreign = Intent(view).setClassName("other.app", ImageViewerActivity::class.java.name)
        for (intent in listOf(view, foreign, Intent.createChooser(view, null), FileListActivity.createViewIntent(file))) {
            val before = Intent(intent)
            assertSame(intent, open(intent))
            assertEquals(before.extras?.keySet(), intent.extras?.keySet())
            assertEquals(before.flags, intent.flags)
            assertFalse(intent.hasExtra(ShortcutTasks.EXTRA_KEY))
            assertFalse(ImageViewerLaunches.acceptsPathExtras(intent))
        }
    }
}
