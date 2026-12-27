/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import com.google.android.material.textfield.TextInputEditText

/**
 * The password of a backup or an archive: whoever locks a file has to know it, so no password manager offers another one.
 * android:importantForAutofill="no" does not keep it away any more: Google tells Android 16 from afar to ask for such
 * fields as well (trigger_fill_request_on_unimportant_view, seen on 27.12.2026).
 */
class SecretEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.editTextStyle
) : TextInputEditText(context, attrs, defStyleAttr) {
    override fun getAutofillType(): Int = View.AUTOFILL_TYPE_NONE
}
