/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.StandardDirectoryListFragmentBinding
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.ui.MaxWidthFrameLayout

class StandardDirectoryListFragment : Fragment() {
    private lateinit var binding: StandardDirectoryListFragmentBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        StandardDirectoryListFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        // The columns of a wide screen take its whole width.
        if (Settings.isNewDesign) (binding.root.findViewById<View>(R.id.preferenceFragment).parent as MaxWidthFrameLayout).maximumWidth = 0
    }
}
