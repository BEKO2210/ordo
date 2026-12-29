/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.probeFallbackImageFormat
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.cutoutAlpha
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.filejob.userMessageRes
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.LargeDrafts
import me.zhanghai.android.files.util.utf8Prefix
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ImageEditorUiState(
    val preview: Bitmap? = null,
    /** While showing a quick pass, lay it out at the size of the full pass. */
    val fullPreviewSize: ImageSize? = null,
    val originalPreview: Bitmap? = null,
    val recipe: EditRecipe = EditRecipe(emptyList()),
    val dirty: Boolean = false,
    val saving: Boolean = false,
    val saveResult: ImageSaveResult? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val loading: Boolean = true,
    val exportProgress: Float? = null,
    val exportedFile: File? = null,
    val error: Boolean = false,
    /** The export was refused: the picture is too large for its original size. */
    val exportTooLarge: Boolean = false,
    val unknownOperations: Boolean = false,
    // The saved edit could not be read (damaged, or from a newer version): the original is shown instead.
    val savedRecipeUnreadable: Boolean = false,
    val draftUnreadable: Boolean = false,
    val looks: List<LookPreview> = emptyList(),
    val savedLooks: List<SavedLookPreview> = emptyList(),
    val lookBasePreview: Bitmap? = null,
    val histogram: Histogram? = null,
    val clippingOverlay: ClippingOverlay? = null,
    val rendering: Boolean = false,
    val writingDraft: Boolean = false,
    val hasAi: Boolean = false,
    val changedGeometry: Boolean = false,
    val undoName: Int? = null,
    val redoName: Int? = null,
    val completedStep: Int? = null,
    val savedCopy: Boolean = false,
    val failureMessage: Int = R.string.image_editor_error,
    val exportTitle: Int = R.string.image_editor_exporting,
    /** The AI cut-out's selection over the preview, null without one. */
    val cutoutOverlay: ClippingOverlay? = null,
    /** An AI model is working on the preview (the cut-out's taps). */
    val aiBusy: Boolean = false
)

data class ImageSaveResult(val failure: Exception?)

data class LookPreview(val lutId: String, val key: String?, val title: String, val bitmap: Bitmap?)

data class SavedLookPreview(val look: SavedLook, val bitmap: Bitmap?)

class ImageEditorViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
) : AndroidViewModel(application) {
    internal var aiStepSession: me.zhanghai.android.files.editor.image.studio.AiStepSession? = null
    private val mutableUiState = MutableStateFlow(ImageEditorUiState())
    val uiState: StateFlow<ImageEditorUiState> = mutableUiState.asStateFlow()

    private lateinit var sourceFile: File
    private lateinit var store: EditRecipeStore
    private lateinit var lutStore: LutStore
    private lateinit var savedLookStore: SavedLookStore
    private var savedLooks: List<SavedLookPreview> = emptyList()
    private lateinit var editor: ImageEditorState
    private lateinit var draft: ImageSessionDraft
    private var revision = 0L
    private var hasSession = false
    private var privateSource = true
    private val draftLock = Mutex()
    private var checkpoint: Job? = null
    private var switching = false
    private var aiRunning = false
    private lateinit var openedSource: Bitmap
    private lateinit var sourcePreview: Bitmap
    private lateinit var sourceAnalysis: PreviewAnalysis
    private var previewEdge = 0
    private var renderJob: Job? = null
    @Volatile private var exportJob: Job? = null
    private var looksJob: Job? = null
    private var looks: List<LookPreview> = emptyList()
    private val importedLooks = linkedMapOf<String, LookPreview>()
    private var pendingLut: LutOperation? = null
    private var lookBasePreview: Bitmap? = null
    private var lookPreviewRecipe: EditRecipe? = null
    private val lookPreviewCache = mutableMapOf<String, Bitmap>()
    private val lookPreviewEdge get() = if (Settings.isNewDesign) LOOK_CARD_EDGE else LOOK_PREVIEW_EDGE
    private var lookPreviewsActive = false
    private var cropping = false
    private var keepUnreadableBackup = false

    private inline fun <T> readEdit(onFailure: () -> Unit, read: () -> T): T? {
        try {
            return read()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(AI_TAG, "Cannot restore edit", e)
        } catch (e: OutOfMemoryError) {
            Log.w(AI_TAG, "Edit too large to restore", e)
        }
        onFailure()
        return null
    }

    fun initialize(file: File, previewEdge: Int, draftJson: String? = null, draftFileName: String? = null) {
        if (::sourceFile.isInitialized) return
        require(previewEdge > 0)
        this.previewEdge = previewEdge
        sourceFile = file
        store = EditRecipeStore(File(getApplication<Application>().applicationInfo.dataDir, "no_backup/image-edit-recipes").toPath())
        lutStore = LutStore(File(getApplication<Application>().applicationInfo.dataDir, "no_backup/image-edit-luts")) // path only: initialize runs on the main thread
        savedLookStore = SavedLookStore(File(getApplication<Application>().applicationInfo.dataDir, "no_backup/image-edit-looks"))
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    var draftUnreadable = false
                    val warn = { draftUnreadable = true }
                    val text = draftJson ?: draftFileName?.let { readEdit(warn) { ImageEditorDrafts.readRequired(it) } }
                    val token = text?.takeIf { it.startsWith("ai-") }?.substringBefore('\n')
                    privateSource = getApplication<Application>().isAppPrivateFile(file.path)
                    val session = if (token == null) null else readEdit(warn) {
                        check(!privateSource)
                        ImageSessionDraft(getApplication(), token, draftLock)
                    }
                    draft = session ?: ImageSessionDraft(getApplication(), lock = draftLock)
                    if (session != null) {
                        readEdit(warn) { session.savedPicture(file) }?.let { output ->
                            mutableUiState.update { it.copy(loading = false, savedCopy = true, exportedFile = output) }
                            return@withContext null
                        }
                    }
                    // A recipe this version cannot read must not lock the picture out of the editor.
                    val protect = { keepUnreadableBackup = true }
                    val loadedRecipe = readEdit(protect) { store.load(file.toPath()) }
                    // No room for the built-in looks: the picture can still be edited without them.
                    val builtIns = try {
                        lutStore.ensureBuiltInLooks()
                    } catch (e: Exception) {
                        Log.w("ImageEditorViewModel", "No built-in looks", e)
                        emptyList()
                    }
                    var recipe = loadedRecipe?.recipe ?: EditRecipe(emptyList())
                    val initialLooks = builtIns.map { LookPreview(it.lutId, it.key, it.key, null) }.toMutableList()
                    recipe.operations.filterIsInstance<LutOperation>().lastOrNull()?.let { operation ->
                        if (initialLooks.none { it.lutId == operation.lutId }) {
                            lutStore.resolve(operation.lutId)?.let { lut ->
                                initialLooks += LookPreview(operation.lutId, null,
                                    lut.title?.takeIf(String::isNotBlank) ?: operation.lutId.take(12), null)
                            }
                        }
                    }
                    var missingLut = recipe.operations.filterIsInstance<LutOperation>()
                        .any { !lutStore.contains(it.lutId) }
                    val original = decodeOriented(file, previewEdge)
                    fun render(base: Bitmap, edit: EditRecipe): Bitmap {
                        if (edit.operations.isEmpty()) return base
                        val size = RecipeRenderer.outputSize(ImageSize(base.width, base.height), edit)
                        val (width, height) = fitInside(size.width, size.height, previewEdge)
                        return BitmapRecipeRenderer.render(base, edit, ImageSize(width, height), lutResolver = lutStore,
                            onMissingLut = { missingLut = true })
                    }
                    var history: ImageHistory? = null
                    var unsaved: EditRecipe? = null
                    var base = original
                    val restored = if (text == null || token != null && session == null) null else readEdit(warn) {
                        val steps = session?.readHistory(file, text.substringAfter('\n', "").ifEmpty { null }, warn)
                        val current = steps?.let { it.steps[it.cursor] }
                        val edit = current?.recipe ?: EditRecipe.parse(text).recipe
                        val picture = current?.base?.let { draft.preview(it, previewEdge) } ?: original
                        render(picture, edit).also {
                            history = steps
                            unsaved = edit
                            base = picture
                        }
                    }
                    if (session != null && history == null) draft = ImageSessionDraft(getApplication(), lock = draftLock)
                    val rendered = restored ?: readEdit(protect) { render(original, recipe) } ?: run {
                        recipe = EditRecipe(emptyList())
                        original
                    }
                    LoadedEditor(
                        base, original, rendered, history, recipe,
                        loadedRecipe?.unknownOperationTypes?.isNotEmpty() == true || missingLut,
                        unsaved, draftUnreadable,
                        initialLooks,
                        savedLookStore.list().map { SavedLookPreview(it, null) }
                    )
                } ?: return@launch
                openedSource = loaded.original
                sourcePreview = loaded.preview
                sourceAnalysis = withContext(Dispatchers.Default) { analyzePreview(sourcePreview, source = true) }
                val analysis = if (loaded.rendered === sourcePreview) sourceAnalysis else
                    withContext(Dispatchers.Default) { analyzePreview(loaded.rendered) }
                looks = loaded.looks.filterNot { it.lutId in importedLooks } + importedLooks.values
                savedLooks = loaded.savedLooks
                // Unsaved edits that survived process death (see draftJson) replace the saved recipe but keep it as the baseline.
                editor = ImageEditorState(loaded.draft ?: loaded.recipe, loaded.recipe,
                    ImageSize(openedSource.width, openedSource.height))
                loaded.history?.let {
                    editor.load(it)
                    revision = it.revision
                    hasSession = true
                }
                pendingLut?.let {
                    pendingLut = null
                    editor.set(it)
                    editor.endChange()
                    revision++
                }
                val changed = editor.recipe != (loaded.draft ?: loaded.recipe)
                if (hasSession && draft.persistedRevision < revision) persistHistory()
                mutableUiState.update {
                    it.snapshot(loaded.rendered, openedSource, loaded.unknown, analysis)
                        .copy(savedRecipeUnreadable = keepUnreadableBackup, draftUnreadable = loaded.draftUnreadable)
                }
                if (changed || cropping) requestPreview(immediate = true)
                // Looks was opened before the picture was there.
                if (lookPreviewsActive) prepareLookPreviews()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AI_TAG, "Cannot open edit", e)
                mutableUiState.update { it.copy(loading = false, error = true) }
            } catch (_: OutOfMemoryError) {
                if (!::editor.isInitialized && ::sourcePreview.isInitialized) sourcePreview.recycle()
                mutableUiState.update { it.copy(loading = false, error = true) }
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
        if (::editor.isInitialized) editor.setGeometrySession(active)
        if (!::editor.isInitialized) return
        requestPreview(immediate = true)
    }

    // −/+ and the ruler are live before the picture has loaded (monkey seed 1213); until then there is nothing to edit.
    fun beginChange() {
        if (editable) editor.beginChange()
    }

    /** Closes a change left open, such as a held −/+ whose view went away before the finger lifted. */
    fun endChange() {
        if (!editable) return
        editor.endChange()
        publishAndRender()
    }

    fun set(operation: EditOperation, final: Boolean = true) {
        if (!editable) return
        editor.set(operation)
        if (final) editor.endChange()
        publishAndRender()
    }

    fun addLocal(operation: LocalAdjustmentOperation): Int {
        if (!editable) return -1
        val index = editor.addLocal(operation)
        publishAndRender()
        return index
    }

    fun updateLocal(index: Int, operation: LocalAdjustmentOperation, final: Boolean = true) {
        if (!editable) return
        if (!final) editor.beginChange()
        editor.updateLocal(index, operation, final)
        publishAndRender()
    }

    fun updateHeal(operation: HealOperation, final: Boolean = true) {
        if (!editable) return
        if (!final) editor.beginChange()
        editor.updateHeal(operation, final)
        publishAndRender()
    }

    /** Moves a layer up or down the stack; returns its new index. */
    fun moveLocal(index: Int, direction: Int): Int {
        if (!editable) return index
        val moved = editor.moveLocal(index, direction)
        publishAndRender()
        return moved
    }

    fun removeLocal(index: Int) {
        if (!editable) return
        editor.removeLocal(index)
        publishAndRender()
    }

    internal val currentStep get() = if (isLoaded) editor.current else null
    private val editable get() = isLoaded && !switching && !aiRunning &&
        uiState.value.exportProgress == null && !uiState.value.savedCopy

    fun undo() {
        if (!editable) return
        editor.endChange()
        editor.previous?.let { moveTo(it) { editor.undo() } }
    }

    fun redo() {
        if (!editable) return
        editor.endChange()
        editor.next?.let { moveTo(it) { editor.redo() } }
    }

    fun reset() = restore(ImageStep(null, EditRecipe(emptyList())))

    internal fun restore(step: ImageStep) {
        if (editable) moveTo(step) { editor.restoreStep(step) }
    }

    private fun moveTo(target: ImageStep, change: () -> Unit) {
        if (uiState.value.saving && target.base != editor.current.base) return
        if (target.base == editor.current.base) {
            change()
            publishAndRender()
            return
        }
        switching = true
        renderJob?.cancel()
        mutableUiState.update { it.copy(loading = true) }
        viewModelScope.launch {
            try {
                val (preview, analysis) = withContext(ioDispatcher) {
                    val picture = target.base?.let { draft.preview(it, previewEdge) } ?: openedSource
                    picture to analyzePreview(picture, source = true)
                }
                change()
                switchSource(preview, analysis)
                publishAndRender()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AI_TAG, "Cannot load step", e)
                mutableUiState.update { it.copy(error = true, loading = false, rendering = false) }
            } catch (_: OutOfMemoryError) {
                mutableUiState.update { it.copy(error = true, loading = false, rendering = false) }
            } finally {
                switching = false
            }
        }
    }

    private fun switchSource(preview: Bitmap, analysis: PreviewAnalysis) {
        sourcePreview = preview
        sourceAnalysis = analysis
        quickSourceFor = null
        looksJob?.cancel()
        lookBasePreview = null
        lookPreviewRecipe = null
        lookPreviewCache.clear()
        looks = looks.map { it.copy(bitmap = null) }
        savedLooks = savedLooks.map { it.copy(bitmap = null) }
        eraseStrokes = BrushMask()
    }

    // The card uses the same source analysis as both buttons. A small thumbnail can lose
    // isolated highlights or change the apparent saturation, enough to select another recipe.
    internal val automaticHint: EditRecipe
        get() = EditRecipe(sourceAnalysis.automatic.filterNot { it.isNeutral() || it in editor.recipe.operations })

    fun autoAdjust() {
        if (!::sourceAnalysis.isInitialized || !editable) return
        editor.applyAuto(sourceAnalysis.automatic)
        publishAndRender()
    }

    fun clearLook() {
        if (!editable) return
        editor.remove("lut")
        publishAndRender()
    }

    fun setLookPreviewsActive(active: Boolean) {
        lookPreviewsActive = active
        if (!active) looksJob?.cancel()
    }

    fun prepareLookPreviews(immediate: Boolean = true) {
        if (!::editor.isInitialized) return
        lookPreviewsActive = true
        // The new design has all tiles at once, before their pictures are ready.
        if (Settings.isNewDesign) mutableUiState.update { it.copy(looks = looks, savedLooks = savedLooks) }
        val baseRecipe = lookPreviewBaseRecipe(editor.recipe)
        val sameBase = baseRecipe == lookPreviewRecipe
        if (sameBase && lookBasePreview != null &&
            looks.all { lookPreviewCache[it.lutId] != null } &&
            savedLooks.all { lookPreviewCache[savedLookKey(it.look)] != null }) {
            val cached = looks.map { it.copy(bitmap = lookPreviewCache[it.lutId]) }
            looks = cached
            savedLooks = savedLooks.map { it.copy(bitmap = lookPreviewCache[savedLookKey(it.look)]) }
            mutableUiState.update { it.copy(
                looks = cached, savedLooks = savedLooks, lookBasePreview = lookBasePreview
            ) }
            return
        }
        if (!sameBase) {
            lookBasePreview = null
            lookPreviewCache.clear()
        }
        val cachedBase = lookBasePreview
        val cachedLooks = lookPreviewCache.toMap()
        looksJob?.cancel()
        looksJob = viewModelScope.launch {
            if (!immediate) delay(LOOK_PREVIEW_DEBOUNCE_MILLIS)
            val dimensions = RecipeRenderer.outputSize(ImageSize(sourcePreview.width, sourcePreview.height), baseRecipe)
            val size = fitInside(dimensions.width, dimensions.height, lookPreviewEdge)
            val lookList = looks
            val savedList = savedLooks
            val sourceSize = ImageSize(sourcePreview.width, sourcePreview.height)
            val rendered = try {
                withContext(Dispatchers.Default) {
                    val renderContext = kotlin.coroutines.coroutineContext
                    val base = cachedBase ?: BitmapRecipeRenderer.render(
                        sourcePreview, baseRecipe, ImageSize(size.first, size.second),
                        shouldCancel = { !renderContext.isActive }, lutResolver = lutStore)
                    val choices = lookList.map { look ->
                        val recipe = EditRecipe(baseRecipe.operations + LutOperation(look.lutId, 1f))
                        val bitmap = cachedLooks[look.lutId] ?: BitmapRecipeRenderer.render(
                            sourcePreview, recipe, ImageSize(size.first, size.second),
                            shouldCancel = { !renderContext.isActive }, lutResolver = lutStore)
                        look.copy(bitmap = bitmap)
                    }
                    // shortcut: an own Look is previewed on the edit without its LUT, like the built-in ones; a Look
                    // without a LUT applied to an edit with one shows that LUT on the picture but not on the tile.
                    val saved = savedList.map { preview ->
                        val bitmap = cachedLooks[savedLookKey(preview.look)] ?: BitmapRecipeRenderer.render(
                            sourcePreview, applyLook(baseRecipe, preview.look.recipe, sourceSize),
                            ImageSize(size.first, size.second),
                            shouldCancel = { !renderContext.isActive }, lutResolver = lutStore)
                        preview.copy(bitmap = bitmap)
                    }
                    Triple(base, choices, saved)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } catch (_: OutOfMemoryError) {
                null
            } ?: return@launch
            lookPreviewRecipe = baseRecipe
            lookBasePreview = rendered.first
            if (!sameBase) lookPreviewCache.clear()
            rendered.second.forEach { look -> look.bitmap?.let { lookPreviewCache[look.lutId] = it } }
            rendered.third.forEach { look -> look.bitmap?.let { lookPreviewCache[savedLookKey(look.look)] = it } }
            looks = rendered.second
            // Looks saved, renamed or deleted meanwhile keep their place; only the pictures come from this render.
            savedLooks = savedLooks.map { current ->
                current.copy(bitmap = lookPreviewCache[savedLookKey(current.look)])
            }
            mutableUiState.update { it.copy(
                looks = rendered.second, savedLooks = savedLooks, lookBasePreview = rendered.first
            ) }
        }
    }

    fun importLut(uri: Uri, displayName: String, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    require(displayName.endsWith(".cube", ignoreCase = true))
                    val input = requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri))
                    val id = lutStore.import(input)
                    val title = lutStore.resolve(id)?.title?.takeIf(String::isNotBlank)
                        ?: displayName.substringBeforeLast('.')
                    LookPreview(id, null, title, null)
                }
            }
            imported.onSuccess { look ->
                importedLooks[look.lutId] = look
                looks = looks.filterNot { it.lutId == look.lutId } + look
                if (::editor.isInitialized) {
                    set(LutOperation(look.lutId, 1f))
                    prepareLookPreviews()
                } else {
                    pendingLut = LutOperation(look.lutId, 1f)
                }
            }
            onComplete(imported.isSuccess)
        }
    }

    /** Whether the edit holds anything an own Look could keep. */
    fun canSaveLook(): Boolean = ::editor.isInitialized && lookRecipe(editor.recipe).operations.isNotEmpty()

    /** Saves the edit's picture-independent steps as a Look named [name]; [onComplete] gets whether it worked. */
    fun saveLook(name: String, onComplete: (Boolean) -> Unit = {}) {
        if (!::editor.isInitialized) return onComplete(false)
        val recipe = editor.recipe
        changeSavedLooks(onComplete) { savedLookStore.save(name, recipe) }
    }

    fun renameLook(id: String, name: String, onComplete: (Boolean) -> Unit = {}) =
        changeSavedLooks(onComplete) { savedLookStore.rename(id, name) }

    fun deleteLook(id: String, onComplete: (Boolean) -> Unit = {}) =
        changeSavedLooks(onComplete) { savedLookStore.delete(id) }

    fun applySavedLook(look: SavedLook) {
        if (!editable) return
        editor.setAll(look.recipe.operations)
        publishAndRender()
    }

    private fun changeSavedLooks(onComplete: (Boolean) -> Unit, change: () -> Unit) {
        if (!::savedLookStore.isInitialized) return onComplete(false)
        viewModelScope.launch {
            val listed = withContext(Dispatchers.IO) {
                runCatching { change(); savedLookStore.list() }
            }
            listed.onSuccess { list ->
                // A renamed Look keeps its picture; the name is not part of the cache key.
                savedLooks = list.map { SavedLookPreview(it, lookPreviewCache[savedLookKey(it)]) }
                mutableUiState.update { it.copy(savedLooks = savedLooks) }
                if (lookPreviewsActive) prepareLookPreviews()
            }
            onComplete(listed.isSuccess)
        }
    }

    /** False while the picture and a draft that survived process death are still being read. */
    val isLoaded: Boolean
        get() = ::editor.isInitialized

    fun draftJson(): String? = when {
        uiState.value.savedCopy -> draft.token
        !isLoaded -> null
        hasSession || aiRunning -> {
            if (draft.persistedRevision >= revision) draft.token
            else draft.snapshot(sourceFile, editor.history(revision), hasSession)
        }
        editor.isDirty -> editor.recipe.toJson()
        else -> null
    }

    @OptIn(DelicateCoroutinesApi::class)
    internal fun discardDraft(restored: String?, previous: String? = null) {
        val session = if (::draft.isInitialized) draft else null
        GlobalScope.launch(ioDispatcher) {
            draftLock.withLock {
                if (session != null) session.discard()
                else ImageSessionDraft.discardRestored(getApplication(), restored)
                ImageEditorDrafts.delete(previous)
            }
        }
    }

    fun save() {
        if (mutableUiState.value.saving || switching || uiState.value.exportProgress != null || uiState.value.savedCopy) return
        if (!::editor.isInitialized) {
            mutableUiState.update { it.copy(saveResult = ImageSaveResult(IllegalStateException("Picture not loaded"))) }
            return
        }
        if (editor.current.base != null) {
            export(ImageExportOptions(stripMetadata = ImageExportOptionsStore.read().stripMetadata), save = true)
            return
        }
        mutableUiState.update { it.copy(saving = true, saveResult = null) }
        viewModelScope.launch {
            while (true) {
                val recipe = editor.recipe
                val failure = withContext(ioDispatcher) {
                    try {
                        store.save(sourceFile.toPath(), recipe, keepUnreadableBackup)
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        e
                    }
                }
                if (failure == null) {
                    keepUnreadableBackup = false
                    editor.markSaved(recipe)
                    ImageRecipeChanges.notifyChanged()
                    if (editor.recipe != recipe) continue
                }
                mutableUiState.update {
                    it.copy(saving = false, dirty = editor.isDirty, saveResult = ImageSaveResult(failure))
                }
                break
            }
        }
    }

    fun consumeSaveResult() {
        mutableUiState.update { it.copy(saveResult = null) }
    }

    /** The export result and a failure are shown once; the fragment clears them after showing. */
    fun consumeMessages() {
        // Atomic: export progress and results are written from other threads at the same time.
        mutableUiState.update {
            if (it.exportedFile != null || it.error || it.exportTooLarge) {
                it.copy(exportedFile = if (it.savedCopy) it.exportedFile else null, error = false, exportTooLarge = false, failureMessage = R.string.image_editor_error)
            } else it
        }
    }

    internal fun share(model: me.zhanghai.android.files.viewer.image.EditedShareViewModel) {
        if (editable && !uiState.value.saving) model.shareStep(sourceFile, editor.current, draft)
    }

    fun export(options: ImageExportOptions) = export(options, save = false)

    private fun export(options: ImageExportOptions, save: Boolean) {
        if (!isLoaded || switching || uiState.value.saving || uiState.value.savedCopy || aiRunning) return
        if (editor.current.base != null && uiState.value.exportProgress != null) return
        exportJob?.cancel()
        val step = editor.current
        val running = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val job = coroutineContext[Job]!!
            try {
                val output = exportStep(
                    getApplication(), sourceFile, step, draft, lutStore, options, save = save,
                    // A read-only source folder (SD card, another app's folder) cannot take the copy: use Pictures instead of failing.
                    output = { extension -> exportFiles(
                        exportDirectory(sourceFile.parentFile,
                            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)),
                        sourceFile.nameWithoutExtension, extension
                    ) },
                    onProgress = { progress -> updateExport(job) { it.copy(exportProgress = progress) } },
                    onMissingLut = { updateExport(job) { it.copy(unknownOperations = true) } }
                )
                finishExport(output, job, save)
            } catch (_: CancellationException) {
                // A restarted export owns progress; clearing here would hide the new job's dialog.
                updateExport(job, allowCancelled = true) { it.copy(exportProgress = null) }
            } catch (_: ExportTooLargeException) {
                updateExport(job, allowCancelled = true) { it.copy(exportProgress = null, exportTooLarge = true) }
            } catch (e: Exception) {
                Log.e(AI_TAG, "Export failed", e)
                updateExport(job, allowCancelled = true) { it.copy(exportProgress = null, error = true,
                    failureMessage = e.userMessageRes() ?: R.string.image_editor_error) }
            } catch (_: OutOfMemoryError) {
                // A picture too large for this device's memory says so instead of closing the app.
                updateExport(job, allowCancelled = true) { it.copy(exportProgress = null, error = true) }
            }
        }
        exportJob = running
        mutableUiState.update { it.copy(exportProgress = 0f, exportedFile = null, exportTitle = R.string.image_editor_exporting) }
        running.invokeOnCompletion { error ->
            if (error is CancellationException) updateExport(running, allowCancelled = true) { it.copy(exportProgress = null) }
        }
        running.start()
    }

    private suspend fun finishExport(output: File, job: Job, save: Boolean) {
        var published = false
        try {
            if (!job.isActive || exportJob !== job) throw CancellationException()
            me.zhanghai.android.files.provider.linux.media.MediaScanner.scanPaths(listOf(output.path))
            if (save) {
                draftLock.withLock {
                    job.ensureActive()
                    withContext(NonCancellable) {
                        published = true
                        draft.finish()
                    }
                }
            }
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (!save && (!job.isActive || exportJob !== job)) throw CancellationException()
                mutableUiState.update { it.copy(exportProgress = null, exportedFile = output, savedCopy = save, dirty = !save && it.dirty) }
                published = true
            }
        } finally {
            if (!published) {
                if (!output.delete() && output.exists()) Log.w("ImageEditorViewModel", "Cannot remove cancelled export")
                me.zhanghai.android.files.provider.linux.media.MediaScanner.scanPaths(listOf(output.path))
            }
        }
    }

    private fun updateExport(
        job: Job?, allowCancelled: Boolean = false, update: (ImageEditorUiState) -> ImageEditorUiState
    ) {
        mutableUiState.update {
            when {
                job == null || exportJob !== job -> it
                job.isActive -> update(it)
                allowCancelled -> it.copy(exportProgress = null)
                else -> it
            }
        }
    }

    fun cancelExport() { exportJob?.cancel() }

    // One step at a time: closing a model while it runs ends the app in native code, and cancelling cannot stop a run.
    // So the three below are only touched on aiDispatcher, where a close waits for the run before it.
    private val aiDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var tapCutout: ImageAi.TapCutout? = null
    private var tapCutoutFor: Bitmap? = null
    private val cutoutPoints = mutableListOf<Pair<Float, Float>>()
    private var cutoutMode = AiMode.TAP
    private var cutoutMask: FloatArray? = null
    private var cutoutMaskSize = 0 to 0
    private var aiJob: Job? = null

    /** The painted area of the object eraser; kept here so it survives a rotation. */
    var eraseStrokes = BrushMask()

    /** Adds a tap at [x], [y] (0..1 of the preview) to the cut-out and shows what it selects. */
    fun cutoutTap(x: Float, y: Float) {
        if (!editable) return
        cutoutMode = AiMode.TAP
        // Record the tap before the job starts: a cancelled withContext never runs its block, and a later tap
        // would otherwise drop earlier ones that were only queued.
        cutoutPoints += x to y
        val points = cutoutPoints.toList()
        runOnPreview { picture ->
            if (tapCutoutFor !== picture) {
                tapCutout?.close()
                tapCutout = ImageAi.TapCutout(getApplication(), picture)
                tapCutoutFor = picture
            }
            tapCutout!!.mask(points)
        }
    }

    /** Selects the main subject with [model] (u2netp or BiRefNet). */
    fun cutoutAuto(model: ImageAiModel) {
        if (!editable) return
        cutoutMode = AiMode.SUBJECT
        cutoutPoints.clear()
        runOnPreview { picture ->
            closeTapCutoutNow()
            ImageAi.autoMask(getApplication(), model, picture)
        }
    }

    fun clearCutout() {
        aiJob?.cancel()
        closeTapCutout()
        cutoutMask = null
        mutableUiState.update { it.copy(cutoutOverlay = null, aiBusy = false) }
    }

    val hasCutout get() = cutoutMask != null

    fun saveCutout() {
        val mask = cutoutMask ?: return
        val (width, height) = cutoutMaskSize
        runAiStep(cutoutMode, R.string.image_editor_ai_saving_cutout) { picture, _, _ ->
            ImageAi.applyCutout(picture, mask, width, height)
            picture
        }
    }

    fun erase(model: ImageAiModel, painted: BrushMask = eraseStrokes) {
        val strokes = painted.takeIf { it.strokes.isNotEmpty() } ?: return
        runAiStep(AiMode.ERASE, R.string.image_editor_ai_erasing) { picture, _, _ ->
            ImageAi.erase(getApplication(), model, picture, strokes)
            picture
        }
    }

    fun upscale() {
        runAiStep(AiMode.UPSCALE, R.string.image_editor_ai_upscaling) { picture, cancel, progress ->
            ImageAi.upscale(getApplication(), picture, cancel, progress)
        }
    }

    private fun runOnPreview(step: (Bitmap) -> FloatArray) {
        aiJob?.cancel()
        mutableUiState.update { it.copy(aiBusy = true) }
        aiJob = viewModelScope.launch {
            try {
                renderJob?.join()
                val picture = uiState.value.preview ?: return@launch
                val started = SystemClock.elapsedRealtime()
                // Cancelled meanwhile: withContext throws, and the mask of a selection that is gone is not shown.
                val mask = withContext(aiDispatcher) { step(picture) }
                Log.i(AI_TAG, "mask in ${SystemClock.elapsedRealtime() - started} ms")
                showCutout(mask, picture.width, picture.height)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
                mutableUiState.update { it.copy(error = true, failureMessage = R.string.image_editor_ai_failed) }
            } catch (_: OutOfMemoryError) {
                mutableUiState.update { it.copy(error = true, failureMessage = R.string.image_editor_ai_failed) }
            } finally {
                // A cancelled step is followed by the next one or by clearCutout, which set it themselves.
                if (isActive) mutableUiState.update { it.copy(aiBusy = false) }
            }
        }
    }

    private fun showCutout(mask: FloatArray, width: Int, height: Int) {
        cutoutMask = mask
        cutoutMaskSize = width to height
        // The selection stays as it is, the rest is veiled.
        val veil = IntArray(mask.size) { ((255 - cutoutAlpha(mask[it])) * 160 / 255) shl 24 }
        mutableUiState.update { it.copy(cutoutOverlay = ClippingOverlay(width, height, veil)) }
    }

    // Not in viewModelScope: the model must also go when the editor is left.
    @OptIn(DelicateCoroutinesApi::class)
    private fun closeTapCutout() {
        // Here, on the main thread, where the taps are noted too.
        cutoutPoints.clear()
        GlobalScope.launch(aiDispatcher) { closeTapCutoutNow() }
    }

    private fun closeTapCutoutNow() {
        tapCutout?.close()
        tapCutout = null
        tapCutoutFor = null
    }

    fun consumeStep() {
        mutableUiState.update { it.copy(completedStep = null) }
    }

    private fun runAiStep(
        mode: AiMode, title: Int,
        step: (Bitmap, () -> Boolean, (Float) -> Unit) -> Bitmap
    ) {
        if (!editable || uiState.value.saving || uiState.value.aiBusy) return
        if (privateSource) {
            mutableUiState.update { it.copy(error = true, failureMessage = R.string.image_editor_ai_failed) }
            return
        }
        cutoutPoints.clear()
        editor.endChange()
        val before = editor.history(revision)
        val current = editor.current
        val changedGeometry = uiState.value.changedGeometry
        aiRunning = true
        mutableUiState.update { it.copy(exportProgress = 0f, exportTitle = title, exportedFile = null) }
        exportJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val job = coroutineContext[Job]!!
            val cancel = { !job.isActive }
            var completed: Int? = null
            try {
                draftLock.withLock {
                    withContext(ioDispatcher) {
                        check(!getApplication<Application>().isAppPrivateFile(sourceFile.path))
                        draft.prepare()
                        if (draft.persistedRevision < before.revision) {
                            draft.writeHistory(sourceFile, before, cancel)
                        }
                        withContext(aiDispatcher) { closeTapCutoutNow() }
                        val edited = draft.render(getApplication(), sourceFile, current, lutStore, mode,
                            onMissingLut = { mutableUiState.update { it.copy(unknownOperations = true) } })
                        val base = try {
                            ensureActive()
                            val result = step(edited, cancel) { progress ->
                                updateExport(job) { it.copy(exportProgress = progress) }
                            }
                            try {
                                ensureActive()
                                draft.writePixels(result, mode, cancel)
                            } finally {
                                if (result !== edited) result.recycle()
                            }
                        } finally {
                            if (!edited.isRecycled) edited.recycle()
                        }
                        var committed = false
                        try {
                            ensureActive()
                            val preview = draft.preview(base, previewEdge)
                            val analysis = analyzePreview(preview, source = true)
                            val next = ImageStep(base.copy(changedGeometry = changedGeometry), EditRecipe(emptyList()))
                            val history = ImageHistory(before.steps.take(before.cursor + 1) + next, before.cursor + 1,
                                before.revision + 1)
                            draft.writeHistory(sourceFile, history, cancel)
                            committed = true
                            withContext(NonCancellable + Dispatchers.Main.immediate) {
                                hasSession = true
                                revision = history.revision
                                editor.load(history)
                                switchSource(preview, analysis)
                                publishAndRender(persist = false)
                                completed = mode.done
                            }
                        } finally {
                            if (!committed) draft.remove(base)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: ExportTooLargeException) {
                mutableUiState.update { it.copy(exportTooLarge = true) }
            } catch (e: Exception) {
                Log.e(AI_TAG, "Image step failed", e)
                if (isActive) mutableUiState.update { it.copy(error = true,
                    failureMessage = e.userMessageRes() ?: R.string.image_editor_ai_failed) }
            } catch (_: OutOfMemoryError) {
                mutableUiState.update { it.copy(error = true, failureMessage = R.string.image_editor_ai_failed) }
            } finally {
                aiRunning = false
                mutableUiState.update { it.copy(exportProgress = null, completedStep = completed) }
            }
        }
    }

    private fun persistHistory() {
        val history = editor.history(revision)
        checkpoint?.cancel()
        mutableUiState.update { it.copy(writingDraft = true) }
        checkpoint = viewModelScope.launch {
            try {
                draftLock.withLock {
                    withContext(ioDispatcher) {
                        val context = coroutineContext
                        draft.prepare()
                        draft.writeHistory(sourceFile, history) { !context.isActive }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(AI_TAG, "Cannot keep image draft", e)
                mutableUiState.update { it.copy(error = true, failureMessage = e.userMessageRes() ?: R.string.image_editor_error) }
            } finally {
                if (isActive) mutableUiState.update { it.copy(writingDraft = false) }
            }
        }
    }

    override fun onCleared() {
        aiJob?.cancel()
        closeTapCutout()
        super.onCleared()
    }

    private fun publishAndRender(persist: Boolean = true) {
        if (persist) revision++
        if (hasSession && persist && !editor.changing) persistHistory()
        // A selection belongs to the picture it was made on.
        if (cutoutMask != null || aiJob?.isActive == true) clearCutout()
        mutableUiState.update { it.snapshot(unknown = it.unknownOperations) }
        requestPreview(immediate = false)
        if (lookPreviewsActive) prepareLookPreviews(immediate = false)
    }

    private fun requestPreview(immediate: Boolean) {
        renderJob?.cancel()
        // Without the crop, spots and masks move to where their content lies in the uncropped picture.
        val recipe = if (cropping) EditRecipe(keepOnContent(editor.recipe.operations,
            editor.recipe.operations.filterNot { it is CropOperation }, ImageSize(sourcePreview.width, sourcePreview.height)))
            else editor.recipe
        if (recipe.operations.isEmpty()) {
            mutableUiState.update { it.snapshot(
                sourcePreview, it.originalPreview, it.unknownOperations,
                sourceAnalysis
            ) }
            return
        }
        mutableUiState.update { it.copy(rendering = true) }
        renderJob = viewModelScope.launch {
            if (!immediate) delay(PREVIEW_DEBOUNCE_MILLIS)
            val naturalSize = RecipeRenderer.outputSize(
                ImageSize(sourcePreview.width, sourcePreview.height), recipe
            )
            val size = fitInside(naturalSize.width, naturalSize.height, previewEdge)
            // When the full preview takes longer than a blink, a coarse pass from a small copy of the source shows
            // every step at once and the full pass follows while the finger rests.
            if (!immediate && fullPreviewMillis > QUICK_PREVIEW_THRESHOLD_MILLIS) {
                val small = quickSource
                val quickSize = RecipeRenderer.outputSize(ImageSize(small.width, small.height), recipe)
                renderPreview(small, recipe, quickSize.width to quickSize.height)?.let { quick ->
                    mutableUiState.update {
                        it.snapshot(quick, it.originalPreview, it.unknownOperations,
                            fullPreviewSize = ImageSize(size.first, size.second))
                    }
                }
            }
            val started = SystemClock.uptimeMillis()
            val bitmap = renderPreview(sourcePreview, recipe, size) ?: return@launch
            fullPreviewMillis = SystemClock.uptimeMillis() - started
            val analysis = withContext(Dispatchers.Default) { analyzePreview(bitmap) }
            mutableUiState.update { it.snapshot(
                bitmap, it.originalPreview, it.unknownOperations, analysis
            ) }
        }
    }

    private var fullPreviewMillis = Long.MAX_VALUE
    private var quickSourceFor: Pair<Bitmap, Bitmap>? = null
    private val quickSource: Bitmap
        get() = quickSourceFor?.takeIf { it.first === sourcePreview }?.second ?: Bitmap.createScaledBitmap(
            sourcePreview, maxOf(1, sourcePreview.width / QUICK_PREVIEW_DIVISOR),
            maxOf(1, sourcePreview.height / QUICK_PREVIEW_DIVISOR), true
        ).also { quickSourceFor = sourcePreview to it }

    /** Null when the renderer refuses a step; the last good preview stays on screen then. */
    private suspend fun renderPreview(source: Bitmap, recipe: EditRecipe, size: Pair<Int, Int>): Bitmap? = try {
        withContext(Dispatchers.Default) {
            val renderContext = kotlin.coroutines.coroutineContext
            BitmapRecipeRenderer.render(source, recipe, ImageSize(size.first, size.second),
                shouldCancel = { !renderContext.isActive }, lutResolver = lutStore,
                onMissingLut = { mutableUiState.update { it.copy(unknownOperations = true) } })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(AI_TAG, "Cannot render preview", e)
        mutableUiState.update { it.copy(rendering = false, loading = false, error = true) }
        null
    } catch (_: OutOfMemoryError) {
        mutableUiState.update { it.copy(rendering = false, loading = false, error = true) }
        null
    }

    private fun ImageEditorUiState.snapshot(
        preview: Bitmap? = this.preview,
        originalPreview: Bitmap? = this.originalPreview,
        unknown: Boolean,
        analysis: PreviewAnalysis? = null,
        fullPreviewSize: ImageSize? = if (preview === this.preview) this.fullPreviewSize else null
    ) = copy(
        preview = preview, fullPreviewSize = fullPreviewSize, originalPreview = originalPreview, recipe = editor.recipe,
        rendering = analysis == null && rendering,
        hasAi = editor.current.base != null,
        changedGeometry = editor.current.base?.changedGeometry == true || editor.recipe.operations.any(EditOperation::isGeometry),
        undoName = editor.current.base?.takeIf { it != editor.previous?.base }?.mode?.done,
        redoName = editor.next?.base?.takeIf { it != editor.current.base }?.mode?.done,
        dirty = editor.isDirty && !savedCopy, canUndo = editor.canUndo, canRedo = editor.canRedo,
        loading = preview == null, unknownOperations = unknown,
        // Plain "looks" would be the state's own list, empty until every preview is made.
        looks = this@ImageEditorViewModel.looks, savedLooks = this@ImageEditorViewModel.savedLooks,
        lookBasePreview = lookBasePreview,
        histogram = analysis?.histogram ?: histogram,
        clippingOverlay = analysis?.clippingOverlay ?: clippingOverlay
    )
}

private val AiMode.done get() = when (this) {
    AiMode.ERASE -> R.string.image_editor_object_removed
    AiMode.TAP -> R.string.image_editor_cut_out
    AiMode.SUBJECT -> R.string.image_editor_background_removed
    AiMode.UPSCALE -> R.string.image_editor_enlarged
}

private data class LoadedEditor(
    val preview: Bitmap,
    val original: Bitmap,
    val rendered: Bitmap,
    val history: ImageHistory?,
    val recipe: EditRecipe,
    val unknown: Boolean,
    val draft: EditRecipe?,
    val draftUnreadable: Boolean,
    val looks: List<LookPreview>,
    val savedLooks: List<SavedLookPreview>
)

internal suspend fun exportStep(
    application: Application, sourceFile: File, step: ImageStep, draft: ImageSessionDraft?, lutStore: LutStore,
    options: ImageExportOptions, output: (String) -> Sequence<File>, onProgress: (Float) -> Unit,
    onMissingLut: (String) -> Unit, save: Boolean = false
): File {
    if (step.base == null) return exportEditedPicture(application, sourceFile, step.recipe, lutStore,
        options, output, onProgress, onMissingLut)
    requireNotNull(draft)
    return draft.lock.withLock {
        val result = draft.render(application, sourceFile, step, lutStore, maxEdge = options.size.maxEdge,
            progress = onProgress, onMissingLut = onMissingLut)
        try {
            val format = options.format.forPicture(result.hasTransparentPixel(), sourceFile.readHeader().isPngHeader())
            val context = kotlin.coroutines.coroutineContext
            context.ensureActive()
            BitmapRecipeRenderer.write(result, sourceFile, output(format.extension), format,
                stripMetadata = options.stripMetadata, beforePublish = { part, picture ->
                    if (save) draft.recordSave(sourceFile, part, picture)
                    context.ensureActive()
                })
        } finally {
            result.recycle()
        }
    }
}

internal val ImageEditorDrafts = LargeDrafts("image-editor-drafts")

private data class PreviewAnalysis(
    val histogram: Histogram, val clippingOverlay: ClippingOverlay, val automatic: List<EditOperation>
)

private fun analyzePreview(bitmap: Bitmap, source: Boolean = false): PreviewAnalysis {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    val sampled = IntArray(((bitmap.width + 1) / 2) * ((bitmap.height + 1) / 2))
    var sampledIndex = 0
    for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) {
        sampled[sampledIndex++] = pixels[y * bitmap.width + x]
    }
    val histogram = histogramOf(sampled, 1)
    // Check candidate recipes off the UI thread, once per source, never on a slider move.
    return PreviewAnalysis(
        histogram, clippingOverlayOf(bitmap.width, bitmap.height, pixels),
        if (source) autoAdjust(histogram) else emptyList()
    )
}

private fun clippingOverlayOf(width: Int, height: Int, pixels: IntArray): ClippingOverlay {
    val overlay = IntArray(pixels.size)
    pixels.forEachIndexed { index, color ->
        if (color ushr 24 == 0) return@forEachIndexed
        val red = color ushr 16 and 0xff
        val green = color ushr 8 and 0xff
        val blue = color and 0xff
        val luminance = (54 * red + 183 * green + 19 * blue + 128) ushr 8
        overlay[index] = when {
            luminance >= 254 -> 0x80ff3b30.toInt()
            luminance <= 1 -> 0x800066ff.toInt()
            else -> 0
        }
    }
    return ClippingOverlay(width, height, overlay)
}

/**
 * The names an export may take, in this order: `<name>-bearbeitet.<ext>`, `-bearbeitet-2`, `-3` … It takes the first that is
 * free once the picture is whole. The AI tools name their copies by their own [suffix].
 */
internal fun exportFiles(directory: File, name: String, extension: String, suffix: String = "bearbeitet"): Sequence<File> =
    generateSequence(1) { it + 1 }
        .map { if (it == 1) "-$suffix.$extension" else "-$suffix-$it.$extension" }
        // A file name has at most 255 bytes.
        .map { ending -> File(directory, name.utf8Prefix(255 - ending.toByteArray().size) + ending) }

/**
 * The edited copy of [sourceFile] in the format, size and metadata of [options], written to the first free name
 * [output] has for the extension. Shared by "Export a copy" and the viewer's Share of the edited version.
 */
internal suspend fun exportEditedPicture(
    application: android.content.Context,
    sourceFile: File,
    recipe: EditRecipe,
    lutStore: LutStore,
    options: ImageExportOptions,
    output: (extension: String) -> Sequence<File>,
    onProgress: (Float) -> Unit,
    onMissingLut: (String) -> Unit = {}
): File {
    val header = sourceFile.readHeader()
    val fallbackFormat = probeFallbackImageFormat(header) != null
    // What Android decodes itself is decoded at the chosen size, never twice at full size; full size is refused above
    // EXPORT_FULL_SIZE_MAX_PIXELS. The native fallback formats keep their safe cap.
    val exportEdge = if (fallbackFormat) EXPORT_EDGE_CAP else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(sourceFile.path, bounds)
        // An unknown size (-1 × -1) is left to the decoder.
        exportSampleSize(ImageSize(bounds.outWidth, bounds.outHeight), options.size.maxEdge)
        options.size.maxEdge
    }
    val bitmap = decodePictureOriented(application, sourceFile, exportEdge)
    val format = options.format.forPicture(bitmap.hasTransparentPixel(), header.isPngHeader())
    val exportContext = kotlin.coroutines.coroutineContext
    try {
        if (fallbackFormat && options.size.maxEdge == null) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.path, bounds)
            requireFullFallbackSize(bounds, bitmap)
        }
        return BitmapRecipeRenderer.export(
            bitmap, recipe, sourceFile, output(format.extension), format, sourceIsOriented = true,
            maxEdge = options.size.maxEdge, stripMetadata = options.stripMetadata,
            shouldCancel = { !exportContext.isActive }, onProgress = onProgress, lutResolver = lutStore,
            onMissingLut = onMissingLut
        )
    } finally {
        bitmap.recycle()
    }
}

