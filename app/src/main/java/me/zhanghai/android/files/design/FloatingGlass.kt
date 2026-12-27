/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.view.menu.ActionMenuItemView
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import eightbitlab.com.blurview.BlurTarget
import eightbitlab.com.blurview.BlurView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.setUpGlass
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

private const val ON_PICTURES_ALPHA = 0xB8

/** For what stays dark in the light mode too, such as the glass over a picture: [GlassDrawable] asks the context. */
fun Context.alwaysNight(): Context = ContextThemeWrapper(this, theme).apply {
    applyOverrideConfiguration(Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES })
}

/** This tool's colour for a sign that lies on glass, 3:1 on it in the dark and in the light mode. */
@ColorInt
fun StudioTone.signColor(night: Boolean): Int = tone().let { if (night) it.light else it.deep }

/** Glass that floats over pictures, dense enough for text on it. For a piece without a blur of its own. */
fun denseGlass(context: Context, radius: Float): Drawable = LayerDrawable(
    arrayOf(
        GradientDrawable().apply {
            cornerRadius = radius
            setColor(ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorSurface), 0xD9))
        },
        GlassDrawable(context, radius)
    )
)

/** The one primary action of a screen, violet to blue to cyan; white text has 4.5:1 all along it. */
fun primaryPill(context: Context): Drawable = RippleDrawable(
    ColorStateList.valueOf(0x40FFFFFF),
    GradientDrawable(
        GradientDrawable.Orientation.LEFT_RIGHT,
        listOf(StudioTone.VIOLET, StudioTone.BLUE, StudioTone.CYAN).map { it.tone().deep }.toIntArray()
    ).apply { cornerRadius = context.dpToDimension(100) },
    null
)

/**
 * This bar floats over what [target] shows: blurred, tinted with [color], round, and with the light of [glass] on its content,
 * which has to fill it.
 */
fun BlurView.floatAsGlass(
    target: BlurTarget, activity: Activity, @ColorInt color: Int, radius: Float, glass: Drawable = GlassDrawable(context, radius)
) {
    setUpGlass(target, color, activity)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setOverlayColor(ColorUtils.setAlphaComponent(color, ON_PICTURES_ALPHA))
    }
    clipToRoundRect(radius)
    elevation = 0f
    getChildAt(0).background = glass
}

/** Every button of this toolbar on a round pane of glass, also those that come later (a search, a selection). */
fun Toolbar.glassButtons(glassContext: Context = context) {
    fun dress(view: View) {
        if (view.getTag(R.id.glassButton) != null) return
        view.setTag(R.id.glassButton, true)
        view.background = glassDisc(glassContext)
    }
    fun dressAll() = children.forEach { child ->
        // The logo is an ImageView too, but no ImageButton.
        if (child is android.widget.ImageButton) dress(child)
        if (child is ActionMenuView) child.children.forEach { if (it is ActionMenuItemView || it is ImageView) dress(it) }
    }
    dressAll()
    // Not inside the layout pass: the new background asks for another one.
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { dressAll() } }
}

private fun glassDisc(context: Context): Drawable {
    val size = context.dpToDimensionPixelSize(42)
    fun disc(drawable: Drawable) = LayerDrawable(arrayOf(drawable)).apply {
        setLayerSize(0, size, size)
        setLayerGravity(0, Gravity.CENTER)
    }
    val mask = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
    return RippleDrawable(
        ColorStateList.valueOf(context.getColorByAttr(android.R.attr.colorControlHighlight)),
        disc(GlassDrawable(context, size / 2f)), disc(mask)
    )
}

/**
 * The title of this toolbar as a headline, up to [maxDp] high however large the system's text is: it shares its line with
 * [buttonsDp] of buttons, and goes on in a second line instead of being cut. Call it whenever the title was set.
 */
fun Toolbar.asHeadline(sp: Float, maxDp: Float, buttonsDp: Int) {
    val view = children.filterIsInstance<TextView>().firstOrNull { it.text == title } ?: return
    val size = minOf(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics), context.dpToDimension(maxDp))
    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    // A word never breaks.
    val room = resources.displayMetrics.widthPixels - context.dpToDimension(buttonsDp)
    val longest = title.split(' ').maxOf { view.paint.measureText(it) }
    if (longest > room) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * room / longest)
    view.isSingleLine = false
    view.maxLines = 2
}

/** Makes the text of this one-line view smaller until it fits into [width] pixels; [size] is the size it should have. */
fun TextView.shrinkInto(width: Int, size: Float) {
    setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
    val needed = android.text.Layout.getDesiredWidth(text, paint)
    if (needed > width && width > 0) setTextSize(TypedValue.COMPLEX_UNIT_PX, size * width / needed)
}

