/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.ui.Motion

/**
 * Ordo's folder sign on three panes of glass. [draw] shows it [seconds] after its pieces were let go: the panes come from three
 * sides, the folder rises, its lines run in and a light passes over it.
 */
internal class SignPainter(private val tones: List<KindTone>, private val fan: Float = 1f) {
    private class Pane(val x: Float, val y: Float, val turn: Float, val fromX: Float, val fromY: Float, val fromTurn: Float, val delay: Float)

    // Left, right, front; places in shares of the size.
    private val panes = listOf(
        Pane(-0.13f, -0.02f, -13f, -1.5f, -0.5f, -80f, 0.00f), Pane(0.13f, 0.02f, 12f, 1.5f, 0.2f, 75f, 0.10f),
        Pane(0f, 0f, 0f, 0.1f, 1.4f, 24f, 0.20f)
    )
    private val folder = PathParser.createPathFromPathData(FOLDER)
    private val folderPath = Path()
    private val matrix = Matrix()
    private val rect = RectF()
    private val faces = List(3) { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val amber = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF59E0B.toInt() }
    private val sweep = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var size = 0f

    /** [size] is the width of one pane. */
    fun setSize(size: Float) {
        if (size == this.size || size <= 0f) return
        this.size = size
        val half = size / 2
        rect.set(-half, -half, half, half)
        clip.rewind()
        clip.addRoundRect(rect, size * RADIUS, size * RADIUS, Path.Direction.CW)
        faces.forEachIndexed { index, paint ->
            val share = if (index == 2) 0.94f else 0.72f
            paint.shader = LinearGradient(
                -half * 0.6f, -half, half * 0.6f, half, tones[index].light.withAlpha(share), tones[index].deep.withAlpha(share),
                Shader.TileMode.CLAMP
            )
        }
        shine.shader = RadialGradient(
            -half * 0.3f, -half, size * 0.9f, 0x59FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        rim.strokeWidth = size * 0.009f
        rim.shader = LinearGradient(0f, -half, 0f, half, 0x73FFFFFF, 0x0DFFFFFF, Shader.TileMode.CLAMP)
        // The folder of the launcher icon: 57 of its 108 units wide, around 54.5.
        matrix.setTranslate(-54.5f, -54.5f)
        matrix.postScale(size * 0.60f / 57f, size * 0.60f / 57f)
        folder.transform(matrix, folderPath)
        white.shader = LinearGradient(0f, -size * 0.24f, 0f, size * 0.24f, Color.WHITE, 0xFFDDE8FF.toInt(), Shader.TileMode.CLAMP)
        shadow.color = ColorUtils.blendARGB(tones[2].deep, Color.BLACK, 0.5f).withAlpha(0.35f)
        sweep.shader = LinearGradient(
            -size * 0.18f, 0f, size * 0.18f, size * 0.10f, intArrayOf(0x00FFFFFF, 0x73FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP
        )
    }

    fun draw(canvas: Canvas, x: Float, y: Float, seconds: Float) {
        if (size <= 0f) return
        canvas.save()
        canvas.translate(x, y)
        panes.forEachIndexed { index, pane ->
            val way = springAt(seconds - pane.delay)
            val seen = phase(seconds, pane.delay, 0.22f)
            if (seen <= 0f) return@forEachIndexed
            canvas.save()
            canvas.translate(mix(pane.fromX, pane.x * fan, way) * size, mix(pane.fromY, pane.y * fan, way) * size)
            canvas.rotate(mix(pane.fromTurn, pane.turn * fan, way))
            faces[index].alpha = (255 * seen).toInt()
            shine.alpha = (255 * seen).toInt()
            rim.alpha = (255 * seen).toInt()
            canvas.drawRoundRect(rect, size * RADIUS, size * RADIUS, faces[index])
            canvas.drawRoundRect(rect, size * RADIUS, size * RADIUS, shine)
            canvas.drawRoundRect(rect, size * RADIUS, size * RADIUS, rim)
            if (index == 2) drawFolder(canvas, seconds)
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawFolder(canvas: Canvas, seconds: Float) {
        val scale = springAt(seconds - 0.42f)
        if (scale > 0f) {
            canvas.save()
            canvas.scale(scale, scale)
            canvas.translate(0f, size * 0.022f)
            canvas.drawPath(folderPath, shadow)
            canvas.translate(0f, -size * 0.022f)
            canvas.drawPath(folderPath, white)
            val unit = size * 0.60f / 57f
            for (line in LINES.indices) {
                val length = LINES[line] * springAt(seconds - 0.62f - line * 0.09f, damping = 0.75f) * unit
                val top = (47f + 9f * line - 54.5f) * unit
                if (length > 0f) canvas.drawRoundRect(-21.5f * unit, top, -21.5f * unit + length, top + 5 * unit, 2.5f * unit, 2.5f * unit, amber)
            }
            canvas.restore()
        }
        val light = phase(seconds, 1.0f, 0.6f)
        if (light > 0f && light < 1f) {
            canvas.save()
            canvas.clipPath(clip)
            canvas.translate(mix(-0.8f, 0.8f, light) * size, 0f)
            canvas.drawRect(-size * 0.3f, -size, size * 0.3f, size, sweep)
            canvas.restore()
        }
    }

    companion object {
        /** From here on every piece is in its place. */
        const val DONE = 2.1f
        private const val RADIUS = 0.27f
        private val LINES = floatArrayOf(15f, 26f, 38f)
        private const val FOLDER = "M33,33h15l7,8h21a7,7 0,0 1,7 7v21a7,7 0,0 1,-7 7H33a7,7 0,0 1,-7 -7V40a7,7 0,0 1,7 -7Z"
    }
}

/** Photos, songs, films and papers fly in from everywhere and lie down in rows; the middle stays free for the sign. */
internal class MosaicPainter(private val context: Context, private val look: TourLook) {
    private class Tile(val scenery: Scenery?, val kind: Kind?, @DrawableRes val icon: Int = 0) {
        val rect = RectF()
        var paint: Paint? = null
        var drawable: Drawable? = null
    }

    private val tiles = listOf(
        Tile(Scenery.EVENING, null), Tile(null, Kind.AUDIO, R.drawable.audio_icon_white_24dp), Tile(Scenery.MORNING, null),
        Tile(null, Kind.DOCUMENT, R.drawable.document_icon_white_24dp), Tile(null, null), Tile(null, Kind.VIDEO, R.drawable.video_icon_white_24dp),
        Tile(Scenery.LAKE, null), Tile(null, Kind.ARCHIVE, R.drawable.archive_icon_white_24dp), Tile(Scenery.NIGHT, null)
    )
    private val random = Random(3)
    private val turns = FloatArray(9) { (random.nextFloat() - 0.5f) * 110 }
    private val matrix = Matrix()

    /** The width of one tile. */
    var cell = 0f
        private set

    fun setSize(side: Float) {
        val size = side / (3 + 2 * GAP)
        if (size == cell || size <= 0f) return
        cell = size
        val radius = cell * RADIUS
        for (tile in tiles) {
            tile.rect.set(-cell / 2, -cell / 2, cell / 2, cell / 2)
            tile.scenery?.let { scenery ->
                val bitmap = scenery.paint((cell * 0.8f).toInt(), (cell * 0.8f).toInt())
                tile.paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                        matrix.setScale(cell / bitmap.width, cell / bitmap.height)
                        matrix.postTranslate(-cell / 2, -cell / 2)
                        setLocalMatrix(matrix)
                    }
                }
            }
            tile.kind?.let { kind ->
                val half = (cell / 2).toInt()
                tile.drawable = KindTileDrawable(kind.tone(context, look.world), AppCompatResources.getDrawable(context, tile.icon), radius)
                    .apply { setBounds(-half, -half, half, half) }
            }
        }
    }

    fun draw(canvas: Canvas, x: Float, y: Float, seconds: Float) {
        for (index in tiles.indices) {
            val tile = tiles[index]
            if (index == 4) continue
            val column = index % 3 - 1
            val row = index / 3 - 1
            // From outside inwards, one after the other.
            val delay = 0.05f * ((index * 5) % 9)
            val way = springAt(seconds - delay, damping = 0.74f, speed = 9.5f)
            val seen = phase(seconds, delay, 0.12f)
            if (seen <= 0f) continue
            canvas.save()
            val step = cell * (1 + GAP) * mix(2.6f, 1f, way)
            canvas.translate(x + column * step, y + row * step)
            canvas.rotate(turns[index] * (1 - way))
            tile.paint?.let { canvas.drawRoundRect(tile.rect, cell * RADIUS, cell * RADIUS, it) }
            tile.drawable?.draw(canvas)
            canvas.restore()
        }
    }

    private companion object {
        const val GAP = 0.09f
        const val RADIUS = 0.20f
    }
}

/** What flies apart when everything is ready: dots, small cards and sparks in the colours of the look, and a ring. */
internal class BurstPainter(private val tones: List<KindTone>, seed: Int = 7) {
    private val random = Random(seed)
    private val angle = FloatArray(COUNT) { ((it + random.nextFloat() * 0.8f) / COUNT) * 2 * PI.toFloat() }
    private val reach = FloatArray(COUNT) { 0.75f + 0.75f * random.nextFloat() }
    private val scale = FloatArray(COUNT) { 0.6f + 0.8f * random.nextFloat() }
    private val spin = FloatArray(COUNT) { (random.nextFloat() - 0.5f) * 540 }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = tones[1].light }

    /** Around [x], [y]; [size] is the width of the sign they come from. */
    fun draw(canvas: Canvas, x: Float, y: Float, size: Float, seconds: Float) {
        val time = seconds / LENGTH
        if (time <= 0f || time >= 1f) return
        // Fast at first, then the air slows them down.
        val way = 1 - (1 - time) * (1 - time) * (1 - time)
        val seen = 1 - phase(time, 0.55f, 0.45f)
        ring.strokeWidth = size * 0.05f * (1 - time)
        ring.alpha = (200 * (1 - time) * (1 - time)).toInt()
        canvas.drawCircle(x, y, size * (0.5f + 1.1f * way), ring)
        val unit = size * 0.045f
        for (i in 0 until COUNT) {
            val far = size * (0.45f + reach[i] * way)
            canvas.save()
            canvas.translate(x + cos(angle[i]) * far, y + sin(angle[i]) * far + size * 0.35f * time * time)
            canvas.rotate(if (i % 3 == 2) Math.toDegrees(angle[i].toDouble()).toFloat() else spin[i] * way)
            paint.color = if (i % 7 == 0) 0xFFF59E0B.toInt() else tones[i % tones.size].at(0.3f)
            paint.alpha = (255 * seen).toInt()
            val s = unit * scale[i]
            when (i % 3) {
                0 -> canvas.drawCircle(0f, 0f, s, paint)
                1 -> canvas.drawRoundRect(-s * 1.1f, -s * 1.4f, s * 1.1f, s * 1.4f, s * 0.5f, s * 0.5f, paint)
                else -> canvas.drawRoundRect(-s * 2.2f, -s * 0.35f, s * 2.2f, s * 0.35f, s * 0.35f, s * 0.35f, paint)
            }
            canvas.restore()
        }
    }

    companion object {
        const val LENGTH = 1.25f
        private const val COUNT = 42
    }
}

/** The picture of the first step, the sign amid its files, and of the last one, where [burst] sends sparks from the sign alone. */
class TourSignView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private var sign = SignPainter(tones(TourLook.current))
    private var mosaic: MosaicPainter? = null
    private var sparks = BurstPainter(tones(TourLook.current))
    private var startsAt = 0f
    private var seconds = SignPainter.DONE
    private var animator: ValueAnimator? = null

