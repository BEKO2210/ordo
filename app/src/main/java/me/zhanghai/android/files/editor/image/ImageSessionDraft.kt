/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import me.zhanghai.android.files.coil.probeFallbackImageFormat
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.upscaleInputSize
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.util.toHexString
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

internal class ImageSessionDraft(context: Context, token: String? = null, val lock: Mutex = Mutex()) {
    val token = token ?: "ai-" + UUID.randomUUID()
    private val directory = File(root(context), this.token.also { require(NAME.matches(it)) })
    private val state = File(directory, "history")
    private val finished = File(directory, "saved")
    @Volatile var persistedRevision = -1L
        private set

    fun savedPicture(original: File): File? {
        if (!finished.isFile) return null
        val data = JSONObject(finished.readText())
        require(data.getString("source") == original.path)
        val picture = File(data.getString("picture"))
        if (!picture.isFile || picture.length() != data.getLong("size") ||
            fingerprint(picture) != data.getString("digest")) return null
        finish()
        return picture
    }

    private fun fingerprint(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.forEachBlock { bytes, size -> digest.update(bytes, 0, size) }
        return digest.digest().toHexString()
    }

    // A kill after the public rename must not offer a second save of the same picture.
    fun recordSave(original: File, rendered: File, picture: File) {
        val record = JSONObject().put("source", original.path).put("picture", picture.path)
            .put("size", rendered.length()).put("digest", fingerprint(rendered))
        withPartFile(directory) { part ->
            part.outputStream().use {
                it.write(record.toString().toByteArray())
                it.fd.sync()
            }
            if (!part.renameTo(finished)) throw IOException("Cannot finish image draft")
        }
        LinuxCopyMove.syncDirectoryOf(finished.path)
    }

    fun finish() {
        state.removeDraft()
        prune(emptySet())
    }

    private fun pixels(id: String) = File(directory, UUID.fromString(id).toString() + ".argb")

    fun prepare() {
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Cannot create image draft")
    }

    private fun checkSpace(size: ImageSize, upscale: Boolean) {
        val count = size.width.toLong() * size.height
        if (count <= 0 || count > EXPORT_FULL_SIZE_MAX_PIXELS) throw ExportTooLargeException()
        val needed = if (upscale) minOf(count, ImageAi.UPSCALE_MAX_INPUT) * 16 else count
        if (directory.usableSpace < needed * 4 + maxOf(MAX_RECIPE_FILE_BYTES, state.length())) throw IOException("ENOSPC")
    }

    fun writePixels(bitmap: Bitmap, mode: AiMode, cancelled: () -> Boolean): AiBase {
        val base = AiBase(UUID.randomUUID().toString(), ImageSize(bitmap.width, bitmap.height), mode)
        checkSpace(base.size, false)
        val file = pixels(base.id)
        try {
            val row = IntArray(bitmap.width)
            val bytes = ByteBuffer.allocate(bitmap.width * 4)
            val colors = bytes.asIntBuffer()
            file.outputStream().use { output ->
                for (y in 0 until bitmap.height) {
                    if (cancelled()) throw kotlinx.coroutines.CancellationException()
                    bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
                    colors.rewind()
                    colors.put(row)
                    output.write(bytes.array())
                }
                output.fd.sync()
            }
            return base
        } catch (e: Throwable) {
            file.removeDraft()
            throw e
        }
    }

    fun remove(base: AiBase) = pixels(base.id).removeDraft()

    // File-backed pages let the renderer sample even a rotated source without a second full bitmap.
    private fun mappedPixels(base: AiBase) = pixels(base.id).inputStream().use { input ->
        val length = base.size.width.toLong() * base.size.height * 4
        require(length in 1..Int.MAX_VALUE.toLong() && input.channel.size() == length)
        input.channel.map(FileChannel.MapMode.READ_ONLY, 0, length).asIntBuffer()
    }

    private fun source(base: AiBase): LinearPixelSource {
        val buffer = mappedPixels(base)
        return object : LinearPixelSource {
            override val size = base.size
            override fun read(x: Int, y: Int, destination: FloatArray) =
                readColor(buffer.get(y * size.width + x), destination)
        }
    }

