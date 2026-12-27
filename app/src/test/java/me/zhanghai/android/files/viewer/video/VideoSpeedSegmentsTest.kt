/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video

import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import java.text.NumberFormat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.audio.KlangSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** The speed sheet's segments with real text measurement, which the player's own screen cannot be tested with. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoSpeedSegmentsTest {
    @Test
    fun everySpeedIsWholeOnANarrowPhoneWithTheLargestFont() = everySpeedIsWhole {}

    @Test
    fun andInTheNewDesignToo() = everySpeedIsWhole { VideoSheetLook(it.context).dress(it.body.rootView) }

    private fun everySpeedIsWhole(dress: (KlangSheet) -> Unit) {
        useRobolectricApplication()
        for (language in listOf("en", "de", "bn", "ar", "ja")) {
            RuntimeEnvironment.setQualifiers("$language-w360dp-h740dp-xhdpi")
            RuntimeEnvironment.setFontScale(2f)
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
            controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
            val activity = controller.setup().get()
            val labels = VideoPrefs.SPEEDS.map {
                activity.getString(R.string.video_player_speed_format, NumberFormat.getInstance().format(it.toDouble()))
            }
            val sheet = KlangSheet(activity, R.drawable.audio_speed_icon_24dp, R.string.video_player_speed_title)
            val speeds = sheet.segments(sheet.card(R.drawable.audio_speed_icon_24dp, null), labels, 0, 3) {}
            dress(sheet)
            val root = sheet.body.rootView as ViewGroup
            val density = activity.resources.displayMetrics.density
            repeat(3) {
                root.measure(
                    View.MeasureSpec.makeMeasureSpec((360 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
            }

            assertEquals(language, 8, speeds.size)
            val rows = speeds.groupBy { it.parent as ViewGroup }
            assertEquals(language, listOf(3, 3, 2), rows.map { it.value.size })
            assertEquals(language, "", rows.keys.flatMap(::layoutProblems).joinToString("\n"))
            for (speed in speeds) {
                assertTrue(
                    "$language ${speed.text}: ${speed.width} x ${speed.height} px",
                    minOf(speed.width, speed.height) >= 48 * density
                )
            }
        }
    }
}
