/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.withTranslation
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** What the AI studio knows about this device; read off the main thread. */
internal class AiStudioState(
    val supported: Boolean,
    /** Bytes a card still has to download before its first use. */
    val missing: Map<AiCard, Long>,
    /** Bytes of all picture models on the device. */
    val downloaded: Long
)

/** The AI studio: every tool as a card with the user's own picture, before and after a line of light. */
@SuppressLint("ViewConstructor")
internal class AiStudioPage(
    context: Context, private val onCard: (AiCard) -> Unit, private val onRemoveModels: () -> Unit
) : ScrollView(context) {
    private val cards = AiCard.entries.associateWith { card -> AiCardView(context, card).apply { setOnClickListener { onCard(card) } } }
    private val subtitle = text(R.style.TextAppearance_Ordo_Studio_Value, R.string.image_editor_ai_studio_text).apply {
        setTextColor(0xCCFFFFFF.toInt())
    }
    private val notice = notice().apply { isVisible = false }
    private val remove = pill(R.drawable.delete_icon_control_normal_24dp).apply {
        isVisible = false
        setOnClickListener { onRemoveModels() }
    }

    private val rows = mutableListOf<LinearLayout>()
    private var stacked: Boolean? = null

    init {
        isFillViewport = false
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        val gap = context.dpToDimensionPixelSize(8)
        val side = context.dpToDimensionPixelSize(13)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(side, context.dpToDimensionPixelSize(8), side, side)
        }
        val title = text(R.style.TextAppearance_Ordo_Display, R.string.image_editor_ai_studio).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 26f
        }
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true)
        for (line in listOf(title, subtitle)) column.addView(line, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(notice, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = side })
        fun row(vararg views: AiCardView) = LinearLayout(context).apply {
            views.forEach { addView(it) }
        }.also { rows += it }
        AiCard.entries.chunked(2).forEachIndexed { index, (first, second) ->
            column.addView(row(cards.getValue(first), cards.getValue(second)), LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = if (index == 0) side else gap
            })
        }
        column.addView(remove, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            topMargin = side
            gravity = Gravity.CENTER_HORIZONTAL
        })
        addView(object : FrameLayout(context) {
            // A tablet keeps the cards at a size the eye takes in at once.
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val room = MeasureSpec.getSize(widthMeasureSpec)
                val width = minOf(room, context.dpToDimensionPixelSize(720))
                column.layoutParams.width = if (width < room) width else MATCH
                arrangeRows((width - 2 * side - gap) / 2, gap)
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply { addView(column, LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL)) }, LayoutParams(MATCH, WRAP))
    }

    /** Two cards side by side, or one under the other where a word of a title would not fit into half the width. */
    private fun arrangeRows(half: Int, gap: Int) {
        val stacked = cards.values.any { it.leastWidth > half }
        if (stacked == this.stacked) return
        this.stacked = stacked
        for (row in rows) {
            row.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            row.children.forEachIndexed { index, view ->
                view.layoutParams = if (stacked) LinearLayout.LayoutParams(MATCH, WRAP).apply { if (index > 0) topMargin = gap }
                    else LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (index > 0) marginStart = gap }
            }
        }
    }

    fun show(state: AiStudioState) {
        notice.isVisible = !state.supported
        cards.forEach { (card, view) ->
            view.show(!card.needsModel || state.supported, state.missing[card]?.takeIf { it > 0 && state.supported })
        }
        remove.isVisible = state.downloaded > 0
        remove.text = context.getString(
            R.string.image_editor_ai_remove_models, Formatter.formatShortFileSize(context, state.downloaded)
        )
    }

    fun showHints(hints: Map<AiCard, AiHint>) = hints.forEach { (card, hint) -> cards.getValue(card).hint = hint }

    /** The cards come up one after the other, and the light goes once over each of them. */
    fun enter() {
        scrollTo(0, 0)
        cards.values.forEachIndexed { index, card ->
            card.sweep(index * 90L)
            if (!Motion.any) return@forEachIndexed
            card.alpha = 0f
            card.translationY = context.dpToDimension(34)
            card.animate().alpha(1f).translationY(0f).setStartDelay(index * 40L).setDuration(340)
                .setInterpolator(PathInterpolator(.2f, 0f, 0f, 1f)).start()
        }
    }

    private fun text(style: Int, textRes: Int) = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, style)
        setText(textRes)
    }

    /** Why most cards rest, apart from the headline so that nobody takes it for one. */
    private fun notice() = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        setText(R.string.image_editor_ai_unsupported)
        gravity = Gravity.CENTER_VERTICAL
        val edge = context.dpToDimensionPixelSize(13)
        setPadding(edge, edge, edge, edge)
        background = GlassDrawable(context, context.dpToDimension(17))
        val icon = AppCompatResources.getDrawable(context, R.drawable.information_icon_white_24dp)!!.mutate()
        val size = context.dpToDimensionPixelSize(22)
        icon.setBounds(0, 0, size, size)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = edge
    }

    private fun pill(icon: Int) = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Button)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = context.dpToDimensionPixelSize(48)
        minWidth = minHeight
        background = GlassDrawable(context, context.dpToDimension(24))
        val drawable = AppCompatResources.getDrawable(context, icon)!!.mutate().apply {
            setTint(0xFFFFFFFF.toInt())
            val size = context.dpToDimensionPixelSize(18)
            setBounds(0, 0, size, size)
        }
        setCompoundDrawablesRelative(drawable, null, null, null)
        compoundDrawablePadding = context.dpToDimensionPixelSize(6)
        setPadding(context.dpToDimensionPixelSize(13), 0, context.dpToDimensionPixelSize(15), 0)
        isClickable = true
        isFocusable = true
        accessibilityDelegate = ButtonRole
        springOnTouch()
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}

