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
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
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
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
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
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.clipToRoundRect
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
        fun onRemoveModels(bytes: Long)
        fun leave()
    }

    private val context = frame.context
    private val content = frame.findViewById<FrameLayout>(R.id.studioContent)
    private val bar = frame.findViewById<LinearLayout>(R.id.studioBar)
    private val undo = frame.findViewById<ImageButton>(R.id.studioUndo)
    private val redo = frame.findViewById<ImageButton>(R.id.studioRedo)
    private val history = frame.findViewById<View>(R.id.studioHistory)
    private val export = frame.findViewById<ImageButton>(R.id.studioExport)
    private val save = frame.findViewById<TextView>(R.id.studioSave)
    private val tools = frame.findViewById<LinearLayout>(R.id.studioTools)
    private val row = frame.findViewById<LinearLayout>(R.id.studioRow)
    private val slot = frame.findViewById<FrameLayout>(R.id.studioSlot)
    private val compare = frame.findViewById<ImageButton>(R.id.studioCompare)
    private val panel get() = binding.controls as GlidePanelLayout
    private val dock get() = binding.toolScroll as StripScrollView
    private val choices get() = binding.choiceScroll as StripScrollView
    private val scan = ScanLightView(context).apply { isVisible = false }

    private var tone = StudioTone.GOLD.tone()
    private var dials = emptyList<Pair<Adjustment, StudioDialView>>()
    private var bandPills = emptyList<Chip>()

    /** Tool rail and panel stand beside the picture: one slim column, whatever it holds goes from top to bottom. */
    private val inColumn: Boolean
        get() = binding.toolRow.parent is ScrollView

    /** The column's width; with the rail it takes at most 300 dp at the usual font size. */
    val columnWidth: Int
        get() = (dp(208) * context.resources.configuration.fontScale.coerceIn(1f, 1.3f)).roundToInt()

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
        save.background = solidPill(context, LIGHT_PILL)
        save.setTextColor(ON_LIGHT)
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
            .filter { it.first.isShown || it.first === export && it.first.isVisible }.map { it.second } + R.id.action_save + R.id.action_compare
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
        glass(binding.rulerRow, 26)
        binding.rulerRow.layoutParams.height = rulerHeight
        ViewCompat.addAccessibilityAction(binding.ruler, context.getString(R.string.image_editor_reset_value)) { _, _ ->
            host.resetAdjustment()
            true
        }
        glass(dock, 26)
        dock.clipToRoundRect(context.dpToDimension(26))
        binding.autoButton.background = darkGlass(context, 24)
        binding.autoButton.iconTint = ColorStateList.valueOf(StudioTone.GOLD.tone().light)
        compare.foreground = compare.background
        compare.background = darkGlass(context, 24)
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

    /** The name and the value stand over the scale: higher with a larger font. */
    val rulerHeight: Int
        get() = dp(46) + (34 * context.resources.configuration.fontScale * context.resources.displayMetrics.density).roundToInt()

    fun buildDock(onTool: (Tool) -> Unit) {
        STUDIO_TOOLS.forEach { tool ->
            val icon = AppCompatResources.getDrawable(context, tool.icon)!!
            binding.toolRow.addView(StudioToolView(context, context.getString(tool.label), icon, tool.studioTone.tone()).apply {
                tag = tool
                setOnClickListener { onTool(tool) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dock.leastCell = binding.toolRow.children.maxOf { (it as StudioToolView).leastWidth }
    }

    /** Runs [change], which fills the panel for [tool], and brings the new controls in. */
    fun showTool(tool: Tool, change: () -> Unit) {
        tone = tool.studioTone.tone()
        dials = emptyList()
        bandPills = emptyList()
        panel.crossFade {
            binding.ruler.tone = tone
            placeCompare(onPicture = tool !in TOUCHED)
            choices.leastCell = 0
            choiceList?.updateLayoutParams<LinearLayout.LayoutParams> { height = ViewGroup.LayoutParams.WRAP_CONTENT; weight = 0f }
            binding.choiceRow.background = null
            // Rows of cards and dials run to the edge of the screen; everything else keeps the margin.
            val side = if (inColumn) dp(8) else if (tool == Tool.LOOKS || tool == Tool.LOCAL || tool == Tool.CROP) 0 else dp(13)
            binding.specialControl.updatePadding(left = side, right = side)
            (binding.specialControl.layoutParams as LinearLayout.LayoutParams).weight = 0f
            change()
        }
        showAiStudio(tool == Tool.AI)
        val chosen = binding.toolRow.children.firstOrNull { it.tag == tool } ?: return
        chosen.post { bringIntoView(chosen) }
    }

    /** What a tool shows beside the compare button in the panel's first row. */
    fun slot(view: View?) {
        slot.removeAllViews()
        compare.isVisible = true
        row.isVisible = view != null || compare.parent === row
        view?.let { slot.addView(it, FrameLayout.LayoutParams(
            if (view.background == null) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
        )) }
    }

    /** A sentence for the [slot]: what the finger does on the picture. */
    fun hint(text: Int): View = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        // The picture must stay large enough to work on, whatever the font size.
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f * minOf(context.resources.configuration.fontScale, 1.4f))
        setTextColor(0xD9FFFFFF.toInt())
        setText(text)
    }

    /**
     * Compare sits on the picture's corner. A tool that works on the picture itself (crop frame, brush, masks) gets it free of
     * buttons: there compare stands in the panel, or in the bar where the panel is a slim column.
     */
    private fun placeCompare(onPicture: Boolean) {
        val parent = if (onPicture) binding.previewContainer else if (inColumn) bar else row
        if (compare.parent !== parent) {
            (compare.parent as ViewGroup).removeView(compare)
            compare.translationX = 0f
            compare.translationY = 0f
            if (onPicture) binding.previewContainer.addView(compare, FrameLayout.LayoutParams(dp(48), dp(48)))
            else parent.addView(compare, if (parent === bar) bar.indexOfChild(history) + 1 else -1,
                LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        }
        slot(null)
        // Above the overlays, which are added after them.
        if (onPicture) tools.bringToFront()
        floatButtons()
    }

    /** Histogram and Auto stand under the picture where it leaves room, else on its lower edge like compare. */
    private fun floatButtons() {
        val stage = binding.previewContainer
        if (picture.isEmpty || stage.width == 0) return
        val gap = dp(8)
        val size = dp(48)
        val seen = RectF(picture)
        if (!seen.intersect(binding.preview.left.toFloat(), binding.preview.top.toFloat(), binding.preview.right.toFloat(), binding.preview.bottom.toFloat())) return
        val below = stage.height - seen.bottom >= size + 2 * gap
        tools.translationY = if (below) 0f else seen.bottom - gap - stage.height
        tools.translationX = if (below) dp(13).toFloat() else seen.left + gap
        if (compare.parent !== stage) return
        compare.translationX = seen.right - gap - size
        val covers = !below && tools.width > 0 && tools.isVisible && tools.translationX + tools.width + gap > compare.translationX
        compare.translationY = maxOf(seen.top, seen.bottom - gap - size - if (covers) size + gap else 0)
    }

    private fun bringIntoView(item: View) {
        val rail = binding.toolRow.parent as? ScrollView ?: return dock.centre(item)
        val y = item.top - (rail.height - item.height) / 2
        if (Motion.any) rail.smoothScrollTo(0, y) else rail.scrollTo(0, y)
    }

    /** The adjustments of a tool as dials in [group]. A second tap right after the first puts one back to its start. */
    fun showDials(group: ChipGroup, items: List<Adjustment>, onSelect: (Int) -> Unit) {
        group.setPadding(0, 0, 0, 0)
        group.chipSpacingHorizontal = 0
        group.chipSpacingVertical = 0
        group.background = null
        dials = items.mapIndexed { index, adjustment ->
            var lastTap = 0L
            val dial = StudioDialView(context, context.getString(adjustment.label), tone, inColumn)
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
        select(0)
        refreshValues()
        val views = dials.map { it.second }
        if (inColumn) {
            views.forEach { it.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT }
            if (group === binding.choiceRow) choiceList?.updateLayoutParams<LinearLayout.LayoutParams> { height = 0; weight = 1f }
            return
        }
        val cell = views.maxOf { it.leastWidth }
        val lines = views.maxOf { it.linesAt(cell) }
        views.forEach {
            it.lines = lines
            it.layoutParams.width = cell
        }
        // An own strip takes the group a moment later.
        if (group === binding.choiceRow) choices.leastCell = cell else group.post { group.strip?.leastCell = cell }
    }

    private fun select(index: Int) = dials.forEachIndexed { position, (_, dial) ->
        dial.isSelected = position == index
        if (position != index) return@forEachIndexed
        dial.strip?.centre(dial) ?: dial.post { dial.requestRectangleOnScreen(android.graphics.Rect(0, 0, dial.width, dial.height), !Motion.any) }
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
        chipBackgroundColor = colours(ColorUtils.setAlphaComponent(tone.deep, 0xFF), SEGMENT)
        // In one glass with its neighbours, see [segment].
        chipStrokeWidth = 0f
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

    /** A segment that is not chosen shows only its sign, so that all have room; it still says its name. */
    fun shorten(group: ChipGroup) {
        val chips = group.children.filterIsInstance<Chip>().toList()
        chips.forEach {
            it.contentDescription = it.text
            androidx.appcompat.widget.TooltipCompat.setTooltipText(it, it.text)
        }
        val name = { chips.forEach { it.text = if (it.isChecked) it.contentDescription else null } }
        name()
        group.setOnCheckedStateChangeListener { _, _ -> name() }
    }

    /** Pills that belong together lie in one pane of glass. */
    fun segment(group: ChipGroup) {
        group.background = LayerDrawable(arrayOf(
            GradientDrawable().apply { cornerRadius = context.dpToDimension(24); setColor(SEGMENT) }, GlassDrawable(context, context.dpToDimension(24))
        ))
        group.chipSpacingHorizontal = 0
        group.setPadding(dp(4), 0, dp(4), 0)
        group.setOnCheckedStateChangeListener(null)
        if (inColumn) shorten(group)
    }

    /** The crop's shapes as a row of tiles, all in sight where the screen is wide enough. */
    fun tiles(names: List<String>, icons: List<Drawable>, onSelect: (Int) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = if (inColumn) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        glass(row, 21)
        row.setPadding(dp(4), dp(4), dp(4), dp(4))
        val tiles = names.mapIndexed { index, name -> StudioTileView(context, name, icons[index], tone) }
        tiles.forEachIndexed { index, tile ->
            tile.isChecked = index == 0
            tile.setOnClickListener {
                tiles.forEach { it.isChecked = it === tile }
                tile.strip?.centre(tile)
                onSelect(index)
            }
            if (!inColumn) row.addView(tile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        if (inColumn) {
            tiles.chunked(3).forEach { line ->
                row.addView(LinearLayout(context).apply {
                    line.forEach { addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
                })
            }
            return row
        }
        return strip(row, 13).apply { leastCell = tiles.maxOf { it.leastWidth } }
    }

    fun strip(row: View, margin: Int = 0) = StripScrollView(context).apply {
        setPadding(dp(margin), 0, dp(margin), 0)
        addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Several buttons as one group of glass. */
    fun cluster(vararg buttons: View) = LinearLayout(context).apply {
        glass(this, 24)
        gravity = Gravity.CENTER_VERTICAL
        if (inColumn && buttons.any { (it as? MaterialButton)?.text?.isNotEmpty() == true }) {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
        }
        buttons.forEach { addView(it) }
    }

    /** An icon button that says its name, for a [cluster]. */
    fun named(button: MaterialButton, name: Int): MaterialButton = button.apply {
        // Beside the picture on a phone there is no height for a second line; the button still says its name.
        if (inColumn && !sidePanelHasRoom(context.resources.configuration.screenHeightDp)) return@apply
        setText(name)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        setTextColor(0xFFFFFFFF.toInt())
        isAllCaps = false
        maxLines = 1
        iconSize = dp(20)
        iconPadding = dp(6)
        iconTint = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        minHeight = dp(48)
        setPadding(dp(13), 0, dp(13), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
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

    /** The curve in its pane of glass, with a button that puts the channel straight and one that shows what is clipped. */
    fun curve(view: View, onReset: () -> Unit, clipping: View): View = FrameLayout(context).apply {
        glass(this, 21)
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        addView(view, FrameLayout.LayoutParams(match, match))
        fun corner(icon: Int, text: Int, at: Int, action: () -> Unit) = addView(ImageButton(context).apply {
            background = InsetDrawable(darkGlass(context, 18), dp(6))
            setImageDrawable(AppCompatResources.getDrawable(context, icon))
            imageTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(15), dp(15), dp(15), dp(15))
            contentDescription = context.getString(text)
            setOnClickListener { action() }
        }, FrameLayout.LayoutParams(dp(48), dp(48), at).apply { setMargins(dp(20), dp(8), dp(8), dp(20)) })
        corner(R.drawable.reset_icon_white_24dp, R.string.image_editor_reset_value, Gravity.BOTTOM or Gravity.END, onReset)
        corner(R.drawable.error_icon_white_24dp, R.string.image_editor_show_clipping, Gravity.TOP or Gravity.START) { clipping.performClick() }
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
        button.background = solidPill(context, tone.deep)
        text(button)
        button.minWidth = dp(144)
    }

    fun quiet(switch: TextView) {
        TextViewCompat.setTextAppearance(switch, R.style.TextAppearance_Ordo_Studio_Value)
        switch.minHeight = dp(48)
        (switch as? com.google.android.material.materialswitch.MaterialSwitch)?.trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(tone.deep, SEGMENT)
        )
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
        glass(view, 26)
        view.clipToRoundRect(context.dpToDimension(26))
        view.isVerticalFadingEdgeEnabled = true
        view.setFadingEdgeLength(dp(34))
        view.clipToPadding = false
        view.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) view.post { fitRail() }
        }
        view.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            .apply { marginEnd = dp(13) }
    }

    /** A whole number of tools fills the rail, so none is cut at rest. */
    fun fitRail() {
        val row = binding.toolRow
        val rail = row.parent as? ScrollView ?: return
        val room = rail.height - row.paddingTop - row.paddingBottom
        if (room <= 0) return
        val item = room / (room / row.children.maxOf { (it as StudioToolView).leastHeight }).coerceIn(1, row.childCount)
        row.children.forEach { it.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, item) }
    }

    private var choiceList: ScrollView? = null

    /** The dials of a tool one below the other. */
    fun choiceList(row: View): View = (choiceList ?: verticalScroll().also { choiceList = it }).apply { addView(row) }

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
        return verticalScroll().apply { addView(view) }
    }

    /** All looks as a column of photos. */
    fun looksColumn(row: ViewGroup, buttons: View): View {
        row.children.filterIsInstance<LookCardView>().forEach {
            it.flat = true
            it.cell = columnWidth - 2 * dp(8)
        }
        (row as? ChipGroup)?.chipSpacingVertical = 0
        val scroll = filling(row).apply { id = R.id.looksScroll }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
                bottomMargin = dp(8)
            })
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    /** In the column the ruler has the whole width and its two buttons under it. */
    fun stackRuler() {
        binding.rulerRow.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), 0, dp(5), dp(5))
            addView(binding.ruler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rulerHeight).apply {
                marginStart = dp(8)
                marginEnd = dp(8)
            })
            addView(LinearLayout(context).apply {
                for (button in listOf(binding.minus, binding.plus)) addView(button, LinearLayout.LayoutParams(0, dp(48), 1f))
            })
            layoutParams = (layoutParams as LinearLayout.LayoutParams).apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
                marginStart = dp(8)
                marginEnd = dp(8)
            }
        }
    }

    /** The look cards beside their two buttons; a whole number of cards fills the row. */
    fun looksStrip(row: LinearLayout, buttons: View): View {
        val cards = row.children.filterIsInstance<LookCardView>().toList()
        row.gravity = Gravity.BOTTOM
        val strip = strip(row).apply {
            id = R.id.looksScroll
            val growth = dp(LookCardView.GROWTH)
            onViewport = { room ->
                val least = cards.maxOf { it.leastWidth }
                val shown = ((room - growth) / least).coerceIn(1, cards.size)
                val cell = ((room - growth) / shown).coerceIn(minOf(least, room - growth), least * 3 / 2)
                cards.forEach { it.cell = cell }
            }
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), 0, dp(8), 0)
            addView(buttons)
            addView(strip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        }
    }

    /** Saving and importing a look: what is done with looks, apart from the looks themselves. */
    fun lookButtons(save: View, import: View): View = LinearLayout(context).apply {
        orientation = if (inColumn) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        for ((index, button) in listOf(save, import).withIndex()) {
            glass(button, 24)
            addView(button, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                if (index > 0) if (orientation == LinearLayout.VERTICAL) topMargin = dp(13) else marginStart = dp(8)
            })
        }
    }

    // The stage

    private val picture = RectF()
    private var zoomed = false
    private val rounded = mutableListOf<View>()

    private inner class PictureOutline : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val left = maxOf(0, (picture.left - view.left).roundToInt())
            val top = maxOf(0, (picture.top - view.top).roundToInt())
            val right = minOf(view.width, (picture.right - view.left).roundToInt())
            val bottom = minOf(view.height, (picture.bottom - view.top).roundToInt())
            if (right <= left || bottom <= top) return outline.setEmpty()
            outline.setRoundRect(left, top, right, bottom, if (zoomed) 0f else context.dpToDimension(12))
        }
    }

    private fun setUpStage() {
        binding.previewContainer.addView(scan, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        roundWithPicture(binding.preview)
        roundWithPicture(scan)
        tools.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ -> if (right - left != oldRight - oldLeft) floatButtons() }
    }

    fun roundWithPicture(view: View) {
        rounded += view
        view.outlineProvider = PictureOutline()
        view.clipToOutline = true
    }

    /** Where the picture lies now. Zoomed, it keeps every corner; its edge is then the stage's. */
    fun placePicture(bounds: RectF, zoom: Float) {
        picture.set(bounds)
        scan.imageBounds = bounds
        zoomed = zoom > 1.01f
        rounded.forEach(View::invalidateOutline)
        floatButtons()
    }

    /** Something that lies over the picture comes in softly. */
    fun reveal(view: View) {
        if (!Motion.any) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(240).start()
    }

    // State

    fun render(state: ImageEditorUiState) {
        val menu = binding.toolbar.menu
        undo.isEnabled = menu.findItem(R.id.action_undo).isEnabled
        redo.isEnabled = menu.findItem(R.id.action_redo).isEnabled
        compare.isEnabled = menu.findItem(R.id.action_compare).isEnabled
        showCompared()
        scan.isVisible = state.aiBusy || state.exportProgress != null
        if (isAiStudioOpen && state.preview != null) loadHints()
        refreshValues()
    }

    fun showCompared() {
        val on = host.showingOriginal
        ImageViewCompat.setImageTintList(compare, if (on) ColorStateList.valueOf(ON_LIGHT)
            else AppCompatResources.getColorStateList(context, R.color.image_editor_studio_icon))
        compare.background = if (on) GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(LIGHT_PILL) }
            else darkGlass(context, 24)
        compare.stateDescription(if (on) R.string.image_editor_original else R.string.image_editor_edited)
    }

    private fun View.stateDescription(text: Int) = ViewCompat.setStateDescription(this, context.getString(text))

    // The AI studio

    private var page: AiStudioPage? = null
    private var aiState: AiStudioState? = null
    private var hintsFor: Bitmap? = null
    private var hintsJob: Job? = null

    val isAiStudioOpen: Boolean
        get() = page?.isVisible == true

    fun showAiStudio(open: Boolean) {
        if (open == isAiStudioOpen) return
        val page = page ?: AiStudioPage(context, host::onAiCard) { host.onRemoveModels(aiState?.downloaded ?: 0) }.also {
            page = it
            it.isVisible = false
            content.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        // Beside a landscape picture the cards take the panel's place; on a phone they need the whole screen.
        val rail = binding.toolRow.parent as? ScrollView
        val beside = rail != null
        (page.layoutParams as FrameLayout.LayoutParams).apply {
            width = if (beside) binding.controls.width else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.END
            marginEnd = rail?.let { it.width + dp(13) } ?: 0
        }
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
        val hasCard = frame.children.any { it is StudioCard }
        if (!isAiStudioOpen) binding.controls.visibility = if (hasCard) View.INVISIBLE else View.VISIBLE
        frame.findViewById<View>(R.id.studioRoot).importantForAccessibility =
            if (hasCard) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        // The card stands where the dock is; nothing of it peeps out below.
        dock.visibility = if (binding.toolRow.parent !== dock) View.GONE else if (hasCard) View.INVISIBLE else View.VISIBLE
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

    /** The head of an AI step: its orb, its name and what to do. */
    fun stepHead(icon: Int, title: Int, text: Int): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        val size = dp(46)
        addView(android.widget.ImageView(context).apply { setImageDrawable(orb(tone, icon)) }, LinearLayout.LayoutParams(size, size))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16f * minOf(context.resources.configuration.fontScale, 1.4f))
                setText(title)
            })
            addView(hint(text))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
    }

    /** No runtime for the models on this device: why, and the way back; there is nothing to compare. */
    fun showUnsupportedStep(back: MaterialButton) {
        slot(stepHead(R.drawable.information_icon_white_24dp, R.string.image_editor_ai_studio, R.string.image_editor_ai_unsupported))
        compare.isVisible = false
        sideButton(back)
    }

    /** With a large font the controls of a step scroll in a small part of the screen, so the picture stays workable. */
    fun capped(view: View): View = if (inColumn) filling(view) else object : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val most = (context.resources.configuration.screenHeightDp * .18f * context.resources.displayMetrics.density).roundToInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(16))
        addView(view)
    }

    /** The buttons of a step: side by side while they fit, else one under the other. */
    fun buttonRow(): ChipGroup = ChipGroup(context).apply {
        chipSpacingHorizontal = dp(8)
        chipSpacingVertical = dp(5)
    }

    // Last, when everything it touches exists.
    init {
        frame.background = studioGround()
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
        /** The ground of joined pills; a chip cannot be see-through, it would show its theme's surface. */
        const val SEGMENT = 0xFF262A32.toInt()

        /** Tools that are worked with on the picture itself. */
        val TOUCHED = setOf(Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.AI)
    }
}
