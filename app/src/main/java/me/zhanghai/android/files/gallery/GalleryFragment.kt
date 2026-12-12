/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.os.Environment
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import java.net.URI
import java.time.format.DateTimeFormatter
import java8.nio.file.Paths
import me.zhanghai.android.fastscroll.PopupTextProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.databinding.GalleryFragmentBinding
import me.zhanghai.android.files.databinding.GalleryHeaderItemBinding
import me.zhanghai.android.files.databinding.GalleryImageItemBinding
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.ShowRequestAllFilesAccessRationaleDialogFragment
import me.zhanghai.android.files.filelist.ShowRequestStoragePermissionRationaleDialogFragment
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.util.supportsExternalStorageManager
import me.zhanghai.android.files.viewer.image.ImageViewerActivity

class GalleryFragment : Fragment(), ShowRequestAllFilesAccessRationaleDialogFragment.Listener,
    ShowRequestStoragePermissionRationaleDialogFragment.Listener {
    private val viewModel by viewModels<GalleryViewModel>()
    private var _binding: GalleryFragmentBinding? = null
    private val binding get() = _binding!!
    private val adapter = GalleryAdapter(::openImage)
    private lateinit var layoutManager: GridLayoutManager
    private var hasAccess = false

    private val allFilesAccessLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { updatePermissionAndReload() }
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { updatePermissionAndReload() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = GalleryFragmentBinding.inflate(inflater, container, false).also { _binding = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.setTitle(R.string.home_category_images)

        layoutManager = GridLayoutManager(activity, galleryColumns(resources.configuration.screenWidthDp)).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if (adapter.isHeader(position)) spanCount else 1
            }
        }
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.adapter = adapter
        val fastScroller = ThemedFastScroller.create(binding.recyclerView)
        binding.recyclerView.setOnApplyWindowInsetsListener(
            ScrollingViewOnApplyWindowInsetsListener(binding.recyclerView, fastScroller, true)
        )
        binding.recyclerView.doOnLayout { recyclerView ->
            val widthDp = (recyclerView.width / recyclerView.resources.displayMetrics.density).toInt()
            val columns = galleryColumns(widthDp)
            if (columns != layoutManager.spanCount) layoutManager.spanCount = columns
        }
        binding.swipeRefreshLayout.setOnRefreshListener { viewModel.reload() }
        binding.permissionButton.setOnClickListener { requestStorageAccess() }
        viewModel.state.observe(viewLifecycleOwner) { state ->
            adapter.sections = state.sections
            binding.swipeRefreshLayout.isRefreshing = state.isLoading && hasAccess
            updateEmptyState(state)
        }
        updatePermission()
    }

    override fun onStart() {
        super.onStart()
        updatePermission()
        viewModel.watchChanges(hasAccess)
    }

    override fun onStop() {
        viewModel.watchChanges(false)
        super.onStop()
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.gallery, menu)
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        android.R.id.home -> {
            requireActivity().finish()
            true
        }
        R.id.action_show_as_list -> {
            startActivity(FileListActivity.createCategoryIntent(HomeCategory.IMAGES))
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun updatePermission() {
        hasAccess = hasStorageAccess()
        viewModel.state.value?.let(::updateEmptyState)
    }

    private fun updatePermissionAndReload() {
        val hadAccess = hasAccess
        updatePermission()
        if (hasAccess) {
            if (!hadAccess) viewModel.reload()
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                viewModel.watchChanges(true)
            }
        }
    }

    private fun updateEmptyState(state: GalleryState) {
        val showPermission = !hasAccess
        val showEmpty = !state.isLoading && state.sections.isEmpty()
        binding.recyclerView.isVisible = hasAccess
        binding.emptyView.isVisible = showPermission || showEmpty || state.error
        binding.permissionButton.isVisible = showPermission
        binding.emptyText.setText(
            when {
                showPermission -> R.string.gallery_permission_message
                state.error -> R.string.gallery_load_error
                else -> R.string.gallery_empty
            }
        )
    }

    private fun hasStorageAccess(): Boolean =
        if (Environment::class.supportsExternalStorageManager()) Environment.isExternalStorageManager()
        else requireContext().checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestStorageAccess() {
        if (Environment::class.supportsExternalStorageManager()) {
            ShowRequestAllFilesAccessRationaleDialogFragment.show(this)
        } else {
            ShowRequestStoragePermissionRationaleDialogFragment.show(this)
        }
    }

    override fun onShowRequestAllFilesAccessRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            allFilesAccessLauncher.launch(
                Environment::class.createManageAppAllFilesAccessPermissionIntent(requireContext().packageName)
            )
        }
    }

    override fun onShowRequestStoragePermissionRationaleResult(shouldRequest: Boolean) {
        if (shouldRequest) {
            storagePermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun openImage(image: GalleryImage) {
        val images = adapter.timeline
        var position = images.indexOf(image)
        if (position < 0) return
        var window = images
        if (window.size > IMAGE_VIEWER_PATH_LIMIT) {
            val start = (position - IMAGE_VIEWER_PATH_LIMIT / 2)
                .coerceIn(0, window.size - IMAGE_VIEWER_PATH_LIMIT)
            window = window.subList(start, start + IMAGE_VIEWER_PATH_LIMIT)
            position -= start
        }
        val uri = Uri.parse(image.uri)
        val intent = Intent(Intent.ACTION_VIEW, uri, requireContext(), ImageViewerActivity::class.java)
            .setDataAndType(uri, image.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ImageViewerActivity.putExtras(
            intent,
            window.map { Paths.get(URI.create(it.uri)) },
            position
        )
        startActivity(intent)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val IMAGE_VIEWER_PATH_LIMIT = 200
    }
}

internal fun galleryColumns(widthDp: Int): Int = (widthDp / 112).coerceIn(3, 12)

private sealed class GalleryRow {
    abstract val monthText: String
    data class Header(val title: String, override val monthText: String) : GalleryRow()
    data class Image(
        val image: GalleryImage,
        val sectionTitle: String,
        override val monthText: String
    ) : GalleryRow()
}

private class GalleryAdapter(private val onClick: (GalleryImage) -> Unit) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>(), PopupTextProvider {
    var sections: List<GallerySection> = emptyList()
        set(value) {
            field = value
            rows = value.flatMap { section ->
                val title = sectionTitle(section)
                val month = section.month.format(monthFormatter)
                listOf(GalleryRow.Header(title, month)) +
                    section.images.map { GalleryRow.Image(it, title, month) }
            }
            timeline = value.flatMap { it.images }
            notifyDataSetChanged()
        }
    var timeline: List<GalleryImage> = emptyList()
        private set
    private var rows: List<GalleryRow> = emptyList()
    private val locale = application.resources.configuration.locales[0]
    // The locale's own order and punctuation ("Donnerstag, 10. Dezember", "Thursday, December 10").
    private val dayFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    private val monthFormatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "LLLLyyyy"), locale)

    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = when (val row = rows[position]) {
        is GalleryRow.Header -> -row.title.hashCode().toLong() - 1
        is GalleryRow.Image -> row.image.uri.hashCode().toLong()
    }

    override fun getItemViewType(position: Int): Int = if (isHeader(position)) HEADER else IMAGE
    fun isHeader(position: Int): Boolean = rows.getOrNull(position) is GalleryRow.Header
    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
        if (viewType == HEADER) {
            HeaderHolder(GalleryHeaderItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        } else {
            ImageHolder(GalleryImageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is GalleryRow.Header -> (holder as HeaderHolder).bind(row)
            is GalleryRow.Image -> (holder as ImageHolder).bind(row)
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is ImageHolder) holder.binding.imageView.dispose()
    }

    override fun getPopupText(view: View, position: Int): CharSequence =
        rows.getOrNull(position)?.monthText.orEmpty()

    private fun sectionTitle(section: GallerySection): String = when (val key = section.key) {
        GallerySectionKey.Today -> sectionTitleResource(R.string.gallery_today)
        GallerySectionKey.Yesterday -> sectionTitleResource(R.string.gallery_yesterday)
        is GallerySectionKey.Day -> key.date.format(dayFormatter)
        is GallerySectionKey.Month -> key.month.format(monthFormatter)
    }

    private fun sectionTitleResource(resId: Int): String =
        application.getString(resId)

    private class HeaderHolder(private val binding: GalleryHeaderItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: GalleryRow.Header) {
            binding.titleText.text = row.title
        }
    }

    private inner class ImageHolder(val binding: GalleryImageItemBinding) :
        RecyclerView.ViewHolder(binding.root) {
        fun bind(row: GalleryRow.Image) {
            binding.root.contentDescription = "${row.image.name}, ${row.sectionTitle}"
            binding.root.setOnClickListener { onClick(row.image) }
            binding.imageView.load(Uri.parse(row.image.uri)) {
                crossfade(true)
                memoryCacheKey("${row.image.uri}:${row.image.timestampMillis}")
                diskCacheKey("${row.image.uri}:${row.image.timestampMillis}")
            }
        }
    }

    companion object {
        private const val HEADER = 0
        private const val IMAGE = 1
    }
}
