/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.marginEnd
import androidx.core.view.marginStart
import androidx.core.view.updateLayoutParams
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

/*
 * The glass of Ordo Video in the new design: panes, round buttons, pills and orbs that its library, player and sheets share.
 */

/**
 * One accent for everything on Ordo Video's screens in the new design: the colour somebody chose (the video app's own, Ordo's, a
 * colour world, the wallpaper's), else the orange of playing. Before the views are made, so that all of them take it.
 */
internal fun Activity.applyVideoAccent() {
    if (!Settings.isNewDesign || ColourWorld.current != null || Settings.WALLPAPER_COLORS.valueCompat ||
        Settings.VIDEO_ACCENT.valueCompat != getString(R.string.pref_default_value_app_accent) ||
        Settings.ACCENT.valueCompat != getString(R.string.pref_default_value_accent)) return
    theme.applyStyle(if (isDarkScreen) R.style.ThemeOverlay_Ordo_Video_Dark else R.style.ThemeOverlay_Ordo_Video_Light, true)
}

/** The accent of this screen as the two tones of an orb: light above, deep below, where white stands at 4.5:1. */
internal val Context.videoTone: KindTone
    get() {
        val accent = getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        if (accent == getColor(R.color.video_accent_dark) || accent == getColor(R.color.video_accent_light)) return StudioTone.ORANGE.tone()
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(accent, it) }
        val light = ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1], maxOf(hsl[2], 0.68f)))
        while (hsl[2] > 0.1f && ColorUtils.calculateContrast(-1, ColorUtils.HSLToColor(hsl)) < 4.5) hsl[2] -= 0.02f
        return KindTone(light, ColorUtils.HSLToColor(hsl))
    }

/** The accent where it stands for itself: light in the dark, deep in the light. */
@get:ColorInt
internal val Context.videoAccent: Int
    get() = videoTone.let { if (isDarkScreen) it.light else it.deep }

/** Behind pictures nothing competes with them: the calm grey of a cinema, or of paper. */
@get:ColorInt
internal val Context.videoPaper: Int
    get() = if (isDarkScreen) 0xFF111317.toInt() else 0xFFF5F6F8.toInt()

/** Whether this screen is dark by its theme. The player is even when the device is light, which its configuration does not say. */
internal val Context.isDarkScreen: Boolean
    get() = ColorUtils.calculateLuminance(getColorByAttr(com.google.android.material.R.attr.colorSurface)) < 0.5

/** This context as at night, for the kit's glass, which asks the configuration. */
internal fun Context.asNight(): Context = ContextThemeWrapper(this, theme).apply {
    applyOverrideConfiguration(Configuration().apply { uiMode = Configuration.UI_MODE_NIGHT_YES })
}

/** This context with a configuration that fits its theme ([isDarkScreen]). */
internal fun Context.asShown(): Context = if (isDarkScreen) asNight() else this

/** Glass over a moving picture: a dark pane under it, so that white text keeps 4.5:1 even over a white frame. */
internal fun filmGlass(night: Context, radiusDp: Float, @ColorInt pane: Int = FILM_PANE): Drawable = LayerDrawable(
    arrayOf(
        GradientDrawable().apply { setColor(pane); cornerRadius = night.dpToDimension(radiusDp) },
        GlassDrawable(night, night.dpToDimension(radiusDp))
    )
)

/** The face of a round button: [face] as a circle of [sizeDp] in the middle of a bigger touch target. */
internal class RoundButtonDrawable(context: Context, face: Drawable, sizeDp: Float) : RippleDrawable(
    ColorStateList.valueOf(ColorUtils.setAlphaComponent(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface), 0x40)),
    centred(context, face, sizeDp),
    centred(context, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1) }, sizeDp)
) {
    // Its size must not become the padding of the view, which holds the icon.
    override fun getPadding(padding: Rect): Boolean = false

    companion object {
        private fun centred(context: Context, face: Drawable, sizeDp: Float) = LayerDrawable(arrayOf(face)).apply {
            val size = context.dpToDimensionPixelSize(sizeDp)
            setLayerSize(0, size, size)
            setLayerGravity(0, Gravity.CENTER)
        }
    }
}

/** Glass on a screen of its own; in the light with an outline, or white would lie on white. */
private fun paneOf(shown: Context, radiusDp: Float): Drawable {
    val glass = GlassDrawable(shown, shown.dpToDimension(radiusDp))
    if (shown.isDarkScreen) return glass
    val outline = GradientDrawable().apply {
        cornerRadius = shown.dpToDimension(radiusDp)
        setStroke(shown.dpToDimensionPixelSize(1f), LIGHT_OUTLINE)
    }
    return LayerDrawable(arrayOf(glass, outline))
}

internal fun View.asGlassButton(sizeDp: Float, overFilm: Boolean) {
    val shown = context.asShown()
    val face = if (overFilm) filmGlass(shown, sizeDp / 2) else paneOf(shown, sizeDp / 2)
    background = RoundButtonDrawable(context, face, sizeDp)
}

/** The big round button of the primary action. */
internal fun View.asOrbButton(sizeDp: Float) {
    background = RoundButtonDrawable(context, OrbDrawable(context, context.videoTone), sizeDp)
}

/**
 * The toolbar's buttons as round glass, now and whenever its menu changes, and its title in Ordo's own voice, as big as fits
 * up to [titleSp]: a file's name is never cut off for its size alone. The outer buttons keep [edge] px from the side.
 */
