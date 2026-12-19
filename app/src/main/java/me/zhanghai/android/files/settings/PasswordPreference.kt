/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.text.method.PasswordTransformationMethod
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import androidx.core.widget.doAfterTextChanged
import com.takisoft.preferencex.EditTextPreference
import me.zhanghai.android.files.R
import androidx.preference.EditTextPreference as AndroidXEditTextPreference

class PasswordPreference : EditTextPreference {
    constructor(context: Context) : super(context)

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    constructor(context: Context, attrs: AttributeSet?, @AttrRes defStyleAttr: Int) : super(
        context, attrs, defStyleAttr
    )

    constructor(
        context: Context,
        attrs: AttributeSet?,
        @AttrRes defStyleAttr: Int,
        @StyleRes defStyleRes: Int
    ) : super(context, attrs, defStyleAttr, defStyleRes)

    init {
        if (summaryProvider is AndroidXEditTextPreference.SimpleSummaryProvider) {
            summaryProvider = SimpleSummaryProvider
        }
        // The superclass's listener applies the XML attributes (inputType) to the field: it keeps running first.
        val applyAttributes = onBindEditTextListener
        onBindEditTextListener = OnBindEditTextListener { editText ->
            applyAttributes?.onBindEditText(editText)
            editText.doAfterTextChanged { showLengthError(editText) }
            // After the dialog is shown: only then does it have its OK button.
            editText.post { showLengthError(editText) }
        }
    }

    // Empty is allowed: the FTP server then makes a random password of its own when it starts.
    override fun callChangeListener(newValue: Any?): Boolean =
        isAcceptable(newValue as String?) && super.callChangeListener(newValue)

    private fun showLengthError(editText: EditText) {
        val acceptable = isAcceptable(editText.text.toString())
        editText.error = if (acceptable) null else context.getString(R.string.backup_password_short_error)
        editText.rootView.findViewById<View>(android.R.id.button1)?.isEnabled = acceptable
    }

    companion object {
        // The same 8 as a backup password, so the error line can be shared.
        const val MIN_LENGTH = 8

        fun isAcceptable(password: String?): Boolean =
            password.isNullOrEmpty() || password.codePointCount(0, password.length) >= MIN_LENGTH
    }

    object SimpleSummaryProvider : SummaryProvider<EditTextPreference> {
        override fun provideSummary(preference: EditTextPreference): CharSequence? {
            val text = preference.text
            return if (!text.isNullOrEmpty()) {
                PasswordTransformationMethod.getInstance().getTransformation(text, null)
            } else {
                AndroidXEditTextPreference.SimpleSummaryProvider.getInstance().provideSummary(
                    preference
                )
            }
        }
    }
}
