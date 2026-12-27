/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import eightbitlab.com.blurview.BlurView
import java.text.NumberFormat
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.GalleryAlbumItemBinding
import me.zhanghai.android.files.databinding.GalleryFragmentBinding
import me.zhanghai.android.files.databinding.GalleryImageItemBinding
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.asHeadline
import me.zhanghai.android.files.design.denseGlass
import me.zhanghai.android.files.design.floatAsGlass
import me.zhanghai.android.files.design.glassButtons
import me.zhanghai.android.files.design.primaryPill
import me.zhanghai.android.files.design.shrinkInto
import me.zhanghai.android.files.design.signColor
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ordoSpring
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/**
 * Ordo Images in the new design, on gallery_fragment_design.xml: the mosaic, the floating switch and the floating actions of a
 * selection. What a tap does stays with [GalleryFragment]; this only gives the views their looks.
 */
internal class GalleryDesign(
    private val binding: GalleryFragmentBinding, activity: Activity, private val hasSwitch: Boolean,
    arrange: (width: Int) -> GalleryCells
) {
    private val context: Context = binding.root.context
    private val switchBar = binding.root.findViewById<BlurView>(R.id.switchBar)
    private val selectionBar = binding.root.findViewById<BlurView>(R.id.selectionBar)
    private val surface = context.getColorByAttr(com.google.android.material.R.attr.colorSurface)
    private var bottomInset = 0

    /** What a message about a deletion stands on. */
    val messageAnchor: View = binding.root.findViewById(R.id.messageAnchor)

    init {
        // On the window, so that it reaches under the system bars; the glass blurs it with the pictures.
        activity.window.setBackgroundDrawable(AmbientDrawable(activity))
        binding.toolbar.glassButtons()
        binding.root.findViewById<ImageView>(R.id.emptyIcon).setImageDrawable(
            OrbDrawable(context, StudioTone.VIOLET.tone(), ContextCompat.getDrawable(context, R.drawable.image_icon_white_24dp), true)
        )
        binding.permissionButton.background = primaryPill(context)

        val layout = GalleryLayoutManager(arrange)
        binding.recyclerView.layoutManager = layout
        FastScrollerBuilder(binding.recyclerView).setViewHelper(GalleryScrollHelper(binding.recyclerView, layout))
            .useMd2Style().build().also(::followInsets)

        val target = binding.root.findViewById<eightbitlab.com.blurview.BlurTarget>(R.id.blurTarget)
        switchBar.isVisible = hasSwitch
        val radius = context.dpToDimension(29)
        switchBar.floatAsGlass(target, activity, surface, radius)
        val configuration = context.resources.configuration
        switchBar.updateLayoutParams {
            // Large text needs more room, up to the margins of the screen.
            width = context.dpToDimensionPixelSize(
                minOf(configuration.screenWidthDp - 26f, 250f * configuration.fontScale.coerceIn(1f, 1.5f))
            )
        }
        selectionBar.floatAsGlass(target, activity, surface, radius)
        // The line that parts the classic bar from the list.
        selectionBar.getChildAt(1).isVisible = false
        selectionBar.updateLayoutParams<CoordinatorLayout.LayoutParams> {
            width = context.dpToDimensionPixelSize(minOf(configuration.screenWidthDp - 26, 520))
            gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            bottomMargin = context.dpToDimensionPixelSize(13)
        }
    }

    /** The highlight of the switch is a pill in the colour of Ordo Images that glides from word to word. */
    fun dressSwitch() {
        val tone = StudioTone.VIOLET.tone()
        val inset = context.dpToDimensionPixelSize(5)
        val pill = KindTileDrawable(KindTone(tone.at(0.4f), tone.deep), radius = context.dpToDimension(24))
        // The words may take two lines then.
        if (context.resources.configuration.fontScale > 1.3f) {
            binding.tabs.updateLayoutParams { height = context.dpToDimensionPixelSize(76) }
            messageAnchor.updateLayoutParams { height = context.dpToDimensionPixelSize(76 + 13) }
        }
        binding.tabs.setSelectedTabIndicatorColor(Color.TRANSPARENT)
        binding.tabs.setSelectedTabIndicator(InsetDrawable(pill, inset))
        binding.tabs.setTabTextColors(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), Color.WHITE)
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                // Ends the glide TabLayout has just begun.
                if (!Motion.any) binding.tabs.setScrollPosition(tab.position, 0f, true)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    /** After the fragment gave the shared bar its four actions: each in the colour of its tool. */
    fun dressSelectionBar() {
        // Not at the edge of the screen like the classic bar: CoordinatorLayout keeps it clear of the system's bars.
        selectionBar.fitsSystemWindows = false
        ViewCompat.setOnApplyWindowInsetsListener(selectionBar, null)
        val night = context.isNight
        for ((id, tone) in listOf(
            R.id.selectionShareButton to StudioTone.CYAN, R.id.selectionDeleteButton to StudioTone.RED,
            R.id.selectionCopyButton to StudioTone.GOLD, R.id.selectionMoreButton to null
        )) {
            val button = selectionBar.findViewById<MaterialButton>(id)
            tone?.let { button.iconTint = ColorStateList.valueOf(it.signColor(night)) }
            // Four words share the width of a phone: they grow with the system's text only as far as they fit.
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(button.textSize, context.dpToDimension(15)))
        }
    }

    fun showSelection(selecting: Boolean) {
        val comesIn = selecting && !selectionBar.isVisible
        selectionBar.isVisible = selecting
        switchBar.isVisible = hasSwitch && !selecting
        messageAnchor.isVisible = hasSwitch || selecting
        if (comesIn) springIn(selectionBar)
        updateBottomPadding()
    }

    private fun springIn(bar: View) {
        if (!Motion.any) return
        bar.translationY = context.dpToDimension(89)
        SpringAnimation(bar, SpringAnimation.TRANSLATION_Y).setSpring(ordoSpring()).start()
    }

    /** After the title was set: it is the headline of the screen. */
    fun dressTitle() = binding.toolbar.asHeadline(28f, 34f, buttonsDp = 176)

    fun dressSearch(searchView: SearchView) {
        searchView.background = InsetDrawable(
            GlassDrawable(context, context.dpToDimension(24)), 0, context.dpToDimensionPixelSize(3), context.dpToDimensionPixelSize(8),
            context.dpToDimensionPixelSize(3)
        )
    }

    /** Another list came into the same place: it comes up softly instead of being there at once. */
    fun onListChanged() {
        val list = binding.recyclerView
        if (!Motion.any || !list.isLaidOut) return
        list.alpha = 0f
        list.translationY = context.dpToDimension(21)
        list.animate().alpha(1f).setDuration(220).start()
        SpringAnimation(list, SpringAnimation.TRANSLATION_Y).setSpring(ordoSpring()).start()
    }

    fun columns(width: Int): Int = galleryColumns((width / context.resources.displayMetrics.density).toInt())

    fun timeline(sections: List<Int>, width: Int, hasMemories: Boolean): GalleryCells = mosaicCells(
        sections, columns(width), width, context.dpToDimensionPixelSize(5), headerHeight(context),
        context.dpToDimensionPixelSize(8),
        if (hasMemories) headerHeight(context) + context.resources.getDimensionPixelSize(R.dimen.phi_144) else 0
    )

    fun albums(count: Int, width: Int): GalleryCells = albumCells(
        count, albumColumns((width / context.resources.displayMetrics.density).toInt()), width, context.dpToDimensionPixelSize(8)
    )

    private fun followInsets(fastScroller: FastScroller) {
        binding.recyclerView.setOnApplyWindowInsetsListener { view, insets ->
            // The keyboard too: edge to edge, the window does not shrink for it.
            bottomInset = WindowInsetsCompat.toWindowInsetsCompat(insets, view)
                .getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()).bottom
            updateBottomPadding()
            fastScroller.setPadding(0, 0, 0, bottomInset)
            insets
        }
    }

    /** The last row can be scrolled clear of what floats over it; the same room for both bars, so nothing jumps. */
    fun updateBottomPadding() {
        val bar = if (hasSwitch || selectionBar.isVisible) maxOf(switchBar.height, selectionBar.height, context.dpToDimensionPixelSize(64)) else 0
        binding.recyclerView.updatePadding(bottom = bottomInset + bar + context.dpToDimensionPixelSize(if (bar > 0) 26 else 13))
    }
}

