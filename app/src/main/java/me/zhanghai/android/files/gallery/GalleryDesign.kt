/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.PaintDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.RectShape
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ScaleXSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.updatePaddingRelative
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.tabs.TabLayout
import eightbitlab.com.blurview.BlurTarget
import eightbitlab.com.blurview.BlurView
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import me.zhanghai.android.fastscroll.DefaultAnimationHelper
import me.zhanghai.android.fastscroll.FastScroller
import me.zhanghai.android.fastscroll.FastScrollerBuilder
import me.zhanghai.android.fastscroll.PopupStyles
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.GalleryAlbumItemBinding
import me.zhanghai.android.files.databinding.GalleryFragmentBinding
import me.zhanghai.android.files.databinding.GalleryImageItemBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.asHeadline
import me.zhanghai.android.files.design.denseGlass
import me.zhanghai.android.files.design.drawToTheEdge
import me.zhanghai.android.files.design.floatAsGlass
import me.zhanghai.android.files.design.neutralActive
import me.zhanghai.android.files.design.neutralBackdrop
import me.zhanghai.android.files.design.neutralRaised
import me.zhanghai.android.files.design.roundButtons
import me.zhanghai.android.files.design.shrinkInto
import me.zhanghai.android.files.design.shrinkWordsInto
import me.zhanghai.android.files.design.signColor
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.design.wordTextSize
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
    private val binding: GalleryFragmentBinding, private val activity: AppCompatActivity, private val hasSwitch: Boolean,
    arrange: (width: Int) -> GalleryCells
) {
    private val context: Context = binding.root.context
    private val density = context.resources.displayMetrics.density
    private val isWide = context.isWide
    private val margin = galleryMargin(context)
    private val switchBar = binding.root.findViewById<BlurView>(R.id.switchBar)
    private val selectionBar = binding.root.findViewById<BlurView>(R.id.selectionBar)
    private val bottomFade = binding.root.findViewById<View>(R.id.bottomFade)
    private val backdrop = neutralBackdrop(context)
    private var bottomInset = 0

    /** On a wide screen the switch has its place in the title bar and hides no picture. */
    private val isSwitchBelow = hasSwitch && !isWide

    /** What a message about a deletion stands on. */
    val messageAnchor: View = binding.root.findViewById(R.id.messageAnchor)

    init {
        activity.window.setBackgroundDrawable(ColorDrawable(backdrop))
        activity.drawToTheEdge()
        binding.toolbar.roundButtons()
        // The panes of the buttons stand on the margin of the texts: they are 40 dp wide in a target of 56 and of 48 dp.
        // As high as its back button, which is larger on a wide screen.
        binding.toolbar.minimumHeight = dp(if (isWide) 64 else 56)
        binding.toolbar.updatePaddingRelative(start = margin - dp(8), end = margin - dp(4))
        binding.root.findViewById<ImageView>(R.id.emptyIcon).setImageDrawable(
            OrbDrawable(context, ACCENT.tone(), ContextCompat.getDrawable(context, R.drawable.image_icon_white_24dp))
        )
        binding.permissionButton.backgroundTintList = ColorStateList.valueOf(ACCENT.tone().deep)

        val layout = GalleryLayoutManager(arrange)
        val list = binding.recyclerView
        list.layoutManager = layout
        val handle = scrollHandle()
        FastScrollerBuilder(list).setViewHelper(GalleryScrollHelper(list, layout)).useMd2Style()
            .setTrackDrawable(GradientDrawable().apply { setSize(handle.intrinsicWidth, 0); setColor(Color.TRANSPARENT) })
            .setThumbDrawable(handle)
            .setPopupStyle { popup ->
                PopupStyles.MD2.accept(popup)
                popup.background = denseGlass(context, context.dpToDimension(22))
                popup.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            }
            .apply {
                setAnimationHelper(object : DefaultAnimationHelper(list) {
                    // There from the first movement on, not before.
                    override fun showScrollbar(track: View, thumb: View) {
                        handle.alpha = 0xFF
                        super.showScrollbar(track, thumb)
                    }
                })
            }
            .build().also(::followInsets)
        handle.alpha = 0

        val target = binding.root.findViewById<BlurTarget>(R.id.blurTarget)
        val configuration = context.resources.configuration
        switchBar.isVisible = hasSwitch
        switchBar.floatAsGlass(target, activity, context.dpToDimension(29))
        switchBar.updateLayoutParams<CoordinatorLayout.LayoutParams> {
            // Large text needs more room, up to the margins of the screen.
            width = dp(minOf(configuration.screenWidthDp - 26f, (if (configuration.smallestScreenWidthDp >= 600) 320f else 250f) * configuration.fontScale.coerceIn(1f, 1.5f)).toInt())
            if (isWide) {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                topMargin = dp(8)
            }
        }
        // The line that parts the classic bar from the list.
        selectionBar.getChildAt(1).isVisible = false
        selectionBar.floatAsGlass(target, activity, context.dpToDimension(29))
        selectionBar.updateLayoutParams<CoordinatorLayout.LayoutParams> {
            width = dp(minOf(configuration.screenWidthDp - 26, 440))
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(13)
        }
        // Closed from the top of the bar on: no half line of text looks out beside it.
        bottomFade.background = PaintDrawable().apply {
            shape = RectShape()
            shaderFactory = object : ShapeDrawable.ShaderFactory() {
                override fun resize(width: Int, height: Int): Shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(), intArrayOf(ColorUtils.setAlphaComponent(backdrop, 0), backdrop, backdrop),
                    floatArrayOf(0f, (dp(FADE_DP) / height.toFloat()).coerceAtMost(1f), 1f), Shader.TileMode.CLAMP
                )
            }
        }
    }

    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)

    /** A thin neutral line with room around it for the finger. */
    private fun scrollHandle(): InsetDrawable {
        val color = ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0x59)
        val line = GradientDrawable().apply {
            cornerRadius = context.dpToDimension(2)
            setSize(dp(3), dp(55))
            setColor(color)
        }
        return InsetDrawable(line, dp(5), 0, dp(4), 0)
    }

    /** The highlight of the switch is a neutral pill, so that the pictures stay the colour of the screen; it glides from word to word. */
    fun dressSwitch() {
        // The words may take two lines then.
        if (context.resources.configuration.fontScale > 1.3f && !isWide) {
            binding.tabs.updateLayoutParams { height = dp(76) }
            messageAnchor.updateLayoutParams { height = dp(76 + 21) }
        }
        binding.tabs.setSelectedTabIndicatorColor(Color.TRANSPARENT)
        val pill = GradientDrawable().apply { cornerRadius = context.dpToDimension(24); setColor(neutralActive(context)) }
        binding.tabs.setSelectedTabIndicator(InsetDrawable(pill, dp(4)))
        val text = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
        binding.tabs.setTabTextColors(ColorUtils.setAlphaComponent(text, 0xB8), text)
        if (isWide) binding.tabs.updateLayoutParams { height = dp(48) }
        binding.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                // Ends the glide TabLayout has just begun.
                if (!Motion.any) binding.tabs.setScrollPosition(tab.position, 0f, true)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    /**
     * After the fragment gave the shared bar its actions. Here the way out is the X at the top, "Show in folder" takes the place
     * of the overflow it came from, and Delete stands apart at the end, the only one with a colour.
     */
    fun dressSelectionBar(onShowInFolder: () -> Unit) {
        // Not at the edge of the screen like the classic bar: CoordinatorLayout keeps it clear of the system's bars.
        selectionBar.fitsSystemWindows = false
        ViewCompat.setOnApplyWindowInsetsListener(selectionBar, null)
        selectionBar.setPadding(0, 0, 0, 0)
        folderButton.apply {
            setText(R.string.file_action_show_in_folder)
            contentDescription = text
            maxLines = 2
            setIconResource(R.drawable.directory_line_icon_24dp)
            setOnClickListener { onShowInFolder() }
        }
        val delete = selectionBar.findViewById<MaterialButton>(R.id.selectionDeleteButton)
        delete.setIconResource(R.drawable.delete_line_icon_24dp)
        selectionBar.findViewById<MaterialButton>(R.id.selectionShareButton).setIconResource(R.drawable.share_line_icon_24dp)
        selectionBar.findViewById<MaterialButton>(R.id.selectionCopyButton).setIconResource(R.drawable.paste_line_icon_24dp)
        val red = ColorStateList.valueOf(StudioTone.RED.signColor(context.isNight))
        delete.iconTint = red
        delete.setTextColor(red)
        val actions = delete.parent as LinearLayout
        val line = View(context).apply {
            setBackgroundColor(ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0x33))
        }
        listOf(
            selectionBar.findViewById(R.id.selectionShareButton), folderButton, selectionBar.findViewById(R.id.selectionCopyButton),
            line, delete, cancelButton
        ).forEach { view ->
            actions.removeView(view)
            actions.addView(view)
            // Up to four words share the width of a phone: they grow with the system's text only as far as they fit.
            if (view is MaterialButton) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(view.textSize, context.dpToDimension(15)))
        }
        actions.gravity = Gravity.CENTER_VERTICAL
        line.updateLayoutParams<LinearLayout.LayoutParams> {
            width = dp(1)
            height = dp(34)
            weight = 0f
        }
    }

    private val folderButton = selectionBar.findViewById<MaterialButton>(R.id.selectionMoveButton)
    private val cancelButton = selectionBar.findViewById<MaterialButton>(R.id.selectionMoreButton)

    /** The word in the title bar, if any: the title gets the room beside it. */
    private var word: Int? = null

    /**
     * While pictures are chosen the title bar offers the way out and "Select all" and nothing else, otherwise "Select" where there
     * is something to choose: nobody finds the long press. While a search is open that keeps the title bar, so the way out of a
     * selection stays below. The actions come with the first picture.
     */
    fun showSelection(selecting: Boolean, count: Int, hasOneFile: Boolean, canSelect: Boolean, menu: Menu?) {
        showActions(count > 0, hasOneFile)
        activity.supportActionBar?.run {
            setHomeAsUpIndicator(if (selecting) R.drawable.close_icon_control_normal_24dp else 0)
            setHomeActionContentDescription(if (selecting) android.R.string.cancel else 0)
        }
        val isSearching = menu?.findItem(R.id.action_search)?.isActionViewExpanded == true
        menu?.findItem(R.id.action_search)?.isVisible = !selecting || isSearching
        menu?.findItem(R.id.action_show_as_list)?.isVisible = !selecting
        menu?.findItem(R.id.action_settings)?.isVisible = !selecting
        menu?.findItem(R.id.action_show_in_folder)?.isVisible = false
        menu?.findItem(R.id.action_select_all)?.isVisible = selecting && !isSearching
        menu?.findItem(R.id.action_select_pictures)?.isVisible = canSelect && !selecting && !isSearching
        word = when {
            selecting -> R.string.select_all
            canSelect -> R.string.select
            else -> null
        }
        cancelButton.isVisible = isSearching
        switchBar.isVisible = hasSwitch && !selecting
        messageAnchor.isVisible = isSwitchBelow || selecting
        updateBottomPadding()
    }

    private fun showActions(selecting: Boolean, hasOneFile: Boolean) {
        val comesIn = selecting && !selectionBar.isVisible
        selectionBar.isVisible = selecting
        folderButton.isVisible = hasOneFile
        if (comesIn) springIn(selectionBar)
    }

    private fun springIn(bar: View) {
        if (!Motion.any) return
        bar.translationY = context.dpToDimension(89)
        SpringAnimation(bar, SpringAnimation.TRANSLATION_Y).setSpring(ordoSpring()).start()
    }

    /** After the title was set: it is the headline of the screen. */
    fun dressTitle() {
        val wordWidth = word?.let { resource ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = wordTextSize(context)
                typeface = Typeface.DEFAULT_BOLD
            }
            (paint.measureText(context.getString(resource)) / density).toInt() + 36
        } ?: 0
        val icons = if (word == R.string.select_all) 0 else 2 * 48
        binding.toolbar.asHeadline(if (isWide) 32f else 26f, 36f, buttonsDp = 2 * (margin / density).toInt() + 52 + icons + wordWidth)
    }

    fun dressSearch(searchView: SearchView) {
        searchView.background = InsetDrawable(GlassDrawable(context, context.dpToDimension(24)), 0, dp(3), dp(8), dp(3))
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

    fun timeline(sections: List<Int>, images: List<GalleryImage>, width: Int, hasMemories: Boolean): GalleryCells = mosaicCells(
        // About 200 dp on a wide screen, three beside each other on a phone.
        sections, galleryColumnsOfSize(if (isWide) (width / density / 200).roundToInt().coerceAtLeast(4) else 3), width,
        MosaicMetrics(
            dp(2), headerHeight(context), dp(if (isWide) 16 else 8), galleryMargin(context) - dp(HEADER_PADDING_DP),
            if (hasMemories) headerHeight(context) + memoryHeight(context) else 0
        ), isWide
    ) { index -> images[index].let { if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 0f } }

    fun albums(count: Int, width: Int): GalleryCells =
        albumCells(count, if (isWide) (width / density / 260).roundToInt().coerceAtLeast(3) else 2, width, dp(8), galleryMargin(context))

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
        val hasBar = isSwitchBelow || selectionBar.isVisible
        val bar = if (hasBar) maxOf(if (isSwitchBelow) switchBar.height else 0, selectionBar.height, dp(64)) + dp(13) else 0
        binding.recyclerView.updatePadding(bottom = bottomInset + bar + dp(8))
        bottomFade.isVisible = hasBar
        val height = bottomInset + bar + dp(FADE_DP)
        if (bottomFade.layoutParams.height != height) bottomFade.updateLayoutParams { this.height = height }
    }
}