internal object ButtonRole : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.className = Button::class.java.name
    }
}

@SuppressLint("ViewConstructor")
internal class AiCardView(context: Context, private val card: AiCard) : FrameLayout(context) {
    private val radius = context.dpToDimension(17)
    private val halves = BeforeAfterView(context)
    private val size = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        gravity = Gravity.CENTER_VERTICAL
        val icon = AppCompatResources.getDrawable(context, R.drawable.download_icon_white_24dp)!!.mutate()
        val edge = context.dpToDimensionPixelSize(14)
        icon.setBounds(0, 0, edge, edge)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = context.dpToDimensionPixelSize(3)
        val side = context.dpToDimensionPixelSize(8)
        setPadding(side, side / 2, side, side / 2)
        background = darkGlass(context, 12)
        isVisible = false
    }

    private val title = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
        textSize = 15f
        setText(card.title)
    }

    /** What the longest word of the title needs with its margins. */
    val leastWidth: Int
        get() = title.widestWord() + 2 * context.dpToDimensionPixelSize(12)

    var hint: AiHint?
        get() = halves.hint
        set(value) { halves.hint = value }

    init {
        minimumHeight = context.dpToDimensionPixelSize(190)
        background = GlassDrawable(context, radius)
        clipToRoundRect(radius)
        addView(halves, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val orb = context.dpToDimensionPixelSize(42)
        val inside = context.dpToDimensionPixelSize(12)
        addView(ImageView(context).apply {
            setImageDrawable(OrbDrawable(context, card.tone.tone(), AppCompatResources.getDrawable(context, card.icon)))
            elevation = context.dpToDimension(3)
        }, LayoutParams(orb, orb, Gravity.TOP or Gravity.START).apply { setMargins(inside, inside, inside, 0) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // Below the orb, however large the text is.
            setPadding(inside, orb + 2 * inside, inside, inside)
            gravity = Gravity.BOTTOM
            addView(title)
            addView(TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
                textSize = 12f
                setTextColor(0xE6FFFFFF.toInt())
                // The titles of two cards side by side stand on one line, however long their sentences are.
                minLines = 2
                setText(card.text)
            })
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        addView(size, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            topMargin = inside
            marginStart = orb + 2 * inside
            marginEnd = inside
        })
        isClickable = true
        isFocusable = true
        accessibilityDelegate = ButtonRole
        springOnTouch()
        show(true, null)
    }

    fun show(enabled: Boolean, download: Long?) {
        isEnabled = enabled
        halves.alpha = if (enabled) 1f else .4f
        size.isVisible = download != null
        val bytes = download?.let { Formatter.formatShortFileSize(context, it) }
        size.text = bytes
        contentDescription = listOfNotNull(
            context.getString(card.title), context.getString(card.text),
            bytes?.let { context.getString(R.string.image_editor_ai_card_download, it) },
            if (enabled) null else context.getString(R.string.image_editor_ai_unsupported)
        ).joinToString(". ")
    }

    fun sweep(delay: Long) = halves.sweep(delay)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        halves.textTop = (title.parent as View).top + title.top.toFloat()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val inset = rim.strokeWidth / 2
        canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, rim)
    }

    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dpToDimension(1)
        color = 0x33FFFFFF
    }
}

