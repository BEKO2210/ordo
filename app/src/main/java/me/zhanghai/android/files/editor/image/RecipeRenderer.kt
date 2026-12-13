/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class ImageSize(val width: Int, val height: Int)

fun interface PixelTileSink {
    fun write(y: Int, height: Int, linearRgba: FloatArray)
}

interface LinearPixelSource {
    val size: ImageSize
    fun read(x: Int, y: Int, destination: FloatArray)
}

/** Deterministic CPU renderer. It evaluates and writes bands without allocating intermediate full images. */
object RecipeRenderer {
    fun render(
        input: PixelBuffer,
        recipe: EditRecipe,
        requestedSize: ImageSize? = null,
        tileHeight: Int = 64,
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {}
    ): PixelBuffer {
        val source = object : LinearPixelSource {
            override val size = ImageSize(input.width, input.height)
            override fun read(x: Int, y: Int, destination: FloatArray) = input.copyPixel(x, y, destination)
        }
        val dimensions = outputSize(source.size, recipe, requestedSize)
        val output = FloatArray(dimensions.width * dimensions.height * 4)
        renderTo(source, recipe, requestedSize, tileHeight, lutResolver = lutResolver,
            onMissingLut = onMissingLut) { y, height, pixels ->
            pixels.copyInto(output, y * dimensions.width * 4, 0, height * dimensions.width * 4)
        }
        return PixelBuffer(dimensions.width, dimensions.height, output)
    }

    fun renderTo(
        source: LinearPixelSource,
        recipe: EditRecipe,
        requestedSize: ImageSize? = null,
        tileHeight: Int = 64,
        shouldCancel: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {},
        lutResolver: LutResolver? = null,
        onMissingLut: (String) -> Unit = {},
        sink: PixelTileSink
    ) {
        require(tileHeight > 0)
        var node: Node = SourceNode(source)
        recipe.operations.forEach { node = node.then(it, lutResolver, onMissingLut) }
        requestedSize?.takeIf { it != node.size }?.let { node = ResizeNode(node, it) }
        val pixel = FloatArray(4)
        var top = 0
        while (top < node.size.height) {
            if (shouldCancel()) throw java.util.concurrent.CancellationException("Image render cancelled")
            val rows = minOf(tileHeight, node.size.height - top)
            val tile = FloatArray(node.size.width * rows * 4)
            for (row in 0 until rows) for (x in 0 until node.size.width) {
                node.read(x.toDouble(), (top + row).toDouble(), pixel)
                pixel.copyInto(tile, (row * node.size.width + x) * 4)
            }
            sink.write(top, rows, tile)
            top += rows
            onProgress(top.toFloat() / node.size.height)
        }
    }

    fun outputSize(inputSize: ImageSize, recipe: EditRecipe, requestedSize: ImageSize? = null): ImageSize {
        requestedSize?.let { require(it.width.toLong() * it.height <= MAX_RENDER_PIXELS) { "Requested size too large" } }
        val blank = object : LinearPixelSource { override val size = inputSize; override fun read(x: Int, y: Int, destination: FloatArray) = destination.fill(0f) }
        var node: Node = SourceNode(blank)
        recipe.operations.filter { it is CropOperation || it is RotateOperation || it is FlipOperation }
            .forEach { node = node.then(it) }
        return requestedSize ?: node.size
    }

    /** Stable representation useful for caches and deterministic JVM tests. */
    fun deterministicBytes(buffer: PixelBuffer): ByteArray = ByteBuffer.allocate(8 + buffer.pixels.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(buffer.width); putInt(buffer.height); buffer.pixels.forEach(::putFloat)
    }.array()
}

private interface Node {
    val size: ImageSize
    fun read(x: Double, y: Double, destination: FloatArray)
}

private class SourceNode(private val source: LinearPixelSource) : Node {
    override val size = source.size
    override fun read(x: Double, y: Double, destination: FloatArray) {
        if (x < 0.0 || y < 0.0 || x >= size.width || y >= size.height) { destination.fill(0f); return }
        val ix = x.toInt(); val iy = y.toInt()
        if (ix in 0 until size.width && iy in 0 until size.height) source.read(ix, iy, destination) else destination.fill(0f)
    }
}

