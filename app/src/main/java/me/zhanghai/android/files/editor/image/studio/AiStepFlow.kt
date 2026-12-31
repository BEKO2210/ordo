/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.view.Gravity
import android.view.Menu
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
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
import me.zhanghai.android.files.editor.image.ai.quickInstead
import me.zhanghai.android.files.editor.image.imageDialog

internal class AiStepSession(val mode: AiMode) {
    var bestQuality = false
}

internal class AiStepFlow(
    private val fragment: Fragment, private val studio: EditorStudio, private val model: ImageEditorViewModel, private val host: Host
) {
    interface Host {
        /** Runs [action] once [model] is on the device, asking before it downloads anything. */
        fun withModel(model: ImageAiModel, title: Int, action: () -> Unit)
        fun withBrush(button: View): View
        /** Lets the finger paint into [mask] and fills the brush row; [onPainted] gets every finished stroke. */
        fun paint(mask: BrushMask, onPainted: (BrushMask) -> Unit)
        fun stopPainting()
        fun toAiStudio()
    }

    /** What the user sees; see the class. */
    internal enum class State { MAKE, FINDING, READY, WORKING }

    private val session get() = model.aiStepSession
    private val mode get() = session?.mode
    private var state: State? = null
    private var removeButton: View? = null
    private var ramBytes = 0L
    private var bestQuality: Boolean
        get() = session?.bestQuality == true
        set(value) { session?.bestQuality = value }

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
        if (state == State.WORKING && model.uiState.value.exportProgress != null) model.cancelExport()
        removeButton = null
        model.aiStepSession = null
        state = null
        studio.endExample()
        studio.working(false)
        studio.photoButton(null)
        host.stopPainting()
        model.eraseStrokes = BrushMask()
        model.clearCutout()
    }

    private fun cancel() = host.toAiStudio()

    fun onBack(): Boolean {
        if (mode == null) return false
        when (state) {
            State.FINDING -> model.clearCutout()
            State.WORKING -> model.cancelExport()
            else -> cancel()
        }
        return true
    }

    fun update(ui: ImageEditorUiState) {
        val mode = mode ?: return
        val now = when {
            ui.exportProgress != null -> State.WORKING
            ui.aiBusy -> State.FINDING
            mode == AiMode.UPSCALE -> State.READY
            mode == AiMode.ERASE -> if (model.eraseStrokes.strokes.isEmpty()) State.MAKE else State.READY
            else -> if (model.hasCutout) State.READY else State.MAKE
        }
        if (now != state) {
            state = now
            val button = removeButton
            if (button != null && (now == State.MAKE || now == State.READY)) updateBrush(button)
            else studio.crossFade { show(mode, now) }
        }
        if (now == State.WORKING) studio.showProgress(ui.exportTitle, ui.exportProgress, model::cancelExport)
    }

    /** The step is called as on its card; the classic design keeps its own names. */
    private fun titleOf(mode: AiMode) = when (mode) {
        AiMode.SUBJECT -> AiCard.CUTOUT.title
        AiMode.TAP -> AiCard.TAP.title
        else -> mode.label
    }

    private fun show(mode: AiMode, state: State) {
        removeButton = null
        studio.clearStep()
        studio.working(state == State.WORKING, finding = state == State.FINDING)
        studio.photoButton(null)
        if (state == State.WORKING) {
            host.stopPainting()
            studio.endExample()
            return
        }
        val title = titleOf(mode)
        studio.toolBar(title, if (state == State.FINDING) model::clearCutout else ::cancel, null, menu(mode))
        when (mode) {
            AiMode.ERASE -> {
                val button = studio.mainButton(R.string.image_editor_ai_erase_run, ::erase)
                removeButton = button
                studio.step(host.withBrush(button))
                updateBrush(button)
            }
            AiMode.TAP, AiMode.SUBJECT -> selection(mode, state)
            AiMode.UPSCALE -> {
                studio.showExample()
                val hint = studio.sentence(R.string.image_editor_ai_upscale_short).apply {
                    contentDescription = context.getString(R.string.image_editor_ai_upscale_hint)
                }
                studio.step(hint, studio.mainButton(R.string.image_editor_ai_upscale_run) {
                    val requested = session
                    host.withModel(ImageAiModel.REAL_ESRGAN, R.string.image_editor_ai_upscale) {
                        if (session === requested) model.upscale()
                    }
                })
            }
        }
    }

    /** Measure even the longer retry label and the search status in the same space as the cut-out button. */
    private fun selection(mode: AiMode, state: State) {
        val retry = mode == AiMode.SUBJECT && state == State.MAKE
        val finding = state == State.FINDING
        val ready = state == State.READY
        if (ready) studio.photoButton(R.string.image_editor_ai_clear, model::clearCutout)
        if (mode == AiMode.TAP && state == State.MAKE) studio.hint(R.string.image_editor_hint_tap)
        val slot = FrameLayout(fragment.requireContext())
        fun place(view: View, visible: Boolean) {
            view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            slot.addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
            ))
        }
        if (mode == AiMode.SUBJECT) place(studio.mainButton(titleOf(mode), ::find), retry)
        place(studio.sentence(R.string.image_editor_ai_finding), finding)
        place(studio.mainButton(R.string.image_editor_ai_save_cutout, model::saveCutout).apply {
            showSelection(ready)
        }, !retry && !finding)
        studio.step(slot)
    }

    /** Keep the brush controls and button in place, including accessibility focus, across strokes and Clear. */
    private fun updateBrush(button: View) {
        val painted = model.eraseStrokes.strokes.isNotEmpty()
        button.showSelection(painted)
        host.paint(model.eraseStrokes) {
            model.eraseStrokes = it
            update(model.uiState.value)
        }
        studio.hint(if (painted) null else R.string.image_editor_hint_erase)
        studio.photoButton(if (painted) R.string.image_editor_ai_clear else null) {
            model.eraseStrokes = BrushMask()
            update(model.uiState.value)
        }
    }

    private fun erase() {
        if (model.eraseStrokes.strokes.isEmpty()) return
        val eraser = if (bestQuality) ImageAiModel.LAMA else ImageAiModel.MI_GAN
        val painted = model.eraseStrokes
        val requested = session
        host.withModel(eraser, R.string.image_editor_ai_erase) {
            if (session === requested) {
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
                    if (ImageAiModel.LAMA.fits(ramBytes, true)) {
                        add(R.string.image_editor_ai_quality_slow).apply {
                            isCheckable = true
                            isChecked = bestQuality
                            setOnMenuItemClickListener { bestQuality = !bestQuality; true }
                        }
                    } else {
                        explain(ImageAiModel.LAMA)
                    }
                }
            }
            AiMode.SUBJECT -> {
                if (ImageAiModel.autoCutout(ramBytes, true) == ImageAiModel.BIREFNET_LITE) return null
                { explain(ImageAiModel.BIREFNET_LITE) }
            }
            else -> return null
        }
        return { anchor -> studio.menu(anchor, fill) }
    }

    /** "Best quality" on a device without the memory for [best]: a tap says why, instead of a grey line. */
    private fun Menu.explain(best: ImageAiModel) {
        add(R.string.image_editor_ai_quality).setOnMenuItemClickListener {
            val context = fragment.requireContext()
            imageDialog(context).setTitle(R.string.image_editor_ai_quality).setMessage(quickInstead(context, best))
                .setPositiveButton(android.R.string.ok, null).show()
            true
        }
    }
}

internal fun View.showSelection(selected: Boolean) {
    isEnabled = selected
    ViewCompat.setStateDescription(this, context.getString(
        if (selected) R.string.image_editor_selection_ready else R.string.image_editor_selection_empty
    ))
}
