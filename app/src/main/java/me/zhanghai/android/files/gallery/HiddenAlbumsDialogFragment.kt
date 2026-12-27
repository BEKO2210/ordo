/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.GalleryHiddenAlbumItemBinding
import me.zhanghai.android.files.databinding.GalleryHiddenAlbumsDialogBinding
import me.zhanghai.android.files.home.reportChecked

/** Every album of Ordo Images with its cover, ticked when it is hidden; a tick is stored at once. */
class HiddenAlbumsDialogFragment : AppCompatDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val binding = GalleryHiddenAlbumsDialogBinding.inflate(LayoutInflater.from(builder.context))
        binding.albums.layoutManager = LinearLayoutManager(builder.context)
        val repository = GalleryRepository(requireContext().applicationContext)
        lifecycleScope.launch {
            val albums = withContext(Dispatchers.IO) { runCatching { groupGalleryAlbums(repository.load()) } }
            binding.progress.isVisible = false
            binding.albums.adapter = Adapter(
                when {
                    albums.isFailure -> R.string.gallery_load_error
                    albums.getOrThrow().isEmpty() -> R.string.gallery_empty
                    else -> R.string.settings_pictures_hide_hint
                }, albums.getOrDefault(emptyList())
            )
        }
        return builder
            .setTitle(R.string.settings_pictures_hide)
            .setView(binding.root)
            .setPositiveButton(R.string.close, null)
            .create()
    }

    private class Adapter(private val hint: Int, private val albums: List<GalleryAlbum>) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = albums.size + 1

        override fun getItemViewType(position: Int): Int =
            if (position == 0) R.layout.gallery_hidden_albums_hint else R.layout.gallery_hidden_album_item

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(viewType, parent, false)
            if (viewType == R.layout.gallery_hidden_album_item) return Holder(GalleryHiddenAlbumItemBinding.bind(view))
            (view as TextView).setText(hint)
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is Holder) holder.bind(albums[position - 1])
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            if (holder is Holder) holder.binding.cover.dispose()
        }
    }

    private class Holder(val binding: GalleryHiddenAlbumItemBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.reportChecked(binding.check)
        }

        fun bind(album: GalleryAlbum) {
            val context = binding.root.context
            val name = albumName(context, album.name)
            val count = context.resources.getQuantityString(R.plurals.gallery_album_count, album.images.size, album.images.size)
            binding.name.text = name
            // The folder tells two albums of the same name apart.
            binding.info.text = listOf(count, album.key.relativePath.trimEnd('/')).filter { it.isNotEmpty() }.joinToString(" · ")
            binding.root.contentDescription = "$name, ${binding.info.text}"
            binding.cover.loadGalleryThumbnail(album.cover)
            binding.check.isChecked = album.key in hiddenGalleryAlbums()
            binding.root.setOnClickListener {
                binding.check.toggle()
                setGalleryAlbumHidden(album.key, album.name, binding.check.isChecked)
            }
        }
    }
}
