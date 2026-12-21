/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.compat

import android.content.Context
import android.content.res.Configuration
import android.os.storage.StorageVolume
import io.mockk.every
import io.mockk.mockk
import java.util.Locale
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Removable volumes get Ordo's own name in the app language, whatever language the system named them in (#463). */
@RunWith(RobolectricTestRunner::class)
class StorageVolumeNameTest {
    private val germanUsb = listOf("USB-Speichergerät", "USB-Speichergerät von %s", "USB-Speicher")
    private val germanSd = listOf("SD-Karte", "SD-Karte von %s")

    private fun context(locale: Locale): Context {
        val app = RuntimeEnvironment.getApplication()
        val configuration = Configuration(app.resources.configuration).apply { setLocale(locale) }
        return app.createConfigurationContext(configuration)
    }

    private fun volume(description: String, removable: Boolean = true, primary: Boolean = false) =
        mockk<StorageVolume> {
            every { getDescription(any()) } returns description
            every { isRemovable } returns removable
            every { isPrimary } returns primary
        }

    @Test
    fun systemLabelsInTheDeviceLanguageAreRecognized() {
        assertEquals(RemovableKind.USB, removableKindOf("USB-Speichergerät von SanDisk", germanUsb, germanSd))
        assertEquals(RemovableKind.USB, removableKindOf("USB-Speichergerät", germanUsb, germanSd))
        assertEquals(RemovableKind.SD, removableKindOf("SD-Karte von Samsung", germanUsb, germanSd))
        assertEquals(RemovableKind.SD, removableKindOf("SD-Karte", germanUsb, germanSd))
    }

    @Test
    fun aLabelWithoutTheBrandWordsMatchesByTheSystemString() {
        assertEquals(RemovableKind.SD, removableKindOf("Carte de Lexar", germanUsb, listOf("Carte de %1\$s")))
        assertEquals(null, removableKindOf("Carte de Lexar", germanUsb, germanSd))
    }

    @Test
    fun vendorWordingFallsBackToTheBrandWords() {
        assertEquals(RemovableKind.USB, removableKindOf("Generic USB drive", emptyList(), emptyList()))
        assertEquals(RemovableKind.SD, removableKindOf("SD card", emptyList(), emptyList()))
        assertEquals(null, removableKindOf("Samsung microSD", emptyList(), emptyList()))
    }

    @Test
    fun germanSystemNamesShowInTheEnglishAppLanguage() {
        val english = context(Locale.ENGLISH)
        assertEquals("USB drive", volume("USB-Speichergerät von SanDisk").getDescriptionCompat(english))
        assertEquals("SD card", volume("SD-Karte").getDescriptionCompat(english))
        assertEquals("Internal storage", volume("Interner gemeinsamer Speicher", false, true)
            .getDescriptionCompat(english))
    }

    @Test
    fun englishSystemNamesShowInTheGermanAppLanguage() {
        val german = context(Locale.GERMAN)
        assertEquals("USB-Stick", volume("SanDisk USB drive").getDescriptionCompat(german))
        assertEquals("SD-Karte", volume("SD card").getDescriptionCompat(german))
    }

    @Test
    fun anUnknownRemovableVolumeKeepsTheSystemName() {
        assertEquals("Volume", volume("Volume").getDescriptionCompat(context(Locale.ENGLISH)))
    }

    @Test
    fun theUsbDriveWearsTheUsbIcon() {
        val english = context(Locale.ENGLISH)
        assertEquals(R.drawable.usb_icon_white_24dp, volume("USB-Speichergerät").getIconRes(english))
        assertEquals(R.drawable.sd_card_icon_white_24dp, volume("SD-Karte").getIconRes(english))
        assertEquals(R.drawable.device_icon_white_24dp, volume("Internal", false, true).getIconRes(english))
    }
}
