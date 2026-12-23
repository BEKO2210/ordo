/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package me.zhanghai.android.files.ui

import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.preference.MultiSelectListPreference
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.getState
import me.zhanghai.android.files.util.putState

/** A [MultiSelectListPreference] in Ordo's own dialog, like [MaterialListPreferenceDialogFragmentCompat]. */
class MaterialMultiSelectListPreferenceDialogFragmentCompat : MaterialPreferenceDialogFragmentCompat() {
    override val preference: MultiSelectListPreference
        get() = super.preference as MultiSelectListPreference

    private lateinit var entries: Array<CharSequence>
    private lateinit var entryValues: Array<CharSequence>
    private lateinit var checked: BooleanArray

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            val preference = preference
            entries = preference.entries
            entryValues = preference.entryValues
            checked = BooleanArray(entryValues.size) { entryValues[it].toString() in preference.values }
        } else {
            val state = savedInstanceState.getState<State>()
            entries = state.entries
            entryValues = state.entryValues
            checked = state.checked
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putState(State(entries, entryValues, checked))
    }

    override fun onPrepareDialogBuilder(builder: AlertDialog.Builder) {
        super.onPrepareDialogBuilder(builder)

        builder.setMultiChoiceItems(entries, checked) { _, which, isChecked -> checked[which] = isChecked }
    }

    override fun onDialogClosed(positiveResult: Boolean) {
        if (!positiveResult) return
        val values = entryValues.filterIndexed { index, _ -> checked[index] }.map { it.toString() }.toSet()
        val preference = preference
        if (preference.callChangeListener(values)) {
            preference.values = values
        }
    }

    @Parcelize
    private class State(
        val entries: Array<CharSequence>,
        val entryValues: Array<CharSequence>,
        val checked: BooleanArray
    ) : ParcelableState
}
