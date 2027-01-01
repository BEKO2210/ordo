/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AudioSoundSettingsSheetBinding
import me.zhanghai.android.files.databinding.HeadphonesSheetBinding
import me.zhanghai.android.files.databinding.KlangEffectCardBinding
import me.zhanghai.android.files.databinding.KlangPresetTileBinding
import me.zhanghai.android.files.databinding.KlangStepperRowBinding
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The Sound sheet and its headphone sheet in the new design: flat cards on a neutral ground, controls in the player's accent, preset cards with a
 * big curve. It dresses the views the sheets have built; every control stays the sheet's.
 */
internal class KlangLook(private val context: Context, accent: Int? = null) {
    // The player's accent, as it reads on the sheet's neutral ground; without a player the strongest neutral.
    private val accent = accent?.let { readable(it, ContextCompat.getColor(context, R.color.music_panel)) }
        ?: ContextCompat.getColor(context, R.color.music_play)

    private val display: Typeface? = ResourcesCompat.getFont(context, R.font.ordo_display)
    fun dress(binding: AudioSoundSettingsSheetBinding, sheet: View) {
        backdrop(sheet)
        header(binding.close.parent as ViewGroup)
        indent(binding.effectStatus)
        binding.equalizerCurve.tint = accent
        ((binding.equalizerReset.parent as ViewGroup).getChildAt(0) as TextView).setText(R.string.music_curve_hint)
        // What goes on below fades out instead of being cut.
        // Three whole cards stand in the row and the next one looks in at the edge: nothing to fade.
        (binding.presets.parent as View).isHorizontalFadingEdgeEnabled = false
        for (pane in listOfNotNull<View>(
            binding.root, sheet.findViewById(R.id.klangLeftPane), sheet.findViewById(R.id.klangRightPane)
        )) {
            pane.isVerticalFadingEdgeEnabled = true
            pane.setFadingEdgeLength(context.dpToDimensionPixelSize(34))
        }
        // First what everybody understands (toneRows); the curve is the first thing under "Fine-tune".
        (binding.equalizerStage.parent as ViewGroup).removeView(binding.equalizerStage)
        binding.fineTuneContent.addView(binding.equalizerStage, 0)
        binding.equalizerStage.setCardBackgroundColor(Color.TRANSPARENT)
        binding.equalizerStage.strokeWidth = 0
        (binding.equalizerStage.getChildAt(0)).setPadding(0, 0, 0, context.dpToDimensionPixelSize(8))
        for (card in listOf(
            binding.fineTuneCard, binding.boostCard.root, binding.normalizationCard, binding.balanceCard, binding.monoCard, binding.headphonePackCard,
            binding.speedCard, binding.sleepCard, binding.skipCard, binding.focusCard, binding.headphonesCard,
            binding.bitPerfectCard
        )) card(card)
        for (effect in listOf(
            binding.bassCard, binding.crossfeedCard, binding.widthCard, binding.reverbCard, binding.warmthCard,
            binding.clarityCard, binding.highsCard
        )) effect(effect)
        // In two panes the views stand in other columns than in the layout, so the parent is asked.
        val columns = listOf(binding.equalizerControls, binding.effectsSection, binding.normalizationCard.parent as ViewGroup)
        columns.forEach(::headings)
        for (grid in listOf(binding.effectsGrid, binding.playbackGrid)) {
            for (card in grid.children) margins(card, GRID_HALF_GAP_DP)
            margins(grid, -GRID_HALF_GAP_DP)
        }
        for (card in listOf(
            binding.balanceCard, binding.monoCard, binding.headphonePackCard, binding.skipCard, binding.focusCard,
            binding.headphonesCard, binding.bitPerfectCard
        )) (card.layoutParams as ViewGroup.MarginLayoutParams).topMargin = context.dpToDimensionPixelSize(2 * GRID_HALF_GAP_DP)
    }

    /** The card with the three plain controls, above the presets; one row for each [KlangMath.Tone]. */
    fun toneRows(binding: AudioSoundSettingsSheetBinding): Map<KlangMath.Tone, KlangStepperRowBinding> {
        val inflater = LayoutInflater.from(binding.presets.context)
        val side = context.resources.getDimensionPixelSize(R.dimen.klang_space_lg)
        val card = LinearLayout(inflater.context).apply {
            id = R.id.toneCard
            orientation = LinearLayout.VERTICAL
            background = musicPanel(context, context.dpToDimension(16f))
            val air = context.dpToDimensionPixelSize(8)
            setPadding(side, air, side, air)
        }
        val column = binding.equalizerControls.parent as ViewGroup
        column.addView(card, column.indexOfChild(binding.equalizerControls))
        return KlangMath.Tone.entries.associateWith { KlangStepperRowBinding.inflate(inflater, card, true) }
    }

