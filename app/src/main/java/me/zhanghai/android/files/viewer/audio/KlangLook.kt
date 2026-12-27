/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.widget.SwitchCompat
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
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The Sound sheet and its headphone sheet in the new design: glass cards over soft light, an orb in its own tone for each
 * effect, preset cards with a big curve. It dresses the views the sheets have built; every control stays the sheet's.
 */
internal class KlangLook(private val context: Context) {
    private val display: Typeface? = ResourcesCompat.getFont(context, R.font.ordo_display)
    private val isNight = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

    /** The tone as a line on glass: light in the dark, deep on white. */
    @ColorInt
    private fun ink(tone: KindTone): Int = if (isNight) tone.light else tone.deep

    fun dress(binding: AudioSoundSettingsSheetBinding, sheet: View) {
        backdrop(sheet)
        header(binding.close.parent as ViewGroup, StudioTone.ORANGE)
        indent(binding.effectStatus)
        glass(binding.equalizerStage, 34f)
        for ((card, tone) in listOf(
            binding.fineTuneCard to StudioTone.BLUE, binding.normalizationCard to StudioTone.GREEN,
            binding.balanceCard to StudioTone.BLUE, binding.monoCard to StudioTone.CYAN,
            binding.headphonePackCard to StudioTone.VIOLET, binding.speedCard to StudioTone.ORANGE,
            binding.sleepCard to StudioTone.VIOLET, binding.skipCard to StudioTone.GOLD,
            binding.focusCard to StudioTone.PINK, binding.headphonesCard to StudioTone.CYAN,
            binding.bitPerfectCard to StudioTone.GREEN
        )) card(card, tone)
        for ((effect, tone) in listOf(
            binding.bassCard to StudioTone.ORANGE, binding.crossfeedCard to StudioTone.CYAN,
            binding.widthCard to StudioTone.BLUE, binding.reverbCard to StudioTone.VIOLET,
            binding.warmthCard to StudioTone.GOLD, binding.clarityCard to StudioTone.GREEN,
            binding.highsCard to StudioTone.PINK
        )) effect(effect, tone)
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
        card(binding.surroundCard, StudioTone.CYAN)
        card(binding.quietCard, StudioTone.GREEN)
        card(binding.correctionCard, StudioTone.VIOLET)
    }

    /** The light behind the glass; [roundTop] cuts it to the sheet's corners. */
    private fun backdrop(sheet: View) {
        sheet.background = AmbientDrawable(context)
    }

    /** Call it once the dialog is shown: the sheet's upper corners in the new roundness. */
    fun roundTop(sheet: View) {
        val radius = context.dpToDimension(34f)
        sheet.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, (view.height + radius).toInt(), radius)
        }
        sheet.clipToOutline = true
    }

    private fun header(row: ViewGroup, tone: StudioTone) {
        orb(row.getChildAt(0) as ImageView, tone.tone())
        (row.getChildAt(1) as TextView).apply {
            typeface = this@KlangLook.display
            textSize = 26f
        }
        row.findViewById<View>(R.id.close).setBackgroundResource(R.drawable.music_glass_circle)
        switches(row)
    }

    private fun indent(view: View) {
        (view.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
            context.dpToDimensionPixelSize(ORB_COLUMN_DP) + context.resources.getDimensionPixelSize(R.dimen.klang_space_sm)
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
        (view.layoutParams as ViewGroup.MarginLayoutParams).setMargins(size, size, size, size)
    }

    private fun glass(card: MaterialCardView, radiusDp: Float, @ColorInt glow: Int? = null) {
        val radius = context.dpToDimension(radiusDp)
        card.radius = radius
        card.setCardBackgroundColor(Color.TRANSPARENT)
        card.strokeWidth = 0
        card.getChildAt(0).background = GlassDrawable(context, radius, glow, glowAt = 0.1f)
    }

    private fun card(card: MaterialCardView, tone: StudioTone) {
        glass(card, 26f)
        val colours = tone.tone()
        firstImage(card)?.let { orb(it, colours) }
        for (picture in pictures(card)) picture.tint = ink(colours)
        switches(card)
    }

    private fun effect(effect: KlangEffectCardBinding, tone: StudioTone) {
        val colours = tone.tone()
        glass(effect.root, 26f)
        val column = context.dpToDimensionPixelSize(ORB_COLUMN_DP)
        (effect.ring.parent as View).layoutParams.apply { width = column; height = column }
        effect.ring.indicatorSize = column
        effect.ring.trackThickness = context.dpToDimensionPixelSize(3)
        effect.ring.setIndicatorColor(ink(colours))
        orb(effect.icon, colours, inRing = true)
        effect.picture.tint = ink(colours)
        switches(effect.root)
    }

    private fun orb(view: ImageView, tone: KindTone, inRing: Boolean = false) {
        view.imageTintList = null
        view.setImageDrawable(OrbDrawable(context, tone, view.drawable))
        val size = context.dpToDimensionPixelSize(if (inRing) 36 else 40)
        view.layoutParams = view.layoutParams.apply {
            width = if (inRing) size else context.dpToDimensionPixelSize(ORB_COLUMN_DP)
            height = size
        }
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

    private fun pictures(view: View): List<KlangPictureView> = when (view) {
        is KlangPictureView -> listOf(view)
        is ViewGroup -> view.children.flatMap { pictures(it) }.toList()
        else -> emptyList()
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
        glass(tile.root, 26f, glow = primary.takeIf { selected })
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

    private companion object {
        const val ORB_COLUMN_DP = 48
        const val GRID_HALF_GAP_DP = 7
    }
}
