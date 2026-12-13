/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Dialog
import android.content.Intent
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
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
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.viewer.image.ImageViewerActivity

class ImageEditorFragment : Fragment() {
    private val model by viewModels<ImageEditorViewModel>()
    private lateinit var binding: ImageEditorFragmentBinding
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var localOverlay: LocalMaskOverlayView
    private var tool = Tool.LIGHT
    private var adjustment = Adjustment.EXPOSURE
    private var hslRange = 0
    private var curveChannel = 0
    private var exportDialog: Dialog? = null
    private var showingOriginal = false
    private var selectedLutId: String? = null
    private var renderedLookSignature: List<String> = emptyList()
    private var selectedLocalIndex = -1
    private var localBrushSize = .15f
    private var localBrushSoftness = .5f
    private var localBrushErase = false
    private var localMaskVisible = true
    private var healBrushSize = .08f
    private val openLut = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        val name = displayName(uri) ?: return@registerForActivityResult showToast(R.string.image_editor_lut_import_error)
        if (!name.endsWith(".cube", ignoreCase = true)) {
            showToast(R.string.image_editor_lut_import_error)
            return@registerForActivityResult
        }
        model.importLut(uri, name) { if (!it) showToast(R.string.image_editor_lut_import_error) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        ImageEditorFragmentBinding.inflate(inflater, container, false).also { binding = it }.root

    override fun onViewCreated(view: View, state: Bundle?) {
        val source = File(requireArguments().getString(ARG_PATH)!!)
        binding.previewContainer.doOnLayout { preview ->
            model.initialize(source, maxOf(1, preview.width, preview.height))
        }
        // No visible title: it would be cut short between the actions on phones; TalkBack still reads the window title.
        requireActivity().title = getString(R.string.image_editor_title)
        binding.toolbar.title = null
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
                R.id.action_copy_image_settings -> {
                    showToast(
                        if (EditRecipeClipboard.copy(model.uiState.value.recipe)) {
                            R.string.image_recipe_copied
                        } else {
                            R.string.image_recipe_copy_error
                        }
                    )
                }
            }
            true
        }
        applySystemBarInsets()
        cropOverlay = CropOverlayView(requireContext()).apply { visibility = View.GONE }
        binding.previewContainer.addView(cropOverlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        localOverlay = LocalMaskOverlayView(requireContext()).apply { visibility = View.GONE }
        localOverlay.onBrushPointBudgetReached = {
            showToast(R.string.image_editor_brush_point_budget_reached)
        }
        binding.previewContainer.addView(localOverlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        localOverlay.onPanZoom = { scale, focusX, focusY, dx, dy ->
            val preview = binding.preview
            val matrix = android.graphics.Matrix(preview.imageMatrix)
            if (preview.scaleType != android.widget.ImageView.ScaleType.MATRIX) {
                preview.scaleType = android.widget.ImageView.ScaleType.MATRIX
                preview.imageMatrix = matrix
            }
            matrix.postScale(scale, scale, focusX - preview.left, focusY - preview.top)
            matrix.postTranslate(dx, dy)
            preview.imageMatrix = matrix
            updateCropBounds()
        }
        binding.preview.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateCropBounds() }
        buildTools()
        binding.toolScroll.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) updateToolWidths()
        }
        binding.toolScroll.post { updateToolWidths() }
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

    /** Edge to edge like the other screens: the bar below the status bar, the panel above the buttons. */
    private fun applySystemBarInsets() {
        val toolbarMinimumHeight = binding.toolbar.minimumHeight
        val toolbarPaddingTop = binding.toolbar.paddingTop
        val panelPaddingBottom = binding.controls.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.toolbar.updatePadding(
                left = bars.left, top = toolbarPaddingTop + bars.top, right = bars.right
            )
            binding.toolbar.minimumHeight = toolbarMinimumHeight + bars.top
            val navigation = windowInsets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.controls.updatePadding(
                left = navigation.left, right = navigation.right,
                bottom = panelPaddingBottom + navigation.bottom
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun buildTools() {
        val foreground = AppCompatResources.getColorStateList(requireContext(), R.color.image_editor_tool_foreground)
        Tool.entries.forEach { item ->
            val button = MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                tag = item
                text = getString(item.label)
                isAllCaps = false
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                letterSpacing = 0f
                icon = AppCompatResources.getDrawable(requireContext(), item.icon)
                iconGravity = MaterialButton.ICON_GRAVITY_TOP
                iconPadding = dp(4)
                insetTop = 0
                insetBottom = 0
                minWidth = dp(64)
                minHeight = dp(72)
                cornerRadius = dp(16)
                setPadding(dp(4), dp(6), dp(4), dp(6))
                setTextColor(foreground)
                iconTint = foreground
                backgroundTintList =
                    AppCompatResources.getColorStateList(requireContext(), R.color.image_editor_tool_background)
                setOnClickListener { showTool(item) }
            }
            binding.toolRow.addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun updateToolWidths() {
        val viewportWidth = binding.toolScroll.width
        if (viewportWidth <= 0) return
        val row = binding.toolRow
        val horizontalPadding = row.paddingStart + row.paddingEnd
        val labelWidth = row.children.filterIsInstance<MaterialButton>().maxOfOrNull { button ->
            button.paint.measureText(button.text.toString()).toInt() + button.paddingStart +
                button.paddingEnd + dp(4)
        } ?: 0
        val width = maxOf(
            dp(64), labelWidth, (viewportWidth - horizontalPadding) / Tool.entries.size
        )
        val rowWidth = width * Tool.entries.size + horizontalPadding
        val rowLayoutParams = row.layoutParams
        if (rowLayoutParams.width != rowWidth) {
            rowLayoutParams.width = rowWidth
            row.layoutParams = rowLayoutParams
        }
        row.children.forEach { button ->
            val layoutParams = button.layoutParams as LinearLayout.LayoutParams
            if (layoutParams.width != width || layoutParams.weight != 0f) {
                layoutParams.width = width
                layoutParams.weight = 0f
                button.layoutParams = layoutParams
            }
        }
    }

    private fun showTool(selected: Tool) {
        tool = selected
        binding.toolRow.children.forEach { it.isSelected = it.tag == selected }
        binding.valueText.isVisible = selected != Tool.CURVES
        model.setCropping(selected == Tool.CROP)
        model.setLookPreviewsActive(selected == Tool.LOOKS)
        cropOverlay.isVisible = selected == Tool.CROP && model.uiState.value.preview != null
        localOverlay.isVisible = (selected == Tool.LOCAL || selected == Tool.HEAL) &&
            model.uiState.value.preview != null
        binding.specialControl.removeAllViews()
        binding.specialControl.isVisible = selected == Tool.CURVES || selected == Tool.HSL ||
            selected == Tool.CROP || selected == Tool.LOOKS || selected == Tool.LOCAL
        when (selected) {
            Tool.CROP -> showCropControls()
            Tool.LIGHT -> showAdjustments(listOf(Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.LEVELS))
            Tool.COLOR -> showAdjustments(listOf(Adjustment.TEMPERATURE, Adjustment.TINT, Adjustment.SATURATION, Adjustment.VIBRANCE))
            Tool.HEAL -> showHealControls()
            Tool.LOCAL -> showLocalControls()
            Tool.CURVES -> showCurves()
            Tool.HSL -> showHsl()
            Tool.LOOKS -> showLooks()
        }
    }

    private fun showHealControls() {
        binding.choiceRow.removeAllViews()
        binding.specialControl.removeAllViews()
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.rulerRow.isVisible = true
        binding.ruler.isVisible = false
        adjustment = Adjustment.BRUSH_SIZE
        binding.ruler.minimum = .01f
        binding.ruler.maximum = MAX_HEAL_SIZE
        binding.ruler.step = .01f
        binding.ruler.value = healBrushSize
        binding.minus.contentDescription = getString(
            R.string.image_editor_decrease, getString(R.string.image_editor_brush_size)
        )
        binding.plus.contentDescription = getString(
            R.string.image_editor_increase, getString(R.string.image_editor_brush_size)
        )
        syncHealOverlay()
        updateValueText()
    }

    private fun syncHealOverlay() {
        val heal = current<HealOperation>()
        val index = model.uiState.value.recipe.operations.indexOfFirst { it is HealOperation }
        localOverlay.mask = BrushMask(heal?.strokes.orEmpty())
        localOverlay.showMask = false
        localOverlay.brushSize = healBrushSize
        localOverlay.brushSoftness = .5f
        localOverlay.brushErase = false
        localOverlay.maximumBrushStrokes = MAX_HEAL_STROKES
        localOverlay.onBrushStrokeLimitReached = {
            showToast(R.string.image_editor_heal_limit_reached)
        }
        localOverlay.brushPointBudget = remainingBrushPointBudget(
            model.uiState.value.recipe.operations, index
        )
        localOverlay.contentDescription = getString(R.string.image_editor_heal_description)
        localOverlay.onMaskChanged = { mask, _ ->
            model.updateHeal(HealOperation((mask as BrushMask).strokes))
        }
    }

    private fun showLocalControls() {
        val locals = model.uiState.value.recipe.operations.withIndex()
            .filter { it.value is LocalAdjustmentOperation }
        if (locals.none { it.index == selectedLocalIndex }) selectedLocalIndex = locals.firstOrNull()?.index ?: -1
        binding.rulerRow.isVisible = selectedLocalIndex >= 0
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.specialControl.removeAllViews()
        val panel = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        val list = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        locals.forEachIndexed { displayIndex, indexed ->
            list.addView(Chip(requireContext()).apply {
                val mask = (indexed.value as LocalAdjustmentOperation).mask
                val kind = when (mask) {
                    is LinearGradientMask -> R.string.image_editor_linear_gradient
                    is RadialGradientMask -> R.string.image_editor_radial_gradient
                    is BrushMask -> R.string.image_editor_brush
                }
                text = getString(R.string.image_editor_local_number, displayIndex + 1) +
                    " · " + getString(kind)
                isCheckable = true; isChecked = indexed.index == selectedLocalIndex; minHeight = dp(48)
                setOnClickListener { selectedLocalIndex = indexed.index; showLocalControls() }
            })
        }
        fun addMaskButton(label: Int, mask: () -> Mask) {
            list.addView(actionButton(label) {
                selectedLocalIndex = model.addLocal(LocalAdjustmentOperation(mask(), listOf(ExposureOperation(0f))))
                showLocalControls()
            })
        }
        if (locals.size < MAX_LOCAL_ADJUSTMENTS) {
            addMaskButton(R.string.image_editor_linear_gradient) {
                LinearGradientMask(MaskPoint(.25f, .5f), MaskPoint(.75f, .5f))
            }
            addMaskButton(R.string.image_editor_radial_gradient) {
                RadialGradientMask(MaskPoint(.5f, .5f), .35f, .35f, feather = .5f)
            }
            addMaskButton(R.string.image_editor_brush) { BrushMask() }
        }
        val scroll = HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false; addView(list)
        }
        panel.addView(scroll, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        binding.specialControl.addView(panel, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val local = currentLocal()
        if (local == null) {
            binding.choiceRow.removeAllViews(); localOverlay.mask = null; return
        }
        adjustment = Adjustment.EXPOSURE
        val adjustmentChoices = listOf(
            Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.TEMPERATURE, Adjustment.TINT,
            Adjustment.SATURATION, Adjustment.VIBRANCE
        ).toMutableList()
        if (local.mask is BrushMask) adjustmentChoices += listOf(Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS)
        if (local.mask is RadialGradientMask) adjustmentChoices += Adjustment.GRADIENT_FEATHER
        choices(adjustmentChoices.map { it.label }) { index ->
            adjustment = adjustmentChoices[index]; configureRuler()
        }
        val actions = LinearLayout(requireContext()).apply {
            gravity = android.view.Gravity.CENTER
            addView(MaterialButton(requireContext()).apply {
                text = getString(R.string.image_editor_show_mask); isCheckable = true; isChecked = localMaskVisible
                minHeight = dp(48); setOnClickListener {
                    localMaskVisible = isChecked; localOverlay.showMask = isChecked
                }
            })
            if (local.mask is BrushMask) addView(MaterialButton(requireContext()).apply {
                text = getString(R.string.image_editor_eraser); isCheckable = true; isChecked = localBrushErase
                minHeight = dp(48); setOnClickListener {
                    localBrushErase = isChecked; localOverlay.brushErase = isChecked
                }
            })
            if (local.mask is RadialGradientMask) addView(MaterialButton(requireContext()).apply {
                text = getString(R.string.image_editor_invert); isCheckable = true
                isChecked = local.mask.invert; minHeight = dp(48); setOnClickListener {
                    updateCurrentLocal(local.copy(mask = local.mask.copy(invert = isChecked)))
                }
            })
            addView(actionButton(R.string.image_editor_delete_local) {
                model.removeLocal(selectedLocalIndex); selectedLocalIndex = -1; showLocalControls()
            })
        }
        panel.addView(HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false; addView(actions)
        })
        syncLocalOverlay(local)
        configureRuler()
    }

    private fun syncLocalOverlay(local: LocalAdjustmentOperation) {
        localOverlay.mask = local.mask
        localOverlay.showMask = localMaskVisible
        localOverlay.brushSize = localBrushSize
        localOverlay.brushSoftness = localBrushSoftness
        localOverlay.brushErase = localBrushErase
        localOverlay.maximumBrushStrokes = MAX_BRUSH_STROKES
        localOverlay.onBrushStrokeLimitReached = {
            showToast(R.string.image_editor_brush_point_budget_reached)
        }
        localOverlay.contentDescription = getString(R.string.image_editor_local)
        localOverlay.brushPointBudget = remainingBrushPointBudget(
            model.uiState.value.recipe.operations, selectedLocalIndex
        )
        localOverlay.onMaskChanged = { mask, final ->
            currentLocal()?.let { updateCurrentLocal(it.copy(mask = mask), final) }
        }
    }

    private fun showLooks() {
        binding.choiceRow.removeAllViews()
        binding.rulerRow.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        adjustment = Adjustment.LUT_STRENGTH
        selectedLutId = current<LutOperation>()?.lutId
        renderLookChoices(model.uiState.value.looks)
        configureRuler()
        model.prepareLookPreviews()
    }

    private fun renderLookChoices(looks: List<LookPreview>) {
        val state = model.uiState.value
        val signature = buildList {
            add("none:${System.identityHashCode(state.lookBasePreview)}:${selectedLutId == null}")
            looks.forEach {
                add("${it.lutId}:${it.title}:${System.identityHashCode(it.bitmap)}:${it.lutId == selectedLutId}")
            }
        }
        if (signature == renderedLookSignature && binding.specialControl.childCount > 0) return
        renderedLookSignature = signature
        binding.specialControl.removeAllViews()
        val scroll = HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            // Four tiles can fill a phone exactly; the fade shows that Import waits further right.
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(40))
        }
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        fun addTile(
            label: CharSequence,
            tagValue: Any,
            bitmap: android.graphics.Bitmap?,
            placeholder: android.graphics.drawable.Drawable? = null,
            action: () -> Unit
        ) {
            val tile = LookTileView(requireContext()).apply {
                tag = tagValue
                bind(label, bitmap, placeholder)
                lookSelected = tagValue == (selectedLutId ?: NO_LOOK_TAG)
                setOnClickListener { action() }
            }
            row.addView(tile, LinearLayout.LayoutParams(dp(80), dp(100)).apply {
                marginEnd = dp(8)
            })
        }
        addTile(getString(R.string.image_editor_look_none), NO_LOOK_TAG, state.lookBasePreview) {
            selectedLutId = null
            model.clearLook()
            row.children.filterIsInstance<LookTileView>().forEach {
                it.lookSelected = it.tag == NO_LOOK_TAG
            }
            configureRuler()
        }
        looks.forEach { look ->
            val label = look.key?.let(::lookLabel) ?: look.title
            addTile(label, look.lutId, look.bitmap) {
                selectedLutId = look.lutId
                val strength = current<LutOperation>()?.strength ?: 1f
                model.set(LutOperation(look.lutId, strength))
                row.children.filterIsInstance<LookTileView>().forEach { child ->
                    child.lookSelected = child.tag == look.lutId
                }
                configureRuler()
            }
        }
        addTile(
            getString(R.string.image_editor_import_lut), IMPORT_LOOK_TAG, null,
            AppCompatResources.getDrawable(requireContext(), R.drawable.audio_add_icon_24dp)
        ) {
                openLut.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                })
        }
        scroll.addView(row)
        binding.specialControl.addView(scroll, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun lookLabel(key: String): String = getString(when (key) {
        "warm" -> R.string.image_editor_look_warm
        "cool" -> R.string.image_editor_look_cool
        "faded" -> R.string.image_editor_look_faded
        "contrast" -> R.string.image_editor_look_contrast
        "mono" -> R.string.image_editor_look_mono
        else -> R.string.image_editor_look_film
    })

    private fun showAdjustments(items: List<Adjustment>) {
        binding.rulerRow.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        choices(items.map { it.label }) { index -> adjustment = items[index]; configureRuler() }
        adjustment = items.first()
        configureRuler()
    }

    private fun showCropControls() {
        binding.rulerRow.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        adjustment = Adjustment.STRAIGHTEN
        current<CropOperation>()?.let { cropOverlay.crop = NormalizedCrop(it.left, it.top, it.right, it.bottom) }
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
        binding.specialControl.layoutParams.height = dp(256)
        binding.specialControl.removeAllViews()
        choicesText(listOf("RGB", "R", "G", "B"), curveChannel) { curveChannel = it; showCurves() }
        val operation = current<CurvesOperation>() ?: CurvesOperation()
        val view = CurveEditorView(requireContext()).apply {
            points = listOf(operation.master, operation.red, operation.green, operation.blue)[curveChannel]
            curveColor = if (curveChannel == 0) {
                requireContext().getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            } else {
                listOf(Color.WHITE, Color.RED, Color.GREEN, Color.BLUE)[curveChannel]
            }
            lineColor = requireContext().getColorByAttr(android.R.attr.textColorSecondary)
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
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        choices(listOf(Adjustment.HUE.label, Adjustment.SATURATION.label, Adjustment.LIGHTNESS.label)) { index ->
            adjustment = listOf(Adjustment.HUE, Adjustment.SATURATION, Adjustment.LIGHTNESS)[index]
            configureRuler()
        }
        adjustment = Adjustment.HUE
        val scroll = HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        val row = LinearLayout(requireContext()).apply {
            gravity = android.view.Gravity.CENTER
        }
        HSL_COLORS.forEachIndexed { index, color ->
            val swatch = HslColorSwatchView(requireContext()).apply {
                swatchColor = color
                isSelected = index == hslRange
                contentDescription = getString(R.string.image_editor_hsl_range, index * 45)
                setOnClickListener {
                    hslRange = index
                    row.children.forEachIndexed { childIndex, child -> child.isSelected = childIndex == index }
                    configureRuler()
                }
            }
            row.addView(swatch, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginEnd = dp(8)
            })
        }
        scroll.addView(row)
        binding.specialControl.addView(scroll, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))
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
        binding.ruler.isVisible = true
        binding.ruler.minimum = spec.minimum; binding.ruler.maximum = spec.maximum
        binding.ruler.step = spec.step; binding.ruler.neutral = spec.neutral
        binding.ruler.valueLabel = { formatValue(it) }
        binding.ruler.contentDescription = getString(spec.label)
        binding.ruler.value = currentValue(spec)
        val rulerEnabled = spec != Adjustment.LUT_STRENGTH || selectedLutId != null
        binding.ruler.isEnabled = rulerEnabled
        binding.minus.isEnabled = rulerEnabled
        binding.plus.isEnabled = rulerEnabled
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
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(repeat)
                setValue(adjustment, binding.ruler.value, true)
            }
            false
        }
    }

    private fun step(direction: Int) {
        binding.ruler.value += direction * binding.ruler.step
        setValue(adjustment, binding.ruler.value, true)
        updateValueText()
    }

    private fun setValue(spec: Adjustment, value: Float, final: Boolean) {
        if (tool == Tool.HEAL) {
            healBrushSize = value.coerceIn(.01f, MAX_HEAL_SIZE)
            localOverlay.brushSize = healBrushSize
            binding.ruler.value = healBrushSize
            return
        }
        if (tool != Tool.LOCAL) {
            model.set(operationFor(spec, value), final)
            return
        }
        if (spec == Adjustment.BRUSH_SIZE || spec == Adjustment.BRUSH_SOFTNESS) {
            if (spec == Adjustment.BRUSH_SIZE) localBrushSize = value else localBrushSoftness = value
            localOverlay.brushSize = localBrushSize; localOverlay.brushSoftness = localBrushSoftness
            return
        }
        val local = currentLocal() ?: return
        if (spec == Adjustment.GRADIENT_FEATHER) {
            val radial = local.mask as? RadialGradientMask ?: return
            updateCurrentLocal(local.copy(mask = radial.copy(feather = value)), final)
            return
        }
        val values = local.adjustments.toMutableList()
        fun replace(type: String, operation: EditOperation) {
            val index = values.indexOfLast { it.type == type }
            if (index >= 0) values[index] = operation else values += operation
        }
        when (spec) {
            Adjustment.EXPOSURE -> replace("exposure", ExposureOperation(value))
            Adjustment.CONTRAST -> replace("contrast", ContrastOperation(value))
            Adjustment.TEMPERATURE, Adjustment.TINT -> {
                val old = values.filterIsInstance<WhiteBalanceOperation>().lastOrNull() ?: WhiteBalanceOperation()
                replace("white_balance", if (spec == Adjustment.TEMPERATURE) old.copy(temperature = value) else old.copy(tint = value))
            }
            Adjustment.SATURATION, Adjustment.VIBRANCE -> {
                val old = values.filterIsInstance<VibranceSaturationOperation>().lastOrNull() ?: VibranceSaturationOperation()
                replace("vibrance_saturation", if (spec == Adjustment.SATURATION) old.copy(saturation = value) else old.copy(vibrance = value))
            }
            else -> Unit
        }
        updateCurrentLocal(local.copy(adjustments = values), final)
    }

    private fun operationFor(spec: Adjustment, value: Float): EditOperation = when (spec) {
        Adjustment.EXPOSURE -> ExposureOperation(value)
        Adjustment.CONTRAST -> ContrastOperation(value)
        Adjustment.LEVELS -> LevelsOperation(gamma = List(3) { value })
        Adjustment.TEMPERATURE -> (current<WhiteBalanceOperation>() ?: WhiteBalanceOperation()).copy(temperature = value)
        Adjustment.TINT -> (current<WhiteBalanceOperation>() ?: WhiteBalanceOperation()).copy(tint = value)
        Adjustment.SATURATION -> if (tool == Tool.HSL) hslOperation(spec, value) else (current<VibranceSaturationOperation>() ?: VibranceSaturationOperation()).copy(saturation = value)
        Adjustment.VIBRANCE -> (current<VibranceSaturationOperation>() ?: VibranceSaturationOperation()).copy(vibrance = value)
        Adjustment.STRAIGHTEN -> (current<RotateOperation>() ?: RotateOperation()).copy(angleDegrees = value)
        Adjustment.LUT_STRENGTH -> LutOperation(requireNotNull(selectedLutId), value)
        Adjustment.HUE, Adjustment.LIGHTNESS -> hslOperation(spec, value)
        Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS, Adjustment.GRADIENT_FEATHER ->
            error("Mask settings are local")
    }

    private fun hslOperation(spec: Adjustment, value: Float): HslOperation {
        val old = current<HslOperation>() ?: HslOperation()
        val ranges = old.ranges.toMutableList(); val item = ranges[hslRange]
        ranges[hslRange] = when (spec) { Adjustment.HUE -> item.copy(hueDegrees = value); Adjustment.SATURATION -> item.copy(saturation = value); else -> item.copy(lightness = value) }
        return HslOperation(ranges)
    }

    private fun currentValue(spec: Adjustment): Float {
        if (tool == Tool.HEAL) return healBrushSize
        if (tool == Tool.LOCAL) {
            val values = currentLocal()?.adjustments.orEmpty()
            return when (spec) {
                Adjustment.EXPOSURE -> values.filterIsInstance<ExposureOperation>().lastOrNull()?.ev ?: 0f
                Adjustment.CONTRAST -> values.filterIsInstance<ContrastOperation>().lastOrNull()?.factor ?: 1f
                Adjustment.TEMPERATURE -> values.filterIsInstance<WhiteBalanceOperation>().lastOrNull()?.temperature ?: 0f
                Adjustment.TINT -> values.filterIsInstance<WhiteBalanceOperation>().lastOrNull()?.tint ?: 0f
                Adjustment.SATURATION -> values.filterIsInstance<VibranceSaturationOperation>().lastOrNull()?.saturation ?: 0f
                Adjustment.VIBRANCE -> values.filterIsInstance<VibranceSaturationOperation>().lastOrNull()?.vibrance ?: 0f
                Adjustment.BRUSH_SIZE -> localBrushSize
                Adjustment.BRUSH_SOFTNESS -> localBrushSoftness
                Adjustment.GRADIENT_FEATHER -> (currentLocal()?.mask as? RadialGradientMask)?.feather ?: .5f
                else -> spec.neutral
            }
        }
        return when (spec) {
        Adjustment.EXPOSURE -> current<ExposureOperation>()?.ev ?: 0f
        Adjustment.CONTRAST -> current<ContrastOperation>()?.factor ?: 1f
        Adjustment.LEVELS -> current<LevelsOperation>()?.gamma?.first() ?: 1f
        Adjustment.TEMPERATURE -> current<WhiteBalanceOperation>()?.temperature ?: 0f
        Adjustment.TINT -> current<WhiteBalanceOperation>()?.tint ?: 0f
        Adjustment.SATURATION -> if (tool == Tool.HSL) current<HslOperation>()?.ranges?.get(hslRange)?.saturation ?: 0f else current<VibranceSaturationOperation>()?.saturation ?: 0f
        Adjustment.VIBRANCE -> current<VibranceSaturationOperation>()?.vibrance ?: 0f
        Adjustment.STRAIGHTEN -> current<RotateOperation>()?.angleDegrees ?: 0f
        Adjustment.LUT_STRENGTH -> current<LutOperation>()?.strength ?: 1f
        Adjustment.HUE -> current<HslOperation>()?.ranges?.get(hslRange)?.hueDegrees ?: 0f
        Adjustment.LIGHTNESS -> current<HslOperation>()?.ranges?.get(hslRange)?.lightness ?: 0f
        Adjustment.BRUSH_SIZE -> localBrushSize
        Adjustment.BRUSH_SOFTNESS -> localBrushSoftness
        Adjustment.GRADIENT_FEATHER -> .5f
        }
    }

    private fun currentLocal(): LocalAdjustmentOperation? =
        model.uiState.value.recipe.operations.getOrNull(selectedLocalIndex) as? LocalAdjustmentOperation

    private fun updateCurrentLocal(operation: LocalAdjustmentOperation, final: Boolean = true) {
        if (selectedLocalIndex >= 0) model.updateLocal(selectedLocalIndex, operation, final)
    }

    private inline fun <reified T : EditOperation> current(): T? = model.uiState.value.recipe.operations.filterIsInstance<T>().lastOrNull()

    private fun updateValueText() {
        val value = formatValue(binding.ruler.value)
        binding.valueText.text = getString(R.string.image_editor_value, getString(adjustment.label), value)
        binding.ruler.stateDescription = value
    }

    private fun formatValue(value: Float) = when (adjustment) {
        Adjustment.STRAIGHTEN, Adjustment.HUE -> String.format("%+.0f°", value)
        Adjustment.LUT_STRENGTH -> String.format("%.0f%%", value * 100f)
        Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS, Adjustment.GRADIENT_FEATHER ->
            String.format("%.0f%%", value * 100f)
        else -> String.format("%+.1f", value - adjustment.neutral)
    }

    private fun configureOriginalHold() {
        val show = Runnable {
            showingOriginal = true
            binding.preview.setImageBitmap(model.uiState.value.originalPreview)
            binding.preview.contentDescription = getString(R.string.image_editor_original)
            updateCropBounds()
        }
        binding.previewContainer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> binding.previewContainer.postDelayed(show, 250)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    binding.previewContainer.removeCallbacks(show)
                    if (showingOriginal) {
                        showingOriginal = false
                        binding.preview.setImageBitmap(model.uiState.value.preview)
                        binding.preview.contentDescription = getString(R.string.image_editor_edited)
                        updateCropBounds()
                    }
                }
            }
            true
        }
    }

    private fun render(state: ImageEditorUiState) {
        if (!showingOriginal && state.preview != null) {
            binding.preview.setImageBitmap(state.preview)
            binding.preview.post { updateCropBounds() }
        }
        cropOverlay.isVisible = tool == Tool.CROP && state.preview != null
        localOverlay.isVisible = (tool == Tool.LOCAL || tool == Tool.HEAL) && state.preview != null
        binding.loading.isVisible = state.loading
        binding.toolbar.menu.findItem(R.id.action_undo)?.isEnabled = state.canUndo
        binding.toolbar.menu.findItem(R.id.action_redo)?.isEnabled = state.canRedo
        binding.toolbar.menu.findItem(R.id.action_copy_image_settings)?.isVisible =
            state.recipe.operations.isNotEmpty()
        if (state.unknownOperations) showToast(R.string.image_editor_unknown)
        if (tool == Tool.LOOKS && state.looks.isNotEmpty()) {
            selectedLutId = state.recipe.operations.filterIsInstance<LutOperation>().lastOrNull()?.lutId
            renderLookChoices(state.looks)
        }
        if (tool == Tool.LOCAL) {
            val local = currentLocal()
            val hasLocals = state.recipe.operations.any { it is LocalAdjustmentOperation }
            if (local != null) {
                syncLocalOverlay(local)
                binding.ruler.value = currentValue(adjustment)
                updateValueText()
            } else if (hasLocals || selectedLocalIndex >= 0) {
                showLocalControls()
            }
        }
        if (tool == Tool.HEAL) syncHealOverlay()
        if (state.error) showToast(R.string.image_editor_error)
        if (state.exportProgress != null) showExportProgress(state.exportProgress) else exportDialog?.dismiss().also { exportDialog = null }
        state.exportedFile?.let { showExported(it) }
    }

    private fun showExportProgress(progress: Float) {
        val bar = exportDialog?.findViewById<ProgressBar>(android.R.id.progress) ?: ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply { id = android.R.id.progress; max = 100 }
        bar.progress = (progress * 100).toInt()
        if (exportDialog == null) exportDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.image_editor_exporting).setMessage(R.string.image_editor_export_format)
            .setView(bar).setNegativeButton(R.string.image_editor_cancel) { _, _ -> model.cancelExport() }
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

    private fun updateCropBounds() {
        val preview = binding.preview
        val drawable = preview.drawable
        if (drawable == null || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
            cropOverlay.imageBounds = RectF()
            localOverlay.imageBounds = RectF()
            return
        }
        cropOverlay.imageBounds = RectF(
            0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat()
        ).also { bounds ->
            preview.imageMatrix.mapRect(bounds)
            bounds.offset(
                (preview.left + preview.paddingLeft).toFloat(),
                (preview.top + preview.paddingTop).toFloat()
            )
        }
        localOverlay.imageBounds = RectF(cropOverlay.imageBounds)
    }

    private fun leave() {
        if (!model.uiState.value.dirty) { requireActivity().finish(); return }
        MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.image_editor_leave_title)
            .setPositiveButton(R.string.save) { _, _ -> saveAndLeave() }
            .setNegativeButton(R.string.discard) { _, _ -> requireActivity().finish() }
            .setNeutralButton(R.string.image_editor_cancel, null).show()
    }

    private fun actionButton(label: Int, action: () -> Unit) = MaterialButton(requireContext()).apply { text = getString(label); minHeight = dp(48); setOnClickListener { action() } }
    private fun displayName(uri: Uri): String? {
        val cursor: Cursor = requireContext().contentResolver.query(uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null) ?: return null
        return cursor.use {
            if (!it.moveToFirst()) null else it.getString(0)
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val ARG_PATH = "path"
        private const val NO_LOOK_TAG = "no-look"
        private const val IMPORT_LOOK_TAG = "import-look"
        fun newInstance(path: String) = ImageEditorFragment().apply { arguments = Bundle().apply { putString(ARG_PATH, path) } }
    }
}

