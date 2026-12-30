/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.withTranslation
import androidx.core.view.descendants
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

/** Keep the styled margins when applying window insets, even on repeated dispatch. */
internal class BarPadding(private val bar: View) {
    private val left = bar.paddingLeft
    private val right = bar.paddingRight
    private val top = bar.paddingTop
    private val bottom = bar.paddingBottom

    fun apply(insets: Insets, above: Int = insets.top, below: Int = 0) {
        bar.setPadding(left + insets.left, top + above, right + insets.right, bottom + below)
    }
}

/** Transparent space above the drawing differs for every sign. Read only the small icon,
 * once when it changes, never during drawing. */
private class IconInk {
    private var last: Drawable? = null
    private var first = 0

    fun top(sign: Drawable): Int {
        if (sign.bounds.isEmpty) return 0
        if (sign !== last) {
            last = sign
            val bitmap = sign.toBitmap(sign.bounds.width(), sign.bounds.height())
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            first = pixels.indexOfFirst { it ushr 24 >= 32 }.coerceAtLeast(0) / bitmap.width
        }
        return sign.bounds.top + first
    }
}

/** Centre the icon and its label together, leaving the ripple and hit area in place. */
class BarActionButton @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, style: Int = com.google.android.material.R.attr.materialButtonStyle
) : MaterialButton(context, attrs, style) {
    private val ink = IconInk()
    private var offset = 0f

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val sign = icon
        offset = if (sign != null && (iconGravity == ICON_GRAVITY_TOP || iconGravity == ICON_GRAVITY_TEXT_TOP))
            barLabelOffset(paddingTop + ink.top(sign)) else 0f
    }

    override fun onDraw(canvas: Canvas) = canvas.withTranslation(y = offset) { super.onDraw(this) }
}

/** The same geometry for a label with a compound drawable. */
internal class BarLabel(context: Context) : AppCompatTextView(context) {
    private val ink = IconInk()
    private var offset = 0f

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        offset = barLabelOffset(compoundDrawables[1]?.let { paddingTop + ink.top(it) })
    }

    override fun onDraw(canvas: Canvas) = canvas.withTranslation(y = offset) { super.onDraw(this) }
}

/** A single clickable column with an image (optionally in a frame) and a separate word. */
internal open class BarActionColumn(context: Context) : LinearLayout(context) {
    private val ink = IconInk()

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val image = descendants.filterIsInstance<ImageView>().firstOrNull() ?: return
        val sign = image.drawable ?: return
        val label = getChildAt(1) as? TextView ?: return
        val frame = getChildAt(0)
        val point = floatArrayOf(0f, ink.top(sign).toFloat())
        image.imageMatrix.mapPoints(point)
        val top = image.top + image.paddingTop + point[1] + if (frame === image) 0 else frame.top
        val offset = label.barLabelOffset(top.roundToInt(), height, label.top)
        frame.translationY = offset
        label.translationY = offset
    }
}

/** TextView centres the font's line, including space for accents and descenders. Use the actual word. */
internal fun TextView.centreBarLabel() = scrollTo(scrollX, -barLabelOffset().roundToInt())

private fun TextView.barLabelOffset(iconTop: Int? = null, available: Int = height, origin: Int = 0): Float {
    val label = layout?.text?.toString() ?: return 0f
    if (label.isEmpty() || lineCount != 1) return 0f
    val letters = Rect()
    paint.getTextBounds(label, 0, label.length, letters)
    val first = iconTop ?: (baseline + letters.top)
    val last = origin + baseline + letters.bottom
    return (available - first - last) / 2f
}
