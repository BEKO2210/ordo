/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class AiBase(val id: String, val size: ImageSize, val mode: AiMode, val changedGeometry: Boolean = false)

internal data class ImageStep(val base: AiBase?, val recipe: EditRecipe)

internal data class ImageHistory(val steps: List<ImageStep>, val cursor: Int, val revision: Long)

/** Pure state holder for the image editor. UI gestures bracket changes with [beginChange]/[endChange]. */
class ImageEditorState(
    initial: EditRecipe = EditRecipe(emptyList()),
    // Differs from [initial] when unsaved edits are restored after process death: they must stay "dirty".
    private var savedRecipe: EditRecipe = initial,
    // Heal spots and masks follow the picture content through geometry changes; a free turn depends on its shape.
    sourceSize: ImageSize = ImageSize(1, 1)
) {
    private val originalSize = sourceSize
    private val sourceSize get() = current.base?.size ?: originalSize
    private val undo = ArrayDeque<ImageStep>()
    private val redo = ArrayDeque<ImageStep>()
    private var gestureStart: EditRecipe? = null
    private var geometryGestureBase: EditRecipe? = null
    // While the crop tool is open, every drag maps heal spots and masks from the recipe the tool opened with, so
    // narrowing then widening keeps them; each drag is still its own undo step.
    private var geometrySession = false

    internal var current = ImageStep(null, initial)
        private set
    var recipe: EditRecipe
        get() = current.recipe
        private set(value) { current = current.copy(recipe = value) }

    private fun remember(before: EditRecipe) {
        undo += current.copy(recipe = before)
        redo.clear()
    }

    internal val previous get() = undo.lastOrNull()
    internal val next get() = redo.lastOrNull()
    internal val changing get() = gestureStart != null
    internal fun history(revision: Long): ImageHistory {
        val start = gestureStart
        return if (start != null && start != recipe) {
            ImageHistory(undo + current.copy(recipe = start) + current, undo.size + 1, revision)
        } else ImageHistory(undo + current + redo.asReversed(), undo.size, revision)
    }

    internal fun load(history: ImageHistory) {
        undo.clear()
        redo.clear()
        current = history.steps[history.cursor]
        undo.addAll(history.steps.take(history.cursor))
        redo.addAll(history.steps.drop(history.cursor + 1).asReversed())
        geometryGestureBase = null
        gestureStart = null
    }

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    val isDirty: Boolean get() = current.base != null || recipe != savedRecipe

    fun markSaved(recipe: EditRecipe) {
        savedRecipe = recipe
    }

    fun setGeometrySession(active: Boolean) {
        if (geometrySession == active) return
        geometrySession = active
        if (!active) geometryGestureBase = null
    }

    fun beginChange() {
        if (gestureStart == null) gestureStart = recipe
    }

    fun set(operation: EditOperation) {
        require(operation !is LocalAdjustmentOperation && operation !is HealOperation) {
            "Use spatial adjustment methods"
        }
        val before = recipe
        val key = operation.mergeKey()
        // The crop frame is drawn on the turned picture, so the crop runs after every quarter turn and flip.
        val operations = (if (operation.isGeometry()) cropAfterOrientation(recipe.operations) else recipe.operations)
            .toMutableList()
        val orientationBefore = orientationMatrix(operations)
        val index = operations.indexOfLast { it.mergeKey() == key }
        if (index >= 0) operations[index] = operation else {
            val insertion = if (operation.isGeometry()) {
                operations.indexOfFirst { !it.isGeometry() || it is CropOperation }
            } else {
                operations.indexOfFirst { it is LocalAdjustmentOperation }
            }
            if (insertion >= 0) operations.add(insertion, operation) else operations += operation
        }
        // A new turn or flip keeps the same picture area selected.
        val crop = operations.indexOfFirst { it is CropOperation }
        if (crop >= 0 && operation !is CropOperation) {
            val change = multiply(orientationMatrix(operations), transpose(orientationBefore))
            if (!change.contentEquals(IDENTITY)) operations[crop] = (operations[crop] as CropOperation).mapped(change)
        }
        var result: List<EditOperation> = operations
        if (operation.isGeometry()) {
            // Within a gesture spots map from its start, so a crop dragged across a spot and back keeps it.
            val base = geometryGestureBase?.takeIf { it.otherSteps() == before.otherSteps() } ?: before
            if (gestureStart != null) geometryGestureBase = base
            result = keepOnContent(base.operations, operations, sourceSize)
        }
        recipe = EditRecipe(result.filterNot(EditOperation::isNeutral))
        if (gestureStart == null && recipe != before) {
            remember(before)
        }
    }

    /** Replaces several merged values while recording the result as one deliberate change. */
    fun setAll(operations: List<EditOperation>) {
        endChange()
        beginChange()
        operations.forEach(::set)
        endChange()
    }

    /** Preserve manual saturation and apply the checked colour/light order even after a slider was used. */
    internal fun applyAuto(operations: List<EditOperation>) {
        if (operations.all { it.isNeutral() }) return
        val colour = recipe.operations.filterIsInstance<VibranceSaturationOperation>().lastOrNull()
        endChange()
        beginChange()
        val replaced = operations.map { it.type }
        recipe = EditRecipe(recipe.operations.filterNot { it.type in replaced })
        for (operation in operations) {
            if (operation is VibranceSaturationOperation && colour != null) {
                set(colour.copy(vibrance = maxOf(colour.vibrance, operation.vibrance)))
            } else set(operation)
        }
        endChange()
    }

    fun updateHeal(operation: HealOperation, final: Boolean = true) {
        geometryGestureBase = null
        val before = recipe
        val grouped = gestureStart != null
        val withoutHeal = recipe.operations.filterNot { it is HealOperation }
        val geometry = withoutHeal.filter { it.isGeometry() }
        val remaining = withoutHeal.filterNot { it.isGeometry() }
        val operations = geometry + operation + remaining
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        if (!final && !grouped) gestureStart = before
        if (final && grouped) {
            endChange()
        } else if (final && recipe != before) {
            remember(before)
        }
    }

    fun addLocal(operation: LocalAdjustmentOperation): Int {
        endChange()
        require(recipe.operations.count { it is LocalAdjustmentOperation } < MAX_LOCAL_ADJUSTMENTS)
        val before = recipe
        val operations = recipe.operations + operation
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        remember(before)
        return recipe.operations.lastIndex
    }

    fun updateLocal(index: Int, operation: LocalAdjustmentOperation, final: Boolean = true) {
        require(recipe.operations.getOrNull(index) is LocalAdjustmentOperation)
        geometryGestureBase = null
        val before = recipe
        val grouped = gestureStart != null
        val operations = recipe.operations.toMutableList().also { it[index] = operation }
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        if (!final && !grouped) gestureStart = before
        if (final && grouped) {
            endChange()
        } else if (final && recipe != before) {
            remember(before)
        }
    }

    fun removeLocal(index: Int) {
        endChange()
        require(recipe.operations.getOrNull(index) is LocalAdjustmentOperation)
        val before = recipe
        recipe = EditRecipe(recipe.operations.filterIndexed { operationIndex, _ -> operationIndex != index })
        remember(before)
    }

    /**
     * Moves the layer at [index] one place up the stack ([direction] 1, rendered later, so on top) or down (-1),
     * swapping it with its neighbouring layer; returns the layer's new index, or [index] when it is already at that end.
     */
    fun moveLocal(index: Int, direction: Int): Int {
        endChange()
        require(recipe.operations.getOrNull(index) is LocalAdjustmentOperation && (direction == 1 || direction == -1))
        val layers = recipe.operations.indices.filter { recipe.operations[it] is LocalAdjustmentOperation }
        val other = layers.getOrNull(layers.indexOf(index) + direction) ?: return index
        val before = recipe
        val operations = recipe.operations.toMutableList()
        operations[index] = operations[other].also { operations[other] = operations[index] }
        recipe = EditRecipe(operations)
        remember(before)
        return other
    }

    /** Removes the operation with [type], recording the removal as one undoable change. */
    fun remove(type: String) {
        endChange()
        val before = recipe
        recipe = EditRecipe(recipe.operations.filterNot { it.type == type })
        if (recipe != before) {
            remember(before)
        }
    }

    fun endChange() {
        if (!geometrySession) geometryGestureBase = null
        val before = gestureStart ?: return
        gestureStart = null
        if (before != recipe) {
            remember(before)
        }
    }

    fun undo(): Boolean {
        endChange()
        geometryGestureBase = null
        val previous = undo.removeLastOrNull() ?: return false
        redo += current
        current = previous
        return true
    }

    fun redo(): Boolean {
        endChange()
        geometryGestureBase = null
        val next = redo.removeLastOrNull() ?: return false
        undo += current
        current = next
        return true
    }

    /** Goes back to [target], such as the recipe a tool was opened with, as one change that Undo takes back. */
    fun restore(target: EditRecipe) = restoreStep(current.copy(recipe = target))

    internal fun restoreStep(target: ImageStep) {
        endChange()
        if (current == target) return
        geometryGestureBase = null
        undo += current
        redo.clear()
        current = target
    }

    fun reset() = restoreStep(ImageStep(null, EditRecipe(emptyList())))
}

