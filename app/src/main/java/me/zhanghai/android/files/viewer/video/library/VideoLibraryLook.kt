/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.library

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMargins
import androidx.core.view.updateMarginsRelative
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoLauncherActivityBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.video.asGlassBar
import me.zhanghai.android.files.viewer.video.asGlassPill
import me.zhanghai.android.files.viewer.video.asNight
import me.zhanghai.android.files.viewer.video.asPrimaryPill
import me.zhanghai.android.files.viewer.video.asShown
import me.zhanghai.android.files.viewer.video.fadeEnds
import me.zhanghai.android.files.viewer.video.filmGlass
import me.zhanghai.android.files.viewer.video.isDarkScreen
import me.zhanghai.android.files.viewer.video.videoPaper
import me.zhanghai.android.files.viewer.video.videoTone

/**
 * How Ordo Video's library looks in the new design: calm paper, the last film as a wide card, large pictures. It
 * only dresses the views of VideoLauncherActivity, which keeps what they show and do; the classic design never creates it.
 */
internal class VideoLibraryLook(private val activity: Activity, private val binding: VideoLauncherActivityBinding) {
    private val night = activity.asNight()
    private val play = activity.videoTone
    private val dark = activity.isDarkScreen
    private val shown = activity.asShown()

    private var side = activity.resources.getDimensionPixelSize(R.dimen.space_gutter)

