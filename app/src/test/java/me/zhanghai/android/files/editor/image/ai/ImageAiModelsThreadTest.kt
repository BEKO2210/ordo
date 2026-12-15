/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import android.content.ContextWrapper
import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The download dialog's buttons call these on the main thread; the model state they read must come from disk elsewhere. */
@RunWith(RobolectricTestRunner::class)
class ImageAiModelsThreadTest {
    private val readers = mutableListOf<Thread>()
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            synchronized(readers) { readers += Thread.currentThread() }
            return super.getSharedPreferences(name, mode)
        }
    }

    @Test
    fun startAndCancelReadTheModelStateOffTheCallingThread() = runBlocking {
        ImageAiModels.startDownload(context, ImageAiModel.REAL_ESRGAN, mobileData = false)
        ImageAiModels.cancel(context, ImageAiModel.REAL_ESRGAN)
        val caller = Thread.currentThread()
        synchronized(readers) {
            assertTrue(readers.isNotEmpty())
            assertTrue(readers.none { it === caller })
        }
    }
}
