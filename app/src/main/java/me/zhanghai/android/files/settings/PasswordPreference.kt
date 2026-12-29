/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.view.WindowManager
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Observer
import androidx.preference.PreferenceDataStore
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

    private val passwordObserver = Observer<String> { password ->
        isEnabled = true
        if (text != password) text = password
    }

    override fun onAttached() {
        super.onAttached()
        if (isFtpPassword) {
            isEnabled = Settings.FTP_SERVER_PASSWORD.value != null
            Settings.FTP_SERVER_PASSWORD.observeForever(passwordObserver)
        }
    }

    override fun onDetached() {
        if (isFtpPassword) Settings.FTP_SERVER_PASSWORD.removeObserver(passwordObserver)
        super.onDetached()
    }

    private val isFtpPassword get() = key == context.getString(R.string.pref_key_ftp_server_password)

    init {
        if (isFtpPassword) {
            preferenceDataStore = object : PreferenceDataStore() {
                override fun getString(key: String, defValue: String?) = Settings.FTP_SERVER_PASSWORD.value
                override fun putString(key: String, value: String?) {
                    val setting = Settings.FTP_SERVER_PASSWORD
                    if (value.orEmpty() != setting.value.orEmpty()) setting.putValue(value.orEmpty())
                }
            }
        }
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

/** A preference dialog has its own window, including when restored after rotation. */
internal fun FragmentActivity.protectCredentials() {
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    supportFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentStarted(fm: FragmentManager, f: Fragment) {
            (f as? DialogFragment)?.dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }, true)
}
