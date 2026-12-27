/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.updatePaddingRelative
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.PictureBackdropDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.MasonryLayout
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.audio.KlangSheet

/** Shows this sheet of Ordo Video; in the new design its cards are glass over the film's colours, marked in [tone]. */
internal fun KlangSheet.showVideoSheet(tone: StudioTone) {
    if (!Settings.isNewDesign) return show()
    val look = VideoSheetLook(context, tone)
    look.dress(body.rootView)
    show()
    look.dressSheet(dialog)
}

/**
 * The glass language of Ordo Video's sheets in the new design. It dresses the finished views of a sheet (cards, choices,
 * switches, symbols) by what they are, so every sheet keeps its content, ids and behaviour from the classic one.
 */
internal class VideoSheetLook(private val context: Context, private val tone: StudioTone) {
    private val dark = context.isDarkScreen
    private val shown = context.asShown()
    private val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private val voice = ResourcesCompat.getFont(context, R.font.ordo_display)
    /** The tone where it stands for itself on the glass: light in the dark, deep in the light. */
    @ColorInt
    private val mark = tone.tone().let { if (dark) it.light else it.deep }
    private var headed = false

    /** Everything from [view] down; the first symbol is the sheet's own. */
    fun dress(view: View) = view.tree().toList().forEach(::dressOne)

    private fun dressOne(view: View) {
        when (view) {
            is MaterialCardView -> view.apply {
                strokeWidth = 0
                background = GlassDrawable(shown, context.dpToDimension(26f))
            }
            // The cards stand closer than in the classic sheets: the glass tells them apart already.
            is MasonryLayout -> {
                val half = context.dpToDimensionPixelSize(7f)
                (view.layoutParams as? ViewGroup.MarginLayoutParams)?.run {
                    leftMargin = -half
                    rightMargin = -half
                    if (topMargin < 0) topMargin = -half
                    if (bottomMargin < 0) bottomMargin = -half
                }
                view.children.forEach { (it.layoutParams as ViewGroup.MarginLayoutParams).setMargins(half, half, half, half) }
            }
            is Chip -> view.asGlassPill()
            is MaterialSwitch -> view.apply {
                trackTintList = checkedColors(tone.tone().deep, ColorUtils.setAlphaComponent(ink, 0x2E))
                thumbTintList = checkedColors(-1, ColorUtils.setAlphaComponent(ink, 0xB3))
                trackDecorationTintList = checkedColors(mark, ColorUtils.setAlphaComponent(ink, 0x66))
            }
            is MaterialButton -> dressButton(view)
            // Choices of one and of two lines side by side are equally high.
            is LinearLayout -> if (view.orientation == LinearLayout.HORIZONTAL && view !is MaterialButtonToggleGroup &&
                view.childCount > 1 && view.children.all { it is MaterialButton }) {
                view.isBaselineAligned = false
                view.children.forEach { it.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT }
            }
            is ImageButton -> view.asGlassButton(38f, overFilm = false)
            is ImageView -> if (view.javaClass == ImageView::class.java || view.javaClass == AppCompatImageView::class.java) dressSymbol(view)
            is TextView -> if (ViewCompat.isAccessibilityHeading(view)) view.apply {
                typeface = voice
                letterSpacing = -0.02f
                includeFontPadding = false
                setTextColor(ink)
                compoundDrawableTintList = ColorStateList.valueOf(mark)
            } else if (view.compoundDrawableTintList != null) view.compoundDrawableTintList = ColorStateList.valueOf(mark)
        }
    }

