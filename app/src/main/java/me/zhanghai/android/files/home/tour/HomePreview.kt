/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.StackedBarView
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.home.kindOf
import me.zhanghai.android.files.home.setTintedCircleIcon
import me.zhanghai.android.files.home.setTintedCircleIconColor
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString

/**
 * A small phone with the home screen in one design, built from the layouts and drawables the home screen itself uses. It shows
 * few and large things, so that the difference is seen at a glance: the new one begins with what is free as a big number, has
 * tiles in their colours and plays music at its foot, the classic one is a plain list of quiet tiles. The numbers are examples.
 * A picture for TalkBack: the choice around it speaks.
 */
class HomePreview @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private class Tile(@DrawableRes val icon: Int, @StringRes val title: Int, @ColorRes val color: Int, val count: Int, val size: Long)

    private val tiles = listOf(
        Tile(R.drawable.image_icon_white_24dp, R.string.home_category_images, R.color.home_images, 48, 1_690_000_000),
        Tile(R.drawable.video_icon_white_24dp, R.string.home_category_videos, R.color.home_videos, 36, 4_200_000_000),
        Tile(R.drawable.audio_icon_white_24dp, R.string.home_category_audio, R.color.home_audio, 75, 1_340_000_000),
        Tile(R.drawable.document_icon_white_24dp, R.string.home_category_documents, R.color.home_documents, 64, 152_000_000),
        Tile(R.drawable.download_icon_white_24dp, R.string.home_category_downloads, R.color.home_downloads, 21, 369_000_000),
        Tile(R.drawable.android_icon_white_24dp, R.string.home_category_apks, R.color.home_apks, 2, 117_000_000),
        Tile(R.drawable.archive_icon_white_24dp, R.string.home_category_archives, R.color.home_archives, 7, 88_000_000),
        Tile(R.drawable.apps_icon_white_24dp, R.string.navigation_apps, R.color.home_apps, 42, 6_100_000_000)
    )

    // The picture of a screen: its text does not grow with the font size, the captions below it do.
    private val screenContext: Context
    private val density = resources.displayMetrics.density
    private val base = context.getColorByAttr(android.R.attr.colorBackground)
    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fade = Paint()
    private val clip = Path()
    private lateinit var screen: View
    private var player: MiniPlayerPainter? = null
    private var look = TourLook(isNew = false, worldId = 0)
    private var hidden = 0f

    // As if a thumb looked through it: down and back, with a rest at both ends.
    private val scroll = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 7_000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val time = (it.animatedValue as Float) * 7
            place(softPhase(time, 1.4f, 1.3f) - softPhase(time, 4.4f, 1.3f))
        }
    }

    /** The chosen one moves, the other waits. */
    var isAlive = false
        set(value) {
            field = value
            run()
        }

    /** The colour of the frame around the chosen one, 0 for none. */
    var ring = 0
        set(value) {
            field = value
            invalidate()
        }

    init {
        setWillNotDraw(false)
        screenContext = ContextThemeWrapper(context, androidx.appcompat.R.style.ThemeOverlay_AppCompat).apply {
            applyOverrideConfiguration(Configuration().apply {
                fontScale = 1f
                // It is a picture of a phone, also on a tablet.
                smallestScreenWidthDp = 360
            })
            // The override gives this context resources of its own, and a theme copied into those loses what it had from
            // Android's theme ("Failed to resolve attribute", first start on Android 16): only what is missing comes back.
            theme.applyStyle(R.style.Theme_MaterialFiles_Material3, false)
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Two of them stand on one page with the same ids inside: neither saves or restores anything.
        isSaveFromParentEnabled = false
    }

    private fun run() {
        if (isAlive && Motion.full && isShown) {
            if (!scroll.isStarted) scroll.start()
        } else {
            scroll.cancel()
            if (::screen.isInitialized) place(0f)
        }
    }

    private fun place(down: Float) {
        screen.translationY = bezelWidth(width) - hidden * down
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        run()
    }

    override fun onDetachedFromWindow() {
        scroll.cancel()
        super.onDetachedFromWindow()
    }

    internal fun show(look: TourLook, animate: Boolean = false) {
        val first = !::screen.isInitialized || this.look.isNew != look.isNew
        this.look = look
        if (first) build()
        colour(animate && !first)
    }

    private fun build() {
        removeAllViews()
        val inflater = LayoutInflater.from(screenContext)
        screen = inflater.inflate(R.layout.tour_home_preview, this, false)
        addView(screen)
        // The preview shows either design whichever is in use, so it cannot take the gutter from the theme.
        val gutter = resources.getDimensionPixelSize(if (look.isNew) R.dimen.space_gutter else R.dimen.classic_gutter)
        screen.findViewById<View>(R.id.previewSearch).updateLayoutParams<MarginLayoutParams> {
            leftMargin = gutter
            rightMargin = gutter
        }
        screen.findViewById<View>(R.id.previewTilesTitle).updatePadding(left = gutter, right = gutter)
        if (look.isNew) buildStorageNew(inflater) else buildStorageClassic(inflater)
        val grid = screen.findViewById<GridLayout>(R.id.previewTiles)
        for (tile in tiles) {
            val item = inflater.inflate(if (look.isNew) R.layout.home_golden_tile else R.layout.home_category_item, grid, false)
            item.findViewById<TextView>(R.id.nameText).setText(tile.title)
            item.findViewById<TextView>(R.id.descriptionText).text = context.getQuantityString(
                R.plurals.home_category_summary, tile.count, tile.count, tile.size.asFileSize().formatHumanReadable(context)
            )
            item.layoutParams = GridLayout.LayoutParams(item.layoutParams as MarginLayoutParams).apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            }
            grid.addView(item)
        }
        if (look.isNew) {
            // The type and the distances of GoldenHome.
            TextViewCompat.setTextAppearance(screen.findViewById(R.id.previewTilesTitle), R.style.TextAppearance_Ordo_Display_Section)
            val padding = resources.getDimensionPixelSize(R.dimen.home_golden_list_padding)
            grid.setPadding(padding, 0, padding, 0)
            player = MiniPlayerPainter(context)
        }
    }

    private fun size(bytes: Long) = bytes.asFileSize().formatHumanReadable(context)

    private fun buildStorageNew(inflater: LayoutInflater) {
        val top = screen.findViewById<ViewGroup>(R.id.previewTop)
        val card = inflater.inflate(R.layout.home_golden_storage, top, false)
        card.background = GlassDrawable(context)
        card.setPadding((17 * density).toInt(), (13 * density).toInt(), (17 * density).toInt(), (15 * density).toInt())
        card.findViewById<TextView>(R.id.storageFree).text = context.getString(R.string.home_storage_free, size(FREE))
        // The number has the whole width.
        card.findViewById<View>(R.id.analyzeButton).isVisible = false
        for (id in listOf(R.id.storageOf, R.id.usageBar, R.id.kindTitle, R.id.storageLegend)) card.findViewById<View>(id).isVisible = false
        val kinds = listOf(Kind.VIDEO to 42L, Kind.IMAGE to 27L, Kind.AUDIO to 19L, Kind.DOCUMENT to 12L)
        card.findViewById<StackedBarView>(R.id.kindBar).apply {
            setParts(kinds.map { (kind, share) -> kind.tone(context, null).at(0.35f) to share }, 100)
            replay()
        }
        top.addView(card)
    }

    private fun buildStorageClassic(inflater: LayoutInflater) {
        val content = screen as ViewGroup
        val card = inflater.inflate(R.layout.home_storage_item, content, false)
        (card.layoutParams as MarginLayoutParams).setMargins((16 * density).toInt(), (13 * density).toInt(), (16 * density).toInt(), 0)
        card.findViewById<ImageView>(R.id.iconImage)
            .setTintedCircleIconColor(R.drawable.device_icon_white_24dp, context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
        card.findViewById<TextView>(R.id.nameText).setText(R.string.home_storage)
        card.findViewById<TextView>(R.id.descriptionText).text = context.getString(R.string.home_storage_free, size(FREE))
        for (id in listOf(R.id.percentText, R.id.actionsRow)) card.findViewById<View>(id).isVisible = false
        content.addView(card)
    }

    /** Everything that takes its colour from the colour world. */
    private fun colour(animate: Boolean) {
        val page = ColorDrawable(base)
        screen.background = if (look.isNew) LayerDrawable(arrayOf(page, LightDrawable(context, look))) else page
        val grid = screen.findViewById<GridLayout>(R.id.previewTiles)
        tiles.forEachIndexed { index, tile ->
            val item = grid.getChildAt(index)
            val image = item.findViewById<ImageView>(R.id.iconImage)
            if (look.isNew) {
                val tone = kindOf(tile.color).tone(context, look.world)
                image.setImageDrawable(
                    KindTileDrawable(tone, AppCompatResources.getDrawable(context, tile.icon), context.dpToDimension(34f))
                )
                item.background = GlassDrawable(context, glow = tone.at(0.5f))
            } else {
                image.setTintedCircleIcon(tile.icon, tile.color)
            }
            if (animate && Motion.any) item.settle(index / 2 + index % 2)
        }
        // The assistant's wand wears the accent.
        screen.findViewById<ImageView>(R.id.previewWand)
            .setColorFilter(look.world?.accent ?: screenContext.getColor(R.color.home_assistant))
    }

    private fun View.settle(step: Int) {
        animate().cancel()
        scaleX = 0.9f
        scaleY = 0.9f
        alpha = 0.4f
        animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(step * 34L).setDuration(300)
            .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start()
    }

    private fun bezelWidth(width: Int) = width * 0.022f

    private fun screenScale(width: Int) = (width - 2 * bezelWidth(width)) / (SCREEN_WIDTH * density)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val most = MeasureSpec.getSize(widthMeasureSpec)
        // Free in its width, it takes the one that belongs to its height.
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) most else minOf(most, (h / ASPECT).toInt())
        setMeasuredDimension(w, h)
        if (!::screen.isInitialized || w == 0) return
        val wide = MeasureSpec.makeMeasureSpec((SCREEN_WIDTH * density).toInt(), MeasureSpec.EXACTLY)
        screen.measure(wide, MeasureSpec.UNSPECIFIED)
        // As long as its content or the phone; what is longer goes on below the edge, as on a phone.
        val seen = ((h - 2 * bezelWidth(w)) / screenScale(w)).toInt()
        if (screen.measuredHeight < seen) screen.measure(wide, MeasureSpec.makeMeasureSpec(seen, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = bezelWidth(width)
        val scale = screenScale(width)
        if (::screen.isInitialized) {
            screen.layout(0, 0, screen.measuredWidth, screen.measuredHeight)
            screen.pivotX = 0f
            screen.pivotY = 0f
            screen.scaleX = scale
            screen.scaleY = scale
            screen.translationX = inset
            hidden = (screen.measuredHeight * scale - (h - 2 * inset)).coerceAtLeast(0f)
            if (!scroll.isStarted) screen.translationY = inset
        }
        val radius = w * RADIUS
        bezel.shader = LinearGradient(0f, 0f, w, h, 0xFF39435A.toInt(), 0xFF0A0F1C.toInt(), Shader.TileMode.CLAMP)
        edge.strokeWidth = density
        edge.shader = LinearGradient(0f, 0f, 0f, h, 0x99FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
        // What goes on below leaves softly instead of being cut through.
        fade.shader = LinearGradient(0f, h * 0.74f, 0f, h * 0.93f, base.withAlpha(0f), base, Shader.TileMode.CLAMP)
        clip.rewind()
        clip.addRoundRect(inset, inset, w - inset, h - inset, radius - inset, radius - inset, Path.Direction.CW)
        player?.setSize(w - 2 * inset, scale * density)
        clipToRoundRect(radius)
        clipToOutline = false
    }

    override fun onDraw(canvas: Canvas) {
        val radius = width * RADIUS
        if (ring != 0) {
            // Directly around the body: one frame, not two.
            edge.shader.let { shader ->
                edge.shader = null
                edge.color = ring
                edge.strokeWidth = 3 * density
                val out = 1.5f * density
                canvas.drawRoundRect(-out, -out, width + out, height + out, radius + out, radius + out, edge)
                edge.shader = shader
                edge.color = Color.BLACK
                edge.strokeWidth = density
            }
        }
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, bezel)
        val half = density / 2
        if (ring == 0) canvas.drawRoundRect(half, half, width - half, height - half, radius - half, radius - half, edge)
    }

    override fun dispatchDraw(canvas: Canvas) {
        // Outside of the block: inside it, width and height are the canvas's.
        val inset = bezelWidth(width)
        val bottom = height - inset
        canvas.withSave {
            clipPath(clip)
            super.dispatchDraw(this)
            drawPaint(fade)
            player?.draw(this, inset, bottom)
        }
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = true

    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)

    companion object {
        /** The width of the screen the preview shows, in dp: so narrow that everything on it stays readable. */
        private const val SCREEN_WIDTH = 246f
        private const val FREE = 106_600_000_000L
        /** Height of the phone for its width of 1. */
        const val ASPECT = 2.22f
        private const val RADIUS = 0.135f
    }
}

