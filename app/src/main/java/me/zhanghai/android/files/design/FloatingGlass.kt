/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.ColorInt
import androidx.appcompat.view.menu.ActionMenuItemView
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import eightbitlab.com.blurview.BlurTarget
import eightbitlab.com.blurview.BlurView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.setUpGlass
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

private const val ON_PICTURES_ALPHA = 0xD9
private const val SOFT_SHADOW = 0xFF1E2A4A.toInt()

/** What lies behind photos, films and covers: neutral, so that it does not colour them. Black stays black (night mode "black"). */
@ColorInt
fun neutralBackdrop(context: Context): Int {
    val background = context.getColorByAttr(android.R.attr.colorBackground)
    return when {
        ColorUtils.calculateLuminance(background) > 0.5 -> 0xFFF7F8F9.toInt()
        background == Color.BLACK -> Color.BLACK
        else -> 0xFF0E0F11.toInt()
    }
}

/** One neutral step above [neutralBackdrop], for what floats over it. */
@ColorInt
private fun neutralBar(context: Context): Int = if (isLight(context)) Color.WHITE else 0xFF1A1B1E.toInt()

/** The step after that: buttons on the ground. */
@ColorInt
fun neutralRaised(context: Context): Int = if (isLight(context)) 0xFFE6E8EB.toInt() else 0xFF303338.toInt()

/** What is active on a bar. */
@ColorInt
fun neutralActive(context: Context): Int = if (isLight(context)) 0xFFD5D9DF.toInt() else 0xFF565A62.toInt()

/** The text of a button that shares a title bar with the title: it grows with the system's text only so far. */
fun wordTextSize(context: Context): Float = minOf(
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, if (context.resources.configuration.smallestScreenWidthDp >= 600) 16f else 14f, context.resources.displayMetrics
    ), context.dpToDimension(17)
)

private fun isLight(context: Context): Boolean = ColorUtils.calculateLuminance(neutralBackdrop(context)) > 0.5

/** What androidx lays there by itself. */
private val WHITE_BUTTONS_STRIP = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

/**
 * The system lays no strip of its own behind its buttons: what is on the screen reaches its edge. Through androidx, as Android 15
 * ignores an app's own colours there and Play lists the calls that set them (SystemBarsTest).
 */
fun Activity.drawToTheEdge() {
    val bars = WindowInsetsControllerCompat(window, window.decorView)
    val lightStatus = bars.isAppearanceLightStatusBars
    val lightNavigation = bars.isAppearanceLightNavigationBars
    // Not "auto", which is what lays the strip there.
    val clear = when {
        lightNavigation -> SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        // Android 7 can only draw white buttons: on a light screen they need the strip.
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O && isLight(this) -> SystemBarStyle.dark(WHITE_BUTTONS_STRIP)
        else -> SystemBarStyle.dark(Color.TRANSPARENT)
    }
    (this as ComponentActivity).enableEdgeToEdge(navigationBarStyle = clear)
    // A screen may have chosen its signs already.
    bars.isAppearanceLightStatusBars = lightStatus
    bars.isAppearanceLightNavigationBars = lightNavigation
}

/** This tool's colour for a sign that lies on glass, 3:1 on it in the dark and in the light mode. */
@ColorInt
fun StudioTone.signColor(night: Boolean): Int = tone().let { if (night) it.light else it.deep }

/** Glass that floats over pictures, dense enough for text on it. For a piece without a blur of its own. */
fun denseGlass(context: Context, radius: Float): Drawable = LayerDrawable(
    arrayOf(
        GradientDrawable().apply {
            cornerRadius = radius
            setColor(ColorUtils.setAlphaComponent(neutralBar(context), ON_PICTURES_ALPHA))
        },
        GlassDrawable(context, radius)
    )
)

/**
 * This bar floats over what [target] shows: blurred, round, neutral and dense enough for text, with light on its rim.
 * On light ground, where the rim hardly shows, a soft shadow lifts it off.
 */
fun BlurView.floatAsGlass(target: BlurTarget, activity: Activity, radius: Float) {
    val color = neutralBar(context)
    setUpGlass(target, color, activity)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setOverlayColor(ColorUtils.setAlphaComponent(color, ON_PICTURES_ALPHA))
    }
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radius)
            // Behind something opaque the system leaves a gap in the shadow, which showed as a second edge below the bar.
            outline.alpha = 0.99f
        }
    }
    clipToOutline = true
    elevation = if (isLight(context)) context.dpToDimension(4) else 0f
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        outlineSpotShadowColor = SOFT_SHADOW
        outlineAmbientShadowColor = SOFT_SHADOW
    }
    // An empty picture asks for no room of its own and then fills the bar.
    addView(
        ImageView(context).apply {
            background = GlassDrawable(context, radius)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
    )
}

