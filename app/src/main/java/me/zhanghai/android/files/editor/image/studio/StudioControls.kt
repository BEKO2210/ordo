/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.TooltipCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.Adjustment
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.ui.BarActionColumn
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** What a tool is called in the studio: what it does, in the words of somebody who has never edited a photo. */
internal val Tool.plainName: Int
    get() = when (this) {
        Tool.LOOKS -> R.string.image_editor_tool_filter
        Tool.HEAL -> R.string.image_editor_tool_spots
        Tool.LOCAL -> R.string.image_editor_tool_part
        Tool.HSL -> R.string.image_editor_tool_colors
        Tool.GRADING -> R.string.image_editor_tool_tint
        else -> label
    }

/** The studio's own thin signs, one weight for all. */
internal val Tool.outline: Int
    get() = when (this) {
        Tool.AI -> R.drawable.studio_ai_icon_24dp
        Tool.LIGHT -> R.drawable.studio_light_icon_24dp
        Tool.COLOR -> R.drawable.studio_color_icon_24dp
        Tool.LOOKS -> R.drawable.studio_looks_icon_24dp
        Tool.CROP -> R.drawable.studio_crop_icon_24dp
        Tool.HEAL -> R.drawable.studio_heal_icon_24dp
        Tool.LOCAL -> R.drawable.studio_local_icon_24dp
        Tool.CURVES -> R.drawable.studio_curves_icon_24dp
        Tool.HSL -> R.drawable.studio_hsl_icon_24dp
        Tool.GRADING -> R.drawable.studio_grading_icon_24dp
        Tool.EFFECTS -> R.drawable.studio_effects_icon_24dp
        Tool.DETAIL -> R.drawable.studio_detail_icon_24dp
    }

internal val Adjustment.outline: Int
    get() = when (this) {
        Adjustment.EXPOSURE -> R.drawable.studio_exposure_icon_24dp
        Adjustment.CONTRAST -> R.drawable.studio_contrast_icon_24dp
        Adjustment.HIGHLIGHTS -> R.drawable.studio_highlights_icon_24dp
        Adjustment.SHADOWS -> R.drawable.studio_shadows_icon_24dp
        Adjustment.WHITES -> R.drawable.studio_whites_icon_24dp
        Adjustment.BLACKS -> R.drawable.studio_blacks_icon_24dp
        Adjustment.LEVELS -> R.drawable.studio_levels_icon_24dp
        Adjustment.TEMPERATURE -> R.drawable.studio_temperature_icon_24dp
        Adjustment.TINT -> R.drawable.studio_tint_icon_24dp
        Adjustment.SATURATION -> R.drawable.studio_saturation_icon_24dp
        Adjustment.VIBRANCE -> R.drawable.studio_vibrance_icon_24dp
        Adjustment.CLARITY -> R.drawable.studio_clarity_icon_24dp
        Adjustment.TEXTURE -> R.drawable.studio_texture_icon_24dp
        Adjustment.DEHAZE -> R.drawable.studio_dehaze_icon_24dp
        Adjustment.VIGNETTE -> R.drawable.studio_effects_icon_24dp
        Adjustment.VIGNETTE_MIDPOINT -> R.drawable.studio_midpoint_icon_24dp
        Adjustment.VIGNETTE_FEATHER, Adjustment.BRUSH_SOFTNESS, Adjustment.GRADIENT_FEATHER -> R.drawable.studio_feather_icon_24dp
        Adjustment.GRAIN -> R.drawable.studio_grain_icon_24dp
        Adjustment.GRAIN_SIZE -> R.drawable.studio_scatter_icon_24dp
        Adjustment.SHARPEN -> R.drawable.studio_sharpen_icon_24dp
        Adjustment.SHARPEN_RADIUS -> R.drawable.studio_radius_icon_24dp
        Adjustment.SHARPEN_MASKING -> R.drawable.studio_masking_icon_24dp
        Adjustment.NOISE_LUMINANCE -> R.drawable.studio_noise_icon_24dp
        Adjustment.NOISE_COLOR -> R.drawable.studio_color_noise_icon_24dp
        Adjustment.HUE, Adjustment.GRADING_HUE -> R.drawable.studio_color_icon_24dp
        Adjustment.LIGHTNESS -> R.drawable.studio_lightness_icon_24dp
        Adjustment.GRADING_AMOUNT, Adjustment.LUT_STRENGTH -> R.drawable.studio_strength_icon_24dp
        Adjustment.GRADING_BALANCE -> R.drawable.studio_balance_icon_24dp
        Adjustment.GRADING_BLEND -> R.drawable.studio_blend_icon_24dp
        Adjustment.BRUSH_SIZE -> R.drawable.studio_size_icon_24dp
        Adjustment.OPACITY -> R.drawable.studio_layer_icon_24dp
        Adjustment.STRAIGHTEN -> R.drawable.studio_rotate_icon_24dp
    }

