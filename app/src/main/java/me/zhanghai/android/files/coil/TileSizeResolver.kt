/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import coil.size.Size
import coil.size.ViewSizeResolver
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal class TileSizeResolver(override val view: ImageView) : ViewSizeResolver<ImageView> {
    override suspend fun size(): Size = withContext(Dispatchers.Main.immediate) {
        // A recycled tile still has its previous bounds until this layout finishes.
        while (view.isLayoutRequested || view.width <= view.paddingLeft + view.paddingRight ||
            view.height <= view.paddingTop + view.paddingBottom) {
            suspendCancellableCoroutine { continuation ->
                val listener = view.doOnPreDraw { continuation.resume(Unit) }
                continuation.invokeOnCancellation { view.post { listener.removeListener() } }
            }
        }
        Size(view.width - view.paddingLeft - view.paddingRight, view.height - view.paddingTop - view.paddingBottom)
    }
}
