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
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.PathParser
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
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

    protected fun orb(tone: StudioTone, @DrawableRes icon: Int, glow: Boolean = true) =
        OrbDrawable(context, look.tone(tone), icon(icon), glow)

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

/** A flat photo turns vivid along a light that glides over it, and the editor's tools light up one after another. */
private class PictureScene(context: Context, look: TourLook, album: SceneryAlbum) : StageScene(context, look) {
    private val photo = Photo(album, Scenery.EVENING)
    private val flat = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val beam = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 2.5f * dp }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val arrow = icon(R.drawable.image_editor_compare_icon_24dp).apply { setTint(0xFF1E293B.toInt()) }
    private val orbs = listOf(
        orb(StudioTone.GOLD, R.drawable.image_editor_auto_icon_24dp, glow = false), orb(StudioTone.PINK, R.drawable.palette_icon_white_24dp, glow = false),
        orb(StudioTone.CYAN, R.drawable.image_editor_looks_icon_24dp, glow = false), orb(StudioTone.VIOLET, R.drawable.image_editor_ai_icon_24dp, glow = false)
    )
    private val radius = 26 * dp
    private var orbSize = 0f

    override fun onSize() {
        orbSize = minOf(58 * dp, w * 0.17f, h * 0.24f)
        val inset = minOf(16 * dp, w * 0.05f)
        photo.set(inset, inset, w - inset, h - inset - orbSize * 0.42f)
        flat.shader = photo.paint.shader
        // Little colour and little contrast, as an old phone would take it.
        flat.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply {
            setSaturation(0.22f)
            postConcat(ColorMatrix(floatArrayOf(
                0.62f, 0f, 0f, 0f, 52f, 0f, 0.62f, 0f, 0f, 54f, 0f, 0f, 0.62f, 0f, 58f, 0f, 0f, 0f, 1f, 0f
            )))
        })
        photo.paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.18f) })
        beam.shader = LinearGradient(
            -46 * dp, 0f, 46 * dp, 0f, intArrayOf(0x00FFFFFF, 0x66FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        val rect = photo.rect
        // Rests before the edge, so that before and after stay side by side.
        val x = rect.left + rect.width() * mix(0.06f, 0.70f, softPhase(seconds, 0.25f, 1.35f))
        canvas.drawRoundRect(rect, radius, radius, flat)
        canvas.withSave {
            clipRect(rect.left, rect.top, x, rect.bottom)
            drawRoundRect(rect, radius, radius, photo.paint)
        }
        canvas.withSave {
            clipRect(rect)
            translate(x, 0f)
            beam.alpha = (255 * (1 - 0.55f * phase(seconds, 1.5f, 0.4f))).toInt()
            drawRect(-46 * dp, rect.top, 46 * dp, rect.bottom, beam)
            drawLine(0f, rect.top, 0f, rect.bottom, line)
        }
        canvas.drawCircle(x, rect.centerY(), 17 * dp, knob)
        arrow.draw(canvas, x, rect.centerY(), 20 * dp, 1f)
        val step = orbSize * 1.24f
        orbs.forEachIndexed { index, orb ->
            orb.draw(canvas, w / 2 + (index - 1.5f) * step, rect.bottom, orbSize, springAt(seconds - 0.5f - 0.24f * index))
        }
    }
}

