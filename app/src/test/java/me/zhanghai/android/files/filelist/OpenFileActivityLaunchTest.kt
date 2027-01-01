/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import android.app.Activity
import android.app.ActivityManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.bottomsheet.BottomSheetDialog
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashStorageTest
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathUri
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.fileShortcutId
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/** OpenFileActivity, the exported target of file shortcuts: which files it opens, in which viewer, and for whom. */
@RunWith(RobolectricTestRunner::class)
class OpenFileActivityLaunchTest {
    private lateinit var root: String
    private lateinit var controller: ActivityController<out OpenFileActivity>
    private val controllers = mutableListOf<ActivityController<out OpenFileActivity>>()

    private val activity: OpenFileActivity
        get() = controller.get()

    @Before
    fun setUp() {
        useRobolectricApplication()
        // As the app does at start: without it NightModeHelper keeps every activity of every test (3 MB each).
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        @Suppress("DEPRECATION")
        root = Environment.getExternalStorageDirectory().path
        File(root).mkdirs()
        TrashStorageTest.mockStorageRoot(root)
        // Android/media under the test root is what it is under the device's storage.
        every { Trash.isSharedMedia(any()) } answers {
            val path = firstArg<String>()
            if (path.startsWith("$root/")) {
                Trash.isSharedMedia("/storage/emulated/0" + path.substring(root.length))
            } else {
                callOriginal()
            }
        }
    }

    @After
    fun tearDown() {
        controllers.forEach { it.pause().stop().destroy() }
        unmockkObject(Trash)
        File(root, "Download").deleteRecursively()
        File(root, "Android").deleteRecursively()
    }

    private fun shared(relativePath: String): File =
        File(root, relativePath).apply {
            parentFile!!.mkdirs()
            writeText("x")
        }

    private fun open(intent: Intent) {
        controller = if (intent.component?.className == OpenFileLaunchActivity::class.java.name) {
            Robolectric.buildActivity(OpenFileLaunchActivity::class.java, intent).setup()
        } else {
            Robolectric.buildActivity(OpenFileActivity::class.java, intent).setup()
        }
        controllers += controller
    }

    private fun openAndWait(file: File, own: Boolean = false) {
        val path = Paths.get(file.path)
        open(
            if (own) {
                OpenFileActivity.createOwnIntent(path, MimeType.ANY)
            } else {
                OpenFileActivity.createIntent(path, MimeType.ANY)
            }
        )
        idleMainUntil { activity.isFinishing || ShadowDialog.getLatestDialog()?.isShowing == true }
    }

    private fun started(): Intent? = shadowOf(activity).nextStartedActivity

    private fun unavailableToastShown() =
        ShadowToast.getTextOfLatestToast() == activity.getString(R.string.file_open_unavailable)

    @Test
    fun recentFileReusesItsWindowOnlyWhenEnabled() {
        val file = shared("Download/recent.pdf")
        openAndWait(file, own = true)
        val ordinary = started()!!
        assertEquals(0, ordinary.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        assertFalse(ordinary.hasExtra(ShortcutTasks.EXTRA_KEY))
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
        try {
            openAndWait(file, own = true)
            val document = started()!!
            assertTrue(OwnWindow.isDocument(document))
            assertEquals(ordinary.data, document.data)
            assertTrue(FileListOrigin.admit(document).second)
            val task = mockk<ActivityManager.AppTask>(relaxed = true)
            every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
                baseIntent = document
                numActivities = 2
            }
            shadowOf(RuntimeEnvironment.getApplication().getSystemService(ActivityManager::class.java))
                .setAppTasks(listOf(task))
            openAndWait(file, own = true)
            verify(exactly = 1) { task.moveToFront() }
            assertNull(started())
            openAndWait(shared("Download/other.pdf"), own = true)
            assertTrue(OwnWindow.isDocument(started()!!))
            verify(exactly = 1) { task.moveToFront() }
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        }
    }