private const val FADE_DP = 34

/** The one accent of Ordo Images: what is chosen. */
private val ACCENT = StudioTone.VIOLET

/** A header's own padding, which its place makes up for: its text stands on the margin, its glass begins a little before. */
private const val HEADER_PADDING_DP = 10

private val Context.isNight: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** A tablet, an open foldable, a phone on its side. */
private val Context.isWide: Boolean
    get() = resources.configuration.screenWidthDp >= 600

/** The one line that titles, headers and cards begin on; only the pictures of the grid reach to the edge. */
private fun galleryMargin(context: Context): Int = context.dpToDimensionPixelSize(if (context.isWide) 24 else 16)

private fun memoryHeight(context: Context): Int = context.dpToDimensionPixelSize(if (context.isWide) 233 else 195)

private fun headerTextSize(context: Context): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, if (context.isWide) 22f else 18f, context.resources.displayMetrics)

/** Room for one line of the header's text at any size of the system's font. */
private fun headerHeight(context: Context): Int =
    maxOf(context.dpToDimensionPixelSize(48), (headerTextSize(context) * 1.4f).toInt() + context.dpToDimensionPixelSize(18))

private fun roomForLine(context: Context): Int = context.resources.displayMetrics.widthPixels - 2 * galleryMargin(context)