/** A cover that glows and bars that dance to it. */
private class MusicScene(context: Context, look: TourLook, album: SceneryAlbum) : StageScene(context, look) {
    private val photo = Photo(album, Scenery.LAKE)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bars = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp }
    private val play = orb(StudioTone.ORANGE, R.drawable.play_icon_24dp, glow = false)
    private val warm = look.tone(StudioTone.ORANGE)
    private val rose = look.tone(StudioTone.PINK)
    private var side = 0f
    private var middle = 0f
    private var floor = 0f
    private var tall = 0f

    override fun onSize() {
        side = minOf(h * 0.54f, w * 0.60f)
        val top = h * 0.09f
        middle = top + side / 2
        photo.set(-side / 2, -side / 2, side / 2, side / 2)
        halo.shader = RadialGradient(
            0f, 0f, side * 1.05f, intArrayOf(warm.light.withAlpha(0.62f), rose.light.withAlpha(0.26f), rose.light.withAlpha(0f)),
            floatArrayOf(0.35f, 0.65f, 1f), Shader.TileMode.CLAMP
        )
        rim.shader = LinearGradient(0f, -side / 2, 0f, side / 2, 0x99FFFFFF.toInt(), 0x1AFFFFFF, Shader.TileMode.CLAMP)
        floor = (h + top + side) / 2 + 3 * dp
        tall = (h - top - side) * 0.70f
        bars.shader = LinearGradient(w * 0.1f, 0f, w * 0.9f, 0f, warm.at(0.25f), rose.at(0.25f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        val beat = abs(sin(seconds * PI.toFloat() * 1.9f))
        val rise = springAt(seconds + 0.12f)
        canvas.withSave {
            translate(w / 2, middle)
            scale(mix(0.8f, 1f, rise), mix(0.8f, 1f, rise))
            withSave {
                val swell = 0.92f + 0.12f * beat
                scale(swell, swell)
                drawCircle(0f, 0f, side * 1.05f, halo)
            }
            drawRoundRect(photo.rect, side * 0.13f, side * 0.13f, photo.paint)
            drawRoundRect(photo.rect, side * 0.13f, side * 0.13f, rim)
        }
        play.draw(canvas, w / 2 + side * 0.44f, middle + side * 0.42f, minOf(76 * dp, side * 0.42f), springAt(seconds - 0.25f))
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

/** A sentence is being typed, then the songs fly into their folder and a tick confirms it. */
private class CommandScene(context: Context, look: TourLook) : StageScene(context, look) {
    private val field = GlassDrawable(context, 21 * dp)
    private val wand = orb(StudioTone.VIOLET, R.drawable.assistant_icon_white_24dp, glow = false)
    private val tick = orb(StudioTone.GREEN, R.drawable.check_icon_white_24dp, glow = false)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
        // Grows with the font size as long as the sentence still fits the stage.
        textSize = minOf(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f, context.resources.displayMetrics), 22 * dp)
    }
    private val caret = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.tone(StudioTone.VIOLET).at(0.3f) }
    private val sentence = context.getString(R.string.onboarding_ai_example)
    private var layout: StaticLayout? = null
    private var textX = 0f
    private var textY = 0f
    private val song = look.tone(StudioTone.ORANGE).let { KindTileDrawable(it, icon(R.drawable.audio_icon_white_24dp)) }
    private val blue = look.tone(StudioTone.BLUE)
    private val folder = PathParser.createPathFromPathData(FOLDER)
    private val front = PathParser.createPathFromPathData(FRONT)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 0.6f }
    private val note = icon(R.drawable.audio_icon_white_24dp).apply { setTint(Color.WHITE) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var unit = 0f
    private var folderX = 0f
    private var folderY = 0f
    private var songSize = 0f

    override fun onSize() {
        val inset = minOf(16 * dp, w * 0.05f)
        val orb = 38 * dp
        textX = inset + 13 * dp + orb + 10 * dp
        val room = (w - inset - 13 * dp - textX).toInt().coerceAtLeast(1)
        @Suppress("DEPRECATION")
        val lines = StaticLayout(sentence, text, room, Layout.Alignment.ALIGN_NORMAL, 1.08f, 0f, false)
        layout = lines
        val fieldHeight = maxOf(orb, lines.height.toFloat()) + 24 * dp
        field.setBounds(inset.toInt(), inset.toInt(), (w - inset).toInt(), (inset + fieldHeight).toInt())
        textY = inset + (fieldHeight - lines.height) / 2
        val top = inset + fieldHeight
        // The folder takes what is left under the sentence.
        unit = minOf((h - top) * 0.62f / 46f, w * 0.40f / 57f)
        folderX = w * 0.64f
        folderY = top + (h - top) * 0.52f
        songSize = unit * 21
        back.shader = LinearGradient(0f, -22f, 0f, 22f, blue.at(0.35f), blue.deep, Shader.TileMode.CLAMP)
        face.shader = LinearGradient(0f, -12f, 0f, 22f, blue.light, blue.at(0.8f), Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(0f, -12f, 0f, 22f, 0xB3FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        glow.shader = RadialGradient(0f, 0f, 52f, blue.light.withAlpha(0.42f), blue.light.withAlpha(0f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas, seconds: Float) {
        field.draw(canvas)
        val bounds = field.bounds
        wand.draw(canvas, bounds.left + 13 * dp + 19 * dp, bounds.exactCenterY(), 38 * dp, 1f)
        type(canvas, seconds)

        canvas.withSave {
            // Every song that arrives gives the folder a small push.
            var push = 0f
            for (index in 0 until SONGS) push += bump(seconds - arrival(index))
            translate(folderX, folderY)
            scale(unit * (1 + 0.06f * push), unit * (1 + 0.06f * push))
            drawCircle(0f, 0f, 52f, glow)
            drawPath(folder, back)
        }
        for (index in SONGS - 1 downTo 0) fly(canvas, seconds, index)
        canvas.withSave {
            translate(folderX, folderY)
            scale(unit, unit)
            // The front leans open while songs come in.
            val open = softPhase(seconds, 0.95f, 0.2f) - softPhase(seconds, 1.95f, 0.2f)
            translate(0f, 21.5f)
            scale(1f, 1 - 0.16f * open)
            translate(0f, -21.5f)
            drawPath(front, face)
            drawPath(front, rim)
        }
        note.draw(canvas, folderX, folderY + unit * 5.5f, unit * 17, 1f)
        tick.draw(canvas, folderX + unit * 27, folderY + unit * 19, unit * 27, springAt(seconds - 2.0f))
    }

    private fun type(canvas: Canvas, seconds: Float) {
        val layout = layout ?: return
        val typed = (sentence.length * phase(seconds, 0.05f, 0.95f)).toInt()
        canvas.withSave {
            translate(textX, textY)
            // Whole lines above, then the current line up to the caret: no new layout for every letter.
            val line = layout.getLineForOffset(typed)
            val x = layout.getPrimaryHorizontal(typed)
            val rtl = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
            if (line > 0) withSave {
                clipRect(0f, 0f, layout.width.toFloat(), layout.getLineTop(line).toFloat())
                layout.draw(this)
            }
            withSave {
                clipRect(
                    if (rtl) x else 0f, layout.getLineTop(line).toFloat(), if (rtl) layout.width.toFloat() else x,
                    layout.getLineBottom(line).toFloat()
                )
                layout.draw(this)
            }
            if (typed < sentence.length) {
                drawRoundRect(x + dp, layout.getLineTop(line) + 2 * dp, x + 3.5f * dp, layout.getLineBottom(line) - 2 * dp, dp, dp, caret)
            }
        }
    }

    private fun arrival(index: Int) = 1.35f + index * 0.14f

    private fun bump(after: Float): Float = if (after <= 0f || after >= 0.22f) 0f else sin(after / 0.22f * PI.toFloat())

    private fun fly(canvas: Canvas, seconds: Float, index: Int) {
        val way = softPhase(seconds, arrival(index) - 0.42f, 0.42f)
        if (way >= 1f) return
        val fromX = w * (0.10f + 0.095f * (index % 3))
        val fromY = folderY + unit * (-13 + 11.5f * index)
        // An arc: up first, then down into the opening.
        val x = mix(fromX, folderX, way)
        val y = mix(fromY, folderY - unit * 8, way) - sin(way * PI.toFloat()) * unit * 17
        canvas.withSave {
            // Behind the front, and never below the folder's bottom.
            rotate(mix(-10f + 9 * index, 8f, way), x, y)
            song.draw(this, x, y, songSize, springAt(seconds - 0.12f * index + 0.1f) * (1 - 0.30f * way))
        }
    }

    private companion object {
        const val SONGS = 4
        // Ordo's folder around 0,0: 57 wide, 43 high; the front is its lower part.
        const val FOLDER = "M-21.5,-21.5h15l7,8h21a7,7 0,0 1,7 7v21a7,7 0,0 1,-7 7h-43a7,7 0,0 1,-7 -7v-29a7,7 0,0 1,7 -7Z"
        const val FRONT = "M-22.5,-9.5h45a6,6 0,0 1,6 6.6l-1.6,18.2a7,7 0,0 1,-7 6.2h-39.8a7,7 0,0 1,-7 -6.2l-1.6,-18.2a6,6 0,0 1,6 -6.6Z"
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
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFFE2E8F0.toInt() }
    private val bowPath = Path()
    private val hole = Paint(Paint.ANTI_ALIAS_FLAG)
    private val safe = KindTone.of(context, R.color.tile_safe_light, R.color.tile_safe).takeIf { look.world == null }
        ?: look.tone(StudioTone.CYAN)
    private var lock = 0f

    override fun onSize() {
        val tall = minOf(h * 0.60f, w * 0.52f)
        val wide = tall * 0.74f
        card.set(-wide / 2, -tall / 2, wide / 2, tall / 2)
        left.set(card.left, card.top, card.right, card.bottom)
        right.set(card.left, card.top, card.right, card.bottom)
        ink.color = look.tone(StudioTone.BLUE).at(0.4f)
        val inset = minOf(16 * dp, w * 0.05f)
        door.set(inset, inset, w - inset, h - inset)
        pane.shader = LinearGradient(
            door.left, door.top, door.right, door.bottom,
            intArrayOf(safe.light.withAlpha(0.80f), safe.deep.withAlpha(0.90f), 0xF20B1B3A.toInt()), null, Shader.TileMode.CLAMP
        )
        paneRim.shader = LinearGradient(0f, door.top, 0f, door.bottom, 0xB3FFFFFF.toInt(), 0x1AFFFFFF, Shader.TileMode.CLAMP)
        lock = minOf(h * 0.30f, w * 0.27f)
        halo.shader = RadialGradient(0f, 0f, lock * 1.5f, 0x4DFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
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
            translate(0f, (down - 1) * (door.height() + 2 * door.top))
            drawRoundRect(door, 24 * dp, 24 * dp, pane)
            drawRoundRect(door, 24 * dp, 24 * dp, paneRim)
            translate(w / 2, h / 2)
            drawCircle(0f, 0f, lock * 1.5f, halo)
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
