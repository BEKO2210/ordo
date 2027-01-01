/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VolumeBoostCardBinding
import me.zhanghai.android.files.player.VolumeBoost

internal fun Context.soundLabel(title: Int, percent: Int): String =
    if (percent > VolumeBoost.NORMAL) getString(title) + " " + getString(R.string.audio_sound_percent, percent)
    else getString(title)

/** Keep the value between the labelled buttons. Stack them when either word would be cut. */
class VolumeSteps(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val buttons = listOf(getChildAt(0) as TextView, getChildAt(2) as TextView)
        val value = getChildAt(1) as TextView
        fun width(label: TextView) = label.paint.measureText(label.text.toString()) +
            label.compoundPaddingLeft + label.compoundPaddingRight
        val required = maxOf(width(value), value.minimumWidth.toFloat()) + 2 * buttons.maxOf(::width)
        val stack = required + 2 > MeasureSpec.getSize(widthMeasureSpec)
        if (stack != (orientation == VERTICAL)) {
            orientation = if (stack) VERTICAL else HORIZONTAL
            for (button in buttons) (button.layoutParams as LayoutParams).apply {
                width = if (stack) LayoutParams.MATCH_PARENT else 0
                weight = if (stack) 0f else 1f
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** Shared by both Sound sheets. The prompt lives here, so dismissing the sheet never grants permission. */
internal class VolumeBoostCard(private val views: VolumeBoostCardBinding, video: Boolean) {
    private val context = views.root.context
    private var warning: VolumeBoost.State? = null
    private var player: VolumeBoost? = null
    private fun percent(value: Int) = context.getString(R.string.audio_sound_percent, value)

    init {
        with(views) {
            boostTitle.text = context.getString(R.string.boost_title, percent(100))
            boostMinus.text = "− " + context.getString(R.string.boost_lower)
            boostPlus.text = "+ " + context.getString(R.string.boost_raise)
            boostReset.text = context.getString(R.string.boost_target, percent(100))
            boostConfirm.text = context.getString(R.string.boost_target, percent(110))
            boostQueueLabel.setText(if (video) R.string.boost_videos else R.string.boost_tracks)
            val surface = MaterialColors.getColor(root, com.google.android.material.R.attr.colorSurface)
            val ink = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSurface)
            val primary = MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary)
            val fill = MaterialColors.layer(surface, primary, 0.14f)
            for (button in listOf(boostMinus, boostPlus, boostConfirm)) {
                button.backgroundTintList = ColorStateList.valueOf(fill)
                button.strokeWidth = 0
                button.setTextColor(ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(MaterialColors.layer(fill, ink, 0.58f), ink)
                ))
            }
            boostMinus.setOnClickListener { change { step(-1) } }
            boostPlus.setOnClickListener {
                change { if (needsWarning) warning = state else step(1) }
                if (warning != null) boostPrompt.doOnNextLayout { prompt ->
                    prompt.post {
                        if (prompt.isShown) prompt.requestRectangleOnScreen(Rect(0, 0, prompt.width, prompt.height), true)
                    }
                }
            }
            boostReset.setOnClickListener { change { resetLevel() } }
            boostConfirm.setOnClickListener {
                change {
                    warning?.let(::confirm)
                    warning = null
                }
            }
            boostCancel.setOnClickListener {
                warning = null
                render(player)
            }
            boostQueue.setOnClickListener { boostFollowing.performClick() }
            boostFollowing.setOnCheckedChangeListener { _, checked ->
                if (player?.state?.following != checked) change { follow(checked) }
            }
        }
    }

    private fun change(action: VolumeBoost.() -> Unit) {
        val boost = player ?: return
        val before = boost.state
        boost.checkRoute?.invoke()
        if (before === boost.state) boost.action()
        render(boost)
    }

    fun render(boost: VolumeBoost?) = with(views) {
        player = boost
        val state = boost?.state
        root.isVisible = state != null && state.path != VolumeBoost.Path.NONE
        if (state == null || state !== warning) warning = null
        if (state == null || !root.isVisible) return@with
        val path = when (state.path) {
            VolumeBoost.Path.NONE, VolumeBoost.Path.PCM -> null
            VolumeBoost.Path.OFFLOAD -> context.getString(R.string.audio_output_offload)
            VolumeBoost.Path.USB -> "Hi-Res USB"
            VolumeBoost.Path.CAST -> "Cast"
            VolumeBoost.Path.PASSTHROUGH -> "Passthrough"
        }
        boostHint.text = if (path == null) context.getString(R.string.boost_hint)
            else context.getString(R.string.boost_unavailable, path)
        boostSteps.isVisible = path == null
        boostValue.text = percent(state.percent)
        boostMinus.isEnabled = state.percent > VolumeBoost.NORMAL
        boostPlus.isEnabled = state.percent < VolumeBoost.MAX && warning == null
        boostReset.isVisible = state.percent > VolumeBoost.NORMAL
        // The speaker keeps its level anyway.
        boostQueue.isVisible = boostReset.isVisible && !boost.onSpeaker
        boostFollowing.isChecked = state.following
        boostPrompt.isVisible = warning != null
    }
}
