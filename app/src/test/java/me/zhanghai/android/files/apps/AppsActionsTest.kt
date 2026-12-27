/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.apps

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.ImageLoader
import coil.request.ImageRequest
import com.google.android.material.bottomsheet.BottomSheetDialog
import io.mockk.every
import io.mockk.mockk
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightMode
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class AppsActionsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var application: Application
    private var controller: ActivityController<AppsActivity>? = null
    private val requests = mutableListOf<ImageRequest>()
    private val appIcon = ColorDrawable(Color.BLUE)
    private lateinit var originalNightMode: NightMode

    @Before
    fun setUp() {
        useRobolectricApplication()
        application = RuntimeEnvironment.getApplication()
        NightModeHelper.initialize(application)
        originalNightMode = Settings.NIGHT_MODE.valueCompat
        Settings.NIGHT_MODE.putValue(NightMode.FOLLOW_SYSTEM)
        // Check that the header requests this app's icon through the same loader as its list row.
        Coil.setImageLoader(mockk<ImageLoader> {
            every { enqueue(any()) } answers {
                val request = firstArg<ImageRequest>()
                requests += request
                request.target?.onSuccess(appIcon)
                mockk(relaxed = true)
            }
        })
    }

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Coil.reset()
        Settings.DESIGN.putValue("classic")
        Settings.NIGHT_MODE.putValue(originalNightMode)
    }

    private fun open(design: String, system: Boolean = false, launchable: Boolean = true) {
        Settings.DESIGN.putValue(design)
        val info = ApplicationInfo().apply {
            packageName = "com.notes"
            nonLocalizedLabel = "Notes"
            sourceDir = temp.newFile().path
            flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
        val pm = shadowOf(application.packageManager)
        pm.installPackage(PackageInfo().apply {
            packageName = info.packageName
            versionName = "1.0"
            applicationInfo = info
        })
        if (launchable) {
            @Suppress("DEPRECATION")
            pm.addResolveInfoForIntent(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(info.packageName),
                ResolveInfo().apply {
                    activityInfo = ActivityInfo().apply {
                        packageName = info.packageName
                        name = "com.notes.MainActivity"
                        applicationInfo = info
                        exported = true
                    }
                }
            )
        }
        controller = Robolectric.buildActivity(AppsActivity::class.java).setup()
        if (system) {
            val fragment = controller!!.get().supportFragmentManager.fragments.filterIsInstance<AppsFragment>().single()
            ViewModelProvider(fragment)[AppsViewModel::class.java].setShowSystemApps(true)
        }
    }

    private fun clickApp() {
        val list = controller!!.get().findViewById<RecyclerView>(R.id.recyclerView)
        fun row() = list.children.firstOrNull {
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
        requests.clear()
        assertTrue(row()!!.performClick())
    }

    private fun sheet() = ShadowDialog.getLatestDialog() as BottomSheetDialog

    private fun sheetRows() = sheet().findViewById<ViewGroup>(R.id.sheetList)!!.children
        .flatMap { (it as ViewGroup).children }.toList()

    private fun popupList(): ListView = shadowOf(application).latestPopupWindow.contentView.descendants()
        .filterIsInstance<ListView>().first()

    private fun View.descendants(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.descendants() } ?: emptySequence())

    private fun titles(design: String): List<String> = if (design == "golden") {
        sheetRows().map { it.findViewById<TextView>(R.id.actionTitle).text.toString() }
    } else {
        val menu = popupList()
        (0 until menu.adapter.count).map { (menu.adapter.getItem(it) as MenuItem).title.toString() }
    }

    private fun clickAction(design: String, title: Int) {
        val text = application.getString(title)
        if (design == "golden") {
            assertTrue(sheetRows().single { it.findViewById<TextView>(R.id.actionTitle).text == text }.performClick())
            assertFalse(sheet().isShowing)
        } else {
            val menu = popupList()
            val position = titles(design).indexOf(text)
            assertTrue(position >= 0)
            menu.performItemClick(menu, position, position.toLong())
        }
    }

    private fun assertSheet() {
        open("golden")
        clickApp()
        val sheet = sheet()
        assertTrue(sheet.isShowing)
        assertEquals("Notes", sheet.findViewById<TextView>(R.id.sheetName)!!.text.toString())
        assertEquals("com.notes", sheet.findViewById<TextView>(R.id.sheetDescription)!!.text.toString())
        assertEquals("com.notes", (requests.single().data as ApplicationInfo).packageName)
        assertSame(appIcon, sheet.findViewById<ImageView>(R.id.sheetPreview)!!.drawable)
        assertFalse(sheet.findViewById<View>(R.id.sheetPrimary)!!.isVisible)
        assertEquals(
            listOf(R.string.apps_open, R.string.apps_info, R.string.apps_backup, R.string.apps_uninstall)
                .map(application::getString),
            titles("golden")
        )
        val icons = listOf(
            R.drawable.play_icon_24dp, R.drawable.information_line_icon_24dp,
            R.drawable.backup_icon_white_24dp, R.drawable.delete_line_icon_24dp
        )
        sheetRows().zip(icons).forEach { (row, resource) ->
            val icon = row.findViewById<ImageView>(R.id.actionIcon)
            assertNotNull(icon.drawable)
            assertEquals(resource, shadowOf(icon.drawable).createdFromResId)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.importantForAccessibility)
            val title = row.findViewById<TextView>(R.id.actionTitle)
            // TalkBack derives the clickable row's name from its text; the sign is decorative.
            assertTrue(title.text.isNotBlank())
            assertTrue(row.isClickable)
            assertTrue(row.minimumHeight >= 48 * row.resources.displayMetrics.density)
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun newDesignShowsTheAppAndEveryActionWithASignInLightMode() = assertSheet()

    @Test
    @Config(qualifiers = "night")
    fun newDesignShowsTheAppAndEveryActionWithASignInDarkMode() = assertSheet()

    @Test
    fun classicStillShowsTheTextOnlyPopup() {
        open("classic")
        clickApp()
        assertTrue(shadowOf(application).latestPopupWindow.isShowing)
        assertNull(ShadowDialog.getLatestDialog())
        val menu = popupList()
        assertEquals(
            listOf(R.string.apps_open, R.string.apps_info, R.string.apps_backup, R.string.apps_uninstall)
                .map(application::getString),
            titles("classic")
        )
        for (position in 0 until menu.adapter.count) {
            assertNull((menu.adapter.getItem(position) as MenuItem).icon)
        }
    }

    @Test
    fun aSystemAppWithoutALauncherOnlyOffersInfoAndBackupInBothDesigns() {
        assertVisibleActions(system = true, launchable = false, expected = listOf(R.string.apps_info, R.string.apps_backup))
    }

    @Test
    fun aLaunchableSystemAppCanOpenButCannotUninstallInBothDesigns() {
        assertVisibleActions(
            system = true, launchable = true,
            expected = listOf(R.string.apps_open, R.string.apps_info, R.string.apps_backup)
        )
    }

    @Test
    fun aUserAppWithoutALauncherCanUninstallButCannotOpenInBothDesigns() {
        assertVisibleActions(
            system = false, launchable = false,
            expected = listOf(R.string.apps_info, R.string.apps_backup, R.string.apps_uninstall)
        )
    }

    private fun assertVisibleActions(system: Boolean, launchable: Boolean, expected: List<Int>) {
        for (design in listOf("golden", "classic")) {
            open(design, system = system, launchable = launchable)
            clickApp()
            assertEquals(expected.map(application::getString), titles(design))
            if (design == "classic") shadowOf(application).latestPopupWindow.dismiss()
            controller!!.pause().stop().destroy()
            controller = null
        }
    }

    @Test
    fun bothMenusLaunchTheSameOpenInfoAndUninstallIntents() {
        for (design in listOf("golden", "classic")) {
            open(design)
            for (title in listOf(R.string.apps_open, R.string.apps_info, R.string.apps_uninstall)) {
                clickApp()
                clickAction(design, title)
                val intent = shadowOf(application).nextStartedActivity
                when (title) {
                    R.string.apps_open -> {
                        assertEquals(Intent.ACTION_MAIN, intent.action)
                        assertEquals("com.notes", intent.component!!.packageName)
                        assertEquals("com.notes.MainActivity", intent.component!!.className)
                    }
                    R.string.apps_info -> {
                        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
                        assertEquals("package:com.notes", intent.data.toString())
                    }
                    else -> {
                        @Suppress("DEPRECATION")
                        assertEquals(Intent.ACTION_UNINSTALL_PACKAGE, intent.action)
                        assertEquals("package:com.notes", intent.data.toString())
                    }
                }
            }
            controller!!.pause().stop().destroy()
            controller = null
        }
    }

    @Test
    fun recreationClosesTheSheetAndTheNewScreenCanOpenItAgain() {
        open("golden")
        clickApp()
        val oldSheet = sheet()
        controller!!.recreate()
        assertFalse(oldSheet.isShowing)
        clickApp()
        assertTrue(sheet().isShowing)
        clickAction("golden", R.string.apps_info)
        assertEquals("package:com.notes", shadowOf(application).nextStartedActivity.data.toString())
    }
}
