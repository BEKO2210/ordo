/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Space
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.core.view.updateLayoutParams
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoCastPanelBinding
import me.zhanghai.android.files.databinding.VideoPlayerActivityBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.BarActionColumn
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * How the video player looks in the new design: the bare picture, round glass buttons above, everything that moves the film
 * (previous, back, play, ahead, next) in its middle, below it the seek line with its times and one row of tools, each with its
 * name. It only dresses and arranges the views of video_player_activity.xml; what they do stays in
 * VideoPlayerActivity. The classic design never creates it.
 */
@OptIn(UnstableApi::class)
internal class VideoPlayerLook(private val binding: VideoPlayerActivityBinding) {
    private val context: Context = binding.root.context
    private val density = context.resources.displayMetrics.density
    private val largeScreen = context.resources.configuration.smallestScreenWidthDp >= 600
    private val largeFont = context.resources.configuration.fontScale > 1.3f
    private val bubble = LevelBubbleDrawable(context)
    private val tools = binding.speed.parent as LinearLayout
    /** Previous and next, outside of [VideoPlayerActivityBinding.centerControls]: they stay when an error or the end takes that place. */
    private val sides = LinearLayout(context)
    private var between = 0

    private val slotHeight = px(if (largeScreen) 96f else 84f)

    /** Under the times: room for the buttons that move the film, when the screen has it. Then the film stays free. */
    private val slot = Space(context)

    /** Width by height of the film as it is shown; 0 while unknown. */
    private var aspect = 0f