internal fun requireFullFallbackSize(bounds: BitmapFactory.Options, bitmap: Bitmap) {
    val sourceEdge = maxOf(bounds.outWidth, bounds.outHeight)
    val decodedEdge = maxOf(bitmap.width, bitmap.height)
    if (sourceEdge > EXPORT_EDGE_CAP || (sourceEdge <= 0 && decodedEdge >= EXPORT_EDGE_CAP)) {
        throw ExportTooLargeException()
    }
}

private suspend fun ImageEditorViewModel.decodeOriented(file: File, maxEdge: Int?): Bitmap =
    decodePictureOriented(getApplication(), file, maxEdge)

/** Decodes through the shared Coil loader, so HEIC, AVIF and JPEG XL use the same fallback decoders everywhere. */
internal suspend fun decodePictureOriented(application: android.content.Context, file: File, maxEdge: Int?): Bitmap {
    val result = Coil.imageLoader(application).execute(pictureDecodeRequest(application, file, maxEdge))
    require(result is SuccessResult) { "Picture decode failed" }
    return result.drawable.toBitmap(config = Bitmap.Config.ARGB_8888)
}

internal fun pictureDecodeRequest(application: android.content.Context, file: File, maxEdge: Int?): ImageRequest =
    ImageRequest.Builder(application)
        .data(file)
        .size(if (maxEdge == null) coil.size.Size.ORIGINAL else coil.size.Size(maxEdge, maxEdge))
        .scale(Scale.FIT)
        // maxEdge is a cap: an explicit size would otherwise make Coil upscale a small picture to it, and every
        // render step after the decode would pay for the invented pixels (800 × 600 became 2048 × 1536 in the viewer).
        .precision(Precision.INEXACT)
        .allowHardware(false)
        // Callers recycle the result: it must never be the instance in Coil's memory cache.
        .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
        // Never looked up (cache off), but without it Coil's FileKeyer reads lastModified() on the main thread.
        .memoryCacheKey("picture-decode:${file.path}:$maxEdge")
        .build()