/** Two pictures of the same size with a line of light between them. */
internal class BeforeAfterView(context: Context) : View(context) {
    var hint: AiHint? = null
        set(value) {
            field = value
            place()
        }
    private val matrix = Matrix()
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val line = Paint()
    private val lineHalf = context.dpToDimension(1)
    private var split = .5f
    private var animator: ValueAnimator? = null
    private var pending = -1L

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        place()
    }

    /** Where the card's text begins: the ground is dark from there on, and the line of light ends above it. */
    var textTop = 0f
        set(value) {
            if (field == value) return
            field = value
            val above = context.dpToDimension(26)
            // Dark enough for white at 4.5 : 1 on any picture.
            shade.shader = LinearGradient(0f, value - above, 0f, value, 0x0012151B, 0xFF171A20.toInt(), Shader.TileMode.CLAMP)
            line.shader = LinearGradient(0f, value - above, 0f, value - above / 4, 0xF2FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
            place()
        }

    private fun place() {
        val bitmap = hint?.before
        if (bitmap != null && width > 0) {
            // It fills what the text leaves free; under the text only its dark edge goes on.
            val seen = if (textTop > 0f) textTop else height.toFloat()
            val scale = maxOf(width / bitmap.width.toFloat(), seen / bitmap.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate((width - bitmap.width * scale) / 2, (seen - bitmap.height * scale) * .45f)
        }
        invalidate()
    }

    /** The light goes once across and rests in the middle; with full motion it then keeps gliding slowly while visible. */
    fun sweep(delay: Long) {
        pending = delay
        if (isAttachedToWindow && isShown) start()
    }

    private fun start() {
        animator?.cancel()
        val delay = pending
        if (!Motion.any) return moveTo(.5f)
        if (delay < 0) return rest()
        pending = -1
        animator = ValueAnimator.ofFloat(0f, 1f, .5f).apply {
            startDelay = delay
            duration = 1500
            interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
            addUpdateListener { moveTo(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) rest() }
            })
            start()
        }
    }

    private fun rest() {
        if (!Motion.full) return moveTo(.5f)
        animator = ValueAnimator.ofFloat(.5f, .72f, .5f, .28f, .5f).apply {
            duration = 9000
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { moveTo(it.animatedValue as Float) }
            start()
        }
    }

    private fun moveTo(value: Float) {
        split = value
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) start() else {
            animator?.cancel()
            animator = null
        }
    }

    override fun onDraw(canvas: Canvas) {
        val shown = hint ?: return
        val x = split * width
        draw(canvas, shown.before, 0f, x)
        draw(canvas, shown.after, x, width.toFloat())
        canvas.drawPaint(shade)
        canvas.withTranslation(x, 0f) {
            drawRect(-lineHalf, 0f, lineHalf, textTop, line)
        }
    }

    private fun draw(canvas: Canvas, bitmap: Bitmap, from: Float, to: Float) {
        if (to <= from) return
        canvas.save()
        canvas.clipRect(from, 0f, to, height.toFloat())
        canvas.drawBitmap(bitmap, matrix, picture)
        canvas.restore()
    }
}
