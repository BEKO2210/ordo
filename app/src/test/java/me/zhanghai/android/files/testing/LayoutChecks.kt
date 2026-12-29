/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ScrollingView
import com.google.android.material.chip.Chip
import me.zhanghai.android.files.filelist.BreadcrumbLayout
import me.zhanghai.android.files.ui.WordBreaks

/**
 * What a zoomed display with a large font breaks, found in the laid-out views below [root]: buttons and texts cut
 * off by a parent or left without room, two of them on top of each other, labels shortened, clipped or broken inside
 * a word. Rows that scroll may run past their edge; what is visible of them must still not overlap anything.
 * Needs real text measurement: @GraphicsMode(NATIVE). Empty when the layout is sound.
 */
fun layoutProblems(root: ViewGroup): List<String> {
    val problems = mutableListOf<String>()
    val views = mutableListOf<View>()
    fun collect(view: View) {
        if (view.visibility != View.VISIBLE) return
        if (view is ViewGroup) {
            (0 until view.childCount).forEach { collect(view.getChildAt(it)) }
        } else if (view is TextView || view is ImageButton || view.isClickable) {
            views += view
        }
    }
    collect(root)
    val visible = views.mapNotNull { view ->
        val name = view.describe()
        val rect = Rect(0, 0, view.width, view.height)
        root.offsetDescendantRectToMyCoords(view, rect)
        val clip = Rect(0, 0, root.width, root.height)
        var scrolls = false
        var cutBy: View? = null
        var parent = view.parent
        while (parent is ViewGroup && parent !== root.parent) {
            val bounds = Rect(0, 0, parent.width, parent.height)
            if (parent !== root) root.offsetDescendantRectToMyCoords(parent, bounds)
            if (parent !== root && parent is HorizontalScrollView && parent.parent is BreadcrumbLayout) {
                // The viewport stays still while its content scrolls.
                bounds.offset(parent.scrollX, parent.scrollY)
            }
            if (cutBy == null && !bounds.contains(rect)) cutBy = parent
            // Scrolled out of sight: intersect() leaves the rectangle alone when nothing is in common.
            if (!clip.intersect(bounds)) clip.setEmpty()
            if (parent is HorizontalScrollView || parent is ScrollView || parent is ScrollingView) scrolls = true
            parent = parent.parent
        }
        val labelled = view is Button || view is ImageButton || (view is TextView && view.text.isNotEmpty())
        if (labelled && (view.width == 0 || view.height == 0)) {
            problems += "$name has no room (${view.width}x${view.height})"
        } else if (labelled && !scrolls && cutBy != null) {
            problems += "$name $rect is cut off by ${cutBy.describe()}"
        }
        if (view is TextView) problems += labelProblems(view).map { "$name: $it" }
        if (rect.intersect(clip) && labelled) view to rect else null
    }
    // MaterialButtonToggleGroup lets neighbours share their outline, hence the tolerance.
    val tolerance = (2 * root.resources.displayMetrics.density).toInt()
    for (i in visible.indices) {
        for (j in i + 1 until visible.size) {
            val overlap = Rect(visible[i].second)
            if (overlap.intersect(visible[j].second) && overlap.width() > tolerance && overlap.height() > tolerance) {
                problems += "${visible[i].first.describe()} ${visible[i].second} overlaps " +
                    "${visible[j].first.describe()} ${visible[j].second}"
            }
        }
    }
    return problems
}

private fun labelProblems(view: TextView): List<String> {
    val layout = view.layout ?: return emptyList()
    val text = layout.text
    if (text.isEmpty()) return emptyList()
    val problems = mutableListOf<String>()
    val lines = 0 until layout.lineCount
    if (lines.any { layout.getEllipsisCount(it) > 0 }) problems += "shortened with an ellipsis"
    if (view.maxLines in 1 until layout.lineCount) problems += "${layout.lineCount} lines, ${view.maxLines} shown"
    val ends = IntArray(layout.lineCount - 1) { layout.getLineEnd(it) }
    if (WordBreaks.midWord(text, ends).isNotEmpty()) {
        problems += "breaks inside a word: " + lines.joinToString("|") {
            text.subSequence(layout.getLineStart(it), layout.getLineEnd(it))
        }
    }
    // A chip draws its text itself, inside its own drawable. The space at the end of a line may stand outside.
    val room = view.width - view.totalPaddingLeft - view.totalPaddingRight
    if (view !is Chip && view.width > 0 && lines.any { layout.getLineMax(it) > room + 1 }) {
        problems += "wider than its room of $room px"
    }
    return problems
}

private fun View.describe(): String {
    val id = if (id != View.NO_ID) runCatching { resources.getResourceEntryName(id) }.getOrNull() else null
    val label = (this as? TextView)?.text?.takeIf { it.isNotEmpty() } ?: contentDescription
    return listOfNotNull(javaClass.simpleName, id, label?.let { "\"$it\"" }).joinToString(" ")
}

/** Runs what is posted and lays the window out again, as the next frames on a device would. */
fun settleLayout(activity: android.app.Activity) {
    val decor = activity.window.decorView
    val metrics = activity.resources.displayMetrics
    val width = decor.width.takeIf { it > 0 } ?: metrics.widthPixels
    val height = decor.height.takeIf { it > 0 } ?: metrics.heightPixels
    // Three rounds: a fit that runs after one layout (the toolbar's actions, the value label) asks for the next.
    repeat(3) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, width, height)
    }
}

/** A phone with the display zoom at its maximum; with German, the language of the long labels. */
const val ZOOMED_PHONE = "de-w320dp-h640dp-xhdpi"