    @Test
    fun aFileShortcutReusesItsEditorWindowEvenWhenTheFileHasGoneAway() {
        val file = shared("Download/draft.txt")
        openAndWait(file)
        val editor = started()!!
        assertTrue(editor.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
        assertEquals(0, editor.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        assertEquals(0, editor.flags and Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS)
        assertEquals(0, editor.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = editor
            numActivities = 1
        }
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(ActivityManager::class.java))
            .setAppTasks(listOf(task))
        assertTrue(file.delete())
        openAndWait(file)
        verify(exactly = 1) { task.moveToFront() }
        assertNull(started())
    }

    @Test
    fun anIntentWithoutAPathClosesAtOnce() {
        open(Intent(RuntimeEnvironment.getApplication(), OpenFileActivity::class.java))

        assertTrue(activity.isFinishing)
        assertNull(started())
    }

    @Test
    fun aTextFileOpensInTheEditorAsAFileUri() {
        val file = shared("Download/notes.txt")

        openAndWait(file)

        val intent = started()!!
        assertEquals(TextEditorActivity::class.java.name, intent.component!!.className)
        assertEquals(Uri.fromFile(File(file.canonicalPath)), intent.data)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun audioOnlyWebmFromRecentFilesOpensInMusic() {
        val file = shared("Download/music.webm")
        val format = android.media.MediaFormat.createAudioFormat("audio/opus", 48000, 2)
        org.robolectric.shadows.ShadowMediaExtractor.addTrack(
            org.robolectric.shadows.util.DataSource.toDataSource(file.canonicalPath), format, byteArrayOf()
        )
        openAndWait(file, own = true)
        assertEquals(AudioPlayerActivity::class.java.name, started()!!.component?.className)
    }

    @Test
    fun eachMediaTypeOpensInOrdosOwnViewer() {
        val cases = listOf(
            "photo.jpg" to ImageViewerActivity::class.java,
            "paper.pdf" to PdfViewerActivity::class.java,
            "song.mp3" to AudioPlayerActivity::class.java,
            "clip.mp4" to VideoPlayerActivity::class.java
        )
        for ((name, viewer) in cases) {
            val file = shared("Download/$name")
            openAndWait(file)

            val intent = started()!!
            assertEquals(name, viewer.name, intent.component!!.className)
            val path = Paths.get(file.canonicalPath)
            assertEquals(name, path.fileProviderUri, intent.data)
            assertEquals(name, path, intent.extraPath)
        }
    }

    @Test
    fun aTypeWithoutAnOrdoViewerGoesToAnotherAppOnlyForOrdo() {
        val file = shared("Download/report.docx")

        // Another app registered for .docx would get a read grant to any file a caller names.
        openAndWait(file)
        assertNull(started())
        assertTrue(unavailableToastShown())
        assertTrue(activity.isFinishing)

        openAndWait(file, own = true)
        val intent = started()!!
        assertNull(intent.component)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(Paths.get(file.canonicalPath).fileProviderUri, intent.data)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        assertNull(intent.extraPathUri)
    }

    @Test
    fun pickingOrdoTextForACalendarInAndroidOpensItOnce() {
        val file = shared("Download/meeting.ics")
        installViewerFor(file, "text/calendar")
        openAndWait(file, own = true)
        val view = started()!!
        assertNull(view.component)
        assertEquals("text/calendar", view.type)

        val picked = Robolectric.buildActivity(
            TextEditorActivity::class.java, view.setClass(activity, TextEditorActivity::class.java)
        ).create()
        try {
            assertTrue(picked.get().isFinishing)
            val back = shadowOf(picked.get()).nextStartedActivity
            assertEquals(OpenFileActivity::class.java.name, back.component?.className)
            open(back)
            idleMainUntil { activity.isFinishing }
            val editor = started()!!
            assertEquals(TextEditorActivity::class.java.name, editor.component?.className)
            assertEquals(Uri.fromFile(file.canonicalFile), editor.data)
        } finally {
            picked.destroy()
        }
    }

    @Test
    fun aTextRecognisedByNameCanStillGoToTheChosenApp() {
        for ((name, type) in mapOf("data.csv" to "text/csv", "index.html" to "text/html",
            "index.htm" to "text/html", "index.xhtml" to "application/xhtml+xml")) {
            val file = shared("Download/$name")
            installViewerFor(file, type)
            val before = Settings.OPEN_IN_OTHER_APPS.valueCompat
            try {
                Settings.OPEN_IN_OTHER_APPS.putValue(emptySet())
                openAndWait(file, own = true)
                val direct = started()!!
                if (name == "data.csv") {
                    assertEquals(TextEditorActivity::class.java.name, direct.component?.className)
                } else {
                    assertNull(direct.component)
                    assertEquals(type, direct.type)
                    assertNull(direct.extraPathUri)
                }
                Settings.OPEN_IN_OTHER_APPS.putValue(setOf("TEXT"))
                openAndWait(file, own = true)
                val external = started()!!
                assertNull(external.component)
                assertEquals(type, external.type)
                assertNull(external.extraPathUri)
            } finally {
                Settings.OPEN_IN_OTHER_APPS.putValue(before)
            }
        }
    }

    private fun installViewerFor(file: File, mimeType: String) =
        installViewerFor(Paths.get(file.canonicalPath).fileProviderUri, mimeType)

    /** A shortcut as the launcher keeps it, before or after migration. */
    private fun pin(file: File, legacy: Boolean = false) {
        val app = RuntimeEnvironment.getApplication()
        val manager = app.getSystemService(ShortcutManager::class.java)
        shadowOf(manager).setIsRequestPinShortcutSupported(true)
        val path = Paths.get(file.path)
        val intent = if (legacy) OpenFileActivity.createIntent(path, MimeType.ANY)
            else OpenFileActivity.createShortcutIntent(path, MimeType.ANY)
        assertTrue(manager.requestPinShortcut(
            ShortcutInfo.Builder(app, fileShortcutId(path)).setShortLabel(file.name).setIntent(intent).build(), null
        ))
    }

    /** What the launcher starts for the shortcut of [file]. */
    private fun tapPin(file: File) {
        val manager = RuntimeEnvironment.getApplication().getSystemService(ShortcutManager::class.java)
        open(manager.pinnedShortcuts.single { it.id == fileShortcutId(Paths.get(file.path)) }.intent!!)
        idleMainUntil { activity.isFinishing }
    }

    /** #629: the kind was given to other apps, the icon on the home screen still opened Ordo's viewer. */
    @Test
    @Config(sdk = [33])
    fun aPinnedTransportStreamUsesItsVideoViewerEvenWithAnOldWindow() {
        val file = shared("Download/pinned.ts")
        file.writeBytes(ByteArray(3 * 188) { if (it % 188 == 0) 0x47 else 0 })
        installViewerFor(file, "video/mp2t")
        pin(file)
        // Its window from before the choice must not come back instead.
        val task = mockk<ActivityManager.AppTask>(relaxed = true)
        every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
            baseIntent = Intent().putExtra(ShortcutTasks.EXTRA_KEY, "file:${Paths.get(file.path).toUri()}")
            numActivities = 1
        }
        shadowOf(RuntimeEnvironment.getApplication().getSystemService(ActivityManager::class.java))
            .setAppTasks(listOf(task))
        val before = Settings.OPEN_IN_OTHER_APPS.valueCompat
        try {
            Settings.OPEN_IN_OTHER_APPS.putValue(setOf("VIDEO"))
            tapPin(file)
            val intent = started()!!
            assertNull(intent.component)
            assertEquals(Paths.get(file.canonicalPath).fileProviderUri, intent.data)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            // In the other app's own window, and without anything of Ordo's.
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertFalse(intent.hasExtra(ShortcutTasks.EXTRA_KEY))
            assertNull(intent.extraPathUri)
            verify(exactly = 0) { task.moveToFront() }
        } finally {
            Settings.OPEN_IN_OTHER_APPS.putValue(before)
        }
    }

    @Test
    @Config(sdk = [25])
    fun aBroadcastShortcutCarriesNoProofAndCannotHandOutAFile() {
        val file = shared("Download/legacy.docx")
        val path = Paths.get(file.path)
        val shortcut = OpenFileActivity.createShortcutIntent(path, MimeType.ANY)
        assertEquals(OpenFileActivity::class.java.name, shortcut.component!!.className)
        assertEquals(1, shortcut.extras!!.size())
        assertEquals(path.toUri().toString(), shortcut.extraPathUri)
        open(shortcut)
        idleMainUntil { activity.isFinishing }
        assertNull(started())
    }

    @Test
    @Config(sdk = [26, 33])
    fun onlyThePrivateTargetCanHandOutAPinnedFile() {
        val file = shared("Download/pinned.docx")
        val app = RuntimeEnvironment.getApplication()
        val shortcut = OpenFileActivity.createShortcutIntent(Paths.get(file.path), MimeType.ANY)
        assertFalse(app.packageManager.getActivityInfo(shortcut.component!!, 0).exported)
        open(shortcut.setClass(app, OpenFileActivity::class.java))
        idleMainUntil { activity.isFinishing }
        assertNull(started())
    }

    @Test
    @Config(sdk = [26, 33])
    fun aShortcutFromAnOlderVersionStaysInOrdoUntilMigrated() {
        val file = shared("Download/old.jpg")
        installViewerFor(file, "image/jpeg")
        pin(file, legacy = true)
        val before = Settings.OPEN_IN_OTHER_APPS.valueCompat
        try {
            Settings.OPEN_IN_OTHER_APPS.putValue(setOf("IMAGES"))
            tapPin(file)
            assertEquals(ImageViewerActivity::class.java.name, started()!!.component!!.className)

            ShortcutTasks.migrateFilePins(RuntimeEnvironment.getApplication())
            val manager = RuntimeEnvironment.getApplication().getSystemService(ShortcutManager::class.java)
            assertEquals(file.name, manager.pinnedShortcuts.single().shortLabel)
            tapPin(file)
            assertNull(started()!!.component)
        } finally {
            Settings.OPEN_IN_OTHER_APPS.putValue(before)
        }
    }

    /** A type Ordo has no viewer for: the shortcut said "not available", though a tap in the list opens it. */
    @Test
    @Config(sdk = [33])
    fun aPinnedFileOrdoHasNoViewerForGoesToAnotherApp() {
        val file = shared("Download/pinned.docx")
        pin(file)
        tapPin(file)
        val intent = started()!!
        assertNull(intent.component)
        assertEquals(Paths.get(file.canonicalPath).fileProviderUri, intent.data)
    }

    @Test
    fun aFileOutsideSharedStorageIsRefusedWithAMessage() {
        val outside = File.createTempFile("private", ".txt").apply { deleteOnExit() }

        openAndWait(outside)

        assertNull(started())
        assertTrue(unavailableToastShown())
    }

    @Test
    fun aFolderIsNotOpened() {
        val folder = File(root, "Download/Folder").apply { mkdirs() }

        openAndWait(folder)

        assertNull(started())
        assertTrue(unavailableToastShown())
    }

    @Test
    fun messengerMediaOpensOnlyForOrdoAndOnlyInItsViewers() {
        val photo = shared("Android/media/com.whatsapp/WhatsApp/Media/a.jpg")
        val document = shared("Android/media/com.whatsapp/WhatsApp/Media/b.pdf")

        // Another app must not make Ordo hand out a messenger's files.
        openAndWait(photo)
        assertNull(started())
        assertTrue(unavailableToastShown())

        openAndWait(photo, own = true)
        assertEquals(ImageViewerActivity::class.java.name, started()!!.component!!.className)

        // Not a picture, video or song: no grant leaves the app.
        ShadowToast.reset()
        openAndWait(document, own = true)
        assertNull(started())
        assertTrue(unavailableToastShown())
    }

    @Test
    @Config(sdk = [33])
    fun aPinnedLinkUsesTheSameChecksAsTheFileList() {
        val link = shared("Download/a.ordolink")
        pin(link)
        tapPin(link)
        val opened = started()!!
        assertEquals(FileListActivity::class.java.name, opened.component!!.className)
        assertTrue(opened.hasExtra(FileListActivity.EXTRA_OPEN_LINK))
    }

    /** "Recent" and the storage analysis: a link file went to other apps as an unknown type. */
    @Test
    fun aLinkFileOpensInTheListWhichKnowsHowOnlyForOrdoItself() {
        val link = shared("Download/a.ordolink")
        openAndWait(link, own = true)
        val opened = started()!!
        assertEquals(FileListActivity::class.java.name, opened.component!!.className)
        assertEquals(Paths.get(link.canonicalPath).parent, opened.extraPath)
        assertTrue(opened.hasExtra(FileListActivity.EXTRA_OPEN_LINK))
        openAndWait(link)
        assertNull(started())
        assertTrue(unavailableToastShown())
    }

    @Test
    fun recentAndShortcutArchivesAskInBothDesignsAndOpenOnlyAfterTheChoice() = withArchiveFiles {
        val file = shared("Download/pack.zip")
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            for (own in listOf(false, true)) {
                openAndWait(file, own)
                val dialog = archiveDialog()
                assertEquals(design == "golden", dialog is BottomSheetDialog)
                assertEquals(design == "classic", dialog is AlertDialog)
                assertFalse(activity.isFinishing)
                assertNull(started())
                dialog.archiveChoice(R.string.apps_open)
                dialog.archiveChoice(R.string.archive_extract)

                controller.recreate()
                val restored = archiveDialog()
                assertFalse(activity.isFinishing)
                assertNull(started())
                restored.archiveChoice(R.string.apps_open).performClick()
                idleMainUntil { activity.isFinishing }

                val intent = started()!!
                assertEquals(FileListActivity::class.java.name, intent.component!!.className)
                assertEquals(Paths.get(file.canonicalPath).createArchiveRootPath().toUri().toString(), intent.extraPathUri)
                assertNull(started())
            }
        }
    }

