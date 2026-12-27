/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.withSave
import kotlin.math.ceil
import kotlin.math.sin
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/**
 * One moving picture of the stage. It is a function of the seconds since it came on: at [STILL] everything has happened, which
 * is also the picture without motion. All shaders and paths are made in [setSize], none while drawing.
 */
internal abstract class StageScene(protected val context: Context, protected val look: TourLook) {
    protected val dp = context.dpToDimension(1f)
    protected var w = 0f
    protected var h = 0f

    fun setSize(width: Int, height: Int) {
        w = width.toFloat()
        h = height.toFloat()
        if (width > 0 && height > 0) onSize()
    }

    protected abstract fun onSize()

    abstract fun draw(canvas: Canvas, seconds: Float)

    protected fun icon(@DrawableRes id: Int): Drawable = AppCompatResources.getDrawable(context, id)!!.mutate()

    protected fun Drawable.draw(canvas: Canvas, x: Float, y: Float, size: Float, scale: Float) {
        if (scale <= 0f) return
        val half = (size / 2).toInt()
        // Set once per size: the bounds make the shaders.
        if (bounds.width() != half * 2) setBounds(-half, -half, half, half)
        canvas.withSave {
            translate(x, y)
            scale(scale, scale)
            draw(this)
        }
    }

    companion object {
        const val STILL = 2.4f

        fun all(context: Context, look: TourLook, album: SceneryAlbum): List<StageScene> = listOf(
            PictureScene(context, look, album), MusicScene(context, look, album), CommandScene(context, look),
            VaultScene(context, look, album)
        )
    }
}

/** The painted photos of the stage; each takes a moment, so they are painted ahead on another thread ([paintAll]). */
internal class SceneryAlbum {
    private val pictures = Scenery.entries.map { lazy { it.paint(WIDTH, HEIGHT) } }

    fun paintAll() = pictures.forEach { it.value }

    fun picture(scenery: Scenery) = pictures[scenery.ordinal].value

    private companion object {
        const val WIDTH = 720
        const val HEIGHT = 620
    }
}

/** A photo in a rounded frame, drawn through a shader so that its corners stay smooth. */
private class Photo(private val album: SceneryAlbum, private val scenery: Scenery) {
    val rect = RectF()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun set(left: Float, top: Float, right: Float, bottom: Float) {
        rect.set(left, top, right, bottom)
        val bitmap = album.picture(scenery)
        // Fills the frame, cut evenly on both sides.
        val scale = maxOf(rect.width() / bitmap.width, rect.height() / bitmap.height)
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(rect.centerX() - bitmap.width * scale / 2, rect.centerY() - bitmap.height * scale / 2)
            })
        }
    }
}

