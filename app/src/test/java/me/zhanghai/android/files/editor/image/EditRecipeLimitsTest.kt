/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * A control pushed all the way is a valid edit: a limit that leaves out its own end would lose the user's work when the
 * recipe is opened again. One step further only a crafted file goes.
 */
class EditRecipeLimitsTest {
    private val mid = MaskPoint(.5f, .5f)

    private fun local(operation: EditOperation, mask: Mask = WholePictureMask, opacity: Float = 1f) =
        LocalAdjustmentOperation(mask, listOf(operation), opacity)

    private fun masked(mask: Mask) = local(ExposureOperation(1f), mask)

    private fun radial(
        center: MaskPoint = mid, x: Float = 1f, y: Float = 1f, rotation: Float = 0f, feather: Float = 0f
    ) = masked(RadialGradientMask(center, x, y, rotation, feather, false))

    private fun brush(point: MaskPoint = mid, size: Float = .1f, softness: Float = 0f) =
        masked(BrushMask(listOf(BrushStroke(listOf(point), size, softness, false))))

    private fun read(operation: EditOperation) = EditRecipe.parse(EditRecipe(listOf(operation)).toJson()).recipe.operations

    /** Every value of an operation: the ends that must open again and the first values beyond them. */
    private fun check(lowest: Float, highest: Float, operation: (Float) -> EditOperation) {
        for (value in listOf(lowest, highest)) {
            assertEquals(listOf(operation(value)), read(operation(value)))
        }
        for (value in listOf(Math.nextDown(lowest), Math.nextUp(highest))) {
            val beyond = operation(value)
            assertThrows("$beyond", IllegalArgumentException::class.java) { read(beyond) }
        }
    }

    @Test
    fun theToneControlsReachTheirEnds() {
        check(-1f, 1f) { ToneOperation(it, 0f, 0f, 0f) }
        check(-1f, 1f) { ToneOperation(0f, it, 0f, 0f) }
        check(-1f, 1f) { ToneOperation(0f, 0f, it, 0f) }
        check(-1f, 1f) { ToneOperation(0f, 0f, 0f, it) }
        check(-1f, 1f) { LocalContrastOperation(it, 0f, 0f) }
        check(-1f, 1f) { LocalContrastOperation(0f, it, 0f) }
        check(-1f, 1f) { LocalContrastOperation(0f, 0f, it) }
    }

    @Test
    fun theEffectsReachTheirEnds() {
        check(-1f, 1f) { VignetteOperation(it, .5f, .5f) }
        check(0f, 1f) { VignetteOperation(.5f, it, .5f) }
        check(0f, 1f) { VignetteOperation(.5f, .5f, it) }
        check(0f, 1f) { GrainOperation(it, 1f) }
        check(1f, 4f) { GrainOperation(.5f, it) }
        check(0f, 1f) { SharpenOperation(it, 1f, 0f) }
        check(0f, 1f) { SharpenOperation(.5f, 1f, it) }
        check(0f, 1f) { NoiseReductionOperation(it, 0f) }
        check(0f, 1f) { NoiseReductionOperation(0f, it) }
    }

    @Test
    fun theColourGradingReachesItsEnds() {
        fun grading(hue: Int = -1, amount: Int = -1, balance: Float = 0f, blend: Float = .5f, value: Float = 0f) =
            ColorGradingOperation(
                if (hue == 0) value else 0f, if (amount == 0) value else 0f, if (hue == 1) value else 0f,
                if (amount == 1) value else 0f, if (hue == 2) value else 0f, if (amount == 2) value else 0f, balance, blend
            )
        for (range in 0..2) {
            check(0f, 360f) { grading(hue = range, value = it) }
            check(0f, 1f) { grading(amount = range, value = it) }
        }
        check(-1f, 1f) { grading(balance = it) }
        check(0f, 1f) { grading(blend = it) }
    }

    @Test
    fun theRotationReachesItsEnds() {
        check(-360f, 360f) { RotateOperation(0, it) }
        for (turns in listOf(-8, 8)) assertEquals(listOf(RotateOperation(turns)), read(RotateOperation(turns)))
        for (turns in listOf(-9, 9)) {
            assertThrows(IllegalArgumentException::class.java) { read(RotateOperation(turns)) }
        }
    }

    @Test
    fun aLayersControlsReachTheirEnds() {
        check(-2f, 2f) { local(ExposureOperation(it)) }
        check(.5f, 1.5f) { local(ContrastOperation(it)) }
        check(-1f, 1f) { local(WhiteBalanceOperation(it, 0f)) }
        check(-1f, 1f) { local(WhiteBalanceOperation(0f, it)) }
        check(-1f, 1f) { local(VibranceSaturationOperation(it, 0f)) }
        check(-1f, 1f) { local(VibranceSaturationOperation(0f, it)) }
        check(0f, 1f) { local(ExposureOperation(1f), opacity = it) }
    }

    @Test
    fun aMaskReachesTheEdgeOfThePicture() {
        check(0f, 1f) { masked(LinearGradientMask(MaskPoint(it, .5f), mid.copy(x = .4f))) }
        check(0f, 1f) { masked(LinearGradientMask(MaskPoint(.5f, it), mid.copy(x = .4f))) }
        check(0f, 1f) { masked(LinearGradientMask(mid, MaskPoint(it, .4f))) }
        check(0f, 1f) { masked(LinearGradientMask(mid, MaskPoint(.4f, it))) }
        check(0f, 1f) { radial(center = MaskPoint(it, .5f)) }
        check(0f, 1f) { radial(center = MaskPoint(.5f, it)) }
        check(Float.MIN_VALUE, 1f) { radial(x = it) }
        check(Float.MIN_VALUE, 1f) { radial(y = it) }
        check(-360f, 360f) { radial(rotation = it) }
        check(0f, 1f) { radial(feather = it) }
        check(0f, 1f) { brush(point = MaskPoint(it, .5f)) }
        check(0f, 1f) { brush(point = MaskPoint(.5f, it)) }
        check(Float.MIN_VALUE, 1f) { brush(size = it) }
        check(0f, 1f) { brush(softness = it) }
    }

    /** A whole turn is no free rotation, however often it is made. */
    @Test
    fun onlyRotationsThatTurnThePictureCount() {
        val turns = List(MAX_FREE_ROTATIONS) { RotateOperation(0, 1f) } + RotateOperation(0, 360f) + RotateOperation(1)
        assertEquals(turns, EditRecipe.parse(EditRecipe(turns).toJson()).recipe.operations)
        val tooMany = List(MAX_FREE_ROTATIONS + 1) { RotateOperation(0, 1f) }
        assertThrows(IllegalArgumentException::class.java) { EditRecipe.parse(EditRecipe(tooMany).toJson()) }
    }
}
