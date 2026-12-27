/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.library

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMargins
import androidx.core.view.updateMarginsRelative
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoLauncherActivityBinding
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.video.asGlassBar
import me.zhanghai.android.files.viewer.video.asGlassPill
import me.zhanghai.android.files.viewer.video.asNight
import me.zhanghai.android.files.viewer.video.asPrimaryPill
import me.zhanghai.android.files.viewer.video.filmGlass
import me.zhanghai.android.files.viewer.video.isDarkScreen

/**
 * How Ordo Video's library looks in the new design: glass over soft light, the last film as a wide card, large pictures. It
 * only dresses the views of VideoLauncherActivity, which keeps what they show and do; the classic design never creates it.
 */
internal class VideoLibraryLook(private val activity: Activity, private val binding: VideoLauncherActivityBinding) {
    private val night = activity.asNight()
    private val play = StudioTone.ORANGE.tone()
    private val dark = activity.isDarkScreen

    private var side = activity.resources.getDimensionPixelSize(R.dimen.space_gutter)

    init {
        // On the window, so that it reaches under the system bars.
        activity.window.setBackgroundDrawable(AmbientDrawable(activity))
        binding.root.background = null
        binding.toolbar.apply {
            layoutParams.height = activity.dpToDimensionPixelSize(68f)
            // The buttons stand in the middle of this height.
            minimumHeight = layoutParams.height
            asGlassBar(28f, overFilm = false) { side - activity.dpToDimensionPixelSize(5f) }
        }
        align(side)
        binding.folderScroller.apply { setPadding(paddingLeft, 0, paddingRight, activity.dpToDimensionPixelSize(5f)) }
        binding.folders.chipSpacingHorizontal = activity.dpToDimensionPixelSize(8f)
        binding.accessButton.asPrimaryPill()
        binding.emptyGroup.addView(ImageView(activity).apply {
            setImageDrawable(OrbDrawable(activity, play, ContextCompat.getDrawable(activity, R.drawable.video_icon_white_24dp), glow = true))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, 0, activity.dpToDimensionPixelSize(105f).let { size ->
            LinearLayout.LayoutParams(size, size).apply { bottomMargin = activity.dpToDimensionPixelSize(13f) }
        })
    }

    /** The title and the buttons stand over the edges of the cards, [side] px from the screen's. */
    fun align(side: Int) {
        this.side = side
        binding.toolbar.setContentInsetsRelative(side, 0)
    }

    fun folderChip(chip: Chip) = chip.asGlassPill()

    fun section(heading: TextView) = heading.setTextAppearance(R.style.TextAppearance_Ordo_Display_Section)

    /** The wide card of the last film; [root] is a video_library_hero. */
    fun hero(root: View) {
        root.findViewById<TextView>(R.id.heroLabel).setTextColor(play.light)
        root.findViewById<ImageView>(R.id.heroPlay)
            .setImageDrawable(OrbDrawable(activity, play, ContextCompat.getDrawable(activity, R.drawable.play_icon_24dp), glow = true))
        dress(root, 26f)
        (root.layoutParams as ViewGroup.MarginLayoutParams).updateMargins(
            top = activity.dpToDimensionPixelSize(13f), bottom = activity.dpToDimensionPixelSize(13f)
        )
    }

    /** A picture with its two lines: a video_library_item, or with [row] a video_library_row. */
    fun card(root: View, row: Boolean) {
        val radius = if (row) 16f else 21f
        val picture = (root as ViewGroup).getChildAt(0) as MaterialCardView
        picture.radius = activity.dpToDimension(radius)
        picture.strokeWidth = activity.dpToDimensionPixelSize(1f)
        picture.setStrokeColor(if (dark) 0x29FFFFFF else 0x145B6B8A)
        picture.setCardBackgroundColor(if (dark) 0x1FFFFFFF else 0xB3FFFFFF.toInt())
        dress(root, radius)
        // The line stays inside the round corners; the length keeps above it.
        root.findViewById<View>(R.id.progress).updateLayoutParams<FrameLayout.LayoutParams> {
            val side = activity.dpToDimensionPixelSize(13f)
            updateMarginsRelative(side, 0, side, activity.dpToDimensionPixelSize(7f))
        }
        root.findViewById<View>(R.id.duration).updateLayoutParams<FrameLayout.LayoutParams> {
            gravity = Gravity.BOTTOM or Gravity.END
            updateMarginsRelative(0, 0, activity.dpToDimensionPixelSize(8f), activity.dpToDimensionPixelSize(16f))
        }
        root.findViewById<TextView>(R.id.title).apply {
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            letterSpacing = 0f
        }
        root.findViewById<TextView>(R.id.info).updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = 0 }
    }

    /** What every card shares: the round touch, the glass badge of its length and the progress line. */
    private fun dress(root: View, radiusDp: Float) {
        val radius = activity.dpToDimension(radiusDp)
        root.background = RippleDrawable(
            ColorStateList.valueOf(activity.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight)), null,
            GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        )
        root.springOnTouch()
        root.findViewById<TextView>(R.id.duration).apply {
            backgroundTintList = null
            background = filmGlass(night, 10f, BADGE_PANE)
            val side = activity.dpToDimensionPixelSize(8f)
            val above = activity.dpToDimensionPixelSize(2f)
            setPaddingRelative(side, above, side, above)
        }
        root.findViewById<LinearProgressIndicator>(R.id.progress).apply {
            trackCornerRadius = activity.dpToDimensionPixelSize(2f)
            setIndicatorColor(play.light)
            trackColor = 0x66FFFFFF
            trackStopIndicatorSize = 0
            indicatorTrackGapSize = 0
        }
    }

    private companion object {
        const val BADGE_PANE = 0xB80A0F1C.toInt()
    }
}