/** Every button of this toolbar, icon or word, on a round neutral ground, also those that come later (a search, a selection). */
fun Toolbar.roundButtons() {
    // The menu uses a view again for another item: an icon may become a word.
    fun isNew(view: View, kind: String): Boolean {
        if (view.getTag(R.id.glassButton) == kind) return false
        view.setTag(R.id.glassButton, kind)
        return true
    }
    fun dress(view: View) {
        if (isNew(view, "icon")) view.background = roundGround(context, isWord = false)
    }
    fun dressWord(view: TextView) {
        if (!isNew(view, "word")) return
        view.background = roundGround(context, isWord = true)
        val padding = context.dpToDimensionPixelSize(16)
        view.setPaddingRelative(padding - context.dpToDimensionPixelSize(4), 0, padding, 0)
        view.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, wordTextSize(context))
    }
    fun dressAll() = children.forEach { child ->
        // The logo is an ImageView too, but no ImageButton.
        if (child is android.widget.ImageButton) dress(child)
        if (child is ActionMenuView) child.children.forEach {
            // A menu item is a text view: a word or an icon.
            if (it is ActionMenuItemView && it.text.isNotEmpty()) dressWord(it)
            else if (it is ActionMenuItemView || it is ImageView) {
                // The kit's "more" button is 40 dp wide: small to hit, and its pane 4 dp off the margin.
                // Only once: setting it asks for a layout, and this runs after each one.
                val width = context.dpToDimensionPixelSize(48)
                if (it is ImageView && it.minimumWidth != width) it.minimumWidth = width
                dress(it)
            }
        }
    }
    dressAll()
    // Not inside the layout pass: the new background asks for another one.
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { dressAll() } }
}

/** 40 dp high in a target of 48, so that neighbours stand 8 dp apart; around a word as wide as that. */
private fun roundGround(context: Context, isWord: Boolean): Drawable {
    val size = context.dpToDimensionPixelSize(40)
    val inset = context.dpToDimensionPixelSize(4)
    fun ground(@ColorInt color: Int): Drawable {
        val shape = GradientDrawable().apply { cornerRadius = size / 2f; setColor(color) }
        return if (isWord) {
            InsetDrawable(shape, 0, inset, inset, inset)
        } else {
            LayerDrawable(arrayOf(shape)).apply {
                setLayerSize(0, size, size)
                setLayerGravity(0, Gravity.CENTER)
            }
        }
    }
    return RippleDrawable(
        ColorStateList.valueOf(context.getColorByAttr(android.R.attr.colorControlHighlight)), ground(neutralRaised(context)),
        ground(Color.WHITE)
    )
}

/**
 * The title of this toolbar as a headline, up to [maxDp] high however large the system's text is: it shares its line with
 * [buttonsDp] of buttons, and goes on in a second line instead of being cut. Call it whenever the title was set.
 * On [oneLine] the middle of a long name is left out: its beginning and its ending say which file it is.
 */
fun Toolbar.asHeadline(sp: Float, maxDp: Float, buttonsDp: Int, oneLine: Boolean = false) {
    val view = children.filterIsInstance<TextView>().firstOrNull { it.text == title } ?: return
    val size = minOf(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics), context.dpToDimension(maxDp))
    val room = resources.displayMetrics.widthPixels - context.dpToDimensionPixelSize(buttonsDp)
    if (oneLine) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        view.isSingleLine = true
        view.ellipsize = TextUtils.TruncateAt.MIDDLE
        return
    }
    // One line as long as that is still a title; the screen must not move because the title changed.
    view.shrinkInto(room, size)
    if (view.textSize < context.dpToDimension(16)) view.shrinkWordsInto(room, size)
    view.isSingleLine = false
    view.maxLines = 2
}

/** Makes the text of this one-line view smaller until it fits into [width] pixels; [size] is the size it should have. */
fun TextView.shrinkInto(width: Int, size: Float) = shrink(listOf(text), width, size)

/** The same for a text that may take several lines: its longest word fits, as a word never breaks. */
fun TextView.shrinkWordsInto(width: Int, size: Float) = shrink(text.split(' ').map { "$it " }, width, size)

private fun TextView.shrink(pieces: List<CharSequence>, width: Int, size: Float) {
    if (width <= 0) return
    val paint = android.text.TextPaint(paint).apply { textSize = size }
    val needed = pieces.maxOf { android.text.Layout.getDesiredWidth(it, paint) }
    setTextSize(TypedValue.COMPLEX_UNIT_PX, if (needed > width) size * width / needed else size)
}

