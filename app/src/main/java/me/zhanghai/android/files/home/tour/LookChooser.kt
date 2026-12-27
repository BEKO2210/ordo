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
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isInvisible
import androidx.core.widget.TextViewCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.design.ColourWorldSheet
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

/**
 * The two designs side by side, each a phone of the same size with its name below; the chosen one has a frame and is a little
 * bigger. Below them the colour worlds, which belong to the new one.
 */
class LookChooser @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private class Option(val isNew: Boolean, val phone: HomePreview, val name: TextView, val hint: TextView, val touch: View) {
        val sizes = listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y).map { SpringAnimation(phone, it).setSpring(ordoSpring(1f)) }
        val views = listOf(phone, name, hint, touch)
        val places = views.map { SpringAnimation(it, DynamicAnimation.TRANSLATION_Y).setSpring(ordoSpring()) }
    }

    private val dp = context.dpToDimension(1f)
    private val smallText = if (resources.configuration.smallestScreenWidthDp >= 600) 17f else 13f
    private val options: List<Option>
    private var chosen: TourLook = TourLook.current
    private var words = 0

    /** The colours of the new design; under the phones, where the two belong together. */
    val worlds = WorldRow(context).apply { id = R.id.worldRow }
    private val worldsTitle = TextView(context).apply {
        setText(R.string.colour_world_title)
        gravity = Gravity.CENTER
        textSize = smallText
        setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.78f))
    }

    /** Somebody tapped one of the two. */
    var onChoose: (isNew: Boolean) -> Unit = {}

    init {
        // "New: colourful and clear", the words of the settings: the name, and below it what it is like.
        val entries = resources.getStringArray(R.array.settings_design_entries)
        options = listOf(true, false).map { isNew ->
            val entry = entries[if (isNew) 0 else 1].split(Regex("\\s*[:：]\\s*"), 2)
            val phone = HomePreview(context).apply { show(TourLook(isNew, chosen.worldId)) }
            val name = TourTextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Section)
                if (resources.configuration.smallestScreenWidthDp >= 600) fullSize = textSize
                gravity = Gravity.CENTER
                text = entry[0]
                compoundDrawablePadding = context.dpToDimensionPixelSize(5)
            }
            val hint = TextView(context).apply {
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.78f))
                textSize = smallText
                letterSpacing = 0f
                gravity = Gravity.CENTER
                text = entry.getOrElse(1) { "" }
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
            Option(isNew, phone, name, hint, touch)
        }
        for (option in options) option.views.forEach(::addView)
        addView(worldsTitle)
        addView(worlds)
        clipChildren = false
        clipToPadding = false
    }

    internal fun choose(look: TourLook, animate: Boolean) {
        val worldChanged = chosen.worldId != look.worldId
        val moves = animate && Motion.any
        chosen = look
        worlds.choose(look)
        worldsTitle.isInvisible = !look.isNew
        for (option in options) {
            val isChosen = option.isNew == look.isNew
            if (option.isNew && worldChanged) option.phone.show(TourLook(true, look.worldId), animate)
            option.phone.ring = if (isChosen) look.accentOnPage(context) else 0
            option.phone.elevation = (if (isChosen) 8 else 2) * dp
            option.phone.isAlive = isChosen
            option.touch.isSelected = isChosen
            for (spring in option.sizes) spring.goTo(if (isChosen) 1f else BEHIND, moves)
            for (spring in option.places) spring.goTo(settle(), moves)
            val tick = if (isChosen) ResourcesCompat.getDrawable(resources, R.drawable.check_circle_icon_white_24dp, context.theme)!!.mutate() else null
            tick?.setTint(look.accentOnPage(context))
            tick?.setBounds(0, 0, (20 * dp).toInt(), (20 * dp).toInt())
            option.name.setCompoundDrawablesRelative(tick, null, null, null)
        }
    }

    /** Without the colour worlds the phones move into the middle of the free height. */
    private fun settle(): Float = if (chosen.isNew) 0f else worldsHeight() / 2f

    /** For the layout side by side: the colour worlds with their headline, to stand among the words. */
    fun takeWorlds(): View {
        removeView(worldsTitle)
        removeView(worlds)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(worldsTitle, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(worlds, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    private fun worldsHeight() = if (worlds.parent !== this) 0 else worldsTitle.measuredHeight + worlds.measuredHeight + (ABOVE_WORLDS * dp).toInt()

    private fun SpringAnimation.goTo(value: Float, moves: Boolean) {
        if (moves) return animateToFinalPosition(value)
        cancel()
        spring.finalPosition = value
        setStartValue(value)
        start()
        skipToEnd()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val half = (w - GAP * dp) / 2
        val most = MeasureSpec.makeMeasureSpec(half.toInt(), MeasureSpec.AT_MOST)
        for (option in options) {
            option.name.measure(most, MeasureSpec.UNSPECIFIED)
            option.hint.measure(most, MeasureSpec.UNSPECIFIED)
        }
        words = options.maxOf { it.name.measuredHeight + it.hint.measuredHeight } + (WORDS_TOP * dp).toInt()
        val whole = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY)
        if (worlds.parent === this) for (view in listOf(worldsTitle, worlds)) view.measure(whole, MeasureSpec.UNSPECIFIED)
        val phone = minOf(half, (h - words - worldsHeight() - 3 * TOP * dp) / HomePreview.ASPECT, MOST * dp).coerceAtLeast(1f)
        for (option in options) {
            option.phone.measure(
                MeasureSpec.makeMeasureSpec(phone.toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((phone * HomePreview.ASPECT).toInt(), MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val phone = options[0].phone
        // Close together where the phones are small, but never with their names on top of each other.
        val column = maxOf(phone.measuredWidth, options.maxOf { maxOf(it.name.measuredWidth, it.hint.measuredWidth) }) + GAP * dp
        val top = ((height - phone.measuredHeight - words - worldsHeight()) * 0.35f).toInt().coerceAtLeast((TOP * dp).toInt())
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (option in options) {
            val middle = width / 2f + (if (option.isNew != rtl) -1 else 1) * column / 2
            fun View.place(from: Int) {
                val left = (middle - measuredWidth / 2f).toInt()
                layout(left, from, left + measuredWidth, from + measuredHeight)
            }
            option.phone.place(top)
            option.phone.pivotX = option.phone.measuredWidth / 2f
            option.phone.pivotY = option.phone.measuredHeight.toFloat()
            option.name.place(top + option.phone.measuredHeight + (WORDS_TOP * dp).toInt())
            option.hint.place(option.name.bottom)
            option.touch.layout((middle - column / 2).toInt(), top, (middle + column / 2).toInt(), top + option.phone.measuredHeight + words)
            // Laid out anew (another size, another font): in its place at once.
            for (spring in option.places) if (!spring.isRunning) spring.goTo(settle(), moves = false)
        }
        if (worlds.parent !== this) return
        var below = top + phone.measuredHeight + words + (ABOVE_WORLDS * dp).toInt()
        worldsTitle.layout(0, below, width, below + worldsTitle.measuredHeight)
        below += worldsTitle.measuredHeight
        worlds.layout(0, below, width, below + worlds.measuredHeight)
    }

    private companion object {
        const val GAP = 21f
        const val TOP = 5f
        const val WORDS_TOP = 13f
        const val ABOVE_WORLDS = 13f
        // The widest a phone gets, on a tablet.
        const val MOST = 340f
        const val BEHIND = 0.95f
    }
}

/** Ordo's own colours and five colour worlds, as round samples in one row. */
class WorldRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private val worlds = listOf(0) + listOf(0, 1, 3, 5, 6).map { ColourWorld.PICKS[it] }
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
            val size = context.dpToDimensionPixelSize(if (resources.configuration.smallestScreenWidthDp >= 600) 64 else 50)
            addView(dot, LayoutParams(size, size))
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
            ?: StudioTone.BLUE.tone(null).let { intArrayOf(it.at(0.25f), it.deep) }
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
