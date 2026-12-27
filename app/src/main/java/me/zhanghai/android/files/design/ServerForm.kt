/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.animation.LayoutTransition
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.google.android.material.textfield.TextInputLayout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/**
 * The form of a server in the new design: where it is and who signs in are open, what has a sensible value of its own ([more])
 * is folded away behind one row that names it. The fields stay the ones of the classic form, only their places change.
 */
class ServerForm(form: LinearLayout, address: List<View>, login: List<View>, private val more: List<View>) {
    private val context = form.context
    private val fields = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val arrow = ImageView(context).apply {
        setImageResource(R.drawable.arrow_end_icon_white_24dp)
        imageTintList = ColorStateList.valueOf(secondaryColor)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val row = LinearLayout(context)

    private val secondaryColor: Int
        get() = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant)

    init {
        form.removeAllViews()
        // Said without the words of a network: "host name", "authentication".
        (address.first() as TextInputLayout).run {
            setHint(R.string.page_form_host)
            placeholderText = ADDRESS_EXAMPLE
        }
        (login.first() as TextInputLayout).setHint(R.string.page_form_sign_in_with)
        val margin = pageMargin(context)
        form.setPadding(margin, 0, margin, margin)
        form.addView(heading(R.string.page_form_address))
        form.addView(card(address))
        form.addView(heading(R.string.page_form_login))
        form.addView(card(login))
        val folded = card(emptyList())
        folded.addView(moreRow())
        more.forEach { fields.addField(it) }
        fields.isVisible = false
        folded.addView(fields)
        form.addView(folded, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(21) })
        // Once the fields have their texts, also those that come back after a rotation: nothing filled in stays hidden.
        form.post { if (more.any { it.hasText }) openMore() }
    }

    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)

    private fun heading(text: Int) = TextView(context).apply {
        setText(text)
        TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Section)
        setPadding(0, dp(21), 0, dp(13))
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun card(views: List<View>) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = context.dpToDimension(21)
            setColor(context.getColorByAttr(R.attr.ordoCardColor))
        }
        layoutTransition = if (Motion.any) LayoutTransition() else null
        views.forEach { addField(it) }
    }

    /** A field without a box: its name above, what is typed below, a fine line to the next one. */
    private fun LinearLayout.addField(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
        view.plain()
        if (childCount > 0 || this === fields) addView(line(view))
        addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** The line above [field]; a field that does not apply to the way of signing in takes it along. */
    private fun line(field: View) = View(context).apply {
        setBackgroundColor(context.getColorByAttr(R.attr.ordoHairlineColor))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply { marginStart = dp(16); marginEnd = dp(16) }
        val watch = ViewTreeObserver.OnGlobalLayoutListener { if (isVisible != field.isVisible) isVisible = field.isVisible }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = viewTreeObserver.addOnGlobalLayoutListener(watch)
            override fun onViewDetachedFromWindow(view: View) = viewTreeObserver.removeOnGlobalLayoutListener(watch)
        })
        isVisible = field.isVisible
    }

    private fun View.plain() {
        when (this) {
            is TextInputLayout -> {
                boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
                // An error brings its own line; until then no empty one is kept free.
                isErrorEnabled = false
                // The name always stands above, so every field reads the same, filled in or not.
                isExpandedHintEnabled = false
                editText?.run {
                    background = null
                    setPadding(0, (18 * resources.displayMetrics.scaledDensity).toInt(), 0, dp(3))
                    minimumHeight = dp(48)
                }
                setPadding(dp(16), dp(8), dp(16), dp(8))
            }
            is LinearLayout -> {
                // A group that belongs to one way of signing in: its fields are parted like the others.
                val views = children.toList()
                removeAllViews()
                orientation = LinearLayout.VERTICAL
                views.forEach { addField(it) }
            }
            is ViewGroup -> children.forEach { it.plain() }
        }
    }

    private val View.hasText: Boolean
        get() = when (this) {
            // A list has its choice from the start.
            is AutoCompleteTextView -> false
            is EditText -> text.isNotBlank()
            is ViewGroup -> children.any { it.hasText }
            else -> false
        }

    private fun View.hints(): List<CharSequence> = when (this) {
        is TextInputLayout -> listOfNotNull(hint)
        is ViewGroup -> children.flatMap { it.hints() }.toList()
        else -> emptyList()
    }

    private fun moreRow(): View = row.apply {
        id = R.id.serverFormMore
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(55)
        // The ripple brings insets of its own, so the padding comes after it.
        setBackgroundResource(R.drawable.ordo_row_ripple)
        setPadding(dp(16), dp(10), dp(16), dp(10))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                setText(R.string.page_form_more)
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            })
            addView(TextView(context).apply {
                text = more.flatMap { it.hints() }.joinToString(", ")
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(secondaryColor)
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(arrow, LinearLayout.LayoutParams(dp(21), dp(21)).apply { marginStart = dp(8) })
        arrow.rotation = 90f
        setOnClickListener { if (fields.isVisible) close() else openMore() }
        // TalkBack says "expanded" or "collapsed" from this.
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                info.addAction(
                    if (fields.isVisible) AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_COLLAPSE
                    else AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_EXPAND
                )
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean =
                if (action == AccessibilityNodeInfoCompat.ACTION_EXPAND || action == AccessibilityNodeInfoCompat.ACTION_COLLAPSE) {
                    host.performClick()
                } else {
                    super.performAccessibilityAction(host, action, args)
                }
        })
    }

    private fun close() {
        fields.isVisible = false
        arrow.turnTo(90f)
    }

    /** Also for an error in one of the fields there. */
    fun openMore() {
        fields.isVisible = true
        arrow.turnTo(-90f)
    }

    private fun View.turnTo(degrees: Float) {
        if (Motion.any) animate().rotation(degrees).setDuration(220).start() else rotation = degrees
    }

    private companion object {
        /** Two of them, so that nobody takes it for an address that is already there. The same in every language. */
        const val ADDRESS_EXAMPLE = "192.168.178.20, nas.local"
    }
}
