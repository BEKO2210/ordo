/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Application
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import me.zhanghai.android.files.coil.probeFallbackImageFormat
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImageEditorUiState(
    val preview: Bitmap? = null,
    val originalPreview: Bitmap? = null,
    val recipe: EditRecipe = EditRecipe(emptyList()),
    val dirty: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val loading: Boolean = true,
    val exportProgress: Float? = null,
    val exportedFile: File? = null,
    val error: Boolean = false,
    val unknownOperations: Boolean = false
)

class ImageEditorViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableUiState = MutableStateFlow(ImageEditorUiState())
    val uiState: StateFlow<ImageEditorUiState> = mutableUiState.asStateFlow()

    private lateinit var sourceFile: File
    private lateinit var store: EditRecipeStore
    private lateinit var editor: ImageEditorState
    private lateinit var sourcePreview: Bitmap
    private var previewEdge = 0
    private var renderJob: Job? = null
    private var exportJob: Job? = null
    private var cropping = false

    fun initialize(file: File, previewEdge: Int) {
        if (::sourceFile.isInitialized) return
        require(previewEdge > 0)
        this.previewEdge = previewEdge
        sourceFile = file
        store = EditRecipeStore(File(getApplication<Application>().noBackupFilesDir, "image-edit-recipes").toPath())
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val loadedRecipe = store.load(file.toPath())
                    Triple(decodeOriented(file, previewEdge), loadedRecipe?.recipe ?: EditRecipe(emptyList()),
                        loadedRecipe?.unknownOperationTypes?.isNotEmpty() == true)
                }
                sourcePreview = loaded.first
                editor = ImageEditorState(loaded.second)
                if (editor.recipe.operations.isEmpty()) {
                    mutableUiState.value = snapshot(sourcePreview, sourcePreview, loaded.third)
                } else {
                    mutableUiState.value = snapshot(originalPreview = sourcePreview, unknown = loaded.third)
                    requestPreview(immediate = true)
                }
            } catch (_: Exception) {
                mutableUiState.value = mutableUiState.value.copy(loading = false, error = true)
            }
        }
    }

    /**
     * While the crop tool is open the preview leaves the crop out, so that the frame can sit on the
     * whole picture. Every other operation, rotation included, stays visible.
     */
    fun setCropping(active: Boolean) {
        if (cropping == active) return
        cropping = active
        if (!::editor.isInitialized) return
        requestPreview(immediate = true)
    }

    fun beginChange() = editor.beginChange()

    fun set(operation: EditOperation, final: Boolean = true) {
        editor.set(operation)
        if (final) editor.endChange()
        publishAndRender()
    }

    fun undo() { if (editor.undo()) publishAndRender() }
    fun redo() { if (editor.redo()) publishAndRender() }
    fun reset() { editor.reset(); publishAndRender() }

    fun save(onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) { runCatching { store.save(sourceFile.toPath(), editor.recipe) }.isSuccess }
            onComplete(success)
        }
    }

    fun export() {
        exportJob?.cancel()
        mutableUiState.value = mutableUiState.value.copy(exportProgress = 0f, exportedFile = null)
        exportJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val header = sourceFile.readHeader()
                // Full resolution for what Android decodes itself; the native fallback formats keep their safe cap.
                val exportEdge = if (probeFallbackImageFormat(header) != null) EXPORT_EDGE_CAP else null
                val bitmap = decodeOriented(sourceFile, exportEdge)
                val format = imageExportFormat(header)
                val extension = format.extension
                val output = File(sourceFile.parentFile, "${sourceFile.nameWithoutExtension}-bearbeitet.$extension")
                val exportContext = kotlin.coroutines.coroutineContext
                try {
                    BitmapRecipeRenderer.export(
                        bitmap, editor.recipe, sourceFile, output, format, sourceIsOriented = true,
                        shouldCancel = { !exportContext.isActive },
                        onProgress = { progress -> mutableUiState.value = mutableUiState.value.copy(exportProgress = progress) }
                    )
                } finally {
                    bitmap.recycle()
                }
                mutableUiState.value = mutableUiState.value.copy(exportProgress = null, exportedFile = output)
            } catch (_: CancellationException) {
                mutableUiState.value = mutableUiState.value.copy(exportProgress = null)
            } catch (_: Exception) {
                mutableUiState.value = mutableUiState.value.copy(exportProgress = null, error = true)
            }
        }
    }

    fun cancelExport() { exportJob?.cancel() }

    private fun publishAndRender() {
        mutableUiState.value = snapshot(originalPreview = sourcePreview, unknown = mutableUiState.value.unknownOperations)
        requestPreview(immediate = false)
    }

    private fun requestPreview(immediate: Boolean) {
        renderJob?.cancel()
        val recipe = if (cropping) EditRecipe(editor.recipe.operations.filterNot { it is CropOperation })
            else editor.recipe
        if (recipe.operations.isEmpty()) {
            mutableUiState.value = snapshot(sourcePreview, sourcePreview, mutableUiState.value.unknownOperations)
            return
        }
        renderJob = viewModelScope.launch {
            if (!immediate) delay(PREVIEW_DEBOUNCE_MILLIS)
            val naturalSize = RecipeRenderer.outputSize(
                ImageSize(sourcePreview.width, sourcePreview.height), recipe
            )
            val size = fitInside(naturalSize.width, naturalSize.height, previewEdge)
            val bitmap = try {
                withContext(Dispatchers.Default) {
                    val renderContext = kotlin.coroutines.coroutineContext
                    BitmapRecipeRenderer.render(sourcePreview, recipe, ImageSize(size.first, size.second),
                        shouldCancel = { !renderContext.isActive })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the last good preview rather than crash on a step the renderer refuses.
                e.printStackTrace()
                return@launch
            }
            mutableUiState.value = snapshot(bitmap, sourcePreview, mutableUiState.value.unknownOperations)
        }
    }

    private fun snapshot(
        preview: Bitmap? = mutableUiState.value.preview,
        originalPreview: Bitmap? = mutableUiState.value.originalPreview,
        unknown: Boolean
    ) = mutableUiState.value.copy(
        preview = preview, originalPreview = originalPreview, recipe = editor.recipe,
        dirty = editor.isDirty, canUndo = editor.canUndo, canRedo = editor.canRedo,
        loading = preview == null, error = false, unknownOperations = unknown
    )
}

private suspend fun ImageEditorViewModel.decodeOriented(file: File, maxEdge: Int?): Bitmap {
    val application = getApplication<Application>()
    val request = ImageRequest.Builder(application)
        .data(file)
        .size(if (maxEdge == null) coil.size.Size.ORIGINAL else coil.size.Size(maxEdge, maxEdge))
        .scale(Scale.FIT)
        .allowHardware(false)
        .build()
    val result = Coil.imageLoader(application).execute(request)
    require(result is SuccessResult) { "Picture decode failed" }
    return result.drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
}

private fun fitInside(width: Int, height: Int, edge: Int): Pair<Int, Int> {
    val scale = minOf(1f, edge.toFloat() / maxOf(width, height))
    return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
}

private fun File.readHeader(): ByteArray = inputStream().buffered().use { input ->
    val header = ByteArray(64)
    val size = input.read(header)
    if (size <= 0) byteArrayOf() else header.copyOf(size)
}

private const val EXPORT_EDGE_CAP = 4096
private const val PREVIEW_DEBOUNCE_MILLIS = 30L
