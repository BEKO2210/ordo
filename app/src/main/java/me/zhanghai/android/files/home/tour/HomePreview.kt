/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.util.AttributeSet
import android.view.Gravity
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
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.widget.TextViewCompat
import com.google.android.material.card.MaterialCardView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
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
 * A small phone with the home screen in one design, built from the layouts and drawables the home screen itself uses and only
 * scaled down, so that it shows what somebody gets. The numbers on the tiles are examples. A picture for TalkBack: the choice
 * around it speaks.
 */
class HomePreview @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    private class Tile(@DrawableRes val icon: Int, @StringRes val title: Int, @ColorRes val color: Int, val count: Int, val size: Long)

    private val tiles = listOf(
        Tile(R.drawable.image_icon_white_24dp, R.string.home_category_images, R.color.home_images, 248, 1_690_000_000),
        Tile(R.drawable.video_icon_white_24dp, R.string.home_category_videos, R.color.home_videos, 36, 4_200_000_000),
        Tile(R.drawable.audio_icon_white_24dp, R.string.home_category_audio, R.color.home_audio, 180, 1_340_000_000),
        Tile(R.drawable.document_icon_white_24dp, R.string.home_category_documents, R.color.home_documents, 64, 152_000_000),
        Tile(R.drawable.download_icon_white_24dp, R.string.home_category_downloads, R.color.home_downloads, 21, 369_000_000),
        Tile(R.drawable.android_icon_white_24dp, R.string.home_category_apks, R.color.home_apks, 2, 117_000_000),
        Tile(R.drawable.archive_icon_white_24dp, R.string.home_category_archives, R.color.home_archives, 7, 88_000_000),
        Tile(R.drawable.apps_icon_white_24dp, R.string.navigation_apps, R.color.home_apps, 42, 6_100_000_000),
        Tile(R.drawable.delete_icon_white_24dp, R.string.navigation_trash, R.color.home_trash, 3, 12_000_000)
    )

    // The picture of a screen: its text does not grow with the font size, the captions below it do.
    private val screenContext: Context
    private val density = resources.displayMetrics.density
    private val frame = PhoneFrame(context)
    private lateinit var screen: View
    private var look = TourLook(isNew = false, worldId = 0)
    private var hidden = 0f

    // As if a thumb looked through it: down to the storage and back, with a rest at both ends.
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

    init {
        setWillNotDraw(false)
        clipChildren = false
        screenContext = ContextThemeWrapper(context, androidx.appcompat.R.style.ThemeOverlay_AppCompat).apply {
            applyOverrideConfiguration(Configuration().apply { fontScale = 1f })
        }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Two of them stand on one page with the same ids inside: neither saves or restores anything.
        isSaveFromParentEnabled = false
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
        val recent = screen.findViewById<ViewGroup>(R.id.previewRecent)
        for (scenery in Scenery.entries.take(3)) {
            val item = inflater.inflate(R.layout.home_recent_item, recent, false) as MaterialCardView
            val image = item.findViewById<ImageView>(R.id.thumbnailImage)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            val photo = scenery.paint((95 * density).toInt(), (95 / 1.618f * density).toInt())
            image.setImageDrawable(RoundedBitmapDrawableFactory.create(resources, photo).apply {
                if (look.isNew) cornerRadius = 13 * density
            })
            val name = item.findViewById<TextView>(R.id.nameText)
            name.text = "IMG_${scenery.ordinal + 1}"
            if (look.isNew) {
                item.setCardBackgroundColor(Color.TRANSPARENT)
                name.gravity = Gravity.CENTER_HORIZONTAL
            }
            (item.layoutParams as MarginLayoutParams).width = ((SCREEN_WIDTH - 2 * 13) / 3 - 16).times(density).toInt()
            recent.addView(item)
        }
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
        val tools = screen.findViewById<ViewGroup>(R.id.previewTools)
        for ((title, summary) in listOf(
            R.string.navigation_vault to R.string.home_vault_summary_short, R.string.home_cloud to R.string.home_cloud_summary_short
        )) {
            val item = inflater.inflate(R.layout.home_category_strip_item, tools, false) as MaterialCardView
            item.findViewById<TextView>(R.id.nameText).setText(title)
            item.findViewById<TextView>(R.id.descriptionText).setText(summary)
            (item.layoutParams as android.widget.LinearLayout.LayoutParams).apply { width = 0; weight = 1f }
            if (look.isNew) {
                val margin = resources.getDimensionPixelSize(R.dimen.home_golden_tile_margin)
                (item.layoutParams as MarginLayoutParams).setMargins(margin, margin, margin, margin)
                item.radius = context.dpToDimension(21f)
                item.setCardBackgroundColor(Color.TRANSPARENT)
                item.getChildAt(0).background = GlassDrawable(context)
            }
            tools.addView(item)
        }
        // Of the storage card only the upper edge is in the picture.
        val content = screen.findViewById<ViewGroup>(R.id.previewContent)
        val storage = inflater.inflate(if (look.isNew) R.layout.home_golden_storage else R.layout.home_storage_item, content, false)
        val used = 21_400_000_000.asFileSize().formatHumanReadable(context)
        val total = 128_000_000_000.asFileSize().formatHumanReadable(context)
        if (look.isNew) {
            storage.background = GlassDrawable(context)
            storage.findViewById<TextView>(R.id.storageFree).text =
                context.getString(R.string.home_storage_free, 106_600_000_000.asFileSize().formatHumanReadable(context))
        } else {
            (storage.layoutParams as MarginLayoutParams).run { marginStart = (21 * density).toInt(); marginEnd = marginStart }
            storage.findViewById<ImageView>(R.id.iconImage).setTintedCircleIconColor(
                R.drawable.device_icon_white_24dp, context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            )
            storage.findViewById<TextView>(R.id.nameText).setText(R.string.home_storage_internal)
            storage.findViewById<TextView>(R.id.descriptionText).text = context.getString(R.string.home_storage_summary, used, total)
        }
        content.addView(storage)
        if (look.isNew) {
            for (id in listOf(R.id.previewRecentTitle, R.id.previewTilesTitle, R.id.previewStorageTitle)) {
                TextViewCompat.setTextAppearance(screen.findViewById(id), R.style.TextAppearance_Ordo_Display_Section)
            }
            // The distances of GoldenHome.
            val padding = resources.getDimensionPixelSize(R.dimen.home_golden_list_padding)
            for (row in listOf(grid, tools)) row.setPadding(padding, 0, padding, 0)
        }
    }

    /** Everything that takes its colour from the colour world. */
    private fun colour(animate: Boolean) {
        val base = ColorDrawable(context.getColorByAttr(android.R.attr.colorBackground))
        screen.background = if (look.isNew) LayerDrawable(arrayOf(base, LightDrawable(context, look))) else base
        val grid = screen.findViewById<GridLayout>(R.id.previewTiles)
        tiles.forEachIndexed { index, tile ->
            val item = grid.getChildAt(index)
            sign(item, tile.icon, tile.color, glow = true)
            if (animate && Motion.any) item.settle(index / 3 + index % 3)
        }
        val tools = screen.findViewById<ViewGroup>(R.id.previewTools)
        sign(tools.getChildAt(0), R.drawable.lock_icon_white_24dp, R.color.home_vault, glow = false)
        sign(tools.getChildAt(1), R.drawable.cloud_icon_white_24dp, R.color.home_backup, glow = false)
        // The assistant's wand wears the accent.
        screen.findViewById<ImageView>(R.id.previewWand).setColorFilter(
            look.world?.accent ?: screenContext.getColor(R.color.home_assistant)
        )
    }

    private fun sign(item: View, @DrawableRes icon: Int, @ColorRes color: Int, glow: Boolean) {
        val image = item.findViewById<ImageView>(R.id.iconImage)
        if (!look.isNew) {
            image.setTintedCircleIcon(icon, color)
            return
        }
        val tone = kindOf(color).tone(context, look.world)
        image.background = null
        image.setPadding(0, 0, 0, 0)
        image.setImageDrawable(KindTileDrawable(tone, AppCompatResources.getDrawable(context, icon), context.dpToDimension(34f)))
        if (glow) item.background = GlassDrawable(context, glow = tone.at(0.5f))
    }

    private fun View.settle(step: Int) {
        animate().cancel()
        scaleX = 0.9f
        scaleY = 0.9f
        alpha = 0.4f
        animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(step * 34L).setDuration(300)
            .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f)).start()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        if (!::screen.isInitialized || w == 0) return
        val scale = screenScale(w)
        screen.measure(
            MeasureSpec.makeMeasureSpec((SCREEN_WIDTH * density).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.UNSPECIFIED
        )
        // As long as its content or the phone; what is longer ends below the edge, as on a phone.
        val seen = ((h - 2 * bezelWidth(w)) / scale).toInt()
        if (screen.measuredHeight < seen) screen.measure(
            MeasureSpec.makeMeasureSpec((SCREEN_WIDTH * density).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(seen, MeasureSpec.EXACTLY)
        )
    }

    private fun bezelWidth(width: Int) = width * PhoneFrame.BEZEL

    private fun screenScale(width: Int) = (width - 2 * bezelWidth(width)) / (SCREEN_WIDTH * density)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inset = bezelWidth(width)
        val scale = screenScale(width)
        if (::screen.isInitialized) {
            screen.layout(0, 0, screen.measuredWidth, screen.measuredHeight)
            screen.pivotX = 0f
            screen.pivotY = 0f
            screen.scaleX = scale
            screen.scaleY = scale
            screen.translationX = inset
            hidden = (screen.measuredHeight * scale - (height - 2 * inset)).coerceAtLeast(0f)
            if (!scroll.isStarted) screen.translationY = inset
        }
        frame.setSize(width, height)
        clipToRoundRect(width * PhoneFrame.RADIUS)
        clipToOutline = false
    }

    override fun onDraw(canvas: Canvas) = frame.draw(canvas, ring)

    override fun dispatchDraw(canvas: Canvas) = frame.drawScreen(canvas, dim) { super.dispatchDraw(it) }

    /** The colour around the chosen one, 0 for none. */
    var ring = 0
        set(value) {
            field = value
            invalidate()
        }

    /** How far it steps back behind the chosen one, 0 to 1. */
    var dim = 0f
        set(value) {
            field = value
            invalidate()
        }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent?): Boolean = true

    override fun generateDefaultLayoutParams(): LayoutParams = MarginLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)

    companion object {
        /** The width of the screen the preview shows, in dp. */
        private const val SCREEN_WIDTH = 360f
        /** Height of the phone for its width of 1. */
        const val ASPECT = 2.04f
    }
}

