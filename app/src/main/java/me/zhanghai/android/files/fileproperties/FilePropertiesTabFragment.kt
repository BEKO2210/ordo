/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.fileproperties

import android.graphics.drawable.GradientDrawable
import android.location.Geocoder
import android.os.Bundle
import android.text.Layout
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.forEach
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.viewbinding.ViewBinding
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.FilePropertiesAddressItemBinding
import me.zhanghai.android.files.databinding.FilePropertiesTabFragmentBinding
import me.zhanghai.android.files.databinding.FilePropertiesTabItemBinding
import me.zhanghai.android.files.design.keepWordsWhole
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Stateful
import me.zhanghai.android.files.util.awaitGetFromLocation
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.isGeocoderPresent
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.userFriendlyString

abstract class FilePropertiesTabFragment : Fragment() {
    protected lateinit var binding: FilePropertiesTabFragmentBinding

    protected var addressJob: Job? = null

    protected var lastToastedFailure: Throwable? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        FilePropertiesTabFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .also { if (Settings.isNewDesign) it.linearLayout.asFacts() }
            .root

    /** The new design lists facts about the file; the boxes of the classic one look like a form to fill in. */
    private fun LinearLayout.asFacts() {
        // One list of facts, parted by fine lines.
        dividerDrawable = GradientDrawable().apply {
            setColor(ContextCompat.getColor(context, R.color.page_hairline))
            setSize(1, context.dpToDimensionPixelSize(1))
        }
        val gutter = resources.getDimensionPixelSize(R.dimen.phi_21)
        setPadding(gutter, paddingTop, gutter, paddingBottom)
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        binding.swipeRefreshLayout.setOnRefreshListener { refresh() }
    }

    abstract fun refresh()

    // The address lookup sends the coordinates to the system geocoder (usually Google), so only a tap starts it.
    protected fun ViewBuilder.addAddressItem(latitude: Double, longitude: Double) {
        val itemBinding = FilePropertiesAddressItemBinding.inflate(
            linearLayout.context.layoutInflater, linearLayout, false
        )
        itemBinding.root.tag = itemBinding
        addView(itemBinding)
        itemBinding.button.setOnClickListener {
            itemBinding.button.isEnabled = false
            itemBinding.button.setText(R.string.file_properties_media_address_loading)
            val geocoder = if (isGeocoderPresent) Geocoder(requireContext()) else null
            addressJob = viewLifecycleOwner.lifecycleScope.launch {
                val address = try {
                    geocoder?.awaitGetFromLocation(latitude, longitude, 1)?.firstOrNull()
                        ?.userFriendlyString
                } catch (e: Exception) {
                    null
                }
                if (isActive) {
                    if (address != null) {
                        itemBinding.button.visibility = View.GONE
                        itemBinding.hint.visibility = View.GONE
                        itemBinding.result.text = address
                    } else {
                        itemBinding.button.isEnabled = geocoder != null
                        itemBinding.button.setText(R.string.file_properties_media_address_show)
                        itemBinding.result.setText(
                            if (geocoder != null) {
                                R.string.file_properties_media_address_failed
                            } else {
                                R.string.file_properties_media_address_unavailable
                            }
                        )
                    }
                    itemBinding.result.visibility = View.VISIBLE
                }
            }
        }
    }

    protected fun errorMessage(throwable: Throwable): String = throwable.toUserMessage(requireContext())

    protected inline fun <T> bindView(stateful: Stateful<T>, block: ViewBuilder.(T) -> Unit) {
        val value = stateful.value
        val hasValue = value != null
        binding.progress.fadeToVisibilityUnsafe(stateful is Loading && !hasValue)
        binding.swipeRefreshLayout.isRefreshing = stateful is Loading && hasValue
        binding.errorText.fadeToVisibilityUnsafe(stateful is Failure && !hasValue)
        if (stateful is Failure) {
            stateful.throwable.printStackTrace()
            val error = errorMessage(stateful.throwable)
            if (hasValue) {
                if (stateful.throwable !== lastToastedFailure) {
                    lastToastedFailure = stateful.throwable
                    showToast(error)
                }
            } else {
                binding.errorText.text = error
            }
        }
        binding.scrollView.fadeToVisibilityUnsafe(hasValue)
        if (value != null) {
            ViewBuilder(binding.linearLayout).apply {
                block(value)
                build()
            }
        }
    }

