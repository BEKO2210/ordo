/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.ColorInt
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicLauncherActivityBinding
import me.zhanghai.android.files.databinding.MusicLibraryActionsBinding
import me.zhanghai.android.files.databinding.MusicLibraryAlbumBinding
import me.zhanghai.android.files.databinding.MusicLibraryHeaderBinding
import me.zhanghai.android.files.databinding.MusicLibraryRowBinding
import me.zhanghai.android.files.design.EdgeFadeHorizontalScrollView
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.PersistentDrawerLayout
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.viewer.video.fadeEnds

/**
 * How Ordo Music's library looks in the new design: a quiet neutral ground on which the covers are the colour,
 * and one accent for the whole screen. [MusicLauncherActivity] asks it where the two designs differ and has none in
 * the classic design.
 */
internal class MusicLook(private val activity: Activity, private val binding: MusicLauncherActivityBinding) {
    private val display = ResourcesCompat.getFont(activity, R.font.ordo_display)
    private val highlight = ColorStateList.valueOf(
        MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorControlHighlight)
    )
    private val isTablet = activity.resources.configuration.smallestScreenWidthDp >= 600
    val rowArtSize = activity.dpToDimensionPixelSize(if (isTablet) 64 else 50)
    /** An album's cover on its own page. */
    val headerSize = minOf(
        activity.resources.displayMetrics.widthPixels * 7 / 10, activity.dpToDimensionPixelSize(if (isTablet) 377 else 288)
    )
    val rowArtRadius = activity.resources.getDimension(R.dimen.music_cover_radius)
    val coverRadius = activity.resources.getDimension(R.dimen.music_cover_radius)
    val headerRadius = activity.dpToDimension(12f)

    private val backdrop = ContextCompat.getColor(activity, R.color.music_backdrop)

    /** The one accent of the screen: the playing cover's colour, or the theme's. As text it reads at 4.5:1. */
    @ColorInt
    var accent: Int = readable(MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorPrimary), backdrop)
        private set

    /** The accent as it reads on a dimmed cover, for the moving bars. */
    val barsColor: Int
        @ColorInt get() = readable(accent, DIMMED_COVER)

    /** Takes over the mini player's colour; false when nothing changed. */
    fun takeAccent(@ColorInt color: Int): Boolean {
        val next = readable(color, backdrop)
        if (next == accent) return false
        accent = next
        return true
    }

    init {
        activity.window.setBackgroundDrawable(ColorDrawable(backdrop))
        // Beside the library the side menu stays slim.
        if (binding.root is PersistentDrawerLayout) {
            (binding.navigation.root.parent as View).layoutParams.width = activity.dpToDimensionPixelSize(280)
        }
        (binding.root as? androidx.drawerlayout.widget.DrawerLayout)?.setStatusBarBackground(null)
        val content = binding.content
        for (view in listOf(content.root, content.appBar, content.tabs)) view.background = null
        content.collapsingToolbar.contentScrim = null
        content.toolbar.apply {
            // The name stands beside the round buttons instead of in a tall header of its own.
            setTitleTextAppearance(activity, R.style.TextAppearance_Ordo_Display_Music)
            val letters = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics)
            layoutParams.height = maxOf(layoutParams.height, (letters * 1.7f).toInt())
        }
    }

    /**
     * Slim pills of the start-page areas under the title once the tiles have scrolled away. Lies over the list on the
     * bar's ground (no jump); fades with [Motion.any].
     */
    private var areasStay: LinearLayout? = null
    private var areasStayEdge: View? = null
    private var areasStayShown = false
    private var areasStaySide = 0
    private var areasStayGeneration = 0
    private var onAreasStayInset: ((Int) -> Unit)? = null

    /** Builds the overlay once; [onTitel] scrolls to the first song, [onArea] opens that page. */
    fun installAreasStay(onTitel: () -> Unit, onArea: (MusicStart.Area) -> Unit, onInset: (Int) -> Unit = {}) {
        if (areasStay != null) return
        onAreasStayInset = onInset
        val host = binding.content.appBar.parent as ViewGroup
        val gap = activity.dpToDimensionPixelSize(8f)
        val chips = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
            dividerDrawable = GradientDrawable().apply {
                setSize(gap, 1)
                setColor(Color.TRANSPARENT)
            }
        }
        fun pill(label: Int, chosen: Boolean = false, click: () -> Unit): Chip = Chip(activity).apply {
            setChipDrawable(ChipDrawable.createFromAttributes(activity, null, 0, R.style.Widget_Ordo_Video_Pill))
            text = activity.getString(label)
            isCheckable = true
            isCheckedIconVisible = false
            setEnsureMinTouchTargetSize(true)
            chipMinHeight = activity.dpToDimension(40f)
            chipCornerRadius = activity.dpToDimension(20f)
            chipStartPadding = activity.dpToDimension(13f)
            chipEndPadding = activity.dpToDimension(13f)
            chipStrokeWidth = 0f
            val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
            val selected = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorSecondaryContainer,
                MaterialColors.compositeARGBWithAlpha(primary, 41)
            )
            val onSelected = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorOnSecondaryContainer, primary
            )
            val quiet = ContextCompat.getColor(activity, R.color.music_glass)
            val muted = MaterialColors.getColor(this, android.R.attr.textColorSecondary)
            chipBackgroundColor = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(selected, quiet)
            )
            setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(onSelected, muted)))
            isChecked = chosen
            asButton()
            setOnClickListener {
                // "Titel" stays chosen; the others only open a page and must not keep the tick.
                isChecked = chosen
                click()
            }
        }
        chips.addView(pill(R.string.music_tab_songs, chosen = true, click = onTitel))
        val areas = listOf(
            R.string.music_nav_favorites to MusicStart.Area.FAVORITES,
            R.string.music_nav_playlists to MusicStart.Area.PLAYLISTS,
            R.string.music_tab_albums to MusicStart.Area.ALBUMS,
            R.string.music_tab_artists to MusicStart.Area.ARTISTS,
            R.string.music_nav_recent to MusicStart.Area.RECENT,
            R.string.music_tab_folders to MusicStart.Area.FOLDERS
        )
        for ((label, area) in areas) chips.addView(pill(label) { onArea(area) })
        val scroller = EdgeFadeHorizontalScrollView(activity).apply {
            id = R.id.musicAreasStay
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(chips, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            fadeEnds()
            // After the toolbar in keyboard / TalkBack order.
            accessibilityTraversalAfter = binding.content.toolbar.id
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backdrop)
            // A finger between two pills must not play the song underneath.
            setOnTouchListener { _, _ -> true }
            addView(
                scroller,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = activity.dpToDimensionPixelSize(4f)
                    bottomMargin = activity.dpToDimensionPixelSize(8f)
                }
            )
            isVisible = false
            alpha = 0f
        }
        val edge = View(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(backdrop, backdrop, ColorUtils.setAlphaComponent(backdrop, 0))
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isVisible = false
            alpha = 0f
        }
        host.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        host.addView(edge, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, activity.dpToDimensionPixelSize(21f)))
        areasStay = row
        areasStayEdge = edge
        binding.content.appBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeAreasStay() }
        alignAreasStay(areasStaySide)
    }

    /** Side padding of the pills, matching the title and the tabs. */
    fun alignAreasStay(side: Int) {
        areasStaySide = side
        val scroller = areasStay?.findViewById<EdgeFadeHorizontalScrollView>(R.id.musicAreasStay) ?: return
        scroller.setPaddingRelative(side, scroller.paddingTop, side, scroller.paddingBottom)
    }

    /** Measured height of the pinned row while it is shown; 0 when hidden. Fast scroller and scroll offsets use this. */
    fun areasStayInset(): Int = if (areasStayShown) areasStay?.height?.takeIf { it > 0 } ?: activity.dpToDimensionPixelSize(56f) else 0

    /**
     * True once the start-page area tiles have gone under [binding.content.appBar], or the start row is off screen.
     * [startAt] is the adapter position of the start row, or -1 when the page has none.
     */
    fun areasHaveScrolledUnder(list: RecyclerView, startAt: Int): Boolean {
        if (startAt < 0) return false
        val start = list.findViewHolderForAdapterPosition(startAt)?.itemView ?: return true
        val areas = start.findViewById<View>(R.id.areas) ?: return true
        val bar = binding.content.appBar
        val barLoc = IntArray(2).also { bar.getLocationOnScreen(it) }
        val areasLoc = IntArray(2).also { areas.getLocationOnScreen(it) }
        return areasLoc[1] + areas.height <= barLoc[1] + bar.height
    }

    /** Shows or hides the row with a short fade; hidden also means not focusable for TalkBack. */
    fun setAreasStayVisible(visible: Boolean) {
        val row = areasStay ?: return
        val edge = areasStayEdge ?: return
        if (visible == areasStayShown && row.isVisible == visible) {
            placeAreasStay()
            return
        }
        val generation = ++areasStayGeneration
        areasStayShown = visible
        row.animate().cancel()
        edge.animate().cancel()
        val ms = if (Motion.any) 180L else 0L
        if (visible) {
            row.isVisible = true
            edge.isVisible = true
            row.alpha = 0f
            edge.alpha = 0f
            row.post {
                if (generation != areasStayGeneration) return@post
                placeAreasStay()
                row.animate().alpha(1f).setDuration(ms).start()
                edge.animate().alpha(1f).setDuration(ms).start()
                onAreasStayInset?.invoke(areasStayInset())
            }
        } else {
            val end = Runnable {
                if (generation == areasStayGeneration) {
                    row.isVisible = false
                    edge.isVisible = false
                    onAreasStayInset?.invoke(0)
                }
            }
            if (ms == 0L) {
                row.alpha = 0f
                edge.alpha = 0f
                end.run()
            } else {
                row.animate().alpha(0f).setDuration(ms).withEndAction(end).start()
                edge.animate().alpha(0f).setDuration(ms).start()
            }
        }
    }

    private fun placeAreasStay() {
        val row = areasStay ?: return
        val edge = areasStayEdge ?: return
        val top = binding.content.appBar.bottom.toFloat()
        row.translationY = top
        edge.translationY = top + row.height
        if (areasStayShown) onAreasStayInset?.invoke(areasStayInset())
    }

    /** Once the tabs exist: their words start where the title, the cards and the covers start. */
    fun styleBars() {
        val content = binding.content
        content.tabs.apply {
            // Words only, which fade where they scroll out.
            for (index in 0 until tabCount) getTabAt(index)?.icon = null
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(activity.dpToDimensionPixelSize(55))
            val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
            setTabTextColors(MaterialColors.getColor(this, android.R.attr.textColorSecondary), onSurface)
            setSelectedTabIndicatorColor(ContextCompat.getColor(activity, R.color.music_glass))
        }
    }

    /** The air beside the first and the last tab lies inside the strip, so that it fades at the screen's edge. */
    fun insetTabs(side: Int) {
        val tabs = binding.content.tabs
        tabs.setPaddingRelative(0, tabs.paddingTop, 0, tabs.paddingBottom)
        tabs.getChildAt(0).setPaddingRelative(side, 0, side, 0)
    }

    /** The bar's buttons start and end where the page's [side] margins do. */
    fun alignToolbar(side: Int) = binding.content.toolbar.alignButtons(side)

    fun styleRow(row: MusicLibraryRowBinding) = stylePlaylistRow(row)

    fun styleAlbum(album: MusicLibraryAlbumBinding) {
        album.title.setTypeface(album.title.typeface, android.graphics.Typeface.BOLD)
        album.root.background = null
        album.root.springOnTouch()
    }

    fun styleHeader(header: MusicLibraryHeaderBinding) {
        header.title.typeface = display
        header.root.updatePadding(top = activity.dpToDimensionPixelSize(8))
    }

    /** "Play" is the page's one filled pill, "Shuffle" an outline of the same size. */
    fun styleActions(actions: MusicLibraryActionsBinding) = stylePlaylistActions(actions)

    /**
     * An album's page begins in the calm tone of its [cover] and fades into the neutral ground; [scrolled] from 0 to 1 takes the
     * tone away with the header. Null: no page is open.
     */
    fun showPageTone(cover: Drawable?) {
        val pixels = (cover as? BitmapDrawable)?.bitmap?.let(::smallPixels)
        val seed = pixels?.let(AudioPlayerColorWash::seed)
        pageTone = seed?.let {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(PlayerStudio.tone(it, isLight = !isNight), backdrop)
            )
        }
        binding.content.root.background = pageTone?.let { tone ->
            LayerDrawable(arrayOf(tone)).apply { setLayerHeight(0, activity.dpToDimensionPixelSize(PAGE_TONE_DP)) }
        }
    }

    fun scrollPageTone(scrolled: Float) {
        pageTone?.alpha = (255 * (1f - scrolled.coerceIn(0f, 1f))).toInt()
    }

    private var pageTone: GradientDrawable? = null

    private val isNight = ColorUtils.calculateLuminance(backdrop) < 0.5

    /**
     * Ends the list above the mini player: the last row dissolves into the ground before the edge, so that no half letters stand
     * there. The list's own fade is linear and leaves them faintly visible.
     */
    inner class BottomFade : RecyclerView.ItemDecoration() {
        private val height = activity.dpToDimension(26f)
        private val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height, intArrayOf(ColorUtils.setAlphaComponent(backdrop, 0), backdrop, backdrop),
                floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP
            )
        }

        override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            if (!parent.canScrollVertically(1)) return
            canvas.save()
            canvas.translate(0f, parent.height - height)
            canvas.drawRect(0f, 0f, parent.width.toFloat(), height, paint)
            canvas.restore()
        }
    }

    /** A quiet handle: the accent belongs to the music. */
    fun scrollHandle(): Drawable = GradientDrawable().apply {
        setSize(activity.dpToDimensionPixelSize(5), activity.dpToDimensionPixelSize(48))
        cornerRadius = activity.dpToDimension(3f)
        setColor(ContextCompat.getColor(activity, R.color.music_handle))
    }

    /** Behind a row: the accent while it is selected. The playing one is marked by its sign and colour alone. */
    fun rowBackground(@ColorInt selected: Int? = null): Drawable {
        val radius = activity.dpToDimension(14f)
        val shape = selected?.let { GradientDrawable().apply { cornerRadius = radius; setColor(it) } }
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        return RippleDrawable(highlight, shape?.let(::inset), inset(mask))
    }

    // As a layer with insets: an InsetDrawable would report them as the row's padding.
    private fun inset(drawable: Drawable) = LayerDrawable(arrayOf(drawable)).apply {
        val side = activity.dpToDimensionPixelSize(10)
        setLayerInset(0, side, 0, side, 0)
    }

    private companion object {
        const val PAGE_TONE_DP = 610
        const val DIMMED_COVER = 0xFF3C3C3C.toInt()
    }
}

