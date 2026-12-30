/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.llm.LlamaEngine
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * The on-device model: device check, download through DownloadManager, hash check. A design may add a LoRA adapter
 * ([CommandDesign.adapter]); it is downloaded, checked and deleted together with the model, as one more [Part].
 * The download lands in shared app storage; llama.cpp only ever reads the app-private copy whose hash was checked after
 * copying, so a file swapped later is never parsed (the same steps as the picture models).
 */
object CommandModel {
    /** One downloaded, hash-checked file in the model folder. */
    data class Part(val fileName: String, val size: Long, val sha256: String, val url: String) {
        init {
            require(fileName.isNotBlank() && '/' !in fileName && size > 0 && sha256.matches(Regex("[0-9a-f]{64}")))
        }
    }

    // Qwen3.5-4B (Apache-2.0), Q4_0 by unsloth, pinned to one revision and checked by hash. Q4_0, not
    // Q4_K_M: Arm's KleidiAI kernels speed it up 3x reading and 1.5x writing (Tab S9 Ultra) at the
    // same accuracy (docs/KI-BEFEHLE.md).
    private const val URL = "https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/" +
        "e87f176479d0855a907a41277aca2f8ee7a09523/Qwen3.5-4B-Q4_0.gguf"
    const val SIZE = 2_583_221_408L
    internal const val SHA256 = "298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb"
    const val FILE_NAME = "qwen3.5-4b-q4_0.gguf"
    private const val PREFS = "command_model"
    private const val KEY_DOWNLOAD = "download_id"
    private const val KEY_VERIFIED = "verified"
    private const val KEY_STAMP = "stamp"
    private const val KEY_DOWNLOAD_FOR = "download_for"
    private const val KEY_BAD = "bad"

    // The 4B was only measured on 12 GB devices (Tab S9 Ultra: 4.3 GB app PSS with Q4_K_M). totalMem of 12 GB devices lies
    // above 10 GB, of "8 GB" phones below, so smaller phones stay off until one is measured (docs/KI-BEFEHLE.md).
    const val MIN_RAM = 10_000_000_000L

    // The smaller model: "8 GB" phones (totalMem about 7.5 GB). Its peak was 2.9 GB of PSS for the whole app on the Tab
    // S9 Ultra (docs/KI-BEFEHLE.md); of 7.5 GB that leaves more than 4 GB for Android and the other apps, of a "6 GB" phone's 5.5 GB
    // only 2, so those stay off until one is measured with e2e/ai-memory.sh (then 5_000_000_000L).
    const val MIN_RAM_SMALL = 7_000_000_000L
    // Measured with e2e/ai-memory.sh before it was turned on. False leaves the AI to devices from MIN_RAM on.
    const val SMALL_RELEASED = true

    // What loading takes for good: weights rearranged for the CPU, the context and the saved prompt. The model file itself is
    // mapped, Android can drop those pages. Tab S9 Ultra, 30.12.2026 (e2e/ai-memory.sh): 2.9 GB and 1.1 GB of the app's own
    // memory on top of the 0.4 GB it has without a model, plus 0.3 to 0.4 GB to spare.
    internal const val WORK_BYTES = 3_200_000_000L
    internal const val WORK_BYTES_SMALL = 1_500_000_000L

    const val SPARE_SPACE = 500_000_000L
    val MODEL = Part(FILE_NAME, SIZE, SHA256, URL)

    /** Qwen3.5-2B (Apache-2.0), Q4_0 by unsloth, for phones below [MIN_RAM]; only together with [SMALL_ADAPTER]. */
    val SMALL_MODEL = Part(
        "qwen3.5-2b-q4_0.gguf", 1_214_873_856L, "cd70221bebaee0503e0f6717e174250cd7825aa88438b3aabec9ad55731d9bb1",
        "https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/f6d5376be1edb4d416d56da11e5397a961aca8ae/Qwen3.5-2B-Q4_0.gguf"
    )
    /** Ordo's own training on top of [SMALL_MODEL] (Apache-2.0). */
    val SMALL_ADAPTER = Part(
        "ordo-commands-2b-1.gguf", 21_837_312L, "32f44ebe4ab98feb07e516c4efe8c8196618e39cd8fb77ae32f45da2f0e9e2be",
        // TODO: not uploaded yet. The commit of the upload goes here, pinned like the picture models, before SMALL_RELEASED.
        "https://huggingface.co/Beko2210/ordo-models/resolve/TODO/commands/ordo-commands-2b-1.gguf"
    )

