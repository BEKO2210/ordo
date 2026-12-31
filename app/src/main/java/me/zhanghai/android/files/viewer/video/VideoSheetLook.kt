/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.CornerFamily
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.WordRow
import me.zhanghai.android.files.databinding.VideoSoundSheetBinding
import me.zhanghai.android.files.design.onTile
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.MasonryLayout
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.audio.KlangSheet

/** Shows this sheet of Ordo Video; in the new design its cards are calm panes. */
internal fun KlangSheet.showVideoSheet() {
    if (!Settings.isNewDesign) return show()
    val look = VideoSheetLook(context)
    look.dress(body.rootView)
    show()
    look.dressSheet(dialog)
}

/**
 * How Ordo Video's sheets look in the new design. It dresses the finished views of a sheet (cards, choices,
 * switches, symbols) by what they are, so every sheet keeps its content, ids and behaviour from the classic one.
 */
internal class VideoSheetLook(private val context: Context) {
    private val ink = context.videoInk
    private val voice = ResourcesCompat.getFont(context, R.font.ordo_display)
    @ColorInt
    private val mark = context.videoAccent

    /** Everything from [view] down. The sheet's own symbol only repeats its name, so the name starts where the cards do. */
    fun dress(view: View) {
        val views = view.tree().toList()
        views.forEach(::dressOne)
        val symbol = views.first { it.javaClass == ImageView::class.java || it.javaClass == AppCompatImageView::class.java }
        symbol.visibility = View.GONE
        val head = symbol.parent as ViewGroup
        head.children.first { it is TextView }.updatePaddingRelative(start = 0)
        // The line under it, if there is one.
        ((head.parent as ViewGroup).getChildAt((head.parent as ViewGroup).indexOfChild(head) + 1) as? TextView)
            ?.updateLayoutParams<ViewGroup.MarginLayoutParams> { marginStart = 0 }
    }

    private fun dressOne(view: View) {
        when (view) {
            is MaterialCardView -> view.apply {
                strokeWidth = 0
                background = raisedPane(context, 21f)
            }
            // The cards stand closer than in the classic sheets: the glass tells them apart already.
            is MasonryLayout -> {
                val half = context.dpToDimensionPixelSize(7f)
                (view.layoutParams as? ViewGroup.MarginLayoutParams)?.run {
                    leftMargin = -half
                    rightMargin = -half
                    if (topMargin < 0) topMargin = -half
                    if (bottomMargin < 0) bottomMargin = -half
                }
                view.children.forEach { (it.layoutParams as ViewGroup.MarginLayoutParams).setMargins(half, half, half, half) }
            }
            is Chip -> view.asGlassPill(ColorUtils.setAlphaComponent(ink, 0x14))
            is HorizontalScrollView -> view.fadeEnds()
            is MaterialSwitch -> view.apply {
                trackTintList = checkedColors(context.videoTone.deep, ColorUtils.setAlphaComponent(ink, 0x2E))
                thumbTintList = checkedColors(-1, ColorUtils.setAlphaComponent(ink, 0xB3))
                trackDecorationTintList = checkedColors(mark, ColorUtils.setAlphaComponent(ink, 0x66))
            }
            is MaterialButton -> dressButton(view)
            // Choices of one and of two lines side by side are equally high.
            is LinearLayout -> if (view.orientation == LinearLayout.HORIZONTAL && view !is MaterialButtonToggleGroup &&
                view.childCount > 1 && view.children.all { it is MaterialButton }) {
                view.isBaselineAligned = false
                view.children.forEach { it.layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT }
            }
            is ImageButton -> view.asGlassButton(38f, overFilm = false)
            is ImageView -> if (view.javaClass == ImageView::class.java || view.javaClass == AppCompatImageView::class.java) dressSymbol(view)
            is TextView -> if (ViewCompat.isAccessibilityHeading(view)) view.apply {
                typeface = voice
                letterSpacing = -0.02f
                includeFontPadding = false
                setTextColor(ink)
                compoundDrawableTintList = ColorStateList.valueOf(ink)
            } else if (view.compoundDrawableTintList != null) view.compoundDrawableTintList = ColorStateList.valueOf(ink)
        }
    }