private fun EditOperation.mergeKey(): String = type

/** Looks are previewed after every other edit, but never after the currently selected LUT. */
internal fun lookPreviewBaseRecipe(recipe: EditRecipe): EditRecipe =
    EditRecipe(recipe.operations.filterNot { it is LutOperation })

internal fun EditOperation.isNeutral(): Boolean = when (this) {
    is ExposureOperation -> ev == 0f
    is ContrastOperation -> factor == 1f
    is WhiteBalanceOperation -> temperature == 0f && tint == 0f
    is LevelsOperation -> black.all { it == 0f } && white.all { it == 1f } && gamma.all { it == 1f }
    is CurvesOperation -> master == IDENTITY_CURVE && red == IDENTITY_CURVE && green == IDENTITY_CURVE && blue == IDENTITY_CURVE
    is HslOperation -> ranges.all { it == HslAdjustment() }
    is VibranceSaturationOperation -> vibrance == 0f && saturation == 0f
    is LutOperation -> strength == 0f
    is ToneOperation -> isIdentity
    is VignetteOperation -> amount == 0f
    is GrainOperation -> amount == 0f
    is SharpenOperation -> amount == 0f
    is NoiseReductionOperation -> isIdentity
    is ColorGradingOperation -> isIdentity
    is LocalContrastOperation -> isIdentity
    is LocalAdjustmentOperation -> false
    is HealOperation -> strokes.isEmpty()
    is RotateOperation -> quarterTurns % 4 == 0 && angleDegrees == 0f
    is FlipOperation -> !horizontal && !vertical
    is CropOperation, is UnknownOperation -> false
}