internal fun Toolbar.asGlassBar(titleSp: Float, overFilm: Boolean, lines: Int = 1, edge: () -> Int) {
    val display = ResourcesCompat.getFont(context, R.font.ordo_display)
    val metrics = resources.displayMetrics
    // A bigger system font may make it a little bigger, not twice as big: it stands in one line beside the buttons.
    val biggest = minOf(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, titleSp, metrics), titleSp * 1.3f * metrics.density)
    val smallest = 14f * metrics.density
    fun dress() {
        for (child in children) when (child) {
            is ActionMenuView -> {
                child.children.filter { it.background !is RoundButtonDrawable }.forEach { it.asGlassButton(BUTTON_DP, overFilm) }
                if (child.marginEnd != edge()) child.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginEnd = edge() }
            }
            is android.widget.ImageButton -> {
                if (child.background !is RoundButtonDrawable) child.asGlassButton(BUTTON_DP, overFilm)
                if (child.marginStart != edge()) child.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = edge() }
            }
            is TextView -> if (child.isVisible && child.text == title) {
                child.setTypeface(display, Typeface.NORMAL)
                child.letterSpacing = -0.02f
                // Without it the letters stand lower than the buttons beside them.
                child.includeFontPadding = false
                if (child.maxLines != lines) {
                    child.isSingleLine = false
                    child.maxLines = lines
                }
                val others = children.filter { it !== child && it.isVisible }.sumOf { it.width + it.marginStart + it.marginEnd }
                val start = if (navigationIcon == null) contentInsetStart else 0
                val room = width - paddingLeft - paddingRight - others - start - titleMarginStart - titleMarginEnd
                val wanted = child.paint.measureText(child.text.toString()) / child.textSize / lines
                // A little less than the room: a text's width does not grow quite evenly with its size.
                val size = (room * 0.96f / maxOf(1f, wanted)).coerceIn(smallest, biggest)
                if (kotlin.math.abs(size - child.textSize) > 1f) child.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
            }
        }
    }
    addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { dress() } }
    dress()
}

/** A choice in a row of pills: glass, and the chosen one filled in the colour of the text. */
internal fun Chip.asGlassPill() {
    // A drawable of its own: the usual one paints a solid surface under its colour, and glass lets the light through.
    val word = text
    val checkable = isCheckable
    val checked = isChecked
    setChipDrawable(ChipDrawable.createFromAttributes(context, null, 0, R.style.Widget_Ordo_Video_Pill))
    text = word
    isCheckable = checkable
    isChecked = checked
    val dark = context.isDarkScreen
    val ink = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    val paper = context.getColorByAttr(com.google.android.material.R.attr.colorSurface)
    isCheckedIconVisible = false
    chipMinHeight = context.dpToDimension(38f)
    chipCornerRadius = context.dpToDimension(19f)
    chipStartPadding = context.dpToDimension(8f)
    chipEndPadding = context.dpToDimension(8f)
    chipBackgroundColor = checkedColors(ink, if (dark) 0x1FFFFFFF else 0xCCFFFFFF.toInt())
    chipStrokeWidth = context.dpToDimension(1f)
    chipStrokeColor = checkedColors(ink, if (dark) 0x3DFFFFFF else LIGHT_OUTLINE)
    setTextColor(checkedColors(paper, ink))
}

/** A button on glass in the player: dark, with a bright rim. */
internal fun MaterialButton.asGlassPill() {
    backgroundTintList = ColorStateList.valueOf(FILM_PANE)
    strokeColor = ColorStateList.valueOf(0x59FFFFFF)
    strokeWidth = context.dpToDimensionPixelSize(1f)
    stateListAnimator = null
    elevation = 0f
    setTextColor(-1)
    letterSpacing = 0f
    iconTint = ColorStateList.valueOf(-1)
}

/** The one primary action of a screen: a pill in the accent, on which white reads (4.5:1). */
internal fun MaterialButton.asPrimaryPill() {
    background = RippleDrawable(
        ColorStateList.valueOf(0x40FFFFFF),
        GradientDrawable().apply { setColor(context.videoTone.deep); cornerRadius = context.dpToDimension(100f) }, null
    )
    backgroundTintList = null
    stateListAnimator = null
    elevation = 0f
    setTextColor(-1)
    letterSpacing = 0f
    iconTint = ColorStateList.valueOf(-1)
}

/** A short word over the film (a value, the preview, the frame counter): glass instead of the plain dark pill. */
internal fun View.asGlassBubble(radiusDp: Float = 21f) {
    backgroundTintList = null
    background = filmGlass(context.asNight(), radiusDp, FILM_PANE)
}

/** A row to push fades at both ends instead of being cut. */
internal fun HorizontalScrollView.fadeEnds() {
    isHorizontalFadingEdgeEnabled = true
    setFadingEdgeLength(context.dpToDimensionPixelSize(21f))
}

internal fun checkedColors(@ColorInt checked: Int, @ColorInt other: Int) = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(checked, other)
)

/** A film's frame is often pale; what is left of it behind the dark veils should still be a colour. */
internal fun Bitmap.vivid(): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.7f) }) }
    Canvas(out).drawBitmap(this, 0f, 0f, paint)
    return out
}

/** Every view below this one, this one first. */
internal fun View.tree(): Sequence<View> = sequence {
    yield(this@tree)
    if (this@tree is ViewGroup) for (child in children) yieldAll(child.tree())
}

internal const val LIGHT_OUTLINE = 0x40475569
/** In a touch target of 48 dp: 8 dp between neighbours. */
internal const val BUTTON_DP = 40f
/** Dark enough for white text on a white frame. */
internal const val FILM_PANE = 0xC70E1014.toInt()