    var burst = false

    private fun tones(look: TourLook) = listOf(StudioTone.VIOLET, StudioTone.CYAN, StudioTone.BLUE).map { look.tone(it) }

    internal fun setLook(look: TourLook) {
        sign = SignPainter(tones(look), if (burst) 1f else 0.45f)
        mosaic = if (burst) null else MosaicPainter(context, look)
        sparks = BurstPainter(tones(look))
        updateSize()
        invalidate()
    }

    /** Lets the pieces go; on the last step they are together already and only the burst runs. */
    fun play() {
        animator?.cancel()
        if (!Motion.any) {
            seconds = SignPainter.DONE + BurstPainter.LENGTH
            invalidate()
            return
        }
        startsAt = if (burst) 0.3f else 0f
        seconds = startsAt
        // Then it hovers, which is decoration.
        val length = if (burst && Motion.full) 60_000L else 3_000L
        animator = ValueAnimator.ofFloat(startsAt, startsAt + length / 1000f).apply {
            duration = length
            interpolator = LinearInterpolator()
            addUpdateListener { seconds = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** The picture of one moment, for a still screen. */
    internal fun showAt(seconds: Float) {
        animator?.cancel()
        this.seconds = seconds
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) suggestedMinimumHeight
        else MeasureSpec.getSize(heightMeasureSpec)
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = updateSize()

    private fun signSize() = mosaic?.let { it.cell * 1.06f } ?: minOf(width * 0.50f, height * 0.50f, 233 * resources.displayMetrics.density)

    private fun updateSize() {
        mosaic?.setSize(minOf(width.toFloat(), height * 0.98f, 480 * resources.displayMetrics.density))
        sign.setSize(signSize())
    }

    override fun onDraw(canvas: Canvas) {
        val hover = if (burst && Motion.full && seconds > SignPainter.DONE) {
            sin((seconds - SignPainter.DONE) * 1.6f) * 4 * resources.displayMetrics.density
        } else {
            0f
        }
        val x = width / 2f
        val y = height * 0.5f + hover
        if (burst) sparks.draw(canvas, x, y, signSize(), seconds - 0.75f)
        mosaic?.draw(canvas, x, y, seconds)
        // The sign last: the place in the middle is its own.
        sign.draw(canvas, x, y, if (burst) seconds else seconds - 0.25f)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            animator?.cancel()
            seconds = maxOf(seconds, SignPainter.DONE)
        }
    }
}
