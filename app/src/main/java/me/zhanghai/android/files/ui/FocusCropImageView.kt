/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.widget.ImageView

internal data class FocusCropTransform(val scale: Float, val x: Float, val y: Float)

internal fun focusCropTransform(imageWidth: Int, imageHeight: Int, width: Int, height: Int): FocusCropTransform {
    if (imageWidth <= 0 || imageHeight <= 0 || width <= 0 || height <= 0) return FocusCropTransform(1f, 0f, 0f)
    val scale = maxOf(width.toFloat() / imageWidth, height.toFloat() / imageHeight)
    val scaledHeight = imageHeight * scale
    return FocusCropTransform(
        scale, (width - imageWidth * scale) / 2f,
        (height / 2f - scaledHeight / 3f).coerceIn(minOf(0f, height - scaledHeight), 0f)
    )
}

open class FocusCropImageView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : DisabledAlphaImageView(context, attrs, defStyleAttr) {
    private var crop: FocusCrop? = null
    var focusCropEnabled: Boolean
        get() = crop?.enabled == true
        set(value) {
            (crop ?: FocusCrop(this).also { crop = it }).enabled = value
        }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        crop?.invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        crop?.update()
    }

    override fun onDraw(canvas: Canvas) {
        crop?.update()
        super.onDraw(canvas)
    }
}

internal class FocusCrop(private val view: ImageView) {
    var enabled = false
        set(value) {
            field = value
            invalidate()
        }

    private var cropWidth = -1
    private var cropHeight = -1
    private var sourceWidth = -1
    private var sourceHeight = -1
    private var cropMatrix: Matrix? = null

    fun invalidate() {
        cropWidth = -1
        update()
    }

    fun update() = with(view) {
        if (!enabled) return@with
        // Crossfades can change their intrinsic size without replacing the drawable.
        val image = drawable
        val imageWidth = image?.intrinsicWidth ?: 0
        val imageHeight = image?.intrinsicHeight ?: 0
        val width = width - paddingLeft - paddingRight
        val height = height - paddingTop - paddingBottom
        if (cropWidth == width && cropHeight == height && sourceWidth == imageWidth && sourceHeight == imageHeight) return@with
        cropWidth = width
        cropHeight = height
        sourceWidth = imageWidth
        sourceHeight = imageHeight
        if (imageWidth <= 0 || imageHeight <= 0) {
            scaleType = ImageView.ScaleType.FIT_XY
            imageMatrix = Matrix()
            return@with
        }
        val crop = focusCropTransform(imageWidth, imageHeight, width, height)
        val matrix = cropMatrix ?: Matrix().also { cropMatrix = it }
        matrix.setScale(crop.scale, crop.scale)
        matrix.postTranslate(crop.x, crop.y)
        scaleType = ImageView.ScaleType.MATRIX
        imageMatrix = matrix
    }
}
