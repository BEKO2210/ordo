/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.app.AppOpsManager
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.Window
import java.time.Duration
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/** A device the screens are looked at on. */
enum class Look(val qualifiers: String, val fontScale: Float = 1f) {
    DARK("de-w412dp-h915dp-port-night-420dpi"),
    LIGHT("de-w412dp-h915dp-port-notnight-420dpi"),
    PHONE_360("de-w360dp-h740dp-port-night-xhdpi"),
    PHONE_320("de-w320dp-h640dp-port-notnight-xhdpi"),
    TABLET("de-sw800dp-w1280dp-h800dp-land-night-hdpi"),
    TABLET_UP("de-sw800dp-w800dp-h1280dp-port-notnight-hdpi"),
    LANDSCAPE("de-w915dp-h412dp-land-night-420dpi"),
    LARGE("de-w412dp-h915dp-port-notnight-420dpi", 2f),
    RTL("ar-ldrtl-w412dp-h915dp-port-night-420dpi")
}

/** What the screen tests of the new design share: every [Look], the checks each screen passes, a picture of each. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class NewDesignScreens {
    /** A single line that stands at its end is scrolled there inside its view, half a million pixels far. */
    protected val SCROLLED_LINE = Regex("""Rect\(-\d{6,}""")

    protected val controllers = mutableListOf<ActivityController<out Activity>>()

    @Before
    fun setUpDesign() {
        useRobolectricApplication()
        resetSnackbarManager()
        val application = RuntimeEnvironment.getApplication()
        NightModeHelper.initialize(application)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
                "android:manage_external_storage", application.applicationInfo.uid, application.packageName, AppOpsManager.MODE_ALLOWED
            )
        }
        ShadowEnvironment.addExternalDir("emulated")
        Settings.MOTION.putValue("off")
        Settings.DESIGN.putValue("golden")
    }

    @After
    fun tearDownDesign() {
        closeAll()
        RuntimeEnvironment.setFontScale(1f)
        Settings.DESIGN.putValue("classic")
        resetSnackbarManager()
    }

    /** The memory Android reports: 3.7 GB is a phone sold with 4 GB. */
    protected fun reportMemory(total: Long) = shadowOf(RuntimeEnvironment.getApplication()
        .getSystemService(android.app.ActivityManager::class.java))
        .setMemoryInfo(android.app.ActivityManager.MemoryInfo().apply { totalMem = total })

    protected fun closeAll() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        controllers.clear()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    protected inline fun <reified T : Activity> launch(intent: Intent? = null): T =
        Robolectric.buildActivity(T::class.java, intent).setup().also { controllers += it }.get()

    /** Runs [show] on every one of [looks]; it returns once the screen shows what it is about. */
    protected fun onEach(vararg looks: Look = Look.entries.toTypedArray(), show: (Look) -> Unit) {
        for (look in looks) {
            RuntimeEnvironment.setQualifiers(look.qualifiers)
            RuntimeEnvironment.setFontScale(look.fontScale)
            // Robolectric keeps colours of the last look for as long as somebody holds them.
            System.gc()
            show(look)
            closeAll()
        }
    }

    protected fun settle(activity: Activity) {
        showSystemBars(activity)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        settleLayout(activity)
    }

    /**
     * Takes a picture and, with [sound], fails when something is cut off, overlaps or has no room. Not for a list that is
     * scrolled: what has passed under the title still counts as there. What lies under [floating], the id of a view that floats
     * over the content, can be scrolled out from there.
     */
    protected fun shoot(
        activity: Activity, name: String, look: Look, window: Window? = null, sound: Boolean = true, floating: String? = null
    ) {
        settle(activity)
        window?.decorView?.let { view ->
            // As the window manager would: sheets fill the screen, a dialog is as large as it has to be.
            val metrics = activity.resources.displayMetrics
            val wide = window.attributes.width == ViewGroup.LayoutParams.MATCH_PARENT
            val width = if (wide) metrics.widthPixels else minOf(metrics.widthPixels, (560 * metrics.density).toInt())
            repeat(3) {
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(
                        metrics.heightPixels, if (wide) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST
                    )
                )
                view.layout(0, 0, view.measuredWidth, view.measuredHeight)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            }
        }
        saveScreenshot(activity, "$name-${look.name.lowercase()}", window)
        if (!sound) return
        val root = (window ?: activity.window).decorView as ViewGroup
        // A long name may end in "…"; that is what an ellipsis is for. The space at the end of a wrapped line counts as text.
        val problems = layoutProblems(root).filterNot {
            it.endsWith("shortened with an ellipsis") || "wider than its room" in it ||
                // The path of the test folder is one long word; the button at the end of a field lies in the field.
                "/tmp/" in it || "text_input_end_icon" in it || SCROLLED_LINE in it ||
                floating != null && floating in it
        }
        assertEquals("$name, $look", "", problems.joinToString("\n"))
    }
}
