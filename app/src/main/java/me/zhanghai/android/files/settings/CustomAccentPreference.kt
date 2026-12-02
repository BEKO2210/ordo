/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.widget.doAfterTextChanged
import androidx.preference.DialogPreference
import androidx.preference.Preference
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputLayout
import com.takisoft.preferencex.PreferenceFragmentCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.colorpicker.ColorPreviewView
import me.zhanghai.android.files.theme.custom.CustomAccent
import me.zhanghai.android.files.ui.MaterialPreferenceDialogFragmentCompat

/**
 * An accent colour of the user's own beside Ordo's presets (AccentPreference): the row opens a dialog with colour pairs
 * and a hex field. Only where Material can recolour a theme at run time ([CustomAccent.isAvailable]); hidden
 * elsewhere, like the wallpaper colours. Its key is the accent's key plus "_custom_color", for Ordo, Ordo Musik and
 * Ordo Video alike.
 */
class CustomAccentPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : DialogPreference(context, attrs) {
    init {
        isVisible = CustomAccent.isAvailable
        dialogLayoutResource = R.layout.custom_accent_dialog
        setPositiveButtonText(R.string.settings_accent_custom_apply)
        setNegativeButtonText(android.R.string.cancel)
        summaryProvider = SummaryProvider<CustomAccentPreference> {
            if (customAccentSeed(this, accentKey) != null) {
                hex
            } else {
                context.getString(R.string.settings_accent_custom_summary)
            }
        }
    }

    private val accentKey: String
        get() = key.removeSuffix("_custom_color")

    /** The stored colour; the default for an unreadable one, so the dialog never opens on a broken value. */
    val hex: String
        get() {
            val default = context.getString(R.string.pref_default_value_accent_custom_color)
            return getPersistedString(default).takeIf { CustomAccent.parseHex(it) != null } ?: default
        }

    fun choose(color: Int) {
        // The colour first: with the accent still a preset this changes nothing on screen, so the screens are
        // rebuilt once, by the second write.
        persistString(CustomAccent.toHex(color))
        sharedPreferences?.edit()?.putString(accentKey, CustomAccent.VALUE)?.apply()
        notifyChanged()
    }

    companion object {
        init {
            PreferenceFragmentCompat.registerPreferenceFragment(
                CustomAccentPreference::class.java, CustomAccentDialogFragment::class.java
            )
        }
    }
}

/**
 * The colour the accent stored under [accentKey] really shows (CustomAccent.resolve), read from the preferences
 * [preference] sits in; null when that accent is not a usable custom colour.
 */
internal fun customAccentSeed(preference: Preference, accentKey: String): Int? {
    val preferences = preference.sharedPreferences ?: return null
    return CustomAccent.resolve(
        preferences.getString(accentKey, null),
        preferences.getString(
            accentKey + "_custom_color",
            preference.context.getString(R.string.pref_default_value_accent_custom_color)
        )
    )
}

/** The accent Ordo really shows for [seed] in [context]'s light or dark theme: Material adjusts its brightness. */
internal fun resultingAccent(context: Context, seed: Int): Int {
    val recoloured = DynamicColors.wrapContextIfAvailable(
        context, DynamicColorsOptions.Builder().setContentBasedSource(seed).build()
    )
    return MaterialColors.getColor(recoloured, androidx.appcompat.R.attr.colorPrimary, seed)
}

/** The hex field is the state: swatches write into it, and it survives rotation by itself. */
class CustomAccentDialogFragment : MaterialPreferenceDialogFragmentCompat() {
    override val preference: CustomAccentPreference
        get() = super.preference as CustomAccentPreference

    private lateinit var hexLayout: TextInputLayout
    private lateinit var hexEdit: EditText
    private lateinit var preview: ColorPreviewView
    private val swatches = mutableListOf<Triple<Int, View, AccentSwatchView>>()

