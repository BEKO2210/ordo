/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.ai.CommandModel
import me.zhanghai.android.files.ai.CommandModel.Part
import me.zhanghai.android.files.ai.CommandModel.State
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The picture editor's on-device models, downloaded on demand like the command model ([CommandModel]): pinned to one
 * commit of Ordo's own Hugging Face repo, hash-checked, kept in the same models folder. Each was converted by us from the
 * authors' weights; source, licence and conversion are in the repo's model card (docs/BILDER-BEARBEITUNG.md, "KI-Werkzeuge").
 */
enum class ImageAiModel(val parts: List<Part>, val minRam: Long = 0, val xnnpack: Boolean = true) {
    /** Cut-out by tap (Apache-2.0): the encoder runs once per picture, the decoder once per tap. */
    MOBILE_SAM(listOf(
        part("mobilesam-encoder.onnx", "mobilesam/mobilesam-encoder.onnx", 16_583_097L,
        "8f7888a2925c82410b7c1891eccc40946bcf29f95af82845d443037120c65c9e"),
        part("mobilesam-decoder.onnx", "mobilesam/mobilesam-decoder.onnx", 16_501_737L,
        "b2f74183732e1bd499ec8087d8338f4bcd46272dde4d927831ad6488ccd622c0")
    )),
    /**
     * Automatic cut-out for devices below [BIREFNET_LITE]'s memory (Apache-2.0). Not on XNNPACK: its NHWC layout pass
     * fails on this graph (ORT_FAIL in ApiValueInfo::PermuteDims, Galaxy A15); the plain CPU runs the small model.
     */
    U2NETP(listOf(part("u2netp.onnx", "u2netp/u2netp.onnx", 4_608_208L,
        "5aa0b5fb27d7944c43fbe385130427edd05a63f91271f4df916e94b4df222c5b")), xnnpack = false),
    /** Automatic cut-out, finer edges (MIT); 1024 × 1024 in one pass needs a 6 GB device. */
    BIREFNET_LITE(listOf(part("birefnet-lite.onnx", "birefnet-lite/birefnet-lite.onnx", 183_123_818L,
        "cbc3d218e255e17bcaaebf09f2268341e95ec0e77c3670f9542729dffc1a777c")), RAM_6_GB, xnnpack = false),
    /** Object eraser (MIT, weights under LICENSE-WEIGHTS), 512 × 512 around the painted area. */
    MI_GAN(listOf(part("migan-512.onnx", "migan/migan-512.onnx", 14_134_376L,
        "54dfe0dac683d698cb86ac1501721d7fb154e11fe5b919db7f222a49f61e75b9"))),
    /** Object eraser, "quality" (Apache-2.0); far larger, so only offered on 8 GB devices. */
    LAMA(listOf(part("lama-512.onnx", "lama/lama-512.onnx", 103_891_900L,
        "2ce960747777dff35879a4be93e2b07291a3c6cf78025e15f189119591574449")), RAM_8_GB, xnnpack = false),
    /** Upscaling × 4 (BSD-3-Clause), tiled. */
    REAL_ESRGAN(listOf(part("realesr-general-x4v3.onnx", "realesrgan/realesr-general-x4v3.onnx", 2_452_346L,
        "b016f78513bba16d6858b77c976d5d5e66a527d0b203ee4da96ef7ec7ed11bc7")));

    val size get() = parts.sumOf { it.size }

    /** The model loaded for a step; [xnnpack] is off for the big ones, see [OnnxModel]. */
    fun load(context: Context, part: Int = 0) = OnnxModel(ImageAiModels.file(context, parts[part]), xnnpack)

    /** [ramBytes] is ActivityManager.MemoryInfo.totalMem; the runtime ships for 64-bit devices only. */
    fun fits(ramBytes: Long, is64Bit: Boolean) = is64Bit && ramBytes >= minRam

    companion object {
        /** The automatic cut-out this device gets: BiRefNet where it fits, u2netp everywhere else. */
        fun autoCutout(ramBytes: Long, is64Bit: Boolean) =
            if (BIREFNET_LITE.fits(ramBytes, is64Bit)) BIREFNET_LITE else U2NETP
    }
}

// totalMem stays below the advertised size (the kernel and carve-outs take their share): a "6 GB" phone reports about
// 5.5 GB, an "8 GB" one about 7.5 GB, a "4 GB" one about 3.7 GB.
private const val RAM_6_GB = 5_000_000_000L
private const val RAM_8_GB = 7_000_000_000L

private const val REPO = "https://huggingface.co/Beko2210/ordo-models/resolve/"
private const val COMMIT = "65f23e73768d07624c2ff65827fa5c7db0123ff3"

