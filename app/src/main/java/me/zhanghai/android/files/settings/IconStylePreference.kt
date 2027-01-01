/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.IconColor
import me.zhanghai.android.files.launcher.IconStyle
import me.zhanghai.android.files.launcher.LauncherIcons

/** Three selectable previews of the five built-in app icons. */
class IconStylePreference @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    Preference(context, attrs) {
    private var selectedStyle = IconStyle.PULSE
    private var onChoose: ((IconStyle) -> Boolean)? = null
    private val cards = mutableListOf<Pair<IconStyle, MaterialCardView>>()

    init {
        layoutResource = R.layout.icon_style_preference
        isSelectable = false
        isPersistent = false
    }

    fun setOnChoose(listener: (IconStyle) -> Boolean) {
        onChoose = listener
    }

    fun show(style: IconStyle) {
        if (selectedStyle == style) return
        selectedStyle = style
        if (cards.isEmpty()) notifyChanged() else updateCards()
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val viewContext = holder.itemView.context
        val row = holder.findViewById(R.id.icon_style_cards) as LinearLayout
        row.removeAllViews()
        cards.clear()
        val cardRadius = dp(12, viewContext).toFloat()
        for (style in IconStyle.entries) {
            val card = MaterialCardView(viewContext).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(2, viewContext)
                    marginEnd = dp(2, viewContext)
                }
                radius = cardRadius
                cardElevation = 0f
                isCheckable = true
                // The corner check would cover the name and the icons; fill, border and bold name show the choice.
                checkedIcon = null
                minimumHeight = dp(60, viewContext)
                contentDescription = viewContext.getString(style.labelRes)
                addView(
                    cardContent(style, viewContext),
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL
                    )
                )
                ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.RadioButton::class.java.name
                        info.isCheckable = true
                        info.isChecked = host.isSelected
                    }
                })
                setOnClickListener {
                    if (style == selectedStyle || onChoose?.invoke(style) != true) return@setOnClickListener
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectedStyle = style
                    updateCards(viewContext)
                }
            }
            row.addView(card)
            cards += style to card
        }
        updateCards(viewContext)
    }

    private fun cardContent(style: IconStyle, context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(3, context), dp(6, context), dp(3, context), dp(6, context))

        addView(TextView(context).apply {
            id = android.R.id.text1
            text = context.getString(style.labelRes)
            gravity = Gravity.CENTER
            maxLines = 1
            setTextAppearance(
                if (Settings.isNewDesign) R.style.TextAppearance_Ordo_Page_Info
                else com.google.android.material.R.style.TextAppearance_MaterialComponents_Caption
            )
            // Keeps dressTexts() from setting it again when the page shows the row, which would undo the bold name.
            setTag(R.id.pageText, true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val icons = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
        }
        BuiltInApp.available.forEach { app ->
            val prefix = app.aliasPrefix!!
            icons.addView(ImageView(context).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(LauncherIcons.icon(context, prefix, IconColor.BLUE, style))
            }, LinearLayout.LayoutParams(0, dp(17, context), 1f))
        }
        addView(icons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(19, context)).apply {
            topMargin = dp(2, context)
        })
    }

    private fun updateCards(context: Context = cards.firstOrNull()?.second?.context ?: this.context) {
        val outline = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOutline, Color.GRAY)
        val selected = MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, Color.BLUE)
        val surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        cards.forEach { (style, card) ->
            val checked = style == selectedStyle
            card.isChecked = checked
            card.isSelected = checked
            card.strokeWidth = dp(if (checked) 2 else 1)
            card.strokeColor = if (checked) selected else outline
            card.setCardBackgroundColor(if (checked) MaterialColors.layer(surface, selected, 0.12f) else surface)
            card.findViewById<TextView>(android.R.id.text1).apply {
                typeface = if (checked) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(onSurface)
            }
        }
    }

    private fun dp(value: Int, context: Context = this.context): Int =
        (value * context.resources.displayMetrics.density + 0.5f).toInt()
}
