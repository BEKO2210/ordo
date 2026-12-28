/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java8.nio.file.Path
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import me.zhanghai.android.files.player.AudioPlaybackService
import me.zhanghai.android.files.player.AudioPlayerCommands

internal data class ViewerDeleteResult(
    val mediaId: String, val path: Path, val permanently: Boolean,
    val failure: Exception?, val close: Boolean = false
)

internal class ViewerDeleteViewModel(application: Application) : AndroidViewModel(application) {
    private val pending = mutableSetOf<String>()
    private val mutableResults = MutableLiveData<List<ViewerDeleteResult>>(emptyList())
    val results: LiveData<List<ViewerDeleteResult>> = mutableResults

    fun isDeleting(mediaId: String?): Boolean = mediaId in pending ||
        mutableResults.value.orEmpty().any { it.mediaId == mediaId && it.failure == null }

    fun consume(result: ViewerDeleteResult) {
        mutableResults.value = mutableResults.value.orEmpty() - result
    }

    fun delete(mediaId: String, path: Path, permanently: Boolean, audio: Boolean = false) {
        if (!pending.add(mediaId)) return
        viewModelScope.launch(NonCancellable) {
            var close = false
            var failure: Exception? = null
            val app = getApplication<Application>()
            var future: ListenableFuture<MediaController>? = null
            var player: MediaController? = null
            try {
                if (audio) {
                    val connection = MediaController.Builder(
                        app, SessionToken(app, ComponentName(app, AudioPlaybackService::class.java))
                    ).buildAsync()
                    future = connection
                    val connected = suspendCancellableCoroutine<MediaController> { continuation ->
                        connection.addListener({
                            try { continuation.resume(connection.get()) }
                            catch (e: Exception) { continuation.resumeWithException(e) }
                        }, ContextCompat.getMainExecutor(app))
                    }
                    player = connected
                    // Keeping the item until deletion succeeds avoids a rollback through a disconnected screen.
                    if (connected.currentMediaItem?.mediaId == mediaId) connected.stop()
                }
                deleteViewerFile(path, permanently)
                player?.let {
                    val wasCurrent = it.currentMediaItem?.mediaId == mediaId
                    close = !removeDeletedCurrent(it, mediaId)
                    if (wasCurrent && !close && !isDeleting(it.currentMediaItem?.mediaId)) { it.prepare(); it.play() }
                    if (it.mediaItemCount == 0) it.sendCustomCommand(AudioPlayerCommands.CLOSE, Bundle.EMPTY)
                }
            } catch (e: Exception) {
                failure = e
                try {
                    player?.takeIf { it.currentMediaItem?.mediaId == mediaId }?.prepare()
                } catch (resumeFailure: Exception) { e.addSuppressed(resumeFailure) }
            } finally {
                future?.let { MediaController.releaseFuture(it) }
                pending.remove(mediaId)
            }
            mutableResults.value = mutableResults.value.orEmpty() +
                ViewerDeleteResult(mediaId, path, permanently, failure, close)
        }
    }
}
