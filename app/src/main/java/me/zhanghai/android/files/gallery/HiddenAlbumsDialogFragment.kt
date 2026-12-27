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
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.GalleryHiddenAlbumItemBinding
import me.zhanghai.android.files.databinding.GalleryHiddenAlbumsDialogBinding
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.home.reportChecked

/** Every album of Ordo Images with its cover, ticked when it is hidden; a tick is stored at once. */
class HiddenAlbumsDialogFragment : AppCompatDialogFragment(),
    ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener {
    private var binding: GalleryHiddenAlbumsDialogBinding? = null
    private val storageAccess = GalleryStorageAccess(this, ::updatePermissionAndReload)
    private var loadJob: Job? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext(), theme)
        val binding = GalleryHiddenAlbumsDialogBinding.inflate(LayoutInflater.from(builder.context))
        this.binding = binding
        binding.albums.layoutManager = LinearLayoutManager(builder.context)
        return builder
            .setTitle(R.string.settings_pictures_hide)
            .setView(binding.root)
            .setNeutralButton(R.string.home_permission_action, null)
            .setPositiveButton(R.string.close, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        (requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            storageAccess.request()
        }
        updatePermissionAndReload()
    }

    override fun onStop() {
        loadJob?.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    private fun updatePermissionAndReload() {
        val binding = binding ?: return
        loadJob?.cancel()
        val hasAccess = storageAccess.hasAccess()
        (requireDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).isVisible = !hasAccess
        binding.progress.isVisible = hasAccess
        binding.albums.isVisible = !hasAccess
        if (!hasAccess) {
            binding.albums.adapter = Adapter(R.string.gallery_permission_message, emptyList())
            return
        }
        val repository = GalleryRepository(requireContext().applicationContext)
        loadJob = lifecycleScope.launch {
            val albums = withContext(Dispatchers.IO) {
                runCatching { groupGalleryAlbums(repository.load()) }.onFailure {
                    if (it is CancellationException) throw it
                }
            }
            if (!storageAccess.hasAccess()) {
                updatePermissionAndReload()
                return@launch
            }
            binding.progress.isVisible = false
            binding.albums.isVisible = true
            binding.albums.adapter = Adapter(
                when {
                    albums.isFailure -> R.string.gallery_load_error
                    albums.getOrThrow().isEmpty() && hiddenGalleryAlbums().isEmpty() -> R.string.gallery_empty
                    else -> R.string.settings_pictures_hide_hint
                }, albums.getOrDefault(emptyList())
            )
        }
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestAllFilesAccessRationaleResult(shouldRequest)

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) =
        storageAccess.onShowRequestStoragePermissionRationaleResult(shouldRequest)

    private data class AlbumChoice(val key: GalleryAlbumKey, val name: String, val album: GalleryAlbum?)

    private class Adapter(private val hint: Int, loadedAlbums: List<GalleryAlbum>) :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val albums = loadedAlbums.map { AlbumChoice(it.key, it.name, it) } +
            (hiddenGalleryAlbums() - loadedAlbums.map { it.key }.toSet()).map { (key, name) ->
                AlbumChoice(key, name, null)
            }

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

        fun bind(album: AlbumChoice) {
            val context = binding.root.context
            val name = albumName(context, album.name)
            val count = album.album?.let {
                context.resources.getQuantityString(R.plurals.gallery_album_count, it.images.size, it.images.size)
            }
            binding.name.text = name
            // The folder tells two albums of the same name apart.
            binding.info.text = listOfNotNull(count, album.key.relativePath.trimEnd('/')).filter { it.isNotEmpty() }.joinToString(" · ")
            binding.root.contentDescription = "$name, ${binding.info.text}"
            if (album.album != null) {
                binding.cover.loadGalleryThumbnail(album.album.cover)
            } else {
                binding.cover.dispose()
                binding.cover.setImageResource(R.drawable.image_icon_white_24dp)
            }
            binding.check.isChecked = album.key in hiddenGalleryAlbums()
            binding.root.setOnClickListener {
                binding.check.toggle()
                setGalleryAlbumHidden(album.key, album.name, binding.check.isChecked)
            }
        }
    }
}
