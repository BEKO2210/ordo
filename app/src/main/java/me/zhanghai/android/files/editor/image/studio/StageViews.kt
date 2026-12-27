/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** The photo with everything that lies on it; it tells when a finger comes and goes, whoever then uses the touch. */
class StageLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    var onFinger: ((down: Boolean) -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onFinger?.invoke(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> onFinger?.invoke(false)
        }
        return super.dispatchTouchEvent(event)
    }
}

/** One short sentence on the photo that says what the finger does there. A small hand shows it the first times. */
@SuppressLint("ViewConstructor")
internal class HintPill(context: Context) : LinearLayout(context) {
    private val hand = ImageView(context).apply {
        setImageDrawable(context.sign(R.drawable.studio_tap_icon_24dp).apply { setTint(0xFFFFFFFF.toInt()) })
    }
    private val sentence = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        gravity = Gravity.CENTER_VERTICAL
    }
    private var shown = 0

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = pane(context, 20, 0xE61A1B1E.toInt())
        minimumHeight = context.dpToDimensionPixelSize(40)
        val side = context.dpToDimensionPixelSize(14)
        setPadding(side, context.dpToDimensionPixelSize(8), side, context.dpToDimensionPixelSize(8))
        val size = context.dpToDimensionPixelSize(20)
        addView(hand, LayoutParams(size, size).apply { marginEnd = context.dpToDimensionPixelSize(8) })
        addView(sentence)
        isVisible = false
        // The photo under it is what should be touched.
        isClickable = false
    }

    fun show(text: Int) {
        if (shown == text) return
        shown = text
        sentence.setText(text)
        isVisible = true
        contentDescription = sentence.text
        hand.animate().cancel()
        hand.translationX = 0f
        val seen = defaultSharedPreferences.getInt(KEY_SEEN + context.resources.getResourceEntryName(text), 0)
        if (seen < TIMES && Motion.any) wave(3)
        if (Motion.any) {
            alpha = 0f
            animate().alpha(1f).setDuration(240).start()
        }
    }

    private fun wave(times: Int) {
        if (times == 0 || !isVisible) return
        val way = context.dpToDimension(6)
        hand.animate().translationX(way).setDuration(450).withEndAction {
            hand.animate().translationX(-way).setDuration(450).withEndAction { wave(times - 1) }.start()
        }.start()
    }

    /** The first touch says that it was understood. */
    fun touched() {
        if (!isVisible) return
        val key = KEY_SEEN + context.resources.getResourceEntryName(shown)
        defaultSharedPreferences.edit { putInt(key, defaultSharedPreferences.getInt(key, 0) + 1) }
        isVisible = false
    }

    fun hide() {
        shown = 0
        isVisible = false
    }

    private companion object {
        const val KEY_SEEN = "studio_hint_"
        const val TIMES = 3
    }
}

