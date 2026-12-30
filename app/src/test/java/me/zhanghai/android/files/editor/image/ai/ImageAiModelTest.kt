/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import me.zhanghai.android.files.ai.CommandModel
import me.zhanghai.android.files.ai.CommandModel.Part
import me.zhanghai.android.files.ai.CommandModel.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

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
    fun theBigModelsStayOutOfXnnpacksArena() {
        // ONNX Runtime keeps XNNPACK's arena for the whole process: BiRefNet left 4.6 GB in it on the Tab S9 Ultra.
        ImageAiModel.entries.filter { it.minRam >= ImageAiModel.BIREFNET_LITE.minRam }.forEach { assertFalse(it.name, it.xnnpack) }
        assertTrue(ImageAiModel.REAL_ESRGAN.xnnpack)
        // XNNPACK's layout pass cannot load u2netp (ORT_FAIL in PermuteDims on the Galaxy A15).
        assertFalse(ImageAiModel.U2NETP.xnnpack)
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

    @get:Rule
    val folder = TemporaryFolder()

    private val bytes = ByteArray(4096) { (it * 31).toByte() }
    private val part = Part("test.onnx", bytes.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, "https://example.org/test.onnx")

    @Test
    fun aDownloadThatWasNotMovedIsNeverReady() {
        // Only the download in shared storage: it still needs the copy and the check.
        assertEquals(State.Verifying, ImageAiModels.localState(part, 0, verified = false, downloadLength = part.size, downloading = true))
        assertNull(ImageAiModels.localState(part, 0, verified = false, downloadLength = part.size, downloading = false))
        // A copy without a check, or a check of another file, is not ready either.
        assertEquals(State.Verifying, ImageAiModels.localState(part, part.size, verified = false, downloadLength = 0, downloading = false))
        assertEquals(State.Ready, ImageAiModels.localState(part, part.size, verified = true, downloadLength = 0, downloading = false))
        assertNull(ImageAiModels.localState(part, part.size - 1, verified = true, downloadLength = 0, downloading = false))
    }

    @Test
    fun theCheckedCopyIsWhatGetsLoaded() {
        val download = folder.newFile("download.onnx").apply { writeBytes(bytes) }
        val internal = File(folder.root, "internal/test.onnx")
        assertTrue(CommandModel.adopt(part, download, internal))
        assertTrue(internal.readBytes().contentEquals(bytes))
        // Swapping the download afterwards changes nothing that is loaded.
        download.writeBytes(ByteArray(bytes.size))
        assertTrue(CommandModel.checkedCopy(part, internal))
    }

    @Test
    fun aWrongFileIsDeletedAndDownloadedAgain() {
        val tampered = bytes.copyOf().also { it[100] = (it[100] + 1).toByte() }
        val download = folder.newFile("download.onnx").apply { writeBytes(tampered) }
        val internal = File(folder.root, "internal/test.onnx")
        assertFalse(CommandModel.adopt(part, download, internal))
        assertFalse(internal.exists())
        assertFalse(File(internal.path + ".part").exists())
        // An app-private copy with the wrong hash is not kept: missing again, so the next attempt downloads it.
        internal.writeBytes(tampered)
        assertFalse(CommandModel.checkedCopy(part, internal))
        assertFalse(internal.exists())
        assertNotEquals(State.Ready, ImageAiModels.localState(part, internal.length(), verified = false, downloadLength = 0, downloading = true))
    }
}