    init {
        dressBar()
        dressCentre()
        dressSeekLine()
        dressTools()
        dressMessages()
        // The player turns without a new screen, so everything follows the size it gets.
        binding.root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) binding.root.post {
                arrange(right - left)
                dock()
            }
        }
        binding.bottomBar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) binding.root.post { dock() }
        }
        arrange(context.resources.displayMetrics.widthPixels)
    }

    private fun px(dp: Float) = context.dpToDimensionPixelSize(dp)

    private fun dressBar() = binding.toolbar.run {
        // Room for two lines of a large font.
        layoutParams.height = px(if (largeFont) 84f else 64f)
        // The buttons stand in the middle of this height.
        minimumHeight = layoutParams.height
        contentInsetStartWithNavigation = 0
        menu.findItem(R.id.actionSubtitles)?.setIcon(R.drawable.video_subtitles_line_icon_24dp)
        GlassBar(this, if (largeScreen) 24f else 18f, lines = if (largeFont) 2 else 1)
    }

    private fun dressCentre() {
        val small = if (largeScreen) 56f else 48f
        val big = if (largeScreen) 88f else 72f
        val gap = if (largeScreen) 21f else 8f
        binding.playPause.apply {
            asGlassButton(if (largeScreen) 80f else 64f, overFilm = true)
            imageTintList = ColorStateList.valueOf(-1)
            layoutParams = layoutParams.apply { width = px(big); height = px(big) }
            val edge = px(if (largeScreen) 12f else 10f)
            setPadding(edge, edge, edge, edge)
        }
        for (space in binding.centerControls.children.filterIsInstance<Space>()) {
            space.layoutParams = space.layoutParams.apply { width = px(gap) }
        }
        val size = context.resources.getDimensionPixelSize(R.dimen.audio_player_secondary_control_size)
        val skip = context.resources.getDimensionPixelSize(R.dimen.audio_player_skip_control_size)
        for (button in listOf(binding.previous, binding.next)) tools.removeView(button)
        sides.gravity = Gravity.CENTER
        sides.addView(binding.previous, LinearLayout.LayoutParams(size, size))
        between = px(big) + 2 * skip + 4 * px(gap)
        sides.addView(Space(context), LinearLayout.LayoutParams(between, 1))
        sides.addView(binding.next, LinearLayout.LayoutParams(size, size))
        binding.controls.addView(sides, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        for (button in listOf(binding.rewind, binding.forward, binding.previous, binding.next)) button.asGlassButton(small, overFilm = true)
        for (button in listOf(binding.playPause, binding.rewind, binding.forward, binding.previous, binding.next)) button.springOnTouch()
    }

    /** While an error or the end of the film takes the middle, previous and next make room for its words. */
    fun makeRoom(room: Boolean) {
        val free = if (slot.isVisible) 0 else context.resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - 2 * px(SIDE_BUTTON)
        sides.getChildAt(1).updateLayoutParams { width = if (room) maxOf(between, free) else between }
    }

    /** A button with nothing to go to keeps its pane and only its symbol fades: over a bright film it would be a grey blot. */
    fun showSkips() {
        for (button in listOf(binding.previous, binding.next)) {
            button.alpha = 1f
            button.imageAlpha = if (button.isEnabled) 255 else 120
        }
    }

    /**
     * The seek line over its times. Each time reaches up beside the line, though the finger finds the line there: the end-to-end
     * scripts look for it between the two times, at their height.
     */
    private fun dressSeekLine() {
        val times = binding.elapsed.parent as LinearLayout
        val place = binding.bottomBar.indexOfChild(times)
        val row = FrameLayout(context)
        times.removeAllViews()
        binding.bottomBar.removeView(times)
        binding.bottomBar.addView(row, place, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        binding.seekBar.dressSeekBar()
        for ((time, side) in listOf(binding.elapsed to Gravity.START, binding.duration to Gravity.END)) {
            row.addView(time, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(TIME_HEIGHT), Gravity.TOP or side))
            time.setTextColor(-1)
            time.background = null
            time.includeFontPadding = false
            time.gravity = Gravity.TOP or side
            // Flush with the ends of the line.
            val end = binding.seekBar.trackSidePadding
            time.setPaddingRelative(if (side == Gravity.START) end else px(13f), px(45f), if (side == Gravity.END) end else px(13f), 0)
            // They never outgrow the line they belong to.
            time.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(
                context.dpToDimension(if (largeScreen) 16f else 13f) * minOf(1.3f, context.resources.configuration.fontScale), context.dpToDimension(17f)
            ))
        }
        binding.bottomBar.addView(slot, place + 1, LinearLayout.LayoutParams(1, slotHeight))
        slot.isVisible = false
        row.addView(binding.seekBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48f), Gravity.TOP))
        // The right one changes between what is left and the whole length, like the left one.
        binding.duration.setOnClickListener { binding.elapsed.performClick() }
    }

    /** Each tool with its name under it: a symbol alone was a riddle. */
    private fun dressTools() {
        val names = listOf(
            Triple(binding.speed, R.drawable.video_speed_line_icon_24dp, R.string.video_player_speed),
            Triple(binding.resize, R.drawable.video_aspect_ratio_line_icon_24dp, R.string.video_player_resize),
            Triple(binding.repeat, 0, R.string.video_player_repeat),
            Triple(binding.lock, R.drawable.video_lock_line_icon_24dp, R.string.video_look_lock),
            Triple(binding.rotate, R.drawable.video_rotation_line_icon_24dp, R.string.video_look_rotate)
        )
        tools.gravity = Gravity.CENTER_HORIZONTAL
        val labels = mutableListOf<AppCompatTextView>()
        val maxSize = if (largeFont || largeScreen) 14 else 12
        for ((button, icon, name) in names) {
            if (icon != 0) button.setImageResource(icon)
            tools.removeView(button)
            // A tablet does not offer to turn itself (VideoPlayerActivity).
            if (button === binding.rotate && largeScreen) continue
            tools.addView(BarActionColumn(context, sharedLabelRow = true).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { button.performClick() }
                // The button itself speaks and is found.
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                addView(button)
                addView(AppCompatTextView(context).apply {
                    setText(name)
                    setTextColor(0xE6FFFFFF.toInt())
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    includeFontPadding = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, maxSize.toFloat())
                    labels.add(this)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(if (largeFont || largeScreen) 20f else 16f)))
            })
        }
        // Fit the whole row together so long translations keep the same baseline as short ones.
        tools.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
            val paint = Paint(labels.first().paint)
            for (size in maxSize downTo 8) {
                paint.textSize = size * density
                if (labels.all { paint.measureText(it.text.toString()) <= it.width }) break
            }
            labels.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_PX, paint.textSize) }
        }
    }

    /** On the right stands what is left of the film, unless the left side shows that already ([remainingLeft]). */
    fun showLeft(left: String, remainingLeft: Boolean) {
        if (!remainingLeft) binding.duration.text = "−$left"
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
        // Between previous and next.
        val free = context.resources.displayMetrics.run { minOf(widthPixels, heightPixels) } - 2 * px(SIDE_BUTTON + 8f)
        binding.errorText.maxWidth = free - 2 * px(21f)
        binding.resumePill.asGlassPill()
        binding.unlock.asGlassPill()
        binding.endNext.asGlassPill()
        binding.errorOpenWith.asGlassPill()
        binding.endReplay.asPrimaryPill()
    }

    private fun isWide(widthPx: Int) = widthPx / density >= 600

    /** The tools stand between the times on a wide screen; below the buttons that move the film they have a line of their own. */
    private fun placeTools(widthPx: Int) {
        val margin = if (isWide(widthPx) && !slot.isVisible) px(-BESIDE_TIMES) else 0
        if ((tools.layoutParams as LinearLayout.LayoutParams).topMargin != margin) {
            tools.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = margin }
        }
    }

    /**
     * On a wide screen the tools stand between the times, close together. The line is as wide as the film, on a large screen at
     * most [MAX_LINE].
     */
    private fun arrange(widthPx: Int) {
        if (widthPx <= 0) return
        val width = widthPx / density
        val wide = isWide(widthPx)
        for (tool in tools.children) tool.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (wide) px(if (largeScreen) 104f else if (largeFont) 96f else 80f) else 0
            weight = if (wide) 0f else 1f
        }
        tools.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (wide) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.CENTER_HORIZONTAL
        }
        placeTools(widthPx)
        // Their names keep clear of the edge, where a swipe belongs to the system.
        tools.setPadding(0, 0, 0, if (wide) px(8f) else 0)
        // The line's own ends are 16 dp in already.
        val side = if (wide) 8f else 0f
        binding.bottomBar.updateLayoutParams<FrameLayout.LayoutParams> {
            val most = minOf(if (largeScreen) MAX_LINE else width, maxOf(MIN_LINE, filmWidth() / density))
            this.width = if (wide && width > most + 2 * side) px(most) else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            marginStart = px(side)
            marginEnd = px(side)
        }
        binding.controls.background = AppCompatResources.getDrawable(context, if (wide) R.drawable.video_look_scrim_wide else R.drawable.video_look_scrim)
        // Two buttons that do not fit beside each other stand one above the other.
        val stacked = width < 480
        binding.endPanel.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for (button in listOf(binding.endReplay, binding.endNext)) button.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (stacked) px(233f) else ViewGroup.LayoutParams.WRAP_CONTENT
            marginStart = if (stacked || button === binding.endReplay) 0 else px(8f)
            topMargin = if (stacked && button === binding.endNext) px(8f) else 0
        }
    }

    /** Learns the film's shape from the first frame of each item. */
    fun attach(player: Player) = player.addListener(object : Player.Listener {
        override fun onRenderedFirstFrame() {
            val format = (player as? ExoPlayer)?.videoFormat ?: return
            if (format.width <= 0 || format.height <= 0) return
            val stored = format.width * format.pixelWidthHeightRatio / format.height
            showShape(if (format.rotationDegrees % 180 != 0) 1 / stored else stored)
        }
    })

    internal fun showShape(aspect: Float) {
        this.aspect = aspect
        arrange(binding.root.width)
        dock()
    }

    /** How wide the film is on the screen; the screen's width while its shape is unknown, or when it fills it. */
    private fun filmWidth(): Int {
        val root = binding.root
        if (aspect <= 0f || binding.playerView.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) return root.width
        return minOf(root.width, (root.height * aspect).roundToInt())
    }

    /** The lower edge of the film on the screen; the screen's while its shape is unknown, or when it fills it. */
    private fun filmBottom(): Int {
        val root = binding.root
        if (aspect <= 0f || binding.playerView.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) return root.height
        return (root.height + minOf(root.height, (root.width / aspect).roundToInt())) / 2
    }

    /**
     * Upright, with free room under the film, everything stands right under it: the seek line, then the buttons that move the film
     * when they fit too, then the tools. Else the buttons are on the film and the line at the screen's edge.
     */
    fun dock() {
        val bar = binding.bottomBar
        val root = binding.root
        if (bar.height == 0 || root.height == 0) return
        // Under the film the tools leave their place between the times, which makes the bar higher.
        val room = slotHeight + if (isWide(root.width)) px(BESIDE_TIMES) else 0
        val height = bar.height - (if (slot.isVisible) room else 0)
        val free = if (root.height > root.width) root.height - binding.controls.paddingBottom - filmBottom() - px(5f) - height else 0
        slot.isVisible = free >= room
        placeTools(root.width)
        val margin = (if (slot.isVisible) free - room else free).coerceAtLeast(0)
        if (bar.marginBottom != margin) bar.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = margin }
        val down = if (!slot.isVisible) 0f else {
            // From the middle of the screen to the middle of the slot.
            val slotMiddle = filmBottom() + px(5f) + px(TIME_HEIGHT) + slotHeight / 2
            slotMiddle - (binding.controls.paddingTop + root.height - binding.controls.paddingBottom) / 2f
        }
        binding.centerControls.translationY = down
        sides.translationY = down
        makeRoom(binding.centerControls.visibility != View.VISIBLE)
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
                setTint(context.videoTone.light)
            }
            hint.setCompoundDrawablesRelativeWithIntrinsicBounds(symbol, null, null, null)
        }
        hint.minWidth = px(if (level == null) BUBBLE_HEIGHT else LEVEL_WIDTH)
        hint.setPaddingRelative(px(21f), px(13f), px(21f), px(if (level == null) 13f else 26f))
        bubble.level = level
    }

    companion object {
        /** The remote control while the film plays on a TV: the same buttons. */
        fun dressCast(panel: VideoCastPanelBinding) {
            panel.root.setBackgroundColor(panel.root.context.videoPaper)
            panel.castPlayPause.apply {
                asGlassButton(72f, overFilm = false)
                imageTintList = ColorStateList.valueOf(-1)
                updateLayoutParams { width = context.dpToDimensionPixelSize(80f); height = width }
                val icon = context.dpToDimensionPixelSize(12f)
                setPadding(icon, icon, icon, icon)
            }
            for (button in listOf(panel.castRewind, panel.castForward)) button.asGlassButton(54f, overFilm = false)
            for (button in listOf(panel.castVolumeDown, panel.castVolumeUp)) button.asGlassButton(BUTTON_DP, overFilm = false)
            panel.castSeekBar.dressSeekBar()
            panel.castTitle.typeface = ResourcesCompat.getFont(panel.root.context, R.font.ordo_display)
            panel.castStop.asPrimaryPill()
        }

        private fun Slider.dressSeekBar() {
            trackActiveTintList = ColorStateList.valueOf(context.videoTone.light)
            trackInactiveTintList = ColorStateList.valueOf(0x4DFFFFFF)
            thumbTintList = ColorStateList.valueOf(-1)
            // A round handle that sits on the line.
            thumbWidth = context.dpToDimensionPixelSize(16f)
            thumbHeight = context.dpToDimensionPixelSize(16f)
            thumbTrackGapSize = 0
            trackStopIndicatorSize = 0
            trackHeight = context.dpToDimensionPixelSize(4f)
        }

        private const val MAX_LINE = 960f
        private const val MIN_LINE = 600f
        private const val BESIDE_TIMES = 34f
        private const val TIME_HEIGHT = 72f
        /** Previous or next with its distance from the screen's edge. */
        private const val SIDE_BUTTON = 56f
        private const val BUBBLE_HEIGHT = 48f
        private const val LEVEL_WIDTH = 216f
    }
}

/** Glass for a word over the film, and under the word a line filled up to [level]. */
internal class LevelBubbleDrawable(context: Context) : Drawable() {
    private val glass = filmGlass(context, 24f)
    private val side = context.dpToDimension(21f)
    private val above = context.dpToDimension(15f)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = context.dpToDimension(5f)
    }
    private val full = context.videoTone.light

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
