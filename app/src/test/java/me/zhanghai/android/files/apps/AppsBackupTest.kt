/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.apps

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/** "Save APK" from the row's menu: the saved app can be found afterwards, from the message and in the APKs list. */
@RunWith(RobolectricTestRunner::class)
open class AppsBackupTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val scanned = CopyOnWriteArrayList<String>()
    private lateinit var application: Application
    private lateinit var controller: ActivityController<AppsActivity>

    @Suppress("DEPRECATION")
    private val saved by lazy {
        File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            AppsViewModel.BACKUP_DIRECTORY_NAME
        )
    }

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        application = RuntimeEnvironment.getApplication()
        mockkObject(MediaScanner)
        every { MediaScanner.scanPaths(any(), any()) } answers { scanned += firstArg<List<String>>() }
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
        resetSnackbarManager()
        unmockkObject(MediaScanner)
        saved.deleteRecursively()
    }

    private fun apk(name: String) = File(temp.root, name).apply { writeText(name) }

    private fun open(vararg apks: File) {
        shadowOf(application.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.notes"
            versionName = "1.0"
            applicationInfo = ApplicationInfo().apply {
                packageName = "com.notes"
                nonLocalizedLabel = "Notes"
                sourceDir = apks[0].path
                splitSourceDirs = apks.drop(1).map { it.path }.toTypedArray()
            }
        })
        controller = Robolectric.buildActivity(AppsActivity::class.java).setup()
    }

    private fun save() {
        val list = controller.get().findViewById<RecyclerView>(R.id.recyclerView)
        fun row(): View? = list.children.firstOrNull {
            it.findViewById<TextView>(R.id.nameText).text.toString() == "Notes"
        }
        idleMainUntil {
            list.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
            )
            list.layout(0, 0, 1080, 4000)
            row() != null
        }
        row()!!.performClick()
        if (Settings.isNewDesign) {
            val sheet = ShadowDialog.getLatestDialog()
            val title = sheet.findViewById<ViewGroup>(R.id.sheetList).descendants()
                .filterIsInstance<TextView>().single { it.text == application.getString(R.string.apps_backup) }
            assertTrue((title.parent as View).performClick())
            return
        }
        val menu = shadowOf(application).latestPopupWindow.contentView.descendants().filterIsInstance<ListView>().first()
        val position = (0 until menu.adapter.count).first {
            menu.adapter.getItem(it).toString() == application.getString(R.string.apps_backup)
        }
        menu.performItemClick(menu, position, position.toLong())
    }

    private fun View.descendants(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.descendants() } ?: emptySequence())

    private fun action(): TextView? =
        controller.get().findViewById(com.google.android.material.R.id.snackbar_action)

    @Test
    fun everyPartIsReportedAlsoOneOfTheEarlierBackupThatWentAway() {
        val folder = File(saved, "Notes 1.0 (com.notes)").apply { mkdirs() }
        File(folder, "split_config.de.apk").writeText("earlier")
        open(apk("base.apk"), apk("split_config.en.apk"))
        save()

        idleMainUntil { scanned.size >= 3 }
        assertEquals(setOf("base.apk", "split_config.en.apk"), folder.list()!!.toSet())
        assertEquals(
            listOf("base.apk", "split_config.de.apk", "split_config.en.apk").map { File(folder, it).path },
            scanned.sorted()
        )
    }

    @Test
    fun theOneFileOfAnAppIsReported() {
        open(apk("base.apk"))
        save()

        idleMainUntil { scanned.isNotEmpty() }
        assertEquals(listOf(File(saved, "Notes 1.0 (com.notes).apk").path), scanned.toList())
    }

    @Test
    fun theMessageStaysOnTheTurnedScreenAndShowsTheSavedAppInItsFolder() {
        open(apk("base.apk"), apk("split_config.en.apk"))
        save()
        idleMainUntil { action() != null }

        controller.recreate()
        idleMainUntil { action() != null }
        assertEquals(application.getString(R.string.show), action()!!.text.toString())
        action()!!.performClick()

        val intent = shadowOf(application).nextStartedActivity
        val target = Paths.get(File(saved, "Notes 1.0 (com.notes)").path)
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        assertEquals(target.toUri().toString(), intent.getStringExtra(FileListActivity.EXTRA_FOCUS_PATH))

        // Answered: it does not come back with the next turn.
        idleMainUntil { action() == null }
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(action())
    }

    @Test
    fun theMessageOfTheNextSaveComesEvenWhenMemoryIsCleanedUpMeanwhile() {
        open(apk("base.apk"))
        save()
        idleMainUntil { action() != null }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val fragment = controller.get().supportFragmentManager.fragments.filterIsInstance<AppsFragment>().single()
        val saved = ViewModelProvider(fragment)[AppsViewModel::class.java].savedBackup
        val first = saved.value
        // The new message waits while the first one moves out, and Material keeps a waiting one only weakly.
        saved.observeForever {
            if (it !== first) Handler(Looper.getMainLooper()).postDelayed({ System.gc() }, 50)
        }
        save()
        idleMainUntil { saved.value !== first }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertNotNull(action())
    }

    /** Two backups in quick succession: the first message gives way; the second keeps its "Show" action. */
    @Test
    fun theSecondSaveTakesTheMessageAndKeepsShow() {
        open(apk("base.apk"), apk("split_config.en.apk"))
        save()
        idleMainUntil { action() != null }
        val fragment = controller.get().supportFragmentManager.fragments.filterIsInstance<AppsFragment>().single()
        val saved = ViewModelProvider(fragment)[AppsViewModel::class.java].savedBackup
        val first = saved.value!!
        save()
        idleMainUntil { saved.value !== first && action() != null }
        assertEquals(application.getString(R.string.show), action()!!.text.toString())
        // The first snackbar's consecutive dismiss must not have cleared the second backup.
        assertNotNull(saved.value)
        assertTrue(saved.value !== first)
        action()!!.performClick()
        val intent = shadowOf(application).nextStartedActivity
        val target = Paths.get(saved.value!!.path)
        assertEquals(FileListActivity::class.java.name, intent.component!!.className)
        assertEquals(target.toUri().toString(), intent.getStringExtra(FileListActivity.EXTRA_FOCUS_PATH))
    }

    @Test
    fun aFailedSaveSaysSoAndOffersNothingToShow() {
        val base = apk("base.apk")
        open(base)
        base.delete()
        save()

        idleMainUntil { ShadowToast.shownToastCount() > 0 }
        assertEquals(application.getString(R.string.apps_backup_failed), ShadowToast.getTextOfLatestToast())
        assertNull(action())
        assertTrue(scanned.isEmpty())
    }
}

/** The same in the new design. */
class AppsBackupNewDesignTest : AppsBackupTest() {
    @Before
    fun chooseDesign() = Settings.DESIGN.putValue("golden")

    @After
    fun resetDesign() = Settings.DESIGN.putValue("classic")
}