internal fun EditOperation.isGeometry(): Boolean =
    this is CropOperation || this is RotateOperation || this is FlipOperation

/** [operations] with a crop moved behind the turns and flips that directly follow it, selecting the same area. */
private fun cropAfterOrientation(operations: List<EditOperation>): List<EditOperation> {
    val crop = operations.indexOfFirst { it is CropOperation }
    if (crop < 0) return operations
    var end = crop + 1
    while (end < operations.size && operations[end].isGeometry()) end++
    if (end == crop + 1) return operations
    // shortcut: a straighten angle the crop moves past is ignored, exact for quarter turns and flips only.
    val orientation = operations.subList(crop + 1, end)
    return operations.subList(0, crop) + orientation +
        (operations[crop] as CropOperation).mapped(orientationMatrix(orientation)) +
        operations.subList(end, operations.size)
}

private val IDENTITY = intArrayOf(1, 0, 0, 1)

/**
 * The quarter turns and flips of [operations] as a 2x2 matrix [a, b, c, d] on coordinates centred in the picture,
 * x' = a x + b y, y' = c x + d y. A quarter turn is clockwise, as in RecipeRenderer: (x, y) -> (-y, x).
 */
private fun orientationMatrix(operations: List<EditOperation>): IntArray =
    operations.fold(IDENTITY) { matrix, operation ->
        when (operation) {
            is RotateOperation -> (0 until Math.floorMod(operation.quarterTurns, 4))
                .fold(matrix) { turned, _ -> multiply(intArrayOf(0, -1, 1, 0), turned) }
            is FlipOperation -> multiply(
                intArrayOf(if (operation.horizontal) -1 else 1, 0, 0, if (operation.vertical) -1 else 1), matrix
            )
            else -> matrix
        }
    }