/**
 * "Today" and, quieter, its date and how many pictures it has: every day the same way. [title] is what the classic design calls
 * the section, and what TalkBack says.
 */
internal fun TextView.showGalleryDay(title: String, word: String, date: String?, count: Int) {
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
        val padding = context.dpToDimensionPixelSize(HEADER_PADDING_DP)
        setPadding(padding, 0, padding, 0)
        ViewCompat.setAccessibilityHeading(this, true)
    }
    val pictures = resources.getQuantityString(R.plurals.gallery_album_count, count, count)
    text = SpannableStringBuilder(word).append(" ").append(listOfNotNull(date, pictures).joinToString(" · ")).apply {
        fun span(what: Any, start: Int, end: Int) = setSpan(what, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // 8 dp between the word and what belongs to it.
        span(ScaleXSpan(1.8f), word.length, word.length + 1)
        span(TypefaceSpan("sans-serif-medium"), word.length + 1, length)
        span(RelativeSizeSpan(0.78f), word.length + 1, length)
        span(
            ForegroundColorSpan(
                ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0xCC)
            ), word.length + 1, length
        )
    }
    contentDescription = "$title, $pictures"
    // A long day in large text stays on its line.
    shrinkInto(roomForLine(context), headerTextSize(context))
}

/**
 * While something is [selecting], every picture says whether it belongs to it: a filled mark on it and the picture a little
 * smaller, or an empty ring. With [animate] false it is simply there.
 */
