/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.editor.image.BitmapRecipeRenderer
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.autoAdjust
import me.zhanghai.android.files.editor.image.histogramOf

/** What the AI studio offers. The two that need no model work on every device. */
internal enum class AiCard(val title: Int, val text: Int, val icon: Int, val tone: StudioTone, val needsModel: Boolean = true) {
    CUTOUT(R.string.image_editor_ai_card_cutout, R.string.image_editor_ai_card_cutout_text, R.drawable.person_icon_white_24dp,
        StudioTone.VIOLET),
    TAP(R.string.image_editor_ai_tap, R.string.image_editor_ai_card_tap_text,
        R.drawable.settings_video_double_tap_icon_white_24dp, StudioTone.BLUE),
    ERASE(R.string.image_editor_ai_erase, R.string.image_editor_ai_card_erase_text, R.drawable.image_editor_eraser_icon_24dp,
        StudioTone.RED),
    UPSCALE(R.string.image_editor_ai_upscale, R.string.image_editor_ai_card_upscale_text,
        R.drawable.settings_video_upscaler_icon_white_24dp, StudioTone.CYAN),
    AUTO(R.string.image_editor_ai_card_auto, R.string.image_editor_ai_card_auto_text, R.drawable.image_editor_auto_icon_24dp,
        StudioTone.GOLD, needsModel = false),
    HEAL(R.string.image_editor_ai_card_heal, R.string.image_editor_ai_card_heal_text, R.drawable.image_editor_heal_icon_24dp,
        StudioTone.GREEN, needsModel = false)
}

internal class AiHint(val before: Bitmap, val after: Bitmap)

/**
 * The two halves of each card, made from the user's own picture. They show what a tool is for, not what it will do to this
 * picture: only "auto" is the correction itself, for the others the task is painted on ([AiCard.ERASE], [AiCard.HEAL]) or
 * suggested (a chequered ground, a coarse half). No model runs for them.
 */
internal object AiHints {
    private const val EDGE = 640

    fun make(picture: Bitmap): Map<AiCard, AiHint> {
        val scale = minOf(1f, EDGE / maxOf(picture.width, picture.height).toFloat())
        val width = (picture.width * scale).roundToInt().coerceAtLeast(1)
        val height = (picture.height * scale).roundToInt().coerceAtLeast(1)
        val base = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(base).drawBitmap(picture, Matrix().apply { setScale(width / picture.width.toFloat(), height / picture.height.toFloat()) },
            Paint(Paint.FILTER_BITMAP_FLAG))
        return mapOf(
            AiCard.CUTOUT to AiHint(base, onChequers(base, .3f, .46f)),
            AiCard.TAP to AiHint(base, onChequers(base, .16f, .24f)),
            AiCard.ERASE to AiHint(withStroke(base), base),
            AiCard.UPSCALE to AiHint(coarse(base), base),
            AiCard.AUTO to AiHint(base, corrected(base)),
            AiCard.HEAL to AiHint(withSpots(base), base)
        )
    }

    private fun copy(base: Bitmap) = base.copy(Bitmap.Config.ARGB_8888, true)

    /** The middle of the picture, [across] and [down] of its size around, cut out softly. */
    private fun onChequers(base: Bitmap, across: Float, down: Float): Bitmap {
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(0xFF3A3E47.toInt())
        val square = maxOf(base.width, base.height) / 32f
        val paint = Paint().apply { color = 0xFF555A66.toInt() }
        for (row in 0..(base.height / square).toInt()) for (column in 0..(base.width / square).toInt()) {
            if ((row + column) % 2 == 0) {
                canvas.drawRect(column * square, row * square, (column + 1) * square, (row + 1) * square, paint)
            }
        }
        val middle = RadialGradient(0f, 0f, 1f, intArrayOf(-1, -1, 0x00FFFFFF), floatArrayOf(0f, .86f, 1f), Shader.TileMode.CLAMP)
        middle.setLocalMatrix(Matrix().apply {
            setScale(base.width * across, base.height * down)
            postTranslate(base.width * .5f, base.height * .5f)
        })
        val layer = canvas.saveLayer(null, null)
        canvas.drawBitmap(base, 0f, 0f, null)
        canvas.drawPaint(Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = middle
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        })
        canvas.restoreToCount(layer)
        return out
    }

    private fun withStroke(base: Bitmap): Bitmap = copy(base).also { out ->
        val w = base.width.toFloat()
        val h = base.height.toFloat()
        Canvas(out).drawPath(Path().apply {
            moveTo(w * .3f, h * .5f)
            cubicTo(w * .4f, h * .36f, w * .44f, h * .62f, w * .52f, h * .48f)
            quadTo(w * .6f, h * .36f, w * .68f, h * .5f)
        }, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = minOf(w, h) * .13f
            color = 0xB3FB4B6E.toInt()
        })
    }

    private fun coarse(base: Bitmap): Bitmap {
        val edge = 56f / maxOf(base.width, base.height)
        val small = Bitmap.createScaledBitmap(
            base, (base.width * edge).roundToInt().coerceAtLeast(1), (base.height * edge).roundToInt().coerceAtLeast(1), true
        )
        return Bitmap.createScaledBitmap(small, base.width, base.height, false)
    }

    private fun corrected(base: Bitmap): Bitmap {
        val pixels = IntArray(base.width * base.height)
        base.getPixels(pixels, 0, base.width, 0, 0, base.width, base.height)
        return BitmapRecipeRenderer.render(base, EditRecipe(autoAdjust(histogramOf(pixels, 2))))
    }

    private fun withSpots(base: Bitmap): Bitmap = copy(base).also { out ->
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for ((x, y, size) in SPOTS) {
            val radius = size * minOf(base.width, base.height)
            paint.shader = RadialGradient(x * base.width, y * base.height, radius, intArrayOf(0xE6281C16.toInt(), 0xB3281C16.toInt(), 0x00281C16),
                floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(x * base.width, y * base.height, radius, paint)
        }
    }

    private val SPOTS = listOf(
        Triple(.36f, .4f, .05f), Triple(.46f, .56f, .035f), Triple(.56f, .38f, .045f), Triple(.63f, .55f, .05f), Triple(.41f, .3f, .03f)
    )
}