private fun Node.then(
    operation: EditOperation,
    lutResolver: LutResolver? = null,
    onMissingLut: (String) -> Unit = {}
): Node = when (operation) {
    is CropOperation -> CropNode(this, operation)
    is FlipOperation -> FlipNode(this, operation)
    is RotateOperation -> {
        var node = this
        repeat(((operation.quarterTurns % 4) + 4) % 4) { node = QuarterRotateNode(node) }
        if (abs(operation.angleDegrees % 360f) > 0.000001f) FreeRotateNode(node, operation.angleDegrees, operation.cropToFit) else node
    }
    is LocalAdjustmentOperation -> LocalAdjustmentNode(this, operation, lutResolver, onMissingLut)
    is HealOperation -> HealNode(this, operation)
    is UnknownOperation -> this
    else -> ColorNode(this, operation, lutResolver, onMissingLut)
}

private class HealNode(private val previous: Node, operation: HealOperation) : Node {
    override val size = previous.size
    private val sourcePixel = FloatArray(4)
    private val healedPixel = FloatArray(4)
    private val strokeGridLongSide = max(
        MIN_HEAL_GRID_LONG_SIDE,
        (MAX_HEAL_GRID_LONG_SIDE / sqrt(operation.strokes.size.coerceAtLeast(1).toDouble())).toInt()
    )
    private val bounds = operation.strokes.map(::strokeBounds)
    private val strokes = operation.strokes.mapIndexed { index, stroke ->
        val mask = BrushMask(listOf(stroke)).prepare(size.width, size.height, strokeGridLongSide)
        val match = findMatch(index, bounds[index], mask)
        PreparedHealStroke(mask, match.dx, match.dy, match.shift)
    }

    override fun read(x: Double, y: Double, destination: FloatArray) {
        previous.read(x, y, sourcePixel)
        sourcePixel.copyInto(destination)
        strokes.forEachIndexed { index, stroke ->
            // Most pixels lie outside every stroke; skip the mask lookup there.
            val bound = bounds[index]
            if (x < bound.left || x > bound.right + 1 || y < bound.top || y > bound.bottom + 1) return@forEachIndexed
            val coverage = stroke.mask.valueAtNormalized(
                ((x + .5) / size.width).toFloat(), ((y + .5) / size.height).toFloat()
            )
            if (coverage <= 0f) return@forEachIndexed
            previous.read(x + stroke.dx, y + stroke.dy, healedPixel)
            for (channel in 0..2) {
                val value = healedPixel[channel] + stroke.shift[channel]
                destination[channel] += (value - destination[channel]) * coverage
            }
        }
        destination[3] = sourcePixel[3]
    }

    private fun findMatch(index: Int, target: StrokeBounds, mask: PreparedMask): HealMatch {
        var best: HealMatch? = null
        for (distanceMultiplier in HEAL_DISTANCE_MULTIPLIERS) {
            val distance = max(target.width, target.height) * distanceMultiplier
            for (direction in 0 until HEAL_DIRECTIONS) {
                val angle = 2.0 * Math.PI * direction / HEAL_DIRECTIONS
                val dx = (cos(angle) * distance).roundToInt()
                val dy = (sin(angle) * distance).roundToInt()
                if (dx == 0 && dy == 0 || !sourceFits(target, dx, dy) ||
                    bounds.indices.any { it != index && bounds[it].intersects(target, dx, dy) } ||
                    bounds[index].intersects(target, dx, dy)) continue
                val candidate = scoreCandidate(target, mask, dx, dy) ?: continue
                if (best == null || candidate.score < best.score) best = candidate
            }
        }
        return best ?: HealMatch(0, 0, FloatArray(3), Double.POSITIVE_INFINITY)
    }

    private fun scoreCandidate(target: StrokeBounds, mask: PreparedMask, dx: Int, dy: Int): HealMatch? {
        val targetPixel = FloatArray(4)
        val candidatePixel = FloatArray(4)
        val shift = DoubleArray(3)
        var score = 0.0
        var count = 0
        val step = max(1, ((2 * target.width + 2 * target.height) / MAX_HEAL_BORDER_SAMPLES))
        fun sample(x: Int, y: Int) {
            if (count >= MAX_HEAL_BORDER_SAMPLES || x !in 0 until size.width || y !in 0 until size.height) return
            if (mask.valueAt(x, y) > HEAL_BORDER_COVERAGE_LIMIT) return
            previous.read(x.toDouble(), y.toDouble(), targetPixel)
            previous.read((x + dx).toDouble(), (y + dy).toDouble(), candidatePixel)
            for (channel in 0..2) {
                val difference = targetPixel[channel] - candidatePixel[channel]
                score += difference * difference
                shift[channel] += difference
            }
            count++
        }
        var x = target.left
        while (x <= target.right) {
            sample(x, target.top); sample(x, target.bottom); x += step
        }
        var y = target.top + step
        while (y < target.bottom) {
            sample(target.left, y); sample(target.right, y); y += step
        }
        if (count == 0) return null
        return HealMatch(dx, dy, FloatArray(3) { (shift[it] / count).toFloat() }, score)
    }