/** The small player at the foot of the new home screen: a cover, a title and what stops it. */
private class MiniPlayerPainter(context: Context) {
    private val night = context.isNight
    private val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (night) 0xFF26282C.toInt() else Color.WHITE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = if (night) 0x24FFFFFF else 0x1F0E1014 }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (night) Color.WHITE else 0xFF0E1014.toInt() }
    private val quiet = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(ink.color, 0x80) }
    private val cover = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private var picture: Bitmap? = null
    private var dp = 1f
    private var wide = 0f

    /** [wide] is the width of the screen, [dp] one dp of that screen. */
    fun setSize(wide: Float, dp: Float) {
        this.wide = wide
        this.dp = dp
        rim.strokeWidth = dp
        val side = 38 * dp
        val bitmap = picture ?: Scenery.LAKE.paint(96, 96).also { picture = it }
        cover.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(side / bitmap.width, side / bitmap.height) })
        }
    }

    fun draw(canvas: Canvas, left: Float, bottom: Float) = canvas.withSave {
        val tall = 54 * dp
        translate(left + 10 * dp, bottom - tall - 12 * dp)
        rect.set(0f, 0f, wide - 20 * dp, tall)
        drawRoundRect(rect, tall / 2, tall / 2, body)
        drawRoundRect(rect, tall / 2, tall / 2, rim)
        withSave {
            translate(8 * dp, 8 * dp)
            drawRoundRect(0f, 0f, 38 * dp, 38 * dp, 19 * dp, 19 * dp, cover)
        }
        drawRoundRect(56 * dp, 18 * dp, 126 * dp, 25 * dp, 3.5f * dp, 3.5f * dp, ink)
        drawRoundRect(56 * dp, 31 * dp, 104 * dp, 36 * dp, 2.5f * dp, 2.5f * dp, quiet)
        val x = rect.right - 28 * dp
        drawRoundRect(x - 6 * dp, 19 * dp, x - 2 * dp, 35 * dp, 1.5f * dp, 1.5f * dp, ink)
        drawRoundRect(x + 2 * dp, 19 * dp, x + 6 * dp, 35 * dp, 1.5f * dp, 1.5f * dp, ink)
    }
}
