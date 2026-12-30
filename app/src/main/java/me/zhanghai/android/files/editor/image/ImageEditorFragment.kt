/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.app.Dialog
import android.content.ContentResolver
import android.content.Intent
import android.content.res.ColorStateList
import android.database.Cursor
import android.graphics.Color
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.databinding.ImageEditorFragmentBinding
import me.zhanghai.android.files.databinding.ShortHintBinding
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.ImageAiModels
import me.zhanghai.android.files.editor.image.ai.quickInstead
import me.zhanghai.android.files.editor.image.ai.withImageAiModel
import me.zhanghai.android.files.editor.image.studio.AiCard
import me.zhanghai.android.files.editor.image.studio.AiStepFlow
import me.zhanghai.android.files.editor.image.studio.AreaKind
import me.zhanghai.android.files.editor.image.studio.EditorStudio
import me.zhanghai.android.files.editor.image.studio.LookCardView
import me.zhanghai.android.files.editor.image.studio.MASK_TINT
import me.zhanghai.android.files.editor.image.studio.RatioDrawable
import me.zhanghai.android.files.editor.image.studio.dot
import me.zhanghai.android.files.editor.image.studio.fitItems
import me.zhanghai.android.files.editor.image.studio.outline
import me.zhanghai.android.files.editor.image.studio.plainName
import me.zhanghai.android.files.editor.image.studio.showItem
import me.zhanghai.android.files.editor.image.studio.showSelection
import me.zhanghai.android.files.editor.image.studio.sign
import me.zhanghai.android.files.editor.image.studio.strip
import me.zhanghai.android.files.editor.image.studio.widerWithFont
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.BarActionButton
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.centreBarLabel
import me.zhanghai.android.files.ui.showBarIcons
import me.zhanghai.android.files.ui.showHint
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.image.bindFileSharing
import me.zhanghai.android.files.viewer.image.editedShareModel
import me.zhanghai.android.files.viewer.image.shareFiles
import me.zhanghai.android.files.file.MimeType
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java8.nio.file.Paths

class ImageEditorFragment : Fragment() {
    private val model by viewModels<ImageEditorViewModel>()
    private lateinit var binding: ImageEditorFragmentBinding
    /** How the editor looks in the new design; null in the classic one. */
    private var studio: EditorStudio? = null
    private lateinit var cropOverlay: CropOverlayView
    private lateinit var localOverlay: LocalMaskOverlayView
    private lateinit var clippingOverlay: ClippingOverlayView
    private lateinit var cutoutOverlay: ClippingOverlayView
    private lateinit var histogramView: HistogramView
    private var clippingVisible = false
    private var tool = Tool.LIGHT
    private var cropRatioIndex = 0
    private var adjustment = Adjustment.EXPOSURE
    private var hslRange = 0
    private var gradingBand = 0
    private var curveChannel = 0
    private var exportDialog: Dialog? = null
    private var showingOriginal = false
    private var selectedLutId: String? = null
    private var renderedLookSignature: List<String> = emptyList()
    private var lookTiles: List<LookTile> = emptyList()
    private var selectedLocalIndex = -1
    private var localBrushSize = .15f
    private var localBrushSoftness = .5f
    private var localBrushErase = false
    private var localMaskVisible = true
    private var healBrushSize = .08f
    private var aiMode = AiMode.TAP
    private var aiBestQuality = false
    private var aiSelectionButton: View? = null
    // What the saved state brought, or the draft last written to a file (see ImageEditorDrafts).
    private var restoredDraft: String? = null
    private var draftFileName: String? = null
    private val openLut = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data ?: return@registerForActivityResult
        val resolver = requireContext().contentResolver
        lifecycleScope.launch {
            // A cloud provider can answer this query over the network.
            val name = withContext(Dispatchers.IO) { displayName(resolver, uri) }
            if (name == null || !name.endsWith(".cube", ignoreCase = true)) {
                showToast(R.string.image_editor_lut_import_error)
                return@launch
            }
            // The model outlives this fragment: a configuration change can land before it answers.
            model.importLut(uri, name) { if (!it && isAdded) showToast(R.string.image_editor_lut_import_error) }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
        if (!Settings.isNewDesign) {
            return ImageEditorFragmentBinding.inflate(inflater, container, false).also { binding = it }.root
        }
        // The studio's layout carries the same ids, so everything below fills both designs.
        val frame = inflater.inflate(R.layout.image_editor_studio, container, false) as FrameLayout
        binding = ImageEditorFragmentBinding.bind(frame.findViewById(R.id.studioRoot))
        return frame
    }

    private val studioHost = object : EditorStudio.Host {
        override val preview get() = model.uiState.value.preview
        override val automaticHint get() = model.automaticHint
        override val showingOriginal get() = this@ImageEditorFragment.showingOriginal
        override fun valueOf(adjustment: Adjustment) = currentValue(adjustment)
        override fun textOf(adjustment: Adjustment, value: Float) = formatValue(value, adjustment)
        override fun percent(share: Float) = percentValue(share * 100f)
        override fun resetAdjustment() {
            if (!binding.ruler.isEnabled) return
            binding.ruler.value = adjustment.neutral
            setValue(adjustment, adjustment.neutral, true)
            updateValueText()
        }
        override fun showOriginal(original: Boolean) = setShowingOriginal(original)
        override fun leave() = this@ImageEditorFragment.leave()
        override val comparable get() = model.uiState.value.let { state ->
            state.originalPreview.takeUnless { state.changedGeometry }
        }
        override fun onRemoveModels(bytes: Long) = confirmRemoveAiModels(bytes)
        override fun onAiCard(card: AiCard) = when (card) {
            AiCard.CUTOUT -> openAiMode(AiMode.SUBJECT)
            AiCard.TAP -> openAiMode(AiMode.TAP)
            AiCard.ERASE -> openAiMode(AiMode.ERASE)
            AiCard.UPSCALE -> openAiMode(AiMode.UPSCALE)
            AiCard.AUTO -> {
                showTool(Tool.LIGHT)
                model.autoAdjust()
                configureRuler()
            }
            AiCard.HEAL -> showTool(Tool.HEAL)
        }
        override fun cancelTool() {
            recipeBefore?.let(model::restore)
            showTool(dockedTool)
        }
        override fun keepTool() = showTool(dockedTool)
        override fun onFinger(down: Boolean) = showMaskWhileTouched(down)
    }

    /** The AI steps of the new design, one state at a time. */
    private var aiStep: AiStepFlow? = null

    private val aiStepHost = object : AiStepFlow.Host {
        override fun withModel(model: ImageAiModel, title: Int, action: () -> Unit) = this@ImageEditorFragment.withModel(model, title, action)
        override fun withBrush(button: View): View = LinearLayout(requireContext()).apply {
            gravity = Gravity.CENTER_VERTICAL
            if (isSidePanel || resources.configuration.fontScale > 1.3f) orientation = LinearLayout.VERTICAL
            addView(aiBrushButtons())
            addView(button, LinearLayout.LayoutParams(
                if (orientation == LinearLayout.VERTICAL) ViewGroup.LayoutParams.MATCH_PARENT else 0,
                ViewGroup.LayoutParams.WRAP_CONTENT, if (orientation == LinearLayout.VERTICAL) 0f else 1f
            ).apply { if (orientation == LinearLayout.HORIZONTAL) marginStart = dp(8) })
        }

        override fun paint(mask: BrushMask, onPainted: (BrushMask) -> Unit) {
            aiPainting = true
            showAiBrush()
            localOverlay.mask = mask
            localOverlay.tint = MASK_TINT
            localOverlay.onMaskChanged = { painted, _ -> onPainted(painted as BrushMask) }
            localOverlay.isVisible = true
        }
        override fun stopPainting() {
            aiPainting = false
            localOverlay.isVisible = false
        }
        override fun toAiStudio() = showTool(Tool.AI)
    }
    private var aiPainting = false

    /** The recipe a tool with its own bar was opened with, for its X, and the tool of the dock it goes back to. */
    private var recipeBefore: ImageStep? = null
    private var dockedTool = Tool.LIGHT

    /** From the AI studio to the picture with one AI step chosen. */
    private fun openAiMode(mode: AiMode) {
        if (showingOriginal) setShowingOriginal(false)
        aiMode = mode
        studio?.showAiStudio(false)
        aiStep?.open(mode)
        updateCutoutVisibility()
        updateCropBounds()
    }

