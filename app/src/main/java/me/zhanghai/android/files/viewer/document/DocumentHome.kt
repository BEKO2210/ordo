/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.document

import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.content.edit
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.databinding.TextHomeFragmentBinding
import me.zhanghai.android.files.design.ViewSortSheet
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.pageColumns
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.FixQueryChangeSearchView
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.viewer.text.TextPalette
import me.zhanghai.android.files.viewer.video.asGlassPill

/** The two document apps share a fixed header, filters, list grid and icon offer. */
internal fun <T> TextHomeFragmentBinding.setUpDocuments(
    activity: AppCompatActivity, app: BuiltInApp, palette: TextPalette, adapter: RecyclerView.Adapter<*>,
    isRow: (Int) -> Boolean, choices: List<Pair<T, Int>>, selected: T, choose: (T) -> Unit
) {
    activity.setSupportActionBar(toolbar)
    activity.dressPage(toolbar)
    for ((kind, label) in choices) {
        kinds.addView(Chip(activity, null, com.google.android.material.R.attr.chipStyle).apply {
            id = View.generateViewId()
            setText(label)
            isCheckable = true
            isCheckedIconVisible = false
            if (app == BuiltInApp.PDF && Settings.isNewDesign) {
                asGlassPill()
                if (resources.configuration.smallestScreenWidthDp >= 600) textSize = 16f
            } else {
                chipBackgroundColor = palette.fills
                setTextColor(palette.ink)
            }
            if (label == R.string.text_home_code) contentDescription = activity.getString(R.string.text_home_code_contents)
            textStartPadding = 0f
            textEndPadding = 0f
            chipStartPadding = activity.dpToDimensionPixelSize(10).toFloat()
            chipEndPadding = chipStartPadding
            setEnsureMinTouchTargetSize(true)
            ensureAccessibleTouchTarget(activity.dpToDimensionPixelSize(48))
            isChecked = kind == selected
            setOnClickListener { choose(kind) }
        })
    }
    fitFilters()
    val columns = pageColumns(activity)
    recyclerView.adapter = adapter
    recyclerView.layoutManager = GridLayoutManager(activity, columns).apply {
        spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = if (isRow(position)) 1 else spanCount
        }
    }
    if (Settings.isNewDesign) {
        if (app == BuiltInApp.TEXT) recyclerView.addItemDecoration(DocumentLines(activity, columns, isRow))
        listFrame.foreground = null
        root.findViewById<View>(R.id.pageBottomFade).isVisible = false
    }
    val key = "offered_icon_${app.name}"
    if (!defaultSharedPreferences.getBoolean(key, false)) {
        defaultSharedPreferences.edit { putBoolean(key, true) }
        iconOffer.isVisible = !LauncherIcons.isEnabled(activity, app)
        offerText.text = activity.getString(R.string.document_offer_icon, activity.getString(app.labelRes))
        app.aliasPrefix?.let { prefix ->
            offerIcon.setImageDrawable(LauncherIcons.icon(activity, prefix, LauncherIcons.chosenColor(activity, prefix)))
        }
        if (activity.resources.configuration.screenWidthDp >= 540) {
            offerBody.orientation = android.widget.LinearLayout.HORIZONTAL
            offerBody.setPaddingRelative(offerBody.paddingStart, 0, 0, 0)
            offerText.layoutParams = android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        dismissOffer.setOnClickListener { iconOffer.isVisible = false }
        offerButton.setOnClickListener {
            val success = LauncherIcons.setEnabled(activity, app, true)
            if (success) iconOffer.isVisible = false
            val message = if (success) activity.getString(R.string.launcher_icon_enabled_message, activity.getString(app.labelRes))
                else activity.getString(R.string.launcher_icon_failed)
            Snackbar.make(root, message, 6_000).setTextMaxLines(3).show()
        }
    }
}

/** Measure all labels at the same size, keeping the 48 dp touch targets even for short words. */
private fun TextHomeFragmentBinding.fitFilters() = with(kinds) {
    val chips = children.filterIsInstance<Chip>().toList()
    val preferred = chips.first().textSize
    val density = resources.displayMetrics.density
    addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
        if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
        val room = right - left - chipSpacingHorizontal * (chips.size - 1)
        chips.forEach { it.maxWidth = room.coerceAtLeast(0) }
        var size = preferred
        var inset = 10 * density
        while (true) {
            chips.forEach {
                it.chipStartPadding = inset
                it.chipEndPadding = inset
                it.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
                it.ensureAccessibleTouchTarget(context.dpToDimensionPixelSize(48))
                it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            }
            val needed = chips.sumOf { it.measuredWidth }
            if (needed <= room) break
            if (inset > 4 * density) {
                inset -= 2 * density
                continue
            }
            if (size <= 12 * density) {
                val limit = maxOf(context.dpToDimensionPixelSize(48), room / chips.size)
                chips.forEach { it.maxWidth = limit }
                break
            }
            size = maxOf(12 * density, size - 1)
        }
    }
}

internal fun showDocumentSort(
    anchor: View, initial: FileSortOptions, includeType: Boolean = true, onChange: (FileSortOptions) -> Unit
) {
    var sort = initial
    val popup = PopupMenu(anchor.context, anchor)
    val menu = popup.menu
    val choices = SORT_ITEMS.filterKeys { includeType || it != FileSortOptions.By.TYPE }.mapValues { (_, item) ->
        menu.add(R.id.group_sort, item.first, Menu.NONE, item.second)
    }
    menu.setGroupCheckable(R.id.group_sort, true, true)
    val ascending = menu.add(Menu.NONE, R.id.action_sort_order_ascending, Menu.NONE, R.string.file_list_action_sort_order_ascending)
    ascending.isCheckable = true
    fun bind() {
        choices.getValue(sort.by).isChecked = true
        ascending.isChecked = sort.order == Order.ASCENDING
    }
    fun choose(item: MenuItem) {
        sort = if (item.itemId == ascending.itemId) {
            sort.copy(order = if (ascending.isChecked) Order.DESCENDING else Order.ASCENDING)
        } else sort.copy(by = choices.entries.first { it.value.itemId == item.itemId }.key)
        bind()
        onChange(sort)
    }
    bind()
    if (Settings.isNewDesign) ViewSortSheet.show(anchor.context, menu, ::choose)
    else {
        popup.setOnMenuItemClickListener { choose(it); true }
        popup.show()
    }
}

internal fun bindDocumentSearch(
    item: MenuItem, hint: String, queryNow: () -> String, onExpand: () -> Unit, onQuery: (String) -> Unit
) {
    val searchView = item.actionView as FixQueryChangeSearchView
    searchView.queryHint = hint
    searchView.maxWidth = Int.MAX_VALUE
    item.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
        override fun onMenuItemActionExpand(item: MenuItem): Boolean {
            onExpand()
            return true
        }

        override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
            onQuery("")
            return true
        }
    })
    // After a rotation (or a rebuilt menu) the search comes back with its text.
    if (queryNow().isNotEmpty()) {
        val query = queryNow()
        item.expandActionView()
        searchView.setQuery(query, false)
        searchView.clearFocus()
    }
    searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
        override fun onQueryTextSubmit(text: String): Boolean {
            searchView.clearFocus()
            return true
        }

        override fun onQueryTextChange(text: String): Boolean {
            // The view clears its text while it expands or collapses; that is not the user typing.
            if (!searchView.shouldIgnoreQueryChange && text != queryNow()) {
                onQuery(text)
            }
            return true
        }
    })
}
