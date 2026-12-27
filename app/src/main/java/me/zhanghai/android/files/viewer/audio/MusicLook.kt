/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.MusicLauncherActivityBinding
import me.zhanghai.android.files.databinding.MusicLibraryActionsBinding
import me.zhanghai.android.files.databinding.MusicLibraryAlbumBinding
import me.zhanghai.android.files.databinding.MusicLibraryHeaderBinding
import me.zhanghai.android.files.databinding.MusicLibraryRowBinding
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * How Ordo Music's library looks in the new design: soft light behind everything, big rounded covers, glass under the playing
 * row. [MusicLauncherActivity] asks it where the two designs differ and has none in the classic design.
 */
internal class MusicLook(private val activity: Activity, private val binding: MusicLauncherActivityBinding) {
    private val display = ResourcesCompat.getFont(activity, R.font.ordo_display)
    private val highlight = ColorStateList.valueOf(
        MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorControlHighlight)
    )
    val rowArtSize = activity.dpToDimensionPixelSize(55)
    val rowArtRadius = activity.dpToDimension(21f)
    val coverRadius = activity.resources.getDimension(R.dimen.music_cover_radius)
    val headerRadius = activity.dpToDimension(34f)

    /** The accent as it reads on a dimmed cover, for the moving bars. */
    @ColorInt
    val barsColor: Int = generateSequence(MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorPrimary)) {
        ColorUtils.blendARGB(it, Color.WHITE, 0.15f)
    }.first { ColorUtils.calculateContrast(it, DIMMED_COVER) >= 4.5 }

    init {
        // On the window, so that the light reaches under the system bars.
        activity.window.setBackgroundDrawable(AmbientDrawable(activity))
        (binding.root as? androidx.drawerlayout.widget.DrawerLayout)?.setStatusBarBackground(null)
        val content = binding.content
        for (view in listOf(content.root, content.appBar, content.tabs)) view.background = null
        content.collapsingToolbar.contentScrim = null
        content.toolbar.apply {
            // The name stands beside the round buttons instead of in a tall header of its own.
            setTitleTextAppearance(activity, R.style.TextAppearance_Ordo_Display_Music)
            val letters = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics)
            layoutParams.height = maxOf(activity.dpToDimensionPixelSize(64), (letters * 1.7f).toInt())
        }
    }

    fun styleRow(row: MusicLibraryRowBinding) {
        row.art.root.layoutParams = row.art.root.layoutParams.apply { width = rowArtSize; height = rowArtSize }
        row.numberSlot.layoutParams = row.numberSlot.layoutParams.apply { width = rowArtSize }
    }

    fun styleAlbum(album: MusicLibraryAlbumBinding) {
        album.title.setTypeface(album.title.typeface, android.graphics.Typeface.BOLD)
        album.root.background = null
        album.root.springOnTouch()
    }

    fun styleHeader(header: MusicLibraryHeaderBinding) {
        header.title.typeface = display
    }

    /** "Play" is the page's one gradient pill, "Shuffle" a pane of glass beside it. */
    fun styleActions(actions: MusicLibraryActionsBinding) {
        actions.play.background = gradientPill(actions.play)
        actions.play.setTextColor(Color.WHITE)
        actions.play.iconTint = ColorStateList.valueOf(Color.WHITE)
        actions.shuffle.apply {
            insetTop = 0
            insetBottom = 0
            cornerRadius = activity.dpToDimensionPixelSize(28)
            backgroundTintList = ContextCompat.getColorStateList(context, R.color.music_glass)
            strokeColor = ContextCompat.getColorStateList(context, R.color.music_glass_rim)
            setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
            iconTint = ColorStateList.valueOf(StudioTone.ORANGE.tone().let { if (isNight) it.light else it.deep })
        }
        listOf(actions.play, actions.shuffle).forEach(View::springOnTouch)
    }

    private val isNight: Boolean
        get() = activity.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun gradientPill(button: MaterialButton): Drawable {
        // The deep tones, on which white words keep 4.5:1.
        val colours = listOf(StudioTone.VIOLET, StudioTone.BLUE, StudioTone.CYAN).map { it.tone().deep }.toIntArray()
        val pill = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colours)
        pill.cornerRadius = button.context.dpToDimension(28f)
        return RippleDrawable(highlight, pill, null)
    }

    /** Behind a row: nothing at rest, glass while its song plays, the accent while it is selected. */
    fun rowBackground(playing: Boolean = false, @ColorInt selected: Int? = null): Drawable {
        val radius = activity.dpToDimension(26f)
        val shape = when {
            selected != null -> GradientDrawable().apply { cornerRadius = radius; setColor(selected) }
            playing -> GlassDrawable(activity, radius)
            else -> null
        }
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        return RippleDrawable(highlight, shape?.let(::inset), inset(mask))
    }

    // As a layer with insets: an InsetDrawable would report them as the row's padding.
    private fun inset(drawable: Drawable) = LayerDrawable(arrayOf(drawable)).apply {
        val side = activity.dpToDimensionPixelSize(8)
        setLayerInset(0, side, 0, side, 0)
    }

    private companion object {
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
