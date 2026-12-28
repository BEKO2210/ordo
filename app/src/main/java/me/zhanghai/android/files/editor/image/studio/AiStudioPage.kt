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
import androidx.core.graphics.withTranslation
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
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
    context: Context, private val onCard: (AiCard) -> Unit
) : ScrollView(context) {
    private val cards = AiCard.entries.associateWith { card -> AiCardView(context, card).apply { setOnClickListener { onCard(card) } } }
    private val subtitle = text(R.style.TextAppearance_Ordo_Studio_Value, R.string.image_editor_ai_studio_text).apply {
        typeface = android.graphics.Typeface.DEFAULT
        setTextColor(0xFFD0D2D8.toInt())
    }
    private val notice = notice().apply { isVisible = false }
    private val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var columns = 0
    private var room = 0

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
            textSize = 24f
        }
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true)
        for (line in listOf(title, subtitle)) column.addView(line, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(notice, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = side })
        column.addView(grid, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = side })
        addView(object : FrameLayout(context) {
            // A tablet shows three beside each other, at a size the eye takes in at once.
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val room = MeasureSpec.getSize(widthMeasureSpec)
                val width = minOf(room, context.dpToDimensionPixelSize(1080))
                column.layoutParams.width = if (width < room) width else MATCH
                arrange(width - 2 * side, gap)
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply { addView(column, LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL)) }, LayoutParams(MATCH, WRAP))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        room = MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Three cards beside each other, two, or one where a word of a title would not fit into half the width. */
    private fun arrange(width: Int, gap: Int) {
        fun cardWidth(columns: Int) = (width - (columns - 1) * gap) / columns
        val shape = cards.values.firstNotNullOfOrNull { it.hint?.before }?.let { it.height / it.width.toFloat() } ?: 1f
        val words = context.dpToDimension(72)
        fun fits(columns: Int): Boolean {
            val rows = (cards.size + columns - 1) / columns
            return rows * (shape * cardWidth(columns) + words) + context.dpToDimension(96) <= room
        }
        val columns = when {
            width >= context.dpToDimensionPixelSize(700) -> if (fits(2)) 2 else 3
            cards.values.any { it.leastWidth > cardWidth(2) } -> 1
            else -> 2
        }
        val cardWidth = cardWidth(columns)
        val lines = cards.values.maxOf { it.linesAt(cardWidth) }
        cards.values.forEach { it.setLines(lines) }
        // The whole picture is to be seen: the card takes its shape, on a wide screen as far as all of them fit on the page.
        val most = if (columns < 3) 1.2f * cardWidth else {
            val rows = (cards.size + columns - 1) / columns
            ((room - context.dpToDimension(96)) / rows - words).coerceIn(.62f * cardWidth, 1.4f * cardWidth)
        }
        cards.values.forEach { it.setPictureHeight((shape * cardWidth).coerceIn(minOf(.62f * cardWidth, most), most).toInt()) }
        if (columns == this.columns) return
        this.columns = columns
        for (row in grid.children) (row as ViewGroup).removeAllViews()
        grid.removeAllViews()
        cards.values.chunked(columns).forEachIndexed { index, beside ->
            grid.addView(LinearLayout(context).apply {
                beside.forEachIndexed { place, card ->
                    addView(card, LinearLayout.LayoutParams(0, MATCH, 1f).apply { if (place > 0) marginStart = gap })
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { if (index > 0) topMargin = gap })
        }
    }

    fun show(state: AiStudioState) {
        notice.isVisible = !state.supported
        cards.forEach { (card, view) ->
            view.show(!card.needsModel || state.supported, state.missing[card]?.takeIf { it > 0 && state.supported })
        }
    }

    fun showHints(hints: Map<AiCard, AiHint>) {
        hints.forEach { (card, hint) -> cards.getValue(card).hint = hint }
        grid.requestLayout()
    }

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
        background = pane(context, 12)
        val icon = context.sign(R.drawable.studio_info_icon_24dp).apply { setTint(0xFFFFFFFF.toInt()) }
        val size = context.dpToDimensionPixelSize(22)
        icon.setBounds(0, 0, size, size)
        setCompoundDrawablesRelative(icon, null, null, null)
        compoundDrawablePadding = edge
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
    private val radius = context.dpToDimension(12)
    private val halves = BeforeAfterView(context)
    private val title = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
        textSize = 15f
        setText(card.title)
    }

    private val sentence = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        typeface = android.graphics.Typeface.DEFAULT
        textSize = 12f
        setTextColor(0xFFD0D2D8.toInt())
    }

    /** Lines the sentence takes at a card's [width]; all cards get the same, so their titles stand on one line. */
    fun linesAt(width: Int) = sentence.linesAt(width - 2 * context.dpToDimensionPixelSize(12))

    fun setLines(lines: Int) = sentence.setLines(lines)

    /** What the longest word of the title needs with its margins. */
    val leastWidth: Int
        get() = title.widestWord() + 2 * context.dpToDimensionPixelSize(12)

    private val words = LinearLayout(context)

    fun setPictureHeight(height: Int) {
        // Below the orb at least, however large the text is.
        val top = maxOf(height, context.dpToDimensionPixelSize(36 + 2 * 12))
        if (words.paddingTop != top) words.setPadding(words.paddingLeft, top, words.paddingRight, words.paddingBottom)
    }

    var hint: AiHint?
        get() = halves.hint
        set(value) { halves.hint = value }

    init {
        setBackgroundColor(RAISED)
        clipToRoundRect(radius)
        addView(halves, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val orb = context.dpToDimensionPixelSize(36)
        val inside = context.dpToDimensionPixelSize(12)
        addView(ImageView(context).apply {
            setImageDrawable(context.sign(card.icon).apply { setTint(0xFFFFFFFF.toInt()) })
            background = overPicture(context, 18)
            val edge = context.dpToDimensionPixelSize(8)
            setPadding(edge, edge, edge, edge)
        }, LayoutParams(orb, orb, Gravity.TOP or Gravity.START).apply { setMargins(inside, inside, inside, 0) })
        addView(words.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inside, context.dpToDimensionPixelSize(120), inside, inside)
            gravity = Gravity.BOTTOM
            addView(title)
            addView(sentence)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        isClickable = true
        isFocusable = true
        accessibilityDelegate = ButtonRole
        springOnTouch()
        show(true, null)
    }

    fun show(enabled: Boolean, download: Long?) {
        isEnabled = enabled
        halves.alpha = if (enabled) 1f else .4f
        val bytes = download?.let { Formatter.formatShortFileSize(context, it) }
        sentence.text = listOfNotNull(context.getString(card.text), bytes).joinToString(" · ") { it.replace(' ', '\u00A0').takeIf { _ -> it === bytes } ?: it }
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
}

/** Two pictures of the same size with a line of light between them. */
internal class BeforeAfterView(context: Context) : View(context) {
    var hint: AiHint? = null
        set(value) {
            if (field?.before !== value?.before) ground = value?.before?.let { Bitmap.createScaledBitmap(it, 12, 12, true) }
            field = value
            place()
        }
    private val matrix = Matrix()
    private val groundMatrix = Matrix()
    /** The picture itself, tiny and so without any detail: what lies beside a picture of another shape than the card. */
    private var ground: Bitmap? = null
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
            shade.shader = LinearGradient(0f, value - above, 0f, value, 0x0026282C, RAISED, Shader.TileMode.CLAMP)
            line.shader = LinearGradient(0f, value - above, 0f, value - above / 4, 0xF2FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
            place()
        }

    private fun place() {
        val bitmap = hint?.before
        if (bitmap != null && width > 0) {
            // All of it, in what the text leaves free. Where hardly anything would be cut it fills the card.
            val seen = if (textTop > 0f) textTop - context.dpToDimension(12) else height.toFloat()
            val whole = minOf(width / bitmap.width.toFloat(), seen / bitmap.height)
            val filling = maxOf(width / bitmap.width.toFloat(), seen / bitmap.height)
            val scale = if (filling <= whole * 1.1f) filling else whole
            matrix.setScale(scale, scale)
            matrix.postTranslate((width - bitmap.width * scale) / 2, (seen - bitmap.height * scale) / 2)
            ground?.let { groundMatrix.setScale(width / it.width.toFloat(), height / it.height.toFloat()) }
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
        ground?.let {
            canvas.drawBitmap(it, groundMatrix, picture)
            canvas.drawColor(0x8026282C.toInt())
        }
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
