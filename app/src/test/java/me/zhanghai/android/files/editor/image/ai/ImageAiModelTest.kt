/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture models' download parts and which device gets which model. */
class ImageAiModelTest {
    private val parts = ImageAiModel.entries.flatMap { it.parts }

    @Test
    fun everyPartIsPinnedToOneCommitOfOrdosModelRepo() {
        val url = Regex("https://huggingface\\.co/Beko2210/ordo-models/resolve/([0-9a-f]{40})/[a-z0-9-]+/([a-z0-9.-]+\\.onnx)")
        val commits = parts.map { part ->
            val match = url.matchEntire(part.url) ?: throw AssertionError("Unpinned URL: ${part.url}")
            assertEquals(part.fileName, match.groupValues[2])
            match.groupValues[1]
        }.toSet()
        assertEquals(1, commits.size)
        assertFalse(commits.single().all { it == '0' })
    }

    @Test
    fun partsHaveDistinctFilesAndRealHashes() {
        assertEquals(parts.size, parts.map { it.fileName }.toSet().size)
        assertEquals(parts.size, parts.map { it.sha256 }.toSet().size)
        assertTrue(parts.all { it.size > 100_000 && it.sha256.any { c -> c != '0' } })
    }

    @Test
    fun downloadsStayWithinWhatTheModelCardSays() {
        // The cut-out by tap and the eraser preview are the models every device gets: they must stay small.
        assertTrue(ImageAiModel.MOBILE_SAM.size < 60_000_000)
        assertTrue(ImageAiModel.MI_GAN.size < 40_000_000)
        assertTrue(ImageAiModel.REAL_ESRGAN.size < 10_000_000)
        assertTrue(ImageAiModel.U2NETP.size < 10_000_000)
    }

    @Test
    fun memoryDecidesTheModels() {
        val fourGb = 3_700_000_000L
        val sixGb = 5_500_000_000L
        val eightGb = 7_500_000_000L
        listOf(ImageAiModel.MOBILE_SAM, ImageAiModel.U2NETP, ImageAiModel.MI_GAN, ImageAiModel.REAL_ESRGAN).forEach {
            assertTrue(it.fits(fourGb, is64Bit = true))
        }
        assertEquals(ImageAiModel.U2NETP, ImageAiModel.autoCutout(fourGb, is64Bit = true))
        assertEquals(ImageAiModel.BIREFNET_LITE, ImageAiModel.autoCutout(sixGb, is64Bit = true))
        assertFalse(ImageAiModel.LAMA.fits(sixGb, is64Bit = true))
        assertTrue(ImageAiModel.LAMA.fits(eightGb, is64Bit = true))
    }

    @Test
    fun nothingRunsWithoutTheSixtyFourBitRuntime() {
        ImageAiModel.entries.forEach { assertFalse(it.fits(16_000_000_000L, is64Bit = false)) }
    }
}
