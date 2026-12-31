/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.UUID
import okio.ByteString.Companion.encodeUtf8
import me.zhanghai.android.files.filejob.OPEN_CACHE_MAX_AGE_MILLIS
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.editor.image.ExportTooLargeException
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportOptionsStore
import me.zhanghai.android.files.editor.image.LutStore
import me.zhanghai.android.files.editor.image.ImageSessionDraft
import me.zhanghai.android.files.editor.image.ImageStep
import me.zhanghai.android.files.editor.image.exportStep
import me.zhanghai.android.files.editor.image.exportFiles
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.createSendStreamIntent
import me.zhanghai.android.files.util.withChooser

class EditedShareViewModel(application: Application) : AndroidViewModel(application) {
    data class Item(val path: Path, val mimeType: MimeType, val uri: Uri? = null)

    sealed interface State {
        object Checking : State
        object Choice : State
        object Options : State
        data class Rendering(val progress: Float) : State
        data class Ready(val items: List<Item>, val intent: Intent?) : State
        object TooLarge : State
        object Failed : State
    }

    private val mutableState = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = mutableState.asStateFlow()
    var edited = true
    var options = ImageExportOptions()
    private var job: Job? = null
    private var versionChoice = CompletableDeferred<Boolean>()
    private var exportChoice = CompletableDeferred<ImageExportOptions>()
    private var delivered = CompletableDeferred<Unit>()

    fun share(items: List<Item>) = share(items, null, null)

    internal fun shareStep(file: File, step: ImageStep, draft: ImageSessionDraft) =
        share(listOf(Item(Paths.get(file.path), MimeType.IMAGE_ANY)), step, draft)

