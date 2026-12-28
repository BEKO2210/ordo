/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import androidx.lifecycle.Observer
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class CategoryFileListLiveDataTest {
    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun mediaStoreObserverRegistersOnlyWhileTheListIsActive() {
        val list = CategoryFileListLiveData(HomeCategory.APKS, "")
        val observerRegistered = CategoryFileListLiveData::class.java.getDeclaredField("observerRegistered").apply {
            isAccessible = true
        }
        assertFalse(observerRegistered.getBoolean(list))
        val watcher = Observer<Any?> {}
        list.observeForever(watcher)
        ShadowLooper.idleMainLooper()
        assertTrue(observerRegistered.getBoolean(list))
        list.removeObserver(watcher)
        ShadowLooper.idleMainLooper()
        assertFalse(observerRegistered.getBoolean(list))
        list.close()
    }
}
