/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.button.MaterialButton
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PdfViewerActivityBinding
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** The button is checkable. Keep its ink and hit rectangle unchanged when the paper changes colour. */
internal fun MaterialButton.markPaper(dark: Boolean) {
    isChecked = dark
    foreground = if (!dark) null else android.graphics.drawable.LayerDrawable(arrayOf(GradientDrawable().apply {
        setColor(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
        cornerRadius = context.dpToDimensionPixelSize(3).toFloat()
    })).apply {
        setLayerSize(0, context.dpToDimensionPixelSize(21), context.dpToDimensionPixelSize(3))
        setLayerGravity(0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
    }
}

/** A sibling of the page viewport. The last line can always scroll clear of the controls. */
internal class PdfTools(
    private val binding: PdfViewerActivityBinding, onPage: () -> Unit, onMore: () -> Unit
) {
    private val context = binding.root.context
    private fun dp(value: Int) = context.dpToDimensionPixelSize(value)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val container = FrameLayout(context)
    private val strip = binding.darkButton.parent as LinearLayout
    private var reading = false
    private var keyboard = false
    var selecting = false
    private var ready = false
    private var scrolling = 0
    private val pinned get() = accessibility.isTouchExplorationEnabled || keyboard ||
        context.resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS ||
        selecting || strip.hasFocus() || binding.findBar.root.isVisible

    private fun button() = LayoutInflater.from(context).inflate(R.layout.pdf_tool, strip, false) as MaterialButton
    private val page = button().apply {
        id = R.id.pdfPageButton
        setIconResource(R.drawable.document_icon_white_24dp)
        setText(R.string.pdf_tool_page)
        setOnClickListener { onPage() }
    }

    init {
        binding.toolbar.removeView(strip)
        strip.id = R.id.pdfTools
        strip.background = GradientDrawable().apply {
            cornerRadius = dp(21).toFloat()
            setColor(context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainer))
        }
        strip.addView(page, 0)
        val more = button().apply {
            id = R.id.pdfMoreButton
            setIconResource(R.drawable.more_line_icon_24dp)
            setText(R.string.file_list_selection_more)
            setOnClickListener { onMore() }
        }
        strip.addView(more)
        binding.searchButton.setText(R.string.pdf_tool_find)
        val tint = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
        for (button in listOf(page, binding.searchButton, binding.darkButton, more)) button.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            stateListAnimator = null
            setTextColor(tint)
            iconTint = tint
            iconSize = dp(20)
            iconPadding = dp(5)
            iconGravity = MaterialButton.ICON_GRAVITY_TOP
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            includeFontPadding = false
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            isAllCaps = false
            textSize = 12f
            letterSpacing = 0f
            maxLines = 1
            insetTop = 0
            insetBottom = 0
            minHeight = dp(55)
            setPadding(0, dp(3), 0, dp(3))
        }
        strip.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val dark = binding.darkButton
            val word = context.getString(R.string.pdf_viewer_dark)
            val label = if (dark.paint.measureText(word) <= dark.width) word else context.getString(R.string.pdf_tool_night)
            if (dark.text.toString() != label) dark.text = label
        }
        container.addView(strip, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
        container.isVisible = false
        insets(0, 0, 0)
        binding.root.addView(container, LinearLayout.LayoutParams(-1, -2))
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { if (it) reveal() }
        container.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { accessibility.addTouchExplorationStateChangeListener(listener) }
            override fun onViewDetachedFromWindow(v: View) { accessibility.removeTouchExplorationStateChangeListener(listener) }
        })
        binding.flow.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) { scrolling = 0 }
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (recyclerView.scrollState != RecyclerView.SCROLL_STATE_DRAGGING || dy == 0) return
                if ((scrolling > 0) != (dy > 0)) scrolling = 0
                scrolling += dy
                if (scrolling >= dp(21)) read(true)
                if (scrolling <= -dp(13)) reveal()
            }
        })
        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            private var from: Int? = null
            override fun onPageScrollStateChanged(state: Int) {
                when (state) {
                    ViewPager2.SCROLL_STATE_DRAGGING -> from = binding.viewPager.currentItem
                    ViewPager2.SCROLL_STATE_IDLE -> {
                        val to = binding.viewPager.currentItem
                        from?.let { if (to != it) read(to > it) }
                        from = null
                    }
                }
            }
        })
    }

    fun insets(left: Int, right: Int, bottom: Int) {
        val room = binding.root.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels
        val gap = maxOf(dp(13), (room - left - right - dp(480)) / 2)
        container.updatePadding(left = left + gap, right = right + gap, top = dp(5), bottom = bottom + dp(5))
    }

    fun loaded(count: Int) {
        ready = true
        page.isEnabled = count > 1
        reveal()
    }

    fun outlineAvailable() { page.isEnabled = true }

    fun key() { keyboard = true; reveal() }
    fun touch() { keyboard = false }
    fun reveal() = read(false)

    fun restoreOnTap(): Boolean {
        if (!reading) return false
        reveal()
        return true
    }

    private fun read(forward: Boolean) {
        reading = forward && !pinned
        val show = ready && !reading && binding.bars.isVisible
        if (show == container.isVisible) return
        container.isVisible = show
        binding.root.requestApplyInsets()
    }

    val anchor: View get() = strip
    val visible get() = container.isVisible
    val focused get() = strip.hasFocus()
}
