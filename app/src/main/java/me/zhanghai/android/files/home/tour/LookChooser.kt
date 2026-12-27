/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isInvisible
import androidx.core.widget.TextViewCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.design.ColourWorldSheet
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ordoSpring
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** A view that is one of several to choose from: TalkBack reads it as a radio button. */
private fun View.speakAsRadioButton(isChosen: () -> Boolean) {
    accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = "android.widget.RadioButton"
            info.isCheckable = true
            @Suppress("DEPRECATION")
            info.isChecked = isChosen()
        }
    }
}

private fun rounded(context: Context, radius: Float): RippleDrawable = RippleDrawable(
    ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.12f)), null,
    GradientDrawable().apply { cornerRadius = context.dpToDimension(radius); setColor(Color.WHITE) }
)

/**
 * The two designs side by side, each a small phone with its name below; the chosen one stands in front. Measures the phones so
 * that both fit whatever is left of the screen.
 */
class LookChooser @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private class Option(val isNew: Boolean, val phone: HomePreview, val name: TextView, val hint: TextView, val touch: View) {
        val springs = listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y).map { SpringAnimation(phone, it).setSpring(ordoSpring(1f)) }
    }

    private val dp = context.dpToDimension(1f)
    private val options: List<Option>
    private var chosen: TourLook = TourLook.current

    /** Somebody tapped one of the two. */
    var onChoose: (isNew: Boolean) -> Unit = {}

    init {
        // "New: colourful and clear", the words of the settings: the name, and below it what it is like.
        val entries = resources.getStringArray(R.array.settings_design_entries)
        options = listOf(true, false).map { isNew ->
            val words = entries[if (isNew) 0 else 1].split(Regex("\\s*[:：]\\s*"), 2)
            val phone = HomePreview(context).apply { show(TourLook(isNew, chosen.worldId)) }
            val name = TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Section)
                gravity = Gravity.CENTER
                text = words[0]
                compoundDrawablePadding = context.dpToDimensionPixelSize(5)
            }
            val hint = TextView(context).apply {
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(context.getColorByAttr(android.R.attr.textColorSecondary))
                gravity = Gravity.CENTER
                text = words.getOrElse(1) { "" }
            }
            val touch = View(context).apply {
                id = if (isNew) R.id.tourLookNew else R.id.tourLookClassic
                background = rounded(context, 21f)
                contentDescription = entries[if (isNew) 0 else 1]
                // Above the phones, whose shadows lift them.
                elevation = 21 * dp
                outlineProvider = null
                isFocusable = true
                setOnClickListener { onChoose(isNew) }
                speakAsRadioButton { chosen.isNew == isNew }
            }
            for (view in listOf(phone, name, hint)) view.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            Option(isNew, phone, name, hint, touch)
        }
        // The one in front is drawn last; the touch areas lie over everything.
        for (option in options) {
            addView(option.phone)
            addView(option.name)
            addView(option.hint)
        }
        for (option in options) addView(option.touch)
        clipChildren = false
        clipToPadding = false
    }

    internal fun choose(look: TourLook, animate: Boolean) {
        val worldChanged = chosen.worldId != look.worldId
        chosen = look
        for (option in options) {
            val isChosen = option.isNew == look.isNew
            if (option.isNew && worldChanged) option.phone.show(TourLook(true, look.worldId), animate)
            val scale = if (isChosen) 1f else BEHIND
            option.phone.animate().alpha(if (isChosen) 1f else 0.72f).setDuration(if (animate && Motion.any) 250 else 0).start()
            if (animate && Motion.any) {
                option.springs.forEach { it.animateToFinalPosition(scale) }
            } else {
                option.springs.forEach { it.cancel() }
                option.phone.scaleX = scale
                option.phone.scaleY = scale
            }
            option.phone.elevation = (if (isChosen) 13 else 3) * dp
            option.touch.isSelected = isChosen
            val tick = if (isChosen) ResourcesCompat.getDrawable(resources, R.drawable.check_circle_icon_white_24dp, context.theme)!!.mutate() else null
            // The deep tone of the button is too dark for a sign on a dark page.
            tick?.setTint(if (context.isNight && look.isNew) look.tone(StudioTone.BLUE).light else look.accents(context)[1])
            tick?.setBounds(0, 0, (20 * dp).toInt(), (20 * dp).toInt())
            option.name.setCompoundDrawablesRelative(tick, null, null, null)
            option.name.alpha = if (isChosen) 1f else 0.8f
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val gap = (GAP * dp).toInt()
        val half = (w - gap) / 2
        var words = 0
        for (option in options) {
            val at = MeasureSpec.makeMeasureSpec(half, MeasureSpec.AT_MOST)
            option.name.measure(at, MeasureSpec.UNSPECIFIED)
            option.hint.measure(at, MeasureSpec.UNSPECIFIED)
            words = maxOf(words, option.name.measuredHeight + option.hint.measuredHeight)
        }
        words += (WORDS_TOP * dp).toInt()
        val least = suggestedMinimumHeight + words
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) least
            else maxOf(MeasureSpec.getSize(heightMeasureSpec), 0)
        val phoneHeight = minOf((h - words).toFloat(), half * HomePreview.ASPECT, MOST * dp * HomePreview.ASPECT).coerceAtLeast(1f)
        val phoneWidth = phoneHeight / HomePreview.ASPECT
        for (option in options) {
            option.phone.measure(
                MeasureSpec.makeMeasureSpec(phoneWidth.toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(phoneHeight.toInt(), MeasureSpec.EXACTLY)
            )
            option.touch.measure(
                MeasureSpec.makeMeasureSpec(half, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((phoneHeight + words).toInt(), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val phone = options[0].phone
        // Close together on a wide screen, not each lost in its half.
        val column = minOf(options[0].touch.measuredWidth.toFloat(), maxOf(phone.measuredWidth * 1.35f, 170 * dp))
        val gap = GAP * dp
        val top = ((height - options[0].touch.measuredHeight) / 2).coerceAtLeast(0)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        options.forEachIndexed { index, option ->
            val side = if ((index == 0) != rtl) -1 else 1
            val middle = width / 2f + side * (column + gap) / 2
            fun View.place(from: Int) {
                val left = (middle - measuredWidth / 2f).toInt()
                layout(left, from, left + measuredWidth, from + measuredHeight)
            }
            option.phone.place(top)
            option.phone.pivotX = option.phone.measuredWidth / 2f
            option.phone.pivotY = option.phone.measuredHeight.toFloat()
            option.name.place(top + option.phone.measuredHeight + (WORDS_TOP * dp).toInt())
            option.hint.place(option.name.bottom)
            option.touch.layout((middle - column / 2).toInt(), top, (middle + column / 2).toInt(), top + option.touch.measuredHeight)
        }
    }

    private companion object {
        const val GAP = 13f
        const val WORDS_TOP = 10f
        // The widest a phone gets, on a tablet.
        const val MOST = 260f
        const val BEHIND = 0.86f
    }
}

/** Ordo's own colours and five colour worlds, as round samples in one row. */
class WorldRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    android.widget.LinearLayout(context, attrs) {
    private val worlds = listOf(0) + ColourWorld.PICKS.take(5)
    private var chosen = 0

    var onChoose: (worldId: Int) -> Unit = {}

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        for (id in worlds) {
            val dot = ImageView(context).apply {
                tag = id
                contentDescription =
                    if (id == 0) context.getString(R.string.colour_world_ordo) else ColourWorldSheet.name(context, id)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(SampleDrawable(context, ColourWorld.of(id)))
                foreground = context.getDrawable(R.drawable.selectable_item_background_oval)
                isFocusable = true
                setOnClickListener { onChoose(id) }
                springOnTouch()
                speakAsRadioButton { chosen == id }
            }
            addView(dot, LayoutParams(context.dpToDimensionPixelSize(50), context.dpToDimensionPixelSize(50)))
        }
    }

    internal fun choose(look: TourLook) {
        chosen = look.worldId
        // Keeps its place, so that nothing jumps between the designs.
        isInvisible = !look.isNew
        for (index in 0 until childCount) {
            val dot = getChildAt(index) as ImageView
            dot.isSelected = dot.tag == chosen
            (dot.drawable as SampleDrawable).isChosen = dot.isSelected
        }
    }

    private class SampleDrawable(context: Context, private val world: ColourWorld?) : Drawable() {
        private val dp = context.dpToDimension(1f)
        private val colours = world?.let { w -> IntArray(ColourWorld.STEPS) { w.tone(it).at(0.25f) } }
            ?: listOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.DOWNLOAD, Kind.DOCUMENT).map { it.tone(context, null).at(0.25f) }.toIntArray()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * dp
            color = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
        }
        var isChosen = false
            set(value) {
                field = value
                invalidateSelf()
            }

        override fun onBoundsChange(bounds: Rect) {
            paint.shader = LinearGradient(
                bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), colours, null, Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            val radius = minOf(bounds.width(), bounds.height()) / 2f
            canvas.drawCircle(x, y, radius - (if (isChosen) 10 else 8) * dp, paint)
            if (isChosen) canvas.drawCircle(x, y, radius - 5 * dp, ring)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