    private fun dressButton(button: MaterialButton) {
        val disabled = ColorUtils.setAlphaComponent(ink, 0x61)
        fun colors(@ColorInt checked: Int, @ColorInt other: Int, @ColorInt off: Int) = ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(off, checked, other)
        )
        when {
            // A choice among several, or a step that looks like one.
            button.strokeWidth > 0 -> button.apply {
                backgroundTintList = colors(mark, ColorUtils.setAlphaComponent(ink, 0x14), 0)
                strokeColor = ColorStateList.valueOf(0)
                setTextColor(colors(onTile(mark), ink, disabled))
                if (iconTint != null) iconTint = colors(onTile(mark), ink, disabled)
            }
            // − and +
            button.text.isNullOrEmpty() -> button.apply {
                backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x24))
                iconTint = colors(ink, ink, disabled)
            }
            else -> button.apply {
                setTextColor(colors(mark, mark, disabled))
                iconTint = colors(mark, mark, disabled)
            }
        }
    }

    /** Symbols are quiet; only a tick says something and takes the accent. */
    private fun dressSymbol(symbol: ImageView) {
        if (symbol.imageTintList == null) return
        val tick = symbol.layoutParams.width == context.resources.getDimensionPixelSize(R.dimen.klang_touch_target)
        symbol.imageTintList = ColorStateList.valueOf(if (tick) mark else ink)
    }

    /**
     * The Sound sheet in plain words, and its switch where it belongs: it turns the equalizer on, not the sound. [binding] keeps
     * its ids; VideoSoundSheet goes on filling it.
     */
    fun dressSound(binding: VideoSoundSheetBinding) {
        val switch = binding.equalizerEnabled
        (switch.parent as ViewGroup).removeView(switch)
        val stage = binding.equalizerCurve.parent as LinearLayout
        stage.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context, null, 0, R.style.Widget_Ordo_Klang_Title).apply {
                setText(R.string.audio_sound_equalizer)
                typeface = voice
                ViewCompat.setAccessibilityHeading(this, true)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(switch)
        }, 0)
        val res = context.resources
        for (text in binding.root.tree().filterIsInstance<TextView>()) when (text.text.toString()) {
            res.getString(R.string.audio_sound_curve_hint) -> text.setText(R.string.video_look_curve_hint)
            res.getString(R.string.video_sound_understand_summary) -> text.setText(R.string.video_look_understand_summary)
        }
        binding.dialogRow.summary.setText(R.string.video_look_voices_summary)
        binding.dialogRow.icon.setImageResource(R.drawable.video_voice_line_icon_24dp)
        binding.isolateRow.summary.setText(R.string.video_look_isolate_summary)
        // "Light · 10 LU" without its unit.
        for (choice in listOf(binding.dialogLight, binding.dialogStrong, binding.levelTargetOriginal, binding.levelTargetOnTheGo)) {
            choice.text = choice.text.toString().substringBefore(" · ")
        }
        binding.understand.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        // The presets set the equalizer's curve: they belong to its card, which already says what they are for.
        val presets = binding.presets.parent as View
        val column = presets.parent as ViewGroup
        column.removeViewAt(column.indexOfChild(presets) - 1)
        column.removeView(presets)
        stage.addView(presets, 1)
    }

    /** The sheet's own surface: round shoulders, one calm colour. */
    fun dressSheet(dialog: Dialog) {
        (context as? VideoPlayerActivity)?.let { VideoMoreSheet.returnOnBack(it, dialog as ComponentDialog) }
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        // Its behaviour gives it a background of its own with the first layout; this one replaces it before anything is drawn.
        sheet.doOnLayout {
            val radius = context.dpToDimension(28f)
            sheet.backgroundTintList = null
            sheet.background = MaterialShapeDrawable(
                ShapeAppearanceModel.builder().setTopLeftCorner(CornerFamily.ROUNDED, radius)
                    .setTopRightCorner(CornerFamily.ROUNDED, radius).build()
            ).apply { fillColor = ColorStateList.valueOf(context.videoBar) }
        }
    }
}

/**
 * The entries of ⋮ › More as tiles in the new design: the symbol on a round pane with the name under it, in one grid for all
 * cards. What is switched on is filled with the accent; deleting stands apart, in red.
 */
internal object VideoMoreTiles {
    /** How many tiles stand beside each other in every card of [sheet]: three on a phone, four on a wide one, or one if a word would break. */
    fun columns(sheet: KlangSheet, items: List<MenuItem>): Int {
        val context = sheet.context
        val res = context.resources
        // The card's width: the sheet's by its columns, without the sheet's and the card's own edges.
        val sheetWidth = minOf(res.displayMetrics.widthPixels, res.getDimensionPixelSize(R.dimen.klang_sheet_max_width)) -
            2 * res.getDimensionPixelSize(R.dimen.klang_space_lg)
        val width = (sheetWidth - (sheet.columns() - 1) * res.getDimensionPixelSize(R.dimen.klang_card_gap)) / sheet.columns() -
            2 * context.dpToDimensionPixelSize(EDGE)
        val label = label(context)
        val widest = items.flatMap { it.title.toString().split(' ') }.maxOfOrNull { label.paint.measureText(it) } ?: return 1
        val most = if (sheet.columns() > 1) 4 else 3
        return if (widest + context.dpToDimension(2 * SIDE + 1) <= width / most) most else 1
    }

