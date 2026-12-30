/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.text.NumberFormat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** The compact music speed choice with real text measurement and the largest font. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicSpeedSegmentsTest {
    @Test
    fun everySpeedIsWholeOnANarrowPhoneWithTheLargestFont() {
        useRobolectricApplication()
        for (language in listOf("en", "de", "bn", "ar", "ja")) {
            RuntimeEnvironment.setQualifiers("$language-w360dp-h740dp-xhdpi")
            RuntimeEnvironment.setFontScale(2f)
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
            controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
            val activity = controller.setup().get()
            val labels = KlangMath.SPEED_OPTIONS.map {
                activity.getString(R.string.video_player_speed_format, NumberFormat.getInstance().format(it.toDouble()))
            }
            val sheet = KlangSheet(activity, R.drawable.audio_speed_icon_24dp, R.string.audio_sound_speed)
            val speeds = sheet.segments(sheet.card(R.drawable.audio_speed_icon_24dp, null), labels, 0, 3) {}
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

    @Test
    fun thePlayerSpeedRowKeepsEveryValueReadableAtTheLargestFontInEveryLayout() {
        useRobolectricApplication()
        val shapes = listOf(
            "w320dp-h640dp-port-xhdpi",
            "w600dp-h600dp-port-xhdpi",
            "w600dp-h360dp-land-xhdpi",
            "w840dp-h360dp-land-xhdpi"
        )
        for (shape in shapes) {
            for (language in listOf("en", "de", "bn", "ar", "ja")) {
                RuntimeEnvironment.setQualifiers("$language-$shape")
                RuntimeEnvironment.setFontScale(2f)
                val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
                controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
                val activity = controller.setup().get()
                for (layout in listOf(R.layout.audio_player_activity, R.layout.audio_player_studio)) {
                    val root = LayoutInflater.from(activity).inflate(layout, null) as ViewGroup
                    val speed = root.findViewById<MaterialButton>(R.id.speed)
                    val row = speed.parent as ViewGroup
                    val metrics = activity.resources.displayMetrics
                    val width = (288 * metrics.density).toInt()
                    val minimum = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9f, metrics)
                    val labels = KlangMath.SPEED_OPTIONS.map {
                        activity.getString(R.string.video_player_speed_format, NumberFormat.getInstance().format(it.toDouble()))
                    }
                    for (label in labels) {
                        speed.text = label
                        row.measure(
                            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                        )
                        row.layout(0, 0, width, row.measuredHeight)

                        val name = "$language $shape layout $layout $label"
                        assertEquals(name, "", layoutProblems(row).joinToString("\n"))
                        assertTrue("$name: ${speed.textSize / metrics.scaledDensity}sp",
                            speed.textSize + 0.01f >= minimum)
                        assertTrue("$name: ${speed.width} x ${speed.height}",
                            minOf(speed.width, speed.height) >= 48 * metrics.density)
                    }
                }
            }
        }
    }
}
