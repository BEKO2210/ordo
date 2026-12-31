/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetDialog
import me.zhanghai.android.files.databinding.ShortHintBinding
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** A short instruction. Its full wording and any related actions stay available from the info button. */
internal fun ShortHintBinding.showHint(
    short: Int,
    details: CharSequence,
    status: String? = null,
    narrow: Boolean = false,
    actions: LinearLayout.(BottomSheetDialog) -> Unit = {}
) {
    val context = root.context
    subtitleText.setText(short)
    subtitleText.contentDescription = details
    hintStatus.text = status
    hintStatus.isVisible = status != null
    if (narrow || root.resources.configuration.fontScale > 1f) {
        hintWords.orientation = LinearLayout.VERTICAL
        subtitleText.updateLayoutParams<LinearLayout.LayoutParams> {
            width = LinearLayout.LayoutParams.MATCH_PARENT
            weight = 0f
        }
    }
    hintInfo.setOnClickListener {
        val dialog = BottomSheetDialog(context)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val space = context.dpToDimensionPixelSize(24)
            setPadding(space, space, space, space)
            addView(TextView(context).apply {
                id = android.R.id.message
                text = details
            })
            actions(dialog)
        }
        dialog.setContentView(NestedScrollView(context).apply { addView(column) })
        dialog.show()
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {}
            override fun onViewDetachedFromWindow(view: View) = dialog.dismiss()
        }
        root.addOnAttachStateChangeListener(listener)
        dialog.setOnDismissListener { root.removeOnAttachStateChangeListener(listener) }
    }
}
