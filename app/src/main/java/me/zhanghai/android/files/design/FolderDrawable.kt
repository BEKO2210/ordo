/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.animation.PathInterpolator
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import java.util.Locale
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.Oklch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

/**
 * Ordo's folder: a back leaf with a tab, a front leaf that stands a little lower, light from above and a soft shadow where it
 * rests, all inside its own bounds. Drawn from paths in a space 100 wide, so it is sharp at every size. [sign] is embossed
 * on the front leaf; [peek] are pictures from inside that stick out between the leaves.
 */
class FolderDrawable(context: Context, private val look: FolderLook, @DrawableRes private val sign: Int?) : Drawable() {
    private val signDark = sign?.let { AppCompatResources.getDrawable(context, it)?.mutate() }
    private val signLight = sign?.let { AppCompatResources.getDrawable(context, it)?.mutate() }
    private val picturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pictureRect = RectF()
    private var scale = 0f
    private var left = 0f
    private var top = 0f
    private var share = 0f
    private var alpha = 255
    private var animator: ValueAnimator? = null

    /** Made by [drawPeek]. They rise out of the folder when they come late, and are simply there when they were known. */
    var peek: Bitmap? = null
        private set

    init {
        signDark?.setTint(look.sign)
        signLight?.setTint(SIGN_LIGHT)
        signDark?.setBounds(0, 0, SIGN_SIZE, SIGN_SIZE)
        signLight?.setBounds(0, 0, SIGN_SIZE, SIGN_SIZE)
    }

    fun looksLike(look: FolderLook, @DrawableRes sign: Int?): Boolean = this.look === look && this.sign == sign

