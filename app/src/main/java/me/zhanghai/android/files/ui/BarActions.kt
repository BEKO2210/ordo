/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.withTranslation
import androidx.core.view.descendants
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import me.zhanghai.android.files.R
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

/** Keep the leading visible actions, independent of AppCompat's half-screen ifRoom budget.
 * A single ifRoom failure can send the entire group to More, including an always item. */
internal fun Toolbar.showBarIcons(ids: IntArray, slots: Int) {
    var remaining = slots
    for (id in ids) {
        val item = menu.findItem(id) ?: continue
        if (!item.isVisible) continue
        item.setShowAsAction(if (remaining-- > 0) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_NEVER)
    }
}

/** Reserve Close, More and the selection count. Keep the primary action even in a narrow window. */
internal fun Toolbar.fitSelectionActions(count: TextView, label: String, number: Int, vararg ids: Int) {
    val density = resources.displayMetrics.density
    val icon = resources.getDimensionPixelSize(R.dimen.touch_target_size)
    val navigation = maxOf(currentContentInsetStart, (56 * density).roundToInt())
    val room = width - paddingLeft - paddingRight - navigation - icon
    val digits = String.format(resources.configuration.locales[0], "%d", number)
    val paint = Paint(count.paint).apply { textSize = TextViewCompat.getAutoSizeMinTextSize(count).toFloat() }
    // A centred 24 dp drawable and its two paddings may round up by one pixel.
    val slot = icon + 1
    val minimum = paint.measureText(digits) + 4 * density
    val slots = ((room - minimum) / slot).toInt().coerceAtLeast(1)
    showBarIcons(ids, slots)
    val visible = minOf(slots, ids.count { menu.findItem(it).isVisible })
    count.contentDescription = label
    count.text = if (paint.measureText(label) <= room - visible * slot) label else digits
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
    private var stackedGravity: Int? = null
    private var offset = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val sign = icon ?: return
        val stacked = stackedGravity ?: iconGravity
        if (parent !is ActionMenuView || text.isEmpty() ||
            (stacked != ICON_GRAVITY_TOP && stacked != ICON_GRAVITY_TEXT_TOP)) return

        // The layout includes the font's top and bottom padding, which lineHeight omits.
        // On a short bar put the icon beside the word and measure that row again.
        val iconHeight = if (iconSize > 0) iconSize else sign.intrinsicHeight
        val needed = paddingTop + iconHeight + iconPadding + layout.height + paddingBottom
        val short = MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED &&
            needed > MeasureSpec.getSize(heightMeasureSpec)
        val gravity = if (short) ICON_GRAVITY_TEXT_START else stacked
        if (gravity != iconGravity) {
            stackedGravity = if (short) stacked else null
            iconGravity = gravity
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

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
internal open class BarActionColumn(context: Context, private val sharedLabelRow: Boolean = false) : LinearLayout(context) {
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
        if (sharedLabelRow) {
            // Centre the line on the button's lower edge. The two shifts must still sum to
            // twice the centre correction. Move only the artwork inside the touch target.
            label.translationY = -(label.height / 2 / label.minLines.coerceAtLeast(1)).toFloat()
            val shift = (2 * offset - label.translationY).roundToInt().coerceIn(-image.paddingTop, image.paddingBottom)
            if (shift != 0) image.setPadding(
                image.paddingLeft, image.paddingTop + shift, image.paddingRight, image.paddingBottom - shift
            )
        } else {
            frame.translationY = offset
            label.translationY = offset
        }
    }
}

/** TextView centres the font's line, including space for accents and descenders. Use the actual word. */
internal fun TextView.centreBarLabel() {
    // Scrolling moves the whole button's bounds in its parent's coordinates. In a 48 dp
    // ActionMenuView there is no slack. Centre the ink inside the existing hit area.
    val line = layout ?: return
    if (line.lineCount != 1 || line.text.isEmpty()) return
    val letters = Rect()
    paint.getTextBounds(line.text.toString(), 0, line.text.length, letters)
    val room = (height - line.height).coerceAtLeast(0)
    val inset = (line.height - 2 * line.getLineBaseline(0) - letters.top - letters.bottom).coerceIn(-room, room)
    val top = inset.coerceAtLeast(0)
    val bottom = (-inset).coerceAtLeast(0)
    if (top != paddingTop || bottom != paddingBottom) setPaddingRelative(paddingStart, top, paddingEnd, bottom)
}

private fun TextView.barLabelOffset(iconTop: Int? = null, available: Int = height, origin: Int = 0): Float {
    val label = layout?.text?.toString() ?: return 0f
    if (label.isEmpty() || lineCount != 1) return 0f
    val letters = Rect()
    paint.getTextBounds(label, 0, label.length, letters)
    val first = iconTop ?: (baseline + letters.top)
    val last = origin + baseline + letters.bottom
    return (available - first - last) / 2f
}