/** The bar at the foot of a tool: X gives the tool's change back, the tick keeps it; between them the tool says its name. */
@SuppressLint("ViewConstructor")
internal class ToolBarView(context: Context) : LinearLayout(context) {
    private val name = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
        textSize = 16f
        gravity = Gravity.CENTER
        maxLines = 2
        // A long name gets smaller in a large font instead of losing its end.
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 12, (16 * resources.configuration.fontScale).toInt().coerceAtLeast(13), 1,
            android.util.TypedValue.COMPLEX_UNIT_DIP)
        androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
    }
    private val cancel = button(R.drawable.studio_close_icon_24dp, R.string.image_editor_cancel)
    private val more = button(R.drawable.image_editor_more_vert_icon_24dp, androidx.appcompat.R.string.abc_action_menu_overflow_description)
    private val done = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        setTextColor(0xFFFFFFFF.toInt())
        setText(R.string.backup_done_action)
        contentDescription = text
        gravity = Gravity.CENTER
        maxLines = 1
        val size = context.dpToDimensionPixelSize(24)
        setCompoundDrawables(null, context.sign(R.drawable.studio_check_icon_24dp).apply { setBounds(0, 0, size, size); setTint(0xFFFFFFFF.toInt()) }, null, null)
        minWidth = context.dpToDimensionPixelSize(48)
        minHeight = minWidth
        setPadding(context.dpToDimensionPixelSize(4), context.dpToDimensionPixelSize(3), context.dpToDimensionPixelSize(4), 0)
        isClickable = true
        isFocusable = true
        accessibilityDelegate = ButtonRole
        springOnTouch()
    }
    private val balance = View(context)

    init {
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(BAR)
        val edge = context.dpToDimensionPixelSize(8)
        setPadding(edge, edge, edge, edge)
        val size = context.dpToDimensionPixelSize(48)
        addView(cancel, LayoutParams(size, size))
        // As much on the left as the overflow takes on the right, so the name stands in the middle.
        addView(balance, LayoutParams(size, 1))
        addView(name, LayoutParams(0, size, 1f))
        addView(more, LayoutParams(size, size))
        addView(done, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        isClickable = true
    }

    private fun button(icon: Int, text: Int) = ImageButton(context, null, 0, R.style.Widget_Ordo_Studio_Icon).apply {
        setImageDrawable(context.sign(icon))
        contentDescription = context.getString(text)
        TooltipCompat.setTooltipText(this, contentDescription)
    }

    fun show(title: Int, onCancel: () -> Unit, onDone: (() -> Unit)?, onMore: ((View) -> Unit)?) {
        name.setText(title)
        // The photo's own overflow is on screen too: this one says whose it is.
        more.contentDescription = if (title == R.string.image_editor_tool_part) context.getString(R.string.image_editor_more_local_options)
            else "${context.getString(title)}: ${context.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description)}"
        cancel.setOnClickListener { onCancel() }
        done.setOnClickListener { onDone?.invoke() }
        // As many places on the right as on the left, so the name does not jump when the tick comes.
        done.visibility = if (onDone != null) View.VISIBLE else if (onMore != null) View.GONE else View.INVISIBLE
        more.setOnClickListener { onMore?.invoke(it) }
        more.isVisible = onMore != null
        balance.isVisible = done.isVisible || onMore == null
        done.measure(0, 0)
        val place = context.dpToDimensionPixelSize(48)
        balance.layoutParams.width = done.measuredWidth - if (onMore == null) place else 0
        balance.requestLayout()
    }
}

/** The brush in its real size in the middle of the photo while its size changes. */
@SuppressLint("ViewConstructor")
internal class BrushPreviewView(context: Context) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(2)
        color = 0xFFFFFFFF.toInt()
        setShadowLayer(context.dpToDimension(2), 0f, 0f, 0x99000000.toInt())
    }
    private val leave = Runnable { if (Motion.any) animate().alpha(0f).setDuration(240).start() else alpha = 0f }
    private var radius = 0f
    var imageBounds = RectF()

    init {
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** [size] of the picture's shorter side, as brush strokes count it. */
    fun show(size: Float) {
        radius = size * minOf(imageBounds.width(), imageBounds.height()) / 2
        animate().cancel()
        alpha = 1f
        invalidate()
        removeCallbacks(leave)
        postDelayed(leave, 900)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(leave)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (imageBounds.isEmpty) return
        canvas.drawCircle(imageBounds.centerX(), imageBounds.centerY(), radius, fill)
        canvas.drawCircle(imageBounds.centerX(), imageBounds.centerY(), radius, line)
    }
}

/** What an AI step made, over the picture it was made from; a finger on it shows the picture before. */
@SuppressLint("ViewConstructor")
internal class ResultView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val square = context.dpToDimension(8)
    private val dark = Paint().apply { color = 0xFF3A3D43.toInt() }
    private val light = Paint().apply { color = 0xFF5A5E66.toInt() }
    var imageBounds = RectF()
        set(value) {
            field = RectF(value)
            invalidate()
        }
    var result: Bitmap? = null
        set(value) {
            field = value
            isVisible = value != null
            invalidate()
        }
    /** False while more is painted on it: then the touch belongs to the brush. */
    var comparing = true

    init {
        isVisible = false
        contentDescription = context.getString(R.string.image_editor_hint_result)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!comparing) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> alpha = 0f
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> alpha = 1f
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = result ?: return
        if (imageBounds.isEmpty) return
        if (bitmap.hasAlpha()) {
            canvas.save()
            canvas.clipRect(imageBounds)
            canvas.drawRect(imageBounds, dark)
            var row = 0
            var y = imageBounds.top
            while (y < imageBounds.bottom) {
                var x = imageBounds.left + if (row % 2 == 0) 0f else square
                while (x < imageBounds.right) {
                    canvas.drawRect(x, y, x + square, y + square, light)
                    x += 2 * square
                }
                y += square
                row++
            }
            canvas.restore()
        }
        canvas.drawBitmap(bitmap, null, imageBounds, paint)
    }
}