/** The body of a small phone: its frame, its rim and what its screen cuts off. */
internal class PhoneFrame(context: Context) {
    private val dp = context.dpToDimension(1f)
    private val base = context.getColorByAttr(android.R.attr.colorBackground)
    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp }
    private val fade = Paint()
    private val body = RectF()
    private val clip = Path()
    private var radius = 0f

    fun setSize(width: Int, height: Int) {
        val w = width.toFloat()
        val h = height.toFloat()
        body.set(0f, 0f, w, h)
        radius = w * RADIUS
        bezel.shader = LinearGradient(0f, 0f, w, h, 0xFF39435A.toInt(), 0xFF0A0F1C.toInt(), Shader.TileMode.CLAMP)
        edge.shader = LinearGradient(0f, 0f, 0f, h, 0x99FFFFFF.toInt(), 0x33FFFFFF, Shader.TileMode.CLAMP)
        val inset = w * BEZEL
        // What goes on below the edge leaves softly instead of being cut through.
        fade.shader = LinearGradient(0f, h * 0.86f, 0f, h * 0.975f, base.withAlpha(0f), base, Shader.TileMode.CLAMP)
        clip.rewind()
        clip.addRoundRect(inset, inset, w - inset, h - inset, radius - inset, radius - inset, Path.Direction.CW)
    }

    fun draw(canvas: Canvas, chosen: Int = 0) {
        if (chosen != 0) {
            ring.color = chosen
            val out = 4.5f * dp
            canvas.drawRoundRect(-out, -out, body.right + out, body.bottom + out, radius + out, radius + out, ring)
        }
        canvas.drawRoundRect(body, radius, radius, bezel)
        val half = dp / 2
        canvas.drawRoundRect(half, half, body.right - half, body.bottom - half, radius - half, radius - half, edge)
    }

    /** [content] inside the screen, under a veil in the page's colour when the phone steps back. */
    inline fun drawScreen(canvas: Canvas, dim: Float, content: (Canvas) -> Unit) {
        val save = canvas.save()
        canvas.clipPath(clip)
        content(canvas)
        canvas.drawPaint(fade)
        if (dim > 0f) canvas.drawColor(base.withAlpha(0.34f * dim))
        canvas.restoreToCount(save)
    }

    companion object {
        const val BEZEL = 0.026f
        const val RADIUS = 0.125f
    }
}