    override fun onBindDialogView(view: View) {
        super.onBindDialogView(view)
        hexLayout = ViewCompat.requireViewById(view, R.id.hexLayout)
        hexEdit = ViewCompat.requireViewById(view, R.id.hexEdit)
        preview = ViewCompat.requireViewById(view, R.id.preview)
        addSwatches(ViewCompat.requireViewById(view, R.id.pairs))
        hexEdit.setText(preference.hex)
        hexEdit.doAfterTextChanged { update() }
    }

    override fun onStart() {
        super.onStart()
        // The buttons exist only now, and a rotation has put the text back by now.
        update()
    }

    private fun addSwatches(grid: LinearLayout) {
        val context = grid.context
        val density = context.resources.displayMetrics.density
        val cell = (48 * density).toInt()
        val surface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onSurface = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val hues = context.resources.getStringArray(R.array.settings_accent_custom_hues)
        swatches.clear()
        CustomAccent.COMBOS.forEachIndexed { rowIndex, combos ->
            val row = LinearLayout(context).apply { clipChildren = false }
            combos.forEachIndexed { index, combo ->
                val color = combo.accent
                // A thin edge for a swatch that would melt into the dialog.
                val outline = onSurface.takeIf { ColorUtils.calculateContrast(color, surface) < 1.5 }
                val swatch = AccentSwatchView(context, color, onSurface, 15f, outline).apply {
                    layoutParams = FrameLayout.LayoutParams(cell, cell)
                }
                // The pair's second colour as a dot on the swatch's lower end corner, edged in the dialog's colour.
                val partner = View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(combo.partner)
                        setStroke((2 * density).toInt(), surface)
                    }
                    layoutParams = FrameLayout.LayoutParams(
                        (16 * density).toInt(), (16 * density).toInt(), Gravity.BOTTOM or Gravity.END
                    ).apply {
                        val margin = (5 * density).toInt()
                        setMargins(margin, margin, margin, margin)
                    }
                }
                val pair = FrameLayout(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    clipChildren = false
                    layoutParams = FrameLayout.LayoutParams(cell, cell, Gravity.CENTER)
                    addView(swatch)
                    addView(partner)
                }
                val target = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, cell, 1f)
                    clipChildren = false
                    addView(pair)
                    contentDescription = context.getString(
                        R.string.settings_accent_custom_swatch, hues[rowIndex], index + 1, combos.size
                    )
                    ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                        override fun onInitializeAccessibilityNodeInfo(
                            host: View,
                            info: AccessibilityNodeInfoCompat
                        ) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.className = RadioButton::class.java.name
                            info.isCheckable = true
                            info.isChecked = host.isSelected
                        }
                    })
                    setOnClickListener { hexEdit.setText(CustomAccent.toHex(color)) }
                }
                row.addView(target)
                swatches += Triple(color, target, swatch)
            }
            grid.addView(row)
        }
    }

    private fun update() {
        val text = hexEdit.text.toString()
        val color = CustomAccent.parseHex(text)
        // Still typing ("#12345") is not an error; a complete entry that is no colour is.
        hexLayout.error = if (CustomAccent.isCompleteButInvalid(text)) {
            getString(R.string.settings_accent_custom_hex_error)
        } else {
            null
        }
        (dialog as? AlertDialog)?.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = color != null
        swatches.forEach { (swatchColor, target, swatch) ->
            val chosen = swatchColor == color
            if (target.isSelected != chosen) {
                target.isSelected = chosen
                swatch.setSelectedImmediately(chosen)
                // "Checked" is this node's own state (the delegate above): tell TalkBack it changed, or the
                // focused swatch keeps announcing the old one.
                target.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
            }
        }
        if (color != null) preview.setAccent(resultingAccent(requireContext(), color))
    }

    override fun onDialogClosed(positiveResult: Boolean) {
        if (!positiveResult) return
        CustomAccent.parseHex(hexEdit.text.toString())?.let { preference.choose(it) }
    }
}
