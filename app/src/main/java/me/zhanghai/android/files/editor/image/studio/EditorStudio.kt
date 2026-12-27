/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnAttach
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as MaterialR
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageEditorFragmentBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.PictureBackdropDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.Adjustment
import me.zhanghai.android.files.editor.image.ImageEditorUiState
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.ImageAiModels
import me.zhanghai.android.files.editor.image.ai.ModelDownloadView
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** Each tool keeps its colour; neighbours in the dock differ. */
internal val Tool.studioTone: StudioTone
    get() = when (this) {
        Tool.AI, Tool.EFFECTS -> StudioTone.VIOLET
        Tool.LIGHT -> StudioTone.GOLD
        Tool.COLOR, Tool.GRADING -> StudioTone.PINK
        Tool.LOOKS, Tool.CURVES -> StudioTone.CYAN
        Tool.CROP, Tool.DETAIL -> StudioTone.BLUE
        Tool.HEAL -> StudioTone.GREEN
        Tool.LOCAL -> StudioTone.ORANGE
        Tool.HSL -> StudioTone.RED
    }

/** The dock's order: what most pictures need first, the fine tools behind it. */
internal val STUDIO_TOOLS = listOf(
    Tool.AI, Tool.LIGHT, Tool.COLOR, Tool.LOOKS, Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.CURVES, Tool.HSL, Tool.GRADING,
    Tool.EFFECTS, Tool.DETAIL
)

/**
 * How the picture editor looks in the new design. ImageEditorFragment stays the one place that knows the picture, the recipe
 * and what a control does; this class dresses its views, mirrors its menu in the glass bar and owns what only the new design
 * has: the dock, the dials, the AI studio and the light over a working picture.
 */