    // Backgrounded editors get killed: keep unsaved edits so that they are back on return (the saved sidecar is untouched).
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Heavy brush masks make a draft of several hundred KB, past the Binder limit (TransactionTooLargeException).
        if (!model.isLoaded) {
            // Left again before the draft was read: it is still the only copy.
            outState.putString(STATE_DRAFT, restoredDraft)
            outState.putString(STATE_DRAFT_FILE, draftFileName)
        }
        model.draftJson()?.let { draft ->
            if (draft.length <= MAX_DRAFT_CHARS) {
                if (!draft.startsWith("ai-")) {
                    ImageEditorDrafts.delete(draftFileName)
                    draftFileName = null
                } else {
                    outState.putString(STATE_DRAFT_FILE, draftFileName)
                }
                outState.putString(STATE_DRAFT, draft)
            } else {
                draftFileName = ImageEditorDrafts.write(draft, draftFileName)
                outState.putString(STATE_DRAFT_FILE, draftFileName)
            }
        }
        outState.putBoolean(STATE_LEAVE_DIALOG, leaveDialogOpen)
        (exportOptionsDialog as? AlertDialog)?.takeIf { it.isShowing }?.let {
            val options = imageExportOptions(it)
            outState.putBoolean(STATE_EXPORT_DIALOG, true)
            outState.putString(STATE_EXPORT_FORMAT, options.format?.name)
            outState.putString(STATE_EXPORT_SIZE, options.size.name)
            outState.putBoolean(STATE_EXPORT_METADATA, options.stripMetadata)
        }
    }

    override fun onViewCreated(view: View, state: Bundle?) {
        val source = File(requireArguments().getString(ARG_PATH)!!)
        bindFileSharing()
        restoredDraft = state?.getString(STATE_DRAFT)
        draftFileName = state?.getString(STATE_DRAFT_FILE)
        studio = if (Settings.isNewDesign) EditorStudio(this, view as FrameLayout, binding, studioHost) else null
        aiStep = studio?.let { AiStepFlow(this, it, model, aiStepHost) }
        applyPanelPosition()
        binding.previewContainer.doOnLayout { preview ->
            model.initialize(source, maxOf(1, preview.width, preview.height), restoredDraft, draftFileName)
        }
        // "Save changes?" was open before a rotation: ask again.
        if (state?.getBoolean(STATE_LEAVE_DIALOG) == true &&
            (model.uiState.value.dirty || isWaitingForRestoredDraft())) leave()
        // No visible title: it would be cut short between the actions on phones; TalkBack still reads the window title.
        requireActivity().title = getString(R.string.image_editor_title)
        binding.toolbar.title = null
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        binding.toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
        binding.toolbar.setNavigationOnClickListener { leave() }
        binding.toolbar.inflateMenu(R.menu.image_editor)
        binding.toolbar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitToolbarActions() }
        binding.toolbar.menu.findItem(R.id.action_panel_bottom)?.apply {
            // Only wide landscape windows have a side panel to choose against.
            isVisible = binding.workArea != null
            isChecked = panelAtBottom
        }
        binding.toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_compare -> setShowingOriginal(!showingOriginal)
                R.id.action_clear_eraser -> clearEraser()
                R.id.action_undo -> model.undo()
                R.id.action_redo -> model.redo()
                R.id.action_save -> model.save()
                R.id.action_reset -> model.reset()
                R.id.action_share -> model.share(editedShareModel)
                R.id.action_export -> {
                    exportOptionsDialog = showImageExportDialog(
                        requireContext(), R.string.image_editor_export_copy, model::export
                    )
                }
                R.id.action_panel_bottom -> {
                    it.isChecked = !it.isChecked
                    defaultSharedPreferences.edit { putBoolean(KEY_PANEL_BOTTOM, it.isChecked) }
                    applyPanelPosition()
                    // Chips and buttons lie differently beside the picture; the new design also moves the floating
                    // brush card of "Remove spots" home or out when the column appears or goes.
                    val studio = studio
                    if (studio == null) fillTool(tool) else studio.showTool(tool) { fillTool(tool) }
                }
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
        if (state?.getBoolean(STATE_EXPORT_DIALOG) == true) {
            val options = ImageExportOptions(
                state.getString(STATE_EXPORT_FORMAT)?.let(ImageExportFormat::valueOf),
                state.getString(STATE_EXPORT_SIZE)?.let(ImageExportSize::valueOf) ?: ImageExportSize.ORIGINAL,
                state.getBoolean(STATE_EXPORT_METADATA)
            )
            exportOptionsDialog = showImageExportDialog(
                requireContext(), R.string.image_editor_export_copy, options, model::export
            )
        }
        if (studio == null) applySystemBarInsets()
        clippingOverlay = ClippingOverlayView(requireContext()).apply { visibility = View.GONE }
        binding.previewContainer.addView(clippingOverlay, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        cutoutOverlay = ClippingOverlayView(requireContext()).apply {
            visibility = View.GONE
            contentDescription = getString(R.string.image_editor_ai_tap_hint)
            var down = PointF()
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> down = PointF(event.x, event.y)
                    MotionEvent.ACTION_UP -> {
                        val bounds = imageBounds
                        // A tap, not a drag, on the picture itself.
                        if (aiMode == AiMode.TAP && !bounds.isEmpty && bounds.contains(event.x, event.y) &&
                            kotlin.math.hypot(event.x - down.x, event.y - down.y) < dp(16)) {
                            val x = (event.x - bounds.left) / bounds.width()
                            val y = (event.y - bounds.top) / bounds.height()
                            view.performClick()
                            withModel(ImageAiModel.MOBILE_SAM, if (studio == null) R.string.image_editor_ai_tap else R.string.image_editor_ai_card_tap) {
                                model.cutoutTap(x, y)
                            }
                        }
                    }
                }
                aiMode == AiMode.TAP
            }
        }
        binding.previewContainer.addView(cutoutOverlay, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        cropOverlay = CropOverlayView(requireContext()).apply {
            visibility = View.GONE
            studio = this@ImageEditorFragment.studio != null
        }
        binding.previewContainer.addView(cropOverlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        localOverlay = LocalMaskOverlayView(requireContext()).apply { visibility = View.GONE }
        localOverlay.onBrushPointBudgetReached = {
            showToast(R.string.image_editor_brush_point_budget_reached)
        }
        binding.previewContainer.addView(localOverlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        histogramView = HistogramView(requireContext()).apply {
            onGlass = studio != null
            contentDescription = getString(R.string.image_editor_histogram)
            ViewCompat.setStateDescription(this, getString(R.string.image_editor_state_off))
            setOnClickListener {
                clippingVisible = !clippingVisible
                isActivated = clippingVisible
                ViewCompat.setStateDescription(this, getString(
                    if (clippingVisible) R.string.image_editor_state_on else R.string.image_editor_state_off
                ))
                updateClippingVisibility()
            }
        }
        binding.histogramControl.addView(histogramView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        binding.autoButton.setOnClickListener {
            model.autoAdjust()
            configureRuler()
        }
        binding.valueRow?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> balanceValueText() }
        localOverlay.onPanZoom = ::panZoomPreview
        binding.preview.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateCropBounds() }
        buildTools()
        binding.toolScroll.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) updateToolWidths()
        }
        binding.toolScroll.post { updateToolWidths() }
        binding.controls.addOnLayoutChangeListener { controls, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
            // 840 dp holds every chip of the widest tool in one row on a tablet; phones stay full width.
            val width = if (controls.width > dp(840)) dp(840) else ViewGroup.LayoutParams.MATCH_PARENT
            binding.controls.children.forEach { child ->
                (child.layoutParams as? LinearLayout.LayoutParams)?.let { layoutParams ->
                    layoutParams.width = width
                    layoutParams.gravity = Gravity.CENTER_HORIZONTAL
                    child.layoutParams = layoutParams
                }
            }
        }
        val aiSession = model.aiStepSession
        if (studio != null && aiSession != null) {
            studio!!.showTool(Tool.AI) { fillTool(Tool.AI) }
            openAiMode(aiSession.mode)
        } else showTool(Tool.LIGHT)
        configureRulerButtons()
        configurePreviewTouch()
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = when {
                studio?.onBack() == true -> Unit
                aiStep?.onBack() == true -> Unit
                studio?.isAiStudioOpen == true -> showTool(dockedTool)
                studio != null && tool !in DOCKED_TOOLS -> studioHost.cancelTool()
                else -> leave()
            }
        })
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.uiState.collect(::render)
            }
        }
    }

    /** True while the panel stands beside the picture: rows wrap there instead of scrolling sideways, and a low window scrolls them. */
    private val isSidePanel: Boolean
        get() = binding.workArea != null && !panelAtBottom

    /** The classic column, between its margins. */
    private val sidePanelLine: Int
        get() = requireContext().widerWithFont(resources.getDimensionPixelSize(R.dimen.image_editor_side_panel_width)) - 2 * dp(16)

    private val panelAtBottom: Boolean
        get() = defaultSharedPreferences.getBoolean(KEY_PANEL_BOTTOM, false)

    /**
     * Wide landscape windows can hold the panel beside the picture or below it; the owner's default is below, like
     * on the phone. The panel's own padding carries the navigation bar inset, so it is kept across the swap.
     */
    private fun applyPanelPosition() {
        val workArea = binding.workArea ?: return
        val bottom = panelAtBottom
        val controls = binding.controls
        val padding = intArrayOf(controls.paddingLeft, controls.paddingTop, controls.paddingRight, controls.paddingBottom)
        workArea.orientation = if (bottom) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        binding.previewContainer.layoutParams = if (bottom) {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        } else {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        controls.layoutParams = if (bottom) {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            LinearLayout.LayoutParams(
                studio?.columnWidth ?: (sidePanelLine + 2 * dp(16)),
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        controls.gravity = Gravity.NO_GRAVITY
        if (studio == null) controls.setBackgroundResource(
            if (bottom) R.drawable.image_editor_panel_background else R.drawable.image_editor_panel_background_side
        )
        controls.setPadding(padding[0], padding[1], padding[2], padding[3])
        arrangeSidePanel(workArea, !bottom)
        binding.toolRow.post { updateToolWidths() }
        // The panel beside the picture has other edges than the one below it.
        ViewCompat.requestApplyInsets(binding.root)
    }

    private var toolRail: ScrollView? = null
    private var panelTitle: TextView? = null
    /** The classic panel beside the picture: the title with "Auto" at its end, and what scrolls between it and the ruler. */
    private var panelHead: LinearLayout? = null
    private var panelList: FittingScrollView? = null

    /**
     * The side panel reads like a desktop editor's: the tools stand as a rail at the right edge, the panel carries the
     * tool's name as its title, and the adjustment chips wrap into lines so none is cut off. The bottom panel keeps the
     * scrolling rows. The rows move between their containers; their ids and listeners stay the same.
     */
    private fun arrangeSidePanel(workArea: LinearLayout, side: Boolean) {
        val toolRow = binding.toolRow
        val choiceRow = binding.choiceRow
        val controls = binding.controls
        (toolRow.parent as? ViewGroup)?.removeView(toolRow)
        (choiceRow.parent as? ViewGroup)?.removeView(choiceRow)
        if (side) {
            val rail = toolRail ?: ScrollView(requireContext()).apply {
                isVerticalScrollBarEnabled = false
                if (studio == null) setBackgroundResource(R.drawable.image_editor_panel_background_side)
                contentDescription = getString(R.string.image_editor_tools)
            }.also { toolRail = it }
            toolRow.orientation = LinearLayout.VERTICAL
            toolRow.setPadding(dp(4), 0, dp(4), 0)
            rail.addView(toolRow, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            if (rail.parent == null) {
                workArea.addView(rail, LinearLayout.LayoutParams(dp(72), LinearLayout.LayoutParams.MATCH_PARENT))
                studio?.rail(rail) ?: rail.apply {
                    isVerticalFadingEdgeEnabled = true
                    setFadingEdgeLength(dp(12))
                    addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                        if (bottom - top != oldBottom - oldTop) post { updateToolWidths() }
                    }
                }
            }
            binding.toolScroll.isVisible = false
        } else {
            toolRail?.let { (it.parent as? ViewGroup)?.removeView(it) }
            toolRow.orientation = LinearLayout.HORIZONTAL
            toolRow.setPadding(dp(8), 0, dp(8), 0)
            binding.toolScroll.addView(toolRow, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            binding.toolScroll.isVisible = true
        }
        studio?.dropChoiceList()
        dropPanelList()
        if (isSidePanel) {
            // AppCompatTextView: TextViewCompat auto-size only works below API 27 on AutoSizeableTextView.
            val title = panelTitle ?: AppCompatTextView(requireContext()).apply {
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                setTextColor(requireContext().getColorByAttr(android.R.attr.textColorPrimary))
                isFocusable = false
                if (studio != null) {
                    setTextAppearance(R.style.TextAppearance_Ordo_Studio_Title)
                    setPadding(dp(13), dp(5), dp(13), dp(8))
                }
            }.also { panelTitle = it }
            title.text = getString(tool.label)
            choiceRow.isSingleLine = false
            val studio = studio ?: return fillPanelList(title)
            if (title.parent == null) controls.addView(title, 0, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            controls.addView(
                studio.choiceList(choiceRow), controls.indexOfChild(binding.choiceScroll), LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8); marginEnd = dp(8) }
            )
            binding.choiceScroll.isVisible = false
        } else {
            if (studio != null) panelTitle?.let { (it.parent as? ViewGroup)?.removeView(it) }
            choiceRow.isSingleLine = true
            binding.choiceScroll.addView(choiceRow, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            binding.choiceScroll.isVisible = true
        }
    }

    /**
     * The classic panel beside the picture: title and "Auto", then everything a tool offers, which scrolls where the window is
     * too low for it, and right under that value and ruler, always in reach.
     */
    private fun fillPanelList(title: TextView) {
        val controls = binding.controls
        val head = panelHead ?: LinearLayout(requireContext()).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(16), 0, dp(16), 0)
            title.maxLines = 1
            title.gravity = Gravity.CENTER_VERTICAL
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                title, 14, (22 * resources.configuration.fontScale).toInt().coerceAtLeast(22), 1, TypedValue.COMPLEX_UNIT_DIP
            )
            addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        }.also { panelHead = it }
        val list = panelList ?: FittingScrollView(requireContext()).apply {
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(16))
            addView(LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL })
        }.also { panelList = it }
        val rows = list.getChildAt(0) as LinearLayout
        (binding.autoButton.parent as ViewGroup).removeView(binding.autoButton)
        head.addView(binding.autoButton)
        for (view in listOf(binding.histogramControl, binding.specialControl)) controls.removeView(view)
        rows.addView(binding.choiceRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(16); marginEnd = dp(16)
        })
        rows.addView(binding.specialControl)
        // In a low window what is tapped comes first and the histogram scrolls in under it.
        rows.addView(binding.histogramControl, if (sidePanelHasRoom(resources.configuration.screenHeightDp)) 0 else 2)
        controls.addView(head, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        controls.addView(list, 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        binding.choiceScroll.isVisible = false
    }

    /** Puts what [fillPanelList] took back to its place in the panel below the picture. */
    private fun dropPanelList() {
        val list = panelList?.takeIf { it.parent != null } ?: return
        val controls = binding.controls
        controls.removeView(list)
        controls.removeView(panelHead)
        (list.getChildAt(0) as ViewGroup).removeAllViews()
        controls.addView(binding.histogramControl, 0)
        controls.addView(binding.specialControl, controls.indexOfChild(binding.choiceScroll) + 1)
        panelHead?.removeView(binding.autoButton)
        (binding.valueText.parent as ViewGroup).addView(binding.autoButton)
    }

    /** What the panel says beside the picture: on a low window only where "Auto" needs the line anyway; the rail names the tool too. */
    private fun showPanelHead(tool: Tool) {
        panelHead?.isVisible = tool == Tool.LIGHT || sidePanelHasRoom(resources.configuration.screenHeightDp)
    }

    private var toolbarIcons = -1
    private var toolbarWidth = -1
    private var toolbarCap = 4

    /**
     * "Save" stays one whole word: the icon actions that do not fit beside it move into the ⋮ menu, the least used
     * first. Five forced actions left it a sliver on a zoomed phone ("Sp/eic") and pushed the ⋮ off the bar.
     */
    private fun fitToolbarActions() {
        val toolbar = binding.toolbar
        val save = toolbar.findViewById<TextView>(R.id.action_save) ?: return
        // An ActionMenuItemView reused from an icon retains its 12 dp start padding.
        // Set both sides on the actual text item, leaving the 48 dp minimum untouched.
        val inset = dp(4)
        if (save.paddingLeft != inset || save.paddingRight != inset) {
            save.setPadding(inset, save.paddingTop, inset, save.paddingBottom)
            toolbar.post { toolbar.requestLayout() }
            return
        }
        save.centreBarLabel()
        val width = toolbar.width - toolbar.paddingLeft - toolbar.paddingRight
        if (width <= 0) return
        if (width != toolbarWidth) {
            // A new width starts from an estimate; the laid-out bar corrects it below.
            toolbarWidth = width
            toolbarCap = 4
            val label = save.transformationMethod?.getTransformation(save.text, save) ?: save.text
            val saveWidth = save.paint.measureText(label.toString()).toInt() + save.paddingLeft + save.paddingRight +
                dp(2)
            toolbarIcons = -1
            applyToolbarIcons(editorToolbarIconCount(width, saveWidth, dp(48), dp(56)))
            return
        }
        // The bar has no title, so the layouts drop the title inset after Back (it held 72 dp and squeezed the ⋮ on a
        // 384 dp phone). The real layout decides the last few dp (font metrics differ): a squeezed ⋮ gives one icon
        // back to the menu for good at this width; a gap after Back that holds one more icon takes one out of it.
        val menuView = toolbar.children.firstOrNull { it is androidx.appcompat.widget.ActionMenuView } as? ViewGroup
            ?: return
        val overflow = menuView.children.firstOrNull { it.id == View.NO_ID }
        val navigation = toolbar.children.firstOrNull { it is android.widget.ImageButton && it.isShown }
        val squeezed = overflow != null && overflow.width in 1 until overflow.minimumWidth ||
            menuView.right > toolbar.width - toolbar.paddingRight
        val gap = menuView.left - (navigation?.right ?: (toolbar.paddingLeft + dp(56)))
        val icons = when {
            squeezed && toolbarIcons > 0 -> (toolbarIcons - 1).also { toolbarCap = it }
            !squeezed && gap >= dp(48) + dp(4) && toolbarIcons < toolbarCap -> toolbarIcons + 1
            else -> toolbarIcons
        }
        applyToolbarIcons(icons)
    }

    private fun applyToolbarIcons(icons: Int) {
        val toolbar = binding.toolbar
        if (icons == toolbarIcons) return
        toolbarIcons = icons
        toolbar.showBarIcons(TOOLBAR_ICONS, icons)
        // Recheck only after layout. A posted measurement can still see the previous,
        // squeezed menu and needlessly drop another icon.
        toolbar.post { toolbar.requestLayout() }
    }

    /** Centres the value over the ruler while it fits between Auto and Auto's mirror image; else it takes the room. */
    private fun balanceValueText() {
        val row = binding.valueRow ?: return
        val auto = if (binding.autoButton.isVisible) binding.autoButton.width else 0
        val mirror = (auto + row.paddingEnd - row.paddingStart).coerceAtLeast(0)
        val label = binding.valueText.paint.measureText(binding.valueText.text.toString())
        val room = row.width - row.paddingStart - row.paddingEnd - auto - mirror
        val start = if (label <= room) mirror else 0
        if (binding.valueText.paddingStart != start) binding.valueText.updatePaddingRelative(start = start)
    }

    private fun applySystemBarInsets() {
        val panelPaddingBottom = binding.controls.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.appBar.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            val navigation = windowInsets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            )
            // Beside the picture the panel touches no edge of the screen but the lower one; the rail stands at the outer one.
            val beside = isSidePanel
            binding.controls.updatePadding(
                left = if (beside) 0 else navigation.left, right = if (beside) 0 else navigation.right,
                bottom = panelPaddingBottom + navigation.bottom
            )
            // The photo ends above three buttons, as in the new design (EditorStudio); a gesture line lies over it.
            if (studio == null) binding.previewContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = if (beside) windowInsets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom else 0
            }
            toolRail?.apply {
                val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                setPadding(if (rtl) navigation.left else 0, dp(4), if (rtl) 0 else navigation.right, dp(4) + navigation.bottom)
                post { updateToolWidths() }
            }
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun buildTools() {
        studio?.let { return it.buildDock(::showTool) }
        val foreground = AppCompatResources.getColorStateList(requireContext(), R.color.image_editor_tool_foreground)
        Tool.entries.forEach { item ->
            val button = BarActionButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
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
                minHeight = dp(if (isSidePanel) 60 else 72)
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
        // Posted and layout callbacks can run after a configuration change detached this fragment.
        if (!isAdded) return
        val row = binding.toolRow
        if (row.orientation == LinearLayout.VERTICAL) {
            studio?.let { return it.fitRail() }
            return fitRail(toolRail ?: return, row.children.filterIsInstance<MaterialButton>().toList())
        }
        // The dock's items know their own width.
        if (studio != null) return
        val viewportWidth = binding.toolScroll.width
        if (viewportWidth <= 0) return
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

    /** The rail is as wide as its longest name needs, within limits; past them the names get smaller, all alike. */
    private fun fitRail(rail: ScrollView, buttons: List<MaterialButton>) {
        if (buttons.isEmpty()) return
        val edges = 4 * dp(4)
        buttons.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) }
        val widest = buttons.maxOf { it.paint.measureText(it.text.toString()) }
        val width = kotlin.math.ceil(widest).toInt().plus(edges).coerceIn(dp(72), requireContext().widerWithFont(dp(72)))
        if (widest > width - edges) {
            val size = buttons.first().textSize * (width - edges) / widest
            buttons.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_PX, size) }
        }
        rail.updateLayoutParams { this.width = width + rail.paddingLeft + rail.paddingRight }
        val lines = buttons.first().paint.fontMetricsInt
        rail.fitItems(binding.toolRow, maxOf(dp(60), dp(24 + 4 + 12) + lines.bottom - lines.top), dp(96))
        showChosenTool()
    }

    private fun showChosenTool() {
        val chosen = binding.toolRow.children.firstOrNull { it.isSelected } ?: return
        toolRail?.takeIf { it.isShown }?.post { toolRail?.showItem(chosen) }
    }

    private fun showTool(selected: Tool) {
        val studio = studio ?: return fillTool(selected).also {
            panelList?.scrollTo(0, 0)
            showChosenTool()
        }
        aiStep?.close()
        if (selected in DOCKED_TOOLS) dockedTool = selected
        else if (selected != Tool.AI && (selected != tool || recipeBefore == null)) recipeBefore = model.currentStep
        areaPlacing = false
        areaPicking = false
        studio.showTool(selected) { fillTool(selected) }
        updateCropBounds()
    }

    private fun fillTool(selected: Tool) {
        tool = selected
        binding.toolbar.menu.findItem(R.id.action_clear_eraser)?.isVisible = false
        // A cut-out belongs to its tool; leaving it frees the model.
        if (selected != Tool.AI) model.clearCutout()
        // Cropping and the AI tools work on the whole picture; every other tool keeps the zoom.
        if (selected == Tool.CROP || selected == Tool.AI) {
            binding.preview.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
        binding.toolRow.children.forEach { it.isSelected = it.tag == selected }
        panelTitle?.text = getString(if (studio == null) selected.label else selected.plainName)
        showPanelHead(selected)
        // A tool's own bar names it already.
        if (studio != null) panelTitle?.isVisible = selected in DOCKED_TOOLS
        binding.valueText.isVisible = selected != Tool.CURVES
        binding.autoButton.isVisible = selected == Tool.LIGHT && studio == null
        if (studio == null) binding.histogramControl.isVisible = selected == Tool.LIGHT || selected == Tool.CURVES
        model.setCropping(selected == Tool.CROP)
        model.setLookPreviewsActive(selected == Tool.LOOKS)
        cropOverlay.isVisible = selected == Tool.CROP && model.uiState.value.preview != null
        localOverlay.isVisible = brushOverlayActive && model.uiState.value.preview != null
        updateClippingVisibility()
        binding.specialControl.removeAllViews()
        binding.specialControl.isVisible = selected == Tool.CURVES || selected == Tool.HSL || selected == Tool.GRADING ||
            selected == Tool.CROP || selected == Tool.LOOKS || selected == Tool.LOCAL || selected == Tool.AI
        when (selected) {
            Tool.CROP -> showCropControls()
            Tool.LIGHT -> showAdjustments(listOf(
                Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.HIGHLIGHTS, Adjustment.SHADOWS,
                Adjustment.WHITES, Adjustment.BLACKS, Adjustment.LEVELS
            ))
            Tool.EFFECTS -> showAdjustments(listOf(
                Adjustment.CLARITY, Adjustment.TEXTURE, Adjustment.DEHAZE, Adjustment.VIGNETTE,
                Adjustment.VIGNETTE_MIDPOINT, Adjustment.VIGNETTE_FEATHER, Adjustment.GRAIN, Adjustment.GRAIN_SIZE
            ))
            Tool.DETAIL -> showAdjustments(listOf(
                Adjustment.SHARPEN, Adjustment.SHARPEN_RADIUS, Adjustment.SHARPEN_MASKING, Adjustment.NOISE_LUMINANCE,
                Adjustment.NOISE_COLOR
            ))
            Tool.COLOR -> showAdjustments(listOf(Adjustment.TEMPERATURE, Adjustment.TINT, Adjustment.SATURATION, Adjustment.VIBRANCE))
            Tool.HEAL -> showHealControls()
            Tool.LOCAL -> showLocalControls()
            Tool.CURVES -> showCurves()
            Tool.HSL -> showHsl()
            Tool.GRADING -> showGrading()
            Tool.LOOKS -> showLooks()
            // The new design first shows what the AI can do; a card then opens these controls.
            Tool.AI -> if (studio == null) showAiControls() else clearPanel()
        }
        updateCutoutVisibility()
    }

    private val brushOverlayActive
        get() = tool == Tool.LOCAL || tool == Tool.HEAL || (tool == Tool.AI && if (studio == null) aiMode == AiMode.ERASE else aiPainting)

    private fun updateCutoutVisibility() {
        cutoutOverlay.isVisible = tool == Tool.AI && (studio == null || aiStep?.isOpen == true) && (aiMode == AiMode.TAP || aiMode == AiMode.SUBJECT) &&
            !showingOriginal && model.uiState.value.preview != null
    }

    private fun showAiControls() {
        // Keep the existing panel while the model folder is read so the photo never jumps between tabs.
        if (binding.specialControl.childCount == 0) clearPanel()
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            // Loading the runtime and reading the model folder stay off the main thread.
            val (supported, ramBytes, downloaded) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Triple(ImageAiModels.is64Bit, ImageAiModels.ramBytes(context), ImageAiModels.downloadedBytes(context))
            }
            if (tool != Tool.AI) return@launch
            buildAiControls(supported, ramBytes, downloaded)
        }
    }

    private fun clearPanel() {
        binding.choiceRow.removeAllViews()
        binding.specialControl.removeAllViews()
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.rulerRow.isVisible = false
        binding.valueText.isVisible = false
        aiSelectionButton = null
    }

    private fun buildAiControls(supported: Boolean, ramBytes: Long, downloaded: Long) {
        clearPanel()
        val clearItem = binding.toolbar.menu.findItem(R.id.action_clear_eraser)!!
        clearItem.isVisible = false
        val panel = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        binding.specialControl.addView(panel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (!supported) {
            panel.addView(TextView(requireContext()).apply {
                setText(R.string.image_editor_ai_unsupported)
                textSize = 12f
            })
            return
        }
        choicesText(AiMode.entries.map { getString(it.label) }, aiMode.ordinal, AiMode.entries.map { requireContext().sign(it.icon) }) { index ->
            aiMode = AiMode.entries[index]
            model.clearCutout()
            showAiControls()
            if (aiMode == AiMode.SUBJECT) findSubject(ramBytes)
        }
        val hint = ShortHintBinding.inflate(layoutInflater, panel, true)
        val best = when (aiMode) {
            AiMode.SUBJECT -> ImageAiModel.BIREFNET_LITE
            AiMode.ERASE -> ImageAiModel.LAMA
            else -> null
        }
        val quick = best?.takeUnless { it.fits(ramBytes, true) }
        val canChoose = aiMode == AiMode.ERASE && quick == null
        if (aiMode == AiMode.ERASE && !canChoose) aiBestQuality = false
        val short = when (aiMode) {
            AiMode.TAP -> R.string.image_editor_hint_tap
            AiMode.SUBJECT -> R.string.image_editor_ai_subject_short
            AiMode.ERASE -> R.string.image_editor_ai_erase_short
            AiMode.UPSCALE -> R.string.image_editor_ai_upscale_short
        }
        val details = buildString {
            append(getString(aiMode.hint))
            if (quick != null) {
                append("\n\n").append(getString(R.string.image_editor_ai_quality)).append(": ")
                append(quickInstead(requireContext(), quick))
            }
        }
        val status = when {
            quick != null -> getString(R.string.image_editor_ai_fast)
            canChoose && aiBestQuality -> getString(R.string.image_editor_ai_quality)
            else -> null
        }
        hint.showHint(short, details, status, isSidePanel) { sheet ->
            if (canChoose) {
                addView(com.google.android.material.materialswitch.MaterialSwitch(context).apply {
                    setText(R.string.image_editor_ai_quality)
                    minHeight = dp(48)
                    isChecked = aiBestQuality
                    setOnCheckedChangeListener { _, checked ->
                        aiBestQuality = checked
                        hint.hintStatus.setText(R.string.image_editor_ai_quality)
                        hint.hintStatus.isVisible = checked
                    }
                })
            }
            if (downloaded > 0) {
                addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                    text = getString(R.string.image_editor_ai_remove_models,
                        android.text.format.Formatter.formatShortFileSize(context, downloaded))
                    isAllCaps = false
                    setOnClickListener {
                        sheet.dismiss()
                        confirmRemoveAiModels(downloaded)
                    }
                })
            }
        }
        val buttons = LinearLayout(requireContext()).apply {
            // Side by side the last one was cut off in the slim panel ("Leere").
            orientation = if (isSidePanel) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun button(label: Int, filled: Boolean = false, onClick: () -> Unit) = MaterialButton(
            requireContext(), null,
            if (filled) com.google.android.material.R.attr.materialButtonStyle
            else com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            setText(label)
            isAllCaps = false
            setOnClickListener { onClick() }
            minHeight = dp(48)
            if (!isSidePanel) updatePaddingRelative(start = dp(12), end = dp(12))
            buttons.addView(this, LinearLayout.LayoutParams(
                if (isSidePanel) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { if (!isSidePanel && buttons.childCount > 0) marginStart = dp(8) })
        }
        when (aiMode) {
            AiMode.TAP, AiMode.SUBJECT -> {
                aiSelectionButton = button(R.string.image_editor_ai_save_cutout, filled = true) { model.saveCutout() }
                    .apply { showSelection(model.hasCutout) }
                button(R.string.image_editor_ai_clear) { model.clearCutout() }
            }
            AiMode.ERASE -> {
                showAiBrush()
                if (model.eraseStrokes.strokes.isNotEmpty()) hint.subtitleText.visibility = View.INVISIBLE
                localOverlay.onMaskChanged = { mask, _ ->
                    model.eraseStrokes = mask as BrushMask
                    aiSelectionButton?.showSelection(mask.strokes.isNotEmpty())
                    hint.subtitleText.visibility = View.INVISIBLE
                }
                buttons.addView(aiBrushButtons())
                aiSelectionButton = button(R.string.image_editor_ai_erase_run, filled = true) {
                    val eraser = if (aiBestQuality) ImageAiModel.LAMA else ImageAiModel.MI_GAN
                    if (model.eraseStrokes.strokes.isNotEmpty()) {
                        withModel(eraser, R.string.image_editor_ai_erase) { model.erase(eraser) }
                    }
                }.apply { showSelection(model.eraseStrokes.strokes.isNotEmpty()) }
                val clear = button(R.string.image_editor_ai_clear, onClick = ::clearEraser)
                if (!isSidePanel) {
                    // The scroll view measures the whole row. Only Clear may move to the toolbar.
                    buttons.doOnLayout {
                        if (buttons.width > (buttons.parent as View).width) {
                            clear.isVisible = false
                            clearItem.isVisible = true
                        }
                    }
                }
            }
            AiMode.UPSCALE -> {
                button(R.string.image_editor_ai_upscale_run, filled = true) {
                    withModel(ImageAiModel.REAL_ESRGAN, R.string.image_editor_ai_upscale) { model.upscale() }
                }
            }
        }
        panel.addView(if (isSidePanel) buttons else HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false
            addView(buttons)
        })
        localOverlay.isVisible = brushOverlayActive && model.uiState.value.preview != null
        updateCutoutVisibility()
    }

    /** Runs [action] with [model] on the device; the new design shows a download in its own card. */
    private fun withModel(model: ImageAiModel, title: Int, action: () -> Unit) {
        val document = this.model.currentStep
        val session = this.model.aiStepSession
        val mode = aiMode
        withImageAiModel(model, title, studio) {
            if (tool == Tool.AI && aiMode == mode && this.model.aiStepSession === session &&
                this.model.currentStep === document) action()
        }
    }

    private fun findSubject(ramBytes: Long) {
        val auto = ImageAiModel.autoCutout(ramBytes, true)
        withModel(auto, R.string.image_editor_ai_subject) { model.cutoutAuto(auto) }
    }

    /** Direct brush size controls keep the photo at the same scale as the selection tools. */
    private fun aiBrushButtons(): View {
        val label = getString(R.string.image_editor_brush_size)
        val value = TextView(requireContext()).apply {
            gravity = Gravity.CENTER
            minWidth = dp(44)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun control(icon: Int, description: Int) = iconButton(icon, description, outlined = true).apply {
            contentDescription = getString(description, label)
            TooltipCompat.setTooltipText(this, contentDescription)
        }
        val minus = control(R.drawable.audio_remove_icon_24dp, R.string.image_editor_decrease)
        val plus = control(R.drawable.audio_add_icon_24dp, R.string.image_editor_increase)
        fun update() {
            value.text = formatValue(healBrushSize, Adjustment.BRUSH_SIZE)
            value.contentDescription = getString(R.string.image_editor_value, label, value.text)
            minus.isEnabled = healBrushSize > .015f
            plus.isEnabled = healBrushSize < MAX_HEAL_SIZE - .005f
        }
        update()
        for ((button, direction) in listOf(minus to -1, plus to 1)) {
            repeatButton(button, direction) {
                healBrushSize = (healBrushSize + direction * .01f).coerceIn(.01f, MAX_HEAL_SIZE)
                localOverlay.brushSize = healBrushSize
                studio?.showBrushSize(healBrushSize)
                update()
            }
        }
        return LinearLayout(requireContext()).apply {
            gravity = Gravity.CENTER
            addView(minus)
            addView(value)
            addView(plus)
        }
    }

    private fun clearEraser() {
        model.eraseStrokes = BrushMask()
        aiSelectionButton?.showSelection(false)
        localOverlay.mask = model.eraseStrokes
    }

    private fun showAiBrush() {
        binding.rulerRow.isVisible = false
        binding.valueText.isVisible = false
        localOverlay.mask = model.eraseStrokes
        localOverlay.showMask = true
        localOverlay.brushSize = healBrushSize
        localOverlay.brushSoftness = .5f
        localOverlay.brushErase = false
        localOverlay.maximumBrushStrokes = MAX_HEAL_STROKES
        localOverlay.onBrushStrokeLimitReached = { showToast(R.string.image_editor_heal_limit_reached) }
        localOverlay.brushPointBudget = MAX_BRUSH_POINTS_TOTAL
        localOverlay.contentDescription = getString(R.string.image_editor_ai_erase_hint)
    }

    private fun confirmRemoveAiModels(bytes: Long) {
        imageDialog(requireContext())
            .setTitle(R.string.ai_remove_title)
            .setMessage(getString(R.string.ai_remove_text, android.text.format.Formatter.formatShortFileSize(requireContext(), bytes)))
            .setNegativeButton(R.string.image_editor_cancel, null)
            .setPositiveButton(R.string.ai_remove_confirm) { _, _ ->
                model.clearCutout()
                val context = requireContext().applicationContext
                viewLifecycleOwner.lifecycleScope.launch {
                    ImageAiModels.removeAll(context)
                    showToast(R.string.ai_removed)
                    if (studio?.isAiStudioOpen == true) studio?.refreshAiState() else if (tool == Tool.AI) showAiControls()
                }
            }
            .show()
    }

    private fun describeBrush() {
        val label = getString(R.string.image_editor_brush_size)
        binding.ruler.contentDescription = label
        binding.minus.contentDescription = getString(R.string.image_editor_decrease, label)
        binding.plus.contentDescription = getString(R.string.image_editor_increase, label)
    }

    private fun showHealControls() {
        binding.choiceRow.removeAllViews()
        binding.specialControl.removeAllViews()
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.rulerRow.isVisible = true
        binding.ruler.isVisible = true
        adjustment = Adjustment.BRUSH_SIZE
        binding.ruler.minimum = .01f
        binding.ruler.maximum = MAX_HEAL_SIZE
        binding.ruler.step = .01f
        binding.ruler.neutral = healBrushSize
        binding.ruler.valueLabel = { formatValue(it) }
        describeBrush()
        // Coming from Looks with "None", the ruler was disabled; the brush size always works.
        binding.ruler.isEnabled = true
        binding.valueText.alpha = 1f
        binding.ruler.value = healBrushSize
        binding.ruler.onValueChanged = { value, _ ->
            healBrushSize = value.coerceIn(.01f, MAX_HEAL_SIZE)
            localOverlay.brushSize = healBrushSize
            studio?.showBrushSize(healBrushSize)
            updateValueText()
        }
        studio?.apply {
            brushRuler()
            hint(R.string.image_editor_hint_heal)
        }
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
        localOverlay.onMaskChanged = { mask, final ->
            model.updateHeal(HealOperation((mask as BrushMask).strokes), final)
        }
    }

    private fun showLocalControls() {
        val locals = model.uiState.value.recipe.operations.withIndex()
            .filter { it.value is LocalAdjustmentOperation }
        shownLocalTypes = locals.map { (it.value as LocalAdjustmentOperation).mask::class }
        if (locals.none { it.index == selectedLocalIndex }) selectedLocalIndex = locals.firstOrNull()?.index ?: -1
        binding.rulerRow.isVisible = selectedLocalIndex >= 0
        binding.valueText.isVisible = selectedLocalIndex >= 0
        studio?.let { return showArea(it, locals.map { local -> local.index }) }
        binding.choiceRow.removeAllViews()
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        binding.specialControl.removeAllViews()
        val panel = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        val contextRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
        }
        val pinList = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        locals.forEachIndexed { displayIndex, indexed ->
            val operation = indexed.value as LocalAdjustmentOperation
            val kind = localMaskKind(operation.mask)
            pinList.addView(localPinButton(
                displayIndex + 1, kind, operation.mask, indexed.index == selectedLocalIndex
            ).apply {
                // A hidden layer stays in the row, faded, and says so.
                if (!operation.visible) {
                    alpha = .5f
                    ViewCompat.setStateDescription(this, getString(R.string.image_editor_layer_hidden))
                }
                setOnClickListener {
                    selectedLocalIndex = indexed.index
                    showLocalControls()
                }
                setOnLongClickListener {
                    localAt(indexed.index)?.let { showLocalOptions(this, indexed.index, it) }
                    true
                }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        if (locals.isEmpty()) {
            // Nothing to pin yet: the three mask types stand in the middle, one tap each.
            contextRow.gravity = Gravity.CENTER
            val tiles = listOf(
                Triple(MENU_LINEAR, R.string.image_editor_linear_gradient, R.drawable.image_editor_gradient_icon_24dp),
                Triple(MENU_RADIAL, R.string.image_editor_radial_gradient, R.drawable.image_editor_radial_icon_24dp),
                Triple(MENU_BRUSH, R.string.image_editor_brush, R.drawable.image_editor_brush_icon_24dp),
                Triple(MENU_WHOLE, R.string.image_editor_whole_picture, R.drawable.image_editor_whole_picture_icon_24dp)
            ).map { (kind, label, icon) -> maskTypeButton(kind, label, icon) }
            // Side by side while every word fits its tile; two rows of two on a narrow screen or with a large font.
            val panelWidth = (binding.controls.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) -
                binding.specialControl.paddingStart - binding.specialControl.paddingEnd
            val widestWord = tiles.maxOf { tile ->
                tile.text.toString().split(' ').maxOf { tile.paint.measureText(it) }
            }
            val perRow = if (!isSidePanel && widestWord <= panelWidth / tiles.size - dp(16)) tiles.size else 2
            contextRow.orientation = LinearLayout.VERTICAL
            tiles.chunked(perRow).forEachIndexed { index, rowTiles ->
                // On one line and of one height, whether a name takes one line or two.
                val tileRow = LinearLayout(requireContext()).apply { isBaselineAligned = false }
                rowTiles.forEach { tile ->
                    tileRow.addView(tile, LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f
                    ).apply { marginStart = dp(4); marginEnd = dp(4) })
                }
                contextRow.addView(tileRow, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { if (index > 0) topMargin = dp(8) })
            }
        } else {
            val addButton = iconButton(
                R.drawable.image_editor_add_icon_24dp, R.string.image_editor_add_local, outlined = true
            ).apply {
                isEnabled = locals.size < MAX_LOCAL_ADJUSTMENTS
                alpha = if (isEnabled) 1f else .38f
                setOnClickListener { showAddLocalMenu(this) }
            }
            pinList.addView(addButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            val pins = HorizontalScrollView(requireContext()).apply {
                isHorizontalScrollBarEnabled = false
                fadeScrolledEdge()
                addView(pinList)
            }
            // The slim panel has no room for the areas and what is done with one in the same row.
            if (isSidePanel) panel.addView(pins, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
            else contextRow.addView(pins, LinearLayout.LayoutParams(0, dp(56), 1f))
        }

        val local = currentLocal()
        if (local != null) {
            if (!isSidePanel) contextRow.addView(contextDivider())
            if (local.mask !is WholePictureMask) contextRow.addView(maskVisibilityButton())
            if (local.mask is BrushMask) contextRow.addView(brushModeButtons())
            contextRow.addView(iconButton(
                R.drawable.image_editor_more_vert_icon_24dp,
                R.string.image_editor_more_local_options
            ).apply {
                setOnClickListener {
                    currentLocal()?.let { showLocalOptions(this, selectedLocalIndex, it) }
                }
            })
        }
        panel.addView(contextRow, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (locals.isEmpty()) ViewGroup.LayoutParams.WRAP_CONTENT else dp(56)
        ))
        binding.specialControl.addView(panel, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        if (local == null) {
            panel.addView(TextView(requireContext()).apply {
                text = getString(R.string.image_editor_add_local_hint)
                setTextColor(MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSurfaceVariant,
                    requireContext().getColorByAttr(android.R.attr.textColorSecondary)
                ))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(4), dp(16), dp(8))
            }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            localOverlay.mask = null
            return
        }
        adjustment = Adjustment.EXPOSURE
        val adjustmentChoices = listOf(
            Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.TEMPERATURE, Adjustment.TINT,
            Adjustment.SATURATION, Adjustment.VIBRANCE
        ).toMutableList()
        if (local.mask is BrushMask) adjustmentChoices += listOf(Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS)
        if (local.mask is RadialGradientMask) adjustmentChoices += Adjustment.GRADIENT_FEATHER
        adjustmentChoices += Adjustment.OPACITY
        val adjustmentRow = ChipGroup(requireContext()).apply {
            isSingleLine = !isSidePanel
            isSingleSelection = true
            isSelectionRequired = true
        }
        addChoices(adjustmentRow, adjustmentChoices.map { getString(it.label) }, icons = adjustmentChoices.map { requireContext().sign(it.outline) }) { index ->
            adjustment = adjustmentChoices[index]; configureRuler()
        }
        if (isSidePanel) {
            panel.addView(adjustmentRow, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        } else {
            panel.addView(HorizontalScrollView(requireContext()).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                addView(adjustmentRow)
            }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        }
        syncLocalOverlay(local)
        configureRuler()
    }

    /** A gradient or circle is being placed before adjusting it. */
    private var areaPlacing = false
    /** Another area is wanted: the choice of its kind is open. */
    private var areaPicking = false
    /** The tint of an area stays on instead of coming with the finger. */
    private var maskPinned = false

    /** Choose a part, place it if needed and adjust it. */
    private fun showArea(studio: EditorStudio, areas: List<Int>) {
        studio.clearStep()
        localOverlay.studio = true
        localOverlay.tint = MASK_TINT
        val local = currentLocal()
        if (local == null || areaPicking) {
            localOverlay.mask = null
            studio.photoButton(null)
            studio.toolBar(Tool.LOCAL.plainName, {
                if (areas.isEmpty()) studioHost.cancelTool() else { areaPicking = false; showLocalControls() }
            }, null) { anchor ->
                studio.menu(anchor) {
                    add(R.string.image_editor_whole_picture).setOnMenuItemClickListener { addLocal(MENU_WHOLE); true }
                }
            }
            studio.hideCompare()
            studio.areaStart { kind ->
                addLocal(when (kind) { AreaKind.GRADIENT -> MENU_LINEAR; AreaKind.CIRCLE -> MENU_RADIAL; AreaKind.BRUSH -> MENU_BRUSH })
            }
            return
        }
        val isBrush = local.mask is BrushMask
        studio.toolBar(Tool.LOCAL.plainName, studioHost::cancelTool, studioHost::keepTool) { anchor ->
            // The part as it is now: this bar outlives every change made below it.
            currentLocal()?.let { showLocalOptions(anchor, selectedLocalIndex, it) }
        }
        if (isBrush) studio.photoButton(if (localBrushErase) R.string.image_editor_paint else R.string.image_editor_erase) {
            localBrushErase = !localBrushErase
            localOverlay.brushErase = localBrushErase
            showLocalControls()
        } else studio.photoButton(null)
        syncLocalOverlay(local)
        if (areaPlacing) {
            studio.hint(R.string.image_editor_hint_area)
            studio.hideCompare()
            studio.step(studio.mainButton(R.string.onboarding_next, ::endPlacing))
            return
        }
        if (areas.size > 1) studio.areaChips(
            areas.mapIndexed { number, index ->
                val mask = localAt(index)!!.mask
                val kind = getString(localMaskKind(mask))
                Triple("${getString(areaName(mask))} ${number + 1}", getString(
                    if (index == selectedLocalIndex) R.string.image_editor_local_pin_selected else R.string.image_editor_local_pin, number + 1, kind
                ), areaSign(mask))
            }, areas.indexOf(selectedLocalIndex), areas.indices.filter { localAt(areas[it])?.visible == false }.toSet(),
            onSelect = { selectedLocalIndex = areas[it]; showLocalControls() },
            onOptions = { anchor, number -> localAt(areas[number])?.let { showLocalOptions(anchor, areas[number], it) } }
        )
        val items = areaAdjustments(local)
        if (adjustment !in items) adjustment = items.first()
        val row = ChipGroup(requireContext()).apply { isSingleLine = !isSidePanel }
        studio.showDials(row, items, items.indexOf(adjustment)) { adjustment = items[it]; configureRuler() }
        binding.specialControl.addView(
            if (isSidePanel) studio.filling(row) else studio.strip(row, 4),
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        binding.rulerRow.isVisible = true
        binding.valueText.isVisible = true
        configureRuler()
    }

    private fun endPlacing() {
        if (!areaPlacing) return
        areaPlacing = false
        studio?.crossFade { showLocalControls() }
        showMaskWhileTouched(false)
    }

    private fun areaName(mask: Mask) = when (mask) {
        is LinearGradientMask -> R.string.image_editor_area_gradient
        is RadialGradientMask -> R.string.image_editor_area_circle
        is BrushMask -> R.string.image_editor_brush
        WholePictureMask -> R.string.image_editor_whole_picture
    }

    private fun areaSign(mask: Mask) = when (mask) {
        is LinearGradientMask -> R.drawable.studio_linear_icon_24dp
        is RadialGradientMask -> R.drawable.studio_radial_icon_24dp
        is BrushMask -> R.drawable.studio_brush_icon_24dp
        WholePictureMask -> R.drawable.studio_whole_icon_24dp
    }

    private fun areaAdjustments(local: LocalAdjustmentOperation): List<Adjustment> = buildList {
        addAll(listOf(
            Adjustment.EXPOSURE, Adjustment.CONTRAST, Adjustment.TEMPERATURE, Adjustment.TINT, Adjustment.SATURATION, Adjustment.VIBRANCE
        ))
        if (local.mask is BrushMask) addAll(listOf(Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS))
        if (local.mask is RadialGradientMask) add(Adjustment.GRADIENT_FEATHER)
        add(Adjustment.OPACITY)
    }

    /** The part is tinted while it is put in place and while a finger is on it; then the photo shows its real effect. */
    private val isMaskShown: Boolean
        get() = if (studio == null) localMaskVisible else areaPlacing || maskPinned || fingerOnPhoto

    private var fingerOnPhoto = false
    private val hideMask = Runnable {
        fingerOnPhoto = false
        if (view != null && tool == Tool.LOCAL) localOverlay.showMask = isMaskShown
    }

    private fun showMaskWhileTouched(down: Boolean) {
        if (tool != Tool.LOCAL) return
        repeatHandler.removeCallbacks(hideMask)
        if (down) {
            fingerOnPhoto = true
            localOverlay.showMask = true
        } else repeatHandler.postDelayed(hideMask, 1000)
    }

    private fun localMaskKind(mask: Mask): Int = when (mask) {
        is LinearGradientMask -> R.string.image_editor_linear_gradient
        is RadialGradientMask -> R.string.image_editor_radial_gradient
        is BrushMask -> R.string.image_editor_brush
        WholePictureMask -> R.string.image_editor_whole_picture
    }

    private fun localMaskIcon(mask: Mask): Int = when (mask) {
        is LinearGradientMask -> R.drawable.image_editor_gradient_icon_24dp
        is RadialGradientMask -> R.drawable.image_editor_radial_icon_24dp
        is BrushMask -> R.drawable.image_editor_brush_icon_24dp
        WholePictureMask -> R.drawable.image_editor_whole_picture_icon_24dp
    }

    private fun localPinButton(number: Int, kind: Int, mask: Mask, selected: Boolean) =
        MaterialButton(
            requireContext(), null, com.google.android.material.R.attr.materialIconButtonFilledTonalStyle
        ).apply {
            text = number.toString()
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            icon = AppCompatResources.getDrawable(requireContext(), localMaskIcon(mask))
            iconSize = dp(18)
            iconPadding = dp(2)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            insetTop = dp(4)
            insetBottom = dp(4)
            insetLeft = dp(4)
            insetRight = dp(4)
            minWidth = 0
            minHeight = 0
            cornerRadius = dp(20)
            backgroundTintList = ColorStateList.valueOf(themedColor(
                if (selected) com.google.android.material.R.attr.colorSecondaryContainer
                else com.google.android.material.R.attr.colorSurfaceContainerHigh,
                android.R.attr.colorBackground
            ))
            val foreground = themedColor(
                if (selected) com.google.android.material.R.attr.colorOnSecondaryContainer
                else com.google.android.material.R.attr.colorOnSurfaceVariant,
                android.R.attr.textColorSecondary
            )
            setTextColor(foreground)
            iconTint = ColorStateList.valueOf(foreground)
            strokeColor = ColorStateList.valueOf(themedColor(
                androidx.appcompat.R.attr.colorPrimary, android.R.attr.colorPrimary
            ))
            strokeWidth = if (selected) dp(2) else 0
            isSelected = selected
            contentDescription = getString(
                if (selected) R.string.image_editor_local_pin_selected
                else R.string.image_editor_local_pin,
                number, getString(kind)
            )
            TooltipCompat.setTooltipText(this, contentDescription)
        }

    private fun showAddLocalMenu(anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, MENU_LINEAR, 0, R.string.image_editor_linear_gradient)
                .setIcon(R.drawable.image_editor_gradient_icon_24dp)
            menu.add(0, MENU_RADIAL, 1, R.string.image_editor_radial_gradient)
                .setIcon(R.drawable.image_editor_radial_icon_24dp)
            menu.add(0, MENU_BRUSH, 2, R.string.image_editor_brush)
                .setIcon(R.drawable.image_editor_brush_icon_24dp)
            menu.add(0, MENU_WHOLE, 3, R.string.image_editor_whole_picture)
                .setIcon(R.drawable.image_editor_whole_picture_icon_24dp)
            setForceShowIcon(true)
            setOnMenuItemClickListener { item ->
                if (item.itemId !in MENU_LINEAR..MENU_BRUSH && item.itemId != MENU_WHOLE) {
                    return@setOnMenuItemClickListener false
                }
                addLocal(item.itemId)
                true
            }
            show()
        }
    }

    private fun addLocal(kind: Int) {
        val mask = when (kind) {
            // The new design offers it for a sky: from the top down.
            MENU_LINEAR -> if (studio != null) LinearGradientMask(MaskPoint(.5f, .2f), MaskPoint(.5f, .55f))
                else LinearGradientMask(MaskPoint(.25f, .5f), MaskPoint(.75f, .5f))
            MENU_RADIAL -> RadialGradientMask(MaskPoint(.5f, .5f), .35f, .35f, feather = .5f)
            MENU_WHOLE -> WholePictureMask
            else -> BrushMask()
        }
        selectedLocalIndex = model.addLocal(LocalAdjustmentOperation(mask, listOf(ExposureOperation(0f))))
        areaPicking = false
        areaPlacing = studio != null && (kind == MENU_LINEAR || kind == MENU_RADIAL)
        adjustment = Adjustment.EXPOSURE
        studio?.crossFade { showLocalControls() } ?: showLocalControls()
        if (kind == MENU_BRUSH) studio?.hint(R.string.image_editor_hint_area_brush)
    }

    /** One labelled tonal button per mask type; the empty area state offers them directly. */
    private fun maskTypeButton(kind: Int, labelRes: Int, iconRes: Int) = MaterialButton(requireContext()).apply {
        text = getString(labelRes)
        icon = AppCompatResources.getDrawable(requireContext(), iconRes)
        // Icon above the name: three equal tiles fit any panel width, names wrap only between words.
        iconGravity = MaterialButton.ICON_GRAVITY_TOP
        iconPadding = dp(4)
        isAllCaps = false
        maxLines = 2
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        insetTop = 0
        insetBottom = 0
        minHeight = dp(72)
        cornerRadius = dp(16)
        setPadding(dp(4), dp(8), dp(4), dp(8))
        backgroundTintList = ColorStateList.valueOf(themedColor(
            com.google.android.material.R.attr.colorSecondaryContainer, android.R.attr.colorBackground
        ))
        val onContainer = themedColor(
            com.google.android.material.R.attr.colorOnSecondaryContainer, android.R.attr.textColorPrimary
        )
        setTextColor(onContainer)
        iconTint = ColorStateList.valueOf(onContainer)
        setOnClickListener { addLocal(kind) }
    }

    private fun showLocalOptions(anchor: View, index: Int, local: LocalAdjustmentOperation) {
        PopupMenu(requireContext(), anchor).apply {
            if (studio != null) {
                val areas = model.uiState.value.recipe.operations.count { it is LocalAdjustmentOperation }
                menu.add(0, MENU_ADD, 0, R.string.image_editor_area_more).isEnabled = areas < MAX_LOCAL_ADJUSTMENTS
                if (local.mask !is WholePictureMask) menu.add(0, MENU_PIN_MASK, 0, R.string.image_editor_area_show)
                    .setCheckable(true).isChecked = maskPinned
            }
            when (val mask = local.mask) {
                is LinearGradientMask -> menu.add(0, MENU_INVERT, 0, R.string.image_editor_invert)
                    .setCheckable(true).setChecked(mask.invert)
                    .setIcon(R.drawable.image_editor_invert_icon_24dp)
                is RadialGradientMask -> menu.add(0, MENU_INVERT, 0, R.string.image_editor_invert)
                    .setCheckable(true).setChecked(mask.invert)
                    .setIcon(R.drawable.image_editor_invert_icon_24dp)
                is BrushMask, WholePictureMask -> Unit
            }
            val layers = model.uiState.value.recipe.operations.indices
                .filter { model.uiState.value.recipe.operations[it] is LocalAdjustmentOperation }
            menu.add(0, MENU_LAYER_VISIBLE, 1, if (local.visible) R.string.image_editor_layer_hide else R.string.image_editor_layer_show)
                .setIcon(if (local.visible) R.drawable.image_editor_visibility_off_icon_24dp else R.drawable.image_editor_visibility_icon_24dp)
            menu.add(0, MENU_LAYER_UP, 2, R.string.image_editor_layer_up)
                .setIcon(R.drawable.image_editor_layer_up_icon_24dp).isEnabled = index != layers.last()
            menu.add(0, MENU_LAYER_DOWN, 3, R.string.image_editor_layer_down)
                .setIcon(R.drawable.image_editor_layer_down_icon_24dp).isEnabled = index != layers.first()
            menu.add(0, MENU_DELETE, 4, R.string.image_editor_delete_local)
                .setIcon(R.drawable.delete_icon_control_normal_24dp)
            setForceShowIcon(true)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    MENU_INVERT -> {
                        val mask = when (val currentMask = local.mask) {
                            is LinearGradientMask -> currentMask.copy(invert = !currentMask.invert)
                            is RadialGradientMask -> currentMask.copy(invert = !currentMask.invert)
                            is BrushMask, WholePictureMask -> return@setOnMenuItemClickListener false
                        }
                        model.updateLocal(index, local.copy(mask = mask))
                        true
                    }
                    MENU_ADD -> {
                        areaPicking = true
                        studio?.crossFade { showLocalControls() }
                        true
                    }
                    MENU_PIN_MASK -> {
                        maskPinned = !maskPinned
                        localOverlay.showMask = isMaskShown
                        true
                    }
                    MENU_LAYER_VISIBLE -> {
                        model.updateLocal(index, local.copy(visible = !local.visible))
                        showLocalControls()
                        true
                    }
                    MENU_LAYER_UP, MENU_LAYER_DOWN -> {
                        selectedLocalIndex = model.moveLocal(index, if (item.itemId == MENU_LAYER_UP) 1 else -1)
                        showLocalControls()
                        true
                    }
                    MENU_DELETE -> {
                        selectedLocalIndex = -1
                        model.removeLocal(index)
                        showLocalControls()
                        Snackbar.make(
                            binding.root, R.string.image_editor_local_deleted, Snackbar.LENGTH_LONG
                        ).setAction(R.string.image_editor_undo) { model.undo() }.show()
                        true
                    }
                    else -> false
                }
            }
            show()
        }
    }

    private fun maskVisibilityButton() = iconButton(
        if (localMaskVisible) R.drawable.image_editor_visibility_icon_24dp
        else R.drawable.image_editor_visibility_off_icon_24dp,
        R.string.image_editor_show_mask
    ).apply {
        isCheckable = true
        isChecked = localMaskVisible
        updateToggleStyle(this, localMaskVisible)
        setOnClickListener {
            localMaskVisible = isChecked
            localOverlay.showMask = isChecked
            setIconResource(if (isChecked) {
                R.drawable.image_editor_visibility_icon_24dp
            } else {
                R.drawable.image_editor_visibility_off_icon_24dp
            })
            updateToggleStyle(this, isChecked)
        }
    }

    private fun brushModeButtons(): MaterialButtonToggleGroup {
        val group = MaterialButtonToggleGroup(requireContext()).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val paint = iconButton(
            R.drawable.image_editor_brush_icon_24dp, R.string.image_editor_paint
        ).apply { id = View.generateViewId(); isCheckable = true }
        val erase = iconButton(
            R.drawable.image_editor_eraser_icon_24dp, R.string.image_editor_erase
        ).apply { id = View.generateViewId(); isCheckable = true }
        group.addView(paint, ViewGroup.LayoutParams(dp(48), dp(48)))
        group.addView(erase, ViewGroup.LayoutParams(dp(48), dp(48)))
        group.check(if (localBrushErase) erase.id else paint.id)
        updateToggleStyle(paint, !localBrushErase)
        updateToggleStyle(erase, localBrushErase)
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            localBrushErase = checkedId == erase.id
            localOverlay.brushErase = localBrushErase
            updateToggleStyle(paint, !localBrushErase)
            updateToggleStyle(erase, localBrushErase)
        }
        group.layoutParams = LinearLayout.LayoutParams(dp(96), dp(48))
        return group
    }

    private fun iconButton(iconRes: Int, labelRes: Int, outlined: Boolean = false) =
        MaterialButton(requireContext(), null, if (outlined) {
            com.google.android.material.R.attr.materialIconButtonOutlinedStyle
        } else {
            com.google.android.material.R.attr.materialIconButtonStyle
        }).apply {
            icon = AppCompatResources.getDrawable(requireContext(), iconRes)
            iconSize = dp(24)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            iconPadding = 0
            text = null
            minWidth = 0
            minHeight = 0
            insetTop = dp(4)
            insetBottom = dp(4)
            insetLeft = dp(4)
            insetRight = dp(4)
            cornerRadius = dp(20)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            iconTint = ColorStateList.valueOf(themedColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                android.R.attr.textColorSecondary
            ))
            if (outlined) {
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(themedColor(
                    com.google.android.material.R.attr.colorOutline,
                    android.R.attr.textColorSecondary
                ))
            }
            contentDescription = getString(labelRes)
            TooltipCompat.setTooltipText(this, getString(labelRes))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }

    private fun updateToggleStyle(button: MaterialButton, checked: Boolean) {
        button.backgroundTintList = ColorStateList.valueOf(if (checked) {
            themedColor(
                com.google.android.material.R.attr.colorSecondaryContainer,
                android.R.attr.colorBackground
            )
        } else Color.TRANSPARENT)
        button.iconTint = ColorStateList.valueOf(themedColor(
            if (checked) com.google.android.material.R.attr.colorOnSecondaryContainer
            else com.google.android.material.R.attr.colorOnSurfaceVariant,
            android.R.attr.textColorSecondary
        ))
        // The unchecked half keeps the group's outline, so the pair reads as one control.
        button.strokeWidth = dp(1)
        button.strokeColor = ColorStateList.valueOf(themedColor(
            com.google.android.material.R.attr.colorOutlineVariant, android.R.attr.textColorSecondary
        ))
        ViewCompat.setStateDescription(button, getString(
            if (checked) R.string.image_editor_state_on else R.string.image_editor_state_off
        ))
    }

    /**
     * A scrolling row that ends at the divider before fixed buttons: its content fades out there. Cut hard, the
     * "Original" chip looked as if the rotate button lay on top of it.
     */
    private fun HorizontalScrollView.fadeScrolledEdge() {
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(24))
        // Same fault as VideoGlass.fadeEnds: padding + clipToPadding=false puts the fade inside the chips.
        if (this is me.zhanghai.android.files.design.EdgeFadeHorizontalScrollView || clipToPadding) return
        val start = paddingStart
        val end = paddingEnd
        if (start == 0 && end == 0) return
        val child = getChildAt(0) ?: return
        setPaddingRelative(0, paddingTop, 0, paddingBottom)
        child.setPaddingRelative(child.paddingStart + start, child.paddingTop, child.paddingEnd + end, child.paddingBottom)
    }

    private fun contextDivider() = View(requireContext()).apply {
        setBackgroundColor(themedColor(
            com.google.android.material.R.attr.colorOutlineVariant,
            android.R.attr.textColorSecondary
        ))
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(32)).apply {
            marginStart = dp(4)
            marginEnd = dp(4)
        }
    }

    private fun themedColor(attribute: Int, fallbackAttribute: Int): Int = studio?.colour(attribute) ?: MaterialColors.getColor(
        binding.root, attribute, requireContext().getColorByAttr(fallbackAttribute)
    )

    private fun syncLocalOverlay(local: LocalAdjustmentOperation) {
        localOverlay.mask = local.mask
        localOverlay.showMask = isMaskShown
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
            if (final && areaPlacing) binding.root.post { if (view != null) endPlacing() }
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
        // Only what the row consists of: a choice or a finished picture changes the tiles in place. A new row would jump
        // back to its start and swallow the tap that is on a tile just then.
        // The new design has all tiles from the start, on the photo as it is, and fades the finished pictures in.
        val waiting = studio != null && looks.isEmpty() && state.originalPreview == null
        val shown = if (waiting) BuiltInLookGenerator.keys.map { LookPreview(it, it, it, null) } else looks
        val signature = buildList {
            if (waiting) add("waiting")
            shown.forEach { add("${it.lutId}:${it.title}") }
            state.savedLooks.forEach { add("${it.look.id}:${it.look.name}") }
        }
        if (signature == renderedLookSignature && binding.specialControl.childCount > 0) {
            updateLookTiles(state)
            return
        }
        val scrolled = binding.specialControl.findViewById<View>(R.id.looksScroll)?.scrollX ?: 0
        renderedLookSignature = signature
        binding.specialControl.removeAllViews()
        val scroll = HorizontalScrollView(requireContext()).apply {
            id = R.id.looksScroll
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        // Beside the picture the tiles wrap into a grid, like a desktop editor's preset panel.
        val row: ViewGroup = if (isSidePanel) {
            ChipGroup(requireContext()).apply {
                isSingleLine = false
                chipSpacingHorizontal = if (studio == null) dp(8) else 0
                chipSpacingVertical = 0
            }
        } else {
            LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        }
        fun addTile(
            label: CharSequence,
            tagValue: Any,
            bitmap: android.graphics.Bitmap?,
            placeholder: android.graphics.drawable.Drawable? = null,
            action: () -> Unit
        ) {
            val tile = if (studio == null) LookTileView(requireContext()) else {
                LookCardView(requireContext(), wide = isSidePanel)
            }
            tile.view.tag = tagValue
            tile.bind(label, bitmap, placeholder)
            tile.view.setOnClickListener { action() }
            val half = (sidePanelLine - dp(8)) / 2
            if (tile is LookTileView && isSidePanel) tile.fitName(half)
            row.addView(tile.view, LinearLayout.LayoutParams(
                if (tile is LookTileView && isSidePanel) half else tile.tileWidth, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = if (studio == null && !isSidePanel) dp(8) else 0 })
        }
        addTile(getString(R.string.image_editor_look_none), NO_LOOK_TAG, state.lookBasePreview) {
            selectedLutId = null
            model.clearLook()
            updateLookTiles(model.uiState.value)
            configureRuler()
        }
        val saveLook = {
            showLookNameDialog(R.string.image_editor_save_look, "") { name ->
                model.saveLook(name) { saved ->
                    if (isAdded) showToast(if (saved) R.string.image_editor_look_saved else R.string.image_editor_look_save_error)
                }
            }
        }
        // Own Looks come first, behind the tile that saves one; a long press renames or deletes them. The new design starts with
        // the photo as it is and puts what is done with looks behind them.
        fun addSaveTile() {
            addTile(
                getString(R.string.image_editor_save_look), SAVE_LOOK_TAG, null,
                AppCompatResources.getDrawable(requireContext(), R.drawable.image_editor_save_look_icon_24dp), saveLook
            )
        }
        if (studio == null) addSaveTile()
        state.savedLooks.forEach { saved ->
            addTile(saved.look.name, SAVED_LOOK_TAG + saved.look.id, saved.bitmap) {
                model.applySavedLook(saved.look)
                selectedLutId = current<LutOperation>()?.lutId
                updateLookTiles(model.uiState.value)
                configureRuler()
            }
            row.children.last().apply {
                setOnLongClickListener { showSavedLookMenu(this, saved.look); true }
                ViewCompat.replaceAccessibilityAction(
                    this, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                    getString(R.string.image_editor_look_options), null
                )
            }
        }
        shown.forEach { look ->
            addTile(look.key?.let(::lookLabel) ?: look.title, look.lutId, look.bitmap) {
                if (waiting) return@addTile
                selectedLutId = look.lutId
                val strength = current<LutOperation>()?.strength ?: 1f
                model.set(LutOperation(look.lutId, strength))
                updateLookTiles(model.uiState.value)
                configureRuler()
            }
        }
        if (studio != null) addSaveTile()
        addTile(
            getString(R.string.image_editor_import_lut), IMPORT_LOOK_TAG, null,
            AppCompatResources.getDrawable(requireContext(), R.drawable.audio_add_icon_24dp)
        ) {
            openLut.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            })
        }
        lookTiles = row.children.filterIsInstance<LookTile>().toList()
        updateLookTiles(state)
        if (isSidePanel) {
            binding.specialControl.addView(studio?.looksColumn(row) ?: row, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            val strip = studio?.looksStrip(row as LinearLayout) ?: scroll.apply { addView(row) }
            binding.specialControl.addView(strip, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // A look saved, imported or just loaded: the row stays where it was, and a freshly opened one shows the chosen look.
            if (studio != null) {
                if (scrolled > 0) strip.doOnLayout { it.scrollX = scrolled }
                else lookTiles.firstOrNull { it.lookSelected }?.view?.let { it.strip?.centre(it) }
            }
        }
    }

    private fun updateLookTiles(state: ImageEditorUiState) {
        val photo = if (studio == null) null else state.lookBasePreview ?: state.originalPreview
        val pictures = state.looks.associate { it.lutId to it.bitmap } + (NO_LOOK_TAG to state.lookBasePreview) +
            state.savedLooks.associate { SAVED_LOOK_TAG + it.look.id to it.bitmap }
        lookTiles.forEach { tile ->
            tile.lookSelected = tile.view.tag == (selectedLutId ?: NO_LOOK_TAG)
            if (tile.view.tag == SAVE_LOOK_TAG) {
                // Nothing picture-independent to keep yet (only a crop, say): the tile rests.
                tile.view.isEnabled = model.canSaveLook()
                // Resting it can still be read, with 4.5 : 1.
                tile.view.alpha = if (tile.view.isEnabled) 1f else .7f
            } else if (tile.view.tag != IMPORT_LOOK_TAG) {
                (pictures[tile.view.tag] ?: photo)?.let(tile::setPicture)
            }
        }
    }

    private fun showSavedLookMenu(anchor: View, look: SavedLook) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, MENU_RENAME_LOOK, 0, R.string.rename)
            menu.add(0, MENU_DELETE_LOOK, 1, R.string.delete)
            setOnMenuItemClickListener { item ->
                if (item.itemId == MENU_RENAME_LOOK) {
                    showLookNameDialog(R.string.rename, look.name) { name ->
                        model.renameLook(look.id, name) { if (!it && isAdded) showToast(R.string.image_editor_look_save_error) }
                    }
                } else {
                    imageDialog(requireContext())
                        .setMessage(getString(R.string.image_editor_look_delete_confirm, look.name))
                        .setPositiveButton(R.string.delete) { _, _ ->
                            model.deleteLook(look.id) { if (!it && isAdded) showToast(R.string.image_editor_look_save_error) }
                        }
                        .setNegativeButton(R.string.image_editor_cancel, null)
                        .show()
                }
                true
            }
        }.show()
    }

    /** Asks for a Look name; OK stays off while the name is blank. */
    private fun showLookNameDialog(title: Int, initial: String, onName: (String) -> Unit) {
        val builder = imageDialog(requireContext())
        val edit = com.google.android.material.textfield.TextInputEditText(builder.context).apply {
            setText(initial)
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(MAX_LOOK_NAME_LENGTH))
        }
        val layout = com.google.android.material.textfield.TextInputLayout(builder.context).apply {
            hint = getString(R.string.image_editor_look_name)
            addView(edit)
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        val dialog = builder
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(R.string.save) { _, _ -> onName(edit.text.toString().trim()) }
            .setNegativeButton(R.string.image_editor_cancel, null)
            .show()
        val save = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
        save.isEnabled = initial.isNotBlank()
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) { save.isEnabled = !s.isNullOrBlank() }
        })
        edit.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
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
        choices(items) { index -> adjustment = items[index]; configureRuler() }
        adjustment = items.first()
        configureRuler()
    }

    private fun chooseAspect(index: Int) {
        cropRatioIndex = index
        val aspect = CropAspect.entries[index]
        // The crop tool's preview is turned but uncropped: ratios follow what the frame sits on.
        val state = model.uiState.value
        val bitmap = state.preview ?: state.originalPreview ?: return
        val crop = cropForAspect(bitmap.width, bitmap.height, aspect)
        cropOverlay.crop = crop
        model.set(CropOperation(crop.left, crop.top, crop.right, crop.bottom))
        updateCropLockedAspect()
    }

    private fun updateCropLockedAspect() {
        cropOverlay.lockedAspect = when (cropRatioIndex) {
            0 -> null
            1 -> {
                val bitmap = model.uiState.value.preview ?: model.uiState.value.originalPreview
                if (bitmap == null) null else bitmap.width.toFloat() / bitmap.height
            }
            else -> CROP_RATIOS[cropRatioIndex]
        }
    }

    private fun showCropControls() {
        binding.rulerRow.isVisible = true
        binding.valueText.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        adjustment = Adjustment.STRAIGHTEN
        current<CropOperation>()?.let { cropOverlay.crop = NormalizedCrop(it.left, it.top, it.right, it.bottom) }
        binding.choiceRow.removeAllViews()
        binding.specialControl.removeAllViews()
        val aspectNames = listOf(
            getString(R.string.image_editor_free), getString(R.string.image_editor_original), "1:1", "4:3", "16:9", "3:2"
        )
        val rotate = iconButton(R.drawable.image_editor_rotate_90_icon_24dp, R.string.image_editor_rotate).apply {
            setOnClickListener {
                val old = current<RotateOperation>() ?: RotateOperation()
                model.set(old.copy(quarterTurns = old.quarterTurns + 1))
            }
        }
        val flip = iconButton(R.drawable.image_editor_flip_icon_24dp, R.string.image_editor_flip).apply {
            setOnClickListener {
                val old = current<FlipOperation>() ?: FlipOperation()
                model.set(old.copy(horizontal = !old.horizontal))
            }
        }
        val studio = studio
        val row = if (studio == null) cropRow(aspectNames, rotate, flip) else {
            studio.choices(aspectNames, CROP_RATIOS.map { RatioDrawable(requireContext(), it) }, 0, listOf(
                Triple(R.string.image_editor_turn, R.drawable.studio_rotate_icon_24dp) { rotate.performClick(); Unit },
                Triple(R.string.image_editor_flip, R.drawable.studio_flip_icon_24dp) { flip.performClick(); Unit }
            ), ::chooseAspect)
        }
        binding.specialControl.addView(if (studio != null && isSidePanel && !sidePanelHasRoom(resources.configuration.screenHeightDp)) studio.filling(row) else row, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            // Beside the picture the ratio chips wrap, so the row grows with them.
            if (isSidePanel || studio != null) ViewGroup.LayoutParams.WRAP_CONTENT else dp(56)
        ))
        cropOverlay.onCropChanged = { crop, final ->
            if (!final) model.beginChange()
            model.set(CropOperation(crop.left, crop.top, crop.right, crop.bottom), final)
        }
        updateCropLockedAspect()
        updateCropBounds()
        configureRuler()
    }

    private fun cropRow(aspectNames: List<String>, rotate: View, flip: View): View {
        val aspects = ChipGroup(requireContext()).apply {
            isSingleLine = !isSidePanel
            isSingleSelection = true
            isSelectionRequired = true
        }
        addChoices(aspects, aspectNames, icons = CROP_RATIOS.map { RatioDrawable(requireContext(), it) }, selected = ::chooseAspect)
        if (isSidePanel) return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            addView(aspects)
            addView(contextDivider(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { topMargin = dp(8); bottomMargin = dp(8) })
            addView(ChipGroup(requireContext()).apply {
                addView(wordButton(R.string.image_editor_turn, R.drawable.studio_rotate_icon_24dp, rotate))
                addView(wordButton(R.string.image_editor_flip, R.drawable.studio_flip_icon_24dp, flip))
                fitColumns(this)
            })
        }
        return LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(HorizontalScrollView(requireContext()).apply {
                isHorizontalScrollBarEnabled = false
                fadeScrolledEdge()
                addView(aspects)
            }, LinearLayout.LayoutParams(0, dp(56), 1f))
            addView(contextDivider())
            addView(rotate)
            addView(flip)
        }
    }

    /** What [button] does, with its name beside the sign: the slim panel has a line for it. */
    private fun wordButton(name: Int, icon: Int, button: View) = MaterialButton(
        requireContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        setText(name)
        setIconResource(icon)
        iconSize = dp(18)
        iconPadding = dp(6)
        isAllCaps = false
        maxLines = 1
        minWidth = 0
        minHeight = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        contentDescription = button.contentDescription
        setOnClickListener { button.performClick() }
    }

    private var curveView: CurveEditorView? = null

    private fun showCurves() {
        binding.rulerRow.isVisible = false
        val lowStudio = studio != null && isSidePanel && !sidePanelHasRoom(resources.configuration.screenHeightDp)
        binding.specialControl.layoutParams.height = when {
            studio == null && isSidePanel -> {
                // Whole in a low window too: a drag on it draws and does not scroll.
                if (sidePanelHasRoom(resources.configuration.screenHeightDp)) ViewGroup.LayoutParams.WRAP_CONTENT else dp(192)
            }
            // Low new-design column: curve and channels share the free height; channels stand beside the plot.
            lowStudio -> 0
            else -> dp(if (studio == null) 256 else if (isSidePanel) 340 else 300)
        }
        (binding.specialControl.layoutParams as LinearLayout.LayoutParams).weight = if (lowStudio) 1f else 0f
        binding.specialControl.removeAllViews()
        val channels = if (studio == null) binding.choiceRow else ChipGroup(requireContext()).apply {
            isSingleLine = true
            isSingleSelection = true
            isSelectionRequired = true
        }
        binding.choiceRow.removeAllViews()
        val channelNames = if (studio == null) listOf("RGB", "R", "G", "B") else listOf(
            R.string.image_editor_channel_all, R.string.image_editor_hue_red, R.string.image_editor_hue_green, R.string.image_editor_hue_blue
        ).map(::getString)
        addChoices(channels, channelNames, curveChannel, CHANNEL_COLORS.map(::dot)) {
            curveChannel = it; showCurves()
        }
        val operation = current<CurvesOperation>() ?: CurvesOperation()
        val view = CurveEditorView(requireContext()).apply {
            points = listOf(operation.master, operation.red, operation.green, operation.blue)[curveChannel]
            curveColor = if (curveChannel == 0) {
                themedColor(androidx.appcompat.R.attr.colorPrimary, androidx.appcompat.R.attr.colorPrimary)
            } else {
                listOf(Color.WHITE, Color.RED, Color.GREEN, Color.BLUE)[curveChannel]
            }
            lineColor = requireContext().getColorByAttr(android.R.attr.textColorSecondary)
            contentDescription = getString(R.string.image_editor_curves)
            studio = this@ImageEditorFragment.studio != null
            if (curveChannel > 0) curveTint = CHANNEL_COLORS[curveChannel]
            histogram = model.uiState.value.histogram
            onPointsChanged = { points, final ->
                if (!final) model.beginChange()
                val old = current<CurvesOperation>() ?: CurvesOperation()
                model.set(when (curveChannel) { 0 -> old.copy(master = points); 1 -> old.copy(red = points); 2 -> old.copy(green = points); else -> old.copy(blue = points) }, final)
                if (final) offerStraightening(points)
            }
        }
        curveView = view
        binding.specialControl.addView(studio?.curve(view, channels) ?: view,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        studio?.hint(R.string.image_editor_hint_curves)
        offerStraightening(view.points)
    }

    private fun offerStraightening(points: List<CurvePoint>) {
        studio?.photoButton(if (points == IDENTITY_CURVE) null else R.string.reset) {
            curveView?.points = IDENTITY_CURVE
            curveView?.onPointsChanged?.invoke(IDENTITY_CURVE, true)
        }
    }

    private fun showHsl() {
        binding.rulerRow.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        choices(listOf(Adjustment.HUE, Adjustment.SATURATION, Adjustment.LIGHTNESS)) { index ->
            adjustment = listOf(Adjustment.HUE, Adjustment.SATURATION, Adjustment.LIGHTNESS)[index]
            configureRuler()
        }
        adjustment = Adjustment.HUE
        // The eight colours share the width (all visible on a 411 dp phone); only a narrower panel scrolls.
        val scroll = HorizontalScrollView(requireContext()).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            isFillViewport = true
        }
        // Beside the picture the eight colours wrap into two rows of four instead of running off the panel.
        // On a low window 48 dp cells keep all eight in sight without a scrolling row.
        val row: ViewGroup = if (isSidePanel) {
            ChipGroup(requireContext()).apply {
                isSingleLine = false
                chipSpacingHorizontal = 0
                chipSpacingVertical = dp(if (studio == null) 0 else 8)
            }
        } else {
            LinearLayout(requireContext()).apply { gravity = android.view.Gravity.CENTER }
        }
        HSL_COLORS.forEachIndexed { index, color ->
            val swatch = HslColorSwatchView(requireContext()).apply {
                swatchColor = color
                if (studio != null) {
                    selectedColor = Color.WHITE
                    dotRadius = 14f
                }
                isSelected = index == hslRange
                contentDescription = getString(R.string.image_editor_hsl_range, index * 45)
                setOnClickListener {
                    hslRange = index
                    row.children.forEachIndexed { childIndex, child -> child.isSelected = childIndex == index }
                    nameHueRange()
                    configureRuler()
                }
            }
            row.addView(swatch, if (isSidePanel) {
                // Four in a line of the slim column; on a low window 48 dp cells keep two rows in sight.
                if (studio != null) {
                    val cell = if (sidePanelHasRoom(resources.configuration.screenHeightDp)) 56 else 48
                    LinearLayout.LayoutParams(dp(cell), dp(48))
                } else LinearLayout.LayoutParams(sidePanelLine / 4, dp(48))
            } else {
                LinearLayout.LayoutParams(dp(46), dp(48), 1f) // 46 dp holds the 23 dp selection ring
            })
        }
        if (isSidePanel) {
            binding.specialControl.addView(row, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        } else {
            scroll.addView(row)
            binding.specialControl.addView(scroll, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            ))
        }
        nameHueRange()
        configureRuler()
    }

    /** The new design says which colour is chosen, in a word. */
    private fun nameHueRange() {
        val studio = studio ?: return
        // With a large font on a phone on its side the ruler needs that line; at 1.0–1.3 the name stays.
        if (isSidePanel && !sidePanelHasRoom(resources.configuration.screenHeightDp) && resources.configuration.fontScale > 1.3f) return
        studio.slot(studio.heading(HSL_NAMES[hslRange]))
    }

    /** The colours the ruler of the new design runs through, for a value that is about colour. */
    private fun rulerColours(spec: Adjustment): IntArray? {
        fun hue(degrees: Float, saturation: Float = .85f, value: Float = 1f) =
            Color.HSVToColor(floatArrayOf((degrees % 360f + 360f) % 360f, saturation, value))
        val base = hslRange * 45f
        return when {
            tool == Tool.HSL && spec == Adjustment.HUE -> IntArray(13) { hue(base + (it - 6) * 30f) }
            tool == Tool.HSL && spec == Adjustment.SATURATION -> intArrayOf(hue(base, 0f, .6f), hue(base, .55f), hue(base, 1f))
            tool == Tool.HSL && spec == Adjustment.LIGHTNESS -> intArrayOf(hue(base, .85f, .15f), hue(base), hue(base, .15f))
            spec == Adjustment.GRADING_HUE -> IntArray(13) { hue(it * 30f) }
            spec == Adjustment.TEMPERATURE -> intArrayOf(0xFF4C8DFF.toInt(), 0xFFE9E9EC.toInt(), 0xFFFFB23E.toInt())
            spec == Adjustment.TINT -> intArrayOf(0xFF3FBF6B.toInt(), 0xFFE9E9EC.toInt(), 0xFFE255C8.toInt())
            else -> null
        }
    }

    /** A tint per tone band: the band chips choose which tint the strength and hue steppers set. */
    private fun showGrading() {
        binding.rulerRow.isVisible = true
        binding.specialControl.layoutParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
        val items = listOf(
            Adjustment.GRADING_AMOUNT, Adjustment.GRADING_HUE, Adjustment.GRADING_BALANCE, Adjustment.GRADING_BLEND
        )
        choices(items) { index -> adjustment = items[index]; configureRuler() }
        adjustment = items.first()
        val bands = ChipGroup(requireContext()).apply {
            // One line at font scale 1.0–1.3 (segment shortens names if needed); wrapping is fine at 2.0.
            isSingleLine = isSidePanel && studio != null && resources.configuration.fontScale <= 1.3f
            isSingleSelection = true
            isSelectionRequired = true
        }
        addChoices(bands, listOf(
            getString(R.string.image_editor_shadows), getString(R.string.image_editor_midtones),
            getString(R.string.image_editor_highlights)
        ), gradingBand, BAND_SIGNS.map { requireContext().sign(it) }.takeIf { studio == null }.orEmpty()) { band -> gradingBand = band; configureRuler() }
        studio?.showBands(bands)
        binding.specialControl.addView(bands, if (studio != null) FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
        ) else ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        configureRuler()
    }

    private fun choices(items: List<Adjustment>, selected: (Int) -> Unit) {
        binding.choiceRow.removeAllViews()
        addAdjustments(binding.choiceRow, items, selected)
    }

    private fun choicesText(
        labels: List<String>, checked: Int = 0, icons: List<Drawable?> = emptyList(), selected: (Int) -> Unit
    ) {
        binding.choiceRow.removeAllViews()
        addChoices(binding.choiceRow, labels, checked, icons, selected)
    }

    /** The adjustments of a tool: chips, or in the new design dials that show every value at once. */
    private fun addAdjustments(group: ChipGroup, items: List<Adjustment>, selected: (Int) -> Unit) {
        studio?.showDials(group, items, 0, selected)
            ?: addChoices(group, items.map { getString(it.label) }, icons = items.map { requireContext().sign(it.outline) }, selected = selected)
    }

    private fun addChoices(
        group: ChipGroup,
        labels: List<String>,
        checked: Int = 0,
        icons: List<Drawable?> = emptyList(),
        selected: (Int) -> Unit
    ) {
        labels.forEachIndexed { index, label -> group.addView(Chip(requireContext()).apply {
            // Chip has no four-argument constructor; the filter style comes in through its drawable.
            setChipDrawable(ChipDrawable.createFromAttributes(
                requireContext(), null, 0, com.google.android.material.R.style.Widget_Material3_Chip_Filter
            ))
            id = View.generateViewId()
            text = label
            isCheckable = true
            // The 48 dp touch target comes from the Material default; only the visible height is reduced.
            setEnsureMinTouchTargetSize(true)
            chipMinHeight = dp(32).toFloat()
            setOnClickListener { selected(index); reveal() }
            studio?.pill(this, icons.getOrNull(index)) ?: if (isSidePanel) carrySign(icons.getOrNull(index)) else Unit
            // Beside the picture a tool opens at its top.
            if (index == checked) { isChecked = true; if (studio != null || !isSidePanel) post { reveal() } }
        }) }
        studio?.segment(group) ?: if (isSidePanel) fitColumns(group) else Unit
    }

    /** Beside the picture an option carries its sign before the word; its filled field marks the chosen one. */
    private fun Chip.carrySign(icon: Drawable?) {
        chipMinHeight = dp(40).toFloat()
        isCheckedIconVisible = false
        chipIcon = icon
        isChipIconVisible = icon != null
        // A dot is a colour itself.
        chipIconTint = if (icon is GradientDrawable) null else textColors
        chipIconSize = dp(if (icon is GradientDrawable) 12 else 18).toFloat()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        chipStartPadding = dp(6).toFloat()
        iconStartPadding = 0f
        iconEndPadding = 0f
        textStartPadding = dp(5).toFloat()
        textEndPadding = 0f
        chipEndPadding = dp(4).toFloat()
    }

    /** Lays what [group] holds out in two columns; what is too long for one, or has nothing beside it, takes the line. */
    private fun fitColumns(group: ChipGroup) {
        group.isSingleLine = false
        // Each already keeps 4 dp of its touch area free above and below.
        group.chipSpacingVertical = 0
        val line = sidePanelLine
        val half = (line - dp(8)) / 2
        val views = group.children.filterIsInstance<TextView>().toList()
        val widths = views.map {
            it.measure(0, 0)
            // A button counts its sign only once it is laid out.
            maxOf(it.measuredWidth, if (it !is MaterialButton) 0 else kotlin.math.ceil(it.paint.measureText(it.text.toString())).toInt() +
                it.paddingLeft + it.paddingRight + it.iconSize + it.iconPadding)
        }
        // The four channels of the curves: one letter each, so one line.
        val oneLine = views.size > 2 && widths.sum() <= line
        group.chipSpacingHorizontal = if (oneLine) 0 else dp(8)
        if (oneLine) return
        var index = 0
        while (index < views.size) {
            val pair = index + 1 < views.size && widths[index] <= half && widths[index + 1] <= half
            for (view in if (pair) views.subList(index, index + 2) else listOf(views[index])) view.updateLayoutParams { width = if (pair) half else line }
            val text = views[index].paint.measureText(views[index].text.toString())
            val over = widths[index] - line
            if (over > 0) views[index].setTextSize(TypedValue.COMPLEX_UNIT_PX, views[index].textSize * (text - over) / text)
            index += if (pair) 2 else 1
        }
    }

    /** Scrolls the chip row so this chip is fully on screen. */
    private fun View.reveal() {
        strip?.centre(this) ?: requestRectangleOnScreen(Rect(0, 0, width, height))
    }

    private fun configureRuler() {
        val spec = adjustment
        binding.ruler.isVisible = true
        binding.ruler.minimum = spec.minimum; binding.ruler.maximum = spec.maximum
        binding.ruler.step = spec.step; binding.ruler.neutral = spec.neutral
        binding.ruler.valueLabel = { formatValue(it) }
        binding.ruler.contentDescription = getString(spec.label)
        binding.ruler.value = currentValue(spec)
        val lookMissing = spec == Adjustment.LUT_STRENGTH && selectedLutId == null
        // A shape or size setting only shows on a picture that has its effect; until then it rests, dimmed.
        val effectMissing = when (spec) {
            Adjustment.VIGNETTE_MIDPOINT, Adjustment.VIGNETTE_FEATHER -> current<VignetteOperation>() == null
            Adjustment.GRAIN_SIZE -> current<GrainOperation>() == null
            Adjustment.SHARPEN_RADIUS, Adjustment.SHARPEN_MASKING -> current<SharpenOperation>() == null
            // A hue without strength would vanish again; the band's strength comes first.
            Adjustment.GRADING_HUE -> gradingValue(current<ColorGradingOperation>(), Adjustment.GRADING_AMOUNT) == 0f
            Adjustment.GRADING_BALANCE, Adjustment.GRADING_BLEND -> current<ColorGradingOperation>() == null
            else -> false
        }
        val rulerEnabled = !lookMissing && !effectMissing
        binding.ruler.isEnabled = rulerEnabled
        binding.minus.isEnabled = rulerEnabled
        binding.plus.isEnabled = rulerEnabled
        binding.valueText.alpha = if (rulerEnabled) 1f else .38f
        // With no Look chosen there is no strength to set: the row steps aside but keeps its height, so the panel
        // does not jump when a Look is picked.
        listOf(binding.rulerRow, binding.valueText).forEach { view ->
            // Beside the picture the list of looks takes the place meanwhile; it stands above and does not jump.
            if (studio == null && isSidePanel && spec == Adjustment.LUT_STRENGTH) view.isVisible = !lookMissing
            else if (view.visibility != View.GONE) view.visibility = if (lookMissing) View.INVISIBLE else View.VISIBLE
        }
        binding.minus.contentDescription = getString(R.string.image_editor_decrease, getString(spec.label))
        binding.plus.contentDescription = getString(R.string.image_editor_increase, getString(spec.label))
        if (studio != null) binding.ruler.colours = rulerColours(spec)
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

    private fun repeatButton(button: View, direction: Int, brushStep: (() -> Unit)? = null) {
        fun move(final: Boolean) = if (brushStep == null) step(direction, final) else brushStep()
        // A held button is one change: the repeats stay open and lifting the finger records a single undo step.
        // Still one step at a time, but quicker the longer it is held: from 10 to about 30 steps a second.
        val repeat = object : Runnable {
            var count = 0
            override fun run() {
                if (heldRepeat !== this || !button.isAttachedToWindow || !button.isEnabled) return
                move(false)
                repeatHandler.postDelayed(this, (100L - 3L * count++).coerceAtLeast(33L))
            }
        }
        button.setOnClickListener { move(true) }
        button.setOnLongClickListener {
            if (brushStep == null) model.beginChange()
            move(false)
            repeat.count = 0
            heldRepeat = repeat
            repeatHandler.postDelayed(repeat, 100)
            true
        }
        button.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                repeatHandler.removeCallbacks(repeat)
                heldRepeat = null
                if (brushStep == null) setValue(adjustment, binding.ruler.value, true)
            }
            false
        }
    }

    private val repeatHandler = Handler(Looper.getMainLooper())
    private var heldRepeat: Runnable? = null

    private fun step(direction: Int, final: Boolean = true) {
        binding.ruler.value += direction * binding.ruler.step
        setValue(adjustment, binding.ruler.value, final)
        updateValueText()
    }

    private fun setValue(spec: Adjustment, value: Float, final: Boolean) {
        if (tool == Tool.HEAL || tool == Tool.AI) {
            healBrushSize = value.coerceIn(.01f, MAX_HEAL_SIZE)
            localOverlay.brushSize = healBrushSize
            binding.ruler.value = healBrushSize
            studio?.showBrushSize(healBrushSize)
            return
        }
        if (tool != Tool.LOCAL) {
            // No Look chosen, nothing to set the strength of: a −/+ still held when the Look goes (the "None" tile
            // under a second finger, Undo) repeats into here and would fail operationFor's requireNotNull.
            if (spec == Adjustment.LUT_STRENGTH && selectedLutId == null) return
            model.set(operationFor(spec, value), final)
            return
        }
        if (spec == Adjustment.BRUSH_SIZE || spec == Adjustment.BRUSH_SOFTNESS) {
            if (spec == Adjustment.BRUSH_SIZE) localBrushSize = value else localBrushSoftness = value
            localOverlay.brushSize = localBrushSize; localOverlay.brushSoftness = localBrushSoftness
            studio?.showBrushSize(localBrushSize)
            return
        }
        val local = currentLocal() ?: return
        if (spec == Adjustment.OPACITY) {
            updateCurrentLocal(local.copy(opacity = value), final)
            return
        }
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
        Adjustment.HIGHLIGHTS -> (current<ToneOperation>() ?: ToneOperation()).copy(highlights = value)
        Adjustment.SHADOWS -> (current<ToneOperation>() ?: ToneOperation()).copy(shadows = value)
        Adjustment.WHITES -> (current<ToneOperation>() ?: ToneOperation()).copy(whites = value)
        Adjustment.BLACKS -> (current<ToneOperation>() ?: ToneOperation()).copy(blacks = value)
        // The shape and size settings stay as they are when the strength changes, and the other way round.
        Adjustment.VIGNETTE -> (current<VignetteOperation>() ?: VignetteOperation(0f)).copy(amount = value)
        Adjustment.VIGNETTE_MIDPOINT -> (current<VignetteOperation>() ?: VignetteOperation(0f)).copy(midpoint = value)
        Adjustment.VIGNETTE_FEATHER -> (current<VignetteOperation>() ?: VignetteOperation(0f)).copy(feather = value)
        Adjustment.GRAIN -> (current<GrainOperation>() ?: GrainOperation(0f)).copy(amount = value)
        Adjustment.GRAIN_SIZE -> (current<GrainOperation>() ?: GrainOperation(0f)).copy(size = value)
        Adjustment.SHARPEN -> (current<SharpenOperation>() ?: SharpenOperation(0f)).copy(amount = value)
        Adjustment.SHARPEN_RADIUS -> (current<SharpenOperation>() ?: SharpenOperation(0f)).copy(radius = value)
        Adjustment.SHARPEN_MASKING -> (current<SharpenOperation>() ?: SharpenOperation(0f)).copy(masking = value)
        Adjustment.NOISE_LUMINANCE -> (current<NoiseReductionOperation>() ?: NoiseReductionOperation()).copy(luminance = value)
        Adjustment.NOISE_COLOR -> (current<NoiseReductionOperation>() ?: NoiseReductionOperation()).copy(color = value)
        Adjustment.CLARITY -> (current<LocalContrastOperation>() ?: LocalContrastOperation()).copy(clarity = value)
        Adjustment.TEXTURE -> (current<LocalContrastOperation>() ?: LocalContrastOperation()).copy(texture = value)
        Adjustment.DEHAZE -> (current<LocalContrastOperation>() ?: LocalContrastOperation()).copy(dehaze = value)
        Adjustment.GRADING_AMOUNT, Adjustment.GRADING_HUE, Adjustment.GRADING_BALANCE, Adjustment.GRADING_BLEND ->
            gradingOperation(spec, value)
        Adjustment.HUE, Adjustment.LIGHTNESS -> hslOperation(spec, value)
        Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS, Adjustment.GRADIENT_FEATHER, Adjustment.OPACITY ->
            error("Mask settings are local")
    }

    private fun gradingOperation(spec: Adjustment, value: Float): ColorGradingOperation {
        val old = current<ColorGradingOperation>() ?: ColorGradingOperation()
        return when (spec) {
            Adjustment.GRADING_BALANCE -> old.copy(balance = value)
            Adjustment.GRADING_BLEND -> old.copy(blend = value)
            Adjustment.GRADING_HUE -> when (gradingBand) {
                0 -> old.copy(shadowsHue = value); 1 -> old.copy(midtonesHue = value); else -> old.copy(highlightsHue = value)
            }
            else -> when (gradingBand) {
                0 -> old.copy(shadowsAmount = value); 1 -> old.copy(midtonesAmount = value); else -> old.copy(highlightsAmount = value)
            }
        }
    }

    private fun gradingValue(operation: ColorGradingOperation?, spec: Adjustment): Float {
        val grading = operation ?: ColorGradingOperation()
        return when (spec) {
            Adjustment.GRADING_BALANCE -> grading.balance
            Adjustment.GRADING_BLEND -> grading.blend
            Adjustment.GRADING_HUE -> listOf(grading.shadowsHue, grading.midtonesHue, grading.highlightsHue)[gradingBand]
            else -> listOf(grading.shadowsAmount, grading.midtonesAmount, grading.highlightsAmount)[gradingBand]
        }
    }

    private fun hslOperation(spec: Adjustment, value: Float): HslOperation {
        val old = current<HslOperation>() ?: HslOperation()
        val ranges = old.ranges.toMutableList(); val item = ranges[hslRange]
        ranges[hslRange] = when (spec) { Adjustment.HUE -> item.copy(hueDegrees = value); Adjustment.SATURATION -> item.copy(saturation = value); else -> item.copy(lightness = value) }
        return HslOperation(ranges)
    }

    private fun currentValue(spec: Adjustment): Float {
        if (tool == Tool.HEAL || tool == Tool.AI) return healBrushSize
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
                Adjustment.OPACITY -> currentLocal()?.opacity ?: 1f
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
        Adjustment.HIGHLIGHTS -> current<ToneOperation>()?.highlights ?: 0f
        Adjustment.SHADOWS -> current<ToneOperation>()?.shadows ?: 0f
        Adjustment.WHITES -> current<ToneOperation>()?.whites ?: 0f
        Adjustment.BLACKS -> current<ToneOperation>()?.blacks ?: 0f
        Adjustment.VIGNETTE -> current<VignetteOperation>()?.amount ?: 0f
        Adjustment.GRAIN -> current<GrainOperation>()?.amount ?: 0f
        Adjustment.SHARPEN -> current<SharpenOperation>()?.amount ?: 0f
        Adjustment.VIGNETTE_MIDPOINT -> current<VignetteOperation>()?.midpoint ?: spec.neutral
        Adjustment.VIGNETTE_FEATHER -> current<VignetteOperation>()?.feather ?: spec.neutral
        Adjustment.GRAIN_SIZE -> current<GrainOperation>()?.size ?: spec.neutral
        Adjustment.SHARPEN_RADIUS -> current<SharpenOperation>()?.radius ?: spec.neutral
        Adjustment.SHARPEN_MASKING -> current<SharpenOperation>()?.masking ?: spec.neutral
        Adjustment.NOISE_LUMINANCE -> current<NoiseReductionOperation>()?.luminance ?: 0f
        Adjustment.NOISE_COLOR -> current<NoiseReductionOperation>()?.color ?: 0f
        Adjustment.CLARITY -> current<LocalContrastOperation>()?.clarity ?: 0f
        Adjustment.TEXTURE -> current<LocalContrastOperation>()?.texture ?: 0f
        Adjustment.DEHAZE -> current<LocalContrastOperation>()?.dehaze ?: 0f
        Adjustment.GRADING_AMOUNT, Adjustment.GRADING_HUE, Adjustment.GRADING_BALANCE, Adjustment.GRADING_BLEND ->
            gradingValue(current<ColorGradingOperation>(), spec)
        Adjustment.HUE -> current<HslOperation>()?.ranges?.get(hslRange)?.hueDegrees ?: 0f
        Adjustment.LIGHTNESS -> current<HslOperation>()?.ranges?.get(hslRange)?.lightness ?: 0f
        Adjustment.BRUSH_SIZE -> localBrushSize
        Adjustment.BRUSH_SOFTNESS -> localBrushSoftness
        Adjustment.GRADIENT_FEATHER -> .5f
        Adjustment.OPACITY -> 1f
        }
    }

    private fun currentLocal(): LocalAdjustmentOperation? =
        model.uiState.value.recipe.operations.getOrNull(selectedLocalIndex) as? LocalAdjustmentOperation

    private fun localAt(index: Int): LocalAdjustmentOperation? =
        model.uiState.value.recipe.operations.getOrNull(index) as? LocalAdjustmentOperation

    private fun updateCurrentLocal(operation: LocalAdjustmentOperation, final: Boolean = true) {
        if (selectedLocalIndex >= 0) model.updateLocal(selectedLocalIndex, operation, final)
    }

    private inline fun <reified T : EditOperation> current(): T? = model.uiState.value.recipe.operations.filterIsInstance<T>().lastOrNull()

    private fun updateValueText() {
        val value = formatValue(binding.ruler.value)
        binding.valueText.text = getString(R.string.image_editor_value, getString(adjustment.label), value)
        balanceValueText()
        ViewCompat.setStateDescription(binding.ruler, value)
        // At an end of the range the step button in that direction rests.
        val halfStep = binding.ruler.step / 2f
        binding.minus.isEnabled = binding.ruler.isEnabled && binding.ruler.value > binding.ruler.minimum + halfStep
        binding.plus.isEnabled = binding.ruler.isEnabled && binding.ruler.value < binding.ruler.maximum - halfStep
        studio?.refreshValues()
        if (tool == Tool.GRADING) showBandTints()
    }

    private fun showBandTints() {
        val studio = studio ?: return
        val grading = current<ColorGradingOperation>() ?: ColorGradingOperation()
        studio.tintBand(0, grading.shadowsHue, grading.shadowsAmount)
        studio.tintBand(1, grading.midtonesHue, grading.midtonesAmount)
        studio.tintBand(2, grading.highlightsHue, grading.highlightsAmount)
    }

    private fun formatValue(value: Float, spec: Adjustment = adjustment) = when (spec) {
        Adjustment.STRAIGHTEN -> signedValue(value, 1) + "°"
        Adjustment.HUE -> signedValue(value, 0) + "°"
        Adjustment.LUT_STRENGTH, Adjustment.GRAIN, Adjustment.SHARPEN,
        Adjustment.BRUSH_SIZE, Adjustment.BRUSH_SOFTNESS, Adjustment.GRADIENT_FEATHER, Adjustment.OPACITY,
        Adjustment.VIGNETTE_MIDPOINT, Adjustment.VIGNETTE_FEATHER, Adjustment.SHARPEN_MASKING,
        Adjustment.NOISE_LUMINANCE, Adjustment.NOISE_COLOR, Adjustment.GRADING_AMOUNT,
        Adjustment.GRADING_BLEND -> percentValue(value * 100f)
        Adjustment.GRADING_HUE -> String.format("%.0f°", value)
        Adjustment.GRADING_BALANCE -> signedValue(value * 100f, 0)
        Adjustment.GRAIN_SIZE, Adjustment.SHARPEN_RADIUS -> String.format("%.1f", value)
        Adjustment.HIGHLIGHTS, Adjustment.SHADOWS, Adjustment.WHITES, Adjustment.BLACKS, Adjustment.VIGNETTE,
        Adjustment.CLARITY, Adjustment.TEXTURE, Adjustment.DEHAZE ->
            signedValue(value * 100f, 0)
        // Every slider moves one shown unit per step: exposure in hundredths of a stop, the others in whole points.
        Adjustment.EXPOSURE -> signedValue(value - spec.neutral, 2)
        else -> signedValue((value - spec.neutral) * 100f, 0)
    }

    /** Zero carries no sign ("0,0", not "+0,0"); every other value shows its direction. */
    private fun signedValue(value: Float, decimals: Int): String {
        val magnitude = String.format("%.${decimals}f", abs(value))
        return if (magnitude.all { it == '0' || it == ',' || it == '.' }) magnitude
            else String.format("%+.${decimals}f", value)
    }

    /** German sets a narrow space before the percent sign. */
    private fun percentValue(value: Float): String =
        String.format("%.0f", value) + if (Locale.getDefault().language == "de") "\u202F%" else "%"

    /** How many times its fitted size the picture is shown at. */
    private fun previewZoom(): Float {
        val preview = binding.preview
        val drawable = preview.drawable ?: return 1f
        val fit = minOf(
            (preview.width - preview.paddingLeft - preview.paddingRight) / drawable.intrinsicWidth.toFloat(),
            (preview.height - preview.paddingTop - preview.paddingBottom) / drawable.intrinsicHeight.toFloat()
        )
        if (preview.scaleType != android.widget.ImageView.ScaleType.MATRIX || !(fit > 0f) || fit.isInfinite()) return 1f
        return FloatArray(9).also(preview.imageMatrix::getValues)[android.graphics.Matrix.MSCALE_X] / fit
    }

    /**
     * Zooms the picture by [scale] around ([focusX], [focusY]) and moves it by ([dx], [dy]), all in the preview
     * container's coordinates. It never gets smaller than fitted and never leaves an empty band where it fills.
     */
    private fun panZoomPreview(scale: Float, focusX: Float, focusY: Float, dx: Float, dy: Float) {
        val preview = binding.preview
        val drawable = preview.drawable ?: return
        val width = drawable.intrinsicWidth.toFloat()
        val height = drawable.intrinsicHeight.toFloat()
        val viewWidth = (preview.width - preview.paddingLeft - preview.paddingRight).toFloat()
        val viewHeight = (preview.height - preview.paddingTop - preview.paddingBottom).toFloat()
        if (width <= 0f || height <= 0f || viewWidth <= 0f || viewHeight <= 0f) return
        val matrix = android.graphics.Matrix(preview.imageMatrix)
        val step = previewZoomStep(previewZoom(), scale)
        matrix.postScale(
            step, step, focusX - preview.left - preview.paddingLeft, focusY - preview.top - preview.paddingTop
        )
        matrix.postTranslate(dx, dy)
        val values = FloatArray(9).also(matrix::getValues)
        val shown = values[android.graphics.Matrix.MSCALE_X]
        val x = values[android.graphics.Matrix.MTRANS_X]
        val y = values[android.graphics.Matrix.MTRANS_Y]
        matrix.postTranslate(
            previewOffset(x, width * shown, viewWidth) - x, previewOffset(y, height * shown, viewHeight) - y
        )
        preview.scaleType = android.widget.ImageView.ScaleType.MATRIX
        preview.imageMatrix = matrix
        updateCropBounds()
    }

    /**
     * The picture under the fingers: two zoom and move it, one moves it while it is zoomed, a double tap zooms in
     * or shows it whole again, and a finger that rests shows the original for as long as it stays.
     */
    private fun configurePreviewTouch() {
        val container = binding.previewContainer
        val show = Runnable { setShowingOriginal(true) }
        val stopShowing = {
            container.removeCallbacks(show)
            if (showingOriginal) setShowingOriginal(false)
        }
        val slop = android.view.ViewConfiguration.get(requireContext()).scaledTouchSlop
        val taps = android.view.GestureDetector(
            requireContext(),
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (previewZoom() > 1.01f) {
                        binding.preview.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                        updateCropBounds()
                    } else {
                        panZoomPreview(DOUBLE_TAP_ZOOM, e.x, e.y, 0f, 0f)
                    }
                    return true
                }
            }
        )
        val last = PointF()
        var span = 0f
        var moving = false
        container.setOnTouchListener { _, event ->
            taps.onTouchEvent(event)
            // The middle of the fingers that stay down and how far they are apart.
            val leaving = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
            val fingers = (0 until event.pointerCount).filter { it != leaving }
            val x = fingers.map { event.getX(it) }.average().toFloat()
            val y = fingers.map { event.getY(it) }.average().toFloat()
            val apart = if (fingers.size < 2) 0f else {
                2 * fingers.map { kotlin.math.hypot(event.getX(it) - x, event.getY(it) - y) }.average().toFloat()
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    moving = false
                    if (!(tool == Tool.CROP && cropOverlay.isVisible && cropOverlay.hitsCrop(event.x, event.y))) {
                        container.postDelayed(show, 250)
                    }
                }
                // Another finger, or one fewer: measure anew, so that the picture does not jump.
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                    stopShowing()
                    moving = true
                }
                MotionEvent.ACTION_MOVE -> {
                    val zooming = fingers.size >= 2 || previewZoom() > 1.01f
                    if (!moving) {
                        if (!zooming || kotlin.math.hypot(x - last.x, y - last.y) < slop) return@setOnTouchListener true
                        moving = true
                    } else if (zooming) {
                        stopShowing()
                        panZoomPreview(if (span > 0f && apart > 0f) apart / span else 1f, x, y, x - last.x, y - last.y)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> stopShowing()
            }
            last.set(x, y)
            span = apart
            true
        }
    }

    private fun setPreviewBitmap(state: ImageEditorUiState) {
        val preview = binding.preview
        val old = preview.drawable
        val bitmap = (if (showingOriginal) state.originalPreview else state.preview)
            ?: return preview.setImageDrawable(null)
        if (old is BitmapDrawable && old.bitmap === bitmap) return
        // A quick pass rounds each side independently. Fit both passes to the same pixel bounds,
        // without a second rounding for the display density or a full-size bitmap allocation.
        val size = if (showingOriginal) null else state.fullPreviewSize
        val width = size?.width ?: bitmap.width
        val height = size?.height ?: bitmap.height
        val drawable = object : BitmapDrawable(resources, bitmap) {
            override fun getIntrinsicWidth() = width
            override fun getIntrinsicHeight() = height
        }
        if (preview.scaleType == ImageView.ScaleType.MATRIX && old != null &&
            old.intrinsicWidth > 0 && old.intrinsicHeight > 0 &&
            (old.intrinsicWidth != width || old.intrinsicHeight != height)) {
            if (abs(old.intrinsicWidth.toFloat() / old.intrinsicHeight - width.toFloat() / height) > .02f) {
                // An uncropped original, an undone crop or a turn no longer fits the zoom.
                preview.scaleType = ImageView.ScaleType.FIT_CENTER
            } else {
                val matrix = android.graphics.Matrix(preview.imageMatrix)
                matrix.preScale(old.intrinsicWidth / width.toFloat(), old.intrinsicHeight / height.toFloat())
                preview.imageMatrix = matrix
            }
        }
        preview.setImageDrawable(drawable)
    }

    /**
     * Before/after: the toolbar button switches to the original and back (the press on the picture shows it while
     * held); the button is tinted in the accent while the original is up, so it never looks like a lost edit.
     */
    private fun setShowingOriginal(original: Boolean) {
        showingOriginal = original
        val state = model.uiState.value
        setPreviewBitmap(state)
        binding.preview.contentDescription = getString(
            if (original) R.string.image_editor_original else R.string.image_editor_edited
        )
        binding.toolbar.menu.findItem(R.id.action_compare)?.let { item ->
            item.isChecked = original
            androidx.core.view.MenuItemCompat.setIconTintList(item, if (original) {
                ColorStateList.valueOf(themedColor(androidx.appcompat.R.attr.colorPrimary, android.R.attr.colorPrimary))
            } else null)
        }
        studio?.render(state)
        updateClippingVisibility()
        updateCutoutVisibility()
        updateCropBounds()
    }

    private fun render(state: ImageEditorUiState) {
        state.completedStep?.let {
            model.consumeStep()
            if (showingOriginal) setShowingOriginal(false)
            if (tool == Tool.AI) showTool(dockedTool)
            @Suppress("DEPRECATION")
            binding.preview.announceForAccessibility(getString(it))
        }
        state.saveResult?.let { result ->
            model.consumeSaveResult()
            when (result.failure) {
                null -> {
                    if (model.uiState.value.dirty) model.save()
                    else {
                        requireActivity().setResult(android.app.Activity.RESULT_OK)
                        requireActivity().finish()
                        return
                    }
                }
                is java.nio.file.NoSuchFileException -> showToast(R.string.image_editor_source_missing)
                else -> showToast(R.string.image_editor_error)
            }
        }
        if (tool !in DOCKED_TOOLS && tool != Tool.AI && (recipeBefore == null || recipeBefore?.base != model.currentStep?.base)) {
            recipeBefore = model.currentStep
        }
        if (!showingOriginal && state.preview != null) {
            setPreviewBitmap(state)
            binding.preview.post { updateCropBounds() }
        }
        cropOverlay.isVisible = tool == Tool.CROP && state.preview != null
        localOverlay.isVisible = brushOverlayActive && state.preview != null
        clippingOverlay.overlay = state.clippingOverlay
        if (cutoutOverlay.overlay == null && state.cutoutOverlay != null) studio?.reveal(cutoutOverlay)
        cutoutOverlay.overlay = state.cutoutOverlay
        updateCutoutVisibility()
        aiSelectionButton?.showSelection(
            if (aiMode == AiMode.ERASE) model.eraseStrokes.strokes.isNotEmpty() else state.cutoutOverlay != null
        )
        histogramView.histogram = state.histogram
        if (studio != null && tool == Tool.CURVES) curveView?.histogram = state.histogram
        updateHistogramDescription(state.histogram)
        updateClippingVisibility()
        // The new design lets a light run over the picture while a model works.
        binding.loading.isVisible = state.loading || state.aiBusy && (studio == null || !Motion.any)
        val ready = !state.loading && state.exportProgress == null && !state.savedCopy
        val changed = state.hasAi || state.recipe.operations.isNotEmpty()
        binding.toolbar.menu.findItem(R.id.action_compare)?.isEnabled = changed
        if (showingOriginal && !changed) setShowingOriginal(false)
        fun historyAction(id: Int, label: Int, step: Int?, enabled: Boolean) {
            binding.toolbar.menu.findItem(id)?.apply {
                isEnabled = ready && enabled
                title = if (step == null) getString(label) else getString(R.string.image_editor_value, getString(label), getString(step))
            }
        }
        historyAction(R.id.action_undo, R.string.image_editor_undo, state.undoName, state.canUndo)
        historyAction(R.id.action_redo, R.string.image_editor_redo, state.redoName, state.canRedo)
        for (id in listOf(R.id.action_save, R.id.action_share, R.id.action_reset)) {
            binding.toolbar.menu.findItem(id)?.isEnabled = ready && !state.saving
        }
        binding.toolbar.menu.findItem(R.id.action_export)?.isEnabled = !state.saving && state.exportProgress == null && !state.savedCopy
        binding.toolbar.menu.findItem(R.id.action_copy_image_settings)?.isVisible =
            state.recipe.operations.isNotEmpty()
        // Each preview render reports a missing look again: say it once per editor.
        if (state.unknownOperations && !unknownShown) { showToast(R.string.image_editor_unknown); unknownShown = true }
        if (state.savedRecipeUnreadable && !unreadableShown) {
            showToast(R.string.image_recipe_saved_unreadable); unreadableShown = true
        }
        if (state.draftUnreadable && !draftWarningShown) {
            showToast(R.string.image_editor_draft_unreadable)
            draftWarningShown = true
        }
        if (tool == Tool.LOOKS && !state.loading) {
            val lutId = state.recipe.operations.filterIsInstance<LutOperation>().lastOrNull()?.lutId
            // Undo, Redo or Reset took the Look away or brought one back: the strength row follows, as after a tile.
            val lookChanged = lutId != selectedLutId
            selectedLutId = lutId
            renderLookChoices(state.looks)
            if (lookChanged) configureRuler()
        }
        if (tool == Tool.LOCAL) {
            val local = currentLocal()
            val hasLocals = state.recipe.operations.any { it is LocalAdjustmentOperation }
            // Undo, redo or the Snackbar's undo can bring an area back or take one away while another stays selected:
            // the pins are rebuilt, or the restored area has no pin and a later delete hits the wrong one.
            val localTypes = state.recipe.operations.filterIsInstance<LocalAdjustmentOperation>().map { it.mask::class }
            if (localTypes != shownLocalTypes) {
                showLocalControls()
            } else if (local != null) {
                syncLocalOverlay(local)
                binding.ruler.value = currentValue(adjustment)
                updateValueText()
            } else if (hasLocals || selectedLocalIndex >= 0) {
                showLocalControls()
            }
        }
        if (tool == Tool.HEAL) syncHealOverlay()
        if (tool == Tool.AI && aiMode == AiMode.ERASE && localOverlay.mask != model.eraseStrokes) {
            localOverlay.mask = model.eraseStrokes
        }
        // Undo, redo and reset change the crop under the open frame: follow it, except while a corner is dragged.
        if (tool == Tool.CROP && !cropOverlay.isDragging) {
            val crop = current<CropOperation>()?.let { NormalizedCrop(it.left, it.top, it.right, it.bottom) }
                ?: NormalizedCrop(0f, 0f, 1f, 1f)
            if (cropOverlay.crop != crop) cropOverlay.crop = crop
        }
        // Undo, redo and reset change the recipe under a global ruler: follow it, or the next −/+ starts from the old
        // value. While dragging, the recipe already equals the ruler, so nothing moves.
        if (tool != Tool.LOCAL && tool != Tool.HEAL && binding.rulerRow.isVisible) {
            val value = currentValue(adjustment)
            if (kotlin.math.abs(binding.ruler.value - value) > binding.ruler.step / 2) {
                binding.ruler.value = value
                updateValueText()
            }
        }
        if (state.error) { showFailure(state.failureMessage); model.consumeMessages() }
        if (state.exportTooLarge) { showFailure(R.string.image_export_too_large); model.consumeMessages() }
        studio?.render(state)
        aiStep?.update(state)
        if (aiStep?.isOpen == true) Unit else if (state.exportProgress != null) showExportProgress(state.exportProgress) else {
            exportDialog?.dismiss().also { exportDialog = null }
            studio?.hideWork()
        }
        // One-time results: shown once, then cleared, or every later state change would show them again.
        state.exportedFile?.let { if (exportedDialog == null) showExported(it, state.savedCopy) }
    }

    private fun showFailure(message: Int) { studio?.showFailed(message) ?: showToast(message) }

    private fun showExportProgress(progress: Float) {
        studio?.let { return it.showWork(model.uiState.value.exportTitle, progress, model::cancelExport) }
        if (exportDialog == null) {
            val builder = imageDialog(requireContext())
            val bar = ProgressBar(builder.context, null, android.R.attr.progressBarStyleHorizontal).apply {
                id = android.R.id.progress
                max = 100
            }
            exportDialog = builder.setTitle(model.uiState.value.exportTitle)
                .setView(bar).setNegativeButton(R.string.image_editor_cancel) { _, _ -> model.cancelExport() }
                .setCancelable(false).show()
        }
        exportDialog?.findViewById<ProgressBar>(android.R.id.progress)?.progress = (progress * 100).toInt()
    }

    // Shown until it is closed: the result is cleared then, so a rotation brings the dialog back instead of losing it.
    private fun showExported(file: File, saved: Boolean) {
        val place = savedPicturePlace(requireContext(), file)
        if (saved) {
            fun finishWith(result: Intent) {
                requireActivity().setResult(android.app.Activity.RESULT_OK, result)
                requireActivity().finish()
            }
            fun done() = finishWith(Intent().putExtra(ImageEditorActivity.RETURN_TO_LIST, true))
            val builder = imageDialog(requireContext())
            val content = LayoutInflater.from(builder.context).inflate(R.layout.image_editor_saved, null)
            content.findViewById<TextView>(R.id.savedName).text = file.name
            content.findViewById<TextView>(R.id.savedPlace).text = place
            // The preview can still show the previous step, or be absent after process recreation.
            content.findViewById<ImageView>(R.id.savedThumbnail).load(file) { size(dp(64)) }
            exportedDialog = builder.setView(content)
                .setPositiveButton(R.string.view) { _, _ ->
                    finishWith(Intent().putExtra(ImageEditorActivity.SAVED_COPY, file.path))
                }
                .setNegativeButton(R.string.backup_done_action) { _, _ -> done() }
                .setNeutralButton(R.string.share, null)
                .setOnCancelListener { done() }
                .show().also { dialog ->
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        shareFiles(listOf(Paths.get(file.path)), listOf(MimeType.IMAGE_ANY))
                    }
                }
            return
        }
        val open = { openCopy(file) }
        studio?.let { return it.showDone(place, open, model::consumeMessages) }
        exportedDialog = imageDialog(requireContext()).setMessage(getString(R.string.image_editor_exported) + "\n" + place)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.image_editor_open) { _, _ -> open() }
            .setOnDismissListener { exportedDialog = null; if (activity?.isChangingConfigurations != true) model.consumeMessages() }
            .show()
    }

    private fun openCopy(file: File) {
        val path = Paths.get(file.path)
        startActivity(Intent(Intent.ACTION_VIEW, path.fileProviderUri, requireContext(), ImageViewerActivity::class.java)
            .also { ImageViewerActivity.putExtras(it, listOf(path), 0) })
    }

    private var exportedDialog: Dialog? = null
    private var exportOptionsDialog: Dialog? = null
    private var shownLocalTypes: List<kotlin.reflect.KClass<*>> = emptyList()

    // A plain dialog outlives its window on rotation (WindowLeaked); the export result and progress stay and show
    // it again, "Save changes?" comes back from the saved state.
    override fun onDestroyView() {
        if (activity?.isFinishing == true) {
            if (restoredDraft?.startsWith("ai-") == true || model.uiState.value.hasAi) {
                model.discardDraft(restoredDraft, draftFileName)
            } else {
                model.discardDraft(restoredDraft)
                ImageEditorDrafts.delete(draftFileName)
            }
        }
        exportedDialog?.dismiss()
        exportedDialog = null
        exportOptionsDialog?.dismiss()
        exportOptionsDialog = null
        exportDialog?.dismiss()
        exportDialog = null
        studio = null
        aiStep = null
        dismissLeaveDialog()
        // A −/+ held while the view goes away never sees the finger lift: stop it and record its change.
        heldRepeat?.let { repeatHandler.removeCallbacks(it); heldRepeat = null; model.endChange() }
        super.onDestroyView()
    }
    private var unknownShown = false
    private var unreadableShown = false
    private var draftWarningShown = false

    private fun updateCropBounds() {
        // Posted and layout callbacks can run after a configuration change detached this fragment.
        if (!isAdded) return
        val preview = binding.preview
        val drawable = preview.drawable
        if (drawable == null || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
            cropOverlay.imageBounds = RectF()
            localOverlay.imageBounds = RectF()
            clippingOverlay.imageBounds = RectF()
            cutoutOverlay.imageBounds = RectF()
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
        clippingOverlay.imageBounds = RectF(cropOverlay.imageBounds)
        cutoutOverlay.imageBounds = RectF(cropOverlay.imageBounds)
        studio?.placePicture(cropOverlay.imageBounds)
    }

    private fun updateClippingVisibility() {
        clippingOverlay.isVisible = clippingVisible && !showingOriginal &&
            (tool == Tool.LIGHT || tool == Tool.CURVES) && model.uiState.value.preview != null
    }

    private fun updateHistogramDescription(histogram: Histogram?) {
        val descriptions = mutableListOf(getString(R.string.image_editor_histogram))
        histogram ?: run { histogramView.contentDescription = descriptions.single(); return }
        if (histogram.clippedHighlights >= CLIPPING_WARNING_FRACTION) descriptions += getString(
            R.string.image_editor_highlights_clipped, clippingPercent(histogram.clippedHighlights)
        )
        if (histogram.clippedShadows >= CLIPPING_WARNING_FRACTION) descriptions += getString(
            R.string.image_editor_shadows_clipped, clippingPercent(histogram.clippedShadows)
        )
        histogramView.contentDescription = descriptions.joinToString(". ")
    }

    private fun clippingPercent(fraction: Float): String =
        String.format(Locale.getDefault(), "%.1f", fraction * 100f) +
            if (Locale.getDefault().language == "de") "\u202F%" else "%"

    private var leaveDialog: Dialog? = null
    private var leaveDialogOpen = false

    private fun isWaitingForRestoredDraft(): Boolean =
        !model.isLoaded && !model.uiState.value.error && (restoredDraft != null || draftFileName != null)

    private fun dismissLeaveDialog() {
        leaveDialog?.dismiss()
        leaveDialog = null
        if (activity?.isChangingConfigurations != true) leaveDialogOpen = false
    }

    private fun showLeaveDialog(build: MaterialAlertDialogBuilder.() -> Unit) {
        leaveDialogOpen = true
        leaveDialog = imageDialog(requireContext()).apply(build).show().also { dialog ->
            dialog.setOnDismissListener {
                leaveDialog = null
                val host = activity
                if (host == null || !host.isChangingConfigurations) {
                    leaveDialogOpen = false
                }
            }
        }
    }

    private fun leave() {
        val state = model.uiState.value
        if (state.saving || state.exportProgress != null || state.loading && model.isLoaded) return
        if (isWaitingForRestoredDraft()) {
            showLeaveDialog {
                setTitle(R.string.image_editor_leave_title)
                setNegativeButton(R.string.discard) { _, _ -> requireActivity().finish() }
                setNeutralButton(R.string.image_editor_cancel, null)
            }
            return
        }
        val keepsDraft = restoredDraft != null || draftFileName != null
        if (!state.dirty && !(state.error && keepsDraft)) { requireActivity().finish(); return }
        showLeaveDialog {
            setTitle(R.string.image_editor_leave_title)
            if (state.hasAi) setMessage(R.string.image_editor_save_new_picture)
            setPositiveButton(R.string.save) { _, _ -> model.save() }
            setNegativeButton(R.string.discard) { _, _ -> requireActivity().finish() }
            setNeutralButton(R.string.image_editor_cancel, null)
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            val cursor: Cursor = resolver.query(uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null) ?: return null
            cursor.use {
                if (!it.moveToFirst()) null else it.getString(0)
            }
        } catch (_: Exception) {
            null
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val ARG_PATH = "path"
        private const val DOUBLE_TAP_ZOOM = 2.5f
        private const val STATE_DRAFT = "draft_recipe"
        private const val STATE_DRAFT_FILE = "draft_recipe_file"
        private const val STATE_LEAVE_DIALOG = "leave_dialog"
        private const val STATE_EXPORT_DIALOG = "export_dialog"
        private const val STATE_EXPORT_FORMAT = "export_format"
        private const val STATE_EXPORT_SIZE = "export_size"
        private const val STATE_EXPORT_METADATA = "export_metadata"
        private const val TAG = "ImageEditorFragment"
        private const val KEY_PANEL_BOTTOM = "image_editor_panel_bottom"
        private const val NO_LOOK_TAG = "no-look"
        private const val IMPORT_LOOK_TAG = "import-look"
        private const val SAVE_LOOK_TAG = "save-look"
        private const val SAVED_LOOK_TAG = "saved-look:"
        private const val MENU_RENAME_LOOK = 6
        private const val MENU_DELETE_LOOK = 7
        private const val MENU_LINEAR = 1
        private const val MENU_RADIAL = 2
        private const val MENU_BRUSH = 3
        private const val MENU_INVERT = 4
        private const val MENU_DELETE = 5
        private const val MENU_WHOLE = 8
        private const val MENU_LAYER_VISIBLE = 9
        private const val MENU_LAYER_UP = 10
        private const val MENU_LAYER_DOWN = 11
        private const val MENU_ADD = 12
        private const val MENU_PIN_MASK = 13
        /** The tools of the new design that stay one tap apart. */
        private val DOCKED_TOOLS = setOf(Tool.LOOKS, Tool.LIGHT, Tool.COLOR)
        fun newInstance(path: String) = ImageEditorFragment().apply { arguments = Bundle().apply { putString(ARG_PATH, path) } }
    }
}

internal enum class Tool(val label: Int, val icon: Int) {
    CROP(R.string.image_editor_crop_tool, R.drawable.image_editor_crop_icon_24dp),
    LIGHT(R.string.image_editor_light, R.drawable.settings_video_brightness_icon_white_24dp),
    COLOR(R.string.image_editor_color, R.drawable.palette_icon_white_24dp),
    HEAL(R.string.image_editor_heal, R.drawable.image_editor_heal_icon_24dp),
    LOCAL(R.string.image_editor_local, R.drawable.image_editor_local_icon_24dp),
    CURVES(R.string.image_editor_curves, R.drawable.image_editor_curves_icon_24dp),
    HSL(R.string.image_editor_hsl, R.drawable.image_editor_hsl_icon_24dp),
    GRADING(R.string.image_editor_grading, R.drawable.image_editor_grading_icon_24dp),
    LOOKS(R.string.image_editor_looks, R.drawable.image_editor_looks_icon_24dp),
    EFFECTS(R.string.image_editor_effects, R.drawable.image_editor_effects_icon_24dp),
    DETAIL(R.string.image_editor_detail, R.drawable.image_editor_detail_icon_24dp),
    AI(R.string.image_editor_ai, R.drawable.image_editor_ai_icon_24dp)
}

internal enum class AiMode(val label: Int, val icon: Int, val hint: Int) {
    TAP(R.string.image_editor_ai_tap, R.drawable.studio_tap_icon_24dp, R.string.image_editor_ai_tap_hint),
    SUBJECT(R.string.image_editor_ai_subject, R.drawable.studio_person_icon_24dp, R.string.image_editor_ai_subject_hint),
    ERASE(R.string.image_editor_ai_erase, R.drawable.studio_eraser_icon_24dp, R.string.image_editor_ai_erase_hint),
    UPSCALE(R.string.image_editor_ai_upscale, R.drawable.studio_upscale_icon_24dp, R.string.image_editor_ai_upscale_hint)
}

internal enum class Adjustment(val label: Int, val minimum: Float, val maximum: Float, val step: Float, val neutral: Float) {
    EXPOSURE(R.string.image_editor_exposure, -2f, 2f, .01f, 0f), CONTRAST(R.string.image_editor_contrast, .5f, 1.5f, .01f, 1f),
    LEVELS(R.string.image_editor_levels, .5f, 2f, .01f, 1f), TEMPERATURE(R.string.image_editor_temperature, -1f, 1f, .01f, 0f),
    TINT(R.string.image_editor_tint, -1f, 1f, .01f, 0f), SATURATION(R.string.image_editor_saturation, -1f, 1f, .01f, 0f),
    VIBRANCE(R.string.image_editor_vibrance, -1f, 1f, .01f, 0f), STRAIGHTEN(R.string.image_editor_straighten, -45f, 45f, .1f, 0f),
    HUE(R.string.image_editor_hue, -180f, 180f, 1f, 0f), LIGHTNESS(R.string.image_editor_lightness, -1f, 1f, .01f, 0f),
    LUT_STRENGTH(R.string.image_editor_strength, 0f, 1f, .01f, 0f),
    HIGHLIGHTS(R.string.image_editor_highlights, -1f, 1f, .01f, 0f), SHADOWS(R.string.image_editor_shadows, -1f, 1f, .01f, 0f),
    WHITES(R.string.image_editor_whites, -1f, 1f, .01f, 0f), BLACKS(R.string.image_editor_blacks, -1f, 1f, .01f, 0f),
    VIGNETTE(R.string.image_editor_vignette, -1f, 1f, .01f, 0f), GRAIN(R.string.image_editor_grain, 0f, 1f, .01f, 0f),
    SHARPEN(R.string.image_editor_sharpen, 0f, 1f, .01f, 0f),
    VIGNETTE_MIDPOINT(R.string.image_editor_vignette_midpoint, 0f, 1f, .01f, .5f),
    VIGNETTE_FEATHER(R.string.image_editor_vignette_feather, 0f, 1f, .01f, .5f),
    GRAIN_SIZE(R.string.image_editor_grain_size, 1f, 4f, .1f, 1f),
    SHARPEN_RADIUS(R.string.image_editor_sharpen_radius, 1f, 3f, .1f, 1f),
    SHARPEN_MASKING(R.string.image_editor_sharpen_masking, 0f, 1f, .01f, 0f),
    NOISE_LUMINANCE(R.string.image_editor_noise_luminance, 0f, 1f, .01f, 0f),
    CLARITY(R.string.image_editor_clarity, -1f, 1f, .01f, 0f),
    TEXTURE(R.string.image_editor_texture, -1f, 1f, .01f, 0f),
    DEHAZE(R.string.image_editor_dehaze, -1f, 1f, .01f, 0f),
    NOISE_COLOR(R.string.image_editor_noise_color, 0f, 1f, .01f, 0f),
    GRADING_AMOUNT(R.string.image_editor_strength, 0f, 1f, .01f, 0f),
    GRADING_HUE(R.string.image_editor_hue, 0f, 360f, 1f, 0f),
    GRADING_BALANCE(R.string.image_editor_grading_balance, -1f, 1f, .01f, 0f),
    GRADING_BLEND(R.string.image_editor_grading_blend, 0f, 1f, .01f, .5f),
    BRUSH_SIZE(R.string.image_editor_brush_size, .01f, .5f, .01f, .15f),
    BRUSH_SOFTNESS(R.string.image_editor_softness, 0f, 1f, .01f, .5f),
    GRADIENT_FEATHER(R.string.image_editor_softness, 0f, 1f, .01f, .5f),
    OPACITY(R.string.image_editor_layer_opacity, 0f, 1f, .01f, 1f)
}

/** The frames of the crop pills: free, the picture's own shape, then the fixed ratios. */
private val CROP_RATIOS = listOf(null, 1.25f, 1f, 4 / 3f, 16 / 9f, 3 / 2f)

/** Shadows, midtones, highlights. */
private val BAND_SIGNS = listOf(R.drawable.studio_shadows_icon_24dp, R.drawable.studio_contrast_icon_24dp, R.drawable.studio_highlights_icon_24dp)

/** The eight hue ranges in words, as [HSL_COLORS]. */
private val HSL_NAMES = listOf(
    R.string.image_editor_hue_red, R.string.image_editor_hue_orange, R.string.image_editor_hue_lime, R.string.image_editor_hue_green,
    R.string.image_editor_hue_cyan, R.string.image_editor_hue_blue, R.string.image_editor_hue_violet, R.string.image_editor_hue_pink
)

private val CHANNEL_COLORS = listOf(0xFFE2E8F0.toInt(), 0xFFF04438.toInt(), 0xFF22A35A.toInt(), 0xFF3B7BF6.toInt())

private val HSL_COLORS = IntArray(8) { index ->
    Color.HSVToColor(floatArrayOf(index * 45f, 0.8f, 1f))
}

/** The panel beside the picture has a line for the tool's name; a phone on its side (~410 dp) needs it for the tool. */
internal fun sidePanelHasRoom(screenHeightDp: Int): Boolean = screenHeightDp >= 480

/**
 * The toolbar's icon actions in the order they are kept; the rest wait in the ⋮ menu. Compare goes first: holding
 * the picture shows the original as well.
 */
private val TOOLBAR_ICONS = intArrayOf(R.id.action_undo, R.id.action_redo, R.id.action_export, R.id.action_compare)

/**
 * How many of the four icon actions fit a toolbar [width] pixels wide beside Back ([navigationWidth]), the whole
 * word "Save" ([saveWidth]) and the ⋮ button (one more [iconWidth]).
 */
internal fun editorToolbarIconCount(width: Int, saveWidth: Int, iconWidth: Int, navigationWidth: Int): Int =
    ((width - navigationWidth - saveWidth - iconWidth) / iconWidth).coerceIn(0, 4)