private val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

private fun headerTextSize(context: Context): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, context.resources.displayMetrics)

/** Room for one line of the header's text at any size of the system's font. */
private fun headerHeight(context: Context): Int =
    maxOf(context.dpToDimensionPixelSize(48), (headerTextSize(context) * 1.4f).toInt() + context.dpToDimensionPixelSize(18))

/** "Today" and, smaller and quieter, the number of its pictures; TalkBack says what the number counts. */
internal fun TextView.showGalleryDay(title: String, count: Int) {
    if (background == null) {
        val inset = context.dpToDimensionPixelSize(5)
        val height = headerHeight(context)
        background = StateListDrawable().apply {
            if (Motion.any) {
                setEnterFadeDuration(200)
                setExitFadeDuration(200)
            }
            addState(
                intArrayOf(android.R.attr.state_activated),
                InsetDrawable(denseGlass(context, height / 2f - inset), 0, inset, 0, inset)
            )
        }
        // The states of the background bring paddings of their own.
        setPadding(context.dpToDimensionPixelSize(13), 0, context.dpToDimensionPixelSize(13), 0)
        ViewCompat.setAccessibilityHeading(this, true)
    }
    val number = NumberFormat.getIntegerInstance(resources.configuration.locales[0]).format(count)
    text = SpannableStringBuilder(title).append("  ").append(number).apply {
        val start = length - number.length
        setSpan(RelativeSizeSpan(0.76f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(
            ForegroundColorSpan(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant)), start, length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
    contentDescription = title + ", " + resources.getQuantityString(R.plurals.gallery_album_count, count, count)
    // A long day in large text stays on its line.
    val room = resources.displayMetrics.widthPixels - context.dpToDimensionPixelSize(26 + 26)
    shrinkInto(room, headerTextSize(context))
}

/** A selected picture stands back in its tile, and its mark springs in; with [animate] false it is simply there. */
internal fun GalleryImageItemBinding.showGallerySelection(selected: Boolean, animate: Boolean) {
    val mark = selectionOverlay as ImageView
    if (mark.drawable == null) {
        mark.setImageDrawable(
            OrbDrawable(root.context, StudioTone.VIOLET.tone(), ContextCompat.getDrawable(root.context, R.drawable.check_icon_white_24dp))
        )
        root.backgroundTintList = ColorStateList.valueOf(StudioTone.VIOLET.tone().deep)
    }
    // The same rim around a large picture as around a small one.
    val rim = root.context.dpToDimension(16)
    val scale = if (selected && root.width > 0) 1f - rim / root.width else if (selected) 0.88f else 1f
    imageView.animate().cancel()
    mark.animate().cancel()
    if (!animate || !Motion.any) {
        imageView.scaleX = scale
        imageView.scaleY = scale
        mark.scaleX = 1f
        mark.scaleY = 1f
        return
    }
    val spring = OvershootInterpolator(2f)
    imageView.animate().scaleX(scale).scaleY(scale).setDuration(300).setInterpolator(spring).start()
    if (selected) {
        mark.scaleX = 0.2f
        mark.scaleY = 0.2f
        mark.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(spring).start()
    }
}

/** The row "Memories" above today: a card for each year. */
internal class GalleryMemoriesHolder(view: View, private val load: (ImageView, GalleryImage) -> Unit) : RecyclerView.ViewHolder(view) {
    private val list = view.findViewById<ViewGroup>(R.id.memoriesList)

    init {
        val title = view.findViewById<TextView>(R.id.memoriesTitle)
        val context = view.context
        title.shrinkInto(
            context.resources.displayMetrics.widthPixels - context.dpToDimensionPixelSize(26 + 26), headerTextSize(context)
        )
    }

    fun bind(memories: List<GalleryMemory>, onClick: (GalleryMemory) -> Unit) {
        val context = itemView.context
        list.removeAllViews()
        memories.forEachIndexed { index, memory ->
            val card = GalleryAlbumItemBinding.bind(
                android.view.LayoutInflater.from(context).inflate(R.layout.gallery_album_item_design, list, false)
            )
            val years = context.resources.getQuantityString(R.plurals.gallery_years_ago, memory.yearsAgo, memory.yearsAgo)
            val count = context.resources.getQuantityString(R.plurals.gallery_album_count, memory.images.size, memory.images.size)
            card.nameText.text = years
            card.countText.text = count
            card.root.contentDescription = "$years, $count"
            card.root.springOnTouch()
            card.root.setOnClickListener { onClick(memory) }
            card.root.layoutParams = android.widget.LinearLayout.LayoutParams(
                // One card takes the whole row, several show that there is more beside them.
                if (memories.size == 1) 0 else context.resources.getDimensionPixelSize(R.dimen.phi_233),
                ViewGroup.LayoutParams.MATCH_PARENT, if (memories.size == 1) 1f else 0f
            ).apply { if (index > 0) marginStart = context.dpToDimensionPixelSize(8) }
            list.addView(card.root)
            load(card.imageView, memory.images.first())
        }
    }
}
