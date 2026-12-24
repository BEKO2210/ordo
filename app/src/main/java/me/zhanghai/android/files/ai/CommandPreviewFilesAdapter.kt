/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import me.zhanghai.android.files.databinding.CommandPreviewFileItemBinding
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.util.layoutInflater
import java.io.File

/** Read-only dialog rows, recycled by ListView; sizes come from the preview, without disk I/O. */
internal class CommandPreviewFilesAdapter(
    private val files: List<File>,
    private val seen: Map<String, CommandFiles.Seen>
) : BaseAdapter() {
    override fun getCount(): Int = files.size

    override fun getItem(position: Int): File = files[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun areAllItemsEnabled(): Boolean = false

    override fun isEnabled(position: Int): Boolean = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val binding = convertView?.tag as CommandPreviewFileItemBinding?
            ?: CommandPreviewFileItemBinding.inflate(parent.context.layoutInflater, parent, false)
                .apply { root.tag = this }
        val file = getItem(position)
        binding.nameText.text = file.name
        binding.sizeText.text = seen.getValue(file.path).length.asFileSize().formatHumanReadable(parent.context)
        binding.folderText.text = file.parent
        return binding.root
    }
}