/** A tile or card that TalkBack calls a button. */
internal fun View.asButton() = androidx.core.view.ViewCompat.setAccessibilityDelegate(
    this, object : androidx.core.view.AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View, info: androidx.core.view.accessibility.AccessibilityNodeInfoCompat
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = android.widget.Button::class.java.name
        }
    }
)

/** [color] moved towards white or black until it reads at 4.5:1 on [ground]. */
@ColorInt
internal fun readable(@ColorInt color: Int, @ColorInt ground: Int): Int {
    val towards = if (ColorUtils.calculateLuminance(ground) < 0.5) Color.WHITE else Color.BLACK
    return generateSequence(color) { ColorUtils.blendARGB(it, towards, 0.1f) }.take(40)
        .firstOrNull { ColorUtils.calculateContrast(it, ground) >= 4.5 } ?: towards
}

/** Lets a toolbar's buttons begin and end [side] from the edges; around what is seen of them they carry some air themselves. */
internal fun Toolbar.alignButtons(side: Int, startAirDp: Int = 8, endAirDp: Int = 4) {
    setContentInsetsRelative(0, 0)
    contentInsetStartWithNavigation = 0
    val start = (side - context.dpToDimensionPixelSize(startAirDp)).coerceAtLeast(0)
    val end = (side - context.dpToDimensionPixelSize(endAirDp)).coerceAtLeast(0)
    if (paddingStart != start || paddingEnd != end) setPaddingRelative(start, 0, end, 0)
}