private fun multiply(a: IntArray, b: IntArray): IntArray = intArrayOf(
    a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3], a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3]
)

/** The inverse of a turn and flip matrix. */
private fun transpose(m: IntArray): IntArray = intArrayOf(m[0], m[2], m[1], m[3])

private fun CropOperation.mapped(m: IntArray): CropOperation {
    val x0 = left - .5f; val y0 = top - .5f; val x1 = right - .5f; val y1 = bottom - .5f
    val xa = m[0] * x0 + m[1] * y0 + .5f; val ya = m[2] * x0 + m[3] * y0 + .5f
    val xb = m[0] * x1 + m[1] * y1 + .5f; val yb = m[2] * x1 + m[3] * y1 + .5f
    return CropOperation(
        minOf(xa, xb).coerceIn(0f, 1f), minOf(ya, yb).coerceIn(0f, 1f),
        maxOf(xa, xb).coerceIn(0f, 1f), maxOf(ya, yb).coerceIn(0f, 1f)
    )
}

internal fun EditOperation.isSpatial(): Boolean = this is HealOperation || this is LocalAdjustmentOperation

private fun EditRecipe.otherSteps(): List<EditOperation> =
    operations.filterNot { it.isGeometry() || it.isSpatial() }

/**
 * [after] with its heal and local steps replaced by those of [base], moved from [base]'s frame to [after]'s so they
 * cover the same picture content. Both hold the same other steps in order, and spatial steps follow all geometry.
 */
internal fun keepOnContent(
    base: List<EditOperation>,
    after: List<EditOperation>,
    sourceSize: ImageSize
): List<EditOperation> {
    val from = frameOf(base, sourceSize)
    val to = frameOf(after, sourceSize)
    val change = if (from == to) null else FrameChange(from, to)
    val result = after.filterNot { it.isSpatial() }.toMutableList()
    val geometry = after.count { it.isGeometry() }
    var others = 0
    for (operation in base) {
        if (operation.isGeometry()) continue
        if (operation.isSpatial()) {
            result.add(geometry + others, (if (change == null) operation else change.apply(operation)) ?: continue)
        }
        others++
    }
    return result
}

/** Where geometry puts a source pixel: x' = a x + b y + tx, y' = c x + d y + ty, in a [width] by [height] picture. */
private data class Frame(
    val a: Double, val b: Double, val c: Double, val d: Double,
    val tx: Double, val ty: Double, val width: Double, val height: Double
) {
    fun then(a: Double, b: Double, c: Double, d: Double, tx: Double, ty: Double, width: Double, height: Double) =
        Frame(
            a * this.a + b * this.c, a * this.b + b * this.d, c * this.a + d * this.c, c * this.b + d * this.d,
            a * this.tx + b * this.ty + tx, c * this.tx + d * this.ty + ty, width, height
        )
}