/** A flat photo turns vivid along a light that glides over it. */
private class PictureScene(context: Context, look: TourLook, album: SceneryAlbum) : StageScene(context, look) {
    private val photo = Photo(album, Scenery.EVENING)
    private val flat = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2.5f * dp }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFF1E293B.toInt()
    }
    private val arrows = Path().apply {
        for (side in listOf(-1, 1)) {
            moveTo(side * 6 * dp, -5 * dp)
            lineTo(side * 11 * dp, 0f)
            lineTo(side * 6 * dp, 5 * dp)
        }
    }
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x990E0F11.toInt() }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 14 * dp; typeface = Typeface.DEFAULT_BOLD }
    private val before = single(R.string.tour_before)
    private val after = single(R.string.tour_after)

    @Suppress("DEPRECATION")
    private fun single(@StringRes id: Int) = context.getString(id).let {
        StaticLayout(it, words, ceil(words.measureText(it)).toInt() + 1, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
    }

    override fun onSize() {
        photo.set(0f, 0f, w, h)
        flat.shader = photo.paint.shader
        // Little colour and little contrast, as an old phone would take it.
        flat.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply {
            setSaturation(0.34f)
            postConcat(ColorMatrix(floatArrayOf(
                0.72f, 0f, 0f, 0f, 44f, 0f, 0.72f, 0f, 0f, 45f, 0f, 0f, 0.72f, 0f, 47f, 0f, 0f, 0f, 1f, 0f
            )))
        })
        photo.paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.18f) })
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        // From the right to the middle, where before and after stay side by side.
        val x = w * mix(0.96f, 0.5f, softPhase(seconds, 0.25f, 1.45f))
        canvas.drawRect(photo.rect, flat)
        canvas.withSave {
            clipRect(x, 0f, w, h)
            drawRect(photo.rect, photo.paint)
        }
        canvas.drawRect(x - 2.25f * dp, 0f, x + 2.25f * dp, h, rim)
        canvas.drawLine(x, 0f, x, h, line)
        canvas.drawCircle(x, h / 2, 23 * dp, rim)
        canvas.drawCircle(x, h / 2, 21 * dp, knob)
        canvas.withSave {
            translate(x, h / 2)
            drawPath(arrows, arrow)
        }
        label(canvas, before, 18 * dp, phase(seconds, 1.0f, 0.4f))
        label(canvas, after, w - 18 * dp - after.width - 24 * dp, phase(seconds, 1.0f, 0.4f))
    }

    /** On a dark ground of its own: the photo below may have any colour. */
    private fun label(canvas: Canvas, text: StaticLayout, left: Float, seen: Float) {
        if (seen <= 0f) return
        val tall = 30 * dp
        val top = h - 18 * dp - tall
        ground.alpha = (0x99 * seen).toInt()
        words.alpha = (255 * seen).toInt()
        canvas.drawRoundRect(left, top, left + text.width + 24 * dp, top + tall, tall / 2, tall / 2, ground)
        canvas.withSave {
            translate(left + 12 * dp, top + (tall - text.height) / 2)
            text.draw(this)
        }
    }
}

