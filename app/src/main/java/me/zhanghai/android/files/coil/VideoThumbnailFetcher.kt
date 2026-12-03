/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.CancellationSignal
import android.os.Environment
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import coil.size.Dimension
import coil.size.Scale
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.isRemotePath
import me.zhanghai.android.files.provider.document.documentSupportsThumbnail
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.ftp.isFtpPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.setDataSource
import me.zhanghai.android.files.util.valueCompat
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlin.math.roundToInt

/** Shared by the file/category grid, recents, analysis and the video library. */
internal class VideoThumbnailFetcher(
    private val data: Pair<Path, BasicFileAttributes>,
    private val options: Options
) : Fetcher {
    override suspend fun fetch(): FetchResult = work.run {
        val (path, attributes) = data
        check(!path.isFtpPath && (!path.isRemotePath || Settings.READ_REMOTE_FILES_FOR_THUMBNAIL.valueCompat))
        val key = PathAttributesKeyer().key(data, options)
        // Fail closed: no content URI (including VaultProvider), archive, network or app-private file is persisted.
        val allowed = canPersistVideoThumbnail(
            if (path.isLinuxPath) path.toFile() else null,
            listOf(Environment.getExternalStorageDirectory(), File("/storage"), File("/mnt/media_rw"))
        )
        if (allowed && options.diskCachePolicy.readEnabled) {
            cache.read(key, true)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let {
                return@run result(it)
            }
        }
        val width = (options.size.width as? Dimension.Pixels)?.px ?: 512
        val height = (options.size.height as? Dimension.Pixels)?.px ?: 384
        val platform = withSignal { signal ->
            when {
                path.isDocumentPath && attributes.documentSupportsThumbnail -> try {
                    DocumentResolver.getThumbnail(path as DocumentResolver.Path, width, height, signal)
                } catch (e: Exception) {
                    signal.throwIfCanceled()
                    null
                }
                // Do not ask MediaStore to persist a picture of private/decrypted input either.
                allowed -> MediaStoreThumbnail.loadVideo(options.context, path, attributes, width, height, signal)
                else -> null
            }
        }
        currentCoroutineContext().ensureActive()
        val decoded = platform ?: (VideoFrameFetcher(options.copy(config = options.config.toSoftware())) {
            setDataSource(path)
        }.fetch() as DrawableResult).drawable.toBitmap()
        currentCoroutineContext().ensureActive()
        val frame = if (decoded.config?.isHardware == true) {
            checkNotNull(decoded.copy(Bitmap.Config.ARGB_8888, false)).also { decoded.recycle() }
        } else {
            decoded
        }
        val bitmap = if (options.scale == Scale.FILL) {
            ThumbnailUtils.extractThumbnail(frame, width, height)
        } else {
            val scale = min(width.toDouble() / frame.width, height.toDouble() / frame.height)
            Bitmap.createScaledBitmap(
                frame, (frame.width * scale).roundToInt().coerceAtLeast(1),
                (frame.height * scale).roundToInt().coerceAtLeast(1), true
            )
        }
        if (bitmap !== frame) frame.recycle()
        currentCoroutineContext().ensureActive()
        if (allowed && options.diskCachePolicy.writeEnabled) {
            val bytes = ByteArrayOutputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
            currentCoroutineContext().ensureActive()
            // A file replaced while decoding must not populate the old revision's cache entry.
            val file = path.toFile()
            if (file.length() == attributes.size() && file.lastModified() == attributes.lastModifiedTime().toMillis()) {
                cache.write(key, true, bytes)
            }
        }
        result(bitmap)
    }

    private fun result(bitmap: Bitmap) =
        DrawableResult(bitmap.toDrawable(options.context.resources), true, DataSource.DISK)

    companion object {
        private val work = VideoThumbnailWork()
        private val cache by lazy { VideoThumbnailCache(File(application.cacheDir, "video_thumbnails")) }
    }
}

/** Runs on Coil's IO dispatcher, without a detached worker that could outlive the decode permit. */
private suspend fun <T> withSignal(block: (CancellationSignal) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val signal = CancellationSignal()
        continuation.invokeOnCancellation { signal.cancel() }
        try {
            signal.throwIfCanceled()
            continuation.resume(block(signal))
        } catch (e: Exception) {
            continuation.resumeWithException(e)
        }
    }
