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
import me.zhanghai.android.files.ui.centreBarLabel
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

/** Navigation and overflow keep their separate signs. Labelled menu items share one solid surface. */
fun Toolbar.roundButtons(labelsOnly: Boolean = false) {
    fun dress(view: View) {
        if (view.getTag(R.id.glassButton) == "icon") return
        view.setTag(R.id.glassButton, "icon")
        val size = context.dpToDimensionPixelSize(40)
        fun ground(@ColorInt color: Int) = LayerDrawable(arrayOf(GradientDrawable().apply {
            cornerRadius = size / 2f
            setColor(color)
        })).apply {
            setLayerSize(0, size, size)
            setLayerGravity(0, Gravity.CENTER)
        }
        view.background = RippleDrawable(
            ColorStateList.valueOf(context.getColorByAttr(android.R.attr.colorControlHighlight)),
            ground(neutralRaised(context)), ground(Color.WHITE)
        )
    }

    fun dressAll() = children.forEach { child ->
        if (!labelsOnly && child is android.widget.ImageButton) dress(child)
        if (child is ActionMenuView) {
            var width = 0
            child.children.forEach { view ->
                if (view is ActionMenuItemView && view.labelAction()) {
                    if (view.visibility == View.VISIBLE) width += view.width
                } else if (!labelsOnly && (view is ActionMenuItemView || view is ImageView)) {
                    dress(view)
                }
            }
            if (child.getTag(R.id.glassButton) != width) {
                child.setTag(R.id.glassButton, width)
                child.background = if (width == 0) null else LayerDrawable(arrayOf(GradientDrawable().apply {
                    cornerRadius = context.dpToDimension(16)
                    setColor(neutralRaised(context))
                })).apply {
                    setLayerSize(0, width, context.dpToDimensionPixelSize(48))
                    setLayerGravity(0, Gravity.START or Gravity.CENTER_VERTICAL)
                }
            }
        }
    }
    dressAll()
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { dressAll() } }
}

/** AppCompat reuses the same child after expanding Search or entering selection mode. Keep its menu binding. */
private fun ActionMenuItemView.labelAction(): Boolean {
    val icon = when (id) {
        R.id.action_search, R.id.actionSearch -> R.drawable.search_icon_control_normal_24dp
        R.id.pdf_more, R.id.library_more -> R.drawable.more_line_icon_24dp
        R.id.action_select, R.id.action_select_pictures, R.id.action_select_all -> R.drawable.select_all_line_icon_24dp
        R.id.action_save -> R.drawable.save_icon_control_normal_24dp
        R.id.action_lock -> R.drawable.lock_line_icon_24dp
        else -> return false
    }
    val word = if (id == R.id.action_search || id == R.id.actionSearch) context.getString(R.string.pdf_tool_find) else itemData.title
    if (getTag(R.id.glassButton) != id || text != word || compoundDrawablesRelative[0]?.bounds?.width() != context.dpToDimensionPixelSize(18)) {
        setTag(R.id.glassButton, id)
        val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
        setIcon(null)
        if (id == R.id.actionSearch || id == R.id.library_more) isAllCaps = false
        text = word
        contentDescription = itemData.title
        setTextColor(ink)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(wordTextSize(context), context.dpToDimension(15)))
        letterSpacing = 0f
        val size = context.dpToDimensionPixelSize(18)
        val sign = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, icon)!!.mutate()
        sign.setTint(ink)
        sign.setBounds(0, 0, size, size)
        setCompoundDrawablesRelative(sign, null, null, null)
        compoundDrawablePadding = context.dpToDimensionPixelSize(5)
        val pad = context.dpToDimensionPixelSize(9)
        setPadding(pad, 0, pad, 0)
        background = RippleDrawable(ColorStateList.valueOf(context.getColorByAttr(android.R.attr.colorControlHighlight)),
            null, GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = context.dpToDimension(16) })
    }
    if (id != R.id.action_lock) centreBarLabel()
    return true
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

