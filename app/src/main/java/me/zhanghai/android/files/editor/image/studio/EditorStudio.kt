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
import kotlinx.coroutines.isActive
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
import me.zhanghai.android.files.editor.image.ai.ModelDownloadStudio
import me.zhanghai.android.files.editor.image.ai.ModelDownloadView
import me.zhanghai.android.files.editor.image.sidePanelHasRoom
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** The dock's order: what most pictures need first, the fine tools behind it. */
internal val STUDIO_TOOLS = listOf(
    Tool.LOOKS, Tool.LIGHT, Tool.COLOR, Tool.CROP, Tool.AI, Tool.LOCAL, Tool.HEAL, Tool.HSL, Tool.EFFECTS, Tool.DETAIL,
    Tool.CURVES, Tool.GRADING
)

/**
 * How the picture editor looks and leads in the new design. The photo fills the screen; under it lie at most two layers and a
 * bar: the options over a fade, one fine ruler, and the dock with the tools. Light, colour and filters stay one tap apart; any
 * other tool replaces the dock by its own bar, where X gives its change back and the tick keeps it. What the finger does on the
 * photo stands on the photo. Beside a landscape picture the same parts stand in one slim column with a rail of signs. One
 * accent marks what is active.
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
) : ModelDownloadStudio {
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
        /** X and tick of a tool that has its own bar. */
        fun cancelTool()
        fun keepTool()
        fun onFinger(down: Boolean)
        fun leave()
    }

    private val context = frame.context
    /** The one colour of the studio: its deep tone fills what is active, its light one draws how far a value is set. */
    val accent = STUDIO_ACCENT

    private val content = frame.findViewById<FrameLayout>(R.id.studioContent)
    private val bar = frame.findViewById<LinearLayout>(R.id.studioBar)
    private val undo = frame.findViewById<ImageButton>(R.id.studioUndo)
    private val redo = frame.findViewById<ImageButton>(R.id.studioRedo)
    private val history = frame.findViewById<LinearLayout>(R.id.studioHistory)
    private val save = frame.findViewById<TextView>(R.id.studioSave)
    private val row = frame.findViewById<LinearLayout>(R.id.studioRow)
    private val slot = frame.findViewById<FrameLayout>(R.id.studioSlot)
    private val action = frame.findViewById<FrameLayout>(R.id.studioAction)
    private val compare = frame.findViewById<TextView>(R.id.studioCompare)
    private val stage get() = binding.previewContainer as StageLayout
    private val panel get() = binding.controls as GlidePanelLayout
    private val dock get() = binding.toolScroll as StripScrollView
    private val choices get() = binding.choiceScroll as StripScrollView
    private val scan = ScanLightView(context, accent.light).apply { isVisible = false }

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
        get() = context.widerWithFont(dp(240))

    /** Name and value stand over the scale: higher with a larger font. */
    val rulerHeight: Int
        get() = dp(40) + (24 * context.resources.configuration.fontScale * context.resources.displayMetrics.density).roundToInt()

    private val isLargeFont: Boolean
        get() = context.resources.configuration.fontScale > 1.3f

    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)

    // The buttons on the photo

    private fun setUpBar() {
        val close = frame.findViewById<ImageButton>(R.id.studioClose)
        close.foreground = close.background
        for (view in listOf(close, history, frame.findViewById(R.id.studioMore), compare)) {
            view.background = slim(context, overPicture(context, 21))
        }
        binding.appBar.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) fitStage()
        }
        close.setOnClickListener { host.leave() }
        save.background = solidPill(context, LIGHT_PILL)
        save.setTextColor(ON_LIGHT)
        save.accessibilityDelegate = ButtonRole
        save.springOnTouch()
        for ((view, item) in listOf(undo to R.id.action_undo, redo to R.id.action_redo, save to R.id.action_save)) {
            view.setOnClickListener { binding.toolbar.menu.performIdentifierAction(item, 0) }
        }
        frame.findViewById<View>(R.id.studioMore).setOnClickListener(::showOverflow)
        bar.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) bar.post { if (fragment.isAdded) fitBar() }
        }
        setUpCompare()
    }

    /** "Save" stays one whole word: what does not fit beside it waits in the overflow menu. */
    private fun fitBar() {
        val saveWidth = save.paint.measureText(save.text.toString()).roundToInt() + save.paddingStart + save.paddingEnd + dp(10)
        val icon = dp(48)
        val room = bar.width - bar.paddingStart - bar.paddingEnd - saveWidth - 2 * icon
        val own = toolBar.isVisible
        val icons = if (own) 2 else room / icon
        undo.isVisible = icons >= 1
        redo.isVisible = icons >= 2
        historyFits = icons >= 1
        showHistory()
    }

    private var historyFits = true

    /** Nobody undoes what he cannot see: the pair goes while the AI studio covers the picture. */
    private fun showHistory() {
        history.isVisible = historyFits && binding.previewContainer.visibility == View.VISIBLE
    }

    private fun showOverflow(anchor: View) {
        val source = binding.toolbar.menu
        val inBar = listOf(undo to R.id.action_undo, redo to R.id.action_redo)
            .filter { it.first.isShown }.map { it.second } + R.id.action_save + R.id.action_compare
        PopupMenu(context, anchor).apply {
            inflate(R.menu.image_editor)
            menu.forEach { item ->
                val original = source.findItem(item.itemId)
                item.isVisible = original.isVisible && item.itemId !in inBar
                item.isEnabled = original.isEnabled
                if (original.isCheckable) item.isChecked = original.isChecked
            }
            menu.findItem(R.id.action_export).setTitle(R.string.image_editor_save_copy)
            if (tool == Tool.LIGHT) menu.addHistogram()
            // The models are seldom removed: not a button between the tools.
            val models = aiState?.downloaded ?: 0
            if (models > 0) menu.add(0, REMOVE_MODELS, 99, context.getString(
                R.string.image_editor_ai_remove_models, android.text.format.Formatter.formatShortFileSize(context, models)
            ))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    REMOVE_MODELS -> host.onRemoveModels(models)
                    else -> source.performIdentifierAction(it.itemId, 0)
                }
                true
            }
        }.show()
    }

    // Before and after

    private val split = SplitCompareView(context).apply { isVisible = false }

    /** Held, compare shows the original for as long as the finger stays; a tap puts both beside each other on the photo. */
    @SuppressLint("ClickableViewAccessibility")
    private fun setUpCompare() {
        compare.accessibilityDelegate = ButtonRole
        val sign = context.sign(R.drawable.studio_compare_icon_24dp).apply { setBounds(0, 0, dp(20), dp(20)) }
        compare.setCompoundDrawablesRelative(sign, null, null, null)
        val hold = Runnable { host.showOriginal(true) }
        var held = false
        compare.setOnTouchListener { view, event ->
            if (!view.isEnabled) return@setOnTouchListener false
            if (touchOnCropFrame(view, event)) return@setOnTouchListener false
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
        val colour = if (on) ColorStateList.valueOf(ON_LIGHT) else WORD_ON_PICTURE
        compare.setTextColor(colour)
        TextViewCompat.setCompoundDrawableTintList(compare, colour)
        compare.background = slim(context, pane(context, 21, if (on) LIGHT_PILL else SOLID_ON_PICTURE))
        val state = context.getString(if (on) R.string.image_editor_original else R.string.image_editor_edited)
        ViewCompat.setStateDescription(compare, state)
        binding.preview.contentDescription = state
    }

    // The dock and the rail

    fun buildDock(onTool: (Tool) -> Unit) {
        val named = !inColumn
        STUDIO_TOOLS.forEach { tool ->
            binding.toolRow.addView(StudioToolView(context, context.getString(tool.plainName), context.sign(tool.outline), accent, named).apply {
                tag = tool
                setOnClickListener { onTool(tool) }
            }, LinearLayout.LayoutParams(if (named) WRAP_CONTENT else MATCH_PARENT, WRAP_CONTENT))
        }
        // Names reach almost to the edge of their cell: a wider fade would dim their last letter.
        dock.setFadingEdgeLength(dp(4))
        dock.leastCell = binding.toolRow.children.maxOf { (it as StudioToolView).leastWidth }
    }

    // The bar of a tool

    private val toolBar = ToolBarView(context).apply { isVisible = false }

    /** Replaces the dock by the bar of a tool; [onDone] is null while there is nothing to keep yet. */
    fun toolBar(title: Int, onCancel: () -> Unit, onDone: (() -> Unit)?, onMore: ((View) -> Unit)? = null) {
        toolBar.show(title, onCancel, onDone, onMore)
        showBar(true)
    }

    private fun showBar(own: Boolean) {
        val changed = toolBar.isVisible != own
        toolBar.isVisible = own
        // Inside a tool X and tick are the only ways out: what concerns the whole picture waits until then.
        for (view in listOf<View>(frame.findViewById(R.id.studioClose), frame.findViewById(R.id.studioMore), save)) view.isVisible = !own
        fitBar()
        if (!inColumn) dock.isVisible = !own else if (changed) applyInsets()
        if (changed) reveal(if (own) toolBar else dock)
    }

    /** What is seldom needed in a tool, in words. */
    fun menu(anchor: View, fill: android.view.Menu.() -> Unit) = PopupMenu(context, anchor).apply { menu.fill() }.show()

    /** The rail of signs beside the column. */
    fun rail(view: ScrollView) {
        view.setBackgroundColor(BAR)
        view.isVerticalFadingEdgeEnabled = true
        view.setFadingEdgeLength(dp(12))
        view.layoutParams = LinearLayout.LayoutParams(dp(56), MATCH_PARENT)
        binding.toolRow.setPadding(0, 0, 0, 0)
        view.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) view.post { fitRail() }
        }
        applyInsets()
    }

    fun fitRail() {
        val row = binding.toolRow
        if (row.childCount == 0) return
        val rail = row.parent as? ScrollView ?: return
        rail.fitItems(row, dp(56), dp(84))
    }

    private fun bringIntoView(item: View) {
        (binding.toolRow.parent as? ScrollView)?.showItem(item) ?: dock.centre(item)
    }

    // The panel

    /** Runs [change], which fills the panel for [tool], and brings the new controls in. */
    fun showTool(tool: Tool, change: () -> Unit) {
        this.tool = tool
        options = emptyList()
        bandPills = emptyList()
        endSplit()
        // Before the tool fills the panel: it may have a bar of its own.
        if (tool in DOCKED) showBar(false) else toolBar(tool.plainName, host::cancelTool, host::keepTool,
            if (tool == Tool.CURVES) { anchor -> menu(anchor) { addHistogram() } } else null)
        panel.reserved = if (tool in REACHED && !inColumn) dockedHeight else 0
        panel.crossFade {
            bringRulerHome()
            binding.ruler.accent = accent.light
            titleRuler(true)
            action.removeAllViews()
            action.isVisible = false
            signRuler(brush = false)
            pill.hide()
            photoButton(null)
            slot(null)
            // Above the overlays, which the fragment adds after them.
            listOf(scan, split, brush, compare, textButton, pill).forEach { it.bringToFront() }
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
        // Off when the panel lies below: otherwise the brush card stays floating and the panel stays gone.
        // Low window: Undo/Redo (and Heal's brush card) stand beside the photo so they do not cover its top edge.
        floatRuler(inColumn && tool in FLOAT_HISTORY)
        placeHistogram()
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

    /** A sentence for the [slot] or a step. */
    fun sentence(text: Int): View = TextView(context).apply {
        gravity = Gravity.CENTER
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Label)
        // The picture must stay large enough to work on, whatever the font size.
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13f * minOf(context.resources.configuration.fontScale, 1.4f))
        setTextColor(0xFFFFFFFF.toInt())
        setText(text)
    }

    // What stands on the photo itself

    private val pill = HintPill(context)
    private val brush = BrushPreviewView(context)
    val result = ResultView(context)
    private val textButton = TextView(context).apply {
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
        gravity = Gravity.CENTER
        minHeight = dp(48)
        minWidth = dp(48)
        setPadding(dp(16), 0, dp(16), 0)
        background = slim(context, overPicture(context, 21))
        isClickable = true
        isFocusable = true
        isVisible = false
        accessibilityDelegate = ButtonRole
        setOnTouchListener { view, event ->
            if (touchOnCropFrame(view, event)) return@setOnTouchListener false
            if (Motion.any) when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(340)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    /** Says on the photo what the finger does there; the first touch takes it away. */
    fun hint(text: Int) {
        // About the curve: beside the photo there is a place for it under the curve itself.
        if (inColumn && tool == Tool.CURVES && sidePanelHasRoom(context.resources.configuration.screenHeightDp)) return step(sentence(text))
        pill.show(text)
        pill.post(::floatButtons)
    }

    /** While nothing is changed yet there is nothing to compare. */
    fun hideCompare() {
        compare.isVisible = false
    }

    /** One word on the photo's lower corner for what belongs to what is painted there; null takes it away. */
    fun photoButton(text: Int?, onClick: () -> Unit = {}) {
        textButton.isVisible = text != null
        text?.let(textButton::setText)
        textButton.setOnClickListener { onClick() }
        textButton.post(::floatButtons)
    }

    /** The brush in its real size on the photo, while the ruler changes it. */
    fun showBrushSize(size: Float) = brush.show(size)

    /** With a title the scale lies lower, and minus and plus with it. */
    private fun titleRuler(titled: Boolean) {
        binding.ruler.titled = titled
        for (button in listOf(binding.minus, binding.plus)) button.updateLayoutParams<LinearLayout.LayoutParams> {
            gravity = if (titled) Gravity.BOTTOM else Gravity.CENTER_VERTICAL
        }
    }

    /** The ends of the ruler: a small and a large dot for a brush, minus and plus for anything else. */
    private fun signRuler(brush: Boolean) {
        binding.minus.setIconResource(if (brush) R.drawable.studio_dot_icon_24dp else R.drawable.audio_remove_icon_24dp)
        binding.plus.setIconResource(if (brush) R.drawable.studio_dot_icon_24dp else R.drawable.audio_add_icon_24dp)
        binding.minus.iconSize = dp(if (brush) 8 else 24)
        binding.plus.iconSize = dp(if (brush) 22 else 24)
    }

    fun brushRuler() {
        binding.rulerRow.isVisible = true
        signRuler(brush = true)
    }

    private val rulerCard = FrameLayout(context).apply {
        background = pane(context, 16, BAR)
        setPadding(dp(4), 0, dp(4), dp(4))
        // Beside the scale it is still the card that is touched, not the photo.
        isClickable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * A tool with nothing but its ruler: beside the photo the panel gives its place to it, and the ruler stands on a small card
     * in the free corner over it, where it hides nothing that is worked on. On a low window Undo/Redo and the card stand in the
     * empty space beside the photo (stacked at the start edge), so the photo keeps the full height between the top and the bar.
     * Crop, Areas and AI get the same Undo/Redo column without a brush card; if that would shrink the photo more than keeping
     * Undo/Redo over it with top padding, the top-padding layout wins.
     */
    private var floatStack: LinearLayout? = null
    /** Index of [history] in [bar] before a low-window float moves it; close, space, history, space, more, save. */
    private var historyIndex = 2

    private fun floatRuler(on: Boolean) {
        val low = !sidePanelHasRoom(context.resources.configuration.screenHeightDp)
        val withBrush = on && tool == Tool.HEAL
        val historyOnly = on && low && tool in FLOAT_HISTORY && tool != Tool.HEAL
        val floating = floatStack != null || rulerCard.parent != null
        // Idle calls must not force the panel visible: the AI studio may have hidden it.
        if (!on && !floating) return
        // Clear any previous float first: showTool may already have moved the ruler row home.
        if (binding.rulerRow.parent === rulerCard) rulerCard.removeView(binding.rulerRow)
        floatStack?.let { stack ->
            stack.removeAllViews()
            (stack.parent as? ViewGroup)?.removeView(stack)
            floatStack = null
            if (history.parent == null) {
                history.orientation = LinearLayout.HORIZONTAL
                bar.addView(history, historyIndex.coerceAtMost(bar.childCount), LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
            }
        }
        if (rulerCard.parent != null) {
            rulerCard.removeAllViews()
            (rulerCard.parent as ViewGroup).removeView(rulerCard)
        }
        if (binding.rulerRow.parent == null) bringRulerHome()
        binding.controls.visibility = if (withBrush) View.GONE else if (isAiStudioOpen) View.INVISIBLE else View.VISIBLE
        if (!withBrush && !historyOnly) {
            placeBar()
            fitStage()
            return
        }
        if (withBrush) {
            (binding.rulerRow.parent as ViewGroup).removeView(binding.rulerRow)
            rulerCard.addView(binding.rulerRow, FrameLayout.LayoutParams(MATCH_PARENT, rulerHeight))
        }
        if (low && (withBrush || historyOnly)) {
            val parent = history.parent as? ViewGroup
            if (parent == null) {
                placeBar()
                fitStage()
                return
            }
            historyIndex = parent.indexOfChild(history).coerceAtLeast(0)
            parent.removeView(history)
            // Narrow enough to sit in the letterbox beside a 16:9 photo; wider only if the photo fills the stage.
            val width = minOf(columnWidth, dp(152))
            val stack = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(history, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    if (withBrush) bottomMargin = dp(8)
                })
                if (withBrush) addView(rulerCard, LinearLayout.LayoutParams(width, WRAP_CONTENT))
            }
            val start = startInset() + dp(8)
            val stackPad = start + if (withBrush) width else dp(48)
            val side = if (tool == Tool.CROP) dp(20) else 0
            val stageW = stage.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
            val stageH = stage.height.takeIf { it > 0 } ?: context.resources.displayMetrics.heightPixels
            // With the buttons in it: right after another of these tools the bar is still low without them.
            val topPad = maxOf(binding.appBar.height, insets.top + dp(48))
            val photoW = picture.width().takeIf { it > 0f } ?: 16f
            val photoH = picture.height().takeIf { it > 0f } ?: 9f
            // Heal needs the brush card beside the photo; others only float when that keeps the photo larger.
            if (withBrush || preferFloatHistory(stageW, stageH, stackPad, topPad, 0, side, photoW, photoH)) {
                floatStack = stack
                // One above the other they take the photo 48 dp, not 96.
                if (!withBrush) history.orientation = LinearLayout.VERTICAL
                // Clear of the cutout and the status bar: the test window puts a 40 dp cutout on the start edge.
                stage.addView(stack, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                    marginStart = start
                    topMargin = insets.top
                    bottomMargin = insets.bottom
                })
            } else {
                stack.removeAllViews()
                bar.addView(history, historyIndex.coerceAtMost(bar.childCount), LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)))
            }
        } else if (withBrush) {
            // Beside Undo and Redo, which stand in the middle.
            val stageWidth = context.resources.displayMetrics.widthPixels - dp(56) - insets.left - insets.right
            val room = (stageWidth - 2 * dp(48)) / 2 - dp(13) - dp(8)
            binding.appBar.addView(rulerCard, FrameLayout.LayoutParams(minOf(columnWidth, room), WRAP_CONTENT, Gravity.START).apply {
                marginStart = dp(13)
                topMargin = dp(4)
                bottomMargin = dp(4)
            })
        }
        placeBar()
        fitStage()
    }

    /** Inset on the stage's start edge: left in LTR, right in RTL (rail sits on the other side). */
    private fun startInset(): Int =
        if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) insets.right else insets.left

    /** A tap on it marks what is clipped, in both designs. */
    private val histogram get() = binding.histogramControl.getChildAt(0)

    private var showsHistogram: Boolean
        get() = me.zhanghai.android.files.app.defaultSharedPreferences.getBoolean(KEY_HISTOGRAM, false)
        set(value) = me.zhanghai.android.files.app.defaultSharedPreferences.edit().putBoolean(KEY_HISTOGRAM, value).apply()

    private fun android.view.Menu.addHistogram() {
        add(0, 0, 98, R.string.image_editor_histogram).setCheckable(true).setChecked(showsHistogram).setOnMenuItemClickListener {
            showsHistogram = !showsHistogram
            placeHistogram()
            true
        }
        add(0, 0, 98, R.string.image_editor_show_clipping).setCheckable(true).setChecked(histogram.isActivated)
            .setOnMenuItemClickListener { histogram.performClick() }
    }

    private fun placeHistogram() {
        binding.histogramControl.isVisible = showsHistogram && (tool == Tool.LIGHT || tool == Tool.CURVES)
    }

    // One step of a tool at a time

    fun crossFade(change: () -> Unit) = panel.crossFade(change)

    fun clearStep() {
        options = emptyList()
        bringRulerHome()
        action.removeAllViews()
        action.isVisible = false
        binding.choiceRow.removeAllViews()
        binding.specialControl.removeAllViews()
        binding.specialControl.isVisible = true
        binding.specialControl.layoutParams.height = WRAP_CONTENT
        binding.rulerRow.isVisible = false
        binding.valueText.isVisible = false
        progress = null
        pill.hide()
        slot(null)
    }

    /** The one or two things of a step, from top to bottom; a button stands at the foot, under the ruler if there is one. */
    fun step(vararg views: View) {
        action.removeAllViews()
        action.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(if (inColumn) 8 else 16)
            setPadding(side, dp(4), side, 0)
            views.forEachIndexed { index, view ->
                addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (index > 0) topMargin = dp(10) })
            }
        }, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        action.isVisible = true
    }

    /** While a model works only its light and the way to stop it are there. */
    fun working(on: Boolean) {
        toolBar.visibility = if (on) View.INVISIBLE else View.VISIBLE
        compare.isVisible = false
        scan.isVisible = on
    }

    private var progress: Pair<TextView, com.google.android.material.progressindicator.LinearProgressIndicator>? = null

    fun showProgress(title: Int, share: Float?, onCancel: () -> Unit) {
        val (text, bar) = progress ?: run {
            val text = sentence(title) as TextView
            val bar = com.google.android.material.progressindicator.LinearProgressIndicator(context).apply {
                max = 1000
                trackThickness = dp(4)
                trackCornerRadius = dp(2)
                trackColor = 0x2EFFFFFF
                setIndicatorColor(accent.light)
                isIndeterminate = share == null
            }
            step(text, bar, sideButton(R.string.image_editor_cancel, onCancel))
            (text to bar).also { progress = it }
        }
        text.text = if (share == null) context.getString(title) else "${context.getString(title)}  ${host.percent(share)}"
        if (share != null) bar.setProgressCompat((share * 1000).toInt(), Motion.any)
    }

    private var exampleJob: Job? = null

    /** What four times the pixels mean, on the photo itself: a coarse half beside the clear one. */
    fun showExample() {
        val photo = host.preview ?: return
        exampleJob?.cancel()
        exampleJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
            val coarse = withContext(Dispatchers.Default) { AiHints.coarse(photo) }
            if (!isActive) return@launch
            split.original = coarse
            split.isVisible = true
        }
    }

    fun endExample() {
        exampleJob?.cancel()
        exampleJob = null
        endSplit()
    }

    // Material holds one that waits for another to go only weakly: a garbage collection meanwhile, and it never shows.
    private var message: com.google.android.material.snackbar.Snackbar? = null

    /** Says that something is done, with what can be done with it. */
    fun said(text: Int, action: Int, onAction: () -> Unit) {
        message = com.google.android.material.snackbar.Snackbar.make(frame, text, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
            .setAnchorView(if (dock.isShown) dock else null).setAction(action) { onAction() }.also { it.show() }
    }

    /** The adjustments of a tool as options in [group]. A second tap right after the first puts one back to its start. */
    fun showDials(group: ChipGroup, items: List<Adjustment>, chosen: Int, onSelect: (Int) -> Unit) {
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
        // The chosen circle already says name and value.
        titleRuler(false)
        select(chosen)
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
        if (inColumn) {
            // On a low window the ruler stays at the foot only when a special block (HSL dots, looks, …) needs that line;
            // otherwise it stays under the option, as before — moving it for Light put the title over "Auto" at font 2.0.
            if (sidePanelHasRoom(context.resources.configuration.screenHeightDp) || !binding.specialControl.isShown) {
                placeRuler(option)
            } else {
                bringRulerHome()
            }
        }
        option.strip?.centre(option) ?: option.post {
            option.requestRectangleOnScreen(android.graphics.Rect(0, 0, option.width, option.height + binding.rulerRow.height), !Motion.any)
        }
    }

    private val rulerPlace = binding.rulerRow.layoutParams

    /** In the column the ruler stands right under the adjustment it sets. */
    private fun placeRuler(option: View) {
        val list = option.parent as ViewGroup
        (binding.rulerRow.parent as? ViewGroup)?.removeView(binding.rulerRow)
        list.addView(binding.rulerRow, list.indexOfChild(option) + 1, ChipGroup.LayoutParams(MATCH_PARENT, rulerHeight))
    }

    private fun bringRulerHome() {
        if (binding.rulerRow.parent === panel) return
        (binding.rulerRow.parent as? ViewGroup)?.removeView(binding.rulerRow)
        panel.addView(binding.rulerRow, panel.indexOfChild(action), rulerPlace)
    }

    /** Filter, light and colour take the same height, that of the tallest: the photo stays where it is between them. */
    private val dockedHeight by lazy {
        val card = LookCardView(context, wide = false).apply { bind(context.getString(R.string.image_editor_save_look), null) }
        card.measure(View.MeasureSpec.makeMeasureSpec(card.leastWidth, View.MeasureSpec.EXACTLY), 0)
        val special = binding.specialControl
        val margins = (rulerPlace as ViewGroup.MarginLayoutParams).topMargin + binding.valueText.layoutParams.height
        special.paddingTop + special.paddingBottom + card.measuredHeight + margins + rulerHeight
    }

    fun refreshValues() {
        options.forEach { (adjustment, option) ->
            val value = host.valueOf(adjustment)
            val untouched = kotlin.math.abs(value - adjustment.neutral) < adjustment.step / 2
            option.show(
                if (untouched) 0f else dialShare(adjustment.minimum, adjustment.maximum, adjustment.neutral, value),
                host.textOf(adjustment, value)
            )
        }
        binding.rulerRow.alpha = if (binding.ruler.isEnabled) 1f else .38f
    }

    /** One of several shapes, kinds or ways to choose: signs with their names in a row, or in lines of three in the column. */
    fun choices(
        names: List<String>, icons: List<Drawable>, chosen: Int = -1, actions: List<Triple<Int, Int, () -> Unit>> = emptyList(),
        onSelect: (Int) -> Unit
    ): View {
        // What is done at once stands before what is chosen.
        val doing = actions.map { (name, icon, action) ->
            StudioOptionView(context, context.getString(name), context.sign(icon), accent).apply { setOnClickListener { action() } }
        }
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
            doing.lastOrNull()?.background = context.edgeLine()
            (doing + views).forEach { row.addView(it, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)) }
            return strip(row, 8).apply {
                leastCell = sameSize(doing + views)
                views.getOrNull(chosen)?.let(::centre)
            }
        }
        val across = ((columnWidth - 2 * dp(8)) / views.maxOf { it.leastWidth }).coerceIn(1, 3)
        sameSize(doing + views)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            (doing + views).chunked(across).forEach { line ->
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
        chipBackgroundColor = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(accent.deep, RAISED))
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

    /** Pills that belong together lie on one ground. Where it is too narrow the words go without their dots, or only the chosen one says its name. */
    fun segment(group: ChipGroup) {
        group.background = slim(context, pane(context, 22))
        group.chipSpacingHorizontal = 0
        group.setPadding(dp(4), 0, dp(4), 0)
        group.setOnCheckedStateChangeListener(null)
        if (!inColumn && !isLargeFont) return
        val chips = group.children.filterIsInstance<Chip>().toList()
        val beside = dp(20)
        val room = if (inColumn) columnWidth - dp(32) else context.resources.displayMetrics.widthPixels - dp(40)
        // Drop icons first and measure the real chip width: paint text alone underestimates the pill.
        chips.forEach {
            it.isChipIconVisible = false
            it.chipStartPadding = beside / 4f
            it.chipEndPadding = beside / 4f
            it.textStartPadding = beside / 4f
            it.textEndPadding = beside / 4f
            it.measure(0, 0)
        }
        if (chips.sumOf { it.measuredWidth } <= room) return
        chips.forEach {
            if (it.contentDescription.isNullOrEmpty()) it.contentDescription = it.text
            TooltipCompat.setTooltipText(it, it.contentDescription)
        }
        val name = { chips.forEach { it.text = if (it.isChecked) it.contentDescription else null } }
        name()
        group.setOnCheckedStateChangeListener { _, _ -> name() }
    }

    /** The three bands of grading carry the tint they have. */
    fun showBands(group: ChipGroup) {
        bandPills = group.children.filterIsInstance<Chip>().toList()
    }

    fun tintBand(band: Int, hue: Float, amount: Float) {
        val pill = bandPills.getOrNull(band) ?: return
        val colour = android.graphics.Color.HSVToColor(floatArrayOf(hue, .75f, 1f))
        pill.chipIcon = dot(androidx.core.graphics.ColorUtils.blendARGB(QUIET, colour, (amount * 2f).coerceIn(0f, 1f)))
        // segment may have dropped icons so three names stay on one line; a dot only where the chip has no name left.
        if (pill.text.isNullOrEmpty()) pill.isChipIconVisible = true
    }

    /** The curve on its ground; under it the channels in words and the way back to a straight line. */
    fun curve(view: View, channels: ChipGroup): View = LinearLayout(context).apply {
        val plot = FrameLayout(context).apply {
            background = pane(context, 12, if (inColumn) RAISED else BAR)
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        // On a low window the four channels stand as a column beside the curve, so both fit without scrolling.
        if (inColumn && !sidePanelHasRoom(context.resources.configuration.screenHeightDp)) {
            orientation = LinearLayout.HORIZONTAL
            channels.isSingleLine = false
            channels.chipSpacingVertical = dp(4)
            channels.chipSpacingHorizontal = 0
            addView(plot, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            // Narrow enough that each channel chip wraps onto its own line; selection stays in the ChipGroup.
            addView(channels, LinearLayout.LayoutParams(dp(88), WRAP_CONTENT).apply {
                marginStart = dp(6)
                gravity = Gravity.CENTER_VERTICAL
            })
        } else {
            orientation = LinearLayout.VERTICAL
            addView(plot, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(strip(channels), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
        }
    }

    /** The theme colours the fragment asks for, in the studio's greys. */
    fun colour(attribute: Int): Int? = when (attribute) {
        androidx.appcompat.R.attr.colorPrimary -> accent.light
        MaterialR.attr.colorSecondaryContainer -> accent.deep
        MaterialR.attr.colorOnSecondaryContainer -> 0xFFFFFFFF.toInt()
        MaterialR.attr.colorSurfaceContainerHigh -> RAISED
        MaterialR.attr.colorOnSurfaceVariant -> 0xFFFFFFFF.toInt()
        MaterialR.attr.colorOutline, MaterialR.attr.colorOutlineVariant -> 0x33FFFFFF
        else -> null
    }

    // Looks

    /** All looks of one size, a whole number of them in sight; what is done with looks stands behind them. */
    fun looksStrip(row: LinearLayout): View = strip(row, 14).apply {
        id = R.id.looksScroll
        // Whole tiles are in sight: a wide fade would darken the picture of the last one.
        setFadingEdgeLength(dp(4))
        leastCell = row.children.filterIsInstance<LookCardView>().maxOf { it.leastWidth }
    }

    /** All looks in two columns. */
    fun looksColumn(row: ViewGroup): View {
        (row as? ChipGroup)?.apply {
            chipSpacingVertical = 0
            chipSpacingHorizontal = 0
        }
        row.children.forEach { it.layoutParams.width = (columnWidth - 2 * dp(8)) / 2 }
        return filling(row).apply {
            id = R.id.looksScroll
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if (bottom - top != oldBottom - oldTop) post { fitLooks(row, bottom - top) }
            }
        }
    }

    /** Whole rows of looks are in sight: a part of the last one was an empty tile with nothing to say what it is. */
    private fun fitLooks(row: ViewGroup, room: Int) {
        val cards = row.children.filterIsInstance<LookCardView>().toList()
        if (cards.isEmpty()) return
        val width = (columnWidth - 2 * dp(8)) / 2
        val lines = cards.maxOf { it.linesAt(width) }
        val rest = cards.maxOf { it.heightBelow(lines, width) }
        val rows = (cards.size + 1) / 2
        val low = !sidePanelHasRoom(context.resources.configuration.screenHeightDp)
        val picture = if (low) {
            // Exactly two whole landscape rows; the scroll's fading edge hints that more wait below.
            looksLowPicture(room, rest, width, dp(40))
        } else {
            looksInSightPicture(room, rest, dp(84), dp(64), rows)
        }
        cards.forEach { it.fit(lines, picture) }
    }

    // Areas

    /** The first step: which part? Nothing else is asked. */
    fun areaStart(onChosen: (AreaKind) -> Unit) {
        val cards = AreaKind.entries.map { kind ->
            AreaCardView(context, kind, host.preview, MASK_TINT).apply { setOnClickListener { onChosen(kind) } }
        }
        step(heading(R.string.image_editor_area_title), LinearLayout(context).apply {
            orientation = if (inColumn || isLargeFont) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            cards.forEachIndexed { index, card ->
                addView(card, if (orientation == LinearLayout.HORIZONTAL) LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                    if (index > 0) marginStart = dp(8)
                } else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (index > 0) topMargin = dp(8) })
            }
        }.let { if (it.orientation == LinearLayout.VERTICAL) capped(it) else it })
    }

    /** Cards one below the other scroll in a part of the screen, so the photo stays in sight. */
    private fun capped(view: View): View = object : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val share = if (inColumn) .7f else .34f
            val most = (context.resources.configuration.screenHeightDp * share * context.resources.displayMetrics.density).roundToInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(most, MeasureSpec.AT_MOST))
        }
    }.apply {
        isVerticalScrollBarEnabled = false
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(16))
        addView(view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Several areas by name; a single one needs no choice. */
    fun areaChips(names: List<Triple<String, String, Int>>, chosen: Int, dimmed: Set<Int>, onSelect: (Int) -> Unit, onOptions: (View, Int) -> Unit) {
        val row = LinearLayout(context)
        names.forEachIndexed { index, (name, description, icon) ->
            row.addView(TextView(context).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Studio_Value)
                text = name
                contentDescription = description
                isSelected = index == chosen
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                setPadding(dp(12), 0, dp(14), 0)
                setCompoundDrawablesRelative(context.sign(icon).apply { setBounds(0, 0, dp(18), dp(18)); setTint(0xFFFFFFFF.toInt()) }, null, null, null)
                compoundDrawablePadding = dp(6)
                background = slim(context, pane(context, 19, if (index == chosen) accent.deep else RAISED), y = 5)
                alpha = if (index in dimmed) .5f else 1f
                isFocusable = true
                accessibilityDelegate = ButtonRole
                setOnClickListener { onSelect(index) }
                setOnLongClickListener { onOptions(it, index); true }
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        slot(strip(row).apply {
            centred = false
            // A new one stands last, which is out of sight in the side panel.
            row.getChildAt(chosen)?.let(::centre)
        })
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

    // The stage

    private val picture = RectF()
    private val cropFrame = RectF()

    /** Where the open crop frame sits on the stage, so floating buttons stay off it. */
    fun placeCropFrame(frame: RectF) {
        cropFrame.set(frame)
        floatButtons()
    }

    fun clearCropFrame() {
        if (cropFrame.isEmpty) return
        cropFrame.setEmpty()
        floatButtons()
    }

    private fun touchOnCropFrame(view: View, event: MotionEvent): Boolean {
        if (tool != Tool.CROP || cropFrame.isEmpty) return false
        val x = event.x + view.translationX
        val y = event.y + view.translationY
        return cropFrame.contains(x, y)
    }

    private fun setUpStage() {
        for (view in listOf(result, scan, split, brush)) stage.addView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        stage.addView(textButton, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        // The margin keeps a long sentence off the edges; floatButtons places it.
        stage.addView(pill, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(24) })
        stage.onFinger = { down ->
            if (down) pill.touched()
            host.onFinger(down)
        }
        val fade = PanelFadeDrawable()
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (onPhoto) fade.place(panel.paddingTop, if (binding.rulerRow.visibility != View.GONE) binding.rulerRow.top else panel.paddingTop)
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
        // A tall screen has the room; a phone on its side gives it to the photo.
        val hasRoom = sidePanelHasRoom(context.resources.configuration.screenHeightDp)
        // "Remove spots" hides the panel; its last height must not eat the photo before the next layout pass.
        val panelGone = binding.controls.visibility != View.VISIBLE || floatStack != null
        // Low window with Undo/Redo beside the photo: full height. Without a float stack, keep the bar clear of the photo.
        val top = when {
            inColumn && !hasRoom && floatStack != null -> 0
            inColumn && !hasRoom && tool in FLOAT_HISTORY -> binding.appBar.height
            inColumn && !hasRoom -> 0
            !touched && !(inColumn && hasRoom) -> 0
            else -> binding.appBar.height
        }
        val bottom = when {
            // Three buttons as navigation are a bar of their own: the photo ends above it. The thin gesture line may lie on it.
            !onPhoto || panelGone -> underBar().let { if (it >= dp(40)) it else 0 }
            touched || binding.rulerRow.visibility == View.GONE -> panel.height - panel.paddingTop
            else -> panel.height - binding.rulerRow.top
        }.coerceAtLeast(0)
        val preview = binding.preview
        // The crop's handles keep clear of the screen's edges, where a swipe goes back.
        val side = if (tool == Tool.CROP) dp(20) else 0
        // Low-window brush stack: its own column at the start; the photo is centred in what remains.
        val stack = floatStack
        val stackPad = if (stack == null) 0 else {
            val width = stack.width.takeIf { it > 0 } ?: minOf(columnWidth, if (tool == Tool.HEAL) dp(152) else dp(48))
            val margin = (stack.layoutParams as? FrameLayout.LayoutParams)?.marginStart ?: (startInset() + dp(8))
            margin + width
        }
        val padStart = maxOf(side, stackPad)
        val padEnd = side
        if (preview.paddingTop == top && preview.paddingBottom == bottom &&
            preview.paddingStart == padStart && preview.paddingEnd == padEnd
        ) return floatButtons()
        preview.setPaddingRelative(padStart, top, padEnd, bottom)
    }

    /** How far the stage reaches under the navigation bar: beside the panel, while no tool's own bar stands below it. */
    private fun underBar(): Int = if (!onPhoto && toolBar.visibility == View.GONE) insets.bottom else 0

    /** Where the picture lies now. */
    fun placePicture(bounds: RectF) {
        picture.set(bounds)
        scan.imageBounds = bounds
        split.imageBounds = bounds
        result.imageBounds = bounds
        brush.imageBounds = RectF(bounds)
        split.labelTop = binding.appBar.height
        floatButtons()
    }

    /** Compare and the one word of a tool sit on the photo's lower corners, the hint in the middle under it, else above them. */
    private fun floatButtons() {
        if (picture.isEmpty || stage.width == 0) return
        val gap = dp(12)
        val size = dp(48)
        val floor = (if (onPhoto) panel.top + panel.paddingTop else stage.height - underBar()).toFloat()
        val left = maxOf(picture.left, 0f)
        val right = minOf(picture.right, stage.width.toFloat())
        val ceiling = maxOf(picture.top, binding.appBar.height.toFloat())
        var line = (minOf(picture.bottom, floor) - gap - size).coerceAtLeast(ceiling)
        if (tool == Tool.CROP && !cropFrame.isEmpty) {
            line = minOf(line, cropFrame.top - gap - size).coerceAtLeast(ceiling)
        }
        // Between the handles while cropping.
        compare.translationX = if (tool == Tool.CROP) (left + right - compare.width) / 2 else right - gap - compare.width
        compare.translationY = line
        textButton.translationX = left + gap
        textButton.translationY = line
        val beside = compare.isVisible || textButton.isVisible
        val under = picture.bottom + dp(2)
        pill.translationX = ((left + right - pill.width) / 2).coerceIn(gap.toFloat(), maxOf(gap, stage.width - gap - pill.width).toFloat())
        // Under the photo where there is room; on it only until the first touch.
        pill.translationY = if (under + pill.height <= floor) under
            else (minOf(picture.bottom, floor) - gap - pill.height - if (beside) size + dp(4) else 0).coerceAtLeast(ceiling)
        binding.histogramControl.translationY = binding.appBar.height.toFloat()
    }

    /** Something that lies over the picture comes in softly. */
    fun reveal(view: View) {
        if (!Motion.any) return
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(240).start()
    }

    private fun applyInsets() {
        val rail = binding.toolRow.parent as? ScrollView
        // Right to left the column stands at the left edge.
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = if (rail != null && rtl) insets.left else 0
        val right = if (rail != null && !rtl) insets.right else 0
        binding.appBar.setPadding(insets.left - left, insets.top, insets.right - right, 0)
        dock.setPadding(insets.left + dp(8), 0, insets.right + dp(8), insets.bottom)
        toolBar.setPadding(dp(8) + insets.left, dp(6), dp(8) + insets.right, maxOf(dp(6), insets.bottom))
        // Over the bar of a tool the column ends well above the edge of the screen.
        val foot = if (toolBar.visibility == View.GONE) insets.bottom else 0
        rail?.setPadding(left, insets.top + dp(4), right, foot + dp(4))
        rail?.updateLayoutParams { width = dp(56) + left + right }
        if (inColumn) panel.setPadding(0, insets.top + dp(8), 0, foot + dp(8))
        else panel.setPadding(insets.left, dp(if (onPhoto) 34 else 8), insets.right, dp(8))
        if (!onPhoto) panel.setBackgroundColor(if (inColumn) BAR else CANVAS)
        // The low-window brush stack is often built before the test (or the window) sends cutout insets.
        floatStack?.updateLayoutParams<FrameLayout.LayoutParams> {
            marginStart = startInset() + dp(8)
            topMargin = insets.top
            bottomMargin = insets.bottom
        }
        placeBar()
        if (inColumn) fitStage()
        rail?.post(::fitRail)
    }

    /** The buttons lie on the photo; the column beside it keeps its own edge. */
    private fun placeBar() {
        val rail = binding.toolRow.parent as? ScrollView
        val beside = if (rail == null) 0 else (if (rulerCard.parent != null) 0 else columnWidth) + dp(56) + rail.paddingLeft + rail.paddingRight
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
            marginEnd = if (beside) (binding.toolRow.parent as View).width else 0
        }
        page.clipToPadding = beside
        page.isVerticalFadingEdgeEnabled = beside
        page.setFadingEdgeLength(dp(12))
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

    fun mainButton(text: Int, onClick: () -> Unit): MaterialButton = MaterialButton(context).apply {
        setText(text)
        isAllCaps = false
        backgroundTintList = null
        background = solidPill(context, accent.deep)
        typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0x80FFFFFF.toInt(), onTile(accent.deep))
        ))
        minHeight = dp(48)
        insetTop = 0
        insetBottom = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { onClick() }
        springOnTouch()
    }

    fun sideButton(text: Int, onClick: () -> Unit): MaterialButton = mainButton(text, onClick).apply {
        background = slim(context, pane(context, 24, 0).apply { setStroke(dp(1), 0x66FFFFFF) }, y = 4)
        setTextColor(0xFFFFFFFF.toInt())
    }

    private fun wordButton(text: Int, onClick: () -> Unit) = mainButton(text, onClick).apply {
        background = null
        setTextColor(0xFFFFFFFF.toInt())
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
        val foot = if (toolBar.isVisible || toolBar.visibility == View.INVISIBLE) toolBar else dock
        foot.visibility = if (hasCard) View.INVISIBLE else View.VISIBLE
        // INVISIBLE keeps the panel's layout size, so no layout pass would refresh the photo padding.
        fitStage()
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

    override fun askToDownload(title: Int, message: CharSequence, size: String, onStart: (Boolean) -> Unit) {
        closeCard(downloadCard)
        val close = {
            closeCard(downloadCard)
            downloadCard = null
        }
        val answer = { mobileData: Boolean -> close(); onStart(mobileData) }
        downloadCard = openCard().apply {
            head(R.drawable.studio_download_icon_24dp, context.getString(title))
            ask(message, close,
                mainButton(title) { answer(false) }.apply { text = context.getString(R.string.image_editor_ai_download, size) },
                wordButton(R.string.image_editor_ai_mobile_data) { answer(true) },
                wordButton(R.string.image_editor_cancel, close))
        }
    }

    override fun downloadView(title: Int, onCancel: () -> Unit): ModelDownloadView = object : ModelDownloadView {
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
        frame.findViewById<LinearLayout>(R.id.studioRoot).addView(toolBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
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
        const val KEY_HISTOGRAM = "studio_histogram"

        /** The ground of a word on the photo: 4.5 : 1 for it over a white one too, also while it rests. */
        const val SOLID_ON_PICTURE = 0xE61A1B1E.toInt()
        val WORD_ON_PICTURE = ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0x99FFFFFF.toInt(), 0xFFFFFFFF.toInt()))

        /** These stay one tap apart, so the dock stays; the AI studio is a page of its own above it. */
        val DOCKED = setOf(Tool.LIGHT, Tool.COLOR, Tool.LOOKS, Tool.AI)

        /** Tools that are worked with on the picture itself. */
        val TOUCHED = setOf(Tool.CROP, Tool.HEAL, Tool.LOCAL, Tool.AI)
        /** Low window: Undo/Redo leave the bar for a column beside the photo (Heal also takes its brush card). */
        val FLOAT_HISTORY = TOUCHED
        /** One tap apart, with the photo untouched: their panels are of one height. */
        val REACHED = setOf(Tool.LIGHT, Tool.COLOR, Tool.LOOKS)
        val STRIPS = setOf(Tool.LOOKS, Tool.LOCAL, Tool.CROP, Tool.AI)
    }
}