/**
 * Two more screens of the new design that look out from behind its home screen, a gallery and a player: at a glance it is more
 * than another colour. Painted, not live.
 */
internal class PeekView(context: Context, private val isPlayer: Boolean) : View(context) {
    private val frame = PhoneFrame(context)
    private val dp = context.dpToDimension(1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val place = RectF()
    private val ground = Paint()
    private var photos: List<Bitmap> = emptyList()

    var dim = 0f
        set(value) {
            field = value
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        frame.setSize(w, h)
        clipToRoundRect(w * PhoneFrame.RADIUS)
        clipToOutline = false
        ground.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1D6E78.toInt(), 0xFF0A1B24.toInt(), Shader.TileMode.CLAMP)
        // Only slivers of them are seen: half the pixels.
        photos = if (isPlayer) listOf(Scenery.LAKE.paint(w * 2 / 5, w * 2 / 5)) else Scenery.entries.map { it.paint(w / 4, w / 4) }
    }

    override fun onDraw(canvas: Canvas) {
        frame.draw(canvas)
        frame.drawScreen(canvas, dim) { if (isPlayer) player(it) else gallery(it) }
    }

    private fun gallery(canvas: Canvas) {
        canvas.drawColor(0xFF0E0F11.toInt())
        val side = (width - 2 * dp) / 2
        var top = 0f
        var index = 0
        while (top < height) {
            for (column in 0..1) {
                val left = column * (side + 2 * dp)
                place.set(left, top, left + side, top + side)
                canvas.drawBitmap(photos[(index + index / 4) % photos.size], null, place, paint)
                index++
            }
            top += side + 2 * dp
        }
    }

    private fun player(canvas: Canvas) {
        canvas.drawPaint(ground)
        val w = width.toFloat()
        place.set(w * 0.10f, w * 0.30f, w * 0.90f, w * 1.10f)
        canvas.drawBitmap(photos[0], null, place, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(w * 0.10f, w * 1.22f, w * 0.62f, w * 1.28f, w * 0.03f, w * 0.03f, paint)
        paint.color = 0x80FFFFFF.toInt()
        canvas.drawRoundRect(w * 0.10f, w * 1.33f, w * 0.44f, w * 1.37f, w * 0.02f, w * 0.02f, paint)
        canvas.drawRoundRect(w * 0.10f, w * 1.50f, w * 0.90f, w * 1.515f, w * 0.01f, w * 0.01f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(w / 2, w * 1.74f, w * 0.12f, paint)
    }
}
