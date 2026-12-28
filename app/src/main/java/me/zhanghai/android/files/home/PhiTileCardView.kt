/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Context
import android.util.AttributeSet
import android.view.View.MeasureSpec
import android.graphics.Canvas
import androidx.appcompat.widget.AppCompatImageView
import me.zhanghai.android.files.ui.FocusCrop
import me.zhanghai.android.files.settings.Settings
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

internal const val PHI = 1.6180339887

/** Height of a tile of [widthPx] in the golden ratio, width : height = φ : 1. */
internal fun phiTileHeight(widthPx: Int): Int = (widthPx / PHI).roundToInt()

/**
 * A card that is φ times as wide as it is high. When its content needs more height (large text size, narrow phone)
 * it grows to the content instead of cutting it.
 */
class PhiTileCardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle
) : MaterialCardView(context, attrs, defStyleAttr) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return
        val height = phiTileHeight(measuredWidth)
        if (measuredHeight < height) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }
}

class PhiImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatImageView(context, attrs, defStyleAttr) {
    private val crop = FocusCrop(this)
    var focusCropEnabled: Boolean
        get() = crop.enabled
        set(value) { crop.enabled = value }
    internal var legacyWidth = 0
    internal var captionHeight = 0

    override fun onDraw(canvas: Canvas) {
        crop.update()
        super.onDraw(canvas)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY &&
            MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
            val config = resources.configuration
            val height = if (Settings.isNewDesign) homeRecentImageHeight(
                width, (config.screenHeightDp * resources.displayMetrics.density).roundToInt(),
                legacyWidth.takeIf { it > 0 } ?: width, homeRecentShortWindow(config.screenHeightDp), captionHeight
            ) else phiTileHeight(width)
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
}
