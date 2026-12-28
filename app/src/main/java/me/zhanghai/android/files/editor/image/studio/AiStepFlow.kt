/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.view.Menu
import android.view.View
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.AiMode
import me.zhanghai.android.files.editor.image.BrushMask
import me.zhanghai.android.files.editor.image.ImageEditorUiState
import me.zhanghai.android.files.editor.image.ImageEditorViewModel
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.ImageAiModels

internal class AiStepSession(val mode: AiMode) {
    var bestQuality = false
    var copy: File? = null
    var earlier: BrushMask? = null
    var done = BrushMask()
}

/**
 * An AI step, one thing at a time: say on the photo what to do, then offer the one button that can do something now, then work,
 * then show the result, which a held finger compares with the photo before. The states never mix. X gives the step back, the
 * tick keeps the copy it wrote.
 */
internal class AiStepFlow(
    private val fragment: Fragment, private val studio: EditorStudio, private val model: ImageEditorViewModel, private val host: Host
) {
    interface Host {
        /** Runs [action] once [model] is on the device, asking before it downloads anything. */
        fun withModel(model: ImageAiModel, title: Int, action: () -> Unit)
        /** Lets the finger paint into [mask] and fills the brush row; [onPainted] gets every finished stroke. */
        fun paint(mask: BrushMask, onPainted: (BrushMask) -> Unit)
        fun stopPainting()
        fun toAiStudio()
        fun openCopy(file: File)
    }

    /** What the user sees; see the class. */
    internal enum class State { MAKE, READY, WORKING, RESULT }

    private val session get() = model.aiStepSession
    private val mode get() = session?.mode
    private var state: State? = null
    private var ramBytes = 0L
    private var bestQuality: Boolean
        get() = session?.bestQuality == true
        set(value) { session?.bestQuality = value }
    private var copy: File?
        get() = session?.copy
        set(value) { session?.copy = value }
    private var earlier: BrushMask?
        get() = session?.earlier
        set(value) { session?.earlier = value }

    val isOpen: Boolean
        get() = mode != null

    fun open(mode: AiMode) {
        val restoring = session?.mode == mode
        if (!restoring) {
            close()
            model.aiStepSession = AiStepSession(mode)
            model.eraseStrokes = BrushMask()
            model.clearCutout()
        }
        state = null
        update(model.uiState.value)
        copy?.let(::showCopy)
        val opened = session
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val app = fragment.requireContext().applicationContext
            val (supported, ram) = withContext(Dispatchers.IO) { ImageAiModels.is64Bit to ImageAiModels.ramBytes(app) }
            ramBytes = ram
            if (!restoring && mode == AiMode.SUBJECT && supported && session === opened) find()
        }
    }

    /** Leaves the step without a word; what it painted or selected goes with it. */
    fun close() {
        if (mode == null) return
        if (state == State.WORKING) model.cancelExport()
        val abandoned = copy
        model.aiStepSession = null
        state = null
        studio.result.result = null
        studio.result.comparing = true
        studio.endExample()
        studio.working(false)
        studio.photoButton(null)
        host.stopPainting()
        model.eraseStrokes = BrushMask()
        model.clearCutout()
        abandoned?.let(model::discardCopy)
    }

    /** X: the copy just written goes as well. */
    private fun cancel() {
        copy?.let {
            model.discardCopy(it)
            model.consumeMessages()
        }
        host.toAiStudio()
    }

    private fun keep() {
        val file = copy ?: return
        model.consumeMessages()
        studio.said(R.string.image_editor_exported, R.string.image_editor_open) { host.openCopy(file) }
        // Kept: leaving the step deletes only a copy nobody wanted.
        copy = null
        host.toAiStudio()
    }

    fun onBack(): Boolean {
        if (mode == null) return false
        if (state == State.WORKING) model.cancelExport() else cancel()
        return true
    }

    /** True when the finished copy belongs to this step, which then shows it on the photo. */
    fun onExported(file: File): Boolean {
        if (mode == null) return false
        if (file == copy) return true
        // More was painted: the new copy holds everything, the one before is not needed.
        copy?.let(model::discardCopy)
        copy = file
        earlier = null
        showCopy(file)
        return true
    }

    private fun showCopy(file: File) {
        val opened = session
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val picture = model.loadCopy(file)
            if (session !== opened || copy != file) return@launch
            studio.result.result = picture
            studio.result.comparing = earlier == null
            update(model.uiState.value)
        }
    }

    fun update(ui: ImageEditorUiState) {
        val mode = mode ?: return
        val now = when {
            ui.exportProgress != null || ui.aiBusy -> State.WORKING
            copy != null && earlier == null -> State.RESULT
            mode == AiMode.UPSCALE -> State.READY
            mode == AiMode.ERASE -> if (model.eraseStrokes.strokes.isEmpty()) State.MAKE else State.READY
            else -> if (model.hasCutout) State.READY else State.MAKE
        }
        if (now != state) {
            state = now
            studio.crossFade { show(mode, now) }
        }
        if (now == State.WORKING) studio.showProgress(
            if (ui.exportProgress != null) ui.exportTitle else R.string.image_editor_ai_finding, ui.exportProgress
        ) { if (ui.exportProgress != null) model.cancelExport() else model.clearCutout() }
    }

    /** The step is called as on its card; the classic design keeps its own names. */
    private fun titleOf(mode: AiMode) = when (mode) {
        AiMode.SUBJECT -> AiCard.CUTOUT.title
        AiMode.TAP -> AiCard.TAP.title
        else -> mode.label
    }

    private fun show(mode: AiMode, state: State) {
        studio.clearStep()
        studio.working(state == State.WORKING)
        val title = titleOf(mode)
        when (state) {
            State.MAKE -> {
                studio.toolBar(title, ::cancel, null, menu(mode))
                studio.photoButton(null)
                if (mode == AiMode.ERASE) paint()
                // A search that was cancelled or found nothing can be started again.
                if (mode == AiMode.SUBJECT) studio.step(studio.mainButton(title, ::find))
                else studio.hint(if (mode == AiMode.ERASE) R.string.image_editor_hint_erase else R.string.image_editor_hint_tap)
            }
            State.READY -> {
                studio.toolBar(title, ::cancel, null, menu(mode))
                if (mode == AiMode.ERASE) paint()
                when (mode) {
                    AiMode.ERASE -> {
                        studio.photoButton(R.string.image_editor_ai_clear) {
                            model.eraseStrokes = BrushMask()
                            update(model.uiState.value)
                        }
                        studio.step(studio.mainButton(R.string.image_editor_ai_erase_run, ::erase))
                    }
                    AiMode.UPSCALE -> {
                        studio.showExample()
                        studio.step(studio.sentence(R.string.image_editor_ai_upscale_hint), studio.mainButton(R.string.image_editor_ai_upscale_run) {
                            host.withModel(ImageAiModel.REAL_ESRGAN, R.string.image_editor_ai_upscale) { model.upscale() }
                        })
                    }
                    else -> {
                        studio.photoButton(R.string.image_editor_ai_clear) { model.clearCutout() }
                        studio.step(studio.mainButton(R.string.image_editor_ai_save_cutout) { model.saveCutout() })
                    }
                }
            }
            State.WORKING -> {
                studio.endExample()
                studio.photoButton(null)
            }
            State.RESULT -> {
                host.stopPainting()
                studio.endExample()
                studio.photoButton(null)
                studio.toolBar(title, ::cancel, ::keep) { anchor ->
                    studio.menu(anchor) {
                        add(R.string.image_editor_open).setOnMenuItemClickListener { copy?.let(host::openCopy); true }
                    }
                }
                studio.hint(R.string.image_editor_hint_result)
                val more = when (mode) {
                    AiMode.ERASE -> R.string.image_editor_ai_erase_more
                    AiMode.UPSCALE -> 0
                    else -> R.string.image_editor_ai_cutout_more
                }
                if (more != 0) studio.step(studio.sideButton(more, ::again))
            }
        }
    }

    /** The small dot, the ruler and the large dot, and a finger that paints. */
    private fun paint() = host.paint(model.eraseStrokes) {
        model.eraseStrokes = it
        update(model.uiState.value)
    }

    private fun again() {
        if (mode == AiMode.ERASE) {
            // The copy stays on the photo; what is painted now is removed together with what was painted before.
            earlier = done
            model.eraseStrokes = BrushMask()
            studio.result.comparing = false
        } else {
            copy?.let(model::discardCopy)
            copy = null
            studio.result.result = null
            model.clearCutout()
        }
        model.consumeMessages()
        update(model.uiState.value)
    }

    private var done: BrushMask
        get() = session?.done ?: BrushMask()
        set(value) { session?.done = value }

    private fun erase() {
        if (model.eraseStrokes.strokes.isEmpty()) return
        val eraser = if (bestQuality) ImageAiModel.LAMA else ImageAiModel.MI_GAN
        val painted = BrushMask(earlier?.strokes.orEmpty() + model.eraseStrokes.strokes)
        val requested = session
        host.withModel(eraser, R.string.image_editor_ai_erase) {
            if (session === requested) {
                done = painted
                model.erase(eraser, painted)
            }
        }
    }

    private fun find() {
        val auto = ImageAiModel.autoCutout(ramBytes, true)
        val requested = session
        host.withModel(auto, titleOf(AiMode.SUBJECT)) {
            if (session === requested) model.cutoutAuto(auto)
        }
    }

    /** What a step can also do, but nobody needs to know at first. */
    private fun menu(mode: AiMode): ((View) -> Unit)? {
        val fill: Menu.() -> Unit = when (mode) {
            AiMode.ERASE -> {
                {
                    val fits = ImageAiModel.LAMA.fits(ramBytes, true)
                    add(if (fits) R.string.image_editor_ai_quality_slow else R.string.image_editor_ai_quality_needs_ram).apply {
                        isEnabled = fits
                        isCheckable = fits
                        isChecked = bestQuality && fits
                        setOnMenuItemClickListener { bestQuality = !bestQuality; true }
                    }
                }
            }
            AiMode.SUBJECT -> {
                if (ImageAiModel.autoCutout(ramBytes, true) == ImageAiModel.BIREFNET_LITE) return null
                { add(R.string.image_editor_ai_subject_small).isEnabled = false }
            }
            else -> return null
        }
        return { anchor -> studio.menu(anchor, fill) }
    }
}
