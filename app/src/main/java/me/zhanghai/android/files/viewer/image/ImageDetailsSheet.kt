/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import androidx.annotation.StringRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageDetailsRowBinding
import me.zhanghai.android.files.databinding.ImageDetailsSheetBinding
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.asMimeType
import me.zhanghai.android.files.file.formatLong
import me.zhanghai.android.files.file.getName
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filelist.toUserFriendlyString
import me.zhanghai.android.files.fileproperties.image.ImageInfo
import me.zhanghai.android.files.fileproperties.image.getEquipment
import me.zhanghai.android.files.fileproperties.image.getShutterSpeedText
import me.zhanghai.android.files.fileproperties.image.readImageInfo
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.AndroidFileTypeDetector
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.content.isContentPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.glideSheetHeight
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.createViewLocation
import me.zhanghai.android.files.util.getResourceIdByAttr
import me.zhanghai.android.files.util.hideSoftInput
import me.zhanghai.android.files.util.isValidNewFileName
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.vault.VaultProvider

/**
 * The details of the picture on screen, opened by a swipe up or the overflow: the name, renamed in place, and what the
 * file and its EXIF tell. It always shows the viewer's current picture and follows it through a rename.
 */
class ImageDetailsSheet : BottomSheetDialogFragment() {
    private var _binding: ImageDetailsSheetBinding? = null
    private val binding get() = checkNotNull(_binding)

    private val pathsModel by viewModels<ImageViewerPathsViewModel>({ requireParentFragment() })

    private var path: Path? = null
    private var extension = ""
    private var renaming = false
    private var loadJob: Job? = null

    private val sheetCallback = object : BottomSheetBehavior.BottomSheetCallback() {
        override fun onStateChanged(sheet: View, newState: Int) {}

        override fun onSlide(sheet: View, slideOffset: Float) = followSheet(sheet, false)
    }

