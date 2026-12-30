/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import org.junit.Assert.*
import org.junit.Test

class PdfLimitsTest {
    private val start = PdfMemory(7_377_168, 152_904)
    private val mib = 1024L * 1024

    @Test fun tabS9UltraAndroid16A4FitsEvenWhenOnlyTotalRssIsAvailable() {
        val drawing = PdfMemory(7_571_300, 277_092)
        assertEquals(124_188L, drawing.rssKiB - start.rssKiB)
        assertEquals(194_132L, drawing.vmKiB - start.vmKiB)
        assertFalse(PdfLimits(start, 0).exceeded(start.copy(rssKiB = 165_436)))
        val screen = pixelBytes(1848, 2960)
        val limits = PdfLimits(start, screen)
        assertEquals((96 * mib + 3L * screen) / 1024, limits.rssGrowthKiB)
        assertEquals(start.vmKiB * 1024 + 344 * mib, limits.addressLimit)
        assertFalse(limits.exceeded(drawing))
        assertFalse(PdfLimits(start, 22_000_000).exceeded(drawing))
        val (w, h) = pdfRenderSize(595, 842, 2 * pdfFitWidth(595, 842, 1848, 2960))
        assertFalse(PdfLimits(start, pixelBytes(w, h)).exceeded(drawing))
    }

    @Test fun smallPageAfterLargePageHasItsOwnBudgetAndTheOriginalBaseline() {
        val big = PdfLimits(start, pixelBytes(4000, 4000))
        val smallPage = PdfLimits(start, pixelBytes(120, 170))
        assertEquals(96 * 1024 + 81_600L * 3 / 1024, smallPage.rssGrowthKiB)
        assertEquals(big.addressLimit, smallPage.addressLimit)
        val now = start.copy(rssKiB = 277_092)
        assertFalse(big.exceeded(now))
        assertTrue(smallPage.exceeded(now))
        for (size in listOf(50, 75)) {
            assertFalse(PdfLimits(start, 0).exceeded(start.copy(rssKiB = start.rssKiB + size * 1024)))
        }
    }

    // SM-X910, Android 16: +135.4 MiB when the system's PDF library no longer found room under a 160 MiB limit.
    @Test fun openingLeavesRoomForTheRandomGapsBetweenLibraries() {
        assertFalse(PdfLimits(start, 0).exceeded(start.copy(vmKiB = start.vmKiB + 260 * 1024)))
    }

    @Test fun bothGrowthCapsHoldEvenForTheLargestBitmap() {
        val limits = PdfLimits(start, pixelBytes(4000, 4000))
        val atLimit = PdfMemory(limits.addressLimit / 1024, start.rssKiB + limits.rssGrowthKiB)
        assertTrue(limits.rssGrowthKiB <= PDF_MAX_RSS_KIB && atLimit.vmKiB - start.vmKiB <= PDF_MAX_AS_BYTES / 1024)
        assertFalse(limits.exceeded(atLimit))
        assertTrue(limits.exceeded(atLimit.copy(vmKiB = atLimit.vmKiB + 1)))
        assertTrue(limits.exceeded(atLimit.copy(rssKiB = atLimit.rssKiB + 1)))
        assertThrows(IllegalArgumentException::class.java) { PdfLimits(start, 64_000_001) }
        assertThrows(IllegalArgumentException::class.java) { PdfLimits(start, -1) }
    }

    @Test fun anonAndSharedGrowthExcludeFilePagesButTotalGrowthStillHasACeiling() {
        val status = "Name: pdf\nVmSize: 7377168 kB\nVmRSS:\t152904 kB\nRssAnon: 30000 kB\n"
        val initial = parsePdfMemory(status + "RssShmem: 5000 kB\n")
        assertEquals(35_000L, initial.anonAndShmemKiB)
        val limits = PdfLimits(initial, 0)
        val now = initial.copy(rssKiB = 277_092)
        assertFalse(limits.exceeded(now))
        assertTrue(limits.exceeded(now.copy(rssKiB = start.rssKiB + 280 * 1024 + 1)))
        assertTrue(limits.exceeded(now.copy(anonAndShmemKiB = 35_000 + 96 * 1024L + 1)))
        assertTrue(limits.exceeded(now.copy(anonAndShmemKiB = null)))
        assertTrue(PdfLimits(parsePdfMemory(status), 0).exceeded(now))
    }

    @Test fun missingOrOverflowingRequiredCountersFailClosed() {
        assertThrows(IllegalArgumentException::class.java) { parsePdfMemory("Name: pdf\nVmSize: 40 kB") }
        assertThrows(IllegalArgumentException::class.java) { PdfMemory(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { PdfMemory(1, 0) }
        assertThrows(IllegalArgumentException::class.java) { PdfMemory(Long.MAX_VALUE, 1) }
    }
}