private enum class Tool(val label: Int, val icon: Int) {
    CROP(R.string.image_editor_crop_tool, R.drawable.image_editor_crop_icon_24dp),
    LIGHT(R.string.image_editor_light, R.drawable.settings_video_brightness_icon_white_24dp),
    COLOR(R.string.image_editor_color, R.drawable.palette_icon_white_24dp),
    HEAL(R.string.image_editor_heal, R.drawable.edit_icon),
    LOCAL(R.string.image_editor_local, R.drawable.audio_tune_icon_24dp),
    CURVES(R.string.image_editor_curves, R.drawable.audio_tune_icon_24dp),
    HSL(R.string.image_editor_hsl, R.drawable.image_editor_hsl_icon_24dp),
    LOOKS(R.string.image_editor_looks, R.drawable.palette_icon_white_24dp)
}

private enum class Adjustment(val label: Int, val minimum: Float, val maximum: Float, val step: Float, val neutral: Float) {
    EXPOSURE(R.string.image_editor_exposure, -2f, 2f, .1f, 0f), CONTRAST(R.string.image_editor_contrast, .5f, 1.5f, .05f, 1f),
    LEVELS(R.string.image_editor_levels, .5f, 2f, .05f, 1f), TEMPERATURE(R.string.image_editor_temperature, -1f, 1f, .05f, 0f),
    TINT(R.string.image_editor_tint, -1f, 1f, .05f, 0f), SATURATION(R.string.image_editor_saturation, -1f, 1f, .05f, 0f),
    VIBRANCE(R.string.image_editor_vibrance, -1f, 1f, .05f, 0f), STRAIGHTEN(R.string.image_editor_straighten, -45f, 45f, 1f, 0f),
    HUE(R.string.image_editor_hue, -180f, 180f, 1f, 0f), LIGHTNESS(R.string.image_editor_lightness, -1f, 1f, .05f, 0f),
    LUT_STRENGTH(R.string.image_editor_strength, 0f, 1f, .05f, 0f),
    BRUSH_SIZE(R.string.image_editor_brush_size, .01f, .5f, .01f, .15f),
    BRUSH_SOFTNESS(R.string.image_editor_softness, 0f, 1f, .05f, .5f),
    GRADIENT_FEATHER(R.string.image_editor_softness, 0f, 1f, .05f, .5f)
}

private val HSL_COLORS = IntArray(8) { index ->
    Color.HSVToColor(floatArrayOf(index * 45f, 0.8f, 1f))
}
