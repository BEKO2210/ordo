/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.widget

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Debug builds only (app/src/debug). Shows the music widget's real RemoteViews at the card sizes launchers give it,
 * so every size class can be screenshotted without resizing a widget on a home screen:
 *
 *   adb shell am start -n com.beko2210.ordo.dev/me.zhanghai.android.files.widget.DebugWidgetGalleryActivity \
 *       --es state playing|paused|empty --ez cover true|false
 */
class DebugWidgetGalleryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val state = when (intent.getStringExtra("state")) {
            "empty" -> OrdoWidgets.MusicState("Nothing playing", "Open Ordo Music", null, null, null, false, false, 0L, 0L)
            "paused" -> OrdoWidgets.MusicState("Nachtfahrt", "Beat to the Kiss", "x", null, true, true, true, 83_000L, 214_000L)
            else -> OrdoWidgets.MusicState("Nachtfahrt", "Beat to the Kiss", "x", null, false, true, true, 83_000L, 214_000L)
        }
        val cover = if (intent.getBooleanExtra("cover", true)) demoCover() else null
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)) }
        // width x height in dp: phone 2x1, 4x1, 2x2, narrow 2x4, 4x2, 4x3, and the Tab S9 Ultra's wide card.
        for ((w, h) in listOf(110 to 56, 280 to 56, 150 to 150, 160 to 300, 320 to 170, 340 to 250, 640 to 280)) {
            val size = pickSize(MUSIC_SIZES, w.toFloat(), h.toFloat())
            column.addView(TextView(this).apply { text = "$w x $h dp: $size" })
            val host = FrameLayout(this)
            host.addView(OrdoWidgets.musicViews(this, size, state, cover).apply(this, host))
            column.addView(host, LinearLayout.LayoutParams(dp(w), dp(h)).apply { bottomMargin = dp(12) })
        }
        setContentView(ScrollView(this).apply { addView(column, ViewGroup.LayoutParams(-1, -2)) })
    }

    private fun dp(value: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    /** A stand-in cover, so the real-cover path is shown without a music file on the device. */
    private fun demoCover(): Bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, 512f, 512f, 0xFF1B2A6B.toInt(), 0xFFE0703A.toInt(), Shader.TileMode.CLAMP)
        })
    }
}
