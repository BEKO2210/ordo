/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.app.KeyguardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.transition.TransitionManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.transition.MaterialFadeThrough
import java.net.URI
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.databinding.VaultFragmentBinding
import me.zhanghai.android.files.databinding.VaultNoticeItemBinding
import me.zhanghai.android.files.design.asOneCard
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.dressRow
import me.zhanghai.android.files.design.dressTexts
import me.zhanghai.android.files.design.keepWordsWhole
import me.zhanghai.android.files.design.markDeletion
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.rowLines
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isPdf
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.home.setTintedCircleIcon
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.setUpRestoreDeleteBar
import me.zhanghai.android.files.ui.showRestoreDeleteBar
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import me.zhanghai.android.files.viewer.text.isTextEditorType
import me.zhanghai.android.files.viewer.video.vault.VaultVideos

class VaultFragment : Fragment() {
    private val viewModel by viewModels<VaultViewModel>()

    private lateinit var binding: VaultFragmentBinding

    private lateinit var biometricPrompt: BiometricPrompt

    private val noticeAdapter = NoticeAdapter()
    private val adapter = Adapter()

    private var wasUnlocked: Boolean? = null
    private var deleteDialog: AlertDialog? = null

    private val isDeviceSecure: Boolean
        get() = requireContext().getSystemService<KeyguardManager>()!!.isDeviceSecure

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        VaultFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        binding.recyclerView.layoutManager = LinearLayoutManager(activity)
        binding.recyclerView.adapter = ConcatAdapter(noticeAdapter, adapter)
        if (Settings.isNewDesign) {
            binding.recyclerView.asOneCard { noticeAdapter.itemCount }
        }
        binding.swipeRefreshLayout.setOnRefreshListener { viewModel.reload() }
        view.findViewById<View>(R.id.restoreDeleteBar).setUpRestoreDeleteBar(
            onRestore = {
                val restorable = selectedEntries().filter { it.isReadable }
                FileJobService.restoreFromVault(restorable, requireContext())
                // A file that cannot be read stays selected: it was not restored, and deleting it is the next step.
                viewModel.selectedIds -= restorable.map { it.id }.toSet()
                if (viewModel.selectedIds.isNotEmpty()) {
                    showToast(R.string.vault_restore_damaged_skipped, Toast.LENGTH_LONG)
                }
                adapter.notifyDataSetChanged()
                updateSelection()
                reloadWhileJobsRun()
            },
            onDelete = { confirmDelete(selectedEntries()) }
        )
        // An open lock tells "out of the vault" apart from the bin next to it.
        view.findViewById<MaterialButton>(R.id.restoreButton)
            .setIconResource(R.drawable.lock_open_icon_white_24dp)
        binding.lockedIcon.setTintedCircleIcon(R.drawable.lock_icon_white_24dp, R.color.home_vault)
        if (Settings.isNewDesign) dressLockedView()
        binding.unlockButton.setOnClickListener {
            if (isDeviceSecure) {
                authenticate()
            } else {
                startActivitySafe(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
            }
        }
        biometricPrompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) {
                    viewModel.unlock()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Backing out of the prompt needs no explanation.
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        showToast(errString)
                    }
                }
            }
        )
        var restoreDeleteDialog = savedInstanceState?.getBoolean(STATE_DELETE_DIALOG) == true
        viewModel.isUnlocked.observe(viewLifecycleOwner) { updateState() }
        viewModel.isLoading.observe(viewLifecycleOwner) {
            binding.swipeRefreshLayout.isRefreshing = it
            updateState()
        }
        viewModel.hasError.observe(viewLifecycleOwner) { updateState() }
        viewModel.items.observe(viewLifecycleOwner) {
            adapter.items = it
            updateState()
            updateSelection()
            if (restoreDeleteDialog) {
                restoreDeleteDialog = false
                confirmDelete(selectedEntries())
            }
        }
        viewModel.openedFile.observe(viewLifecycleOwner) {
            if (it != null) {
                viewModel.consumeOpenedFile()
                view(it.first, it.second)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DELETE_DIALOG, deleteDialog?.isShowing == true)
    }

    override fun onDestroyView() {
        deleteDialog?.dismiss()
        deleteDialog = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()

        viewModel.onStart()
        // The screen lock may have been set up in the settings meanwhile.
        updateState()
        viewModel.reload()
        if (viewModel.isUnlocked.value != true && !viewModel.hasPrompted && isDeviceSecure) {
            viewModel.hasPrompted = true
            authenticate()
        }
    }

    override fun onStop() {
        super.onStop()

        if (!requireActivity().isChangingConfigurations) {
            viewModel.onStop()
        }
    }

    private fun placeName(path: String): String = path.substringBeforeLast('/').let { folder ->
        val root = Environment.getExternalStorageDirectory().path
        if (folder == root && Settings.isNewDesign) getString(R.string.home_storage_internal) else folder.removePrefix("$root/")
    }

    private fun dressLockedView() {
        val context = requireContext()
        binding.unlockButton.keepWordsWhole()
        TextViewCompat.setTextAppearance(binding.lockedTitle, R.style.TextAppearance_Ordo_Display)
        TextViewCompat.setTextAppearance(
            binding.lockedMessage, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
        )
        binding.lockedMessage.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        TextViewCompat.setTextAppearance(
            binding.emptyView, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge
        )
    }

    private fun authenticate() {
        biometricPrompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.vault_prompt_title))
                .setAllowedAuthenticators(vaultAuthenticators())
                .build()
        )
    }

    private fun updateState() {
        val isUnlocked = viewModel.isUnlocked.value == true
        if (!isUnlocked) {
            deleteDialog?.dismiss()
            deleteDialog = null
        }
        if (wasUnlocked != null && wasUnlocked != isUnlocked) {
            TransitionManager.beginDelayedTransition(binding.contentLayout, MaterialFadeThrough())
        }
        wasUnlocked = isUnlocked
        binding.lockedView.isVisible = !isUnlocked
        binding.swipeRefreshLayout.isVisible = isUnlocked
        if (!isUnlocked) {
            val isSecure = isDeviceSecure
            binding.lockedTitle.setText(
                if (isSecure) R.string.vault_locked_title else R.string.vault_no_screen_lock_title
            )
            binding.lockedMessage.setText(
                if (isSecure) {
                    R.string.vault_locked_message
                } else {
                    R.string.vault_no_screen_lock_message
                }
            )
            binding.unlockButton.setText(
                if (isSecure) R.string.vault_unlock_action else R.string.vault_open_settings_action
            )
        }
        val isEmpty = adapter.items.isEmpty()
        noticeAdapter.isVisible = !isEmpty
        binding.emptyView.isVisible = isUnlocked && isEmpty && viewModel.isLoading.value != true
        binding.emptyView.setText(
            if (viewModel.isKeyLost.value == true) {
                R.string.vault_key_lost_message
            } else if (viewModel.hasError.value == true) {
                R.string.vault_error_message
            } else {
                R.string.vault_empty
            }
        )
        updateSelection()
    }

    @Deprecated("Deprecated in Java")
    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.vault, menu)
        // A closed lock beside open files says "locked"; the word says what a tap does.
        if (Settings.isNewDesign) menu.findItem(R.id.action_lock).icon = null
    }

    @Deprecated("Deprecated in Java")
    override fun onPrepareOptionsMenu(menu: Menu) {
        val isUnlocked = viewModel.isUnlocked.value == true
        val hasSelection = viewModel.selectedIds.isNotEmpty()
        menu.findItem(R.id.action_lock).isVisible = isUnlocked && !hasSelection
        menu.findItem(R.id.action_select_all).isVisible = adapter.items.isNotEmpty()
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                requireActivity().finish()
                true
            }
            R.id.action_lock -> {
                viewModel.lock()
                true
            }
            R.id.action_select_all -> {
                viewModel.selectedIds += adapter.items.map { it.id }
                adapter.notifyDataSetChanged()
                updateSelection()
                true
            }
            else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
        }

    private fun selectedEntries(): List<VaultEntry> =
        adapter.items.filter { it.id in viewModel.selectedIds }

    private fun confirmDelete(entries: List<VaultEntry>) {
        if (viewModel.isUnlocked.value != true || entries.isEmpty()) return
        deleteDialog = MaterialAlertDialogBuilder(requireContext())
            .setMessage(
                requireContext().getQuantityString(
                    R.plurals.trash_delete_message_format, entries.size, entries.size
                )
            )
            .setPositiveButton(R.string.trash_delete_permanently_action) { _, _ ->
                viewModel.delete(entries)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .apply { markDeletion() }
    }

    companion object {
        private const val STATE_DELETE_DIALOG = "delete_dialog"
    }

    // Restoring runs in FileJobService without a callback, so the list follows by polling.
    private fun reloadWhileJobsRun() {
        binding.recyclerView.postDelayed({
            if (view != null) {
                viewModel.reload()
                if (FileJobService.runningJobCount > 0) {
                    reloadWhileJobsRun()
                }
            }
        }, 800)
    }

    // The viewer reads through VaultProvider, decrypting in memory; no plaintext file is written.
    private fun view(uri: Uri, entry: VaultEntry) {
        val mimeType = MimeType.guessFromPath(entry.name)
        val intent = uri.createViewIntent(mimeType).apply {
            // Images and PDFs stay inside Ordo; other types need an app that can show them.
            if (mimeType.isImage) {
                setClass(requireContext(), ImageViewerActivity::class.java)
                ImageViewerActivity.putExtras(this, listOf(Paths.get(URI.create(uri.toString()))), 0)
            } else if (mimeType.isPdf) {
                setClass(requireContext(), PdfViewerActivity::class.java)
                FileListOrigin.stamp(this)
            } else if (mimeType.isTextEditorType()) {
                setClass(requireContext(), TextEditorInternalActivity::class.java)
            }
        }
        startActivitySafe(intent)
    }

    private fun toggleSelection(entry: VaultEntry, position: Int) {
        if (!viewModel.selectedIds.remove(entry.id)) {
            viewModel.selectedIds += entry.id
        }
        adapter.notifyItemChanged(position)
        updateSelection()
    }

    private fun updateSelection() {
        val count = viewModel.selectedIds.size
        requireActivity().title = if (count > 0) {
            getString(R.string.trash_selected_format, count)
        } else {
            getString(R.string.vault_title)
        }
        requireView().findViewById<View>(R.id.restoreDeleteBar)
            .showRestoreDeleteBar(count > 0, binding.recyclerView)
        // Nothing to bring back from files that cannot be read: restoring them would only end in an error.
        requireView().findViewById<View>(R.id.restoreButton).isEnabled = selectedEntries().any { it.isReadable }
        requireActivity().invalidateOptionsMenu()
    }

    private class NoticeAdapter : RecyclerView.Adapter<NoticeAdapter.ViewHolder>() {
        var isVisible = false
            set(value) {
                if (field != value) {
                    field = value
                    notifyDataSetChanged()
                }
            }

        override fun getItemCount(): Int = if (isVisible) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                VaultNoticeItemBinding.inflate(LayoutInflater.from(parent.context), parent, false).apply {
                    if (!Settings.isNewDesign) return@apply
                    // A quiet line on the ground: the files are what the page is about.
                    val margin = pageMargin(root.context)
                    root.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(margin, 0, margin, margin) }
                    root.setCardBackgroundColor(android.graphics.Color.TRANSPARENT)
                    root.dressTexts()
                    (root.getChildAt(0) as ViewGroup).setPadding(0, 0, 0, 0)
                }
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {}

        class ViewHolder(binding: VaultNoticeItemBinding) : RecyclerView.ViewHolder(binding.root)
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.ViewHolder>() {
        var items: List<VaultEntry> = emptyList()
            set(value) {
                field = value
                notifyDataSetChanged()
            }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                CheckableFileItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            ).apply {
                if (Settings.isNewDesign) binding.dressRow()
                // Unlike in the trash, a tap on the row opens the file; the box selects it.
                binding.checkBox.isClickable = true
                binding.checkBox.isFocusable = true
            }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val entry = items[position]
            val context = holder.binding.root.context
            // The file's kind while it can be read; a sign of its own, in the colour of an error, once it cannot.
            holder.binding.iconImage.setImageResource(
                if (entry.isReadable) MimeType.guessFromPath(entry.name).iconRes else R.drawable.error_icon_white_24dp
            )
            ImageViewCompat.setImageTintList(
                holder.binding.iconImage,
                ColorStateList.valueOf(
                    context.getColorByAttr(
                        if (entry.isReadable) {
                            androidx.appcompat.R.attr.colorControlNormal
                        } else {
                            androidx.appcompat.R.attr.colorError
                        }
                    )
                )
            )
            if (Settings.isNewDesign) {
                val tile = MimeType.guessFromPath(entry.name).icon.takeIf { entry.isReadable }
                if (tile != null) holder.binding.iconImage.bindFolderIcon(null, false, tile = tile)
            }
            val isUnreadable = !entry.isReadable
            holder.binding.nameText.text = if (isUnreadable) getString(R.string.vault_damaged_file_name) else entry.name
            val addedAt = DateUtils.formatDateTime(
                context, entry.addedAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE
            )
            val size = entry.size.asFileSize().formatHumanReadable(context)
            // Two lines are for a long path, cut at its start; what happened to a damaged file must be read whole.
            holder.binding.descriptionText.maxLines = if (Settings.isNewDesign) maxOf(4, rowLines(context)) else if (entry.damage != null) 4 else 2
            holder.binding.descriptionText.text = when (entry.damage) {
                VaultEntry.Damage.INFO -> getString(R.string.vault_item_recovered_description_format, addedAt, size)
                VaultEntry.Damage.CONTENT -> getString(R.string.vault_item_damaged_description_format, addedAt, size)
                null -> getString(
                    R.string.vault_item_description_format, addedAt, size,
                    // "Download/Urlaub" reads better than the full "/storage/emulated/0/…" path.
                    placeName(entry.originalPath)
                )
            }
            holder.binding.checkBox.isChecked = entry.id in viewModel.selectedIds
            holder.binding.checkBox.setOnClickListener {
                toggleSelection(entry, holder.bindingAdapterPosition)
            }
            holder.binding.root.setOnClickListener {
                if (viewModel.selectedIds.isEmpty() && MimeType.guessFromPath(entry.name).isVideo) {
                    // Streamed and decrypted in Ordo's player, never written out as plaintext.
                    val videos = items.filter { MimeType.guessFromPath(it.name).isVideo }
                    VaultVideos.play(requireContext(), videos, entry)
                    viewModel.onViewerStarted()
                } else if (viewModel.selectedIds.isEmpty() && !isUnreadable) {
                    viewModel.open(entry)
                } else {
                    // Also the only thing left for a file that cannot be read: select it to delete it.
                    toggleSelection(entry, holder.bindingAdapterPosition)
                }
            }
            holder.binding.root.setOnLongClickListener {
                toggleSelection(entry, holder.bindingAdapterPosition)
                true
            }
        }

        inner class ViewHolder(val binding: CheckableFileItemBinding) :
            RecyclerView.ViewHolder(binding.root)
    }
}

/**
 * Strong biometrics or the screen lock. androidx.biometric rejects BIOMETRIC_STRONG | DEVICE_CREDENTIAL on API 28-29,
 * so there the weak class stays: without it a phone with only a PIN could not open the vault at all.
 */
internal fun vaultAuthenticators(sdkInt: Int = Build.VERSION.SDK_INT): Int =
    if (sdkInt == Build.VERSION_CODES.P || sdkInt == Build.VERSION_CODES.Q) {
        BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    } else {
        BIOMETRIC_STRONG or DEVICE_CREDENTIAL
    }