internal fun GalleryImageItemBinding.showGallerySelection(selected: Boolean, selecting: Boolean, animate: Boolean) {
    root.findViewById<View>(R.id.selectionHint).isVisible = selecting && !selected
    val mark = selectionOverlay as ImageView
    if (mark.backgroundTintList == null) {
        mark.backgroundTintList = ColorStateList.valueOf(ACCENT.tone().deep)
        root.backgroundTintList = ColorStateList.valueOf(neutralRaised(root.context))
        // A tile that comes into the list selected gets its size only after this.
        root.addOnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (view.isSelected && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) {
                showGallerySelection(selected = true, selecting = true, animate = false)
            }
        }
    }
    // The same room around a large picture as around a small one.
    val room = root.context.dpToDimension(12)
    imageView.shapeAppearanceModel =
        imageView.shapeAppearanceModel.withCornerSize(if (selected) root.context.dpToDimension(6) else 0f)
    fun scale(size: Int) = if (selected && size > 0) 1f - room / size else 1f
    val scaleX = scale(root.width)
    val scaleY = scale(root.height)
    imageView.animate().cancel()
    mark.animate().cancel()
    if (!animate || !Motion.any) {
        imageView.scaleX = scaleX
        imageView.scaleY = scaleY
        mark.scaleX = 1f
        mark.scaleY = 1f
        return
    }
    val spring = OvershootInterpolator(2f)
    imageView.animate().scaleX(scaleX).scaleY(scaleY).setDuration(300).setInterpolator(spring).start()
    if (selected) {
        mark.scaleX = 0.2f
        mark.scaleY = 0.2f
        mark.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(spring).start()
    }
}