    suspend fun preview(base: AiBase, edge: Int): Bitmap {
        val input = mappedPixels(base)
        val (width, height) = exportSizeFor(base.size, edge) ?: base.size
        val row = IntArray(width)
        val sums = LongArray(4 * width)
        val columns = IntArray(width + 1) { (it.toLong() * base.size.width / width).toInt() }
        val preview = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            var top = 0
            for (y in 0 until height) {
                coroutineContext.ensureActive()
                val bottom = ((y + 1L) * base.size.height / height).toInt()
                if (width == base.size.width && height == base.size.height) {
                    input.get(row)
                } else {
                    sums.fill(0)
                    for (line in top until bottom) for (x in row.indices) {
                        val i = x * 4
                        for (column in columns[x] until columns[x + 1]) {
                            val color = input.get()
                            val alpha = (color ushr 24).toLong()
                            sums[i] += alpha
                            sums[i + 1] += alpha * (color ushr 16 and 255)
                            sums[i + 2] += alpha * (color ushr 8 and 255)
                            sums[i + 3] += alpha * (color and 255)
                        }
                    }
                    for (x in row.indices) {
                        val i = x * 4
                        val alpha = sums[i]
                        val count = (columns[x + 1] - columns[x]) * (bottom - top)
                        fun channel(offset: Int) = ((sums[i + offset] + alpha / 2) / alpha).toInt()
                        row[x] = if (alpha == 0L) 0 else android.graphics.Color.argb(
                            ((alpha + count / 2) / count).toInt(), channel(1), channel(2), channel(3))
                    }
                }
                preview.setPixels(row, 0, width, 0, y, width, 1)
                top = bottom
            }
            return preview
        } catch (e: Throwable) {
            preview.recycle()
            throw e
        }
    }

    suspend fun render(
        context: Context, original: File, step: ImageStep, lutStore: LutStore,
        mode: AiMode? = null, maxEdge: Int? = null, progress: (Float) -> Unit = {}, onMissingLut: (String) -> Unit
    ): Bitmap {
        val job = coroutineContext
        val cancel = { !job.isActive }
        val upscale = mode == AiMode.UPSCALE
        var recipe = step.recipe
        var temporary: AiBase? = null
        val base = step.base ?: run {
            check(mode != null)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(original.path, bounds)
            val header = original.readHeader()
            val native = !upscale && bounds.outWidth > 0 && bounds.outHeight > 0 && probeFallbackImageFormat(header) == null
            val bitmap = if (native) {
                val size = ImageSize(bounds.outWidth, bounds.outHeight)
                checkSpace(size, false)
                if (!header.isPngHeader()) {
                    val exif = ExifInterface(original)
                    recipe = EditRecipe(exifOrientationOperations(exif.rotationDegrees, exif.isFlipped) + recipe.operations)
                }
                requireNotNull(BitmapFactory.decodeFile(original.path, BitmapFactory.Options().apply { inMutable = true }))
            } else decodePictureOriented(context, original, EXPORT_EDGE_CAP)
            if (native && bitmap.isMutable && recipe.operations.isEmpty()) return bitmap
            try {
                writePixels(bitmap, mode, cancel).also { temporary = it }
            } finally {
                bitmap.recycle()
            }
        }
        try {
            val natural = RecipeRenderer.outputSize(base.size, recipe)
            if (mode != null) checkSpace(natural, upscale)
            val size = if (upscale) {
                val (width, height) = upscaleInputSize(natural.width, natural.height, ImageAi.UPSCALE_MAX_INPUT)
                ImageSize(width, height)
            } else null
            job.ensureActive()
            val rendered = BitmapRecipeRenderer.renderPixels(source(base), recipe, size,
                shouldCancel = cancel, onProgress = progress, lutResolver = lutStore, onMissingLut = onMissingLut)
            return scaleToLongEdge(rendered, maxEdge)
        } finally {
            temporary?.let(::remove)
        }
    }

    private fun historyLines(original: File, history: ImageHistory) = sequence {
        yield(JSONObject().put("source", original.path).put("cursor", history.cursor)
            .put("revision", history.revision).put("count", history.steps.size).toString())
        for (step in history.steps) {
            val data = JSONObject().put("recipe", step.recipe.toJson())
            step.base?.let { base ->
                data.put("id", base.id).put("width", base.size.width).put("height", base.size.height)
                    .put("mode", base.mode.name).put("geometry", base.changedGeometry)
            }
            yield(data.toString())
        }
    }

    // Android can stop the process while the last gesture is still being written.
    fun snapshot(original: File, history: ImageHistory, hasSession: Boolean): String = buildString {
        append(token)
        val lines = historyLines(original, history).iterator()
        append('\n').append(lines.next())
        val headerLength = length
        for (line in lines) {
            if (length + line.length + 1 > MAX_DRAFT_CHARS) {
                if (!hasSession) {
                    val current = ImageHistory(listOf(history.steps[history.cursor]), 0, history.revision)
                    return historyLines(original, current).joinToString("\n", prefix = "$token\n")
                }
                // Keep the expected revision so a missed write is visible on return.
                return substring(0, headerLength)
            }
            append('\n').append(line)
        }
    }

    fun writeHistory(original: File, history: ImageHistory, cancelled: () -> Boolean) {
        withPartFile(directory) { part ->
            part.outputStream().use { file ->
                val out = file.bufferedWriter()
                for (line in historyLines(original, history)) {
                    if (cancelled()) throw kotlinx.coroutines.CancellationException()
                    out.appendLine(line)
                }
                out.flush()
                file.fd.sync()
            }
            LinuxCopyMove.syncDirectoryOf(state.path)
            if (cancelled()) throw kotlinx.coroutines.CancellationException()
            if (!part.renameTo(state)) throw IOException("Cannot save image draft")
            persistedRevision = history.revision
        }
        try {
            LinuxCopyMove.syncDirectoryOf(state.path)
        } catch (e: IOException) {
            // The previous history could return after a power cut and still needs its pictures.
            Log.w("ImageSessionDraft", "Cannot sync history, keeping previous pictures", e)
            return
        }
        prune(history.steps.mapNotNull { it.base?.id }.toSet())
    }

    fun readHistory(original: File, snapshot: String?, onDamaged: () -> Unit): ImageHistory {
        if (snapshot == null) return readSteps(original, null)
        val savedRevision = try {
            JSONObject(snapshot.substringBefore('\n')).optLong("revision")
        } catch (e: Exception) {
            Log.w("ImageSessionDraft", "Cannot read snapshot", e)
            onDamaged()
            return readSteps(original, null)
        }
        if ('\n' !in snapshot) {
            val history = readSteps(original, null)
            if (history.revision < savedRevision) onDamaged()
            return history
        }
        val diskFirst = try {
            state.isFile && state.bufferedReader().use {
                val header = JSONObject(requireNotNull(it.readLine()))
                header.has("revision") && header.getLong("revision") >= savedRevision
            }
        } catch (e: Exception) {
            Log.w("ImageSessionDraft", "Cannot read history", e)
            onDamaged()
            false
        }
        return try {
            readSteps(original, if (diskFirst) null else snapshot)
        } catch (e: Exception) {
            Log.w("ImageSessionDraft", "Cannot read latest edit", e)
            onDamaged()
            readSteps(original, if (diskFirst) snapshot else null)
        }
    }

    private fun readSteps(original: File, snapshot: String?): ImageHistory =
        (snapshot?.reader()?.buffered() ?: state.bufferedReader()).use { input ->
            val header = JSONObject(requireNotNull(input.readLine()))
            require(header.getString("source") == original.path)
            val steps = input.lineSequence().map { line ->
                val data = JSONObject(line)
                val base = if (data.has("id")) {
                    val size = ImageSize(data.getInt("width"), data.getInt("height"))
                    val id = data.getString("id")
                    require(size.width > 0 && size.height > 0 && size.width.toLong() * size.height <= EXPORT_FULL_SIZE_MAX_PIXELS &&
                        pixels(id).length() == 4L * size.width * size.height)
                    AiBase(id, size, AiMode.valueOf(data.getString("mode")), data.getBoolean("geometry"))
                } else null
                ImageStep(base, EditRecipe.parse(data.getString("recipe")).recipe)
            }.toList()
            require(header.optInt("count", steps.size) == steps.size)
            ImageHistory(steps, header.getInt("cursor"), header.optLong("revision")).also {
                require(it.cursor in steps.indices)
                require(it.revision in 0L until Long.MAX_VALUE)
                if (snapshot == null) {
                    persistedRevision = it.revision
                    prune(steps.mapNotNull { step -> step.base?.id }.toSet())
                }
            }
        }

    private fun prune(kept: Set<String>) {
        directory.listFiles()?.filter { it.extension == "argb" && it.nameWithoutExtension !in kept }
            ?.forEach { it.removeDraft() }
    }

    fun discard() = directory.removeDraft()

    companion object {
        private val NAME = Regex("ai-[0-9a-f-]{36}")
        private fun root(context: Context) = File(context.applicationInfo.dataDir, "no_backup/image-editor-drafts")

        fun discardRestored(context: Context, restored: String?) {
            val token = restored?.substringBefore('\n') ?: return
            if (NAME.matches(token)) ImageSessionDraft(context, token).discard()
        }

        fun cleanUp(context: Context) {
            val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
            root(context).listFiles()?.filter { NAME.matches(it.name) && it.lastModified() in 1 until cutoff }
                ?.forEach { it.removeDraft() }
        }

        private fun File.removeDraft() {
            if (exists() && !deleteRecursively()) Log.w("ImageSessionDraft", "Cannot remove draft")
        }
    }
}

internal const val MAX_DRAFT_CHARS = 50_000
