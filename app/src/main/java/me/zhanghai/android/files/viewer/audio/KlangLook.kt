/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AudioSoundSettingsSheetBinding
import me.zhanghai.android.files.databinding.HeadphonesSheetBinding
import me.zhanghai.android.files.databinding.KlangEffectCardBinding
import me.zhanghai.android.files.databinding.KlangPresetTileBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The Sound sheet and its headphone sheet in the new design: flat cards on a neutral ground, controls without a colour of their own, preset cards with a
 * big curve. It dresses the views the sheets have built; every control stays the sheet's.
 */
internal class KlangLook(private val context: Context) {
    private val display: Typeface? = ResourcesCompat.getFont(context, R.font.ordo_display)
    fun dress(binding: AudioSoundSettingsSheetBinding, sheet: View) {
        backdrop(sheet)
        header(binding.close.parent as ViewGroup)
        indent(binding.effectStatus)
        panel(binding.equalizerStage, 16f)
        for (card in listOf(
            binding.fineTuneCard, binding.normalizationCard, binding.balanceCard, binding.monoCard, binding.headphonePackCard,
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
        row.findViewById<View>(R.id.close).setBackgroundResource(R.drawable.music_glass_circle)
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

    /** A card's sign in the middle of a round pane; it keeps its tint, the screen's accent. */
    private fun sign(view: ImageView) {
        val size = context.dpToDimensionPixelSize(SIGN_COLUMN_DP)
        view.layoutParams = view.layoutParams.apply { width = size; height = size }
        view.scaleType = ImageView.ScaleType.CENTER
        view.setBackgroundResource(R.drawable.music_glass_circle)
    }

    private fun switches(view: View) {
        if (view is SwitchCompat) view.springOnTouch()
        if (view is ViewGroup) view.children.forEach(::switches)
    }

    private fun firstImage(view: View): ImageView? = when (view) {
        is ImageView -> view
        is ViewGroup -> view.children.firstNotNullOfOrNull(::firstImage)
        else -> null
    }

    /** A preset card: big enough that its curve is the picture. */
    fun createTile(tile: KlangPresetTileBinding, curve: PresetCurveDrawable) {
        curve.filled = true
        tile.root.layoutParams = LinearLayout.LayoutParams(
            context.dpToDimensionPixelSize(122), ViewGroup.LayoutParams.WRAP_CONTENT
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
        val primary = MaterialColors.getColor(tile.root, androidx.appcompat.R.attr.colorPrimary)
        panel(tile.root, 16f)
        if (selected) {
            tile.root.strokeColor = primary
            tile.root.strokeWidth = context.dpToDimensionPixelSize(2)
        }
        curve.setColor(primary)
        tile.name.setTextColor(MaterialColors.getColor(tile.root, com.google.android.material.R.attr.colorOnSurface))
        tile.check.imageTintList = android.content.res.ColorStateList.valueOf(primary)
        tile.check.isVisible = selected
        if (selected && animate && Motion.any) {
            tile.root.scaleX = 0.94f
            tile.root.scaleY = 0.94f
            tile.root.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(OvershootInterpolator(2f)).start()
        }
    }

    companion object {
        /** Whatever the cover's colour behind a sheet is, its controls are neutral. */
        fun neutral(inflater: LayoutInflater): LayoutInflater =
            inflater.cloneInContext(ContextThemeWrapper(inflater.context, R.style.ThemeOverlay_Ordo_MusicStudio_Sheet))

        private const val SIGN_COLUMN_DP = 48
        private const val GRID_HALF_GAP_DP = 7
    }
}