internal fun Context.sign(icon: Int): Drawable = AppCompatResources.getDrawable(this, icon)!!.mutate()

/** A plain dot in a colour that a choice is about. */
internal fun dot(colour: Int): Drawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colour) }

/** A column beside the picture grows with the font, but only so far that the picture stays the largest thing. */
internal fun Context.widerWithFont(width: Int): Int = (width * resources.configuration.fontScale.coerceIn(1f, 1.3f)).roundToInt()

/** A whole number of the tools in [row], each [least] to [most] high, fills this rail, so that none is cut at rest. */
internal fun ScrollView.fitItems(row: ViewGroup, least: Int, most: Int) {
    val room = height - paddingTop - paddingBottom
    if (room <= 0) return
    val item = room / (room / least).coerceIn(1, row.childCount)
    row.children.forEach { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, minOf(item, most)) }
}

/** Scrolls [item] to the middle of this rail, onto a whole item as at rest. */
internal fun ScrollView.showItem(item: View) {
    val y = if (item.height == 0) 0 else (item.top - (height - item.height) / 2).coerceAtLeast(0) / item.height * item.height
    if (Motion.any) smoothScrollTo(0, y) else scrollTo(0, y)
}

internal fun studioLabel(context: Context, name: CharSequence) = TextView(context).apply {
    TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
    text = name
    gravity = Gravity.CENTER
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** As wide as the longest word needs, so that no name breaks inside a word at a large font. */
internal fun TextView.widestWord(): Int = text.split(' ').maxOf { paint.measureText("$it ") }.toInt() + 1

/** How many lines the text breaks into at [width], broken only between words. */
internal fun TextView.linesAt(width: Int): Int {
    var lines = 1
    var used = 0f
    for (word in text.split(' ')) {
        val needed = paint.measureText("$word ")
        if (used > 0f && used + needed > width) {
            lines++
            used = 0f
        }
        used += needed
    }
    return lines
}

/** The least width at which the name stands on two lines. */
private fun TextView.twoLineWidth(): Int {
    var width = widestWord()
    while (linesAt(width) > 2) width += context.dpToDimensionPixelSize(8)
    return width
}

private fun quietToWhite(chosen: Float) = ColorUtils.blendARGB(QUIET, 0xFFFFFFFF.toInt(), chosen)

private fun ImageView.tint(colour: Int) = ImageViewCompat.setImageTintList(this, android.content.res.ColorStateList.valueOf(colour))

/** One tool family of the dock: a thin sign and its name; the active one stands in a filled field. [named] is off in the slim rail. */
@SuppressLint("ViewConstructor")
internal class StudioToolView(context: Context, name: String, icon: Drawable, private val accent: KindTone, private val named: Boolean = true) :
    BarActionColumn(context) {
    private val sign = ImageView(context).apply { setImageDrawable(icon) }
    private val field = View(context).apply {
        background = GradientDrawable().apply { cornerRadius = context.dpToDimension(12); setColor(accent.deep) }
    }
    private val label = studioLabel(context, name).apply { maxLines = 1 }
    private val chosen = SpringValue(this, 0f, .004f, ::showChosen)

    /** What the item needs so that its name is whole. */
    val leastWidth: Int
        get() = maxOf(context.dpToDimensionPixelSize(62), label.paint.measureText(label.text.toString()).toInt() + context.dpToDimensionPixelSize(4))

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(0, context.dpToDimensionPixelSize(8), 0, context.dpToDimensionPixelSize(8))
        val small = context.dpToDimensionPixelSize(24)
        addView(FrameLayout(context).apply {
            addView(field, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(sign, FrameLayout.LayoutParams(small, small, Gravity.CENTER))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LayoutParams(context.dpToDimensionPixelSize(44), context.dpToDimensionPixelSize(if (named) 34 else 40)))
        if (named) addView(label, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dpToDimensionPixelSize(4)
        }) else TooltipCompat.setTooltipText(this, name)
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
        showChosen(0f)
    }

    private fun showChosen(now: Float) {
        val shown = now.coerceIn(0f, 1f)
        field.alpha = shown
        field.scaleX = .6f + .4f * now
        field.scaleY = field.scaleX
        sign.tint(ColorUtils.blendARGB(QUIET, onTile(accent.deep), shown))
        label.setTextColor(quietToWhite(shown))
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        chosen.to(if (selected) 1f else 0f)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
    }
}

/**
 * One option of a tool: its sign in a circle, its name below, or beside it in the column of a wide screen ([inList]). With a
 * [ring] it is an adjustment, as the galleries of phones show it: untouched it carries its sign, changed its value in the
 * accent with an arc, chosen it is filled and shows the value it is being set to. [choice] makes it one of several shapes.
 */
@SuppressLint("ViewConstructor")
internal class StudioOptionView(
    context: Context, name: String, icon: Drawable, private val accent: KindTone, private val ring: Boolean = false,
    private val inList: Boolean = false, private val choice: Boolean = false
) : LinearLayout(context), Checkable {
    private val stroke = context.dpToDimension(2)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; color = 0x33FFFFFF }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()
    private var progress = 0f
    private var share = 0f
    private var value = ""
    private val sign = ImageView(context).apply {
        setImageDrawable(icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    private val number = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
        gravity = Gravity.CENTER
        maxLines = 1
        includeFontPadding = false
        fontFeatureSettings = "tnum"
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 9, 14, 1, TypedValue.COMPLEX_UNIT_DIP)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val circle: FrameLayout = object : FrameLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            val inset = stroke / 2 + 1
            oval.set(inset, inset, width - inset, height - inset)
            fill.color = ColorUtils.blendARGB(CIRCLE, accent.deep, progress)
            canvas.drawOval(oval, fill)
            if (ring) {
                if (progress < 1f) canvas.drawOval(oval, track)
                arc.color = ColorUtils.blendARGB(accent.light, 0xFFFFFFFF.toInt(), progress)
                if (share != 0f) canvas.drawArc(oval, -90f, share.coerceIn(-1f, 1f) * 360f, false, arc)
            }
            super.dispatchDraw(canvas)
        }
    }
    private val label = studioLabel(context, name).apply { maxLines = 2 }
    private val chosen = SpringValue(this, 0f, .004f, ::showChosen)

    val leastWidth = maxOf(context.dpToDimensionPixelSize(68), label.twoLineWidth() + context.dpToDimensionPixelSize(6))

    /** Lines of the name; a row gives all its names the same, or the last one alone would decide the row's height. */
    var lines = 1
        set(value) {
            field = value
            label.setLines(value)
        }

    fun linesAt(width: Int) = label.linesAt(width)

    init {
        val size = context.dpToDimensionPixelSize(48)
        val small = context.dpToDimensionPixelSize(24)
        circle.addView(sign, FrameLayout.LayoutParams(small, small, Gravity.CENTER))
        circle.addView(number, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT).apply {
            val edge = context.dpToDimensionPixelSize(6)
            setMargins(edge, 0, edge, 0)
        })
        circle.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (inList) {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dpToDimensionPixelSize(56)
            setPadding(context.dpToDimensionPixelSize(4), 0, context.dpToDimensionPixelSize(8), 0)
            label.gravity = Gravity.START
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            addView(circle, LayoutParams(size, size))
            addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dpToDimensionPixelSize(10) })
        } else {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, context.dpToDimensionPixelSize(4), 0, context.dpToDimensionPixelSize(6))
            addView(circle, LayoutParams(size, size))
            addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dpToDimensionPixelSize(4)
            })
        }
        contentDescription = name
        isClickable = true
        isFocusable = true
        springOnTouch()
        showChosen(0f)
    }

    private fun showChosen(now: Float) {
        progress = now.coerceIn(0f, 1f)
        val numbered = ring && (isSelected || share != 0f)
        sign.isVisible = !numbered
        number.isVisible = numbered
        sign.tint(quietToWhite(progress))
        number.setTextColor(ColorUtils.blendARGB(accent.light, onTile(accent.deep), progress))
        label.setTextColor(quietToWhite(progress))
        circle.invalidate()
    }

    /** [share] of the ring from -1 to 1, 0 for an untouched value, which [text] says in figures. */
    fun show(share: Float, text: String) {
        if (this.share == share && value == text) return
        this.share = share
        value = text
        number.text = text
        ViewCompat.setStateDescription(this, text)
        showChosen(chosen.value)
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        chosen.to(if (selected) 1f else 0f)
        showChosen(chosen.value)
    }

    override fun isChecked() = choice && isSelected

    override fun setChecked(checked: Boolean) {
        isSelected = checked
    }

    override fun toggle() = setChecked(!isChecked)

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = (if (choice) RadioButton::class.java else Button::class.java).name
        info.isCheckable = choice
        info.isChecked = isChecked
    }
}

/**
 * How much of its ring a value fills, from -1 to 1. A value counted from its middle ("+12", contrast, exposure) grows to both
 * sides from the top; a share of something ("50 %", a size) fills the ring from empty to full.
 */
internal fun dialShare(minimum: Float, maximum: Float, neutral: Float, value: Float): Float {
    val twoSided = minimum < 0f || neutral == 1f && maximum > 1f
    val share = if (!twoSided) (value - minimum) / (maximum - minimum)
        else if (value >= neutral) (value - neutral) / (maximum - neutral)
        else (value - neutral) / (neutral - minimum)
    return share.coerceIn(-1f, 1f)
}
