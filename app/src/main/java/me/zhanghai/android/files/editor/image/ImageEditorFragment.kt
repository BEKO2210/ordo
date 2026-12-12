/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java8.nio.file.Paths
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageEditorFragmentBinding
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.viewer.image.ImageViewerActivity

class ImageEditorFragment : Fragment() {
    private val model by viewModels<ImageEditorViewModel>()
    private lateinit var binding: ImageEditorFragmentBinding
    private lateinit var cropOverlay: CropOverlayView
    private var tool = Tool.LIGHT
    private var adjustment = Adjustment.EXPOSURE
    private var hslRange = 0
    private var curveChannel = 0
    private var exportDialog: Dialog? = null
    private var showingOriginal = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        ImageEditorFragmentBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, state: Bundle?) {
        val source = File(requireArguments().getString(ARG_PATH)!!)
        model.initialize(source)
        binding.toolbar.title = getString(R.string.image_editor_title)
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
        binding.toolbar.setNavigationOnClickListener { leave() }
        binding.toolbar.inflateMenu(R.menu.image_editor)
        binding.toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_undo -> model.undo()
                R.id.action_redo -> model.redo()
                R.id.action_save -> saveAndLeave()
                R.id.action_reset -> model.reset()
                R.id.action_export -> model.export()
            }
            true
        }
        cropOverlay = CropOverlayView(requireContext()).apply { visibility = View.GONE }
        binding.previewContainer.addView(cropOverlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        buildTools()
        showTool(Tool.LIGHT)
        configureRulerButtons()
        configureOriginalHold()
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.uiState.collect(::render)
            }
        }
    }

    private fun buildTools() {
        Tool.entries.forEach { item ->
            binding.toolRow.addView(MaterialButton(requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = getString(item.label)
                isAllCaps = false
                minHeight = dp(64)
                minWidth = dp(96)
                icon = requireContext().getDrawable(item.icon)
                iconGravity = MaterialButton.ICON_GRAVITY_TOP
                setOnClickListener { showTool(item) }
            })
        }
    }

    private fun showTool(selected: Tool) {
        tool = selected
        cropOverlay.isVisible = selected == Tool.CROP
        binding.specialControl.removeAllViews()
        binding.specialControl.isVisible = selected == Tool.CURVES || selected == Tool.HSL || selected == Tool.CROP
        when (selected) {
            Tool.CROP -> showCropControls()
            Tool.LIGHT -> showAdjustments(listOf(Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.LEVELS))
            Tool.COLOR -> showAdjustments(listOf(Adjustment.TEMPERATURE, Adjustment.TINT, Adjustment.SATURATION, Adjustment.VIBRANCE))
            Tool.CURVES -> showCurves()
            Tool.HSL -> showHsl()
        }
    }

    private fun showAdjustments(items: List<Adjustment>) {
        binding.rulerRow.isVisible = true
        choices(items.map { it.label }) { index -> adjustment = items[index]; configureRuler() }
        adjustment = items.first()
        configureRuler()
    }

    private fun showCropControls() {
        binding.rulerRow.isVisible = true
        adjustment = Adjustment.STRAIGHTEN
        choicesText(listOf(getString(R.string.image_editor_free), getString(R.string.image_editor_original), "1:1", "4:3", "16:9", "3:2")) { index ->
            val aspect = CropAspect.entries[index]
            val bitmap = model.uiState.value.originalPreview ?: return@choicesText
            val crop = cropForAspect(bitmap.width, bitmap.height, aspect)
            cropOverlay.crop = crop
            model.set(CropOperation(crop.left, crop.top, crop.right, crop.bottom))
        }
        binding.specialControl.addView(LinearLayout(requireContext()).apply {
            gravity = android.view.Gravity.CENTER
            addView(actionButton(R.string.image_editor_rotate) {
                val old = current<RotateOperation>() ?: RotateOperation()
                model.set(old.copy(quarterTurns = old.quarterTurns + 1))
            })
            addView(actionButton(R.string.image_editor_flip) {
                val old = current<FlipOperation>() ?: FlipOperation()
                model.set(old.copy(horizontal = !old.horizontal))
            })
        })
        cropOverlay.onCropChanged = { crop, final ->
            if (!final) model.beginChange()
            model.set(CropOperation(crop.left, crop.top, crop.right, crop.bottom), final)
        }
        configureRuler()
    }

    private fun showCurves() {
        binding.rulerRow.isVisible = false
        choicesText(listOf("RGB", "R", "G", "B"), curveChannel) { curveChannel = it; showCurves() }
        val operation = current<CurvesOperation>() ?: CurvesOperation()
        val view = CurveEditorView(requireContext()).apply {
            points = listOf(operation.master, operation.red, operation.green, operation.blue)[curveChannel]
            curveColor = listOf(Color.WHITE, Color.RED, Color.GREEN, Color.BLUE)[curveChannel]
            contentDescription = getString(R.string.image_editor_curves)
            onPointsChanged = { points, final ->
                if (!final) model.beginChange()
                val old = current<CurvesOperation>() ?: CurvesOperation()
                model.set(when (curveChannel) { 0 -> old.copy(master = points); 1 -> old.copy(red = points); 2 -> old.copy(green = points); else -> old.copy(blue = points) }, final)
            }
        }
        binding.specialControl.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showHsl() {
        binding.rulerRow.isVisible = true
        choices(listOf(Adjustment.HUE.label, Adjustment.SATURATION.label, Adjustment.LIGHTNESS.label)) { index ->
            adjustment = listOf(Adjustment.HUE, Adjustment.SATURATION, Adjustment.LIGHTNESS)[index]
            configureRuler()
        }
        adjustment = Adjustment.HUE
        val row = LinearLayout(requireContext()).apply { gravity = android.view.Gravity.CENTER }
        HSL_COLORS.forEachIndexed { index, color -> row.addView(MaterialButton(requireContext()).apply {
            text = "●"; textSize = 26f; setTextColor(color); minWidth = dp(48); minHeight = dp(48)
            contentDescription = "${index * 45}°"
            setOnClickListener { hslRange = index; configureRuler() }
        }) }
        binding.specialControl.addView(row)
        configureRuler()
    }

    private fun choices(labels: List<Int>, selected: (Int) -> Unit) {
        choicesText(labels.map(::getString), 0, selected)
    }

    private fun choicesText(labels: List<String>, checked: Int = 0, selected: (Int) -> Unit) {
        binding.choiceRow.removeAllViews()
        labels.forEachIndexed { index, label -> binding.choiceRow.addView(Chip(requireContext()).apply {
            id = View.generateViewId(); text = label; isCheckable = true; minHeight = dp(48)
            setOnClickListener { selected(index) }
            if (index == checked) isChecked = true
        }) }
    }

    private fun configureRuler() {
        val spec = adjustment
        binding.ruler.minimum = spec.minimum; binding.ruler.maximum = spec.maximum
        binding.ruler.step = spec.step; binding.ruler.neutral = spec.neutral
        binding.ruler.valueLabel = { formatValue(it) }
        binding.ruler.contentDescription = getString(spec.label)
        binding.ruler.value = currentValue(spec)
        binding.minus.contentDescription = getString(R.string.image_editor_decrease, getString(spec.label))
        binding.plus.contentDescription = getString(R.string.image_editor_increase, getString(spec.label))
        updateValueText()
        binding.ruler.onValueChanged = { value, final ->
            if (!final) model.beginChange()
            setValue(spec, value, final)
            updateValueText()
        }
    }

    private fun configureRulerButtons() {
        repeatButton(binding.minus, -1)
        repeatButton(binding.plus, 1)
    }

    private fun repeatButton(button: View, direction: Int) {
        val handler = Handler(Looper.getMainLooper())
        val repeat = object : Runnable { override fun run() { step(direction); handler.postDelayed(this, 100) } }
        button.setOnClickListener { step(direction) }
        button.setOnLongClickListener { model.beginChange(); step(direction); handler.postDelayed(repeat, 100); true }
        button.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) { handler.removeCallbacks(repeat); model.uiState.value.let { model.set(operationFor(adjustment, binding.ruler.value), true) } }
            false
        }
    }

    private fun step(direction: Int) {
        binding.ruler.value += direction * binding.ruler.step
        setValue(adjustment, binding.ruler.value, true)
        updateValueText()
    }

    private fun setValue(spec: Adjustment, value: Float, final: Boolean) = model.set(operationFor(spec, value), final)

    private fun operationFor(spec: Adjustment, value: Float): EditOperation = when (spec) {
        Adjustment.EXPOSURE -> ExposureOperation(value)
        Adjustment.CONTRAST -> ContrastOperation(value)
        Adjustment.LEVELS -> LevelsOperation(gamma = List(3) { value })
        Adjustment.TEMPERATURE -> (current<WhiteBalanceOperation>() ?: WhiteBalanceOperation()).copy(temperature = value)
        Adjustment.TINT -> (current<WhiteBalanceOperation>() ?: WhiteBalanceOperation()).copy(tint = value)
        Adjustment.SATURATION -> if (tool == Tool.HSL) hslOperation(spec, value) else (current<VibranceSaturationOperation>() ?: VibranceSaturationOperation()).copy(saturation = value)
        Adjustment.VIBRANCE -> (current<VibranceSaturationOperation>() ?: VibranceSaturationOperation()).copy(vibrance = value)
        Adjustment.STRAIGHTEN -> (current<RotateOperation>() ?: RotateOperation()).copy(angleDegrees = value)
        Adjustment.HUE, Adjustment.LIGHTNESS -> hslOperation(spec, value)
    }

    private fun hslOperation(spec: Adjustment, value: Float): HslOperation {
        val old = current<HslOperation>() ?: HslOperation()
        val ranges = old.ranges.toMutableList(); val item = ranges[hslRange]
        ranges[hslRange] = when (spec) { Adjustment.HUE -> item.copy(hueDegrees = value); Adjustment.SATURATION -> item.copy(saturation = value); else -> item.copy(lightness = value) }
        return HslOperation(ranges)
    }

    private fun currentValue(spec: Adjustment): Float = when (spec) {
        Adjustment.EXPOSURE -> current<ExposureOperation>()?.ev ?: 0f
        Adjustment.CONTRAST -> current<ContrastOperation>()?.factor ?: 1f
        Adjustment.LEVELS -> current<LevelsOperation>()?.gamma?.first() ?: 1f
        Adjustment.TEMPERATURE -> current<WhiteBalanceOperation>()?.temperature ?: 0f
        Adjustment.TINT -> current<WhiteBalanceOperation>()?.tint ?: 0f
        Adjustment.SATURATION -> if (tool == Tool.HSL) current<HslOperation>()?.ranges?.get(hslRange)?.saturation ?: 0f else current<VibranceSaturationOperation>()?.saturation ?: 0f
        Adjustment.VIBRANCE -> current<VibranceSaturationOperation>()?.vibrance ?: 0f
        Adjustment.STRAIGHTEN -> current<RotateOperation>()?.angleDegrees ?: 0f
        Adjustment.HUE -> current<HslOperation>()?.ranges?.get(hslRange)?.hueDegrees ?: 0f
        Adjustment.LIGHTNESS -> current<HslOperation>()?.ranges?.get(hslRange)?.lightness ?: 0f
    }

    private inline fun <reified T : EditOperation> current(): T? = model.uiState.value.recipe.operations.filterIsInstance<T>().lastOrNull()

    private fun updateValueText() {
        val value = formatValue(binding.ruler.value)
        binding.valueText.text = getString(R.string.image_editor_value, getString(adjustment.label), value)
        binding.ruler.stateDescription = value
    }

    private fun formatValue(value: Float) = if (adjustment == Adjustment.STRAIGHTEN || adjustment == Adjustment.HUE) String.format("%+.0f°", value) else String.format("%+.1f", value - adjustment.neutral)

    private fun configureOriginalHold() {
        val show = Runnable { showingOriginal = true; binding.preview.setImageBitmap(model.uiState.value.originalPreview); binding.preview.contentDescription = getString(R.string.image_editor_original) }
        binding.previewContainer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> binding.previewContainer.postDelayed(show, 250)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { binding.previewContainer.removeCallbacks(show); if (showingOriginal) { showingOriginal = false; binding.preview.setImageBitmap(model.uiState.value.preview); binding.preview.contentDescription = getString(R.string.image_editor_edited) } }
            }
            true
        }
    }

    private fun render(state: ImageEditorUiState) {
        if (!showingOriginal && state.preview != null) binding.preview.setImageBitmap(state.preview)
        binding.loading.isVisible = state.loading
        binding.toolbar.menu.findItem(R.id.action_undo)?.isEnabled = state.canUndo
        binding.toolbar.menu.findItem(R.id.action_redo)?.isEnabled = state.canRedo
        if (state.unknownOperations) showToast(R.string.image_editor_unknown)
        if (state.error) showToast(R.string.image_editor_error)
        if (state.exportProgress != null) showExportProgress(state.exportProgress) else exportDialog?.dismiss().also { exportDialog = null }
        state.exportedFile?.let { showExported(it) }
    }

    private fun showExportProgress(progress: Float) {
        val bar = exportDialog?.findViewById<ProgressBar>(android.R.id.progress) ?: ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply { id = android.R.id.progress; max = 100 }
        bar.progress = (progress * 100).toInt()
        if (exportDialog == null) exportDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.image_editor_exporting).setView(bar).setNegativeButton(R.string.image_editor_cancel) { _, _ -> model.cancelExport() }
            .setCancelable(false).show()
    }

    private fun showExported(file: File) {
        MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.image_editor_exported)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.image_editor_open) { _, _ ->
                val path = Paths.get(file.path)
                startActivity(Intent(Intent.ACTION_VIEW, path.fileProviderUri, requireContext(), ImageViewerActivity::class.java).also { ImageViewerActivity.putExtras(it, listOf(path), 0) })
            }.show()
    }

    private fun saveAndLeave() = model.save { ok -> if (ok) { requireActivity().setResult(android.app.Activity.RESULT_OK); requireActivity().finish() } else showToast(R.string.image_editor_error) }

    private fun leave() {
        if (!model.uiState.value.dirty) { requireActivity().finish(); return }
        MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.image_editor_leave_title)
            .setPositiveButton(R.string.save) { _, _ -> saveAndLeave() }
            .setNegativeButton(R.string.discard) { _, _ -> requireActivity().finish() }
            .setNeutralButton(R.string.image_editor_cancel, null).show()
    }

    private fun actionButton(label: Int, action: () -> Unit) = MaterialButton(requireContext()).apply { text = getString(label); minHeight = dp(48); setOnClickListener { action() } }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val ARG_PATH = "path"
        fun newInstance(path: String) = ImageEditorFragment().apply { arguments = Bundle().apply { putString(ARG_PATH, path) } }
    }
}