    fun dress(binding: HeadphonesSheetBinding) {
        backdrop(binding.root)
        card(binding.surroundCard)
        card(binding.quietCard)
        card(binding.correctionCard)
    }

    /** The same neutral ground as the library; [roundTop] cuts it to the sheet's corners. */
    private fun backdrop(sheet: View) {
        sheet.setBackgroundColor(ContextCompat.getColor(context, R.color.music_backdrop))
    }

    /** Call it once the dialog is shown: the sheet's upper corners in the new roundness. */
    fun roundTop(sheet: View) {
        val radius = context.dpToDimension(26f)
        sheet.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, (view.height + radius).toInt(), radius)
        }
        sheet.clipToOutline = true
    }

    private fun header(row: ViewGroup) {
        sign(row.getChildAt(0) as ImageView)
        (row.getChildAt(1) as TextView).apply {
            typeface = this@KlangLook.display
            textSize = 26f
        }
        // The switch belongs to the name; the way out stands alone at the end.
        row.getChildAt(1).layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = context.dpToDimensionPixelSize(13) }
        val close = row.findViewById<View>(R.id.close)
        close.setBackgroundResource(R.drawable.music_glass_circle)
        row.addView(View(context), row.indexOfChild(close), LinearLayout.LayoutParams(0, 1, 1f))
        switches(row)
    }

    private fun indent(view: View) {
        (view.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
            context.dpToDimensionPixelSize(SIGN_COLUMN_DP) + context.resources.getDimensionPixelSize(R.dimen.klang_space_sm)
    }

    private fun headings(group: ViewGroup) {
        // Only the section headings stand in these columns without an id.
        for (view in group.children.filterIsInstance<TextView>().filter { it.id == View.NO_ID }) {
            view.typeface = display
            view.textSize = 17f
            view.setTextColor(MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface))
            view.setCompoundDrawablesRelative(null, null, null, null)
            val margins = view.layoutParams as ViewGroup.MarginLayoutParams
            margins.topMargin = minOf(margins.topMargin, context.resources.getDimensionPixelSize(R.dimen.phi_34))
        }
    }

    private fun margins(view: View, dp: Int) {
        val size = if (dp < 0) -context.dpToDimensionPixelSize(-dp) else context.dpToDimensionPixelSize(dp)
        (view.layoutParams as ViewGroup.MarginLayoutParams).apply {
            setMargins(size, size, size, size)
            // The layout set start and end, which win over left and right.
            marginStart = size
            marginEnd = size
        }
    }

    private fun panel(card: MaterialCardView, radiusDp: Float) {
        val radius = context.dpToDimension(radiusDp)
        card.radius = radius
        card.setCardBackgroundColor(Color.TRANSPARENT)
        card.strokeWidth = 0
        card.getChildAt(0).background = musicPanel(context, radius)
    }

    private fun card(card: MaterialCardView) {
        panel(card, 16f)
        firstImage(card)?.let(::sign)
        switches(card)
    }

    private fun effect(effect: KlangEffectCardBinding) {
        panel(effect.root, 16f)
        // The ring shows how strong the effect is: larger and finer, with the sign in its middle.
        val column = context.dpToDimensionPixelSize(SIGN_COLUMN_DP)
        (effect.ring.parent as View).layoutParams.apply { width = column; height = column }
        effect.ring.indicatorSize = context.dpToDimensionPixelSize(44)
        effect.ring.trackThickness = context.dpToDimensionPixelSize(3)
        switches(effect.root)
    }

    /** The ring only wears the accent while its effect works. */
    fun showStrength(effect: KlangEffectCardBinding, active: Boolean) = effect.ring.setIndicatorColor(
        if (active) accent else MaterialColors.getColor(effect.root, com.google.android.material.R.attr.colorOutline)
    )

    /** A card's sign in the middle of a round pane; it keeps its tint, the screen's accent. */
    private fun sign(view: ImageView) {
        val size = context.dpToDimensionPixelSize(SIGN_COLUMN_DP)
        view.layoutParams = view.layoutParams.apply { width = size; height = size }
        view.scaleType = ImageView.ScaleType.CENTER
        view.setBackgroundResource(R.drawable.music_glass_circle)
    }

    private fun checkedColor(colors: ColorStateList?, @ColorInt checked: Int): ColorStateList {
        val state = intArrayOf(android.R.attr.state_checked, android.R.attr.state_enabled)
        val off = colors?.getColorForState(intArrayOf(android.R.attr.state_enabled), Color.GRAY) ?: Color.GRAY
        return ColorStateList(arrayOf(state, intArrayOf()), intArrayOf(checked, off))
    }

    private fun switches(view: View) {
        if (view is SwitchCompat) {
            view.springOnTouch()
            view.trackTintList = checkedColor(view.trackTintList, accent)
            view.thumbTintList = checkedColor(view.thumbTintList, onTile(accent))
        }
        if (view is KlangPictureView) view.tint = accent
        if (view is ViewGroup) view.children.forEach(::switches)
    }

    private fun firstImage(view: View): ImageView? = when (view) {
        is ImageView -> view
        is ViewGroup -> view.children.firstNotNullOfOrNull(::firstImage)
        else -> null
    }

    // Three whole cards stand beside each other on a phone.
    private fun tileWidth(): Int {
        val res = context.resources
        val sheet = minOf(res.displayMetrics.widthPixels, res.getDimensionPixelSize(R.dimen.klang_sheet_max_width))
        val room = sheet - 2 * res.getDimensionPixelSize(R.dimen.klang_space_lg) - 2 * res.getDimensionPixelSize(R.dimen.klang_space_sm)
        return minOf(room / 3, context.dpToDimensionPixelSize(122))
    }

    /** A preset card: big enough that its curve is the picture. */
    fun createTile(tile: KlangPresetTileBinding, curve: PresetCurveDrawable) {
        curve.filled = true
        tile.root.layoutParams = LinearLayout.LayoutParams(
            tileWidth(), ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = context.resources.getDimensionPixelSize(R.dimen.klang_space_sm) }
        (tile.root.getChildAt(0) as LinearLayout).apply {
            layoutParams = layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
            val space = context.dpToDimensionPixelSize(10)
            setPadding(space, space, space, space)
        }
        tile.curve.scaleType = ImageView.ScaleType.FIT_XY
        tile.curve.layoutParams = tile.curve.layoutParams.apply {
            width = ViewGroup.LayoutParams.MATCH_PARENT
            height = context.dpToDimensionPixelSize(55)
        }
        tile.name.textSize = 13f
        (tile.name.layoutParams as ViewGroup.MarginLayoutParams).topMargin = context.dpToDimensionPixelSize(5)
        tile.root.springOnTouch()
    }

    fun showTile(tile: KlangPresetTileBinding, curve: PresetCurveDrawable, selected: Boolean, animate: Boolean) {
        panel(tile.root, 16f)
        if (selected) {
            tile.root.strokeColor = accent
            tile.root.strokeWidth = context.dpToDimensionPixelSize(2)
            tile.root.getChildAt(0).background = GradientDrawable().apply {
                cornerRadius = tile.root.radius
                setColor(ColorUtils.setAlphaComponent(accent, 0x38))
            }
        }
        curve.setColor(if (selected) accent else MaterialColors.getColor(tile.root, com.google.android.material.R.attr.colorOnSurfaceVariant))
        tile.name.setTextColor(MaterialColors.getColor(tile.root, com.google.android.material.R.attr.colorOnSurface))
        tile.name.typeface = Typeface.create(tile.name.typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
        if (selected && animate && Motion.any) {
            tile.root.scaleX = 0.94f
            tile.root.scaleY = 0.94f
            tile.root.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(OvershootInterpolator(2f)).start()
        }
    }

    companion object {
        /** The theme of the sheets over the player: neutral; the one accent comes from the player. */
        fun neutral(inflater: LayoutInflater): LayoutInflater =
            inflater.cloneInContext(ContextThemeWrapper(inflater.context, R.style.ThemeOverlay_Ordo_MusicStudio_Sheet))

        private const val SIGN_COLUMN_DP = 48
        private const val GRID_HALF_GAP_DP = 7
    }
}
