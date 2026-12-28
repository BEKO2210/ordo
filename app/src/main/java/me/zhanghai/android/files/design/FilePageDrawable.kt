/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import androidx.appcompat.content.res.AppCompatResources
import java.util.Locale
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.util.getColorByAttr

/**
 * A file without a picture of its own: a page with a folded corner in the colour of its kind and its short name (PDF, DOCX),
 * or the sign of its kind where the name has no short ending. It lies on a tile as large as the picture of a photo, so that all
 * files share one form; a small one has no room for that. Drawn in a space 100 high, like [FolderDrawable].
 */
class FilePageDrawable(
    tone: KindTone, private val label: String?, sign: Drawable?, @ColorInt ground: Int, private val density: Float
) : Drawable() {
    private val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground }
    private val sign = sign?.takeIf { label == null }?.mutate()?.apply {
        setTint(Color.WHITE)
        setBounds(0, 0, SIGN_SIZE, SIGN_SIZE)
    }
    private val page = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 3f, 0f, 66f, tone.at(0.12f), tone.at(0.62f), Shader.TileMode.CLAMP)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 3f, 0f, 60f, 0x80FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        style = Paint.Style.STROKE
    }
    private val fold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(72f, 15f, 60f, 27f, 0xF2FFFFFF.toInt(), 0xA6FFFFFF.toInt(), Shader.TileMode.CLAMP)
    }
    private val foldShade = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(66f, 28f, 57f, 40f, 0x38000000, 0x00000000, Shader.TileMode.CLAMP)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = TEXT_SIZE
        val width = label?.let(::measureText) ?: 0f
        if (width > TEXT_ROOM) textSize = TEXT_SIZE * TEXT_ROOM / width
    }
    private val baseline = 76f - (text.ascent() + text.descent()) / 2
    private var scale = 0f
    private var left = 0f
    private var top = 0f
    private var alpha = 255
    private var hasTile = false

    override fun onBoundsChange(bounds: Rect) {
        val side = minOf(bounds.width(), bounds.height()).toFloat()
        hasTile = side >= TILE_FROM * density
        scale = side * (if (hasTile) 0.8f else 1f) / SIZE
        left = bounds.exactCenterX() - SIZE * scale / 2
        top = bounds.exactCenterY() - SIZE * scale / 2
        edge.strokeWidth = maxOf(1f, 1f / maxOf(scale, 0.01f))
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
        if (hasTile) {
            canvas.drawRoundRect(
                bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
                TILE_RADIUS * density, TILE_RADIUS * density, tile
            )
        }
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        canvas.drawPath(PAGE, page)
        canvas.drawPath(SHADE, foldShade)
        canvas.drawPath(EDGE, edge)
        canvas.drawPath(FOLD, fold)
        if (label != null) canvas.drawText(label, SIZE / 2, baseline, text)
        if (sign != null) {
            canvas.translate((SIZE - SIGN_SIZE) / 2, 58f - SIGN_SIZE / 2f)
            sign.draw(canvas)
        }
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
        private const val SIZE = 100f

        /** Below this many dp the page takes all the room, else its name could not be read. */
        private const val TILE_FROM = 44
        private const val TILE_RADIUS = 8
        private const val SIGN_SIZE = 40
        private const val TEXT_SIZE = 25f
        private const val TEXT_ROOM = 57f

        private val PAGE = Path().apply {
            moveTo(24f, 4f)
            lineTo(60f, 4f)
            lineTo(86f, 30f)
            lineTo(86f, 87f)
            quadTo(86f, 96f, 77f, 96f)
            lineTo(23f, 96f)
            quadTo(14f, 96f, 14f, 87f)
            lineTo(14f, 13f)
            quadTo(14f, 4f, 23f, 4f)
            close()
        }

        /** The page's upper edge, just inside of it, where the light falls. */
        private val EDGE = Path().apply {
            moveTo(14.6f, 50f)
            lineTo(14.6f, 13f)
            quadTo(14.6f, 4.6f, 23f, 4.6f)
            lineTo(60f, 4.6f)
        }

        private val FOLD = Path().apply {
            moveTo(60f, 4f)
            lineTo(86f, 30f)
            lineTo(67f, 30f)
            quadTo(60f, 30f, 60f, 23f)
            close()
        }

        private val SHADE = Path().apply {
            moveTo(60f, 14f)
            lineTo(60f, 23f)
            quadTo(60f, 30f, 67f, 30f)
            lineTo(86f, 30f)
            lineTo(86f, 48f)
            close()
        }

        /** For [name], a file of the kind [icon] shows. */
        fun of(context: Context, name: String, icon: MimeTypeIcon): FilePageDrawable = FilePageDrawable(
            icon.pageKind.tone(context), pageLabel(name),
            AppCompatResources.getDrawable(context, icon.resourceId),
            context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHigh),
            context.resources.displayMetrics.density
        )

        /** The ending of [name] as people say it, or null where there is none or it is too long to be read. */
        fun pageLabel(name: String): String? {
            val ending = name.substringAfterLast('.', "").uppercase(Locale.ROOT)
            return ending.takeIf { it.length in 1..4 && !name.startsWith(".$it", ignoreCase = true) && it.all(Char::isLetterOrDigit) }
        }
    }
}

/** Office files are told apart by the colours everybody knows; a colour world shifts them all alike. */
private val MimeTypeIcon.pageKind: Kind
    get() = when (this) {
        MimeTypeIcon.PDF -> Kind.VIDEO
        MimeTypeIcon.SPREADSHEET, MimeTypeIcon.EXCEL -> Kind.APP
        MimeTypeIcon.PRESENTATION, MimeTypeIcon.POWERPOINT -> Kind.AUDIO
        MimeTypeIcon.EBOOK -> Kind.DOWNLOAD
        MimeTypeIcon.CODE -> Kind.TOOLS
        MimeTypeIcon.TEXT -> Kind.OTHER
        else -> kind
    }