/** The frame the crops, turns and flips among [operations] make, as RecipeRenderer applies them. */
private fun frameOf(operations: List<EditOperation>, source: ImageSize): Frame = operations.fold(
    Frame(1.0, 0.0, 0.0, 1.0, 0.0, 0.0, source.width.toDouble(), source.height.toDouble())
) { frame, operation ->
    when (operation) {
        is CropOperation -> frame.then(
            1.0, 0.0, 0.0, 1.0, -operation.left * frame.width, -operation.top * frame.height,
            (operation.right - operation.left) * frame.width, (operation.bottom - operation.top) * frame.height
        )
        is FlipOperation -> frame.then(
            if (operation.horizontal) -1.0 else 1.0, 0.0, 0.0, if (operation.vertical) -1.0 else 1.0,
            if (operation.horizontal) frame.width else 0.0, if (operation.vertical) frame.height else 0.0,
            frame.width, frame.height
        )
        is RotateOperation -> {
            var turned = (0 until Math.floorMod(operation.quarterTurns, 4)).fold(frame) { previous, _ ->
                previous.then(0.0, -1.0, 1.0, 0.0, previous.height, 0.0, previous.height, previous.width)
            }
            if (abs(operation.angleDegrees % 360f) > 0.000001f) {
                val radians = Math.toRadians(operation.angleDegrees.toDouble())
                val cos = cos(radians)
                val sin = sin(radians)
                val (width, height) = if (operation.cropToFit) inscribed(turned.width, turned.height, radians) else
                    (turned.width * abs(cos) + turned.height * abs(sin)) to (turned.width * abs(sin) + turned.height * abs(cos))
                val cx = turned.width / 2
                val cy = turned.height / 2
                turned = turned.then(
                    cos, -sin, sin, cos, width / 2 - cos * cx + sin * cy, height / 2 - sin * cx - cos * cy, width, height
                )
            }
            turned
        }
        else -> frame
    }
}

/** Moves heal spots and masks from the picture [from] shows to the one [to] shows. */
private class FrameChange(private val from: Frame, private val to: Frame) {
    // to · from⁻¹; turns and mirrors are undone by their transpose.
    private val m00 = to.a * from.a + to.b * from.b
    private val m01 = to.a * from.c + to.b * from.d
    private val m10 = to.c * from.a + to.d * from.b
    private val m11 = to.c * from.c + to.d * from.d
    // Brush sizes are relative to the shorter side, and pixels keep their size.
    private val sizeScale = (min(from.width, from.height) / min(to.width, to.height)).toFloat()

    private fun map(point: MaskPoint): Pair<Double, Double> {
        val x = point.x * from.width - from.tx
        val y = point.y * from.height - from.ty
        return (m00 * x + m01 * y + to.tx) / to.width to (m10 * x + m11 * y + to.ty) / to.height
    }