/** A flat panel with a hairline around it, the new design's card in Ordo Music. */
internal fun musicPanel(
    context: Context, radius: Float, @ColorInt fill: Int = ContextCompat.getColor(context, R.color.music_panel)
): Drawable = GradientDrawable().apply {
    cornerRadius = radius
    setColor(fill)
    setStroke(context.dpToDimensionPixelSize(1), ContextCompat.getColor(context, R.color.music_glass_rim))
}

private fun smallPixels(bitmap: Bitmap): IntArray? = runCatching {
    val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
    IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
}.getOrNull()

internal fun stylePlaylistRow(row: MusicLibraryRowBinding) {
    val activity = row.root.context
    val isTablet = activity.resources.configuration.smallestScreenWidthDp >= 600
    val rowArtSize = activity.dpToDimensionPixelSize(if (isTablet) 64 else 50)
    row.art.root.layoutParams = row.art.root.layoutParams.apply { width = rowArtSize; height = rowArtSize }
    // Numbers and the playing sign share one narrow column of their own.
    row.numberSlot.layoutParams = row.numberSlot.layoutParams.apply {
        width = activity.dpToDimensionPixelSize(30)
        height = activity.dpToDimensionPixelSize(48)
    }
    row.root.updatePadding(top = activity.dpToDimensionPixelSize(5), bottom = activity.dpToDimensionPixelSize(5))
    if (isTablet) {
        row.title.textSize = 18f
        for (text in listOf(row.info, row.duration)) text.textSize = 15f
    }
}

