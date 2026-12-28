/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.library

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updateMarginsRelative
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VideoLauncherActivityBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.AspectRatioFrameLayout
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.video.GlassBar
import me.zhanghai.android.files.viewer.video.asGlassButton
import me.zhanghai.android.files.viewer.video.asGlassPill
import me.zhanghai.android.files.viewer.video.asPrimaryPill
import me.zhanghai.android.files.viewer.video.fadeEnds
import me.zhanghai.android.files.viewer.video.filmGlass
import me.zhanghai.android.files.viewer.video.isDarkScreen
import me.zhanghai.android.files.viewer.video.raisedPane
import me.zhanghai.android.files.viewer.video.videoInk
import me.zhanghai.android.files.viewer.video.videoPaper
import me.zhanghai.android.files.viewer.video.videoRaised
import me.zhanghai.android.files.viewer.video.videoTone

/**
 * How Ordo Video's library looks in the new design: the last film from edge to edge at the top, under a clear toolbar, and below
 * it large pictures on a calm screen. It only dresses and arranges the views of VideoLauncherActivity, which keeps what they show
 * and do; the classic design never creates it.
 */
internal class VideoLibraryLook(private val activity: Activity, private val binding: VideoLauncherActivityBinding) {
    private val ink = activity.videoInk
    private val paper = activity.videoPaper
    private val wide = activity.resources.configuration.screenWidthDp >= 600
    private val isTablet = activity.resources.configuration.smallestScreenWidthDp >= 600
    private val list = binding.recyclerView
    private val toolbar = binding.toolbar
    private var side = activity.resources.getDimensionPixelSize(R.dimen.space_gutter)
    private val bar: GlassBar
    /** Title and, when pinned, the folder chips share one ground; the soft edge sits under that stack. */
    private val header = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(paper)
    }

    /** Under the bar the list fades away instead of being cut through its words. */
    private val edge = View(activity).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(paper, paper, ColorUtils.setAlphaComponent(paper, 0)))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * On a low window the chips stay a row of the list and scroll away with the films, fading before the bar;
     * otherwise they pin under the title on the same ground.
     */
    val foldersScrollWithPage: Boolean
        get() = activity.resources.configuration.screenHeightDp < SHORT_WINDOW_DP

    init {
        // On the window, so that it reaches under the system bars.
        activity.window.setBackgroundDrawable(ColorDrawable(paper))
        binding.root.background = null
        // The list reaches up to the edge of the screen; the bar lies over it.
        binding.root.removeView(toolbar)
        binding.root.removeView(binding.folderScroller)
        val height = px(64f)
        // The buttons stand in the middle of this height.
        toolbar.minimumHeight = height
        toolbar.setBackgroundColor(paper)
        header.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
        (list.parent as FrameLayout).addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        (list.parent as FrameLayout).addView(edge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(21f)))
        bar = GlassBar(toolbar, if (wide) 32f else 28f) { side - px(4f) }
        bar.overFilm = false
        val onBarSize = { _: View, _: Int, _: Int, _: Int, _: Int, _: Int, _: Int, _: Int, _: Int ->
            list.post { list.invalidateItemDecorations() }
            sizeEdge()
            updateBar()
        }
        header.addOnLayoutChangeListener(onBarSize)
        binding.folderScroller.addOnLayoutChangeListener(onBarSize)
        list.isVerticalFadingEdgeEnabled = false
        list.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
                // Only the big picture goes under the bar; the offset grows with the chips and with a large font.
                if (parent.getChildAdapterPosition(view) == 0 && view.id != R.id.videoHero) outRect.top = barHeight()
            }
        })
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            // Also after every layout, with 0.
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = updateBar()
        })
        align(side)
        binding.folderScroller.fadeEnds()
        binding.folders.chipSpacingHorizontal = px(8f)
        binding.accessButton.asPrimaryPill()
        binding.emptyGroup.addView(ImageView(activity).apply {
            setImageDrawable(AppCompatResources.getDrawable(activity, R.drawable.video_icon_white_24dp)?.mutate()?.apply { setTint(ink) })
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(activity.videoRaised) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(px(26f), px(26f), px(26f), px(26f))
        }, 0, LinearLayout.LayoutParams(px(89f), px(89f)).apply { bottomMargin = px(21f) })
    }

    private fun px(dp: Float) = activity.dpToDimensionPixelSize(dp)

    /** Toolbar plus pinned chips when they sit in the bar; measured, so a missing row or a large font is included. */
    fun barHeight(): Int = header.height.takeIf { it > 0 } ?: toolbar.layoutParams.height

    /** Puts the folder chips under the title, or leaves them for a list row on a short window. */
    fun placeFolders() {
        val folders = binding.folderScroller
        if (!foldersScrollWithPage && folders.isVisible) {
            if (folders.parent !== header) {
                (folders.parent as? ViewGroup)?.removeView(folders)
                header.addView(folders)
            }
            folders.updatePadding(top = px(4f), bottom = px(8f))
        } else if (folders.parent === header) {
            header.removeView(folders)
        }
        sizeEdge()
        list.invalidateItemDecorations()
        updateBar()
    }

    private fun sizeEdge() {
        val tall = foldersScrollWithPage && binding.folderScroller.isVisible
        edge.layoutParams = edge.layoutParams.apply { height = px(if (tall) 55f else 21f) }
    }

    /** Clear while the big picture lies under it, else a plain bar: nothing of the list ever shows through. */
    private fun updateBar() {
        val hero = list.findViewHolderForAdapterPosition(0)?.itemView?.takeIf { it.id == R.id.videoHero }
        val over = hero != null && hero.bottom > 2 * toolbar.height && !toolbar.hasExpandedActionView()
        val solid = if (over) 0 else 255
        toolbar.background.alpha = solid
        header.background?.alpha = solid
        edge.translationY = barHeight().toFloat()
        edge.alpha = if (over || !list.canScrollVertically(-1)) 0f else 1f
        bar.overFilm = over
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars = !over && !activity.isDarkScreen
    }

    /** The screen's width belongs to the pictures: its margins do not grow with it, only a cutout or a bar beside it widens them. */
    fun margin(): Int {
        val beside = ViewCompat.getRootWindowInsets(binding.root)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            ?.let { maxOf(it.left, it.right) } ?: 0
        return maxOf(px(if (wide) 34f else 21f), if (beside == 0) 0 else beside + px(8f))
    }

    /** The title and the buttons stand over the edges of the cards, [side] px from the screen's. */
    fun align(side: Int) {
        this.side = side
        toolbar.setContentInsetsRelative(side, 0)
    }

    fun folderChip(chip: Chip) {
        chip.asGlassPill()
        if (isTablet) chip.textSize = 16f
    }

    /** The row of the list that holds the folders. */
    fun folderRow(): View = FrameLayout(activity).apply {
        layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setPadding(0, px(8f), 0, 0)
    }

    fun bindFolderRow(row: View) {
        val folders = binding.folderScroller
        if (folders.parent !== row) {
            (folders.parent as? ViewGroup)?.removeView(folders)
            (row as ViewGroup).addView(folders)
        }
        folders.updatePadding(top = 0, bottom = 0)
        // Its chips reach to the screen's edge while scrolling, aligned with the cards at rest.
        (row.layoutParams as ViewGroup.MarginLayoutParams).apply { marginStart = -side; marginEnd = -side }
    }

    fun section(heading: TextView) {
        heading.setTextAppearance(R.style.TextAppearance_Ordo_Display_Section)
        if (wide) heading.textSize = if (isTablet) 24f else 21f
        heading.setPadding(0, px(13f), 0, px(8f))
        heading.gravity = Gravity.BOTTOM
        heading.minHeight = px(48f)
        heading.compoundDrawablePadding = px(2f)
        heading.layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** With [open] the heading leads to everything of its shelf, and an arrow says so. */
    fun bindSection(heading: TextView, open: (() -> Unit)?) {
        val arrow = if (open == null) null else AppCompatResources.getDrawable(activity, R.drawable.video_seek_frame_ahead_icon_24dp)?.mutate()?.apply {
            setTint(ColorUtils.setAlphaComponent(ink, 0xCC))
            val size = px(24f)
            setBounds(0, 0, size, size)
        }
        heading.setCompoundDrawablesRelative(null, null, arrow, null)
        heading.setOnClickListener(open?.let { { _ -> it() } })
        heading.isClickable = open != null
    }

    /** The menu's symbols are lines, like the magnifier among them. */
    fun menu(menu: Menu) {
        menu.findItem(R.id.actionSettings)?.setIcon(R.drawable.settings_line_icon_24dp)
    }

    /** How many cards of a shelf fit beside each other: one on a phone, two [small] ones; more on a wide screen. */
    fun fitting(screen: Int, side: Int, small: Boolean): Int = maxOf(if (small) 2 else 1, (screen - 2 * side) / px(if (isTablet) TABLET_CARD else CARD))

    /** How wide the [count] cards of a shelf are: they fill the row when all fit, else the next one looks in by [PEEK]. */
    fun shelfCardWidth(screen: Int, side: Int, count: Int, small: Boolean): Int {
        val gap = activity.resources.getDimensionPixelSize(R.dimen.phi_13)
        // One alone would leave half the row empty.
        if (count == 1 && !wide) return screen - 2 * side
        val fit = fitting(screen, side, small)
        return if (count <= fit) (screen - 2 * side - gap * (fit - 1)) / fit
        else (screen - side - gap * fit - px(PEEK)) / fit
    }

    /** The picture of a shelf's card; [alone] it is as wide as the screen and lower. */
    fun shelfPicture(root: View, alone: Boolean) {
        ((root.findViewById<View>(R.id.thumbnail).parent) as AspectRatioFrameLayout).ratio = if (alone && !wide) ALONE else 16f / 9
    }

    /** "DCIM" is the camera's folder; every other name is the one the folder has. */
    fun folderName(name: String): String = if (name == "DCIM") activity.getString(R.string.file_properties_image_equipment) else name

    /** The big picture's height, before a large font makes it higher. */
    fun heroHeight(): Int = (activity.resources.displayMetrics.heightPixels * HERO_SHARE).toInt()

    fun hero(root: View) {
        root.findViewById<View>(R.id.heroText).minimumHeight = heroHeight()
        root.findViewById<TextView>(R.id.title).textSize = if (isTablet) 48f else if (wide) 44f else 30f
        // The words stand on their own shade; the rest of the picture stays as bright as it is.
        if (wide) root.findViewById<View>(R.id.thumbnail).foreground = GradientDrawable(
            if (root.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) GradientDrawable.Orientation.RIGHT_LEFT
            else GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xB30E0F11.toInt(), 0x590E0F11, 0x000E0F11, 0x000E0F11)
        )
        if (wide) root.findViewById<TextView>(R.id.info).textSize = 18f
        // In the light the picture ends in round corners instead of a hard edge between dark and light.
        if (!activity.isDarkScreen) root.apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = activity.dpToDimension(28f)
                    outline.setRoundRect(0, -radius.toInt(), view.width, view.height, radius)
                }
            }
            clipToOutline = true
        }
        root.findViewById<TextView>(R.id.heroPlay).apply {
            if (wide) {
                textSize = 18f
                minHeight = px(56f)
            }
            background = GradientDrawable().apply { cornerRadius = activity.dpToDimension(100f); setColor(Color.WHITE) }
            setTextColor(DARK)
            // The pill and the button beside it have to fit at every font size.
            setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(textSize, activity.dpToDimension(22f)))
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                AppCompatResources.getDrawable(activity, R.drawable.play_icon_24dp)?.mutate()?.apply { setTint(DARK) }, null, null, null
            )
        }
        root.findViewById<LinearProgressIndicator>(R.id.progress).apply {
            setIndicatorColor(activity.videoTone.light)
            trackColor = TRACK
        }
        root.findViewById<ImageButton>(R.id.heroInfo).apply {
            if (wide) layoutParams = layoutParams.apply { width = px(56f); height = px(56f) }
            asGlassButton(if (wide) 56f else 48f, overFilm = true)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
    }

    fun bindHero(root: View, onInfo: () -> Unit) {
        (root.layoutParams as ViewGroup.MarginLayoutParams).apply { marginStart = -side; marginEnd = -side }
        root.findViewById<View>(R.id.heroText).apply {
            // On its side the words keep to the left, where the picture is dark enough for them.
            setPaddingRelative(side, barHeight(), if (list.width > resources.displayMetrics.heightPixels) list.width - (list.width * 0.45f).toInt() else side, paddingBottom)
        }
        root.findViewById<View>(R.id.selectedCheck).updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = side }
        root.findViewById<View>(R.id.heroInfo).setOnClickListener { onInfo() }
    }

    /** A picture with its two lines: a video_library_item, or with [row] a video_library_row. */
    fun card(root: View, row: Boolean) {
        val radius = 12f
        val picture = (root as ViewGroup).getChildAt(0) as MaterialCardView
        picture.radius = activity.dpToDimension(radius)
        picture.strokeWidth = 0
        picture.setCardBackgroundColor(activity.videoRaised)
        root.background = RippleDrawable(
            ColorStateList.valueOf(activity.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight)), null,
            GradientDrawable().apply { cornerRadius = activity.dpToDimension(radius); setColor(Color.WHITE) }
        )
        if (row) {
            // Across the width the picture and its words lie on one pane.
            root.background = LayerDrawable(arrayOf(raisedPane(activity, 20f), root.background))
            root.setPaddingRelative(px(8f), px(8f), px(13f), px(8f))
            (root.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = px(8f)
        } else {
            root.setPadding(0, 0, 0, px(5f))
        }
        root.springOnTouch()
        val length = root.findViewById<TextView>(R.id.duration)
        // Under the line and the time, which have to stand out from a bright picture too.
        (length.parent as ViewGroup).addView(
            View(activity).apply { setBackgroundResource(R.drawable.video_card_shade) }, 1,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(55f), Gravity.BOTTOM)
        )
        length.apply {
            backgroundTintList = null
            background = filmGlass(activity, 8f)
            setPaddingRelative(px(6f), px(2f), px(6f), px(2f))
            updateLayoutParams<FrameLayout.LayoutParams> {
                gravity = Gravity.BOTTOM or Gravity.END
                updateMarginsRelative(0, 0, px(8f), px(16f))
            }
        }
        root.findViewById<View>(R.id.unwatchedDot).apply {
            backgroundTintList = null
            // With a dark ring it is there on a picture of its own colour too.
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(activity.videoTone.light)
                setStroke(px(2f), 0xB30E0F11.toInt())
            }
            updateLayoutParams { width = px(13f); height = px(13f) }
        }
        root.findViewById<LinearProgressIndicator>(R.id.progress).apply {
            trackCornerRadius = px(2f)
            setIndicatorColor(activity.videoTone.light)
            trackColor = TRACK
            trackStopIndicatorSize = 0
            indicatorTrackGapSize = 0
            // Inside the round corners; the length keeps above it.
            updateLayoutParams<FrameLayout.LayoutParams> { updateMarginsRelative(px(10f), 0, px(10f), px(7f)) }
        }
        root.findViewById<TextView>(R.id.title).apply {
            textSize = if (isTablet) 18f else if (wide) 16f else 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0f
            if (row) maxLines = 2
        }
        root.findViewById<TextView>(R.id.info).apply {
            updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = px(2f) }
            if (wide) textSize = if (isTablet) 16f else 14f
            setTextColor(ColorUtils.setAlphaComponent(ink, 0xCC))
            fontFeatureSettings = "tnum"
            letterSpacing = 0f
        }
    }

    private companion object {
        /** What shows of the next card, and how wide a card of a shelf is at least on a wide screen (dp). */
        const val PEEK = 56f
        const val CARD = 220f
        const val TABLET_CARD = 280f
        const val HERO_SHARE = 0.45f
        /** Below this window height the folder chips scroll with the page instead of pinning under the title. */
        const val SHORT_WINDOW_DP = 480
        val DARK = 0xFF0E0F11.toInt()
        // Solid: a sheer one shows its overlapping round end as a dot.
        val TRACK = 0xFF85878C.toInt()
        /** A film alone in its row takes the whole width, but not twice the height of the others. */
        const val ALONE = 2.2f
    }
}