    private fun clamped(point: MaskPoint) =
        map(point).let { (x, y) -> MaskPoint(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f)) }

    private fun inside(point: MaskPoint) = map(point).takeIf { (x, y) ->
        x in -EDGE..1 + EDGE && y in -EDGE..1 + EDGE
    }?.let { clamped(point) }

    // Points that leave the picture are dropped; saved recipes only allow points inside it.
    private fun strokes(strokes: List<BrushStroke>, maximumSize: Float) = strokes.mapNotNull { stroke ->
        stroke.points.mapNotNull(::inside).takeIf { it.isNotEmpty() }
            ?.let { stroke.copy(points = it, size = (stroke.size * sizeScale).coerceAtMost(maximumSize)) }
    }

    /** [operation] on the same content, or null when a gradient collapsed outside the picture. */
    fun apply(operation: EditOperation): EditOperation? = when (operation) {
        is HealOperation -> HealOperation(strokes(operation.strokes, MAX_HEAL_SIZE))
        is LocalAdjustmentOperation -> when (val mask = operation.mask) {
            is BrushMask -> BrushMask(strokes(mask.strokes, 1f))
            is LinearGradientMask -> LinearGradientMask(clamped(mask.start), clamped(mask.end), mask.invert)
                .takeIf { it.start != it.end }
            is RadialGradientMask -> radial(mask)
            WholePictureMask -> mask
        }?.let { operation.copy(mask = it) }
        else -> operation
    }

    /** The ellipse as a quadratic form in normalised offsets, carried through the inverse of the point mapping. */
    private fun radial(mask: RadialGradientMask): RadialGradientMask {
        val l00 = m00 * from.width / to.width
        val l01 = m01 * from.height / to.width
        val l10 = m10 * from.width / to.height
        val l11 = m11 * from.height / to.height
        val det = l00 * l11 - l01 * l10
        val k00 = l11 / det
        val k01 = -l01 / det
        val k10 = -l10 / det
        val k11 = l00 / det
        val radians = Math.toRadians(mask.rotationDegrees.toDouble())
        val c = cos(radians)
        val s = sin(radians)
        val ix = 1.0 / (mask.radiusX * mask.radiusX)
        val iy = 1.0 / (mask.radiusY * mask.radiusY)
        val q00 = c * c * ix + s * s * iy
        val q01 = c * s * (ix - iy)
        val q11 = s * s * ix + c * c * iy
        val p = k00 * (q00 * k00 + q01 * k10) + k10 * (q01 * k00 + q11 * k10)
        val q = k00 * (q00 * k01 + q01 * k11) + k10 * (q01 * k01 + q11 * k11)
        val r = k01 * (q00 * k01 + q01 * k11) + k11 * (q01 * k01 + q11 * k11)
        val mean = (p + r) / 2
        val spread = hypot((p - r) / 2, q)
        // The direction of the larger value, which is the shorter radius.
        var angle = atan2(2 * q, p - r) / 2
        var radiusX = 1 / sqrt(mean + spread)
        var radiusY = 1 / sqrt(mean - spread)
        // Keep which radius is the longer one, so the handles do not swap.
        if (mask.radiusX > mask.radiusY) {
            angle += PI / 2
            radiusX = radiusY.also { radiusY = radiusX }
        }
        return mask.copy(
            center = clamped(mask.center),
            radiusX = radiusX.toFloat().coerceIn(MINIMUM_RADIUS, 1f),
            radiusY = radiusY.toFloat().coerceIn(MINIMUM_RADIUS, 1f),
            rotationDegrees = Math.toDegrees(angle).toFloat()
        )
    }
}

private const val EDGE = 1e-4
private const val MINIMUM_RADIUS = .001f

enum class CropAspect(val width: Int, val height: Int) {
    FREE(0, 0), ORIGINAL(0, 0), SQUARE(1, 1), FOUR_THREE(4, 3), SIXTEEN_NINE(16, 9), THREE_TWO(3, 2)
}

