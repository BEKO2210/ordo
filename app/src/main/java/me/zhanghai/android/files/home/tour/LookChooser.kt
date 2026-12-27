/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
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

/**
 * The two designs next to each other, each a phone with its name below; the chosen one stands in front, the other a step behind
 * it. The new one has two more screens fanned out behind its back, the classic one is plain.
 */
class LookChooser @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private class Option(
        val isNew: Boolean, val phone: HomePreview, val peeks: List<PeekView>, val name: TextView, val hint: TextView, val touch: View
    ) {
        val sizes = (listOf(phone) + peeks).flatMap { view ->
            listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y).map { SpringAnimation(view, it).setSpring(ordoSpring(1f)) }
        }
        val fan = peeks.map { SpringAnimation(it, DynamicAnimation.ROTATION).setSpring(ordoSpring()) }
        val ways = (listOf(phone, name, hint) + peeks).map { SpringAnimation(it, DynamicAnimation.TRANSLATION_X).setSpring(ordoSpring()) }
        var veil: ValueAnimator? = null

        /** Where its middle stands, or -1 before the first layout. */
        var middle = -1f

        var dim: Float
            get() = phone.dim
            set(value) {
                phone.dim = value
                peeks.forEach { it.dim = value }
            }
    }

    private val dp = context.dpToDimension(1f)
    private val options: List<Option>
    private var chosen: TourLook = TourLook.current
    private var isGliding = false
    private var big = 0f
    private var words = 0
    private var spread = 0f

    /** The colours of the new design; under the phones, where the two belong together. */
    val worlds = WorldRow(context).apply { id = R.id.worldRow }

    /** Somebody tapped one of the two. */
    var onChoose: (isNew: Boolean) -> Unit = {}

    init {
        // "New: colourful and clear", the words of the settings: the name, and below it what it is like.
        val entries = resources.getStringArray(R.array.settings_design_entries)
        options = listOf(true, false).map { isNew ->
            val words = entries[if (isNew) 0 else 1].split(Regex("\\s*[:：]\\s*"), 2)
            val phone = HomePreview(context).apply { show(TourLook(isNew, chosen.worldId)) }
            val peeks = if (isNew) listOf(PeekView(context, isPlayer = true), PeekView(context, isPlayer = false)) else emptyList()
            val name = TourTextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Section)
                gravity = Gravity.CENTER
                text = words[0]
                compoundDrawablePadding = context.dpToDimensionPixelSize(5)
            }
            val hint = TextView(context).apply {
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.78f))
                letterSpacing = 0f
                gravity = Gravity.CENTER
                text = words.getOrElse(1) { "" }
            }
            val touch = View(context).apply {
                id = if (isNew) R.id.tourLookNew else R.id.tourLookClassic
                contentDescription = entries[if (isNew) 0 else 1]
                // Above the phones, whose shadows lift them.
                elevation = 21 * dp
                outlineProvider = null
                isFocusable = true
                setOnClickListener { onChoose(isNew) }
                speakAsRadioButton { chosen.isNew == isNew }
            }
            for (view in listOf(phone, name, hint)) view.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            Option(isNew, phone, peeks, name, hint, touch)
        }
        // The one in front is drawn last; the touch areas lie over everything.
        for (option in options) {
            option.peeks.forEach(::addView)
            addView(option.phone)
            addView(option.name)
            addView(option.hint)
        }
        for (option in options) addView(option.touch)
        addView(worlds)
        clipChildren = false
        clipToPadding = false
    }

    internal fun choose(look: TourLook, animate: Boolean) {
        val worldChanged = chosen.worldId != look.worldId
        if (chosen.isNew != look.isNew) {
            isGliding = animate && Motion.any
            requestLayout()
        }
        chosen = look
        worlds.choose(look)
        for (option in options) {
            val isChosen = option.isNew == look.isNew
            if (option.isNew && worldChanged) option.phone.show(TourLook(true, look.worldId), animate)
            val scale = if (isChosen) 1f else BEHIND
            val moves = animate && Motion.any
            option.veil?.cancel()
            option.veil = ValueAnimator.ofFloat(option.dim, if (isChosen) 0f else 1f).apply {
                duration = if (moves) 300 else 0
                addUpdateListener { option.dim = it.animatedValue as Float }
                start()
            }
            if (!moves) option.dim = if (isChosen) 0f else 1f
            option.sizes.forEach { it.goTo(scale, moves) }
            // Further out behind the chosen one.
            option.fan.forEachIndexed { index, spring -> spring.goTo((if (index == 0) -11f else -5.5f) * (if (isChosen) 1f else 0.6f), moves) }
            option.phone.ring = if (isChosen) look.accentOnPage(context) else 0
            option.phone.elevation = (if (isChosen) 13 else 5) * dp
            option.peeks.forEachIndexed { index, peek -> peek.elevation = option.phone.elevation - (2 - index) * dp }
            option.touch.isSelected = isChosen
            option.phone.isAlive = isChosen
            val tick = if (isChosen) ResourcesCompat.getDrawable(resources, R.drawable.check_circle_icon_white_24dp, context.theme)!!.mutate() else null
            tick?.setTint(look.accentOnPage(context))
            tick?.setBounds(0, 0, (20 * dp).toInt(), (20 * dp).toInt())
            option.name.setCompoundDrawablesRelative(tick, null, null, null)
        }
    }

    private fun SpringAnimation.goTo(value: Float, moves: Boolean) {
        if (moves) return animateToFinalPosition(value)
        cancel()
        setStartValue(value)
        // Takes the value at once, a spring that starts at its end is over with its first frame.
        spring.finalPosition = value
        start()
        skipToEnd()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val gap = GAP * dp
        val half = MeasureSpec.makeMeasureSpec(((w - gap) / 2).toInt(), MeasureSpec.AT_MOST)
        words = 0
        var wordsWidth = 0
        for (option in options) {
            option.name.measure(half, MeasureSpec.UNSPECIFIED)
            option.hint.measure(half, MeasureSpec.UNSPECIFIED)
            words = maxOf(words, option.name.measuredHeight + option.hint.measuredHeight + (WORDS_TOP * dp).toInt())
            wordsWidth = maxOf(wordsWidth, option.hint.measuredWidth)
        }
        worlds.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        // Above the phones the ring and the fan need a little air.
        val below = words + worlds.measuredHeight + (2 * WORDS_TOP * dp).toInt()
        // The fan, the phone in front, and of the one behind it what the front one leaves free.
        big = minOf(w / (PEEK + 1 + BEHIND * (1 - COVERED)), (h - below) / HomePreview.ASPECT, MOST * dp).coerceAtLeast(1f)
        // Where low screens make the phones small, their names still need their room side by side.
        spread = maxOf(0f, wordsWidth + gap - big * (0.5f + BEHIND * (0.5f - COVERED))).coerceAtMost(maxOf(0f, w - big * (PEEK + 1 + BEHIND * (1 - COVERED))))
        for (option in options) {
            for (phone in listOf(option.phone) + option.peeks) phone.measure(
                MeasureSpec.makeMeasureSpec(big.toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((big * HomePreview.ASPECT).toInt(), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val phoneHeight = options[0].phone.measuredHeight
        val worldsTop = (WORDS_TOP * dp).toInt()
        val top = ((height - phoneHeight - words - worldsTop - worlds.measuredHeight) / 2).coerceAtLeast(worldsTop)
        (top + phoneHeight + words + worldsTop).let { worlds.layout(0, it, width, it + worlds.measuredHeight) }
        val small = big * BEHIND
        val whole = big * (PEEK + 1 + BEHIND * (1 - COVERED)) + spread
        val start = (width - whole) / 2 + big * PEEK
        for (option in options) {
            val isChosen = option.isNew == chosen.isNew
            val size = if (isChosen) big else small
            // The new one on the left, the classic one on the right, in every language that reads that way.
            val x = if (option.isNew) start + size / 2 else (width + whole) / 2 - size / 2
            val middle = if (rtl) width - x else x
            // The name stands under what is seen of its phone.
            val shift = if (isChosen) 0f else (if (option.isNew != rtl) -1 else 1) * small * COVERED / 2
            fun View.place(from: Int, x: Float = middle) {
                val left = (x - measuredWidth / 2f).toInt()
                layout(left, from, left + measuredWidth, from + measuredHeight)
            }
            for (phone in listOf(option.phone) + option.peeks) {
                phone.place(top)
                phone.pivotX = phone.measuredWidth / 2f
                phone.pivotY = phone.measuredHeight.toFloat()
            }
            option.name.place(top + phoneHeight + (WORDS_TOP * dp).toInt(), middle + shift)
            option.hint.place(option.name.bottom, middle + shift)
            val seam = middle + shift
            val half = (size - if (isChosen) 0f else small * COVERED) / 2
            option.touch.layout((seam - half).toInt(), top, (seam + half).toInt(), top + phoneHeight + words)
            // The new places are taken with a spring, from where everything stands now.
            if (isGliding && option.middle >= 0) for (way in option.ways) {
                way.setStartValue(option.phone.translationX + option.middle - middle)
                way.start()
            }
            option.middle = middle
        }
        isGliding = false
    }

    private companion object {
        const val GAP = 13f
        const val WORDS_TOP = 13f
        // The widest a phone gets, on a tablet.
        const val MOST = 300f
        const val BEHIND = 0.94f
        // Of the width of a phone: what the fan sticks out, and what the front phone hides of the other.
        const val PEEK = 0.11f
        const val COVERED = 0.32f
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
            ?: listOf(Kind.DOCUMENT, Kind.TOOLS, Kind.IMAGE).map { it.tone(context, null).at(0.25f) }.toIntArray()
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