/** A cover that glows and bars that dance to it. */
private class MusicScene(context: Context, look: TourLook, album: SceneryAlbum) : StageScene(context, look) {
    private val photo = Photo(album, Scenery.LAKE)
    private val bars = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp }
    private val pause = icon(R.drawable.pause_icon_24dp).apply { setTint(Color.WHITE) }
    private val button = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80101820.toInt() }
    private val warm = look.tone(StudioTone.ORANGE)
    private var side = 0f
    private var middle = 0f
    private var floor = 0f
    private var tall = 0f

    override fun onSize() {
        side = minOf(h * 0.60f, w * 0.72f)
        val top = h * 0.085f
        middle = top + side / 2
        photo.set(-side / 2, -side / 2, side / 2, side / 2)
        rim.shader = LinearGradient(0f, -side / 2, 0f, side / 2, 0x99FFFFFF.toInt(), 0x1AFFFFFF, Shader.TileMode.CLAMP)
        floor = (h + top + side) / 2 + 3 * dp
        tall = (h - top - side) * 0.70f
        bars.shader = LinearGradient(0f, floor - tall / 2, 0f, floor + tall / 2, warm.light, warm.at(0.6f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        val rise = springAt(seconds + 0.12f)
        canvas.withSave {
            translate(w / 2, middle)
            scale(mix(0.8f, 1f, rise), mix(0.8f, 1f, rise))
            drawRoundRect(photo.rect, 21 * dp, 21 * dp, photo.paint)
            drawRoundRect(photo.rect, 21 * dp, 21 * dp, rim)
            val size = minOf(56 * dp, side * 0.3f)
            val corner = side / 2 - size / 2 - side * 0.055f
            drawCircle(corner, corner, size / 2, button)
            pause.draw(this, corner, corner, size * 0.56f, 1f)
        }
        val wide = w * 0.82f / COUNT
        for (bar in 0 until COUNT) {
            val from = (bar - (COUNT - 1) / 2f) / (COUNT / 2f)
            val arch = 1 - 0.72f * from * from
            // Three waves that never meet again: it looks like music and repeats nowhere on the way.
            val swing = 0.50f + 0.24f * sin(seconds * 7.1f + bar * 0.9f) + 0.18f * sin(seconds * 11.3f - bar * 1.7f) +
                0.08f * sin(seconds * 17f + bar * 2.9f)
            val up = tall * arch * swing.coerceIn(0.1f, 1f) * softPhase(seconds, 0.02f * bar - 0.1f, 0.4f) + 5 * dp
            val x = w / 2 + (bar - (COUNT - 1) / 2f) * wide
            canvas.drawRoundRect(x - wide * 0.30f, floor - up / 2, x + wide * 0.30f, floor + up / 2, wide * 0.3f, wide * 0.3f, bars)
        }
    }

    private companion object {
        const val COUNT = 31
    }
}

/** Somebody says what he wants, Ordo answers with its plan, and the plan is ticked off file by file. */
private class CommandScene(context: Context, look: TourLook) : StageScene(context, look) {
    private val accent = look.accent(context)
    private val onAccent = look.onAccent(context)
    private val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHighest)
    }
    // Grows with the font size as long as the sentence still fits the stage.
    private val said = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = onAccent
        textSize = minOf(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, context.resources.displayMetrics), 22 * dp)
    }
    private val head = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 17 * dp; typeface = Typeface.DEFAULT_BOLD }
    private val name = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 16 * dp }
    private val sentence = context.getString(R.string.onboarding_ai_example)
    private val plannedFor = context.getString(R.string.tour_command_plan)
    // The button of the assistant's own sheet.
    private val agree = context.getString(R.string.ai_confirm_format, context.getString(CONFIRM), ROWS)
    private val agreeText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (context.isNight) look.accentTone(context).light else accent; textSize = 16 * dp; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val agreeGround = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.accentOnPage(context).withAlpha(0.16f) }
    private var layout: StaticLayout? = null
    private val folder = icon(R.drawable.directory_icon_white_24dp).apply { setTint(look.accentOnPage(context)) }
    private val song = look.tone(StudioTone.ORANGE).let { KindTileDrawable(it, icon(R.drawable.audio_icon_white_24dp)) }
    private val tick = icon(R.drawable.check_icon_white_24dp).apply { setTint(onAccent) }
    private val open = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = ink.withAlpha(0.35f) }
    private val said1 = RectF()
    private val plan = RectF()
    private var row = 0f

    override fun onSize() {
        val inset = 18 * dp
        val pad = 16 * dp
        // Like a message of one's own: on the right, not quite as wide as the stage.
        val room = (w * 0.82f - inset - 2 * pad).toInt().coerceAtLeast(1)
        @Suppress("DEPRECATION")
        val lines = StaticLayout(sentence, said, room, Layout.Alignment.ALIGN_NORMAL, 1.1f, 0f, false)
        layout = lines
        val wide = (0 until lines.lineCount).maxOf { lines.getLineWidth(it) } + 2 * pad
        val tall = lines.height + 2 * 13 * dp
        val between = 16 * dp
        row = minOf(66 * dp, (h - 2 * inset - tall - between) / TALL)
        val planTall = row * TALL
        val top = (h - tall - between - planTall) / 2
        said1.set(w - inset - wide, top, w - inset, top + tall)
        plan.set(inset, top + tall + between, w - inset, top + tall + between + planTall)
        val scale = (row / (66 * dp)).coerceAtLeast(0.55f)
        head.textSize = 17 * dp * scale
        name.textSize = 16 * dp * scale
        agreeText.textSize = 16 * dp * scale
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        canvas.drawRoundRect(said1, 21 * dp, 21 * dp, bubble)
        // The corner that points to whoever says it.
        canvas.drawRoundRect(said1.right - 24 * dp, said1.bottom - 24 * dp, said1.right, said1.bottom, 6 * dp, 6 * dp, bubble)
        type(canvas, seconds)
        val rise = springAt(seconds - 0.95f, damping = 0.8f)
        if (seconds <= 0.95f) return
        canvas.withSave {
            translate(0f, (1 - rise) * (h - plan.top))
            drawRoundRect(plan, 21 * dp, 21 * dp, card)
            val line = plan.top + row * 0.68f
            folder.draw(this, plan.left + row * 0.55f, line, row * 0.44f, 1f)
            drawText(plannedFor, plan.left + row, line + head.textSize * 0.35f, head)
            for (index in 0 until ROWS) file(this, seconds, index)
            // It is pressed before anything happens.
            val press = 1 - 0.06f * (softPhase(seconds, 1.25f, 0.1f) - softPhase(seconds, 1.38f, 0.15f))
            val middle = plan.top + row * (ROWS + 1.60f)
            scale(press, press, plan.centerX(), middle)
            drawRoundRect(plan.left + row * 0.27f, middle - row * 0.36f, plan.right - row * 0.27f, middle + row * 0.36f, row * 0.36f, row * 0.36f, agreeGround)
            drawText(agree, plan.centerX(), middle + agreeText.textSize * 0.35f, agreeText)
        }
    }

    private fun file(canvas: Canvas, seconds: Float, index: Int) {
        val y = plan.top + row * (1.62f + index)
        song.draw(canvas, plan.left + row * 0.55f, y, row * 0.56f, 1f)
        canvas.drawText(NAMES[index], plan.left + row, y + name.textSize * 0.35f, name)
        val x = plan.right - row * 0.55f
        canvas.drawCircle(x, y, row * 0.19f, open)
        val done = springAt(seconds - 1.45f - 0.22f * index)
        if (done > 0f) {
            canvas.drawCircle(x, y, row * 0.21f * done, bubble)
            tick.draw(canvas, x, y, row * 0.30f, done)
        }
    }

    private fun type(canvas: Canvas, seconds: Float) {
        val layout = layout ?: return
        val typed = (sentence.length * phase(seconds, 0.05f, 0.80f)).toInt()
        canvas.withSave {
            translate(said1.left + 16 * dp, said1.top + 13 * dp)
            // Whole lines above, then the current line up to the last letter: no new layout for every letter.
            val line = layout.getLineForOffset(typed)
            val x = layout.getPrimaryHorizontal(typed)
            val rtl = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
            if (line > 0) withSave {
                clipRect(0f, 0f, layout.width.toFloat(), layout.getLineTop(line).toFloat())
                layout.draw(this)
            }
            val end = typed == sentence.length
            withSave {
                clipRect(
                    if (rtl && !end) x else 0f, layout.getLineTop(line).toFloat(), if (rtl || end) layout.width.toFloat() else x,
                    layout.getLineBottom(line).toFloat()
                )
                layout.draw(this)
            }
        }
    }

    private companion object {
        const val ROWS = 3
        // The head, the rows and the button, in rows.
        const val TALL = ROWS + 2.2f
        val CONFIRM = R.string.ai_action_move
        val NAMES = arrayOf("Track 01.mp3", "Track 02.mp3", "Track 03.mp3")
    }
}

