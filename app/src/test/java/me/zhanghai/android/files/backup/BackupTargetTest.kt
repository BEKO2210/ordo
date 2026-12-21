/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import me.zhanghai.android.files.compat.RemovableKind
import me.zhanghai.android.files.compat.RemovableKind.SD
import me.zhanghai.android.files.compat.RemovableKind.USB
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTargetTest {
    private fun split(vararg kinds: RemovableKind?, massStorage: Boolean = false) =
        BackupFragment.splitRemovable(kinds.toList(), massStorage).let { it.usb to it.sd }

    @Test
    fun tabletWithSdCardOnly() {
        // Galaxy Tab with a card inserted and nothing plugged in: SD row only, USB waits.
        assertEquals(null to 0, split(SD))
    }

    @Test
    fun sdCardAndUsbDriveAreToldApart() {
        assertEquals(1 to 0, split(SD, USB, massStorage = true))
        assertEquals(0 to 1, split(USB, SD, massStorage = true))
    }

    @Test
    fun unknownVolumeIsUsbOnlyWhileADriveIsPluggedIn() {
        assertEquals(0 to null, split(null, massStorage = true))
        assertEquals(null to 0, split(null))
        assertEquals(1 to 0, split(SD, null, massStorage = true))
    }

    @Test
    fun nothingMounted() {
        assertEquals(null to null, split())
    }
}
