/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.graphics.Color
import java.io.File
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Android 15 ignores the colours of the status and navigation bar, and Play lists every call that sets them as
 * deprecated. Ordo's own code sets none: [AppActivity] makes every screen edge to edge through androidx
 * (`enableEdgeToEdge`, which sets them inside the library for Android 14 and older), and each screen draws what
 * lies behind the bars itself. See docs/PLAY-AUDIT.md.
 */
@RunWith(RobolectricTestRunner::class)
class SystemBarsTest {
    class Screen : AppActivity()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
    }

    @Test
    fun ordosOwnCodeNeverColoursTheSystemBars() {
        val colour = Regex("""(set)?(StatusBar|NavigationBar)Color""", RegexOption.IGNORE_CASE)
        val hits = File("src/main").walkTopDown()
            .filter { it.extension in setOf("kt", "java", "xml") }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    "${file.path}:${index + 1}".takeIf { colour.containsMatchIn(line) }
                }
            }
            .toList()
        assertEquals(emptyList<String>(), hits)
    }

    // The newest Android on which the app still has a say about the bars' colours that Robolectric tests here use.
    @Test
    @Config(sdk = [33])
    @Suppress("DEPRECATION")
    fun everyScreenHasTransparentBarsBeforeAndroid15() {
        val controller = Robolectric.buildActivity(Screen::class.java).setup()
        try {
            val window = controller.get().window
            // Without enableEdgeToEdge() the status bar would have the theme's scrim (colorPrimaryDark).
            assertEquals(Color.TRANSPARENT, window.statusBarColor)
            assertEquals(Color.TRANSPARENT, window.navigationBarColor)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