private fun part(fileName: String, path: String, size: Long, sha256: String) =
    Part(fileName, size, sha256, "$REPO$COMMIT/$path")

/**
 * Download, check and removal of [ImageAiModel]s; the same steps as [CommandModel], in their own preferences. The
 * download lands in shared app storage, which other apps or restore tools may write to; ONNX Runtime only ever reads
 * the copy in app-private storage whose hash was checked after copying, so a file swapped later is never parsed.
 */
object ImageAiModels {
    private const val PREFS = "image_ai_models"
    private const val KEY_DOWNLOAD = "download"
    private const val KEY_VERIFIED = "verified"
    private const val KEY_STAMP = "stamp"

    private fun key(part: Part, name: String) = "$name:${part.fileName}:${part.sha256}"

    /** The checked, app-private copy that sessions load. */
    fun file(context: Context, part: Part): File = File(internalDir(context), part.fileName)

    private fun internalDir(context: Context) = File(context.noBackupFilesDir, "image-ai-models")

    /** Where DownloadManager writes; never loaded from. */
    private fun downloadFile(context: Context, part: Part): File =
        File(context.getExternalFilesDir("models") ?: File(context.filesDir, "models"), part.fileName)

    /** 64-bit and the runtime loads; false on 32-bit devices, where the app ships no ONNX Runtime. */
    val is64Bit: Boolean by lazy { Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && OnnxModel.isSupported }

    fun ramBytes(context: Context): Long = ActivityManager.MemoryInfo().also {
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
    }.totalMem

    fun fits(context: Context, model: ImageAiModel) = model.fits(ramBytes(context), is64Bit)

    /** Free room for the checked copy in app-private storage (the download is deleted once it is copied). */
    fun freeBytes(context: Context): Long = try {
        StatFs(internalDir(context).apply { mkdirs() }.path).availableBytes
    } catch (e: IllegalArgumentException) {
        0L
    }

    /** Bytes still to download: parts already copied in full do not count. */
    fun missingBytes(context: Context, model: ImageAiModel): Long =
        model.parts.filter { file(context, it).length() != it.size }.sumOf { it.size }

    /** Bytes of every model on the device, for "remove". */
    fun downloadedBytes(context: Context): Long = ImageAiModel.entries.flatMap { it.parts }
        .sumOf { file(context, it).takeIf(File::exists)?.length() ?: 0L }

    fun state(context: Context, model: ImageAiModel): State {
        // A model of an earlier app version would only take up space.
        val current = ImageAiModel.entries.flatMap { it.parts }.map { it.fileName }.toSet()
        listOfNotNull(internalDir(context), downloadFile(context, model.parts[0]).parentFile).forEach { dir ->
            dir.listFiles { other -> other.name.endsWith(".onnx") && other.name !in current }?.forEach { it.delete() }
        }
        return CommandModel.combine(model.parts.map { partState(context, it) }, model.parts)
    }

