/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.media3.common.Player
import com.google.android.material.slider.Slider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoCastPanelBinding
import me.zhanghai.android.files.databinding.VideoPlayerActivityBinding
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.PictureBackdropDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * How the video player looks in the new design: round glass buttons above, the seek bar and the buttons in one glass capsule
 * below, a big orb to play, and around the film its own colours while the controls show. It only dresses and arranges the views
 * of video_player_activity.xml; what they do stays in VideoPlayerActivity. The classic design never creates it.
 */
internal class VideoPlayerLook(private val binding: VideoPlayerActivityBinding) {
    private val context: Context = binding.root.context
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val largeScreen = context.resources.configuration.smallestScreenWidthDp >= 600
    private val bubble = LevelBubbleDrawable(context)
    private val times = binding.elapsed.parent as LinearLayout
    private val buttons = binding.speed.parent as LinearLayout
    private var arranged: Pair<Int, Int>? = null
    // Not the controls' visibility: they are still visible while they fade out.
    private var controlsShown = true

    /** The film's last seen frame, tiny: what the sheets take their colours from. */
    var frame: Bitmap? = null
        private set

    /** Behind the film, in the black bars beside it; the film itself covers it. */
    private val backdrop = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
    }

    init {
        binding.root.addView(backdrop, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dressBar()
        dressCentre()
        dressCapsule()
        dressMessages()
        // The player turns without a new screen, so the capsule follows the size it gets.
        binding.root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (arranged != right - left to bottom - top) binding.root.post { arrange(right - left, bottom - top) }
        }
        val metrics = context.resources.displayMetrics
        arrange(metrics.widthPixels, metrics.heightPixels)
    }

    private fun px(dp: Float) = context.dpToDimensionPixelSize(dp)

    private fun dressBar() = binding.toolbar.run {
        layoutParams.height = px(64f)
        // The buttons stand in the middle of this height.
        minimumHeight = px(64f)
        contentInsetStartWithNavigation = 0
        val edge = px(8f)
        asGlassBar(18f, overFilm = true) { edge }
    }

    private fun dressCentre() {
        binding.playPause.apply {
            imageTintList = ColorStateList.valueOf(onTile(StudioTone.ORANGE.tone().at(0.5f)))
            springOnTouch()
        }
        for (button in listOf(binding.rewind, binding.forward)) {
            button.asGlassButton(if (largeScreen) 62f else 54f, overFilm = true)
            button.springOnTouch()
        }
    }

    private fun dressCapsule() {
        binding.bottomBar.background = filmGlass(context.asNight(), CAPSULE_RADIUS)
        binding.seekBar.dressSeekBar()
        for (time in listOf(binding.elapsed, binding.duration)) {
            time.setTextColor(-1)
            time.minWidth = px(52f)
        }
    }

    private fun dressMessages() {
        binding.hint.apply {
            backgroundTintList = null
            background = bubble
            gravity = Gravity.CENTER
            typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
            textSize = 17f
            fontFeatureSettings = "tnum"
            compoundDrawablePadding = px(13f)
            minWidth = px(BUBBLE_HEIGHT)
        }
        binding.notice.asGlassBubble()
        binding.errorPanel.asGlassBubble(26f)
        binding.errorPanel.setPadding(px(21f), px(21f), px(21f), px(13f))
        binding.resumePill.asGlassPill(StudioTone.ORANGE)
        binding.unlock.asGlassPill(StudioTone.GOLD)
        binding.endNext.asGlassPill(StudioTone.ORANGE)
        binding.errorOpenWith.asGlassPill(StudioTone.CYAN)
        binding.endReplay.asPrimaryPill()
    }

    /**
     * Upright: the seek bar between its times, the buttons under it. A phone on its side has little height, there everything is
     * one line and the film stays free.
     */
    internal fun arrange(widthPx: Int, heightPx: Int) {
        if (widthPx <= 0 || heightPx <= 0) return
        arranged = widthPx to heightPx
        val width = widthPx / density
        val height = heightPx / density
        val oneLine = width >= 640 && height < 480
        val bar = binding.bottomBar as LinearLayout
        bar.orientation = if (oneLine) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        bar.gravity = Gravity.CENTER_VERTICAL
        times.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (oneLine) 0 else ViewGroup.LayoutParams.MATCH_PARENT
            weight = if (oneLine) 1f else 0f
        }
        buttons.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (oneLine) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        }
        val size = context.resources.getDimensionPixelSize(R.dimen.audio_player_secondary_control_size)
        for (button in buttons.children) button.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (oneLine) size else 0
            weight = if (oneLine) 0f else 1f
        }
        val side = if (width < 380) 8f else 13f
        bar.updateLayoutParams<FrameLayout.LayoutParams> {
            this.width = if (!oneLine && width > MAX_CAPSULE + 2 * side) px(MAX_CAPSULE) else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            marginStart = px(side)
            marginEnd = px(side)
        }
        val ends = if (oneLine || width >= 380) 8f else 0f
        bar.setPaddingRelative(px(ends), px(4f), px(ends), px(4f))
        val orb = if (oneLine) 84f else if (largeScreen) 116f else 100f
        binding.playPause.apply {
            asOrbButton(StudioTone.ORANGE, orb)
            updateLayoutParams { this.width = px(orb); this.height = px(orb) }
            val icon = px(orb * 0.32f)
            setPadding(icon, icon, icon, icon)
        }
    }

    /** Takes the film's colours from its first frame on. */
    fun attach(player: Player) = player.addListener(object : Player.Listener {
        override fun onRenderedFirstFrame() {
            if (controlsShown) takeFrame()
        }
    })

    /** While the controls show, the bars beside the film take its colours; without them they are black, as in a cinema. */
    fun onControlsShown(shown: Boolean) {
        controlsShown = shown
        if (shown) takeFrame()
        fadeBackdrop()
    }

    private fun fadeBackdrop() {
        backdrop.animate().cancel()
        val alpha = if (controlsShown && frame != null) 1f else 0f
        if (Motion.any) backdrop.animate().alpha(alpha).setDuration(BACKDROP_MS).start() else backdrop.alpha = alpha
    }

    /** The frame on screen now, scaled down by the system on its way; nothing is read from the file. */
    private fun takeFrame() {
        val surface = binding.playerView.videoSurfaceView as? SurfaceView ?: return
        if (!surface.holder.surface.isValid || surface.width == 0) return
        val copy = Bitmap.createBitmap(FRAME_WIDTH, FRAME_WIDTH * 9 / 16, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(surface, copy, { result -> if (result == PixelCopy.SUCCESS) showFrame(copy) }, handler)
        } catch (e: IllegalArgumentException) {
            // The surface went away meanwhile; the last frame's colours stay.
        }
    }

    internal fun showFrame(bitmap: Bitmap) {
        frame = bitmap
        backdrop.background = PictureBackdropDrawable(bitmap.vivid())
        fadeBackdrop()
    }

    /**
     * The bubble of a swipe's value: [icon] and, with a [level] from 0 to 1, a line that fills. A plain word (null) takes them
     * away again, but not the same value once more, which only starts its way out.
     */
    fun hint(text: String, level: Float?, @DrawableRes icon: Int) {
        val hint = binding.hint
        if (level == null && hint.isVisible && hint.text.toString() == text) return
        if (bubble.icon != icon) {
            bubble.icon = icon
            val symbol = if (icon == 0) null else AppCompatResources.getDrawable(context, icon)?.mutate()?.apply {
                setTint(StudioTone.GOLD.tone().light)
            }
            hint.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol, null, null, null)
        }
        hint.minWidth = px(if (level == null) BUBBLE_HEIGHT else LEVEL_WIDTH)
        hint.setPaddingRelative(px(21f), px(13f), px(21f), px(if (level == null) 13f else 26f))
        bubble.level = level
    }

    fun release() = handler.removeCallbacksAndMessages(null)

    companion object {
        /** The remote control while the film plays on a TV: the same buttons on soft light. */
        fun dressCast(panel: VideoCastPanelBinding) {
            panel.root.background = AmbientDrawable(panel.root.context.asNight())
            panel.castPlayPause.apply {
                asOrbButton(StudioTone.ORANGE, 100f)
                updateLayoutParams { width = context.dpToDimensionPixelSize(100f); height = width }
                val icon = context.dpToDimensionPixelSize(32f)
                setPadding(icon, icon, icon, icon)
                imageTintList = ColorStateList.valueOf(onTile(StudioTone.ORANGE.tone().at(0.5f)))
            }
            for (button in listOf(panel.castRewind, panel.castForward)) button.asGlassButton(54f, overFilm = false)
            for (button in listOf(panel.castVolumeDown, panel.castVolumeUp)) button.asGlassButton(BUTTON_DP, overFilm = false)
            panel.castSeekBar.dressSeekBar()
            panel.castTitle.typeface = ResourcesCompat.getFont(panel.root.context, R.font.ordo_display)
            panel.castStop.asPrimaryPill()
        }

        private fun Slider.dressSeekBar() {
            trackActiveTintList = ColorStateList.valueOf(StudioTone.ORANGE.tone().light)
            trackInactiveTintList = ColorStateList.valueOf(0x4DFFFFFF)
            thumbTintList = ColorStateList.valueOf(-1)
        }

        private const val CAPSULE_RADIUS = 30f
        private const val MAX_CAPSULE = 640f
        private const val BUBBLE_HEIGHT = 48f
        private const val LEVEL_WIDTH = 216f
        private const val BACKDROP_MS = 340L
        // PictureBackdropDrawable goes down to 24 anyway.
        private const val FRAME_WIDTH = 64
    }
}

/** Glass for a word over the film, and under the word a line filled up to [level]. */
internal class LevelBubbleDrawable(context: Context) : Drawable() {
    private val glass = filmGlass(context.asNight(), 24f, FILM_PANE_STRONG)
    private val side = context.dpToDimension(21f)
    private val above = context.dpToDimension(15f)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = context.dpToDimension(5f)
    }
    private val full = StudioTone.GOLD.tone().light

    /** The drawable shown beside the word, 0 for none. */
    var icon = 0
    var level: Float? = null
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun onBoundsChange(bounds: Rect) {
        glass.bounds = bounds
    }

    override fun draw(canvas: Canvas) {
        glass.draw(canvas)
        val level = level ?: return
        val y = bounds.bottom - above
        val start = bounds.left + side
        val end = bounds.right - side
        line.color = 0x3DFFFFFF
        canvas.drawLine(start, y, end, y, line)
        if (level <= 0f) return
        line.color = full
        canvas.drawLine(start, y, start + (end - start) * level.coerceAtMost(1f), y, line)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