/**
 * Picture height for look cards so a whole number of rows fits in [room]. When [room] is 0 (panel not yet laid out,
 * freeform collapse) the natural height is kept and nothing divides by zero.
 */
internal fun looksInSightPicture(room: Int, rest: Int, naturalPicture: Int, minPicture: Int, rows: Int): Int {
    if (room <= 0) return naturalPicture
    val natural = naturalPicture + rest
    if (natural <= 0) return naturalPicture
    var inSight = (room + natural - 1) / natural
    if (inSight <= 0) return naturalPicture
    if (room / inSight - rest < minPicture) inSight = (inSight - 1).coerceAtLeast(1)
    return (if (rows * natural <= room) naturalPicture else room / inSight - rest).coerceAtLeast(minPicture)
}

/**
 * Whether Undo/Redo beside the photo (full height, [stackPad] from the start) leaves a larger fitted photo than keeping
 * them in the bar with [topPad] above the photo.
 */
internal fun preferFloatHistory(
    stageW: Int, stageH: Int, stackPad: Int, topPad: Int, bottom: Int, side: Int, photoW: Float, photoH: Float
): Boolean {
    if (photoW <= 0f || photoH <= 0f || stageW <= 0 || stageH <= 0) return true
    fun scale(availW: Int, availH: Int): Float {
        if (availW <= 0 || availH <= 0) return 0f
        return minOf(availW / photoW, availH / photoH)
    }
    val floated = scale(stageW - maxOf(side, stackPad) - side, stageH - bottom)
    val topped = scale(stageW - 2 * side, stageH - topPad - bottom)
    // A few percent decide nothing: the stage may still have the width of the tool before, and the buttons would stand now
    // here, now there.
    return floated >= topped * 0.95f
}

/**
 * On a low window: exactly two whole landscape rows of look tiles. Scrolling is hinted by the list's fading edge,
 * not by a half tile. [minPicture] is in the same pixel unit as [room].
 */
internal fun looksLowPicture(room: Int, rest: Int, cardWidth: Int, minPicture: Int): Int {
    if (room <= 0 || cardWidth <= 0) return minPicture
    val landscape = (cardWidth * 3 / 4).coerceAtLeast(minPicture)
    return (room / 2 - rest).coerceIn(minPicture, landscape)
}