    /** The model first, then the design's adapter, if it has one. */
    fun parts(design: CommandDesign): List<Part> = listOfNotNull(design.model, design.adapter)

    /** Bytes still to download for [design]: parts already complete on disk (copied or downloaded) do not count. */
    fun missingBytes(context: Context, design: CommandDesign): Long = parts(design)
        .filter { file(context, it).length() != it.size && downloadFile(context, it).length() != it.size }.sumOf { it.size }

    /** Every part downloaded, plus the largest one again: its download and its app-private copy exist at the same time. */
    internal fun needBytes(parts: List<Part>): Long = parts.sumOf { it.size } + parts.maxOf { it.size }

    data class DeviceCheck(
        val ramBytes: Long, val freeBytes: Long, val is64Bit: Boolean, val dotProd: Boolean,
        val needBytes: Long = needBytes(listOf(MODEL))
    ) {
        val ramOk get() = ramBytes >= minRam
        val spaceOk get() = freeBytes >= needBytes + SPARE_SPACE
        val ok get() = ModelChoice.pick(ramBytes, is64Bit, dotProd) != ModelChoice.TOO_WEAK && spaceOk
    }

    /** The least memory any AI on this version runs with, for "needs at least". */
    val minRam: Long get() = if (SMALL_RELEASED) MIN_RAM_SMALL else MIN_RAM

    private val is64Bit get() = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && LlamaEngine.isSupported

    private val dotProd
        get() = try {
            ModelChoice.hasDotProd(File("/proc/cpuinfo").readText())
        } catch (e: Exception) {
            false
        }

    /**
     * Whether this device gets the smaller model. Who has the large one, from an earlier version or another limit, keeps it:
     * no second download, and nothing deleted. Reads files, so off the main thread.
     */
    internal fun usesSmall(context: Context, small: Boolean = SMALL_RELEASED): Boolean {
        val ram = DeviceMemory.info(context).totalMem
        return small && ram < MIN_RAM && ModelChoice.pick(ram, is64Bit, dotProd, small) == ModelChoice.QWEN_2B &&
            partState(context, MODEL).let { it == State.Missing || it is State.Failed }
    }

    sealed interface State {
        data object Missing : State
        data class Downloading(val bytes: Long, val total: Long, val paused: Boolean, val waitingForWifi: Boolean) : State
        /** [notFound]: the server has no such file (HTTP 404), e.g. an adapter that is not published yet. */
        data class Failed(val noSpace: Boolean, val notFound: Boolean = false) : State
        data object Verifying : State
        data object Ready : State
    }

    /** The checked, app-private copy that llama.cpp loads. */
    fun file(context: Context, part: Part = MODEL): File = File(internalDir(context), part.fileName)

    private fun internalDir(context: Context) = File(context.noBackupFilesDir, "command-model")

    // Where DownloadManager writes; never loaded from. Null when shared storage is not mounted; then the download fails
    // cleanly instead of crashing.
    internal fun downloadFile(context: Context, part: Part = MODEL): File =
        File(context.getExternalFilesDir("models") ?: File(context.filesDir, "models"), part.fileName)

    fun check(context: Context, design: CommandDesign): DeviceCheck {
        val dirs = listOf(internalDir(context), downloadFile(context).parentFile!!).onEach { it.mkdirs() }
        val alreadyThere = parts(design).sumOf { file(context, it).length() + downloadFile(context, it).length() }
        return DeviceCheck(
            ramBytes = DeviceMemory.info(context).totalMem,
            // Both folders usually share one partition; the smaller free space is right either way.
            freeBytes = try {
                dirs.minOf { StatFs(it.path).availableBytes } + alreadyThere
            } catch (e: IllegalArgumentException) {
                0L
            },
            is64Bit = is64Bit,
            dotProd = dotProd,
            needBytes = needBytes(parts(design))
        )
    }

    /** All parts of [design] together: failed if one failed, downloading while one downloads, ready when all are. */
    fun state(context: Context, design: CommandDesign): State {
        val parts = parts(design)
        // A model or adapter of an earlier app version or another design would only take up space.
        listOfNotNull(internalDir(context), downloadFile(context).parentFile).forEach { dir ->
            dir.listFiles { other -> other.name.endsWith(".gguf") && parts.none { it.fileName == other.name } }
                ?.forEach { it.delete() }
        }
        return combine(parts.map { partState(context, it) }, parts)
    }

