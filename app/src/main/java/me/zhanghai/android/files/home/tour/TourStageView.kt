/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension

/**
 * The stage of the third step: one scene at a time, the next one by itself or by a swipe. It stands still without motion, plays
 * a scene once with little motion, and never goes on by itself while TalkBack reads.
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
        addUpdateListener { tick(it.currentPlayTime) }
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
    })

    init {
        // The words under it say what it shows.
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Paints the photos ahead; for a thread of its own. */
    fun prepare() = album.paintAll()

    internal fun setLook(look: TourLook) {
        scenes = StageScene.all(context, look, album)
        scenes.forEach { it.setSize(width, height) }
        if (look.isNew) {
            background = GlassDrawable(context, RADIUS * context.dpToDimension(1f))
        } else {
            background = GradientDrawable().apply { cornerRadius = RADIUS * context.dpToDimension(1f); setColor(context.getColor(R.color.home_card)) }
        }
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

    private fun tick(now: Long) {
        // A scene that has just come on starts at its beginning, a late frame does not jump.
        val passed = if (lastFrame < 0) 0f else (now - lastFrame).coerceIn(0, 100) / 1000f
        lastFrame = now
        seconds += passed
        if (seconds > CROSSING) before = -1
        if (seconds >= SCENE_LENGTH) {
            when {
                !Motion.full -> { seconds = SCENE_LENGTH; clock.cancel() }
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
        scenes.forEach { it.setSize(w, h) }
        val radius = RADIUS * context.dpToDimension(1f)
        clip.rewind()
        clip.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), radius, radius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        // Every scene ends at the same round corners, also one that fills the stage.
        canvas.clipPath(clip)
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

    private inline fun layer(canvas: Canvas, shift: Float, seen: Float, draw: () -> Unit) {
        if (seen <= 0f) return
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * seen).toInt())
        canvas.translate(shift * width, 0f)
        draw()
        canvas.restoreToCount(save)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // The orbs below the stage are the buttons.
    override fun onTouchEvent(event: MotionEvent): Boolean = swipe.onTouchEvent(event)

    companion object {
        const val SCENE_LENGTH = 2.6f
        private const val CROSSING = 0.55f
        private const val RADIUS = 28f
    }
}