private enum class Tool(val label: Int, val icon: Int) {
    CROP(R.string.image_editor_crop, R.drawable.edit_icon), LIGHT(R.string.image_editor_light, R.drawable.settings_video_brightness_icon_white_24dp),
    COLOR(R.string.image_editor_color, R.drawable.palette_icon_white_24dp), CURVES(R.string.image_editor_curves, R.drawable.audio_tune_icon_24dp),
    HSL(R.string.image_editor_hsl, R.drawable.palette_icon_white_24dp)
}

private enum class Adjustment(val label: Int, val minimum: Float, val maximum: Float, val step: Float, val neutral: Float) {
    EXPOSURE(R.string.image_editor_exposure, -2f, 2f, .1f, 0f), CONTRAST(R.string.image_editor_contrast, .5f, 1.5f, .05f, 1f),
    LEVELS(R.string.image_editor_levels, .5f, 2f, .05f, 1f), TEMPERATURE(R.string.image_editor_temperature, -1f, 1f, .05f, 0f),
    TINT(R.string.image_editor_tint, -1f, 1f, .05f, 0f), SATURATION(R.string.image_editor_saturation, -1f, 1f, .05f, 0f),
    VIBRANCE(R.string.image_editor_vibrance, -1f, 1f, .05f, 0f), STRAIGHTEN(R.string.image_editor_straighten, -45f, 45f, 1f, 0f),
    HUE(R.string.image_editor_hue, -180f, 180f, 1f, 0f), LIGHTNESS(R.string.image_editor_lightness, -1f, 1f, .05f, 0f)
}

private val HSL_COLORS = intArrayOf(0xffff3b30.toInt(), 0xffff9500.toInt(), 0xffffcc00.toInt(), 0xff34c759.toInt(), 0xff00c7be.toInt(), 0xff007aff.toInt(), 0xff5856d6.toInt(), 0xffff2d55.toInt())
