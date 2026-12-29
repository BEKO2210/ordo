/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import coil.Coil
import coil.memory.MemoryCache
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** #485: pictures that no screen shows must not stay in memory once the app is behind Home. */
@RunWith(RobolectricTestRunner::class)
class HiddenUiCacheTrimmerTest {
    private val key = MemoryCache.Key("photo")

    private val cache: MemoryCache
        get() = Coil.imageLoader(RuntimeEnvironment.getApplication()).memoryCache!!

    @Before
    fun setUp() {
        useRobolectricApplication()
        initializeCoil()
        cache[key] = MemoryCache.Value(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
        assertNotNull(cache[key])
    }

    @Test
    fun lockingTheVaultDiscardsDecodedPictures() {
        val session = me.zhanghai.android.files.vault.VaultSession
        session.unlock {}
        cache[key] = MemoryCache.Value(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
        session.lock()
        assertNull(cache[key])
    }

    @Test
    @org.robolectric.annotation.Config(sdk = [28, 29])
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun vaultAnimationUsesItsContentUriAndNoCache() {
        val app = RuntimeEnvironment.getApplication()
        val uri = android.net.Uri.parse("content://" + app.packageName + ".vault/opaque")
        val request = coil.request.ImageRequest.Builder(app).data(uri).build().forVaultImage()
        assertEquals(coil.request.CachePolicy.DISABLED, request.memoryCachePolicy)
        assertEquals(coil.request.CachePolicy.DISABLED, request.diskCachePolicy)
        assertNotNull(request.decoderFactory)
        vaultImageSource(okio.Buffer().writeUtf8("GIF89a"), app, uri).use {
            assertEquals(uri, (it.metadata as coil.decode.ContentMetadata).uri)
            assertNull(it.fileOrNull())
        }
    }

    @Test
    fun aHiddenUiEmptiesTheCache() {
        HiddenUiCacheTrimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)

        assertNull(cache[key])
        assertEquals(0, cache.size)
    }

    @Test
    fun whileTheAppShowsTheCacheStays() {
        HiddenUiCacheTrimmer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)

        assertNotNull(cache[key])
    }

    @Test
    fun theApplicationPassesTheSignalOn() {
        RuntimeEnvironment.getApplication().onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)

        assertNull(cache[key])
    }
}
