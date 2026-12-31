/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import com.google.android.material.appbar.MaterialToolbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** A right-aligned subtitle, measured before the title. Only the name may yield space. */
class PdfToolbar(context: Context, attrs: AttributeSet?) : MaterialToolbar(context, attrs) {
    private val status = if (!Settings.isNewDesign) null else AppCompatTextView(this.context).apply {
        id = R.id.pdfPageStatus
        textSize = 12f
        isSingleLine = true
        setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        setPaddingRelative(context.dpToDimensionPixelSize(13), 0, context.dpToDimensionPixelSize(5), 0)
    }

    init {
        if (status != null) {
            val side = context.dpToDimensionPixelSize(48)
            minimumHeight = side
            setPaddingRelative(paddingStart + context.dpToDimensionPixelSize(4), 0, paddingEnd, 0)
            contentInsetStartWithNavigation = side
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
            children.filterIsInstance<ImageButton>().first().layoutParams.apply { width = side; height = side }
            addView(status, Toolbar.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        }
    }

    override fun setTitle(title: CharSequence?) {
        super.setTitle(title)
        if (status != null) children.filterIsInstance<TextView>().firstOrNull { it !== status }?.apply {
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            ellipsize = TextUtils.TruncateAt.MIDDLE
            contentDescription = title
        }
    }

    override fun getSubtitle(): CharSequence? = status?.contentDescription ?: super.getSubtitle()

    fun page(numbers: String, full: String) {
        val label = status ?: return
        val withWord = context.getString(R.string.pdf_tool_page) + " " + numbers
        val room = resources.configuration.screenWidthDp
        label.text = if (room >= 412 && label.paint.measureText(withWord) <= context.dpToDimensionPixelSize(room / 3))
            withWord else numbers
        label.contentDescription = full
    }
}