    private fun strokeBounds(stroke: BrushStroke): StrokeBounds {
        val radius = stroke.size * minOf(size.width, size.height) / 2f
        return StrokeBounds(
            (stroke.points.minOf { it.x } * size.width - radius).toInt().coerceAtLeast(0),
            (stroke.points.minOf { it.y } * size.height - radius).toInt().coerceAtLeast(0),
            (stroke.points.maxOf { it.x } * size.width + radius).toInt().coerceAtMost(size.width - 1),
            (stroke.points.maxOf { it.y } * size.height + radius).toInt().coerceAtMost(size.height - 1)
        )
    }

    private fun sourceFits(bounds: StrokeBounds, dx: Int, dy: Int) =
        bounds.left + dx >= 0 && bounds.top + dy >= 0 &&
            bounds.right + dx < size.width && bounds.bottom + dy < size.height

    private data class StrokeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left + 1
        val height get() = bottom - top + 1
        fun intersects(other: StrokeBounds, dx: Int, dy: Int): Boolean =
            other.left + dx <= right && other.right + dx >= left &&
                other.top + dy <= bottom && other.bottom + dy >= top
    }

    private data class HealMatch(val dx: Int, val dy: Int, val shift: FloatArray, val score: Double)
    private data class PreparedHealStroke(
        val mask: PreparedMask, val dx: Int, val dy: Int, val shift: FloatArray
    )

    private companion object {
        const val HEAL_DIRECTIONS = 24
        val HEAL_DISTANCE_MULTIPLIERS = floatArrayOf(1.25f, 1.75f, 2.25f)
        const val MAX_HEAL_BORDER_SAMPLES = 128
        const val HEAL_BORDER_COVERAGE_LIMIT = .1f
        const val MAX_HEAL_GRID_LONG_SIDE = 2048
        const val MIN_HEAL_GRID_LONG_SIDE = 128
    }
}

private class LocalAdjustmentNode(
    private val previous: Node,
    operation: LocalAdjustmentOperation,
    lutResolver: LutResolver?,
    onMissingLut: (String) -> Unit
) : Node {
    override val size = previous.size
    private val sourcePixel = FloatArray(4)
    private val first = FloatArray(4)
    private val second = FloatArray(4)
    private val mask = operation.mask.prepareCached(size.width, size.height)
    private val adjustments = operation.adjustments.map {
        it.preparePixelOperation(lutResolver, onMissingLut)
    }

    override fun read(x: Double, y: Double, destination: FloatArray) {
        previous.read(x, y, sourcePixel)
        var source = sourcePixel
        var adjusted = first
        adjustments.forEach { operation ->
            operation.apply(source, adjusted)
            source = adjusted.also { adjusted = if (adjusted === first) second else first }
        }
        val amount = mask.valueAtNormalized(
            ((x + .5) / size.width).toFloat(), ((y + .5) / size.height).toFloat()
        )
        for (channel in 0..2) destination[channel] =
            sourcePixel[channel] + (source[channel] - sourcePixel[channel]) * amount
        destination[3] = sourcePixel[3]
    }
}

private class CropNode(private val previous: Node, operation: CropOperation) : Node {
    private val x0 = (operation.left * previous.size.width).roundToInt().coerceIn(0, previous.size.width - 1)
    private val y0 = (operation.top * previous.size.height).roundToInt().coerceIn(0, previous.size.height - 1)
    private val x1 = (operation.right * previous.size.width).roundToInt().coerceIn(x0 + 1, previous.size.width)
    private val y1 = (operation.bottom * previous.size.height).roundToInt().coerceIn(y0 + 1, previous.size.height)
    override val size = ImageSize(x1 - x0, y1 - y0)
    override fun read(x: Double, y: Double, destination: FloatArray) = previous.read(x + x0, y + y0, destination)
}

