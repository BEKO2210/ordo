/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageEditorFragmentBinding
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.editor.image.Adjustment
import me.zhanghai.android.files.editor.image.ImageEditorUiState
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ai.ImageAiModels
import me.zhanghai.android.files.editor.image.ai.ModelDownloadView
import me.zhanghai.android.files.editor.image.sidePanelHasRoom
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** The dock's order: what most pictures need first, the fine tools behind it. */
internal val STUDIO_TOOLS = listOf(
    Tool.AI, Tool.LIGHT, Tool.COLOR, Tool.LOOKS, Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.CURVES, Tool.HSL, Tool.GRADING,
    Tool.EFFECTS, Tool.DETAIL
)

/**
 * How the picture editor looks in the new design. The photo fills the screen; its tools lie on neutral bars around it: the
 * families in a dock, their options on the photo's lower edge over a fade, the value on one fine ruler. Beside a landscape
 * picture the same parts stand in one slim column with a rail of signs. One accent marks what is active.
 *
 * ImageEditorFragment stays the one place that knows the picture, the recipe and what a control does; this class dresses its
 * views, mirrors its menu in the buttons on the photo and owns what only the new design has: the dock, the options, the split
 * comparison, the AI studio and the light over a working picture.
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
        /** The untouched picture where it lies exactly on the edited one: nothing cropped, turned or flipped. */
        val comparable: Bitmap?
        fun valueOf(adjustment: Adjustment): Float
        fun textOf(adjustment: Adjustment, value: Float): String
        fun percent(share: Float): String
        fun resetAdjustment()
        fun showOriginal(original: Boolean)
        fun onAiCard(card: AiCard)
        fun onRemoveModels(bytes: Long)
        fun leave()
    }

    private val context = frame.context
    /** The one colour of the studio: what is active, and how far a value is set. */
    val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)

    private val content = frame.findViewById<FrameLayout>(R.id.studioContent)
    private val bar = frame.findViewById<LinearLayout>(R.id.studioBar)
    private val undo = frame.findViewById<ImageButton>(R.id.studioUndo)
    private val redo = frame.findViewById<ImageButton>(R.id.studioRedo)
    private val history = frame.findViewById<View>(R.id.studioHistory)
    private val export = frame.findViewById<ImageButton>(R.id.studioExport)
    private val save = frame.findViewById<TextView>(R.id.studioSave)
    private val row = frame.findViewById<LinearLayout>(R.id.studioRow)
    private val slot = frame.findViewById<FrameLayout>(R.id.studioSlot)
    private val compare = frame.findViewById<ImageButton>(R.id.studioCompare)
    private val panel get() = binding.controls as GlidePanelLayout
    private val dock get() = binding.toolScroll as StripScrollView
    private val choices get() = binding.choiceScroll as StripScrollView
    private val scan = ScanLightView(context, accent).apply { isVisible = false }

    private var tool = Tool.LIGHT
    private var options = emptyList<Pair<Adjustment, StudioOptionView>>()
    private var bandPills = emptyList<Chip>()
    private var insets = Insets.NONE

    /** The options lie on the photo; in a landscape window the panel has a place of its own. */
    private val onPhoto: Boolean
        get() = binding.workArea == null

    /** Rail and panel stand beside the photo: one slim column, whatever it holds goes from top to bottom. */
    private val inColumn: Boolean
        get() = binding.toolRow.parent is ScrollView

    /** The column's width; with the rail it takes at most 300 dp at the usual font size. */
    val columnWidth: Int
        get() = (dp(240) * context.resources.configuration.fontScale.coerceIn(1f, 1.3f)).roundToInt()

    /** Name and value stand over the scale: higher with a larger font. */
    val rulerHeight: Int
        get() = dp(40) + (24 * context.resources.configuration.fontScale * context.resources.displayMetrics.density).roundToInt()

    private val isLargeFont: Boolean
        get() = context.resources.configuration.fontScale > 1.3f

    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)

    // The buttons on the photo

    private fun setUpBar() {
        val close = frame.findViewById<ImageButton>(R.id.studioClose)
        for (view in listOf(close, compare)) view.foreground = view.background
        for (view in listOf(close, history, frame.findViewById(R.id.studioMoreGroup), compare)) {
            view.background = slim(context, overPicture(context, 21))
        }
        close.setOnClickListener { host.leave() }
        save.background = solidPill(context, LIGHT_PILL)
        save.setTextColor(ON_LIGHT)
        save.accessibilityDelegate = ButtonRole
        save.springOnTouch()
        for ((view, item) in listOf(undo to R.id.action_undo, redo to R.id.action_redo, export to R.id.action_export, save to R.id.action_save)) {
            view.setOnClickListener { binding.toolbar.menu.performIdentifierAction(item, 0) }
        }
        frame.findViewById<View>(R.id.studioMore).setOnClickListener(::showOverflow)
        bar.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft) bar.post { if (fragment.isAdded) fitBar() }
            if (bottom - top != oldBottom - oldTop) fitStage()
        }
        setUpCompare()
    }

    /** "Save" stays one whole word: what does not fit beside it waits in the overflow menu, export first. */
    private fun fitBar() {
        val saveWidth = save.paint.measureText(save.text.toString()).roundToInt() + save.paddingStart + save.paddingEnd + dp(10)
        val icon = dp(48)
        val room = bar.width - bar.paddingStart - bar.paddingEnd - saveWidth - 2 * icon
        val icons = room / icon
        undo.isVisible = icons >= 1
        redo.isVisible = icons >= 2
        historyFits = icons >= 1
        export.isVisible = icons >= 3
        showHistory()
    }

    private var historyFits = true

    /** Nobody undoes what he cannot see: the pair goes while the AI studio covers the picture. */
    private fun showHistory() {
        history.isVisible = historyFits && binding.previewContainer.visibility == View.VISIBLE
    }

    private fun showOverflow(anchor: View) {
        val source = binding.toolbar.menu
        val inBar = listOf(undo to R.id.action_undo, redo to R.id.action_redo, export to R.id.action_export)
            .filter { it.first.isShown }.map { it.second } + R.id.action_save + R.id.action_compare
        PopupMenu(context, anchor).apply {
            inflate(R.menu.image_editor)
            menu.forEach { item ->
                val original = source.findItem(item.itemId)
                item.isVisible = original.isVisible && item.itemId !in inBar
                item.isEnabled = original.isEnabled
                if (original.isCheckable) item.isChecked = original.isChecked
            }
            // The models are seldom removed: not a button between the tools.
            val models = aiState?.downloaded ?: 0
            if (models > 0) menu.add(0, REMOVE_MODELS, 99, context.getString(
                R.string.image_editor_ai_remove_models, android.text.format.Formatter.formatShortFileSize(context, models)
            ))
            setOnMenuItemClickListener {
                if (it.itemId == REMOVE_MODELS) host.onRemoveModels(models) else source.performIdentifierAction(it.itemId, 0)
                true
            }
        }.show()
    }

    // Before and after

    private val split = SplitCompareView(context).apply { isVisible = false }

    /** Held, compare shows the original for as long as the finger stays; a tap puts both beside each other on the photo. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setUpCompare() {
        val hold = Runnable { host.showOriginal(true) }
        var held = false
        compare.setOnTouchListener { view, event ->
            if (!view.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    held = false
                    view.postDelayed(hold, HOLD_MILLIS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    view.removeCallbacks(hold)
                    held = event.eventTime - event.downTime >= HOLD_MILLIS
                    if (held) host.showOriginal(false) else if (event.actionMasked == MotionEvent.ACTION_UP) view.performClick()
                }
            }
            true
        }
        compare.setOnClickListener {
            val original = host.comparable
            when {
                split.isVisible -> endSplit()
                // A cropped or turned picture has no place where both would match: then the whole original shows.
                original == null -> host.showOriginal(!host.showingOriginal)
                else -> {
                    split.original = original
                    split.isVisible = true
                    reveal(split)
                    showCompared()
                }
            }
        }
    }

    private fun endSplit() {
        if (!split.isVisible) return
        split.isVisible = false
        split.original = null
        showCompared()
    }

    fun showCompared() {
        if (host.showingOriginal) endSplit()
        val on = host.showingOriginal || split.isVisible
        ImageViewCompat.setImageTintList(compare, if (on) ColorStateList.valueOf(ON_LIGHT)
            else AppCompatResources.getColorStateList(context, R.color.image_editor_studio_icon))
        compare.background = slim(context, if (on) pane(context, 21, LIGHT_PILL) else overPicture(context, 21))
        val state = context.getString(if (on) R.string.image_editor_original else R.string.image_editor_edited)
        ViewCompat.setStateDescription(compare, state)
        binding.preview.contentDescription = state
    }

    // The dock and the rail

    fun buildDock(onTool: (Tool) -> Unit) {
        val named = !inColumn
        STUDIO_TOOLS.forEach { tool ->
            binding.toolRow.addView(StudioToolView(context, context.getString(tool.label), context.sign(tool.outline), accent, named).apply {
                tag = tool
                setOnClickListener { onTool(tool) }
            }, LinearLayout.LayoutParams(if (named) WRAP_CONTENT else MATCH_PARENT, WRAP_CONTENT))
        }
        dock.leastCell = binding.toolRow.children.maxOf { (it as StudioToolView).leastWidth }
    }

    /** The rail of signs beside the column. */
    fun rail(view: ScrollView) {
        view.setBackgroundColor(BAR)
        view.isVerticalFadingEdgeEnabled = true
        view.setFadingEdgeLength(dp(16))
        view.clipToPadding = false
        view.layoutParams = LinearLayout.LayoutParams(dp(56), MATCH_PARENT)
        binding.toolRow.setPadding(0, 0, 0, 0)
        view.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) view.post { fitRail() }
        }
        applyInsets()
    }

    /** A whole number of tools fills the rail, so none is cut at rest. */
    fun fitRail() {
        val row = binding.toolRow
        val rail = row.parent as? ScrollView ?: return
        val room = rail.height - rail.paddingTop - rail.paddingBottom
        if (room <= 0) return
        val item = room / (room / dp(56)).coerceIn(1, row.childCount)
        row.children.forEach { it.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, minOf(item, dp(72))) }
    }

    private fun bringIntoView(item: View) {
        val rail = binding.toolRow.parent as? ScrollView ?: return dock.centre(item)
        // To a whole item, as at rest.
        val y = if (item.height == 0) 0 else (item.top - (rail.height - item.height) / 2).coerceAtLeast(0) / item.height * item.height
        if (Motion.any) rail.smoothScrollTo(0, y) else rail.scrollTo(0, y)
    }

    // The panel

    /** Runs [change], which fills the panel for [tool], and brings the new controls in. */
    fun showTool(tool: Tool, change: () -> Unit) {
        this.tool = tool
        options = emptyList()
        bandPills = emptyList()
        endSplit()
        panel.crossFade {
            binding.ruler.accent = accent
            slot(null)
            // Above the overlays, which the fragment adds after them.
            listOf(split, compare).forEach { it.bringToFront() }
            binding.ruler.colours = null
            choices.leastCell = 0
            choiceList?.updateLayoutParams<LinearLayout.LayoutParams> { height = WRAP_CONTENT; weight = 0f }
            binding.choiceRow.background = null
            // Rows of pictures and options run to the edge of the screen; everything else keeps the margin.
            val side = if (inColumn) dp(8) else if (tool in STRIPS) 0 else dp(16)
            binding.specialControl.updatePadding(left = side, right = side)
            (binding.specialControl.layoutParams as LinearLayout.LayoutParams).weight = 0f
            change()
        }
        showAiStudio(tool == Tool.AI)
        val chosen = binding.toolRow.children.firstOrNull { it.tag == tool } ?: return
        chosen.post { bringIntoView(chosen) }
    }

    /** The first line of the panel: what the finger does on the picture, or what is done with it. */
    fun slot(view: View?) {
        slot.removeAllViews()
        compare.isVisible = true
        row.isVisible = view != null
        view?.let { slot.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL)) }
    }

    /** A short name for the [slot]. */
    fun heading(text: Int): View = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
        textSize = 15f
        gravity = Gravity.CENTER
        setText(text)
    }

    /** A sentence for the [slot]: what the finger does on the picture. */
    fun hint(text: Int): View = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        // The picture must stay large enough to work on, whatever the font size.
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f * minOf(context.resources.configuration.fontScale, 1.4f))
        setTextColor(0xFFFFFFFF.toInt())
        setText(text)
    }

    /** The adjustments of a tool as options in [group]. A second tap right after the first puts one back to its start. */
    fun showDials(group: ChipGroup, items: List<Adjustment>, onSelect: (Int) -> Unit) {
        group.setPadding(0, 0, 0, 0)
        group.background = null
        group.chipSpacingHorizontal = 0
        group.chipSpacingVertical = 0
        options = items.mapIndexed { index, adjustment ->
            var lastTap = 0L
            val option = StudioOptionView(
                context, context.getString(adjustment.label), context.sign(adjustment.outline), accent, ring = true, inList = inColumn
            )
            option.setOnClickListener {
                val now = android.os.SystemClock.uptimeMillis()
                if (option.isSelected && now - lastTap <= ViewConfiguration.getDoubleTapTimeout()) {
                    lastTap = 0L
                    host.resetAdjustment()
                    return@setOnClickListener
                }
                lastTap = now
                select(index)
                onSelect(index)
            }
            ViewCompat.addAccessibilityAction(option, context.getString(R.string.image_editor_reset_value)) { _, _ ->
                if (!option.isSelected) { select(index); onSelect(index) }
                host.resetAdjustment()
                true
            }
            group.addView(option, ChipGroup.LayoutParams(if (inColumn) MATCH_PARENT else WRAP_CONTENT, WRAP_CONTENT))
            adjustment to option
        }
        select(0)
        refreshValues()
        if (inColumn) {
            addAuto(group)
            if (group === binding.choiceRow) choiceList?.updateLayoutParams<LinearLayout.LayoutParams> { height = 0; weight = 1f }
            return
        }
        addAuto(group)
        val cell = sameSize(group.children.filterIsInstance<StudioOptionView>().toList())
        // An own strip takes the group a moment later.
        if (group === binding.choiceRow) choices.leastCell = cell else group.post { group.strip?.leastCell = cell }
    }

    /** The light can correct itself: that is its first option. */
    private fun addAuto(group: ChipGroup) {
        if (tool != Tool.LIGHT) return
        val auto = StudioOptionView(
            context, context.getString(R.string.image_editor_auto), context.sign(R.drawable.studio_auto_icon_24dp), accent, inList = inColumn
        )
        auto.setOnClickListener { binding.autoButton.performClick() }
        group.addView(auto, 0, ChipGroup.LayoutParams(if (inColumn) MATCH_PARENT else WRAP_CONTENT, WRAP_CONTENT))
    }

    private fun sameSize(views: List<StudioOptionView>): Int {
        val cell = views.maxOf { it.leastWidth }
        val lines = views.maxOf { it.linesAt(cell) }
        views.forEach {
            it.lines = lines
            it.layoutParams?.width = cell
        }
        return cell
    }

    private fun select(index: Int) = options.forEachIndexed { position, (_, option) ->
        option.isSelected = position == index
        if (position != index) return@forEachIndexed
        option.strip?.centre(option)
            ?: option.post { option.requestRectangleOnScreen(android.graphics.Rect(0, 0, option.width, option.height), !Motion.any) }
    }

    fun refreshValues() {
        options.forEach { (adjustment, option) ->
            val value = host.valueOf(adjustment)
            option.show(
                dialShare(adjustment.minimum, adjustment.maximum, adjustment.neutral, value), host.textOf(adjustment, value)
            )
        }
        binding.rulerRow.alpha = if (binding.ruler.isEnabled) 1f else .38f
    }

    /** One of several shapes, kinds or ways to choose: signs with their names in a row, or in lines of three in the column. */
    fun choices(names: List<String>, icons: List<Drawable>, chosen: Int = -1, onSelect: (Int) -> Unit): View {
        val views = names.mapIndexed { index, name -> StudioOptionView(context, name, icons[index], accent, choice = chosen >= 0) }
        views.forEachIndexed { index, view ->
            view.isSelected = index == chosen
            view.setOnClickListener {
                if (chosen >= 0) views.forEach { it.isSelected = it === view }
                view.strip?.centre(view)
                onSelect(index)
            }
        }
        if (!inColumn) {
            val row = LinearLayout(context)
            views.forEach { row.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)) }
            return strip(row, 8).apply {
                leastCell = sameSize(views)
                views.getOrNull(chosen)?.let(::centre)
            }
        }
        val across = ((columnWidth - 2 * dp(8)) / views.maxOf { it.leastWidth }).coerceIn(1, 3)
        sameSize(views)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            views.chunked(across).forEach { line ->
                addView(LinearLayout(context).apply {
                    line.forEach { addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) }
                    repeat(across - line.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
                })
            }
        }
    }

    fun strip(row: View, margin: Int = 0) = StripScrollView(context).apply {
        setPadding(dp(margin), 0, dp(margin), 0)
        addView(row, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    /** One of a few joined pills. */
    fun pill(chip: Chip, icon: Drawable?) = chip.apply {
        val checked = intArrayOf(android.R.attr.state_checked)
        chipBackgroundColor = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(CHOSEN, RAISED))
        chipStrokeWidth = 0f
        chipMinHeight = context.dpToDimension(36)
        chipCornerRadius = context.dpToDimension(18)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        setTextColor(0xFFFFFFFF.toInt())
        isCheckedIconVisible = false
        chipIcon = icon
        chipIconTint = null
        chipIconSize = context.dpToDimension(14)
        iconStartPadding = context.dpToDimension(6)
        isChipIconVisible = icon != null
    }

    /** Pills that belong together lie on one ground. Where it is too narrow only the chosen one says its name. */
    fun segment(group: ChipGroup) {
        group.background = slim(context, pane(context, 22))
        group.chipSpacingHorizontal = 0
        group.setPadding(dp(4), 0, dp(4), 0)
        group.setOnCheckedStateChangeListener(null)
        if (!inColumn && !isLargeFont) return
        val chips = group.children.filterIsInstance<Chip>().toList()
        chips.forEach {
            it.contentDescription = it.text
            TooltipCompat.setTooltipText(it, it.text)
        }
        val name = { chips.forEach { it.text = if (it.isChecked) it.contentDescription else null } }
        name()
        group.setOnCheckedStateChangeListener { _, _ -> name() }
    }

    /** A plain dot in a colour that the choice is about. */
    fun dot(colour: Int): Drawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(colour) }

    /** The three bands of grading carry the tint they have. */
    fun showBands(group: ChipGroup) {
        bandPills = group.children.filterIsInstance<Chip>().toList()
    }

    fun tintBand(band: Int, hue: Float, amount: Float) {
        val pill = bandPills.getOrNull(band) ?: return
        val colour = android.graphics.Color.HSVToColor(floatArrayOf(hue, .75f, 1f))
        pill.isChipIconVisible = true
        pill.chipIcon = dot(androidx.core.graphics.ColorUtils.blendARGB(QUIET, colour, (amount * 2f).coerceIn(0f, 1f)))
    }

    /** Buttons beside each other, each on its own ground. */
    fun line(vararg buttons: View) = LinearLayout(context).apply { buttons.forEach { addView(it) } }

    /** Several buttons as one group. */
    fun cluster(vararg buttons: View) = LinearLayout(context).apply {
        background = slim(context, pane(context, 21))
        gravity = Gravity.CENTER_VERTICAL
        buttons.forEach { addView(it) }
    }

    /** An icon button that says its name. */
    fun named(button: MaterialButton, name: Int, icon: Int): MaterialButton = button.apply {
        setIconResource(icon)
        iconTint = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        setText(name)
        backgroundTintList = null
        background = slim(context, pane(context, 19), y = 5)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        setTextColor(0xFFFFFFFF.toInt())
        isAllCaps = false
        maxLines = 1
        iconSize = dp(18)
        iconPadding = dp(6)
        minHeight = dp(48)
        // Two of them fit into the column, without their signs.
        if (inColumn) setIcon(null)
        val side = dp(if (inColumn) 8 else 13)
        setPadding(side, 0, side, 0)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginEnd = dp(if (inColumn) 4 else 8) }
    }

    /** The curve on its ground; under it the channels between a button that shows what is clipped and one that straightens. */
    fun curve(view: View, channels: ChipGroup, onReset: () -> Unit, clipping: View): View = LinearLayout(context).apply {
        val ownLine = inColumn || isLargeFont
        orientation = LinearLayout.VERTICAL
        addView(FrameLayout(context).apply {
            background = pane(context, 12, if (inColumn) RAISED else BAR)
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (ownLine) addView(channels, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(6)
        })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(roundButton(R.drawable.studio_clipping_icon_24dp, R.string.image_editor_show_clipping, false) { clipping.performClick() },
                LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(FrameLayout(context).apply {
                if (!ownLine) addView(channels, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(roundButton(R.drawable.studio_reset_icon_24dp, R.string.image_editor_reset_value) { onReset() },
                LinearLayout.LayoutParams(dp(48), dp(48)))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    /** The theme colours the fragment asks for, in the studio's greys. */
    fun colour(attribute: Int): Int? = when (attribute) {
        androidx.appcompat.R.attr.colorPrimary -> accent
        MaterialR.attr.colorSecondaryContainer -> CHOSEN
        MaterialR.attr.colorOnSecondaryContainer -> 0xFFFFFFFF.toInt()
        MaterialR.attr.colorSurfaceContainerHigh -> RAISED
        MaterialR.attr.colorOnSurfaceVariant -> 0xFFFFFFFF.toInt()
        MaterialR.attr.colorOutline, MaterialR.attr.colorOutlineVariant -> 0x33FFFFFF
        else -> null
    }

    // Looks

    /** Saving and importing a look: what is done with looks, apart from the looks themselves. */
    fun lookButtons(save: MaterialButton, import: MaterialButton): View = LinearLayout(context).apply {
        for ((button, name, icon) in listOf(
            Triple(save, R.string.image_editor_save_look, R.drawable.studio_save_look_icon_24dp),
            Triple(import, R.string.image_editor_import_lut, R.drawable.audio_add_icon_24dp)
        )) addView(named(button, name, icon))
    }

    /** The looks under their two buttons, all of one size; a whole number of them fills the row. */
    fun looksStrip(row: LinearLayout, buttons: View): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(strip(buttons, 13).apply { centred = false }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(strip(row, 14).apply {
            id = R.id.looksScroll
            leastCell = row.children.filterIsInstance<LookCardView>().maxOf { it.leastWidth }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
    }

    /** All looks in two columns. */
    fun looksColumn(row: ViewGroup, buttons: View): View {
        (row as? ChipGroup)?.apply {
            chipSpacingVertical = 0
            chipSpacingHorizontal = 0
        }
        row.children.forEach { it.layoutParams.width = (columnWidth - 2 * dp(8)) / 2 }
        val scroll = filling(row).apply { id = R.id.looksScroll }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(strip(buttons).apply { centred = false }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(4) })
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
    }

    // The column

    private var choiceList: ScrollView? = null

    /** The options of a tool one below the other. */
    fun choiceList(row: View): View = (choiceList ?: verticalScroll().also { choiceList = it }).apply {
        addView(row, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun dropChoiceList() {
        choiceList?.let { (it.parent as? ViewGroup)?.removeView(it) }
    }

    private fun verticalScroll() = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(16))
    }

    /** [view] scrolls in what the title and the ruler leave free of the column. */
    fun filling(view: View): View {
        (binding.specialControl.layoutParams as LinearLayout.LayoutParams).apply { height = 0; weight = 1f }
        return verticalScroll().apply { addView(view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    /** In the column the ruler has the whole width and its two buttons under it. */
    fun stackRuler() {
        binding.rulerRow.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
            addView(binding.ruler, LinearLayout.LayoutParams(MATCH_PARENT, rulerHeight).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            })
            addView(LinearLayout(context).apply {
                for (button in listOf(binding.minus, binding.plus)) addView(button, LinearLayout.LayoutParams(0, dp(48), 1f))
            })
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
                height = WRAP_CONTENT
                weight = 0f
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        }
    }

    // The stage

    private val picture = RectF()

    private fun setUpStage() {
        for (view in listOf(scan, split)) binding.previewContainer.addView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val fade = PanelFadeDrawable()
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (onPhoto) fade.place(panel.paddingTop, if (binding.rulerRow.isVisible) binding.rulerRow.top else panel.paddingTop)
            fitStage()
        }
        if (onPhoto) panel.background = fade
    }

    /**
     * How much of the screen the whole photo gets. It runs under the buttons and the options, which lie on it; a tool that
     * works on the picture itself gets all of it in sight.
     */
    private fun fitStage() {
        val touched = tool in TOUCHED
        val top = if (touched) binding.appBar.height else 0
        val bottom = when {
            !onPhoto -> 0
            touched || !binding.rulerRow.isVisible -> panel.height - panel.paddingTop
            else -> panel.height - binding.rulerRow.top
        }.coerceAtLeast(0)
        val preview = binding.preview
        // The crop's handles keep clear of the screen's edges, where a swipe goes back.
        val side = if (tool == Tool.CROP) dp(20) else 0
        if (preview.paddingTop == top && preview.paddingBottom == bottom && preview.paddingLeft == side) return floatButtons()
        preview.setPadding(side, top, side, bottom)
    }

    /** Where the picture lies now. */
    fun placePicture(bounds: RectF) {
        picture.set(bounds)
        scan.imageBounds = bounds
        split.imageBounds = bounds
        split.labelTop = binding.appBar.height
        floatButtons()
    }

    /** Compare sits on the photo's corner; between the handles while cropping. */
    private fun floatButtons() {
        val stage = binding.previewContainer
        if (picture.isEmpty || stage.width == 0) return
        val gap = dp(12)
        val size = dp(48)
        val floor = (if (onPhoto) panel.top + panel.paddingTop else stage.height).toFloat()
        compare.translationX = if (tool == Tool.CROP) picture.centerX() - size / 2 else minOf(picture.right, stage.width.toFloat()) - gap - size
        val lowest = minOf(picture.bottom, floor) - gap - size
        compare.translationY = lowest.coerceAtLeast(maxOf(picture.top, binding.appBar.height.toFloat()))
    }

    /** Something that lies over the picture comes in softly. */
    fun reveal(view: View) {
        if (!Motion.any) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(240).start()
    }

    private fun applyInsets() {
        val rail = binding.toolRow.parent as? ScrollView
        binding.appBar.setPadding(insets.left, insets.top, if (rail == null) insets.right else 0, 0)
        dock.setPadding(insets.left, 0, insets.right, insets.bottom)
        rail?.setPadding(0, insets.top + dp(4), insets.right, insets.bottom + dp(4))
        rail?.updateLayoutParams { width = dp(56) + insets.right }
        if (inColumn) panel.setPadding(0, insets.top + dp(8), 0, insets.bottom + dp(8))
        else panel.setPadding(insets.left, dp(if (onPhoto) 34 else 8), insets.right, dp(8))
        if (!onPhoto) panel.setBackgroundColor(if (inColumn) BAR else CANVAS)
        placeBar()
    }

    /** The buttons lie on the photo; the column beside it keeps its own edge. */
    private fun placeBar() {
        val beside = if (inColumn) columnWidth + dp(56) + insets.right else 0
        binding.appBar.updateLayoutParams<FrameLayout.LayoutParams> { marginEnd = beside }
    }

    // State

    fun render(state: ImageEditorUiState) {
        val menu = binding.toolbar.menu
        undo.isEnabled = menu.findItem(R.id.action_undo).isEnabled
        redo.isEnabled = menu.findItem(R.id.action_redo).isEnabled
        compare.isEnabled = menu.findItem(R.id.action_compare).isEnabled
        if (split.isVisible && (!compare.isEnabled || host.comparable == null)) endSplit()
        showCompared()
        scan.isVisible = state.aiBusy || state.exportProgress != null
        if (isAiStudioOpen && state.preview != null) loadHints()
        refreshValues()
    }

    // The AI studio

    private var page: AiStudioPage? = null
    private var aiState: AiStudioState? = null
    private var hintsFor: Bitmap? = null
    private var hintsJob: Job? = null

    val isAiStudioOpen: Boolean
        get() = page?.isVisible == true

    fun showAiStudio(open: Boolean) {
        if (open == isAiStudioOpen) return
        val page = page ?: AiStudioPage(context, host::onAiCard).also {
            page = it
            it.isVisible = false
            content.addView(it, content.indexOfChild(binding.appBar), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        // Beside a landscape picture the cards take the panel's place; on a phone they need the whole screen.
        val beside = inColumn
        page.updateLayoutParams<FrameLayout.LayoutParams> {
            width = if (beside) columnWidth else MATCH_PARENT
            gravity = Gravity.END
            marginEnd = if (beside) dp(56) + insets.right else 0
        }
        page.setBackgroundColor(if (beside) BAR else CANVAS)
        page.setPadding(0, if (beside) insets.top else binding.appBar.height, 0, if (beside) insets.bottom else 0)
        page.isVisible = open
        for (view in if (beside) listOf(binding.controls) else listOf(binding.previewContainer, binding.controls)) {
            // It keeps its place under the cards, so nothing has to be laid out or decoded again.
            view.visibility = if (open) View.INVISIBLE else View.VISIBLE
            if (!open) reveal(view)
        }
        showHistory()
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
                        AiCard.TAP to missing(ImageAiModel.MOBILE_SAM), AiCard.ERASE to missing(ImageAiModel.MI_GAN),
                        AiCard.UPSCALE to missing(ImageAiModel.REAL_ESRGAN)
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

    /** One clear action in the middle; what else belongs to the step stands as a round button on either side. */
    fun actions(start: View?, main: View, end: View?): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        setPadding(dp(if (inColumn) 0 else 13), dp(4), dp(if (inColumn) 0 else 13), dp(4))
        fun side(view: View?) = addView(view ?: View(context), LinearLayout.LayoutParams(dp(48), dp(48)))
        side(start)
        addView(main, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
        side(end)
    }

    /** One thing that is on or off, on a line of its own. */
    fun switch(text: Int, checked: Boolean, onChange: (Boolean) -> Unit): View =
        com.google.android.material.materialswitch.MaterialSwitch(context).apply {
            setText(text)
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
            setTextColor(0xFFFFFFFF.toInt())
            minHeight = dp(48)
            setPadding(dp(16), 0, dp(16), 0)
            isChecked = checked
            setOnCheckedChangeListener { _, now -> onChange(now) }
        }

    fun mainButton(text: Int, onClick: () -> Unit): MaterialButton = MaterialButton(context).apply {
        setText(text)
        isAllCaps = false
        backgroundTintList = null
        background = solidPill(context, accent)
        typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0x80FFFFFF.toInt(), onTile(accent))
        ))
        minHeight = dp(48)
        insetTop = 0
        insetBottom = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { onClick() }
        springOnTouch()
    }

    /** A round button that says its name to the reader and on a long press; [checked] makes it one that is on or off. */
    fun roundButton(icon: Int, text: Int, checked: Boolean? = null, onClick: (Boolean) -> Unit): View =
        object : androidx.appcompat.widget.AppCompatImageButton(context), android.widget.Checkable {
            private var on = checked == true

            init {
                setImageDrawable(context.sign(icon))
                scaleType = ScaleType.FIT_CENTER
                val inside = dp(13)
                setPadding(inside, inside, inside, inside)
                contentDescription = context.getString(text)
                TooltipCompat.setTooltipText(this, contentDescription)
                setOnClickListener {
                    if (checked != null) toggle()
                    onClick(on)
                }
                show()
            }

            private fun show() {
                background = slim(context, pane(context, 22, if (on) LIGHT_PILL else RAISED), 2, 2)
                imageTintList = ColorStateList.valueOf(if (on) ON_LIGHT else 0xFFFFFFFF.toInt())
            }

            override fun isChecked() = on
            override fun toggle() = setChecked(!on)
            override fun setChecked(checked: Boolean) {
                on = checked
                show()
            }

            override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(info)
                info.isCheckable = checked != null
                info.isChecked = on
            }
        }

    /** No runtime for the models on this device: why, and the way back; there is nothing to compare. */
    fun unsupportedStep(onBack: () -> Unit): View {
        slot(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply { setImageDrawable(context.sign(R.drawable.studio_info_icon_24dp).apply { setTint(0xFFFFFFFF.toInt()) }) },
                LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(hint(R.string.image_editor_ai_unsupported), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        })
        compare.isVisible = false
        return actions(null, mainButton(R.string.image_editor_ai_studio, onBack), null)
    }

    // Cards: a model that loads, a copy that is written, and what came of it. The picture stays in sight above them.

    private var workCard: StudioCard? = null
    private var doneCard: StudioCard? = null
    private var downloadCard: StudioCard? = null

    private fun openCard() = StudioCard(context, accent).also {
        val side = dp(13)
        it.setPadding(side + insets.left, side, side + insets.right, side + insets.bottom)
        frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        it.enter()
        hideRest()
    }

    private fun closeCard(card: StudioCard?) {
        frame.removeView(card ?: return)
        hideRest()
    }

    private fun hideRest() {
        val hasCard = frame.children.any { it is StudioCard }
        frame.findViewById<View>(R.id.studioRoot).importantForAccessibility =
            if (hasCard) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        // The card stands where panel and dock are; nothing of them peeps out around it.
        if (inColumn) return
        if (!isAiStudioOpen) binding.controls.visibility = if (hasCard) View.INVISIBLE else View.VISIBLE
        dock.visibility = if (hasCard) View.INVISIBLE else View.VISIBLE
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
            it.head(R.drawable.studio_ai_icon_24dp, context.getString(title))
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
            head(R.drawable.studio_check_icon_24dp, context.getString(R.string.image_editor_exported), StudioTone.GREEN.tone().light)
            result(folder.orEmpty(), R.string.image_editor_cancel, close, R.string.image_editor_open) {
                onOpen()
                close()
            }
        }
    }

    fun showFailed(message: Int) {
        lateinit var card: StudioCard
        card = openCard().apply {
            head(R.drawable.studio_clipping_icon_24dp, context.getString(message), StudioTone.RED.tone().light)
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
            downloadCard = openCard().apply { head(R.drawable.studio_download_icon_24dp, context.getString(title)) }
        }

        override fun show(text: CharSequence, share: Float?) {
            downloadCard?.progress(text, share, stop)
        }

        override fun fail(text: CharSequence) {
            downloadCard?.head(R.drawable.studio_clipping_icon_24dp, context.getString(title), StudioTone.RED.tone().light)
            downloadCard?.result(text, android.R.string.ok, ::close)
        }

        override fun close() {
            closeCard(downloadCard)
            downloadCard = null
        }
    }

    // Last, when everything it touches exists.
    init {
        frame.setBackgroundColor(CANVAS)
        dock.setBackgroundColor(BAR)
        binding.rulerRow.layoutParams.height = rulerHeight
        ViewCompat.addAccessibilityAction(binding.ruler, context.getString(R.string.image_editor_reset_value)) { _, _ ->
            host.resetAdjustment()
            true
        }
        setUpBar()
        setUpStage()
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, windowInsets ->
            insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            applyInsets()
            windowInsets
        }
        ViewCompat.requestApplyInsets(frame)
    }

    private companion object {
        /** A press this long is a look at the original, a shorter one a tap. */
        const val HOLD_MILLIS = 220L
        const val REMOVE_MODELS = 100

        /** Tools that are worked with on the picture itself. */
        val TOUCHED = setOf(Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.AI)
        val STRIPS = setOf(Tool.LOOKS, Tool.LOCAL, Tool.CROP, Tool.AI)
    }
}
