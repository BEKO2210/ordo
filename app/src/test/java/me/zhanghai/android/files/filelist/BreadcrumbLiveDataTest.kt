/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.os.Bundle
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BreadcrumbLiveDataTest {
    @get:Rule val temporary = TemporaryFolder()

    private val fs = NioTestFileSystem()

    @Before
    fun setUp() {
        useRobolectricApplication()
        useFakePrimaryStorage()
    }

    @Test
    fun breadcrumbKeepsTheWholeTrailWhileSelectionWalksToItsParent() {
        val root = fs.path(temporary.newFolder("crumbs"))
        val child = root.resolve("a very long folder name ".repeat(20))
        val trail = TrailLiveData()
        val breadcrumb = BreadcrumbLiveData(trail)
        // As in the app, the trail has a value before anyone observes the breadcrumb.
        trail.resetTo(root)
        breadcrumb.observeForever {}
        trail.navigateTo(Bundle(), child)
        val atChild = breadcrumb.value!!

        assertEquals(child, atChild.paths.last())
        assertEquals(atChild.paths.lastIndex, atChild.selectedIndex)
        assertEquals(
            child.fileName.toString(),
            atChild.nameProducers.last()(RuntimeEnvironment.getApplication())
        )

        assertTrue(trail.navigateUp())
        val atParent = breadcrumb.value!!
        assertEquals(atChild.paths, atParent.paths)
        assertEquals(atChild.selectedIndex - 1, atParent.selectedIndex)
    }
}

/**
 * Robolectric has no primary storage volume, and the navigation list (read by the breadcrumb) needs one the first
 * time it is touched. One internal volume, as on a phone; the lists keep it for the rest of the test JVM.
 */
internal fun useFakePrimaryStorage() {
    val volume = mockk<StorageVolume>(relaxed = true)
    every { volume.isPrimary } returns true
    every { volume.isRemovable } returns false
    mockkStatic("me.zhanghai.android.files.compat.StorageVolumeCompatKt")
    try {
        every { any<StorageVolume>().pathCompat } returns "/storage/emulated/0"
        val storageManager = RuntimeEnvironment.getApplication().getSystemService(StorageManager::class.java)
        shadowOf(storageManager).addStorageVolume(volume)
        Class.forName("me.zhanghai.android.files.navigation.NavigationRootMapLiveData")
    } finally {
        unmockkStatic("me.zhanghai.android.files.compat.StorageVolumeCompatKt")
    }
}