    private fun share(items: List<Item>, step: ImageStep?, draft: ImageSessionDraft?) {
        if (items.isEmpty()) return
        active.get()?.cancel()
        cancel()
        active = WeakReference(this)
        edited = true
        val version = CompletableDeferred<Boolean>().also { versionChoice = it }
        val export = CompletableDeferred<ImageExportOptions>().also { exportChoice = it }
        val delivery = CompletableDeferred<Unit>().also { delivered = it }
        val selection = items.toList()
        mutableState.value = State.Checking
        job = viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val store = EditRecipeStore(File(app.noBackupFilesDir, "image-edit-recipes").toPath())
                val recipes = selection.map { item ->
                    ensureActive()
                    if (step != null) {
                        check(!app.isAppPrivatePath(item.path))
                        step.recipe
                    } else if (item.path.isLinuxPath && !item.path.isArchivePath && exactName(item.path) &&
                        (item.mimeType.isImage || MimeType.guessFromPath(item.path.toString()).isImage) &&
                        !app.isAppPrivatePath(item.path)) {
                        store.load(item.path.toFile().toPath())?.let { loaded ->
                            check(loaded.unknownOperationTypes.isEmpty()) { "Unknown picture edit" }
                            loaded.recipe.takeIf(::shareAsksForVersion)
                        }
                    } else null
                }
                val exportOptions = if (recipes.any { it != null }) {
                    if (step == null) publish(State.Choice)
                    if (step != null || version.await()) {
                        withContext(Dispatchers.Main.immediate) { options = ImageExportOptionsStore.read() }
                        publish(State.Options)
                        export.await()
                    } else null
                } else null
                cacheMutex.withLock {
                    var folder: File? = null
                    try {
                        val cache = File(app.cacheDir, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
                        val result = if (exportOptions != null) {
                            publish(State.Rendering(0f))
                            val batch = UUID.randomUUID().toString()
                            folder = File(cache, batch).also {
                                if (!it.mkdirs()) throw IOException("Cannot create $it")
                            }
                            val count = recipes.count { it != null }
                            var completed = 0
                            val lutStore = LutStore(File(app.noBackupFilesDir, "image-edit-luts"))
                            selection.mapIndexed { index, item ->
                                ensureActive()
                                val recipe = recipes[index]
                                if (recipe == null) item else {
                                    check(!app.isAppPrivatePath(item.path)) { "Private picture" }
                                    val source = item.path.toFile()
                                    val target = File(folder, sourceKey(batch, source) + UUID.randomUUID()).also {
                                        if (!it.mkdir()) throw IOException("Cannot create $it")
                                    }
                                    val file = exportStep(
                                        app, source, step ?: ImageStep(null, recipe), draft, lutStore, exportOptions,
                                        output = { extension -> exportFiles(target, source.nameWithoutExtension, extension) },
                                        onProgress = { progress ->
                                            val current = mutableState.value
                                            ensureActive()
                                            if (current is State.Rendering) {
                                                mutableState.compareAndSet(current, State.Rendering((completed + progress) / count))
                                            }
                                        },
                                        onMissingLut = { throw IOException("Missing picture look: $it") }
                                    )
                                    ensureActive()
                                    if (!source.exists() || !file.exists()) throw IOException("Picture removed while sharing")
                                    completed++
                                    val path = Paths.get(file.path)
                                    Item(path, MimeType.guessFromPath(path.toString()))
                                }
                            }
                        } else selection
                        ensureActive()
                        val intent = if (result.any { it.path.isArchivePath }) null else {
                            result.map { it.uri ?: it.path.fileProviderUri }
                                .createSendStreamIntent(result.map { it.mimeType }).withChooser()
                        }
                        if (cache.exists()) {
                            val old = cache.listFiles() ?: throw IOException("Cannot list $cache")
                            old.filter { it != folder }.forEach(::deleteShareFiles)
                        }
                        publish(State.Ready(result, intent))
                        delivery.await()
                    } finally {
                        // A cancelled decoder can finish writing; only delivery lets its files stay.
                        if (!delivery.isCompleted) folder?.let(::deleteShareFiles)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ExportTooLargeException) {
                publish(State.TooLarge)
            } catch (e: Exception) {
                e.printStackTrace()
                publish(State.Failed)
            } catch (e: OutOfMemoryError) {
                e.printStackTrace()
                publish(State.Failed)
            }
        }
    }

    fun chooseVersion() {
        if (state.value == State.Choice) versionChoice.complete(edited)
    }

    fun render(options: ImageExportOptions) {
        if (state.value == State.Options) exportChoice.complete(options)
    }

    fun cancel() {
        job?.cancel()
        mutableState.value = null
    }

    fun consume() {
        if (state.value is State.Ready) delivered.complete(Unit)
        mutableState.value = null
    }

    private suspend fun publish(state: State) = withContext(Dispatchers.Main.immediate) {
        ensureActive()
        mutableState.value = state
    }

    companion object {
        // Match a copy even after process death. Never put the original path in the shared directory.
        private fun sourceKey(batch: String, source: File) = (batch + source.path).encodeUtf8().sha256().hex() + "-"

        internal fun cleanUp(cacheDir: File) {
            val root = File(cacheDir, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
            if (!root.isDirectory) return
            val cutoff = System.currentTimeMillis() - OPEN_CACHE_MAX_AGE_MILLIS
            val batches = root.listFiles() ?: throw IOException("Cannot list shared copies")
            batches.filter { it.lastModified() < cutoff }.forEach(::deleteShareFiles)
        }

        internal fun forget(cacheDir: File, source: File) = forget(cacheDir, setOf(source.path))

        internal fun forget(cacheDir: File, paths: Set<String>) {
            val root = File(cacheDir, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
            if (!root.isDirectory) return
            val batches = root.listFiles() ?: throw IOException("Cannot list shared copies")
            val legacyNames = mutableMapOf<String, Set<String>>()
            for (batch in batches) {
                if (!batch.isDirectory) continue
                val keys = paths.mapTo(hashSetOf()) { sourceKey(batch.name, File(it)) }
                for (target in batch.listFiles() ?: throw IOException("Cannot list shared pictures")) {
                    if (target.name.take(65) in keys) {
                        deleteShareFiles(target)
                    } else if (target.name.length <= 36) {
                        // Older shares have only random directory names and the export name.
                        val files = if (target.isDirectory) target.listFiles() ?: throw IOException("Cannot list share")
                            else arrayOf(target)
                        for (file in files) {
                            val names = legacyNames.getOrPut(file.extension) {
                                paths.mapTo(hashSetOf()) {
                                    exportFiles(batch, File(it).nameWithoutExtension, file.extension).first().name
                                }
                            }
                            if (file.name in names) deleteShareFiles(file)
                        }
                    }
                }
            }
        }

        private val cacheMutex = Mutex()
        private var active = WeakReference<EditedShareViewModel>(null)
    }
}

internal fun shareAsksForVersion(recipe: EditRecipe?): Boolean = recipe?.operations?.isNotEmpty() == true

private fun deleteShareFiles(file: File) {
    if (!file.deleteRecursively()) throw IOException("Cannot delete $file")
}