    private fun partState(context: Context, part: Part): State {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val internal = file(context, part)
        val verified = prefs.getBoolean(key(part, KEY_VERIFIED), false) &&
            prefs.getString(key(part, KEY_STAMP), null) == stamp(internal)
        localState(part, internal.length(), verified, downloadFile(context, part).length(), downloading = false)
            ?.let { return it }
        val id = prefs.getLong(key(part, KEY_DOWNLOAD), -1)
        if (id != -1L) {
            context.getSystemService(DownloadManager::class.java).query(DownloadManager.Query().setFilterById(id))
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                        val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                        val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        return when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> State.Verifying
                            DownloadManager.STATUS_FAILED -> CommandModel.failed(part, reason)
                            else -> State.Downloading(
                                bytes, part.size, status == DownloadManager.STATUS_PAUSED,
                                reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI
                            )
                        }
                    }
                }
        }
        return localState(part, internal.length(), verified, downloadFile(context, part).length(), downloading = true)
            ?: State.Missing
    }

    /**
     * What the files alone say: ready only for a complete app-private copy whose hash was checked; a complete download
     * or an unchecked copy still needs the check. Null when the download service has to be asked ([downloading] false)
     * or nothing is there.
     */
    internal fun localState(part: Part, internalLength: Long, verified: Boolean, downloadLength: Long, downloading: Boolean): State? =
        when {
            verified && internalLength == part.size -> State.Ready
            internalLength == part.size -> State.Verifying
            downloading && downloadLength == part.size -> State.Verifying
            else -> null
        }

    /** False when the system download service refused a job. Wi-Fi only unless [mobileData]. */
    suspend fun startDownload(context: Context, model: ImageAiModel, mobileData: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val parts = model.parts
            CommandModel.toStart(parts.map { partState(context, it) }, parts, mobileData)
                .all { startDownload(context, it, mobileData) }
        }

    private fun startDownload(context: Context, part: Part, mobileData: Boolean): Boolean {
        val manager = context.getSystemService(DownloadManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getLong(key(part, KEY_DOWNLOAD), -1).takeIf { it != -1L }?.let { manager.remove(it) }
        prefs.edit().remove(key(part, KEY_DOWNLOAD)).putBoolean(key(part, KEY_VERIFIED), false).commit()
        val download = downloadFile(context, part)
        if (download.length() == part.size) return true // complete already; state() sends it to the check
        download.delete()
        return try {
            val request = DownloadManager.Request(Uri.parse(part.url))
                .setTitle("Ordo KI")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(mobileData)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(context, "models", part.fileName)
            // commit, not apply: if the app dies right after enqueue, the id must already be stored.
            prefs.edit().putLong(key(part, KEY_DOWNLOAD), manager.enqueue(request)).commit()
            true
        } catch (e: RuntimeException) {
            e.printStackTrace()
            false
        }
    }

    /** Stops a running download of [model] and deletes what it fetched so far; checked parts stay. */
    suspend fun cancel(context: Context, model: ImageAiModel) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        model.parts.filter { partState(context, it) != State.Ready }.forEach { part ->
            prefs.getLong(key(part, KEY_DOWNLOAD), -1).takeIf { it != -1L }?.let {
                context.getSystemService(DownloadManager::class.java).remove(it)
            }
            prefs.edit().remove(key(part, KEY_DOWNLOAD)).commit()
            downloadFile(context, part).delete()
        }
    }

    /** Moves each finished download into app-private storage and checks the copy; a wrong file is deleted. */
    suspend fun verify(context: Context, model: ImageAiModel): Boolean = verifyLock.withLock {
        withContext(Dispatchers.IO) { model.parts.all { verifyLocked(context, it) } }
    }

    private val verifyLock = Mutex()

    private fun verifyLocked(context: Context, part: Part): Boolean {
        val internal = file(context, part)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(key(part, KEY_VERIFIED), false) && prefs.getString(key(part, KEY_STAMP), null) == stamp(internal)) {
            return true
        }
        val download = downloadFile(context, part)
        val ok = checkedCopy(part, internal) || adopt(part, download, internal)
        download.delete()
        prefs.edit().remove(key(part, KEY_DOWNLOAD)).putBoolean(key(part, KEY_VERIFIED), ok)
            .putString(key(part, KEY_STAMP), stamp(internal)).apply()
        return ok
    }

    /** Deletes every picture model, its downloads and the checked copies; the command model next to them stays. */
    suspend fun removeAll(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.all.filterKeys { it.startsWith("$KEY_DOWNLOAD:") }.values.forEach {
            (it as? Long)?.takeIf { id -> id != -1L }?.let { id -> context.getSystemService(DownloadManager::class.java).remove(id) }
        }
        prefs.edit().clear().commit()
        internalDir(context).deleteRecursively()
        downloadFile(context, ImageAiModel.REAL_ESRGAN.parts[0]).parentFile
            ?.listFiles { other -> other.name.endsWith(".onnx") }?.forEach { it.delete() }
    }

    /** True when [internal] is complete and matches [part]'s hash; a wrong copy is deleted. */
    internal fun checkedCopy(part: Part, internal: File): Boolean {
        if (internal.length() != part.size) return false
        val ok = try {
            sha256(internal) == part.sha256
        } catch (e: IOException) {
            false
        }
        if (!ok) internal.delete()
        return ok
    }

    /**
     * Copies [download] into [internal] (through a temporary file) and checks the copy, not the download: what is hashed
     * is exactly what will be loaded, whatever happens to the download meanwhile.
     */
    internal fun adopt(part: Part, download: File, internal: File): Boolean {
        if (download.length() != part.size) return false
        internal.parentFile?.mkdirs()
        val temporary = File(internal.path + ".part")
        try {
            download.inputStream().use { input -> temporary.outputStream().use { input.copyTo(it, 1 shl 20) } }
        } catch (e: IOException) {
            temporary.delete()
            return false
        }
        if (!checkedCopy(part, temporary)) return false
        internal.delete()
        return temporary.renameTo(internal) || run { temporary.delete(); false }
    }

    private fun stamp(file: File): String = "${file.length()}:${file.lastModified()}"

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