    fun setPeek(peek: Bitmap?, animate: Boolean) {
        animator?.cancel()
        animator = null
        this.peek = peek
        share = if (peek == null) 0f else 1f
        if (peek != null && animate && Motion.any) {
            share = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300
                interpolator = RISE
                addUpdateListener { share = it.animatedValue as Float; invalidateSelf() }
                start()
            }
        }
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        scale = minOf(bounds.width() / WIDTH, bounds.height() / HEIGHT)
        left = bounds.exactCenterX() - WIDTH * scale / 2
        top = bounds.exactCenterY() - HEIGHT * scale / 2
    }

    override fun draw(canvas: Canvas) {
        if (scale <= 0f) return
        val count = if (alpha < 255) {
            canvas.saveLayerAlpha(
                bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), alpha
            )
        } else {
            canvas.save()
        }
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        // One pixel of light on a small folder, never more than a fine edge on a large one.
        val edge = maxOf(EDGE, 1f / scale)
        canvas.drawOval(4f, 78f, 96f, 85f, look.ground)
        canvas.drawPath(BACK, look.backEdge)
        canvas.translate(0f, edge)
        canvas.drawPath(BACK, look.back)
        canvas.translate(0f, -edge)
        val front = FRONT_CLOSED + (FRONT_OPEN - FRONT_CLOSED) * share
        peek?.let {
            canvas.save()
            canvas.clipRect(0f, 0f, WIDTH, front + 6f)
            pictureRect.set(PEEK_LEFT, PEEK_TOP, PEEK_LEFT + PEEK_WIDTH, PEEK_TOP + PEEK_HEIGHT)
            pictureRect.offset(0f, (1 - share) * PEEK_HEIGHT)
            canvas.drawBitmap(it, null, pictureRect, picturePaint)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(0f, front)
        canvas.drawRect(SIDE, -10f, WIDTH - SIDE, 6f, look.shade)
        val height = FRONT_BOTTOM - front
        canvas.drawRoundRect(0f, 0f, WIDTH, height, RADIUS, RADIUS, look.frontEdge)
        canvas.drawRoundRect(0f, edge, WIDTH, height, RADIUS, RADIUS, look.front)
        canvas.drawRoundRect(0f, edge, WIDTH, height, RADIUS, RADIUS, look.sheen)
        // The pictures say what is inside better than a sign does.
        if (signDark != null && signLight != null && share == 0f && scale * WIDTH >= SIGN_FROM * look.density) {
            canvas.translate((WIDTH - SIGN_SIZE) / 2, (height - SIGN_SIZE) / 2 + edge)
            signLight.draw(canvas)
            canvas.translate(0f, -edge)
            signDark.draw(canvas)
        }
        canvas.restore()
        canvas.restoreToCount(count)
    }

    override fun setAlpha(alpha: Int) {
        if (this.alpha == alpha) return
        this.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = alpha

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val WIDTH = 100f
        private const val HEIGHT = 86f
        private const val SIDE = 1.5f
        private const val RADIUS = 9f
        private const val EDGE = 0.9f
        private const val FRONT_CLOSED = 21f
        private const val FRONT_OPEN = 34f
        private const val FRONT_BOTTOM = 82f

        // Where the pictures lie; what is below the front leaf's upper edge is not drawn.
        private const val PEEK_LEFT = 5f
        private const val PEEK_TOP = 2f
        private const val PEEK_WIDTH = 90f
        private const val PEEK_HEIGHT = 40f

        private const val SIGN_SIZE = 30

        /** A folder narrower than this many dp is too small for a sign to be read. */
        private const val SIGN_FROM = 32
        private const val SIGN_LIGHT = 0x59FFFFFF

        private val RISE = PathInterpolator(0.2f, 0.9f, 0.3f, 1f)

        private val BACK = Path().apply {
            moveTo(SIDE, 11f)
            quadTo(SIDE, 2f, 10.5f, 2f)
            lineTo(33.5f, 2f)
            cubicTo(38.8f, 2f, 40.3f, 3.5f, 43.2f, 6.5f)
            cubicTo(46.1f, 9.5f, 48f, 11f, 53f, 11f)
            lineTo(89.5f, 11f)
            quadTo(98.5f, 11f, 98.5f, 20f)
            lineTo(98.5f, 72f)
            lineTo(SIDE, 72f)
            close()
        }

        /** How wide the picture for [setPeek] is made for a folder [folderWidth] px wide. */
        fun peekWidth(folderWidth: Int): Int = (folderWidth * PEEK_WIDTH / WIDTH).toInt().coerceAtLeast(1)

        /** The side of one picture in it. */
        fun peekPictureSize(folderWidth: Int): Int = (folderWidth * WIDE_CARD / WIDTH).toInt().coerceAtLeast(1)

        /** Three pictures in a small folder are nothing but specks: there it is one, and a wide one. */
        fun peekCount(folderWidth: Int, density: Float): Int = if (folderWidth < 64 * density) 1 else 3

        private const val CARD = 40f
        private const val WIDE_CARD = 74f

        /** One to three [pictures] as small prints, the first in the middle and in front, as wide as [width] px. */
        fun drawPeek(pictures: List<Bitmap>, width: Int): Bitmap {
            val scale = width / PEEK_WIDTH
            val bitmap = Bitmap.createBitmap(width, (PEEK_HEIGHT * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            canvas.translate(-PEEK_LEFT, -PEEK_TOP)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val places = when (pictures.size) {
                1 -> listOf(Triple(50f, 5f, 0f))
                2 -> listOf(Triple(35f, 5f, -4f), Triple(64f, 11f, 5f))
                else -> listOf(Triple(50f, 4f, 0f), Triple(28f, 12f, -6f), Triple(72f, 12f, 6f))
            }
            val rect = RectF()
            val matrix = Matrix()
            val border = maxOf(1.2f, 1f / scale)
            val half = (if (pictures.size == 1) WIDE_CARD else CARD) / 2
            for (index in places.indices.reversed()) {
                val picture = pictures[index]
                val (x, y, angle) = places[index]
                canvas.save()
                canvas.rotate(angle, x, y + CARD / 2)
                rect.set(x - half, y, x + half, y + CARD)
                rect.inset(-border, -border)
                paint.shader = null
                paint.color = 0x2E0A0C32
                rect.offset(0f, border)
                canvas.drawRoundRect(rect, 5f, 5f, paint)
                rect.offset(0f, -border)
                paint.color = Color.WHITE
                canvas.drawRoundRect(rect, 5f, 5f, paint)
                rect.inset(border, border)
                val fill = maxOf(2 * half / picture.width, CARD / picture.height)
                matrix.setScale(fill, fill)
                matrix.postTranslate(x - picture.width * fill / 2, y + CARD / 2 - picture.height * fill / 2)
                paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    .apply { setLocalMatrix(matrix) }
                canvas.drawRoundRect(rect, 4f, 4f, paint)
                canvas.restore()
            }
            return bitmap
        }
    }
}

/** The colours of a folder made from one; every folder in it shares these. */
class FolderLook private constructor(@ColorInt val seed: Int, night: Boolean, val density: Float) {
    val back: Paint
    val front: Paint
    val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    val backEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    val frontEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    val ground = Paint(Paint.ANTI_ALIAS_FLAG)

    @ColorInt
    val sign: Int

    init {
        val base = Oklch.of(seed)
        // Yellow and orange turn to mud where a blue is still clear.
        val lift = when (base.h) {
            in 70.0..115.0 -> 0.1
            in 45.0..70.0, in 115.0..150.0 -> 0.04
            else -> 0.0
        } - if (night) 0.035 else 0.0
        val strength = (base.c / 0.14).coerceAtMost(1.0)
        fun tone(l: Double, chroma: Double): Int {
            val lightness = l + lift
            return Oklch(lightness, minOf(chroma * strength, Oklch.maxChroma(lightness, base.h) * 0.92), base.h).toColor()
        }
        fun vertical(from: Float, to: Float, vararg colours: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, from, 0f, to, colours, null, Shader.TileMode.CLAMP)
        }
        back = vertical(2f, 34f, tone(0.635, 0.155), tone(0.55, 0.15))
        front = vertical(0f, 61f, tone(0.815, 0.10), tone(0.735, 0.13), tone(0.665, 0.15))
        backEdge.color = tone(0.80, 0.09)
        frontEdge.color = tone(0.93, 0.045)
        sheen.shader = RadialGradient(28f, -16f, 82f, 0x30FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        shade.shader = LinearGradient(0f, -10f, 0f, 2f, 0x000A0C32, 0x470A0C32, Shader.TileMode.CLAMP)
        ground.shader = RadialGradient(
            0f, 0f, 46f, intArrayOf(if (night) 0x8C000000.toInt() else 0x66101838, 0x00000000), floatArrayOf(0.45f, 1f),
            Shader.TileMode.CLAMP
        ).apply { setLocalMatrix(Matrix().apply { setScale(1f, 0.075f); postTranslate(50f, 81.5f) }) }
        sign = tone(0.5, 0.145)
    }

    companion object {
        /** Calm, between blue and violet: Ordo's own folder. */
        const val ORDO = 0xFF7F92F5.toInt()

        private val cache = LruCache<Pair<Int, Boolean>, FolderLook>(24)

        private val Context.isNight: Boolean
            get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

        /** In [color], a folder's own; else in that of the colour world, of an accent somebody chose, or Ordo's. */
        fun of(context: Context, @ColorInt color: Int?): FolderLook {
            val seed = color ?: when {
                ColourWorld.current == null && Settings.ACCENT.valueCompat == context.getString(R.string.pref_default_value_accent) &&
                    !Settings.WALLPAPER_COLORS.valueCompat -> ORDO
                else -> context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            }
            val key = seed to context.isNight
            return cache[key] ?: FolderLook(seed, key.second, context.resources.displayMetrics.density)
                .also { cache.put(key, it) }
        }
    }
}

/** The sign of a folder that every phone has; null for all others. */
@DrawableRes
fun folderSign(name: String?): Int? = when (name?.lowercase(Locale.ROOT)) {
    "download", "downloads" -> R.drawable.download_icon_white_24dp
    "dcim", "camera" -> R.drawable.camera_icon_white_24dp
    "music" -> R.drawable.audio_icon_white_24dp
    "movies", "video", "videos" -> R.drawable.video_icon_white_24dp
    "pictures" -> R.drawable.image_icon_white_24dp
    "documents" -> R.drawable.document_icon_white_24dp
    "screenshots" -> R.drawable.screenshot_icon_white_24dp
    "whatsapp", "telegram", "signal", "messages" -> R.drawable.folder_chat_icon_24dp
    "podcasts" -> R.drawable.podcast_icon_white_24dp
    "alarms" -> R.drawable.alarm_icon_white_24dp
    "notifications" -> R.drawable.notification_icon_white_24dp
    "ringtones" -> R.drawable.ringtone_icon_white_24dp
    "android" -> R.drawable.android_icon_white_24dp
    else -> null
}