/** Private things lie open, then a door of glass comes down over them and its lock snaps shut. */
private class VaultScene(context: Context, look: TourLook, album: SceneryAlbum) : StageScene(context, look) {
    private val left = Photo(album, Scenery.MORNING)
    private val right = Photo(album, Scenery.NIGHT)
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF8FAFC.toInt() }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val card = RectF()
    private val door = RectF()
    private val pane = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paneRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp }
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFFE2E8F0.toInt() }
    private val bowPath = Path()
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val safe = KindTone.of(context, R.color.tile_safe_light, R.color.tile_safe).takeIf { look.world == null }
        ?: look.tone(StudioTone.CYAN)
    private var lock = 0f

    override fun onSize() {
        val tall = minOf(h * 0.62f, w * 0.62f)
        val wide = tall * 0.74f
        card.set(-wide / 2, -tall / 2, wide / 2, tall / 2)
        left.set(card.left, card.top, card.right, card.bottom)
        right.set(card.left, card.top, card.right, card.bottom)
        ink.color = look.tone(StudioTone.BLUE).at(0.4f)
        door.set(0f, 0f, w, h)
        pane.shader = LinearGradient(
            door.left, door.top, door.right, door.bottom,
            intArrayOf(safe.light.withAlpha(0.34f), safe.deep.withAlpha(0.50f), 0xB80B1B3A.toInt()), null, Shader.TileMode.CLAMP
        )
        paneRim.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(0x00FFFFFF, 0x80FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        lock = minOf(h * 0.20f, w * 0.22f)
        body.shader = LinearGradient(0f, -lock * 0.12f, 0f, lock * 0.62f, Color.WHITE, 0xFFCFE3F5.toInt(), Shader.TileMode.CLAMP)
        hole.color = safe.deep
        bow.strokeWidth = lock * 0.135f
        bowPath.rewind()
        val half = lock * 0.29f
        bowPath.moveTo(-half, 0f)
        bowPath.lineTo(-half, -lock * 0.26f)
        bowPath.arcTo(-half, -lock * 0.26f - half, half, -lock * 0.26f + half, 180f, 180f, false)
        bowPath.lineTo(half, 0f)
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        val gather = softPhase(seconds, 0.55f, 0.45f)
        fun place(from: Float, turn: Float, delay: Float, content: Canvas.() -> Unit) = canvas.withSave {
            val rise = springAt(seconds - delay + 0.08f)
            translate(w / 2 + from * card.width() * mix(0.86f, 0.55f, gather), h / 2 + (1 - rise) * h * 0.5f)
            rotate(turn * mix(1f, 0.6f, gather))
            val size = mix(1f, 0.92f, gather)
            scale(size, size)
            drawRoundRect(card.left, card.top + 4 * dp, card.right, card.bottom + 6 * dp, RADIUS * dp, RADIUS * dp, shade)
            content()
        }
        place(-1f, -11f, 0f) { drawRoundRect(left.rect, RADIUS * dp, RADIUS * dp, left.paint) }
        place(1f, 11f, 0.08f) { drawRoundRect(right.rect, RADIUS * dp, RADIUS * dp, right.paint) }
        place(0f, 0f, 0.16f) { document() }

        val down = springAt(seconds - 0.72f, damping = 0.72f, speed = 10.5f)
        if (seconds <= 0.72f) return
        canvas.withSave {
            translate(0f, (down - 1) * h)
            // Its spring swings a little beyond the edge.
            drawRect(0f, -h * 0.2f, w, h, pane)
            if (down < 0.99f) drawLine(0f, h - dp, w, h - dp, paneRim)
            // On the lower edge of what it guards.
            translate(w / 2, h / 2 + card.height() * 0.40f)
            val snap = seconds - 1.42f
            val ring = phase(snap, 0f, 0.7f)
            if (ring > 0f && ring < 1f) {
                wave.alpha = (170 * (1 - ring)).toInt()
                wave.strokeWidth = lock * 0.07f * (1 - ring) + 1
                drawCircle(0f, 0f, lock * mix(0.7f, 1.7f, 1 - (1 - ring) * (1 - ring)), wave)
            }
            val closed = springAt(snap, damping = 0.55f, speed = 26f)
            withSave {
                translate(0f, -lock * (0.02f + 0.20f * (1 - closed)))
                rotate(-16f * (1 - closed), lock * 0.29f, 0f)
                drawPath(bowPath, bow)
            }
            drawRoundRect(-lock * 0.47f, -lock * 0.12f, lock * 0.47f, lock * 0.62f, lock * 0.17f, lock * 0.17f, body)
            drawCircle(0f, lock * 0.19f, lock * 0.095f, hole)
            drawRoundRect(-lock * 0.035f, lock * 0.19f, lock * 0.035f, lock * 0.40f, lock * 0.035f, lock * 0.035f, hole)
        }
    }

    private fun Canvas.document() {
        drawRoundRect(card, RADIUS * dp, RADIUS * dp, paper)
        val gap = card.height() / 9
        val inset = card.width() * 0.14f
        for (line in 0 until 6) {
            ink.alpha = if (line == 0) 255 else 70
            val top = card.top + gap * (1.3f + line * 1.12f)
            val end = card.right - inset - if (line == 0 || line == 5) card.width() * 0.30f else 0f
            drawRoundRect(card.left + inset, top, end, top + gap * 0.42f, gap * 0.2f, gap * 0.2f, ink)
        }
    }

    private companion object {
        const val RADIUS = 16f
    }
}
