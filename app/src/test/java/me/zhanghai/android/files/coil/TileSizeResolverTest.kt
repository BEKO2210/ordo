/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import coil.size.Size
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class TileSizeResolverTest {
    private fun layout(view: View, width: Int, height: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        view.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun recycledSquareWaitsForItsNewTallBoundsIncludingWrapContent() {
        val view = ImageView(RuntimeEnvironment.getApplication())
        view.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        layout(view, 100, 100)
        view.requestLayout()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val size = scope.async { TileSizeResolver(view).size() }
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(size.isCompleted)
            layout(view, 120, 360)
            assertTrue(size.isCompleted)
            assertEquals(Size(120, 360), runBlocking { size.await() })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancelledSizeRequestCannotFinishForTheNextBinding() {
        val view = ImageView(RuntimeEnvironment.getApplication())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        try {
            val old = scope.async { TileSizeResolver(view).size() }
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(old.isCompleted)
            old.cancel()
            val next = scope.async { TileSizeResolver(view).size() }
            layout(view, 240, 120)
            assertTrue(old.isCancelled)
            assertTrue(next.isCompleted)
            assertEquals(Size(240, 120), runBlocking { next.await() })
        } finally {
            scope.cancel()
        }
    }
}