    internal fun combine(states: List<State>, parts: List<Part>): State {
        states.firstOrNull { it is State.Failed }?.let { return it }
        val downloading = states.filterIsInstance<State.Downloading>()
        if (downloading.isNotEmpty()) {
            val bytes = states.zip(parts).sumOf { (state, part) ->
                when (state) {
                    is State.Downloading -> state.bytes
                    State.Missing -> 0L
                    else -> part.size
                }
            }
            return State.Downloading(bytes, parts.sumOf { it.size }, downloading.any { it.paused },
                downloading.any { it.waitingForWifi })
        }
        return when {
            State.Missing in states -> State.Missing
            State.Verifying in states -> State.Verifying
            else -> State.Ready
        }
    }

    // The model keeps the keys it always had, so an update does not lose a finished download or hash check. An adapter's
    // keys name its expected hash too: a new adapter under the same file name is hashed again, never taken as checked.
    private fun key(part: Part, name: String) = if (part == MODEL) name else "$name:${part.fileName}:${part.sha256}"

    /** A failed download; "not found" (HTTP 404) only for an add-on such as an adapter, never for the model itself. */
    internal fun failed(part: Part, reason: Int) = State.Failed(
        reason == DownloadManager.ERROR_INSUFFICIENT_SPACE, notFound = part != MODEL && part != SMALL_MODEL && reason == 404
    )

