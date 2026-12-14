/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlin.math.roundToInt

/** Pure state holder for the image editor. UI gestures bracket changes with [beginChange]/[endChange]. */
class ImageEditorState(
    initial: EditRecipe = EditRecipe(emptyList()),
    // Differs from [initial] when unsaved edits are restored after process death: they must stay "dirty".
    private val savedRecipe: EditRecipe = initial
) {
    private val undo = ArrayDeque<EditRecipe>()
    private val redo = ArrayDeque<EditRecipe>()
    private var gestureStart: EditRecipe? = null

    var recipe: EditRecipe = initial
        private set

    val canUndo: Boolean get() = undo.isNotEmpty()
    val canRedo: Boolean get() = redo.isNotEmpty()
    val isDirty: Boolean get() = recipe != savedRecipe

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
        recipe = EditRecipe(operations.filterNot(EditOperation::isNeutral))
        if (gestureStart == null && recipe != before) {
            undo += before
            redo.clear()
        }
    }

    /** Replaces several merged values while recording the result as one deliberate change. */
    fun setAll(operations: List<EditOperation>) {
        endChange()
        beginChange()
        operations.forEach(::set)
        endChange()
    }

    fun updateHeal(operation: HealOperation) {
        endChange()
        val before = recipe
        val withoutHeal = recipe.operations.filterNot { it is HealOperation }
        val geometry = withoutHeal.filter { it.isGeometry() }
        val remaining = withoutHeal.filterNot { it.isGeometry() }
        val operations = geometry + operation + remaining
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        if (recipe != before) {
            undo += before
            redo.clear()
        }
    }

    fun addLocal(operation: LocalAdjustmentOperation): Int {
        endChange()
        require(recipe.operations.count { it is LocalAdjustmentOperation } < MAX_LOCAL_ADJUSTMENTS)
        val before = recipe
        val operations = recipe.operations + operation
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        undo += before
        redo.clear()
        return recipe.operations.lastIndex
    }

    fun updateLocal(index: Int, operation: LocalAdjustmentOperation, final: Boolean = true) {
        require(recipe.operations.getOrNull(index) is LocalAdjustmentOperation)
        val before = recipe
        val grouped = gestureStart != null
        val operations = recipe.operations.toMutableList().also { it[index] = operation }
        requireSafeLimits(operations)
        recipe = EditRecipe(operations)
        if (!final && !grouped) gestureStart = before
        if (final && grouped) {
            endChange()
        } else if (final && recipe != before) {
            undo += before
            redo.clear()
        }
    }

    fun removeLocal(index: Int) {
        endChange()
        require(recipe.operations.getOrNull(index) is LocalAdjustmentOperation)
        val before = recipe
        recipe = EditRecipe(recipe.operations.filterIndexed { operationIndex, _ -> operationIndex != index })
        undo += before
        redo.clear()
    }

    /** Removes the operation with [type], recording the removal as one undoable change. */
    fun remove(type: String) {
        endChange()
        val before = recipe
        recipe = EditRecipe(recipe.operations.filterNot { it.type == type })
        if (recipe != before) {
            undo += before
            redo.clear()
        }
    }

    fun endChange() {
        val before = gestureStart ?: return
        gestureStart = null
        if (before != recipe) {
            undo += before
            redo.clear()
        }
    }

    fun undo(): Boolean {
        endChange()
        val previous = undo.removeLastOrNull() ?: return false
        redo += recipe
        recipe = previous
        return true
    }

    fun redo(): Boolean {
        endChange()
        val next = redo.removeLastOrNull() ?: return false
        undo += recipe
        recipe = next
        return true
    }

    fun reset() {
        endChange()
        if (recipe == EditRecipe(emptyList())) return
        undo += recipe
        redo.clear()
        recipe = EditRecipe(emptyList())
    }
}

private fun EditOperation.mergeKey(): String = type

/** Looks are previewed after every other edit, but never after the currently selected LUT. */
internal fun lookPreviewBaseRecipe(recipe: EditRecipe): EditRecipe =
    EditRecipe(recipe.operations.filterNot { it is LutOperation })

private fun EditOperation.isNeutral(): Boolean = when (this) {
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
    is LocalAdjustmentOperation -> false
    is HealOperation -> strokes.isEmpty()
    is RotateOperation -> quarterTurns % 4 == 0 && angleDegrees == 0f
    is FlipOperation -> !horizontal && !vertical
    is CropOperation, is UnknownOperation -> false
}

private fun EditOperation.isGeometry(): Boolean =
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

/** [crop] with [corner] (0 top left, clockwise) moved to ([x], [y]), keeping [MINIMUM_CROP_SIDE]. */
fun moveCropCorner(crop: NormalizedCrop, corner: Int, x: Float, y: Float): NormalizedCrop {
    val left = x.coerceAtMost(crop.right - MINIMUM_CROP_SIDE)
    val right = x.coerceAtLeast(crop.left + MINIMUM_CROP_SIDE)
    val top = y.coerceAtMost(crop.bottom - MINIMUM_CROP_SIDE)
    val bottom = y.coerceAtLeast(crop.top + MINIMUM_CROP_SIDE)
    return when (corner) {
        0 -> crop.copy(left = left, top = top)
        1 -> crop.copy(right = right, top = top)
        2 -> crop.copy(right = right, bottom = bottom)
        else -> crop.copy(left = left, bottom = bottom)
    }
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

const val RULER_HOLD_MILLIS = 250L

fun rulerMayStart(downTimeMillis: Long, eventTimeMillis: Long, movedBeyondSlop: Boolean): Boolean =
    !movedBeyondSlop && eventTimeMillis - downTimeMillis >= RULER_HOLD_MILLIS