    protected class ViewBuilder(val linearLayout: LinearLayout) {
        private val scrapViews = mutableMapOf<Class<out ViewBinding>, MutableList<ViewBinding>>()

        init {
            linearLayout.forEach { view ->
                val binding = view.tag as ViewBinding
                scrapViews.getOrPut(binding.javaClass) { mutableListOf() } += binding
            }
            linearLayout.removeAllViews()
        }

        @Suppress("UNCHECKED_CAST")
        fun <T : ViewBinding> getScrapItemBinding(bindingClass: Class<T>): T? =
            scrapViews[bindingClass]?.removeLastOrNull() as T?

        fun addView(binding: ViewBinding) {
            linearLayout.addView(binding.root)
        }

        fun addItemView(
            hint: String,
            text: String,
            onClickListener: ((View) -> Unit)? = null
        ): TextView {
            val itemBinding =
                getScrapItemBinding(FilePropertiesTabItemBinding::class.java)
                    ?.also { linearLayout.addView(it.root.getTag(R.id.factRow) as View? ?: it.root) }
                    ?: FilePropertiesTabItemBinding.inflate(
                        linearLayout.context.layoutInflater, linearLayout, true
                    )
                        .also {
                            it.root.tag = it
                            if (Settings.isNewDesign) {
                                it.dressAsFact()
                            }
                        }
            val row = itemBinding.root.getTag(R.id.factRow) as ViewGroup?
            if (row != null) {
                (row.getChildAt(0) as TextView).text = hint
                (row as LinearLayout).arrangeFact(text)
            } else {
                itemBinding.textInputLayout.hint = hint
            }
            itemBinding.textInputLayout.setDropDown(onClickListener != null)
            itemBinding.text.setText(text)
            itemBinding.text.setTextIsSelectable(onClickListener == null)
            itemBinding.text.setOnClickListener(onClickListener?.let { View.OnClickListener(it) })
            return itemBinding.text
        }

        /** What it is on the left, the value beside it; a path, and everything with large text, has the line below for itself. */
        private fun LinearLayout.arrangeFact(value: String) {
            val stacked = context.resources.configuration.fontScale > 1.3f || value.length > LONG_FACT
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            for ((view, share) in listOf(getChildAt(0) to 0.37f, getChildAt(1) to 0.63f)) {
                view.layoutParams = LinearLayout.LayoutParams(
                    if (stacked) LinearLayout.LayoutParams.MATCH_PARENT else 0, LinearLayout.LayoutParams.WRAP_CONTENT, if (stacked) 0f else share
                )
            }
        }

        private fun FilePropertiesTabItemBinding.dressAsFact() {
            val context = root.context
            val inset = context.resources.getDimensionPixelSize(R.dimen.phi_13)
            textInputLayout.boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_NONE
            textInputLayout.isHintEnabled = false
            text.background = null
            text.setPadding(0, 0, 0, 0)
            TextViewCompat.setTextAppearance(text, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
            val row = LinearLayout(context).apply {
                isBaselineAligned = false
                tag = this@dressAsFact
                setPadding(0, inset, 0, inset)
            }
            val label = TextView(context).apply {
                TextViewCompat.setTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(ContextCompat.getColor(context, R.color.page_text_secondary))
                // On the line of the value, which is a little larger.
                setPaddingRelative(0, context.dpToDimensionPixelSize(2), inset, 0)
                hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                labelFor = R.id.text
                keepWordsWhole()
            }
            linearLayout.removeView(root)
            row.addView(label)
            row.addView(root)
            linearLayout.addView(row)
            root.setTag(R.id.factRow, row)
        }

        fun addItemView(
            @StringRes hintRes: Int,
            text: String,
            onClickListener: ((View) -> Unit)? = null
        ): TextView = addItemView(linearLayout.context.getString(hintRes), text, onClickListener)

        fun build() {
            scrapViews.clear()
        }

        private companion object {
            /** More characters than this do not fit beside the name of the fact. */
            const val LONG_FACT = 28
        }
    }
}