    fun add(sheet: KlangSheet, card: LinearLayout, items: List<MenuItem>, perRow: Int, onClick: (MenuItem) -> Unit) {
        val context = sheet.context
        val side = context.dpToDimensionPixelSize(EDGE)
        card.setPadding(side, side, side, side)
        (card.getChildAt(0) as TextView).apply {
            // The name of the group is enough.
            setCompoundDrawablesRelative(null, null, null, null)
            updatePaddingRelative(start = side)
        }
        val (deleting, others) = items.partition { it.itemId == R.id.actionDelete }
        val tiles = others.map { tile(context, it, onClick) }
        if (perRow == 1) tiles.forEach(::asRow)
        for (row in tiles.chunked(perRow)) card.addView(WordRow(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            weightSum = perRow.toFloat()
            for (tile in row) addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        for (item in deleting) {
            card.addView(View(context).apply {
                setBackgroundColor(ColorUtils.setAlphaComponent(context.videoInk, 0x1F))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dpToDimensionPixelSize(1f)).apply { setMargins(side, side, side, side) })
            card.addView(tile(context, item, onClick).also(::asRow).apply {
                setPadding(side, 0, side, 0)
                (getChildAt(1) as TextView).setTextColor(deleting(context))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    /** With a font so large that only one fits: the name beside the orb, so the list stays short. */
    private fun asRow(tile: LinearLayout) = tile.run {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        (getChildAt(1) as TextView).apply {
            gravity = Gravity.START
            minLines = 1
            textSize = 13f
            setPaddingRelative(context.dpToDimensionPixelSize(8f), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
    }

    private fun label(context: Context) = TextView(context, null, 0, R.style.Widget_Ordo_Klang_Text).apply {
        setTextColor(context.videoInk)
        textSize = 11f
        gravity = Gravity.CENTER_HORIZONTAL
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        // The same height under every symbol, so that the rows of all cards look alike.
        minLines = 2
    }

    private fun tile(context: Context, item: MenuItem, onClick: (MenuItem) -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val side = context.dpToDimensionPixelSize(SIDE)
        setPadding(side, 0, side, context.dpToDimensionPixelSize(8f))
        background = RippleDrawable(
            ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight)), null,
            GradientDrawable().apply { cornerRadius = context.dpToDimension(21f); setColor(-1) }
        )
        val on = item.isChecked
        addView(ImageView(context).apply {
            setImageDrawable(face(context, item, on))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, context.dpToDimensionPixelSize(56f).let { LinearLayout.LayoutParams(it, it) })
        addView(label(context).apply { text = item.title }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener { onClick(item) }
        springOnTouch()
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = (if (item.isCheckable) CheckBox::class.java else Button::class.java).name
            }
        })
        if (item.isCheckable) ViewCompat.setStateDescription(
            this, context.getString(if (on) R.string.audio_sound_on else R.string.audio_sound_off)
        )
    }

    /** What is switched on is filled with the accent, everything else is its symbol on a raised pane. */
    private fun face(context: Context, item: MenuItem, on: Boolean): Drawable {
        // An arrow says nothing about single pictures (VideoSeekPro's entry has no fixed id, only its place).
        val icon = lines(item)?.let { AppCompatResources.getDrawable(context, it) }?.mutate()
            ?: (item.icon?.constantState?.newDrawable(context.resources) ?: item.icon)?.mutate()
        val accent = context.videoAccent
        icon?.setTint(
            when {
                on -> onTile(accent)
                item.itemId == R.id.actionDelete -> deleting(context)
                else -> context.videoInk
            }
        )
        val face = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) accent else ColorUtils.setAlphaComponent(context.videoInk, 0x14))
        }
        return inset(context, LayerDrawable(arrayOf(face, icon ?: ColorDrawable(0))).apply {
            val pane = context.dpToDimensionPixelSize(48f)
            val size = context.dpToDimensionPixelSize(22f)
            setLayerSize(0, pane, pane)
            setLayerSize(1, size, size)
            setLayerGravity(1, Gravity.CENTER)
        }, 4f)
    }

    @ColorInt
    private fun deleting(context: Context): Int = if (context.isDarkScreen) 0xFFF87171.toInt() else 0xFFB91C1C.toInt()

    private fun inset(context: Context, face: Drawable, dp: Float) =
        android.graphics.drawable.InsetDrawable(face, context.dpToDimensionPixelSize(dp))

    /** The entry's symbol as lines, like those of the player's tools; null where its own one is made of lines already. */
    @DrawableRes
    private fun lines(item: MenuItem): Int? = when (item.itemId) {
        R.id.actionAudioTrack -> R.drawable.video_track_line_icon_24dp
        R.id.actionSubtitles -> R.drawable.video_subtitles_line_icon_24dp
        R.id.actionSpeed -> R.drawable.video_speed_line_icon_24dp
        R.id.actionSleepTimer -> R.drawable.video_timer_line_icon_24dp
        R.id.actionPip -> R.drawable.video_pip_line_icon_24dp
        R.id.actionFileInfo -> R.drawable.video_info_line_icon_24dp
        R.id.actionShowInFolder -> R.drawable.video_folder_line_icon_24dp
        R.id.actionDelete -> R.drawable.video_delete_line_icon_24dp
        // VideoSeekPro's entries have no fixed id, only their place. An arrow said nothing about single pictures.
        else -> when {
            item.order == 41 -> R.drawable.video_chapters_line_icon_24dp
            item.order == 42 -> R.drawable.video_frames_line_icon_24dp
            item.order == 61 && item.groupId == R.id.groupVideoFile -> R.drawable.video_camera_line_icon_24dp
            else -> null
        }
    }

    private const val EDGE = 8f
    private const val SIDE = 3f
}
