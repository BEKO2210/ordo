/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** The ways to choose a part of the photo, each with an everyday example. */
internal enum class AreaKind(val title: Int, val example: Int) {
    GRADIENT(R.string.image_editor_area_gradient, R.string.image_editor_area_gradient_example),
    CIRCLE(R.string.image_editor_area_circle, R.string.image_editor_area_circle_example),
    BRUSH(R.string.image_editor_brush, R.string.image_editor_area_brush_example)
}

/** One way to choose a part: the user's own photo with the part it would take, its name and what it is good for. */
@SuppressLint("ViewConstructor")
internal class AreaCardView(context: Context, private val kind: AreaKind, private val photo: Bitmap?, private val tint: Int) :
    LinearLayout(context) {
    private val picture = object : View(context) {
        private val matrix = Matrix()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val veil = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            photo?.let {
                val scale = maxOf(w / it.width.toFloat(), h / it.height.toFloat())
                matrix.setScale(scale, scale)
                matrix.postTranslate((w - it.width * scale) / 2, (h - it.height * scale) / 2)
            }
            val clear = tint and 0xFFFFFF
            veil.shader = when (kind) {
                AreaKind.GRADIENT -> LinearGradient(0f, h * .1f, 0f, h * .62f, tint, clear, Shader.TileMode.CLAMP)
                AreaKind.CIRCLE -> RadialGradient(w / 2f, h * .48f, minOf(w, h) * .4f, intArrayOf(tint, tint, clear),
                    floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
                AreaKind.BRUSH -> null
            }
            if (kind == AreaKind.BRUSH) veil.apply {
                color = tint
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = h * .2f
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (photo != null) canvas.drawBitmap(photo, matrix, paint)
            if (kind != AreaKind.BRUSH) return canvas.drawPaint(veil)
            val path = android.graphics.Path().apply {
                moveTo(width * .2f, height * .62f)
                cubicTo(width * .38f, height * .3f, width * .52f, height * .8f, width * .8f, height * .38f)
            }
            canvas.drawPath(path, veil)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(RAISED)
        clipToRoundRect(context.dpToDimension(12))
        val edge = context.dpToDimensionPixelSize(10)
        addView(picture, LayoutParams(LayoutParams.MATCH_PARENT, context.dpToDimensionPixelSize(96)))
        addView(TextView(context).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
            textSize = 14f
            setPadding(edge, edge, edge, 0)
            setText(kind.title)
        })
        addView(TextView(context).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT
            setTextColor(QUIET)
            setPadding(edge, 0, edge, edge)
            gravity = Gravity.TOP
            setText(kind.example)
        })
        contentDescription = "${context.getString(kind.title)}, ${context.getString(kind.example)}"
        isClickable = true
        isFocusable = true
        accessibilityDelegate = ButtonRole
        springOnTouch()
    }
}