data class NormalizedCrop(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Largest centred crop of [aspect] inside the image. */
fun cropForAspect(imageWidth: Int, imageHeight: Int, aspect: CropAspect): NormalizedCrop {
    require(imageWidth > 0 && imageHeight > 0)
    if (aspect == CropAspect.FREE || aspect == CropAspect.ORIGINAL) return NormalizedCrop(0f, 0f, 1f, 1f)
    val target = aspect.width.toFloat() / aspect.height
    val source = imageWidth.toFloat() / imageHeight
    return if (source > target) {
        val width = target / source
        NormalizedCrop((1f - width) / 2f, 0f, (1f + width) / 2f, 1f)
    } else {
        val height = source / target
        NormalizedCrop(0f, (1f - height) / 2f, 1f, (1f + height) / 2f)
    }
}

/** The smallest side a crop may keep, so that a dragged corner never collapses the frame. */
const val MINIMUM_CROP_SIDE = .05f

/**
 * Where [position] lies inside the displayed picture, which starts at [start] and is [size] long.
 * The crop frame follows the picture, not the whole view, so the black letterbox maps to 0 or 1.
 */
fun cropFractionForPosition(position: Float, start: Float, size: Float): Float =
    if (size <= 0f) 0f else ((position - start) / size).coerceIn(0f, 1f)

/** Width over height inside the displayed picture when the crop is locked to [pixelAspect]. */
fun normalizedCropAspect(pixelAspect: Float, boundsWidth: Float, boundsHeight: Float): Float =
    pixelAspect * boundsHeight / boundsWidth

/** [crop] with [corner] (0 top left, clockwise) moved to ([x], [y]), keeping [MINIMUM_CROP_SIDE] and a locked [aspect]. */
fun moveCropCorner(crop: NormalizedCrop, corner: Int, x: Float, y: Float, aspect: Float? = null): NormalizedCrop {
    val fromLeft = corner == 1 || corner == 2
    val fromTop = corner >= 2
    if (aspect != null) {
        val width = if (fromLeft) x - crop.left else crop.right - x
        val height = if (fromTop) y - crop.top else crop.bottom - y
        return lockedCrop(crop, (width + height * aspect) / 2, aspect, if (fromLeft) 1 else -1, if (fromTop) 1 else -1)
    }
    return moveCropEdge(moveCropEdge(crop, if (fromLeft) 1 else 3, x, y), if (fromTop) 2 else 0, x, y)
}

/** [crop] with [edge] (0 top, clockwise) moved to ([x], [y]); with a locked [aspect] the frame grows to both sides of it. */
fun moveCropEdge(crop: NormalizedCrop, edge: Int, x: Float, y: Float, aspect: Float? = null): NormalizedCrop {
    if (aspect == null) return when (edge) {
        0 -> crop.copy(top = y.coerceAtMost(crop.bottom - MINIMUM_CROP_SIDE).coerceAtLeast(0f))
        1 -> crop.copy(right = x.coerceAtLeast(crop.left + MINIMUM_CROP_SIDE).coerceAtMost(1f))
        2 -> crop.copy(bottom = y.coerceAtLeast(crop.top + MINIMUM_CROP_SIDE).coerceAtMost(1f))
        else -> crop.copy(left = x.coerceAtMost(crop.right - MINIMUM_CROP_SIDE).coerceAtLeast(0f))
    }
    return when (edge) {
        0 -> lockedCrop(crop, (crop.bottom - y) * aspect, aspect, 0, -1)
        1 -> lockedCrop(crop, x - crop.left, aspect, 1, 0)
        2 -> lockedCrop(crop, (y - crop.top) * aspect, aspect, 0, 1)
        else -> lockedCrop(crop, crop.right - x, aspect, -1, 0)
    }
}

/**
 * [crop] resized to about [width] at exactly [aspect]. It grows to the right and down (1), to the left and up (-1) or to both
 * sides (0, then it slides along the picture's edge); the side it does not grow to stays where it is.
 */
private fun lockedCrop(crop: NormalizedCrop, width: Float, aspect: Float, growX: Int, growY: Int): NormalizedCrop {
    fun room(start: Float, end: Float, grow: Int) = when (grow) { 1 -> 1f - start; -1 -> end; else -> 1f }
    val most = minOf(room(crop.left, crop.right, growX), room(crop.top, crop.bottom, growY) * aspect)
    val least = maxOf(MINIMUM_CROP_SIDE, MINIMUM_CROP_SIDE * aspect).coerceAtMost(most)
    val newWidth = width.coerceIn(least, most)
    fun start(start: Float, end: Float, size: Float, grow: Int) = when (grow) {
        1 -> start
        -1 -> end - size
        else -> (start + end - size) / 2
    }.coerceIn(0f, 1f - size)
    val left = start(crop.left, crop.right, newWidth, growX)
    val top = start(crop.top, crop.bottom, newWidth / aspect, growY)
    return NormalizedCrop(left, top, left + newWidth, top + newWidth / aspect)
}

/** Moves the frame by normalized ([dx], [dy]) without resizing. */
fun moveCropFrame(crop: NormalizedCrop, dx: Float, dy: Float): NormalizedCrop {
    val width = crop.right - crop.left
    val height = crop.bottom - crop.top
    val left = (crop.left + dx).coerceIn(0f, 1f - width)
    val top = (crop.top + dy).coerceIn(0f, 1f - height)
    return NormalizedCrop(left, top, left + width, top + height)
}

/** Smallest x distance the curve editor leaves between a touched point and its neighbours. */
const val MINIMUM_CURVE_GAP = .01f

private fun isEditorCurve(points: List<CurvePoint>) =
    points.size <= MAX_CURVE_POINTS && isValidCurve(points)

/** [points] with [added] put in by x, or null when that would not be a curve [CurvesOperation] accepts. */
fun insertCurvePoint(points: List<CurvePoint>, added: CurvePoint): List<CurvePoint>? {
    val candidate = (points + added).sortedBy { it.x }
    val index = candidate.indexOf(added)
    // A tap straight above or below a point has its x: sorting alone would emit two points on one x.
    val hasGap = listOfNotNull(candidate.getOrNull(index - 1), candidate.getOrNull(index + 1))
        .all { abs(it.x - added.x) >= MINIMUM_CURVE_GAP - 1e-6f } // 1f - .99f is a hair under .01f
    return candidate.takeIf { hasGap && isEditorCurve(it) }
}

/**
 * Long-press removes an inner curve point only when the finger did not drag: a careful drag lasting ≥ 0.5 s must keep
 * the point.
 */
fun shouldRemoveHeldCurvePoint(active: Int, pointCount: Int, heldMillis: Long, moved: Boolean): Boolean =
    active in 1 until pointCount - 1 && heldMillis >= 500 && !moved

/** [points] with the inner point [index] moved to ([x], [y]), held between its neighbours; unchanged if impossible. */
fun moveCurvePoint(points: List<CurvePoint>, index: Int, x: Float, y: Float): List<CurvePoint> {
    if (index !in 1 until points.lastIndex) return points
    val before = points[index - 1]; val after = points[index + 1]
    val low = before.x + MINIMUM_CURVE_GAP; val high = after.x - MINIMUM_CURVE_GAP
    // Neighbours of a stored recipe may sit closer than two gaps: then only y follows the finger.
    val moved = CurvePoint(if (low <= high) x.coerceIn(low, high) else points[index].x, y.coerceIn(before.y, after.y))
    return points.toMutableList().also { it[index] = moved }.takeIf(::isEditorCurve) ?: points
}

fun rulerValueForPosition(position: Float, width: Float, minimum: Float, maximum: Float, step: Float): Float {
    require(width > 0f && maximum > minimum && step > 0f)
    val raw = minimum + position.coerceIn(0f, width) / width * (maximum - minimum)
    return ((raw / step).roundToInt() * step).coerceIn(minimum, maximum)
}

fun rulerPositionForValue(value: Float, width: Float, minimum: Float, maximum: Float): Float {
    require(width > 0f && maximum > minimum)
    return (value.coerceIn(minimum, maximum) - minimum) / (maximum - minimum) * width
}

/** A zoomed preview goes from fitted (1) to this many times that. */
const val PREVIEW_MAX_ZOOM = 8f

/** The factor a pinch may really apply to a picture that stands at [current] times its fitted size. */
fun previewZoomStep(current: Float, wanted: Float): Float =
    (current * wanted).coerceIn(1f, PREVIEW_MAX_ZOOM) / current

/**
 * Where a picture [image] long may begin in a view [view] long: in the middle while it fits, else wherever it
 * leaves no empty band at either end.
 */
fun previewOffset(position: Float, image: Float, view: Float): Float =
    if (image <= view) (view - image) / 2 else position.coerceIn(view - image, 0f)