    @Test
    fun archiveExtractionKeepsItsSourceWhileTheFolderPickerSurvivesRotation() = withArchiveFiles {
        val file = shared("Download/pack.zip")
        val source = Paths.get(file.canonicalPath)
        val target = source.parent.resolve("extracted")
        mockkObject(FileJobService.Companion)
        try {
            every { FileJobService.copy(any(), any(), any(), any()) } returns Unit
            for ((index, design) in listOf("classic", "golden").withIndex()) {
                Settings.DESIGN.putValue(design)
                openAndWait(file, own = true)
                archiveDialog().archiveChoice(R.string.archive_extract).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                val picker = shadowOf(activity).nextStartedActivityForResult
                assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, picker.intent.action)
                assertEquals(source.parent, picker.intent.extraPath)
                assertFalse(activity.isFinishing)

                controller.recreate()
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(activity.isFinishing)
                assertTrue(activity.supportFragmentManager.fragments.none { it is OpenArchiveDialogFragment })
                assertNull(shadowOf(activity).nextStartedActivityForResult)
                assertTrue(activity.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_OK,
                    Intent().apply { extraPath = target }))

                assertTrue(activity.isFinishing)
                verify(exactly = index + 1) { FileJobService.copy(listOf(source.createArchiveRootPath()), target, any(), any()) }
            }
        } finally {
            unmockkObject(FileJobService.Companion)
        }
    }

    @Test
    fun cancellingEitherArchiveQuestionOrPickerClosesWithoutStartingAJob() = withArchiveFiles {
        val file = shared("Download/pack.zip")
        mockkObject(FileJobService.Companion)
        try {
            every { FileJobService.copy(any(), any(), any(), any()) } returns Unit
            for (design in listOf("classic", "golden")) {
                Settings.DESIGN.putValue(design)
                openAndWait(file)
                archiveDialog().cancel()
                idleMainUntil { activity.isFinishing }
                assertNull(started())

                openAndWait(file)
                archiveDialog().archiveChoice(R.string.archive_extract).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                val picker = shadowOf(activity).nextStartedActivityForResult
                assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, started()!!.action)
                assertTrue(activity.activityResultRegistry.dispatchResult(picker.requestCode, Activity.RESULT_CANCELED, null))
                assertTrue(activity.isFinishing)
            }
            verify(exactly = 0) { FileJobService.copy(any(), any(), any(), any()) }
        } finally {
            unmockkObject(FileJobService.Companion)
        }
    }

    @Test
    fun anArchiveReadWhileTheUserLeftAsksWhenTheyAreBack() = withArchiveFiles {
        val reading = java.util.concurrent.CountDownLatch(1)
        val left = java.util.concurrent.CountDownLatch(1)
        every { any<Path>().loadFileItem(any()) } answers {
            reading.countDown()
            left.await(10, java.util.concurrent.TimeUnit.SECONDS)
            fakeFileItem(firstArg<Path>().toString(), "application/zip")
        }
        open(OpenFileActivity.createIntent(Paths.get(shared("Download/pack.zip").path), MimeType.ANY))
        idleMainUntil { reading.count == 0L }
        controller.pause().stop().saveInstanceState(android.os.Bundle())
        left.countDown()
        Thread.sleep(300)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.supportFragmentManager.fragments.none { it is OpenArchiveDialogFragment })
        controller.start().resume()
        archiveDialog()
    }

    private fun withArchiveFiles(action: () -> Unit) {
        val design = Settings.DESIGN.valueCompat
        mockkStatic("me.zhanghai.android.files.file.FileItemKt")
        try {
            every { any<Path>().loadFileItem(any()) } answers {
                assertFalse(Looper.getMainLooper().isCurrentThread)
                fakeFileItem(firstArg<Path>().toString(), "application/zip")
            }
            action()
        } finally {
            unmockkStatic("me.zhanghai.android.files.file.FileItemKt")
            Settings.DESIGN.putValue(design)
        }
    }

    private fun archiveDialog(): android.app.Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return activity.supportFragmentManager.fragments.filterIsInstance<OpenArchiveDialogFragment>()
            .single().requireDialog().also { assertTrue(it.isShowing) }
    }

    private fun android.app.Dialog.archiveChoice(text: Int): View {
        val views = arrayListOf<View>()
        window!!.decorView.findViewsWithText(views, context.getString(text), View.FIND_VIEWS_WITH_TEXT)
        return generateSequence(views.first { it is TextView && it.text.toString() == context.getString(text) }) {
            it.parent as? View
        }.first { it.isClickable }
    }

    @Test
    fun anApkFromAnotherAppIsOnlyShownInside() {
        val apk = shared("Download/app.apk")
        Settings.OPEN_APK_DEFAULT_ACTION.putValue(OpenApkDefaultAction.INSTALL)

        openAndWait(apk)

        val intent = started()!!
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        assertFalse(intent.action == Intent.ACTION_INSTALL_PACKAGE)
    }

    @Test
    fun anApkFromOrdoInstallsWhenThatIsTheDefault() {
        val apk = shared("Download/app.apk")
        Settings.OPEN_APK_DEFAULT_ACTION.putValue(OpenApkDefaultAction.INSTALL)

        openAndWait(apk, own = true)

        val intent = started()!!
        assertEquals(Intent.ACTION_INSTALL_PACKAGE, intent.action)
        assertEquals(Paths.get(apk.canonicalPath).fileProviderUri, intent.data)
    }

    @Test
    fun anApkFromOrdoAsksWhenThatIsTheDefaultAndStaysOpenMeanwhile() {
        val apk = shared("Download/app.apk")
        Settings.OPEN_APK_DEFAULT_ACTION.putValue(OpenApkDefaultAction.ASK)

        openAndWait(apk, own = true)

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        assertFalse(activity.isFinishing)
        assertNull(started())

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        idleMainUntil { activity.isFinishing }
        assertEquals(FileListActivity::class.java.name, started()!!.component!!.className)
    }
}

/** Another app opens [uri]'s type when Android is asked for it. */
@Suppress("DEPRECATION")
internal fun installViewerFor(uri: Uri, mimeType: String) {
    val app = RuntimeEnvironment.getApplication()
    shadowOf(app.packageManager).addResolveInfoForIntent(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType),
        ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.viewer"
                name = "com.example.viewer.Main"
                applicationInfo = ApplicationInfo().apply { packageName = "com.example.viewer" }
            }
        }
    )
}