    private val sheetLayoutListener = View.OnLayoutChangeListener { sheet, _, _, _, _, _, _, _, _ ->
        followSheet(sheet, true)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        super.onCreateDialog(savedInstanceState).also { dialog ->
            val secure = WindowManager.LayoutParams.FLAG_SECURE
            if (requireActivity().window.attributes.flags and secure != 0) dialog.window?.addFlags(secure)
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = ImageDetailsSheetBinding.bind(
            inflater.inflate(
                if (Settings.isNewDesign) R.layout.image_details_sheet_design else R.layout.image_details_sheet, container, false
            )
        )
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.nameLayout.setEndIconOnClickListener { rename() }
        binding.nameEdit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                rename()
                true
            } else {
                false
            }
        }
        binding.nameEdit.doAfterTextChanged {
            binding.nameLayout.error = null
            updateRenameIcon()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            pathsModel.renameError.collect { error ->
                if (error.path != path) return@collect
                renaming = false
                binding.nameLayout.error = if (error.exists) {
                    getString(R.string.file_name_error_already_exists)
                } else {
                    getString(R.string.file_job_rename_error_message_format, newName(), error.message)
                }
                updateRenameIcon()
            }
        }
        bind()
    }

    override fun onStart() {
        super.onStart()
        dialog?.glideSheetHeight()

        val dialog = dialog as? BottomSheetDialog ?: return
        if (!Motion.any) dialog.window?.setWindowAnimations(0)
        // The picture moves up out of the way instead of being dimmed.
        dialog.window?.setDimAmount(0f)
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        if (Settings.isNewDesign) sheet.asDetailsSheet()
        sheet.removeOnLayoutChangeListener(sheetLayoutListener)
        sheet.addOnLayoutChangeListener(sheetLayoutListener)
        dialog.behavior.apply {
            maxWidth = resources.getDimensionPixelSize(R.dimen.phi_content_max)
            // Open in full, as the other sheets: on a landscape phone the collapsed peek shows little.
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
            removeBottomSheetCallback(sheetCallback)
            addBottomSheetCallback(sheetCallback)
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)

        viewer?.fitAboveDetails(0, true)
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        _binding = null
        super.onDestroyView()
    }

    private val viewer: ImageViewerFragment?
        get() = (parentFragment as? ImageViewerFragment)?.takeIf { it.view != null }

    private fun followSheet(sheet: View, animate: Boolean) {
        val parent = sheet.parent as? View ?: return
        viewer?.fitAboveDetails(visibleSheetHeight(parent.height, sheet.top, sheet.height), animate)
    }

    /** Shows the viewer's current picture: on opening, and again when a rename gave it a new path. */
    internal fun bind() {
        val binding = _binding ?: return
        val path = viewer?.currentPath ?: return
        val name = path.fileName.toString()
        val changed = path != this.path
        this.path = path
        renaming = false
        val canRename = path.canRenameInViewer
        binding.nameLayout.isVisible = canRename
        if (canRename && changed) {
            val fileName = name.asFileName()
            extension = fileName.singleExtension
            binding.nameEdit.setText(if (extension.isEmpty()) name else name.dropLast(extension.length + 1))
            binding.nameLayout.suffixText = if (extension.isEmpty()) null else ".$extension"
        }
        binding.nameLayout.error = null
        updateRenameIcon()
        if (!changed) return
        binding.rows.removeAllViews()
        loadJob?.cancel()
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            val details = withContext(Dispatchers.IO) { path.readDetails() }
            if (path == this@ImageDetailsSheet.path) showDetails(path, details, canRename)
        }
    }

    private fun showDetails(path: Path, details: Details, canRename: Boolean) {
        val binding = _binding ?: return
        val context = requireContext()
        val name = path.fileName.toString()
        binding.rows.removeAllViews()
        if (!canRename) addRow(R.string.file_properties_basic_name, name)
        val exif = details.image?.exifInfo
        val takenOn = exif?.dateTimeOriginal
        if (takenOn != null) {
            addRow(R.string.file_properties_media_date_time, takenOn.formatLong())
        } else if (details.attributes != null) {
            addRow(
                R.string.file_properties_basic_last_modification_time,
                details.attributes.lastModifiedTime().toInstant().formatLong()
            )
        }
        details.attributes?.let {
            addRow(R.string.file_properties_basic_size, it.size().asFileSize().formatHumanReadable(context))
        }
        val dimensions = details.image?.dimensions
        if (dimensions != null && dimensions.width > 0 && dimensions.height > 0) {
            addRow(
                R.string.file_properties_media_dimensions, getString(
                    R.string.image_viewer_details_resolution_format, dimensions.width, dimensions.height,
                    dimensions.width.toLong() * dimensions.height / 1_000_000.0
                )
            )
        }
        addRow(R.string.file_properties_basic_type, details.mimeType.getName(extensionOf(name), context))
        val folder = when {
            path.isContentPath -> null
            path.isArchivePath -> path.archiveFile.toUserFriendlyString()
            else -> path.parent?.toUserFriendlyString()
        }
        folder?.let { addRow(R.string.file_properties_basic_parent_directory, it) }
        if (exif == null) return
        context.getEquipment(exif.make, exif.model)?.let { addRow(R.string.file_properties_image_equipment, it) }
        exif.lensModel?.let { addRow(R.string.image_viewer_details_lens, it) }
        val exposure = listOfNotNull(
            exif.fNumber?.let { getString(R.string.file_properties_image_f_number_format, it) },
            exif.shutterSpeedValue?.let { context.getShutterSpeedText(it) },
            exif.focalLength?.let { getString(R.string.file_properties_image_focal_length_format, it) },
            exif.photographicSensitivity?.let {
                getString(R.string.file_properties_image_photographic_sensitivity_format, it)
            }
        )
        if (exposure.isNotEmpty()) addRow(R.string.image_viewer_details_exposure, exposure.joinToString(" · "))
        exif.gpsCoordinates?.let { (latitude, longitude) ->
            val row = addRow(
                R.string.file_properties_media_coordinates,
                getString(R.string.file_properties_media_coordinates_format, latitude, longitude)
            )
            if (VaultProvider.isVault(path)) return@let
            row.setBackgroundResource(context.getResourceIdByAttr(android.R.attr.selectableItemBackground))
            row.setOnClickListener {
                startActivitySafe(
                    Intent::class.createViewLocation(latitude.toFloat(), longitude.toFloat(), name)
                )
            }
            // TalkBack says what a double tap does.
            ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                            AccessibilityNodeInfoCompat.ACTION_CLICK,
                            getString(R.string.image_viewer_details_show_on_map)
                        )
                    )
                }
            })
        }
    }

    private fun addRow(@StringRes label: Int, value: String): View {
        val row = ImageDetailsRowBinding.bind(
            layoutInflater.inflate(
                if (Settings.isNewDesign) R.layout.image_details_row_design else R.layout.image_details_row, binding.rows, false
            )
        )
        binding.rows.addView(row.root)
        row.root.findViewById<ImageView>(R.id.sign)?.showDetailSign(label)
        row.label.setText(label)
        row.value.text = value
        return row.root
    }

    private fun newName(): String = detailsNewName(binding.nameEdit.text.toString().trim(), extension)

    private fun updateRenameIcon() {
        val path = path ?: return
        binding.nameLayout.isEndIconVisible = !renaming && newName() != path.fileName.toString()
    }

    private fun rename() {
        val path = path ?: return
        if (renaming || !path.canRenameInViewer) return
        val base = binding.nameEdit.text.toString().trim()
        val newName = detailsNewName(base, extension)
        if (newName == path.fileName.toString()) return
        detailsNameError(base, newName)?.let {
            binding.nameLayout.error = getString(it)
            return
        }
        renaming = true
        updateRenameIcon()
        binding.nameEdit.hideSoftInput()
        binding.nameEdit.clearFocus()
        pathsModel.rename(path, newName)
    }

    private class Details(val attributes: BasicFileAttributes?, val mimeType: MimeType, val image: ImageInfo?)

    /** Blocking: the attributes, the type and the size and EXIF; each part that cannot be read is left out. */
    private fun Path.readDetails(): Details {
        val attributes = runCatching { readAttributes(BasicFileAttributes::class.java) }.getOrNull()
        val mimeType = attributes?.let { AndroidFileTypeDetector.getMimeType(this, it).asMimeType() }
            ?: MimeType.guessFromPath(fileName.toString())
        val image = try {
            readImageInfo(mimeType)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        return Details(attributes, mimeType, image)
    }

    companion object {
        const val TAG = "ImageDetailsSheet"
    }
}

/**
 * Archives and read-only volumes cannot rename. Neither can a content: URI, another app's file or a Tresor entry,
 * whose name sits in its encrypted index.
 */
internal val Path.canRenameInViewer: Boolean
    get() = !isArchivePath && !isContentPath && !fileSystem.isReadOnly

private fun extensionOf(name: String): String = name.asFileName().singleExtension

/** The full name: what was typed before the extension, which is kept. */
internal fun detailsNewName(base: String, extension: String): String =
    if (extension.isEmpty()) base else "$base.$extension"

/** Null when [newName] can be used, else the message, as in the file list's rename dialog. */
@StringRes
internal fun detailsNameError(base: String, newName: String): Int? =
    when {
        base.isEmpty() -> R.string.file_name_error_empty
        !newName.isValidNewFileName -> R.string.file_name_error_invalid
        else -> null
    }

/** The part of the sheet on screen. The layout listener runs before the behavior offsets the sheet, at top 0. */
internal fun visibleSheetHeight(parentHeight: Int, sheetTop: Int, sheetHeight: Int): Int =
    minOf(sheetHeight, parentHeight - sheetTop).coerceAtLeast(0)
