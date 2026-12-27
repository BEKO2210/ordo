/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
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
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.MasonryLayout
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.audio.KlangSheet

/** Shows this sheet of Ordo Video; in the new design its cards are glass. */
internal fun KlangSheet.showVideoSheet() {
    if (!Settings.isNewDesign) return show()
    val look = VideoSheetLook(context)
    look.dress(body.rootView)
    show()
    look.dressSheet(dialog)
}

/**
 * The glass language of Ordo Video's sheets in the new design. It dresses the finished views of a sheet (cards, choices,
 * switches, symbols) by what they are, so every sheet keeps its content, ids and behaviour from the classic one.
 */
internal class VideoSheetLook(private val context: Context) {
    private val dark = context.isDarkScreen
    private val shown = context.asShown()
    private val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private val voice = ResourcesCompat.getFont(context, R.font.ordo_display)
    private val tone = context.videoTone
    @ColorInt
    private val mark = context.videoAccent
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
            is HorizontalScrollView -> view.fadeEnds()
            is MaterialSwitch -> view.apply {
                trackTintList = checkedColors(tone.deep, ColorUtils.setAlphaComponent(ink, 0x2E))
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
                backgroundTintList = colors(tone.deep, ColorUtils.setAlphaComponent(ink, 0x14), 0)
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

    /** The sheet's own symbol is an orb, the others only take the colour. */
    private fun dressSymbol(symbol: ImageView) {
        val icon = symbol.drawable ?: return
        if (symbol.imageTintList == null) return
        if (headed) {
            symbol.imageTintList = ColorStateList.valueOf(mark)
            return
        }
        headed = true
        symbol.imageTintList = null
        symbol.scaleType = ImageView.ScaleType.FIT_CENTER
        symbol.setImageDrawable(OrbDrawable(context, tone, icon.mutate()))
        symbol.layoutParams = symbol.layoutParams.apply { height = width }
    }

    /** The sheet's own surface: round shoulders, one calm colour. */
    fun dressSheet(dialog: Dialog) {
        val sheet = dialog.findViewById<ViewGroup>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        val radius = context.dpToDimension(28f)
        sheet.background = MaterialShapeDrawable(
            ShapeAppearanceModel.builder().setTopLeftCorner(CornerFamily.ROUNDED, radius).setTopRightCorner(CornerFamily.ROUNDED, radius).build()
        ).apply {
            // The sheet's tint would colour this one too.
            sheet.backgroundTintList = null
            fillColor = ColorStateList.valueOf(if (dark) 0xFF1A1D22.toInt() else context.videoPaper)
        }
    }
}

/**
 * The entries of ⋮ › More as tiles in the new design: the symbol on a round pane with the name under it, up to four beside each
 * other, as many as leave every word whole. What is switched on is filled with the accent; deleting stands apart, in red.
 */
internal object VideoMoreTiles {
    fun add(sheet: KlangSheet, card: LinearLayout, items: List<MenuItem>, onClick: (MenuItem) -> Unit) {
        val context = sheet.context
        val side = context.dpToDimensionPixelSize(8f)
        card.setPadding(side, side, side, side)
        // The heading over the first letters of a sheet's title.
        card.getChildAt(0).updatePaddingRelative(start = side)
        val (deleting, others) = items.partition { it.itemId == R.id.actionDelete }
        val tiles = others.map { tile(context, it, onClick) }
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
        for (item in deleting) {
            card.addView(View(context).apply {
                setBackgroundColor(ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0x1F))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dpToDimensionPixelSize(1f)).apply { setMargins(side, side, side, side) })
            card.addView(tile(context, item, onClick).also(::asRow).apply {
                setPadding(side, 0, side, 0)
                (getChildAt(1) as TextView).setTextColor(deleting(context))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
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
        }, context.dpToDimensionPixelSize(56f).let { LinearLayout.LayoutParams(it, it) })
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

    /** What is switched on is an orb in the accent, everything else its symbol on glass. */
    private fun face(context: Context, item: MenuItem, on: Boolean): Drawable {
        val icon = (item.icon?.constantState?.newDrawable(context.resources) ?: item.icon)?.mutate()
        if (on) return inset(context, OrbDrawable(context, context.videoTone, icon), 4f)
        icon?.setTint(if (item.itemId == R.id.actionDelete) deleting(context) else context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
        val shown = context.asShown()
        return inset(context, LayerDrawable(arrayOf(GlassDrawable(shown, shown.dpToDimension(24f)), icon ?: ColorDrawable(0))).apply {
            val pane = context.dpToDimensionPixelSize(48f)
            val size = context.dpToDimensionPixelSize(22f)
            setLayerSize(0, pane, pane)
            setLayerSize(1, size, size)
            setLayerGravity(1, Gravity.CENTER)
        }, 4f)
    }

    @ColorInt
    private fun deleting(context: Context): Int = if (context.isDarkScreen) 0xFFF87171.toInt() else 0xFFB91C1C.toInt()

    private fun inset(context: Context, face: Drawable, dp: Float) =
        android.graphics.drawable.InsetDrawable(face, context.dpToDimensionPixelSize(dp))
}