    internal fun partState(context: Context, part: Part): State {
        if (part != MODEL && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key(part, KEY_BAD), false)) {
            return State.Failed(noSpace = false)
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val internal = file(context, part)
        val file = downloadFile(context, part)
        if (prefs.getBoolean(key(part, KEY_VERIFIED), false)) {
            // The hash only counts for the exact file it was computed on; any change means hash again. A file checked
            // in shared storage by an earlier app version is not ready either: verify() copies it in and checks the copy.
            if (internal.length() == part.size && prefs.getString(key(part, KEY_STAMP), null) == stamp(internal)) {
                return State.Ready
            }
            prefs.edit().putBoolean(key(part, KEY_VERIFIED), false).apply()
        }
        if (internal.length() == part.size) {
            return State.Verifying
        }
        var id = prefs.getLong(key(part, KEY_DOWNLOAD), -1)
        // A download started by an older app version was for another model file: forget it, so its old
        // result (e.g. "not enough space") is not shown for the current model.
        if (id != -1L && prefs.getString(key(part, KEY_DOWNLOAD_FOR), null) != part.fileName) {
            context.getSystemService(DownloadManager::class.java).remove(id)
            prefs.edit().remove(key(part, KEY_DOWNLOAD)).commit()
            id = -1L
        }
        if (id == -1L) {
            return if (file.length() == part.size) State.Verifying else State.Missing
        }
        val manager = context.getSystemService(DownloadManager::class.java)
        manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (cursor.moveToFirst()) {
                val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                val bytes = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                return when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> State.Verifying
                    DownloadManager.STATUS_FAILED ->
                        failed(part, reason)
                    else -> State.Downloading(
                        bytes, part.size, status == DownloadManager.STATUS_PAUSED,
                        reason == DownloadManager.PAUSED_QUEUED_FOR_WIFI
                    )
                }
            }
        }
        // The download entry is gone (cleared, cancelled): a complete file is still worth a hash check.
        return if (file.length() == part.size) State.Verifying else State.Missing
    }

    /** False when the system download service refused a job. Wi-Fi only unless [mobileData]. */
    fun startDownload(context: Context, mobileData: Boolean, design: CommandDesign): Boolean {
        val parts = parts(design)
        return toStart(parts.map { partState(context, it) }, parts, mobileData).all { startDownload(context, mobileData, it) }
    }

    /**
     * Missing or failed parts start (again); with [mobileData] also a part queued for Wi-Fi, so "use mobile data"
     * requeues it with mobile data allowed. A part downloading or waiting for its check keeps its bytes.
     */
    internal fun toStart(states: List<State>, parts: List<Part>, mobileData: Boolean): List<Part> =
        parts.filterIndexed { i, _ ->
            val state = states[i]
            state == State.Missing || state is State.Failed || (mobileData && state is State.Downloading && state.waitingForWifi)
        }

    /**
     * An adapter that passed its hash check but did not load on this model: deleted, and shown as a failed download
     * until the user tries again, instead of failing every start with the same file. The model is not touched.
     */
    fun rejectAdapter(context: Context, part: Part) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(key(part, KEY_BAD), true).remove(key(part, KEY_VERIFIED)).commit()
        file(context, part).delete()
    }

    private fun startDownload(context: Context, mobileData: Boolean, part: Part): Boolean {
        val manager = context.getSystemService(DownloadManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getLong(key(part, KEY_DOWNLOAD), -1).takeIf { it != -1L }?.let { manager.remove(it) }
        prefs.edit().remove(key(part, KEY_DOWNLOAD)).remove(key(part, KEY_BAD)).putBoolean(key(part, KEY_VERIFIED), false)
            .commit()
        val file = downloadFile(context, part)
        if (file.length() == part.size) {
            return true // complete already; state() sends it to the hash check
        }
        file.delete()
        return try {
            val request = DownloadManager.Request(Uri.parse(part.url))
                .setTitle("Ordo KI")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(mobileData)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(context, "models", part.fileName)
            // commit, not apply: if the app dies right after enqueue, the id must already be stored.
            prefs.edit().putLong(key(part, KEY_DOWNLOAD), manager.enqueue(request))
                .putString(key(part, KEY_DOWNLOAD_FOR), part.fileName).commit()
            true
        } catch (e: RuntimeException) {
            e.printStackTrace()
            false
        }
    }

    /**
     * Copies each finished download into app-private storage and hashes the copy; a wrong file is deleted so the next
     * attempt starts clean.
     */
    suspend fun verify(context: Context, design: CommandDesign): Boolean = verifyLock.withLock {
        withContext(Dispatchers.IO) { parts(design).all { verifyLocked(context, it) } }
    }

    // One hash at a time: reopening the sheet mid-check must not start a second one on the same file.
    private val verifyLock = Mutex()

    internal fun verifyLocked(context: Context, part: Part): Boolean {
        val internal = file(context, part)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(key(part, KEY_VERIFIED), false) && prefs.getString(key(part, KEY_STAMP), null) == stamp(internal)) {
            return true
        }
        val download = downloadFile(context, part)
        // What is in place already is not copied again; a finished copy was checked while it was made.
        val adopted = if (checkedCopy(part, internal)) Adopt.Ok else adoptResult(part, download, internal)
        val ok = adopted == Adopt.Ok
        // Keep a correct download when the copy into private storage failed (e.g. no space): do not delete 2.6 GB.
        if (ok || adopted == Adopt.BadHash) download.delete()
        prefs.edit().remove(key(part, KEY_DOWNLOAD)).putBoolean(key(part, KEY_VERIFIED), ok)
            .putString(key(part, KEY_STAMP), stamp(internal)).apply()
        return ok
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
    internal fun adopt(part: Part, download: File, internal: File): Boolean =
        adoptResult(part, download, internal) == Adopt.Ok

    /** Why adopting failed: an I/O error must not delete a download whose bytes are still correct. */
    internal enum class Adopt { Ok, WrongSize, IoError, BadHash, RenameFailed }

    internal fun adoptResult(part: Part, download: File, internal: File): Adopt {
        if (download.length() != part.size) return Adopt.WrongSize
        internal.parentFile?.mkdirs()
        val temporary = File(internal.path + ".part")
        try {
            download.inputStream().use { input -> temporary.outputStream().use { input.copyTo(it, 1 shl 20) } }
        } catch (e: IOException) {
            temporary.delete()
            return Adopt.IoError
        }
        if (!checkedCopy(part, temporary)) {
            temporary.delete()
            return Adopt.BadHash
        }
        internal.delete()
        return if (temporary.renameTo(internal)) Adopt.Ok else {
            temporary.delete()
            Adopt.RenameFailed
        }
    }

    /** Frees the model from memory first, then deletes it, every adapter and their downloads. */
    suspend fun remove(context: Context) {
        CommandEngine.release()
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.all.filterKeys { it == KEY_DOWNLOAD || it.startsWith("$KEY_DOWNLOAD:") }.values.forEach {
                (it as? Long)?.takeIf { id -> id != -1L }?.let { id ->
                    context.getSystemService(DownloadManager::class.java).remove(id)
                }
            }
            prefs.edit().clear().commit()
            internalDir(context).deleteRecursively()
            downloadFile(context).parentFile?.listFiles { other -> other.name.endsWith(".gguf") }?.forEach { it.delete() }
            // The saved prompt state belongs to this model and is useless without it.
            CommandEngine.stateDir(context).deleteRecursively()
        }
    }

    private fun stamp(file: File): String = "${file.length()}:${file.lastModified()}"

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1 shl 20).use { input ->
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
