/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import com.google.android.material.appbar.AppBarLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/**
 * A screen of rows and cards: settings, storage, trash, vault and their like. In the new design CustomThemeHelper gives it a
 * neutral ground (ThemeOverlay.Ordo.Page), on which [dressPage] arranges its title and its edges.
 */
interface PageActivity

/** Wide screens show rows side by side, so that a row's name and its value are not a screen apart. */
fun pageColumns(context: Context): Int = when {
    context.resources.configuration.screenWidthDp >= 1200 -> 3
    context.resources.configuration.screenWidthDp >= 840 -> 2
    else -> 1
}

/** The units a grid of [pageColumns] has, so that a row can hold one, two or three cards that fill it. */
const val PAGE_UNITS = 6

/**
 * How many of the [PAGE_UNITS] the card at [index] of [count] takes: every row is full, the last ones share what is left over
 * as two and two rather than three and one.
 */
fun pageCardSpan(index: Int, count: Int, columns: Int): Int {
    if (columns <= 1) return PAGE_UNITS
    val rest = count % columns
    val row = when {
        rest == 0 -> columns
        columns == 3 && rest == 1 && count > 1 && index >= count - 4 -> 2
        index >= count - rest -> rest
        else -> columns
    }
    return PAGE_UNITS / row
}

private val Context.isWide: Boolean
    get() = resources.configuration.screenWidthDp >= 600

/** The one line that the title, the headings and the cards of a page begin on. */
fun pageMargin(context: Context): Int = context.resources.getDimensionPixelSize(R.dimen.page_margin)

/**
 * The new design's frame of a [PageActivity]; nothing in the classic one. Call it once [toolbar] is the action bar. A page
 * whose title is the name of a file has it in [titleSp] instead of as a headline, and on [oneLine].
 */
fun AppCompatActivity.dressPage(toolbar: Toolbar, titleSp: Float = if (isWide) 32f else 24f, oneLine: Boolean = false) {
    if (!Settings.isNewDesign) return
    val ground = getColorByAttr(android.R.attr.colorBackground)
    window.setBackgroundDrawable(ColorDrawable(ground))
    drawToTheEdge()

    // A frame with a progress line can lie between the two.
    val appBar = generateSequence(toolbar.parent) { it.parent }.first { it is AppBarLayout } as AppBarLayout
    val page = appBar.parent as CoordinatorLayout
    page.statusBarBackground = null
    appBar.stateListAnimator = null
    appBar.elevation = 0f
    appBar.isLiftOnScroll = false
    appBar.setBackgroundColor(ground)

    val margin = pageMargin(this)
    toolbar.minimumHeight = dpToDimensionPixelSize(64)
    toolbar.updateLayoutParams { height = ViewGroup.LayoutParams.WRAP_CONTENT }
    toolbar.contentInsetStartWithNavigation = dpToDimensionPixelSize(60)
    // The panes of the buttons stand on the margin: they are 40 dp wide in a target of 56 and of 48 dp.
    toolbar.updatePaddingRelative(start = margin - dpToDimensionPixelSize(8), end = margin - dpToDimensionPixelSize(4))
    toolbar.roundButtons()
    toolbar.keepHeadline(margin, titleSp, oneLine)

    // Every page has its content right after its title bar.
    val content = page.getChildAt(page.indexOfChild(appBar) + 1)
    content.foreground = fade(GradientDrawable.Orientation.TOP_BOTTOM, ground, dpToDimensionPixelSize(13))
    page.addView(bottomFade(ground), page.indexOfChild(content) + 1)
}

/** The title is set again and again (a selection counts in it), and its buttons come and go: it fits each time. */
fun Toolbar.keepHeadline(margin: Int, sp: Float, oneLine: Boolean = false) {
    val density = resources.displayMetrics.density
    var last: Pair<CharSequence?, Int>? = null
    fun fit() {
        // The kit stands its buttons at the top of a bar that is taller than they are; here all share one middle.
        for (child in children) if (child is ImageButton || child is ActionMenuView) {
            val gravity = (child.layoutParams as Toolbar.LayoutParams).gravity
            val centred = (gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) or Gravity.CENTER_VERTICAL
            if (gravity != centred) child.updateLayoutParams<Toolbar.LayoutParams> { this.gravity = centred }
        }
        // The menu, and what a layout put into the bar.
        val buttons = children.filter { it !is TextView && it !is ImageButton }
            .flatMap { if (it is ActionMenuView) it.children else sequenceOf(it) }.filter { it.isVisible }.sumOf { it.measuredWidth }
        val now = title to buttons
        if (now == last) return
        last = now
        // Joined letters come apart with a spacing of their own.
        if (layoutDirection == View.LAYOUT_DIRECTION_RTL) children.filterIsInstance<TextView>().forEach { it.letterSpacing = 0f }
        asHeadline(sp, sp * 1.2f, buttonsDp = ((2 * margin + buttons) / density).toInt() + 60, oneLine)
    }
    fit()
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post(::fit) }
}

/** What scrolls passes softly under the title instead of being cut there. */
private fun fade(orientation: GradientDrawable.Orientation, color: Int, height: Int): Drawable =
    object : Drawable() {
        private val paint = Paint()

        override fun onBoundsChange(bounds: Rect) {
            val (from, to) = if (orientation == GradientDrawable.Orientation.TOP_BOTTOM) color to ColorUtils.setAlphaComponent(color, 0)
            else ColorUtils.setAlphaComponent(color, 0) to color
            paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), from, to, Shader.TileMode.CLAMP)
        }

        override fun draw(canvas: Canvas) = canvas.drawRect(0f, 0f, bounds.width().toFloat(), height.toFloat(), paint)

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

/** The page goes out softly behind the buttons of the system, which stand on nothing of their own. */
private fun AppCompatActivity.bottomFade(ground: Int): View = View(this).apply {
    id = R.id.pageBottomFade
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    fitsSystemWindows = true
    background = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(ColorUtils.setAlphaComponent(ground, 0), ColorUtils.setAlphaComponent(ground, 0xE6))
    )
    layoutParams = CoordinatorLayout.LayoutParams(CoordinatorLayout.LayoutParams.MATCH_PARENT, 0).apply { gravity = Gravity.BOTTOM }
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        view.updateLayoutParams { height = if (bars == 0) 0 else bars + dpToDimensionPixelSize(13) }
        insets
    }
}