internal fun stylePlaylistActions(actions: MusicLibraryActionsBinding) {
    val activity = actions.root.context
    val ink = MaterialColors.getColor(actions.root, com.google.android.material.R.attr.colorOnSurface)
    for (button in listOf(actions.play, actions.shuffle)) button.apply {
        insetTop = 0
        insetBottom = 0
        minHeight = activity.dpToDimensionPixelSize(48)
        cornerRadius = activity.dpToDimensionPixelSize(24)
        setPaddingRelative(activity.dpToDimensionPixelSize(13), 0, activity.dpToDimensionPixelSize(13), 0)
        elevation = 0f
        stateListAnimator = null
        springOnTouch()
    }
    val onPlay = ContextCompat.getColor(activity, R.color.music_on_play)
    actions.play.backgroundTintList = ContextCompat.getColorStateList(activity, R.color.music_play)
    actions.play.setTextColor(onPlay)
    actions.play.iconTint = ColorStateList.valueOf(onPlay)
    actions.shuffle.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
    actions.shuffle.strokeColor = ContextCompat.getColorStateList(activity, R.color.music_handle)
    actions.shuffle.strokeWidth = activity.dpToDimensionPixelSize(1)
    actions.shuffle.setTextColor(ink)
    actions.shuffle.iconTint = ColorStateList.valueOf(ink)
}
