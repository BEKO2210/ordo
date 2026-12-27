/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/**
 * The stage of the third step: one scene at a time, the next one by itself, by a swipe or by a tap (on its first third the one
 * before). Thin lines above it fill as its scenes pass. It stands still without motion, plays a scene once with little motion,
 * and never goes on by itself while TalkBack reads.
 */
class TourStageView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val album = SceneryAlbum()
    private var scenes = StageScene.all(context, TourLook.current, album)
    private val clip = Path()
    private var before = -1
    private var forward = true
    private var seconds = StageScene.STILL
    private var lastFrame = -1L
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)

    var scene = 0
        private set

    /** Told about every new scene; [byHand] when somebody asked for it. */
    var onScene: (scene: Int, byHand: Boolean) -> Unit = { _, _ -> }

    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            // A scene that has just come on starts at its beginning, a late frame does not jump.
            val now = it.currentPlayTime
            tick(if (lastFrame < 0) 0 else (now - lastFrame).coerceIn(0, 100))
            lastFrame = now
        }
    }

    private val swipe = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            // Sideways the stage has the finger, up and down the page around it.
            if (abs(dx) > abs(dy)) parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vx) < abs(vy) || abs(vx) < 250 * resources.displayMetrics.density) return false
            show(scene + if ((vx < 0) != (layoutDirection == LAYOUT_DIRECTION_RTL)) 1 else -1, byHand = true)
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val back = if (layoutDirection == LAYOUT_DIRECTION_RTL) e.x > width * 2 / 3f else e.x < width / 3f
            show(scene + if (back) -1 else 1, byHand = true)
            return true
        }
    })
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val track = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface).withAlpha(0.20f)
    private var accent = track
    private val stage = Rect()
    private var glass: Drawable? = null

    init {
        isFocusable = true
        isClickable = true
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.Button"
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, context.getString(R.string.onboarding_next)))
            }
        }
    }

    // TalkBack and a keyboard: always on to the next one.
    override fun performClick(): Boolean {
        super.performClick()
        show(scene + 1, byHand = true)
        return true
    }

    /** Paints the photos ahead; for a thread of its own. */
    fun prepare() = album.paintAll()

    internal fun setLook(look: TourLook) {
        scenes = StageScene.all(context, look, album)
        scenes.forEach { it.setSize(stage.width(), stage.height()) }
        accent = look.accentOnPage(context)
        glass = if (look.isNew) {
            GlassDrawable(context, RADIUS * context.dpToDimension(1f))
        } else {
            GradientDrawable().apply { cornerRadius = RADIUS * context.dpToDimension(1f); setColor(context.getColor(R.color.home_card)) }
        }
        glass?.setBounds(0, 0, stage.width(), stage.height())
        invalidate()
    }

    /** [to] may lie beyond either end: the four scenes go round. */
    fun show(to: Int, byHand: Boolean) {
        val target = Math.floorMod(to, scenes.size)
        if (target == scene) return
        forward = to > scene
        before = if (Motion.any) scene else -1
        scene = target
        seconds = if (Motion.any) 0f else StageScene.STILL
        run()
        onScene(target, byHand)
        invalidate()
    }

    /** From the beginning of the current scene. */
    fun play() {
        before = -1
        seconds = if (Motion.any) 0f else StageScene.STILL
        run()
        invalidate()
    }

    internal fun restore(scene: Int) {
        this.scene = scene.coerceIn(scenes.indices)
    }

    /** One moment as a still picture. */
    internal fun showAt(scene: Int, seconds: Float) {
        clock.cancel()
        before = -1
        this.scene = scene
        this.seconds = seconds
        invalidate()
    }

    private fun run() {
        lastFrame = -1
        if (Motion.any && isShown && !clock.isStarted) clock.start()
    }

    /** [millis] have passed. */
    internal fun tick(millis: Long) {
        seconds += millis / 1000f
        if (seconds > CROSSING) before = -1
        if (seconds >= SCENE_LENGTH) {
            when {
                !Motion.full -> { seconds = if (Motion.any) SCENE_LENGTH else StageScene.STILL; clock.cancel() }
                accessibility?.isTouchExplorationEnabled != true -> show(scene + 1, byHand = false)
            }
        }
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) run() else clock.cancel()
    }

    override fun onDetachedFromWindow() {
        clock.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) suggestedMinimumHeight
        else MeasureSpec.getSize(heightMeasureSpec)
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        stage.set(0, context.dpToDimension(LINES + 13).toInt(), w, h)
        scenes.forEach { it.setSize(stage.width(), stage.height()) }
        glass?.setBounds(0, 0, stage.width(), stage.height())
        val radius = RADIUS * context.dpToDimension(1f)
        clip.rewind()
        clip.addRoundRect(0f, 0f, stage.width().toFloat(), stage.height().toFloat(), radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        lines(canvas)
        canvas.translate(0f, stage.top.toFloat())
        // Every scene ends at the same round corners, also one that fills the stage.
        canvas.clipPath(clip)
        glass?.draw(canvas)
        if (before < 0) {
            scenes[scene].draw(canvas, seconds)
            return
        }
        val way = springAt(seconds, damping = 0.82f)
        val side = (if (forward) 1 else -1) * (if (layoutDirection == LAYOUT_DIRECTION_RTL) -1 else 1)
        layer(canvas, -side * 0.45f * way, 1 - phase(seconds, 0f, CROSSING * 0.7f)) {
            scenes[before].draw(canvas, StageScene.STILL + seconds)
        }
        layer(canvas, side * 0.8f * (1 - way), phase(seconds, 0f, CROSSING * 0.6f)) { scenes[scene].draw(canvas, seconds) }
    }

    private fun lines(canvas: Canvas) {
        val dp = context.dpToDimension(1f)
        val gap = 6 * dp
        val long = (width - gap * (scenes.size - 1)) / scenes.size
        for (index in scenes.indices) {
            val place = if (layoutDirection == LAYOUT_DIRECTION_RTL) scenes.size - 1 - index else index
            val left = place * (long + gap)
            line.color = track
            canvas.drawRoundRect(left, 0f, left + long, LINES * dp, LINES * dp / 2, LINES * dp / 2, line)
            val share = when {
                index < scene -> 1f
                index > scene -> 0f
                Motion.full -> (seconds / SCENE_LENGTH).coerceIn(0f, 1f)
                else -> 1f
            }
            if (share <= 0f) continue
            line.color = accent
            val part = maxOf(long * share, LINES * dp)
            val from = if (layoutDirection == LAYOUT_DIRECTION_RTL) left + long - part else left
            canvas.drawRoundRect(from, 0f, from + part, LINES * dp, LINES * dp / 2, LINES * dp / 2, line)
        }
    }

    private inline fun layer(canvas: Canvas, shift: Float, seen: Float, draw: () -> Unit) {
        if (seen <= 0f) return
        val save = canvas.saveLayerAlpha(0f, 0f, stage.width().toFloat(), stage.height().toFloat(), (255 * seen).toInt())
        canvas.translate(shift * width, 0f)
        draw()
        canvas.restoreToCount(save)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // A tap has a side, performClick() only goes on.
    override fun onTouchEvent(event: MotionEvent): Boolean = swipe.onTouchEvent(event)

    companion object {
        const val SCENE_LENGTH = 2.6f
        private const val CROSSING = 0.55f
        private const val RADIUS = 28f
        private const val LINES = 4f
    }
}