    private fun dressButton(button: MaterialButton) {
        val disabled = ColorUtils.setAlphaComponent(ink, 0x61)
        fun colors(@ColorInt checked: Int, @ColorInt other: Int, @ColorInt off: Int) = ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(off, checked, other)
        )
        when {
            // A choice among several, or a step that looks like one.
            button.strokeWidth > 0 -> button.apply {
                backgroundTintList = colors(tone.tone().deep, ColorUtils.setAlphaComponent(ink, 0x14), 0)
                strokeColor = colors(mark, ColorUtils.setAlphaComponent(ink, 0x33), ColorUtils.setAlphaComponent(ink, 0x1F))
                setTextColor(colors(-1, ink, disabled))
                if (iconTint != null) iconTint = colors(-1, mark, disabled)
            }
            // − and +
            button.text.isNullOrEmpty() -> button.apply {
                backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x24))
                iconTint = colors(ink, ink, disabled)
            }
            else -> button.apply {
                setTextColor(colors(mark, mark, disabled))
                iconTint = colors(mark, mark, disabled)
            }
        }
    }

    /** The sheet's own symbol and those of its cards are orbs; a row's symbol only takes the colour. */
    private fun dressSymbol(symbol: ImageView) {
        val icon = symbol.drawable ?: return
        if (symbol.imageTintList == null) return
        val row = symbol.parent as? View
        val first = !headed
        if (!first && (row == null || row.hasOnClickListeners() || row.isFocusable)) {
            symbol.imageTintList = ColorStateList.valueOf(mark)
            return
        }
        headed = true
        symbol.imageTintList = null
        symbol.scaleType = ImageView.ScaleType.FIT_CENTER
        symbol.setImageDrawable(OrbDrawable(context, tone.tone(), icon.mutate()))
        val size = context.dpToDimensionPixelSize(if (first) 40f else 34f)
        symbol.layoutParams = symbol.layoutParams.apply { width = size; height = size }
    }

    /** The sheet's own surface: round shoulders, and behind the glass the film's colours, or soft light without a film. */
    fun dressSheet(dialog: Dialog) {
        val sheet = dialog.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        val radius = context.dpToDimension(34f)
        val base = context.getColorByAttr(com.google.android.material.R.attr.colorSurface)
        // One plain colour under it all: it fills the gap while the sheet glides to a new height (SheetGlide). Rounder than the
        // content on it, so that it never looks out at the corners.
        sheet.background = MaterialShapeDrawable(
            ShapeAppearanceModel.builder().setTopLeftCorner(CornerFamily.ROUNDED, radius * 1.3f)
                .setTopRightCorner(CornerFamily.ROUNDED, radius * 1.3f).build()
        ).apply { fillColor = ColorStateList.valueOf(base) }
        val content = sheet.getChildAt(0) ?: return
        content.background = backdrop(context.film()?.look?.frame)
        content.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
        }
        content.clipToOutline = true
    }

    internal fun backdrop(frame: Bitmap?): Drawable =
        if (frame == null || !dark) AmbientDrawable(shown)
        // The veil keeps the small grey text readable over a white scene.
        else LayerDrawable(arrayOf(PictureBackdropDrawable(frame.vivid()), ColorDrawable(0x80060814.toInt())))

    private tailrec fun Context.film(): VideoPlayerActivity? = when (this) {
        is VideoPlayerActivity -> this
        is ContextWrapper -> baseContext?.film()
        else -> null
    }
}

/**
 * The entries of ⋮ › More as tiles in the new design: an orb in the tone of its tool with the name under it, up to four beside
 * each other, as many as leave every word whole.
 */