internal class EditorStudio(
    private val fragment: Fragment,
    private val frame: FrameLayout,
    private val binding: ImageEditorFragmentBinding,
    private val host: Host
) {
    interface Host {
        val preview: Bitmap?
        val showingOriginal: Boolean
        fun valueOf(adjustment: Adjustment): Float
        fun textOf(adjustment: Adjustment, value: Float): String
        fun percent(share: Float): String
        fun resetAdjustment()
        fun showOriginal(original: Boolean)
        fun onAiCard(card: AiCard)
        fun onAiTap()
        fun onRemoveModels(bytes: Long)
        fun leave()
    }

    private val context = frame.context
    private val backdrop = StudioBackdropDrawable()
    private val content = frame.findViewById<FrameLayout>(R.id.studioContent)
    private val bar = frame.findViewById<LinearLayout>(R.id.studioBar)
    private val undo = frame.findViewById<ImageButton>(R.id.studioUndo)
    private val redo = frame.findViewById<ImageButton>(R.id.studioRedo)
    private val history = frame.findViewById<View>(R.id.studioHistory)
    private val export = frame.findViewById<ImageButton>(R.id.studioExport)
    private val save = frame.findViewById<TextView>(R.id.studioSave)
    private val row = frame.findViewById<LinearLayout>(R.id.studioRow)
    private val value = frame.findViewById<FrameLayout>(R.id.studioValue)
    private val compare = frame.findViewById<ImageButton>(R.id.studioCompare)
    private val panel get() = binding.controls as GlidePanelLayout
    private val scan = ScanLightView(context).apply { isVisible = false }

    private var tone = StudioTone.GOLD.tone()
    private var dials = emptyList<Pair<Adjustment, StudioDialView>>()
    private var bandPills = emptyList<Chip>()

    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)

    private fun glass(view: View, radius: Int, keepRipple: Boolean = false) {
        if (keepRipple) view.foreground = view.background
        view.background = GlassDrawable(context, context.dpToDimension(radius))
    }

    // The bar

    private fun setUpBar() {
        val close = frame.findViewById<ImageButton>(R.id.studioClose)
        glass(close, 24, keepRipple = true)
        close.setOnClickListener { host.leave() }
        glass(history, 24)
        glass(frame.findViewById(R.id.studioMoreGroup), 24)
        save.background = GradientPillDrawable(context)
        save.accessibilityDelegate = ButtonRole
        save.springOnTouch()
        for ((view, item) in listOf(undo to R.id.action_undo, redo to R.id.action_redo, export to R.id.action_export, save to R.id.action_save)) {
            view.setOnClickListener { binding.toolbar.menu.performIdentifierAction(item, 0) }
        }
        frame.findViewById<View>(R.id.studioMore).setOnClickListener(::showOverflow)
        bar.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) bar.post { if (fragment.isAdded) fitBar() }
        }
    }

    /** "Save" stays one whole word: what does not fit beside it waits in the overflow menu, export first. */
    private fun fitBar() {
        val saveWidth = save.paint.measureText(save.text.toString()).roundToInt() + save.paddingStart + save.paddingEnd + dp(10)
        val icon = dp(48)
        val room = bar.width - bar.paddingStart - bar.paddingEnd - saveWidth - 2 * icon
        val icons = room / icon
        undo.isVisible = icons >= 1
        redo.isVisible = icons >= 2
        history.isVisible = icons >= 1
        export.isVisible = icons >= 3
    }

    private fun showOverflow(anchor: View) {
        val source = binding.toolbar.menu
        val inBar = listOf(undo to R.id.action_undo, redo to R.id.action_redo, export to R.id.action_export)
            .filter { it.first.isVisible }.map { it.second } + R.id.action_save + R.id.action_compare
        PopupMenu(context, anchor).apply {
            inflate(R.menu.image_editor)
            menu.forEach { item ->
                val original = source.findItem(item.itemId)
                item.isVisible = original.isVisible && item.itemId !in inBar
                item.isEnabled = original.isEnabled
                if (original.isCheckable) item.isChecked = original.isChecked
            }
            setOnMenuItemClickListener { source.performIdentifierAction(it.itemId, 0) }
        }.show()
    }

    // The panel

    private fun setUpPanel() {
        binding.histogramControl.background = darkGlass(context, 13)
        glass(binding.rulerRow, 30)
        glass(binding.toolScroll, 30)
        binding.toolScroll.clipToRoundRect(context.dpToDimension(30))
        binding.toolScroll.isHorizontalFadingEdgeEnabled = true
        binding.autoButton.background = darkGlass(context, 24)
        binding.autoButton.iconTint = ColorStateList.valueOf(StudioTone.GOLD.tone().light)
        compare.foreground = compare.background
        compare.background = darkGlass(context, 24)
        // A row that fits stands in the middle; one that scrolls starts at its beginning.
        val centre = {
            val room = binding.choiceScroll.width - binding.choiceScroll.paddingLeft - binding.choiceScroll.paddingRight
            binding.choiceRow.translationX =
                if (binding.choiceRow.parent !== binding.choiceScroll) 0f
                else maxOf(0f, (room - binding.choiceRow.width) / 2f) * (if (binding.choiceScroll.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1)
        }
        for (view in listOf(binding.choiceScroll, binding.choiceRow)) {
            view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> centre() }
        }
        // Held, it shows the original for as long as the finger stays; a short tap switches to it and back.
        @SuppressLint("ClickableViewAccessibility")
        run {
            var before = false
            compare.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (!view.isEnabled) return@setOnTouchListener false
                        view.isPressed = true
                        before = host.showingOriginal
                        host.showOriginal(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        val tapped = event.actionMasked == MotionEvent.ACTION_UP &&
                            event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
                        host.showOriginal(tapped && !before)
                    }
                }
                true
            }
        }
        // For TalkBack and a keyboard, which only click.
        compare.setOnClickListener { host.showOriginal(!host.showingOriginal) }
    }

    fun buildDock(onTool: (Tool) -> Unit) {
        STUDIO_TOOLS.forEach { tool ->
            val icon = AppCompatResources.getDrawable(context, tool.icon)!!
            binding.toolRow.addView(StudioToolView(context, context.getString(tool.label), icon, tool.studioTone.tone()).apply {
                tag = tool
                setOnClickListener { onTool(tool) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** Runs [change], which fills the panel for [tool], and brings the new controls in. */
    fun showTool(tool: Tool, change: () -> Unit) {
        tone = tool.studioTone.tone()
        dials = emptyList()
        bandPills = emptyList()
        panel.crossFade {
            binding.ruler.tone = tone
            showValueText(true)
            placeRow(onPicture = tool !in TOUCHED)
            // Rows of cards and dials run to the edge of the screen; everything else keeps the margin.
            val side = if (tool == Tool.LOOKS || tool == Tool.LOCAL) 0 else dp(13)
            binding.specialControl.updatePadding(left = side, right = side)
            (binding.specialControl.layoutParams as LinearLayout.LayoutParams).weight = 0f
            change()
        }
        showAiStudio(tool == Tool.AI)
        val chosen = binding.toolRow.children.firstOrNull { it.tag == tool } ?: return
        chosen.post { bringIntoView(chosen) }
    }

    /**
     * Histogram, Auto and compare float on the lower edge of the picture. A tool that works on the picture itself (crop frame,
     * brush, masks) gets it free of buttons: there they stand in the panel, with the value between them.
     */
    private fun placeRow(onPicture: Boolean) {
        val parent = if (onPicture) binding.previewContainer else binding.controls
        if (row.parent === parent) return
        (row.parent as ViewGroup).removeView(row)
        (value.parent as ViewGroup).removeView(value)
        row.translationY = 0f
        if (onPicture) {
            binding.previewContainer.addView(row, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
            ))
            binding.controls.addView(value, binding.controls.indexOfChild(binding.rulerRow), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        } else {
            row.updatePadding(left = dp(13), right = dp(13))
            // Below the tool's name where the panel has one.
            binding.controls.addView(row, binding.controls.indexOfChild(binding.specialControl), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            // As much room before it as the compare button takes behind it.
            row.addView(value, 1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1000f).apply { marginStart = dp(48) })
        }
        floatRow()
        reveal(row)
    }

    private fun floatRow() {
        val stage = binding.previewContainer
        if (row.parent !== stage || picture.isEmpty || stage.width == 0) return
        val gap = dp(10)
        val height = dp(48)
        // Zoomed, the picture reaches over the stage; a panorama is lower than the buttons, they stand below it.
        val below = if (picture.height() > 2.2f * height) minOf(picture.bottom.roundToInt(), binding.preview.bottom) - gap
            else (picture.bottom.roundToInt() + gap + height)
        row.translationY = minOf(0, below - stage.height).toFloat()
        val side = minOf(maxOf(picture.left.roundToInt(), binding.preview.left) + gap, (stage.width - dp(290)) / 2).coerceAtLeast(gap)
        if (row.paddingLeft != side) row.updatePadding(left = side, right = side)
    }

    private fun bringIntoView(item: View) {
        when (val scroller = binding.toolRow.parent) {
            is HorizontalScrollView -> {
                val x = item.left - (scroller.width - item.width) / 2
                if (Motion.any) scroller.smoothScrollTo(x, 0) else scroller.scrollTo(x, 0)
            }
            is ScrollView -> {
                val y = item.top - (scroller.height - item.height) / 2
                if (Motion.any) scroller.smoothScrollTo(0, y) else scroller.scrollTo(0, y)
            }
        }
    }

    /** The adjustments of a tool as dials in [group]. A second tap right after the first puts one back to its start. */
    fun showDials(group: ChipGroup, items: List<Adjustment>, onSelect: (Int) -> Unit) {
        group.setPadding(0, 0, 0, 0)
        group.chipSpacingHorizontal = 0
        group.chipSpacingVertical = 0
        // The glow of the chosen dial reaches over its neighbours.
        group.clipChildren = false
        group.doOnAttach { (it.parent as? HorizontalScrollView)?.clipChildren = false }
        dials = items.mapIndexed { index, adjustment ->
            var lastTap = 0L
            val dial = StudioDialView(context, context.getString(adjustment.label), tone)
            dial.setOnClickListener {
                val now = android.os.SystemClock.uptimeMillis()
                if (dial.isSelected && now - lastTap <= ViewConfiguration.getDoubleTapTimeout()) {
                    lastTap = 0L
                    host.resetAdjustment()
                    return@setOnClickListener
                }
                lastTap = now
                select(index)
                onSelect(index)
            }
            ViewCompat.addAccessibilityAction(dial, context.getString(R.string.image_editor_reset_value)) { _, _ ->
                if (!dial.isSelected) { select(index); onSelect(index) }
                host.resetAdjustment()
                true
            }
            group.addView(dial, ChipGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            adjustment to dial
        }
        val lines = dials.maxOf { it.second.lines }
        dials.forEach { it.second.lines = lines }
        select(0)
        refreshValues()
        showValueText(false)
    }

    /** With dials the value stands in its ring; the text keeps its place for screen readers, in no colour and on one line. */
    private fun showValueText(visibly: Boolean) {
        val text = binding.valueText
        text.setTextColor(if (visibly) 0xFFFFFFFF.toInt() else 0)
        text.setSingleLine(!visibly)
        text.gravity = Gravity.CENTER
        text.background = if (visibly) darkGlass(context, 17) else null
        text.minHeight = if (visibly) dp(34) else 0
        val side = if (visibly) dp(15) else 0
        text.setPadding(side, 0, side, 0)
        text.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, if (visibly) ViewGroup.LayoutParams.WRAP_CONTENT else dp(1), Gravity.CENTER
        ).apply { if (visibly) setMargins(0, dp(3), 0, dp(3)) }
    }

    private fun select(index: Int) = dials.forEachIndexed { position, (_, dial) ->
        dial.isSelected = position == index
        if (position == index) dial.post {
            dial.requestRectangleOnScreen(android.graphics.Rect(0, 0, dial.width, dial.height), !Motion.any)
        }
    }

    fun refreshValues() {
        dials.forEach { (adjustment, dial) ->
            val value = host.valueOf(adjustment)
            dial.show(
                dialShare(adjustment.minimum, adjustment.maximum, adjustment.neutral, value), host.textOf(adjustment, value)
            )
        }
        binding.rulerRow.alpha = if (binding.ruler.isEnabled) 1f else .38f
    }

    /** A choice as a pill of glass, filled with the tool's colour once chosen, with a small [icon] or orb before the name. */
    fun pill(chip: Chip, icon: Drawable?) = chip.apply {
        val checked = intArrayOf(android.R.attr.state_checked)
        fun colours(on: Int, off: Int) = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(on, off))
        chipBackgroundColor = colours(ColorUtils.setAlphaComponent(tone.deep, 0xF2), 0x1FFFFFFF)
        chipStrokeColor = colours(tone.light, 0x33FFFFFF)
        chipStrokeWidth = context.dpToDimension(1)
        chipMinHeight = context.dpToDimension(38)
        chipCornerRadius = context.dpToDimension(19)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        setTextColor(0xFFFFFFFF.toInt())
        isCheckedIconVisible = false
        chipIcon = icon
        chipIconTint = null
        chipIconSize = context.dpToDimension(22)
        iconStartPadding = context.dpToDimension(6)
        isChipIconVisible = icon != null
    }

    fun orb(tone: KindTone, icon: Int? = null): Drawable =
        OrbDrawable(context, tone, icon?.let { AppCompatResources.getDrawable(context, it) })

    /** The three bands of grading carry the tint they have. */
    fun showBands(group: ChipGroup) {
        bandPills = group.children.filterIsInstance<Chip>().toList()
    }

    fun tintBand(band: Int, hue: Float, amount: Float) {
        val pill = bandPills.getOrNull(band) ?: return
        val grey = 0xFF9AA3B8.toInt()
        val colour = android.graphics.Color.HSVToColor(floatArrayOf(hue, .75f, 1f))
        pill.isChipIconVisible = true
        pill.chipIcon = orb(KindTone.of(ColorUtils.blendARGB(grey, colour, (amount * 2f).coerceIn(0f, 1f))))
    }

    fun frame(view: View): View = FrameLayout(context).apply {
        glass(this, 21)
        val inside = dp(8)
        setPadding(inside, inside, inside, inside)
        addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, view.layoutParams?.height ?: ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** The theme colours the fragment asks for, in the studio's own language. */
    fun colour(attribute: Int): Int? = when (attribute) {
        androidx.appcompat.R.attr.colorPrimary -> tone.light
        MaterialR.attr.colorSecondaryContainer -> ColorUtils.setAlphaComponent(tone.deep, 0xF2)
        MaterialR.attr.colorOnSecondaryContainer -> 0xFFFFFFFF.toInt()
        MaterialR.attr.colorSurfaceContainerHigh -> 0x1FFFFFFF
        MaterialR.attr.colorOnSurfaceVariant -> 0xE6FFFFFF.toInt()
        MaterialR.attr.colorOutline, MaterialR.attr.colorOutlineVariant -> 0x40FFFFFF
        else -> null
    }

    fun mainButton(button: MaterialButton) {
        button.background = GradientPillDrawable(context)
        text(button)
        button.minWidth = dp(165)
    }

    fun sideButton(button: MaterialButton) {
        glass(button, 24)
        text(button)
    }

    private fun text(button: MaterialButton) {
        button.backgroundTintList = null
        button.typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        button.setTextColor(AppCompatResources.getColorStateList(context, R.color.image_editor_studio_icon))
        button.minHeight = dp(48)
        button.insetTop = 0
        button.insetBottom = 0
        button.springOnTouch()
    }

    /** A kind of mask as a tile of glass with its orb. */
    fun tile(button: MaterialButton, icon: Int) {
        glass(button, 21)
        button.backgroundTintList = null
        button.typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        button.setTextColor(0xFFFFFFFF.toInt())
        button.iconTint = null
        button.icon = orb(tone, icon)
        button.iconSize = dp(42)
        button.springOnTouch()
    }

    fun side(view: View) = glass(view, 26)

    /** The rail of tools beside a landscape picture. */
    fun rail(view: ScrollView) {
        glass(view, 30)
        view.clipToRoundRect(context.dpToDimension(30))
        view.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            .apply { marginEnd = dp(13) }
    }

    /** All looks beside the picture: they scroll in what the title and the ruler leave free. */
    fun scrollingLooks(row: View): View {
        (binding.specialControl.layoutParams as LinearLayout.LayoutParams).apply { height = 0; weight = 1f }
        row.setPadding(dp(8), 0, dp(8), 0)
        return ScrollView(context).apply {
            id = R.id.looksScroll
            isVerticalScrollBarEnabled = false
            addView(row)
        }
    }

    // The stage

    private val picture = RectF()
    private var zoomed = false
    private val rounded = mutableListOf<View>()
    private val shadow = PictureShadowDrawable(context)
    private val corner = SpringValue(frame, CORNER, .002f * CORNER) { shapePicture() }

    private fun shapePicture() {
        shadow.place(picture, context.dpToDimension(corner.value.coerceAtLeast(0f)))
        rounded.forEach(View::invalidateOutline)
        floatRow()
    }

    private inner class PictureOutline : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val left = maxOf(0, (picture.left - view.left).roundToInt())
            val top = maxOf(0, (picture.top - view.top).roundToInt())
            val right = minOf(view.width, (picture.right - view.left).roundToInt())
            val bottom = minOf(view.height, (picture.bottom - view.top).roundToInt())
            if (right <= left || bottom <= top) return outline.setEmpty()
            outline.setRoundRect(left, top, right, bottom, context.dpToDimension(corner.value.coerceAtLeast(0f)))
        }
    }

    private fun setUpStage() {
        binding.previewContainer.addView(scan, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        roundWithPicture(binding.preview)
        roundWithPicture(scan)
        binding.previewContainer.background = shadow
    }

    fun roundWithPicture(view: View) {
        rounded += view
        view.outlineProvider = PictureOutline()
        view.clipToOutline = true
    }

    /**
     * Where the picture lies now. Its corners are round while it is shown whole; zoomed, or with a crop frame, a brush or
     * mask handles on it ([touched]), it keeps every corner.
     */
    fun placePicture(bounds: RectF, zoom: Float, touched: Boolean) {
        picture.set(bounds)
        scan.imageBounds = bounds
        zoomed = zoom > 1.01f
        corner.to(if (zoomed || touched) 0f else CORNER)
        shapePicture()
    }

    /** Something that lies over the picture comes in softly. */
    fun reveal(view: View) {
        if (!Motion.any) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(240).start()
    }

    // State

    private var backdropFor: Bitmap? = null

    fun render(state: ImageEditorUiState) {
        val menu = binding.toolbar.menu
        undo.isEnabled = menu.findItem(R.id.action_undo).isEnabled
        redo.isEnabled = menu.findItem(R.id.action_redo).isEnabled
        compare.isEnabled = menu.findItem(R.id.action_compare).isEnabled
        showCompared()
        scan.isVisible = state.aiBusy || state.exportProgress != null
        val source = state.originalPreview
        if (source != null && backdropFor == null) {
            backdropFor = source
            fragment.viewLifecycleOwner.lifecycleScope.launch {
                val drawable = withContext(Dispatchers.Default) { PictureBackdropDrawable(source) }
                backdrop.setPicture(drawable, Motion.any)
            }
        }
        if (isAiStudioOpen && state.preview != null) loadHints()
        refreshValues()
    }

    fun showCompared() {
        val on = host.showingOriginal
        ImageViewCompat.setImageTintList(compare, if (on) ColorStateList.valueOf(StudioBackdropDrawable.BASE)
            else AppCompatResources.getColorStateList(context, R.color.image_editor_studio_icon))
        compare.background = if (on) GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFFFFFFF.toInt()) }
            else darkGlass(context, 24)
        compare.stateDescription(if (on) R.string.image_editor_original else R.string.image_editor_edited)
    }

    private fun View.stateDescription(text: Int) = ViewCompat.setStateDescription(this, context.getString(text))

    // The AI studio

    private var page: AiStudioPage? = null
    private var aiState: AiStudioState? = null
    private var hintsFor: Bitmap? = null
    private var hintsJob: Job? = null
    private val aiLight = SpringValue(frame, 0f, .004f) { backdrop.studio = it }

    val isAiStudioOpen: Boolean
        get() = page?.isVisible == true

    fun showAiStudio(open: Boolean) {
        if (open == isAiStudioOpen) return
        val page = page ?: AiStudioPage(
            context, host::onAiCard, host::onAiTap, { host.onRemoveModels(aiState?.downloaded ?: 0) }
        ).also {
            page = it
            it.isVisible = false
            content.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        // The rail with the tools stays beside the cards.
        val rail = binding.toolRow.parent as? ScrollView
        (page.layoutParams as FrameLayout.LayoutParams).marginEnd = rail?.let { it.width + dp(13) } ?: 0
        aiLight.to(if (open) 1f else 0f)
        page.isVisible = open
        // The picture keeps its place under the cards, so nothing has to be laid out or decoded again.
        for (view in listOf(binding.previewContainer, binding.controls)) {
            view.visibility = if (open) View.INVISIBLE else View.VISIBLE
            if (!open) reveal(view)
        }
        if (!open) return
        page.enter()
        loadHints()
        refreshAiState()
    }

    fun refreshAiState() {
        val app = context.applicationContext
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            // Loading the runtime and reading the model folder stay off the main thread.
            val state = withContext(Dispatchers.IO) {
                fun missing(model: ImageAiModel) = ImageAiModels.missingBytes(app, model)
                AiStudioState(
                    ImageAiModels.is64Bit,
                    mapOf(
                        AiCard.CUTOUT to missing(ImageAiModel.autoCutout(ImageAiModels.ramBytes(app), true)),
                        AiCard.ERASE to missing(ImageAiModel.MI_GAN), AiCard.UPSCALE to missing(ImageAiModel.REAL_ESRGAN)
                    ),
                    ImageAiModels.downloadedBytes(app)
                )
            }
            aiState = state
            page?.show(state)
        }
    }

    private fun loadHints() {
        val picture = host.preview ?: return
        if (picture === hintsFor) return
        hintsFor = picture
        hintsJob?.cancel()
        hintsJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
            val hints = withContext(Dispatchers.Default) { AiHints.make(picture) }
            page?.showHints(hints)
        }
    }

    // Cards: a model that loads, a copy that is written, and what came of it. The picture stays in sight above them.

    private var workCard: StudioCard? = null
    private var doneCard: StudioCard? = null
    private var downloadCard: StudioCard? = null

    private fun openCard() = StudioCard(context).also {
        frame.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        it.enter()
        hideRestFromReader()
    }

    private fun closeCard(card: StudioCard?) {
        frame.removeView(card ?: return)
        hideRestFromReader()
    }

    private fun hideRestFromReader() {
        frame.findViewById<View>(R.id.studioRoot).importantForAccessibility =
            if (frame.children.any { it is StudioCard }) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    /** Back with a card on screen: one that only tells something closes, a running step stays. True when there was one. */
    fun onBack(): Boolean {
        val card = frame.children.lastOrNull { it is StudioCard } as? StudioCard ?: return false
        card.onDismiss?.invoke()
        return true
    }

    fun showWork(title: Int, progress: Float, onCancel: () -> Unit) {
        val card = workCard ?: openCard().also {
            workCard = it
            it.head(StudioTone.VIOLET, R.drawable.image_editor_ai_icon_24dp, context.getString(title))
        }
        card.progress(host.percent(progress), progress, onCancel)
    }

    fun hideWork() {
        closeCard(workCard)
        workCard = null
    }

    fun showDone(folder: String?, onOpen: () -> Unit, onClose: () -> Unit) {
        if (doneCard != null) return
        val close = {
            closeCard(doneCard)
            doneCard = null
            onClose()
        }
        doneCard = openCard().apply {
            head(StudioTone.GREEN, R.drawable.check_icon_white_24dp, context.getString(R.string.image_editor_exported))
            result(folder.orEmpty(), R.string.image_editor_cancel, close, R.string.image_editor_open) {
                onOpen()
                close()
            }
        }
    }

    fun showFailed(message: Int) {
        lateinit var card: StudioCard
        card = openCard().apply {
            head(StudioTone.RED, R.drawable.error_icon_white_24dp, context.getString(message))
            result("", android.R.string.ok, { closeCard(card) })
        }
    }

    fun downloadView(title: Int, onCancel: () -> Unit): ModelDownloadView = object : ModelDownloadView {
        private val stop = {
            close()
            onCancel()
        }

        init {
            closeCard(downloadCard)
            downloadCard = openCard().apply { head(StudioTone.BLUE, R.drawable.download_icon_white_24dp, context.getString(title)) }
        }

        override fun show(text: CharSequence, share: Float?) {
            downloadCard?.progress(text, share, stop)
        }

        override fun fail(text: CharSequence) {
            downloadCard?.head(StudioTone.RED, R.drawable.error_icon_white_24dp, context.getString(title))
            downloadCard?.result(text, android.R.string.ok, ::close)
        }

        override fun close() {
            closeCard(downloadCard)
            downloadCard = null
        }
    }

    /** The head of an AI step's panel: its orb, its name and what to do. */
    fun stepHead(icon: Int, title: Int, text: Int): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(8), 0, dp(8))
        val size = dp(46)
        addView(android.widget.ImageView(context).apply { setImageDrawable(orb(tone, icon)) }, LinearLayout.LayoutParams(size, size))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
                textSize = 16f
                setText(title)
            })
            addView(TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
                textSize = 12.5f
                setTextColor(0xD9FFFFFF.toInt())
                setText(text)
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
    }

    /** The buttons of a step: side by side while they fit, else one under the other. */
    fun buttonRow(): ChipGroup = ChipGroup(context).apply {
        chipSpacingHorizontal = dp(8)
        chipSpacingVertical = dp(5)
        setPadding(0, dp(5), 0, dp(5))
    }

    // Last, when everything it touches exists.
    init {
        frame.background = backdrop
        setUpBar()
        setUpPanel()
        setUpStage()
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout())
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout())
            frame.updatePadding(
                left = maxOf(top.left, bottom.left), top = top.top, right = maxOf(top.right, bottom.right),
                bottom = bottom.bottom + dp(8)
            )
            insets
        }
        ViewCompat.requestApplyInsets(frame)
    }

    private companion object {
        const val CORNER = 26f

        /** Tools that are worked with on the picture itself. */
        val TOUCHED = setOf(Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.AI)
    }
}
