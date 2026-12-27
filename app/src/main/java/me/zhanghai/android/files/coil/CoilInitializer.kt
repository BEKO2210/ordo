/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.coil

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.memory.MemoryCache
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import me.zhanghai.android.files.app.application

fun initializeCoil() {
    Coil.setImageLoader(
        ImageLoader.Builder(application)
            .memoryCache {
                MemoryCache.Builder(application)
                    .maxSizePercent(0.25)
                    .build()
            }
            .components {
                add(AppIconApplicationInfoKeyer())
                add(AppIconApplicationInfoFetcherFactory(application))
                add(AppIconPackageNameKeyer())
                add(AppIconPackageNameFetcherFactory(application))
                add(FolderPeekKeyer())
                add(FolderPeekFetcher.Factory())
                add(PathAttributesKeyer())
                add(PathAttributesFetcher.Factory(application))
                add(RecipeThumbnailInterceptor())
                add(SongCoverKeyer())
                add(SongCoverFetcher.Factory(application))
                add(HeifAvifFallbackDecoder.Factory())
                add(JxlFallbackDecoder.Factory())
                add(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoderDecoder.Factory()
                    } else {
                        GifDecoder.Factory()
                    }
                )
                add(SvgDecoder.Factory(false))
            }
            .build()
    )
    application.registerComponentCallbacks(HiddenUiCacheTrimmer)
}

/**
 * Empties Coil's memory cache as soon as nothing of the app shows. Coil does that itself only from
 * TRIM_MEMORY_BACKGROUND on, which comes late or never, so pictures no screen shows stayed in memory behind Home:
 * after 25 photos in the viewer 321 MB of bitmaps (#485; Google Play allows 200 MB in the background on Android 16+).
 * What a screen still shows is not in reach of this and stays.
 */
internal object HiddenUiCacheTrimmer : ComponentCallbacks2 {
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            Coil.imageLoader(application).memoryCache?.clear()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {}

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {}
}
