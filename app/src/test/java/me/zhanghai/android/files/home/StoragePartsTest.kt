/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import org.junit.Assert.assertEquals
import org.junit.Test

class StoragePartsTest {
    @Test
    fun theRestOfTheStorageIsWhatNoKindExplains() {
        val categories = listOf(
            CategorySummary(HomeCategory.AUDIO, 1, 10), CategorySummary(HomeCategory.IMAGES, 1, 30),
            CategorySummary(HomeCategory.DOWNLOADS, 1, 25), CategorySummary(HomeCategory.VIDEOS, 0, 0)
        )
        assertEquals(
            listOf(HomeCategory.IMAGES to 30L, HomeCategory.AUDIO to 10L, null to 60L), storageParts(100, categories)
        )
        // Counted a moment apart, the kinds can exceed what the volume says.
        assertEquals(listOf(null to 35L), storageParts(35, categories))
    }
}
