/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.core.widget.NestedScrollView
import androidx.appcompat.widget.PopupMenu
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.databinding.NavigationItemBinding
import me.zhanghai.android.files.navigation.NavigationItem
import me.zhanghai.android.files.navigation.NavigationListAdapter
import me.zhanghai.android.files.navigation.navigationItems
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.standardDirectories
import me.zhanghai.android.files.file.JavaFile
import java8.nio.file.Path
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class HomeNavigationTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        useRobolectricApplication()
        ShadowEnvironment.addExternalDir("emulated")
        me.zhanghai.android.files.theme.night.NightModeHelper.initialize(context)
        Settings.SHOW_HOME_ON_START.putValue(true)
        resetHomeSettings()
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", true).commit()
    }

    @After
    fun tearDown() {
        Settings.SHOW_HOME_ON_START.putValue(true)
        resetHomeSettings()
    }

    /** On Android 7 to 10 the menu and the home screen list the folders of messengers that are there: a disk look. */
    @Test
    @Config(sdk = [28])
    fun messengerFoldersAreNeverLookedForOnTheMainThread() {
        val looks = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        mockkObject(JavaFile)
        try {
            every { JavaFile.isDirectory(any()) } answers {
                looks += Looper.myLooper() == Looper.getMainLooper()
                firstArg<String>().endsWith("/MicroMsg/Download")
            }
            fun folders(): List<String> = standardDirectories.map { it.relativePath }.filter { "MicroMsg" in it }
            navigationItems.size
            folders()
            kotlin.concurrent.thread { HomeRepository(context).loadQuickAccess() }.join()
            assertTrue(looks.isNotEmpty())
            assertEquals(emptyList<Boolean>(), looks.filter { it })
            assertEquals(listOf("Android/data/com.tencent.mm/MicroMsg/Download"), folders())
            // The menu follows, and the next start knows it from the beginning.
            idleMainUntil { StandardDirectoriesLiveData.value!!.any { "MicroMsg" in it.relativePath } }
        } finally {
            unmockkObject(JavaFile)
        }
    }

    @Test
    @Config(sdk = [24, 35])
    fun homeInThisTaskGetsClearTopAndSingleTopWithoutStartingAnotherTask() {
        val controller = Robolectric.buildActivity(Host::class.java).setup()
        try {
            val host = controller.get()
            val task = mockk<ActivityManager.AppTask>()
            every { task.taskInfo } returns ActivityManager.RecentTaskInfo().apply {
                id = host.taskId
                if (Build.VERSION.SDK_INT >= 29) taskId = host.taskId
                baseActivity = ComponentName(context, HomeActivity::class.java)
            }
            shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
            goHome(host)
            idleMainUntil { shadowOf(host).peekNextStartedActivity() != null }
            val opened = shadowOf(host).nextStartedActivity
            assertEquals(HomeActivity::class.java.name, opened.component!!.className)
            assertEquals(HomeActivity.ACTION_HOME, opened.action)
            assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP, opened.flags)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aWindowWithoutHomeUsesTheMainTaskAndKeepsItsOtherScreens() {
        val controller = Robolectric.buildActivity(Host::class.java).setup()
        try {
            goHome(controller.get())
            idleMainUntil { shadowOf(controller.get()).peekNextStartedActivity() != null }
            val opened = shadowOf(controller.get()).nextStartedActivity
            assertEquals(HomeNavigationActivity::class.java.name, opened.component!!.className)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, opened.flags)
            val router = Robolectric.buildActivity(HomeNavigationActivity::class.java, opened).create()
            try {
                val home = shadowOf(router.get()).nextStartedActivity
                assertEquals(HomeActivity::class.java.name, home.component!!.className)
                assertEquals(HomeActivity.ACTION_HOME, home.action)
                assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP, home.flags)
                assertTrue(router.get().isFinishing)
                val manager = context.packageManager
                val homeInfo = manager.getActivityInfo(ComponentName(context, HomeActivity::class.java), 0)
                val routerInfo = manager.getActivityInfo(ComponentName(context, HomeNavigationActivity::class.java), 0)
                assertEquals(homeInfo.taskAffinity, routerInfo.taskAffinity)
                assertFalse(routerInfo.exported)
            } finally {
                router.destroy()
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aTaskRemovedDuringNavigationStillLeadsHome() {
        val controller = Robolectric.buildActivity(Host::class.java).setup()
        try {
            val task = mockk<ActivityManager.AppTask>()
            every { task.taskInfo } throws IllegalArgumentException("Task removed")
            shadowOf(context.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
            goHome(controller.get())
            idleMainUntil { shadowOf(controller.get()).peekNextStartedActivity() != null }
            assertEquals(HomeNavigationActivity::class.java.name, shadowOf(controller.get()).nextStartedActivity.component!!.className)
            assertFalse(controller.get().isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun explicitHomeIgnoresTheDefaultFolderAndReusesTheScrolledHome() {
        Settings.SHOW_HOME_ON_START.putValue(false)
        val intent = Intent(context, HomeActivity::class.java).setAction(HomeActivity.ACTION_HOME)
        val controller = Robolectric.buildActivity(HomeActivity::class.java, intent).setup()
        try {
            val activity = controller.get()
            assertFalse(activity.isFinishing)
            idleMainUntil { activity.supportFragmentManager.findFragmentById(android.R.id.content)?.view != null }
            assertNull(shadowOf(activity).nextStartedActivity)
            val fragment = activity.supportFragmentManager.findFragmentById(android.R.id.content)!!
            val drawer = fragment.childFragmentManager.fragments
                .filterIsInstance<me.zhanghai.android.files.navigation.NavigationFragment>().single()
            assertTrue(me.zhanghai.android.files.navigation.HomeItem().isChecked(drawer))
            val scroll = fragment.requireView().findViewById<NestedScrollView>(R.id.scrollView)
            scroll.getChildAt(0).minimumHeight = 2000
            scroll.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            scroll.layout(0, 0, 400, 600)
            scroll.scrollTo(0, 120)
            assertEquals(120, scroll.scrollY)
            controller.newIntent(intent)
            shadowOf(Looper.getMainLooper()).idle()
            assertSame(fragment, activity.supportFragmentManager.findFragmentById(android.R.id.content))
            assertEquals(120, scroll.scrollY)
            controller.recreate()
            assertFalse(controller.get().isFinishing)
            assertTrue(controller.get().supportFragmentManager.findFragmentById(android.R.id.content) is HomeFragment)
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theLauncherStillOpensTheConfiguredFolderAndKeepsAMainTaskRoot() {
        Settings.SHOW_HOME_ON_START.putValue(false)
        val controller = Robolectric.buildActivity(HomeActivity::class.java,
            Intent(context, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)).setup()
        try {
            assertFalse(controller.get().isFinishing)
            assertEquals(FileListActivity::class.java.name,
                shadowOf(controller.get()).nextStartedActivityForResult.intent.component!!.className)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theAppIconOverAnOpenWindowAddsNoSecondHome() {
        val controller = Robolectric.buildActivity(HomeActivity::class.java,
            Intent(context, HomeActivity::class.java).setAction(Intent.ACTION_MAIN))
        shadowOf(controller.get()).setIsTaskRoot(false)
        controller.create()
        assertTrue(controller.get().isFinishing)
        assertFalse(controller.get() in HomeActivity.instances)
        assertNull(shadowOf(controller.get()).nextStartedActivityForResult)
        controller.destroy()
    }

    @Test
    fun returningFromTheDefaultFolderExitsUnlessHomeWasExplicitlyRequested() {
        Settings.SHOW_HOME_ON_START.putValue(false)
        for (explicit in listOf(false, true)) {
            val controller = Robolectric.buildActivity(HomeActivity::class.java,
                Intent(context, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)).setup()
            try {
                val activity = controller.get()
                val folder = shadowOf(activity).nextStartedActivityForResult.intent
                controller.pause().stop()
                shadowOf(activity).receiveResult(folder, Activity.RESULT_CANCELED, null)
                controller.start()
                if (explicit) controller.newIntent(Intent(context, HomeActivity::class.java).setAction(HomeActivity.ACTION_HOME))
                controller.resume().visible()
                if (explicit) {
                    idleMainUntil { activity.supportFragmentManager.findFragmentById(android.R.id.content)?.view != null }
                    assertFalse(activity.isFinishing)
                    assertTrue(activity.supportFragmentManager.findFragmentById(android.R.id.content) is HomeFragment)
                } else {
                    idleMainUntil { activity.isFinishing }
                }
            } finally {
                controller.pause().stop().destroy()
            }
        }
    }

    @Test
    fun repeatedHomeRequestsWhileStartingCreateOnlyOneHomeScreen() {
        val intent = Intent(context, HomeActivity::class.java).setAction(HomeActivity.ACTION_HOME)
        val controller = Robolectric.buildActivity(HomeActivity::class.java, intent).create()
        try {
            controller.newIntent(intent).newIntent(intent).start().resume().visible()
            idleMainUntil { controller.get().supportFragmentManager.fragments.any { it is HomeFragment } }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, controller.get().supportFragmentManager.fragments.count { it is HomeFragment })
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theDrawerStartsWithHomeAndMarksOnlyTheHomeScreenAsCurrent() {
        val controller = Robolectric.buildActivity(Host::class.java).setup()
        try {
            val host = controller.get()
            for (design in listOf("classic", "golden")) {
                Settings.DESIGN.putValue(design)
                val adapter = NavigationListAdapter(host, host)
                adapter.replace(navigationItems)
                val holder = adapter.onCreateViewHolder(FrameLayout(host), adapter.getItemViewType(0))
                adapter.onBindViewHolder(holder, 0, emptyList())
                val row = NavigationItemBinding.bind(holder.itemView)
                assertEquals(host.getString(R.string.navigation_home), row.titleText.text)
                assertFalse(row.itemLayout.isChecked)
                host.isHome = true
                adapter.onBindViewHolder(holder, 0, emptyList())
                assertTrue(row.itemLayout.isChecked)
                host.isHome = false
            }
            val adapter = NavigationListAdapter(host, host).apply { replace(navigationItems) }
            val holder = adapter.onCreateViewHolder(FrameLayout(host), adapter.getItemViewType(0))
            adapter.onBindViewHolder(holder, 0, emptyList())
            NavigationItemBinding.bind(holder.itemView).itemLayout.performClick()
            assertTrue(host.drawerClosed)
            idleMainUntil { shadowOf(host).peekNextStartedActivity() != null }
            assertEquals(HomeNavigationActivity::class.java.name, shadowOf(host).nextStartedActivity.component!!.className)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun pageOverflowHomeUsesTheSameNavigationAsTheDrawer() {
        val controller = Robolectric.buildActivity(PageHost::class.java).setup()
        try {
            val host = controller.get()
            val menu = PopupMenu(host, View(host)).menu
            assertTrue(host.onCreateOptionsMenu(menu))
            val home = menu.findItem(R.id.action_home)
            assertNotNull(home)
            assertEquals(host.getString(R.string.navigation_home), home.title)
            assertTrue(host.onOptionsItemSelected(home))
            idleMainUntil { shadowOf(host).peekNextStartedActivity() != null }
            assertEquals(HomeNavigationActivity::class.java.name, shadowOf(host).nextStartedActivity.component!!.className)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    class PageHost : AppActivity(), PageActivity

    class Host : AppActivity(), NavigationItem.Listener {
        override var isHome = false
        var drawerClosed = false
        override val currentPath: Path? get() = null
        override fun navigateHome() = goHome(this)
        override fun navigateTo(path: Path) = error("Home must not open a folder")
        override fun navigateToRoot(path: Path) = error("Home must not open a folder")
        override fun launchIntent(intent: Intent) = startActivity(intent)
        override fun closeNavigationDrawer() { drawerClosed = true }
    }
}
