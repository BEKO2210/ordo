/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroupAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.CardGroups
import me.zhanghai.android.files.design.CardPlace
import me.zhanghai.android.files.design.dressTexts
import me.zhanghai.android.files.design.pageColumns
import me.zhanghai.android.files.settings.RootStrategyPreference
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import com.takisoft.preferencex.PreferenceFragmentCompat as TakisoftPreferenceFragmentCompat

abstract class PreferenceFragmentCompat : TakisoftPreferenceFragmentCompat() {
    // @see https://github.com/Gericop/Android-Support-Preference-V7-Fix/issues/201
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (preferenceScreen == null) {
            val preferenceScreen = preferenceManager.createPreferenceScreen(requireContext())
            setPreferenceScreen(preferenceScreen)
        }

        super.onViewCreated(view, savedInstanceState)
        if (Settings.isNewDesign) {
            listView.updatePadding(top = listView.context.dpToDimensionPixelSize(13))
            listView.addItemDecoration(CardGroups(listView.context, pageColumns(listView.context), ::placeOf))
            setDivider(null)
            // The rows with a layout of their own (colours, pictures) on the same sizes of text.
            listView.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    val position = listView.getChildAdapterPosition(view)
                    // The first heading stands close to the title, the others keep their distance from the card above.
                    if (position >= 0 && placeOf(position) == CardPlace.NONE) {
                        view.updatePadding(top = view.context.dpToDimensionPixelSize(if (position == 0) 5 else 21))
                    } else if (position >= 0) {
                        (view as? ViewGroup)?.dressTexts()
                        // A line that only tells something opens nothing.
                        view.findViewById<View>(R.id.pageChevron)?.isVisible = view.isClickable
                    }
                }

                override fun onChildViewDetachedFromWindow(view: View) {}
            })
        }
    }

    override fun onCreateLayoutManager(): RecyclerView.LayoutManager {
        val columns = pageColumns(requireContext())
        if (!Settings.isNewDesign || columns == 1) return super.onCreateLayoutManager()
        return GridLayoutManager(requireContext(), columns).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (placeOf(position) == CardPlace.NONE) columns else 1
            }
        }
    }

    /** The keys of the rows that begin another card, besides the first one below a heading. */
    protected open val cardStarts: Set<String>
        get() = emptySet()

    @SuppressLint("RestrictedApi")
    private fun placeOf(position: Int): CardPlace {
        val adapter = listView.adapter as? PreferenceGroupAdapter ?: return CardPlace.NONE
        val preference = adapter.getItem(position)
        return when {
            preference is PreferenceCategory -> CardPlace.NONE
            position == 0 || adapter.getItem(position - 1) is PreferenceCategory || preference?.key in cardStarts -> CardPlace.FIRST
            else -> CardPlace.NEXT
        }
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (parentFragmentManager.findFragmentByTag(DIALOG_FRAGMENT_TAG) == null
            && preference is ListPreference && preference !is RootStrategyPreference) {
            displayPreferenceDialog(MaterialListPreferenceDialogFragmentCompat(), preference.key)
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    companion object {
        // @see PreferenceFragmentCompat.DIALOG_FRAGMENT_TAG
        private const val DIALOG_FRAGMENT_TAG = "androidx.preference.PreferenceFragment.DIALOG"
    }
}