internal object VideoMoreTiles {
    fun add(sheet: KlangSheet, card: LinearLayout, items: List<MenuItem>, onClick: (MenuItem) -> Unit) {
        val context = sheet.context
        val side = context.dpToDimensionPixelSize(8f)
        card.setPadding(side, side, side, side)
        // The heading over the first letters of a sheet's title.
        card.getChildAt(0).updatePaddingRelative(start = side)
        val tiles = items.map { tile(context, it, onClick) }
        // The card's width: the sheet's by its columns, without the sheet's and the card's own edges.
        val res = context.resources
        val sheetWidth = minOf(res.displayMetrics.widthPixels, res.getDimensionPixelSize(R.dimen.klang_sheet_max_width)) -
            2 * res.getDimensionPixelSize(R.dimen.klang_space_lg)
        val gap = res.getDimensionPixelSize(R.dimen.klang_card_gap)
        val width = (sheetWidth - (sheet.columns() - 1) * gap) / sheet.columns() - 2 * side
        val widest = tiles.maxOf { tile ->
            val label = tile.getChildAt(1) as TextView
            label.text.split(' ').maxOf { label.paint.measureText(it) }.toInt() + tile.paddingLeft + tile.paddingRight + 2
        }
        val columns = (width / maxOf(widest, context.dpToDimensionPixelSize(72f))).coerceIn(1, 4)
        // Three in a row of four would stand alone: 6 are two rows of three.
        val perRow = KlangSheet.rowSizes(tiles.size, columns).maxOrNull() ?: return
        if (perRow == 1) tiles.forEach(::asRow)
        for (row in tiles.chunked(perRow)) card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            weightSum = perRow.toFloat()
            for (tile in row) addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** With a font so large that only one fits: the name beside the orb, so the list stays short. */
    private fun asRow(tile: LinearLayout) = tile.run {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        (getChildAt(1) as TextView).apply {
            gravity = Gravity.START
            setPaddingRelative(context.dpToDimensionPixelSize(8f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
    }

    private fun tile(context: Context, item: MenuItem, onClick: (MenuItem) -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val side = context.dpToDimensionPixelSize(3f)
        setPadding(side, 0, side, context.dpToDimensionPixelSize(8f))
        background = RippleDrawable(
            ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight)), null,
            GradientDrawable().apply { cornerRadius = context.dpToDimension(21f); setColor(-1) }
        )
        val on = item.isChecked
        addView(ImageView(context).apply {
            setImageDrawable(face(context, item, on))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, context.dpToDimensionPixelSize(64f).let { LinearLayout.LayoutParams(it, it) })
        addView(TextView(context, null, 0, R.style.Widget_Ordo_Klang_Text).apply {
            text = item.title
            setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener { onClick(item) }
        springOnTouch()
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = (if (item.isCheckable) CheckBox::class.java else Button::class.java).name
            }
        })
        if (item.isCheckable) ViewCompat.setStateDescription(
            this, context.getString(if (on) R.string.audio_sound_on else R.string.audio_sound_off)
        )
    }

    /** A switch that is on glows; off it is only its coloured symbol on glass. */
    private fun face(context: Context, item: MenuItem, on: Boolean): Drawable {
        val tone = toneOf(item).tone()
        val icon = item.icon?.constantState?.newDrawable(context.resources) ?: item.icon
        if (!item.isCheckable || on) return inset(context, OrbDrawable(context, tone, icon, glow = on), if (on) 0f else 8f)
        icon?.mutate()?.setTint(if (context.isDarkScreen) tone.light else tone.deep)
        val shown = context.asShown()
        return inset(context, LayerDrawable(arrayOf(GlassDrawable(shown, shown.dpToDimension(24f)), icon ?: ColorDrawable(0))).apply {
            val size = context.dpToDimensionPixelSize(24f)
            setLayerSize(1, size, size)
            setLayerGravity(1, Gravity.CENTER)
        }, 8f)
    }

    private fun inset(context: Context, face: Drawable, dp: Float) =
        android.graphics.drawable.InsetDrawable(face, context.dpToDimensionPixelSize(dp))

    /** Every tool its own colour; VideoSeekPro's entries have no fixed id and go by their place in the menu. */
    private fun toneOf(item: MenuItem): StudioTone = when (item.itemId) {
        R.id.actionSound -> StudioTone.ORANGE
        R.id.actionAudioTrack -> StudioTone.VIOLET
        R.id.actionSubtitles -> StudioTone.CYAN
        R.id.actionPictureAdjust -> StudioTone.PINK
        R.id.actionPictureEnhance -> StudioTone.GOLD
        R.id.actionSignalPath -> StudioTone.GREEN
        R.id.actionSpeed -> StudioTone.GOLD
        R.id.actionSleepTimer -> StudioTone.VIOLET
        R.id.actionPip -> StudioTone.PINK
        R.id.actionFileInfo -> StudioTone.BLUE
        R.id.actionShowInFolder -> StudioTone.GOLD
        R.id.actionOpenWith -> StudioTone.CYAN
        R.id.actionDelete -> StudioTone.RED
        else -> when (item.order) {
            41 -> StudioTone.BLUE
            42 -> StudioTone.CYAN
            43 -> StudioTone.GREEN
            else -> StudioTone.VIOLET
        }
    }
}
