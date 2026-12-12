/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    private var renderJob: Job? = null
    private var exportJob: Job? = null
    private var cropping = false

    fun initialize(file: File) {
        if (::sourceFile.isInitialized) return
        sourceFile = file
        store = EditRecipeStore(File(getApplication<Application>().noBackupFilesDir, "image-edit-recipes").toPath())
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val loadedRecipe = store.load(file.toPath())
                    Triple(decodeOriented(file, PREVIEW_EDGE), loadedRecipe?.recipe ?: EditRecipe(emptyList()),
                        loadedRecipe?.unknownOperationTypes?.isNotEmpty() == true)
                }
                sourcePreview = loaded.first
                editor = ImageEditorState(loaded.second)
                mutableUiState.value = snapshot(originalPreview = sourcePreview, unknown = loaded.third)
                requestPreview(immediate = true)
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
                val bitmap = decodeBitmap(sourceFile, null, orient = false)
                val format = if (sourceFile.extension.equals("png", true)) ImageExportFormat.PNG else ImageExportFormat.JPEG
                val extension = if (format == ImageExportFormat.PNG) "png" else "jpg"
                val output = File(sourceFile.parentFile, "${sourceFile.nameWithoutExtension}-bearbeitet.$extension")
                val exportContext = kotlin.coroutines.coroutineContext
                BitmapRecipeRenderer.export(
                    bitmap, editor.recipe, sourceFile, output, format,
                    shouldCancel = { !exportContext.isActive },
                    onProgress = { progress -> mutableUiState.value = mutableUiState.value.copy(exportProgress = progress) }
                )
                bitmap.recycle()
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
        renderJob = viewModelScope.launch {
            if (!immediate) delay(PREVIEW_DEBOUNCE_MILLIS)
            val size = fitInside(sourcePreview.width, sourcePreview.height, PREVIEW_EDGE)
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

private fun decodeOriented(file: File, maxEdge: Int?): Bitmap = decodeBitmap(file, maxEdge, orient = true)

private fun decodeBitmap(file: File, maxEdge: Int?, orient: Boolean): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    if (maxEdge != null) while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxEdge * 2) sample *= 2
    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }))
    if (!orient) return bitmap
    val exif = ExifInterface(file)
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        if (exif.rotationDegrees != 0) postRotate(exif.rotationDegrees.toFloat())
    }
    if (matrix.isIdentity) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}

private fun fitInside(width: Int, height: Int, edge: Int): Pair<Int, Int> {
    val scale = minOf(1f, edge.toFloat() / maxOf(width, height))
    return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
}

private const val PREVIEW_EDGE = 1600
private const val PREVIEW_DEBOUNCE_MILLIS = 30L