private class FlipNode(private val previous: Node, private val operation: FlipOperation) : Node {
    override val size = previous.size
    override fun read(x: Double, y: Double, destination: FloatArray) = previous.read(if (operation.horizontal) size.width - 1 - x else x, if (operation.vertical) size.height - 1 - y else y, destination)
}

private class QuarterRotateNode(private val previous: Node) : Node {
    override val size = ImageSize(previous.size.height, previous.size.width)
    override fun read(x: Double, y: Double, destination: FloatArray) = previous.read(y, previous.size.height - 1 - x, destination)
}

private class FreeRotateNode(private val previous: Node, degrees: Float, cropToFit: Boolean) : Node {
    private val radians = Math.toRadians(degrees.toDouble())
    private val cosInverse = cos(-radians)
    private val sinInverse = sin(-radians)
    private val samples = Array(4) { FloatArray(4) }
    override val size: ImageSize
    init {
        val sine = abs(sin(radians)); val cosine = abs(cos(radians))
        val dimensions = if (cropToFit) inscribed(previous.size.width.toDouble(), previous.size.height.toDouble(), radians)
        else (previous.size.width * cosine + previous.size.height * sine) to (previous.size.width * sine + previous.size.height * cosine)
        require(dimensions.first * dimensions.second <= MAX_RENDER_PIXELS) { "Rotated picture too large" }
        size = ImageSize(max(1, floor(dimensions.first).toInt()), max(1, floor(dimensions.second).toInt()))
    }
    override fun read(x: Double, y: Double, destination: FloatArray) {
        val dx = x + 0.5 - size.width / 2.0; val dy = y + 0.5 - size.height / 2.0
        sampleBilinear(previous, dx * cosInverse - dy * sinInverse + previous.size.width / 2.0 - 0.5, dx * sinInverse + dy * cosInverse + previous.size.height / 2.0 - 0.5, destination, samples)
    }
}

private class ResizeNode(private val previous: Node, override val size: ImageSize) : Node {
    private val samples = Array(4) { FloatArray(4) }
    init { require(size.width > 0 && size.height > 0) }
    override fun read(x: Double, y: Double, destination: FloatArray) = sampleBilinear(previous, (x + 0.5) * previous.size.width / size.width - 0.5, (y + 0.5) * previous.size.height / size.height - 0.5, destination, samples)
}

private class ColorNode(
    private val previous: Node,
    operation: EditOperation,
    lutResolver: LutResolver?,
    onMissingLut: (String) -> Unit
) : Node {
    override val size = previous.size
    private val sourcePixel = FloatArray(4)
    private val preparedOperation = operation.preparePixelOperation(lutResolver, onMissingLut)
    override fun read(x: Double, y: Double, destination: FloatArray) {
        previous.read(x, y, sourcePixel)
        preparedOperation.apply(sourcePixel, destination)
    }
}

private fun sampleBilinear(node: Node, x: Double, y: Double, destination: FloatArray, samples: Array<FloatArray>) {
    val x0 = floor(x); val y0 = floor(y); val fx = (x - x0).toFloat(); val fy = (y - y0).toFloat()
    node.read(x0, y0, samples[0]); node.read(x0 + 1, y0, samples[1]); node.read(x0, y0 + 1, samples[2]); node.read(x0 + 1, y0 + 1, samples[3])
    for (channel in 0..3) destination[channel] = samples[0][channel] * (1-fx)*(1-fy) + samples[1][channel]*fx*(1-fy) + samples[2][channel]*(1-fx)*fy + samples[3][channel]*fx*fy
}

private fun inscribed(width: Double, height: Double, angle: Double): Pair<Double, Double> {
    val sin = abs(sin(angle)); val cos = abs(cos(angle))
    if (sin < 1e-12 || cos < 1e-12) return width to height
    val long = maxOf(width, height); val short = minOf(width, height)
    if (abs(cos * cos - sin * sin) < 1e-12 && abs(width - height) < 1e-12) return (short / sqrt(2.0)) to (short / sqrt(2.0))
    return if (short <= 2 * sin * cos * long) (0.5 * short / sin) to (0.5 * short / cos)
    else abs((width * cos - height * sin) / (cos*cos - sin*sin)) to abs((height * cos - width * sin) / (cos*cos - sin*sin))
}

/** No step of a render may grow beyond this many pixels (four times a 50-MP photo). */
internal const val MAX_RENDER_PIXELS = 200_000_000.0