/**
 * An album's or a memory's card: round by [radiusDp], its text on a shade of its own that is as high as the text needs, 4.5:1 on
 * a white picture. It gives way under the finger, and a long name in large text keeps its words whole.
 */
internal fun GalleryAlbumItemBinding.dressCard(radiusDp: Int, nameSp: Float) {
    val context = root.context
    val radius = context.dpToDimension(radiusDp)
    imageView.shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(radius).build()
    root.findViewById<View>(R.id.cardFoot).background = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00060814, 0xB3060814.toInt(), 0xE6060814.toInt())
    ).apply { cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, radius, radius, radius, radius) }
    root.foreground = RippleDrawable(
        ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
    )
    root.springOnTouch()
    val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, nameSp, context.resources.displayMetrics)
    root.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
        // Not inside the layout pass: another size of the text asks for one more.
        view.post { nameText.shrinkWordsInto(view.width - context.dpToDimensionPixelSize(26), size) }
    }
}

/** The folders every phone has are called what the phone's language calls them. */
internal fun GalleryAlbum.displayName(context: Context): String = galleryAlbumDisplayName(context, name)

internal fun galleryAlbumDisplayName(context: Context, name: String): String = when {
    name.equals("camera", ignoreCase = true) -> context.getString(R.string.file_properties_image_equipment)
    name.equals("screenshots", ignoreCase = true) -> context.getString(R.string.home_screenshots)
    else -> name
}

/** The first album is the one shown large: Camera, or without one the album with the newest picture. */
internal fun List<GalleryAlbum>.withFeaturedFirst(): List<GalleryAlbum> {
    val featured = firstOrNull()?.takeIf { it.isCamera } ?: maxByOrNull { it.cover.timestampMillis } ?: return this
    return listOf(featured) + filter { it !== featured }
}

/** The row "Memories" above today: a card for each year, on a phone with a glimpse of the next one. */
internal class GalleryMemoriesHolder(view: View, private val load: (ImageView, GalleryImage) -> Unit) : RecyclerView.ViewHolder(view) {
    private val context = view.context
    private val list = view.findViewById<ViewGroup>(R.id.memoriesList)

    init {
        val margin = galleryMargin(context)
        view.findViewById<TextView>(R.id.memoriesTitle).apply {
            setPadding(margin, 0, margin, 0)
            shrinkInto(roomForLine(context), headerTextSize(context))
        }
        view.findViewById<View>(R.id.memoriesScroll).setPadding(margin, 0, margin, 0)
    }

    fun bind(memories: List<GalleryMemory>, onClick: (GalleryMemory) -> Unit) {
        list.removeAllViews()
        val gap = context.dpToDimensionPixelSize(8)
        val height = memoryHeight(context)
        val share = (roomForLine(context) - gap * (memories.size - 1)) / memories.size
        // Upright cards of 3 to 4; a few of them share the row instead of leaving half of it empty.
        val width = if (share > height * 3 / 4) minOf(share, height * 5 / 2) else height * 3 / 4
        memories.forEachIndexed { index, memory ->
            val card = GalleryAlbumItemBinding.bind(
                LayoutInflater.from(context).inflate(R.layout.gallery_album_item_design, list, false)
            )
            val years = context.resources.getQuantityString(R.plurals.gallery_years_ago, memory.yearsAgo, memory.yearsAgo)
            val count = context.resources.getQuantityString(R.plurals.gallery_album_count, memory.images.size, memory.images.size)
            val day = Instant.ofEpochMilli(memory.images.first().dateTakenMillis).atZone(ZoneId.systemDefault())
            card.nameText.text = years
            card.countText.text = "${day.year} · $count"
            card.root.contentDescription = "$years, $count"
            card.dressCard(radiusDp = 12, nameSp = if (context.isWide) 22f else 18f)
            card.root.setOnClickListener { onClick(memory) }
            card.root.layoutParams =
                LinearLayout.LayoutParams(width, height).apply { if (index > 0) marginStart = gap }
            list.addView(card.root)
            load(card.imageView, memory.images.first())
        }
    }
}
