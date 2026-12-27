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
import android.graphics.drawable.ColorDrawable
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
import android.widget.Space
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.core.view.updateLayoutParams
import androidx.media3.common.MediaItem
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
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * How the video player looks in the new design: the bare picture, round glass buttons above, everything that moves the film
 * (previous, back, play, ahead, next) in its middle, below it the seek line with its times and one row of tools, and around the
 * film a hint of its colours while the controls show. It only dresses and arranges the views of video_player_activity.xml; what they do stays in
 * VideoPlayerActivity. The classic design never creates it.
 */
@OptIn(UnstableApi::class)
internal class VideoPlayerLook(private val binding: VideoPlayerActivityBinding) {
    private val context: Context = binding.root.context
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val largeScreen = context.resources.configuration.smallestScreenWidthDp >= 600
    private val largeFont = context.resources.configuration.fontScale > 1.3f
    private val bubble = LevelBubbleDrawable(context)
    private val tools = binding.speed.parent as LinearLayout
    private val light = FilmLightDrawable()
    private var player: Player? = null
    // Not the controls' visibility: they are still visible while they fade out.
    private var controlsShown = true

    /** Width by height of the film as it is shown; 0 while unknown. */
    private var aspect = 0f

    /** The film's colours in the bars beside it. Over the picture, whose surface is black there, and under the controls. */
    private val backdrop = View(context).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = light
        alpha = 0f
    }

    init {
        binding.root.addView(backdrop, binding.root.indexOfChild(binding.controls), FrameLayout.LayoutParams(-1, -1))
        binding.controls.setBackgroundResource(R.drawable.video_look_scrim)
        dressBar()
        dressCentre()
        dressSeekLine()
        dressMessages()
        // The player turns without a new screen, so everything follows the size it gets.
        binding.root.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) binding.root.post {
                arrange(right - left)
                placeFilm()
            }
        }
        // A pinch makes the picture bigger than the screen: the bars beside it are gone at once.
        binding.playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> light.film = filmRect() }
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
        val edge = px(8f)
        GlassBar(this, 18f, lines = if (largeFont) 2 else 1) { edge }
    }

    private fun dressCentre() {
        binding.playPause.apply {
            val size = px(if (largeScreen) 88f else 72f)
            asPlayButton(if (largeScreen) 80f else 64f)
            layoutParams = layoutParams.apply { width = size; height = size }
            val edge = (size - px(if (largeScreen) 66f else 54f)) / 2
            setPadding(edge, edge, edge, edge)
            springOnTouch()
        }
        for (space in binding.centerControls.children.filterIsInstance<Space>()) {
            space.layoutParams = space.layoutParams.apply { width = px(if (largeScreen) 21f else 8f) }
        }
        for (button in listOf(binding.rewind, binding.forward)) button.asGlassButton(if (largeScreen) 56f else 48f, overFilm = true)
        for (button in listOf(binding.rewind, binding.forward, binding.previous, binding.next)) button.springOnTouch()
        placeSkips(inCentre = true)
    }

    /**
     * Previous and next stand beside back and ahead. While the end of the film or an error takes the middle, they wait at the
     * end of the tools: after an error the next film is one tap away as ever.
     */
    fun placeSkips(inCentre: Boolean) {
        val place = if (inCentre) binding.centerControls else tools
        if (binding.previous.parent === place) return
        for (button in listOf(binding.previous, binding.next)) (button.parent as ViewGroup).removeView(button)
        val size = context.resources.getDimensionPixelSize(R.dimen.audio_player_secondary_control_size)
        val gap = if (inCentre) px(if (largeScreen) 21f else 13f) else 0
        place.addView(binding.previous, if (inCentre) 0 else place.childCount, LinearLayout.LayoutParams(size, size).apply { marginEnd = gap })
        place.addView(binding.next, LinearLayout.LayoutParams(size, size).apply { marginStart = gap })
        for (button in listOf(binding.previous, binding.next)) {
            if (inCentre) button.asGlassButton(if (largeScreen) 56f else 48f, overFilm = true)
            else button.background = RoundButtonDrawable(context, ColorDrawable(0), 48f)
        }
        arrange(binding.root.width)
    }

    /** A button with nothing to go to keeps its pane and only its symbol fades: over a bright film it would be a grey blot. */
    fun showSkips() {
        for (button in listOf(binding.previous, binding.next)) {
            button.alpha = 1f
            button.imageAlpha = if (button.isEnabled) 255 else 90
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
            time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, minOf(context.dpToDimension(13f) * minOf(1.3f, context.resources.configuration.fontScale), context.dpToDimension(17f)))
        }
        row.addView(binding.seekBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48f), Gravity.TOP))
        // The right one changes between what is left and the whole length, like the left one.
        binding.duration.setOnClickListener { binding.elapsed.performClick() }
        binding.speed.setImageResource(R.drawable.video_speed_line_icon_24dp)
        binding.resize.setImageResource(R.drawable.video_aspect_ratio_line_icon_24dp)
        binding.lock.setImageResource(R.drawable.video_lock_line_icon_24dp)
        binding.rotate.setImageResource(R.drawable.video_rotation_line_icon_24dp)
        tools.gravity = Gravity.CENTER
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
        binding.resumePill.asGlassPill()
        binding.unlock.asGlassPill()
        binding.endNext.asGlassPill()
        binding.errorOpenWith.asGlassPill()
        binding.endReplay.asPrimaryPill()
    }

    /** On a wide screen the tools stay together in the middle, and on a large one the line is at most [MAX_LINE] wide. */
    private fun arrange(widthPx: Int) {
        if (widthPx <= 0) return
        val width = widthPx / density
        val size = context.resources.getDimensionPixelSize(R.dimen.audio_player_secondary_control_size)
        for (button in tools.children.filterIsInstance<ImageButton>()) button.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (width < 600) 0 else size + px(13f)
            weight = if (width < 600) 1f else 0f
        }
        val side = 5f
        binding.bottomBar.updateLayoutParams<FrameLayout.LayoutParams> {
            this.width = if (largeScreen && width > MAX_LINE + 2 * side) px(MAX_LINE) else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            marginStart = px(side)
            marginEnd = px(side)
        }
        // Two buttons that do not fit beside each other stand one above the other.
        val stacked = width < 480
        binding.endPanel.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for (button in listOf(binding.endReplay, binding.endNext)) button.updateLayoutParams<LinearLayout.LayoutParams> {
            this.width = if (stacked) px(233f) else ViewGroup.LayoutParams.WRAP_CONTENT
            marginStart = if (stacked || button === binding.endReplay) 0 else px(8f)
            topMargin = if (stacked && button === binding.endNext) px(8f) else 0
        }
    }

    /** Follows the film's first frame of each item, for its shape and its colours. */
    fun attach(player: Player) {
        this.player = player
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The next film may have another shape; until its first frame nothing covers it.
                aspect = 0f
                light.film = filmRect()
            }

            override fun onRenderedFirstFrame() {
                val format = (player as? ExoPlayer)?.videoFormat ?: return
                if (format.width <= 0 || format.height <= 0) return
                val stored = format.width * format.pixelWidthHeightRatio / format.height
                showShape(if (format.rotationDegrees % 180 != 0) 1 / stored else stored)
                if (controlsShown) takeFrame()
            }
        })
    }

    internal fun showShape(aspect: Float) {
        this.aspect = aspect
        placeFilm()
    }

    /** After the picture format changed or a pinch: the film may fill the screen now. */
    fun placeFilm() {
        light.film = filmRect()
        dock()
    }

    /** Where the film is on the screen; the whole screen while that is unknown, or when it fills it. */
    private fun filmRect(): Rect {
        val root = binding.root
        val view = binding.playerView
        val all = Rect(0, 0, root.width, root.height)
        if (aspect <= 0f || root.width == 0 || view.resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT ||
            view.width != root.width || view.height != root.height) return all
        val width = minOf(root.width, (root.height * aspect).roundToInt())
        val height = minOf(root.height, (root.width / aspect).roundToInt())
        return Rect(0, 0, width, height).apply { offset((root.width - width) / 2, (root.height - height) / 2) }
    }

    /** Upright, with free room under the film, the seek line stands right under it instead of far away at the screen's edge. */
    private fun dock() {
        val bar = binding.bottomBar
        val root = binding.root
        if (bar.height == 0 || root.height == 0) return
        val lowest = root.height - binding.controls.paddingBottom - bar.height
        val margin = if (root.height > root.width) (lowest - light.film.bottom - px(5f)).coerceAtLeast(0) else 0
        if (bar.marginBottom == margin) return
        val before = bar.top
        bar.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = margin }
        if (Motion.any && controlsShown && bar.isLaidOut) bar.doOnNextLayout {
            bar.translationY = (before - bar.top).toFloat()
            bar.animate().translationY(0f).setDuration(MOVE_MS).start()
        }
    }

    /** While the controls show, the bars beside the film take its colours; without them they are black, as in a cinema. */
    fun onControlsShown(shown: Boolean) {
        controlsShown = shown
        if (shown) {
            placeFilm()
            takeFrame()
        }
        fadeLight()
    }

    private fun fadeLight() {
        backdrop.animate().cancel()
        val alpha = if (controlsShown && light.hasPicture) 1f else 0f
        if (Motion.any) backdrop.animate().alpha(alpha).setDuration(MOVE_MS).start() else backdrop.alpha = alpha
    }

    /** The frame on screen now, scaled down by the system on its way; nothing is read from the file. */
    private fun takeFrame() {
        val surface = binding.playerView.videoSurfaceView as? SurfaceView ?: return
        if (surface.holder.surface?.isValid != true || surface.width == 0 || surface.height == 0) return
        val scale = FRAME_WIDTH / surface.width.toFloat()
        val copy = Bitmap.createBitmap(FRAME_WIDTH, (surface.height * scale).roundToInt().coerceIn(1, 4 * FRAME_WIDTH), Bitmap.Config.ARGB_8888)
        // Ordo's shader draws the black bars into the surface: only the film itself has colours to give.
        val film = Rect(light.film)
        val places = listOf(surface, binding.root).map { view -> IntArray(2).also(view::getLocationInWindow) }
        film.offset(places[1][0] - places[0][0], places[1][1] - places[0][1])
        val part = Rect(
            (film.left * scale).roundToInt(), (film.top * scale).roundToInt(), (film.right * scale).roundToInt(), (film.bottom * scale).roundToInt()
        )
        if (!part.intersect(0, 0, copy.width, copy.height)) return
        try {
            PixelCopy.request(surface, copy, { result ->
                if (result == PixelCopy.SUCCESS) showFrame(Bitmap.createBitmap(copy, part.left, part.top, part.width(), part.height()))
            }, handler)
        } catch (e: IllegalArgumentException) {
            // The surface went away meanwhile; the last frame's colours stay.
        }
    }

    internal fun showFrame(bitmap: Bitmap) {
        light.show(bitmap)
        fadeLight()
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

    fun release() = handler.removeCallbacksAndMessages(null)

    companion object {
        /** The remote control while the film plays on a TV: the same buttons. */
        fun dressCast(panel: VideoCastPanelBinding) {
            panel.root.setBackgroundColor(panel.root.context.videoPaper)
            panel.castPlayPause.apply {
                asPlayButton(72f)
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

        private const val MAX_LINE = 840f
        private const val TIME_HEIGHT = 72f
        private const val BUBBLE_HEIGHT = 48f
        private const val LEVEL_WIDTH = 216f
        private const val MOVE_MS = 340L
        private const val FRAME_WIDTH = 64
    }
}

/**
 * The film's colours in the bars beside it, far out of focus and equally dark above and below; [film] itself stays free. The
 * kit's PictureBackdropDrawable grows dark downwards, for text; here nothing stands but the film.
 */
internal class FilmLightDrawable : Drawable() {
    var film = Rect()
        set(value) {
            if (field == value) return
            field = value
            invalidateSelf()
        }
    private var picture: Bitmap? = null
    val hasPicture: Boolean get() = picture != null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bars = List(4) { Rect() }

    fun show(frame: Bitmap) {
        // Down to a few points and up again in two steps: soft without a blur of the system.
        val points = Bitmap.createScaledBitmap(frame.vivid(), 5, 4, true)
        picture = Bitmap.createScaledBitmap(points, 40, 32, true)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val picture = picture ?: return
        val area = bounds
        bars[0].set(area.left, area.top, area.right, film.top)
        bars[1].set(area.left, film.bottom, area.right, area.bottom)
        bars[2].set(area.left, film.top, film.left, film.bottom)
        bars[3].set(film.right, film.top, area.right, film.bottom)
        for (bar in bars) {
            if (bar.isEmpty) continue
            canvas.save()
            canvas.clipRect(bar)
            canvas.drawBitmap(picture, null, area, paint)
            canvas.drawColor(SHADE)
            canvas.restore()
        }
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        // A hint of colour only: the film stays the brightest thing on the screen.
        const val SHADE = 0xF00E0F11.toInt()
    }
}

/** Glass for a word over the film, and under the word a line filled up to [level]. */
internal class LevelBubbleDrawable(context: Context) : Drawable() {
    private val glass = filmGlass(context.asNight(), 24f)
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