    init {
        // On the window, so that it reaches under the system bars.
        activity.window.setBackgroundDrawable(ColorDrawable(activity.videoPaper))
        // Only as much as takes the hard edge away: a longer one greyed out headlines and names.
        binding.recyclerView.setFadingEdgeLength(activity.dpToDimensionPixelSize(8f))
        binding.root.background = null
        binding.toolbar.apply {
            layoutParams.height = activity.dpToDimensionPixelSize(68f)
            // The buttons stand in the middle of this height.
            minimumHeight = layoutParams.height
            asGlassBar(28f, overFilm = false) { side - activity.dpToDimensionPixelSize(4f) }
        }
        align(side)
        binding.folderScroller.apply { setPadding(paddingLeft, 0, paddingRight, activity.dpToDimensionPixelSize(5f)) }
        binding.folderScroller.fadeEnds()
        binding.folders.chipSpacingHorizontal = activity.dpToDimensionPixelSize(8f)
        binding.accessButton.asPrimaryPill()
        binding.emptyGroup.addView(ImageView(activity).apply {
            setImageDrawable(OrbDrawable(activity, play, ContextCompat.getDrawable(activity, R.drawable.video_icon_white_24dp)))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, 0, activity.dpToDimensionPixelSize(89f).let { size ->
            LinearLayout.LayoutParams(size, size).apply { bottomMargin = activity.dpToDimensionPixelSize(21f) }
        })
    }

    /** The title and the buttons stand over the edges of the cards, [side] px from the screen's. */
    fun align(side: Int) {
        this.side = side
        binding.toolbar.setContentInsetsRelative(side, 0)
    }

    fun folderChip(chip: Chip) = chip.asGlassPill()

    fun section(heading: TextView) {
        heading.setTextAppearance(R.style.TextAppearance_Ordo_Display_Section)
        heading.setPadding(0, activity.dpToDimensionPixelSize(16f), 0, activity.dpToDimensionPixelSize(10f))
    }

    /** The menu's symbols are lines, like the magnifier among them. */
    fun menu(menu: Menu) {
        menu.findItem(R.id.actionSettings)?.setIcon(R.drawable.settings_line_icon_24dp)
    }

    /**
     * How wide the [count] cards of a shelf are: they fill the row when all fit, else the next one looks in by [PEEK], so that
     * the row reads as one to push. One card at a time on a phone, two [small] ones; more on a wide screen.
     */
    fun shelfCardWidth(screen: Int, side: Int, count: Int, small: Boolean): Int {
        val gap = activity.resources.getDimensionPixelSize(R.dimen.phi_13)
        val content = screen - 2 * side
        val fit = maxOf(if (small) 2 else 1, content / activity.dpToDimensionPixelSize(CARD))
        return if (count <= fit) (content - gap * (fit - 1)) / fit
        else (screen - side - gap * fit - activity.dpToDimensionPixelSize(PEEK)) / fit
    }

    /** The wide card of the last film; [root] is a video_library_hero. */
    fun hero(root: View) {
        root.findViewById<ImageView>(R.id.heroPlay)
            .setImageDrawable(OrbDrawable(activity, play, ContextCompat.getDrawable(activity, R.drawable.play_icon_24dp)))
        dress(root, 21f)
        (root.layoutParams as ViewGroup.MarginLayoutParams).updateMargins(
            bottom = activity.dpToDimensionPixelSize(10f)
        )
    }

    /** Beside the last film on a wide screen: the same card, as high as its place and without the big button. */
    fun beside(root: View) {
        hero(root)
        root.findViewById<View>(R.id.heroPlay).visibility = View.GONE
        val words = root.findViewById<View>(R.id.heroText)
        words.minimumHeight = 0
        words.setPadding(words.paddingLeft, 0, words.paddingLeft, words.paddingBottom)
        // All of them down to the words fill the place.
        var view = words
        while (true) {
            view.layoutParams = view.layoutParams.apply { height = ViewGroup.LayoutParams.MATCH_PARENT }
            if (view === root) break
            view = view.parent as View
        }
    }

    /** A picture with its two lines: a video_library_item, or with [row] a video_library_row. */
    fun card(root: View, row: Boolean) {
        val radius = 12f
        val picture = (root as ViewGroup).getChildAt(0) as MaterialCardView
        picture.radius = activity.dpToDimension(radius)
        picture.strokeWidth = activity.dpToDimensionPixelSize(1f)
        picture.setStrokeColor(if (dark) 0x29FFFFFF else 0x145B6B8A)
        picture.setCardBackgroundColor(if (dark) 0x1FFFFFFF else 0xB3FFFFFF.toInt())
        dress(root, radius)
        if (row) {
            // Across the width the picture and its words lie on one pane.
            root.background = LayerDrawable(arrayOf(GlassDrawable(shown, activity.dpToDimension(20f)), root.background))
            val edge = activity.dpToDimensionPixelSize(8f)
            root.setPaddingRelative(edge, edge, activity.dpToDimensionPixelSize(13f), edge)
            root.minimumHeight = 0
            (root.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = activity.dpToDimensionPixelSize(10f)
        } else {
            root.setPadding(0, 0, 0, activity.dpToDimensionPixelSize(5f))
        }
        // Under the line and the time, which have to stand out from a bright picture too.
        val holder = root.findViewById<View>(R.id.duration).parent as ViewGroup
        holder.addView(
            View(activity).apply { setBackgroundResource(R.drawable.video_card_shade) }, 1,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dpToDimensionPixelSize(55f), Gravity.BOTTOM)
        )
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
        root.findViewById<TextView>(R.id.info).apply {
            updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = activity.dpToDimensionPixelSize(2f) }
            setTextColor(ColorUtils.setAlphaComponent(activity.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0xC7))
            fontFeatureSettings = "tnum"
        }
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
        root.findViewById<View>(R.id.unwatchedDot).backgroundTintList = ColorStateList.valueOf(play.light)
        root.findViewById<LinearProgressIndicator>(R.id.progress).apply {
            trackCornerRadius = activity.dpToDimensionPixelSize(2f)
            setIndicatorColor(play.light)
            trackColor = 0x66FFFFFF
            trackStopIndicatorSize = 0
            indicatorTrackGapSize = 0
        }
    }

    private companion object {
        /** What shows of the next card, and how wide a card of a shelf is at least on a wide screen (dp). */
        const val PEEK = 56f
        const val CARD = 280f
        const val BADGE_PANE = 0xB80E1014.toInt()
    }
}