/** Cache key of an own Look's preview tile: its id and steps, so an edited file is drawn again. */
private fun savedLookKey(look: SavedLook) = "saved:${look.id}:${look.recipe.hashCode()}"

private fun fitInside(width: Int, height: Int, edge: Int): Pair<Int, Int> {
    val scale = minOf(1f, edge.toFloat() / maxOf(width, height))
    return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
}

internal fun File.readHeader(): ByteArray = inputStream().buffered().use { input ->
    val header = ByteArray(64)
    val size = input.read(header)
    if (size <= 0) byteArrayOf() else header.copyOf(size)
}

internal const val EXPORT_EDGE_CAP = 4096
private const val PREVIEW_DEBOUNCE_MILLIS = 30L
private const val QUICK_PREVIEW_DIVISOR = 3
private const val QUICK_PREVIEW_THRESHOLD_MILLIS = 120L
private const val LOOK_PREVIEW_DEBOUNCE_MILLIS = 150L
private const val LOOK_PREVIEW_EDGE = 96
/** The tall look cards of the new design. */
private const val LOOK_CARD_EDGE = 420

/** Beside the original when that folder takes files, otherwise [fallback] (created when missing). */
internal fun exportDirectory(sourceDirectory: File?, fallback: File): File =
    if (sourceDirectory != null && sourceDirectory.canWrite()) sourceDirectory else fallback.also { it.mkdirs() }

private const val AI_TAG = "ImageAi"
