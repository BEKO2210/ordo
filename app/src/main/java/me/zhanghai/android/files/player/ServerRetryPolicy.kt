/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java8.nio.file.AccessDeniedException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.viewer.video.network.VideoBuffering

/**
 * Media3's default policy, but [serverRetries] tries with calm, growing pauses for a file on a server: a Wi-Fi hiccup
 * becomes a short buffering. A file that is gone or may not be read is not asked for again.
 */
@UnstableApi
class ServerRetryPolicy(private val serverRetries: () -> Int) : DefaultLoadErrorHandlingPolicy() {
    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        maxOf(super.getMinimumLoadableRetryCount(dataType), serverRetries())

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val isFinal = generateSequence<Throwable>(loadErrorInfo.exception) { it.cause }
            .any { it is NoSuchFileException || it is AccessDeniedException }
        val delay = if (isFinal) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
        return when {
            delay == C.TIME_UNSET -> delay
            VideoBuffering.isNetwork(loadErrorInfo.loadEventInfo.dataSpec.uri.toString()) ->
                VideoBuffering.retryDelayMs(loadErrorInfo.errorCount)
            // The minimum above counts for every file, a local one keeps Media3's number of tries.
            loadErrorInfo.errorCount > DEFAULT_MIN_LOADABLE_RETRY_COUNT -> C.TIME_UNSET
            else -> delay
        }
    }
}
