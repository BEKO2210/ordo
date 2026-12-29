/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.transition.TransitionManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.transition.MaterialFadeThrough
import java.io.File
import java.io.IOException
import java.text.NumberFormat
import java.time.LocalDate
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.createOpenDocumentTreeIntentCompat
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.RemovableKind
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.getRemovableKind
import me.zhanghai.android.files.compat.isPrimaryCompat
import me.zhanghai.android.files.compat.isRemovableCompat
import me.zhanghai.android.files.compat.stateCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.databinding.ArchivePasswordDialogBinding
import me.zhanghai.android.files.databinding.BackupFragmentBinding
import me.zhanghai.android.files.databinding.BackupItemBinding
import me.zhanghai.android.files.design.dressForm
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.dressTexts
import me.zhanghai.android.files.design.pageColumns
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.home.setOrbSign
import me.zhanghai.android.files.home.setTintedCircleIcon
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.takeCircleAway
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.StandardDirectory
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.fitBottomBarInsets
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getParcelableSafe
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.isMaterial3Theme
import me.zhanghai.android.files.util.setOnEditorConfirmActionListener
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultKeyLostException
import me.zhanghai.android.files.vault.vaultAuthenticators

class BackupFragment : Fragment() {
    private lateinit var binding: BackupFragmentBinding

    private lateinit var encryptSwitch: SwitchCompat

    private lateinit var biometricPrompt: BiometricPrompt

    private var items = emptyList<BackupItem>()
    private var isItemsLoaded = false
    private var reloadItemsOnResume = false
    private var loadItemsJob: Job? = null

    /** The file the picker made, kept until the list is loaded: after a rotation the result comes first. */
    private var pendingTarget: Uri? = null
    // One outstanding picker, from launch through the last storage probe. Null means no request.
    private var pickerIncludesVault: Boolean? = null
    private var cancelledRestoreJobId = -1
    private var cancelledBackupJobId = -1

    private var usbVolume: StorageVolume? = null
    private var sdVolume: StorageVolume? = null
    private var hasUsb = false
    private var usbPulse: ObjectAnimator? = null

    private var lastStatus: BackupStatus? = null

    private var restorePasswordDialog: AlertDialog? = null
    private var withoutVaultDialog: AlertDialog? = null

    private val addFolderLauncher = registerForActivityResult(
        FileListActivity.OpenDirectoryContract()
    ) { path ->
        when {
            path == null -> {}
            // The backup reads plain files; network and archive folders are out of its reach.
            !path.isLinuxPath -> showError(R.string.backup_add_folder_error)
            else -> {
                val folder = path.toString()
                Settings.BACKUP_EXTRA_FOLDERS.putValue(
                    Settings.BACKUP_EXTRA_FOLDERS.valueCompat + folder
                )
                setItemChecked(folder, true)
                loadItems()
            }
        }
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            pendingTarget = target
            startPendingBackup()
        } else {
            pickerIncludesVault = null
        }
    }

    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val source = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && source != null) {
            FileJobService.inspectBackup(source, null, requireContext())
        }
    }

    private val isDeviceSecure: Boolean
        get() = requireContext().getSystemService<KeyguardManager>()!!.isDeviceSecure

    private val isVaultChecked: Boolean
        get() = KEY_VAULT in checkedKeys()

    // Read from the field when it is needed, so it is never kept anywhere else.
    private val password: String?
        get() = if (encryptSwitch.isChecked) binding.passwordEdit.text.toString() else null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        setHasOptionsMenu(true)
        pendingTarget = savedInstanceState?.getParcelableSafe(STATE_PENDING_TARGET)
        pickerIncludesVault = savedInstanceState?.takeIf { it.containsKey(STATE_PICKER_VAULT) }
            ?.getBoolean(STATE_PICKER_VAULT)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putParcelable(STATE_PENDING_TARGET, pendingTarget)
        pickerIncludesVault?.let { outState.putBoolean(STATE_PICKER_VAULT, it) }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        BackupFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)

        binding.usbIcon.setTintedCircleIcon(R.drawable.usb_icon_white_24dp, R.color.home_backup)
        binding.restoreIcon.setTintedCircleIcon(
            R.drawable.restore_icon_white_24dp, R.color.home_backup
        )
        binding.restoreRow.setOnClickListener { pickBackup() }
        binding.otherIcon.setTintedCircleIcon(
            R.drawable.cloud_icon_white_24dp, R.color.home_documents
        )
        binding.encryptIcon.setTintedCircleIcon(R.drawable.lock_icon_white_24dp, R.color.home_vault)
        binding.usbRow.reportCheckedState(binding.usbRadio)
        binding.usbRow.setOnClickListener { selectTarget(Target.USB) }
        binding.sdIcon.setTintedCircleIcon(R.drawable.sd_card_icon_white_24dp, R.color.home_backup)
        binding.sdRow.reportCheckedState(binding.sdRadio)
        binding.sdRow.setOnClickListener { selectTarget(Target.SD) }
        binding.otherRow.reportCheckedState(binding.otherRadio)
        binding.otherRow.setOnClickListener { selectTarget(Target.OTHER) }

        layoutInflater.inflate(
            if (activity.isMaterial3Theme) {
                R.layout.switch_preference_compat_widget_material3
            } else {
                R.layout.switch_preference_compat_widget
            },
            binding.switchFrame
        )
        encryptSwitch = binding.switchFrame.findViewById(R.id.switchWidget)
        binding.encryptRow.reportCheckedState(encryptSwitch)
        binding.encryptRow.setOnClickListener {
            encryptSwitch.toggle()
            updateProtection()
        }
        binding.passwordEdit.doAfterTextChanged { binding.passwordLayout.error = null }
        binding.passwordRepeatEdit.doAfterTextChanged { binding.passwordRepeatLayout.error = null }
        for (edit in arrayOf(binding.passwordEdit, binding.passwordRepeatEdit)) {
            edit.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    revealFocusedField()
                }
            }
        }

        binding.startBar.fitBottomBarInsets()
        if (Settings.isNewDesign) dressPageParts()
        binding.startBar.addOnLayoutChangeListener { bar, _, top, _, bottom, _, _, _, _ ->
            // CoordinatorScrollingFrameLayout already pads the form for what is in bar's padding.
            val room = bottom - top - bar.paddingBottom
            // Not inside the layout pass: the form would keep the height it was measured with before.
            bar.post {
                if (binding.formContent.paddingBottom != room) binding.formContent.updatePadding(bottom = room)
                revealFocusedField()
            }
        }
        binding.startButton.setOnClickListener { start() }
        biometricPrompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) {
                    // Read from the status, so the answer still finds its restore after a rotation.
                    val preview = BackupStatusLiveData.value as? BackupStatus.RestorePreview
                    if (preview != null) startRestore(preview, true) else pickTarget(includeVault = true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Backing out of the prompt needs no explanation.
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                        showToast(errString)
                    }
                    // A prompt the system closed (the app went to the background) is no answer: the preview stays.
                    // Back must not start a restore; restore without vault is an explicit second choice.
                    val preview = BackupStatusLiveData.value as? BackupStatus.RestorePreview
                    if (view != null) binding.statusButton.isEnabled = true
                    if (preview != null && errorCode != BiometricPrompt.ERROR_CANCELED) {
                        offerRestoreWithoutVault()
                    }
                }
            }
        )

        reloadItemsOnResume = false
        loadItems()
        viewLifecycleOwner.lifecycleScope.launch {
            // There is no broadcast for "a drive is plugged in but not mounted yet".
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    while (true) {
                        updateUsb()
                        delay(USB_POLL_INTERVAL_MILLIS)
                    }
                } finally {
                    // Home leaves STARTED but keeps the view: stop the pulse so API 24–32 do not keep vsync.
                    usbPulse?.cancel()
                    usbPulse = null
                    binding.usbIcon.alpha = 1f
                }
            }
        }
        BackupStatusLiveData.observe(viewLifecycleOwner) { updateStatus(it) }
    }

    private fun dressPageParts() {
        val context = requireContext()
        // The button floats: a soft fade behind it instead of a bar with an edge.
        val ground = context.getColorByAttr(android.R.attr.colorBackground)
        binding.startBar.getChildAt(0).isVisible = false
        binding.startBar.elevation = 0f
        val fade = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(ColorUtils.setAlphaComponent(ground, 0), ground)
        )
        val height = context.dpToDimensionPixelSize(21)
        binding.startBar.background = LayerDrawable(arrayOf(fade, ColorDrawable(ground))).apply {
            setLayerHeight(0, height)
            setLayerGravity(0, Gravity.TOP)
            setLayerInset(1, 0, height, 0, 0)
        }
        // It opens the list of files.
        binding.restoreRow.addView(ImageView(context).apply {
            setImageResource(R.drawable.arrow_end_icon_white_24dp)
            imageTintList = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        }, LinearLayout.LayoutParams(context.dpToDimensionPixelSize(21), context.dpToDimensionPixelSize(21)).apply {
            marginStart = context.dpToDimensionPixelSize(13)
        })
        binding.restoreIcon.setImageResource(R.drawable.archive_icon_white_24dp)
        val inColumns = pageColumns(context) > 1
        // Beside each other: first where, what and how, then the way back; the button below what it needs to know.
        if (inColumns) binding.formContent.run {
            val restore = listOf(getChildAt(0), getChildAt(1))
            restore.forEach(::removeView)
            restore.forEach(::addView)
        }
        // The long list has a column of its own.
        binding.formContent.dressForm { section -> if (section == 1) 1 else 0 }
        val margin = pageMargin(context)
        binding.startButton.updateLayoutParams<LinearLayout.LayoutParams> {
            // On a tablet a button, not a bar across the whole page.
            if (resources.configuration.screenWidthDp >= 600) {
                width = if (inColumns) resources.displayMetrics.widthPixels / 2 - 2 * margin else context.dpToDimensionPixelSize(440)
                gravity = if (inColumns) Gravity.START else Gravity.CENTER_HORIZONTAL
                binding.startButton.textSize = 18f
            }
            setMargins(margin, context.dpToDimensionPixelSize(21), margin, context.dpToDimensionPixelSize(8))
        }
        TextViewCompat.setTextAppearance(binding.statusTitle, R.style.TextAppearance_Ordo_Display)
        for (text in listOf(binding.statusMessage, binding.statusDetail)) {
            TextViewCompat.setTextAppearance(text, R.style.TextAppearance_Ordo_Page_Row)
            text.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)

        updateProtection()
    }

    override fun onResume() {
        super.onResume()
        if (reloadItemsOnResume) {
            reloadItemsOnResume = false
            loadItems()
        }
    }

    override fun onPause() {
        reloadItemsOnResume = true
        isItemsLoaded = false
        loadItemsJob?.cancel()
        loadItemsJob = null
        super.onPause()
    }

    override fun onDestroyView() {
        usbPulse?.cancel()
        usbPulse = null
        restorePasswordDialog?.setOnDismissListener(null)
        restorePasswordDialog?.dismiss()
        restorePasswordDialog = null
        withoutVaultDialog?.dismiss()
        withoutVaultDialog = null

        super.onDestroyView()
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            android.R.id.home -> {
                requireActivity().finish()
                true
            }
            else -> @Suppress("DEPRECATION") super.onOptionsItemSelected(item)
        }

    // The form keeps its size when the keyboard opens, so it does not follow the focus by itself.
    private fun revealFocusedField() {
        val focused = binding.formContent.findFocus() ?: return
        val bar = binding.startBar
        bar.post {
            val location = IntArray(2)
            focused.getLocationInWindow(location)
            val focusedBottom = location[1] + focused.height
            bar.getLocationInWindow(location)
            val overlap = focusedBottom - location[1]
            if (overlap > 0) {
                binding.formView.smoothScrollBy(
                    0, overlap + bar.context.dpToDimensionPixelSize(16)
                )
            }
        }
    }

    private enum class Target { USB, SD, OTHER }

    private fun selectTarget(target: Target) {
        binding.usbRadio.isChecked = target == Target.USB
        binding.sdRadio.isChecked = target == Target.SD
        binding.otherRadio.isChecked = target == Target.OTHER
        showError(null)
        viewLifecycleOwner.lifecycleScope.launch { updateUsb() }
    }

    private fun updateSd(freeSpace: Long) {
        val context = requireContext()
        val volume = sdVolume
        binding.sdRow.isVisible = volume != null
        if (volume == null) {
            // The card went away while it was chosen: back to the first choice.
            if (binding.sdRadio.isChecked) selectTarget(Target.USB)
            return
        }
        binding.sdTitle.text = volume.getDescriptionCompat(context)
        binding.sdSummary.text = getString(
            R.string.backup_target_sd_summary_format, freeSpace.asFileSize().formatHumanReadable(context)
        )
    }

    private class UsbScan(
        val usb: StorageVolume?, val sd: StorageVolume?, val massStorage: Boolean, val usbFree: Long, val sdFree: Long
    )

    // Binder calls and statfs can stall for seconds while a drive mounts: not on the main thread.
    private suspend fun updateUsb() {
        val context = requireContext()
        applyUsb(withContext(Dispatchers.IO) { scanUsb(context) })
    }

    /** Blocking (Binder calls, statfs); the poll runs it on an I/O thread. */
    private fun scanUsb(context: Context): UsbScan {
        val removable = context.getSystemService<StorageManager>()!!.storageVolumesCompat.filter {
            it.isRemovableCompat && !it.isPrimaryCompat &&
                it.stateCompat == Environment.MEDIA_MOUNTED
        }
        // A drive Android cannot read yet (or at all) still shows up as a USB device.
        val massStorage = context.getSystemService<UsbManager>()?.deviceList?.values.orEmpty().any { device ->
            (0 until device.interfaceCount).any {
                device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
            }
        }
        val split = splitRemovable(removable.map { it.getRemovableKind(context) }, massStorage)
        val usb = split.usb?.let { removable[it] }
        val sd = split.sd?.let { removable[it] }
        return UsbScan(
            usb, sd, massStorage, usb?.directoryCompat?.usableSpace ?: 0, sd?.directoryCompat?.usableSpace ?: 0
        )
    }

    private fun applyUsb(scan: UsbScan) {
        val context = requireContext()
        val volume = scan.usb
        usbVolume = volume
        sdVolume = scan.sd
        updateSd(scan.sdFree)
        val hadUsb = hasUsb
        hasUsb = volume != null || scan.massStorage
        if (hasUsb && !hadUsb) {
            showError(null)
        }
        binding.usbTitle.text = volume?.getDescriptionCompat(context)
            ?: getString(R.string.backup_target_usb)
        val freeSpace = scan.usbFree
        binding.usbSummary.text = when {
            !hasUsb -> getString(R.string.backup_target_usb_waiting)
            freeSpace > 0 -> getString(
                R.string.backup_target_usb_connected_format,
                freeSpace.asFileSize().formatHumanReadable(context)
            )
            else -> getString(R.string.backup_target_usb_connected)
        }
        val isWaiting = !hasUsb && binding.usbRadio.isChecked &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
        if (isWaiting && usbPulse == null &&
            viewLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            usbPulse = ObjectAnimator.ofFloat(binding.usbIcon, View.ALPHA, 1f, 0.35f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                start()
            }
        } else if (!isWaiting && usbPulse != null) {
            usbPulse!!.cancel()
            usbPulse = null
            binding.usbIcon.alpha = 1f
        }
    }

    private fun loadItems() {
        isItemsLoaded = false
        binding.startButton.isEnabled = false
        val context = requireContext()
        val standardDirectories = StandardDirectoriesLiveData.valueCompat
        val extraFolders = Settings.BACKUP_EXTRA_FOLDERS.valueCompat
        loadItemsJob?.cancel()
        loadItemsJob = viewLifecycleOwner.lifecycleScope.launch {
            items = withContext(Dispatchers.IO) {
                loadBackupItems(context, standardDirectories, extraFolders)
            }
            bindItems()
            isItemsLoaded = true
            binding.startButton.isEnabled = true
            startPendingBackup()
        }
    }

    // The form may have been restored meanwhile, so it is checked again once the list is back.
    private fun startPendingBackup() {
        val target = pendingTarget ?: return
        if (!isItemsLoaded) {
            return
        }
        viewLifecycleOwner.lifecycleScope.launch {
            updateUsb()
            // Kept until now, so a screen recreated meanwhile still saves it; a second start for it ends here.
            if (pendingTarget != target) {
                return@launch
            }
            pendingTarget = null
            val includeVault = pickerIncludesVault
            pickerIncludesVault = null
            val keys = checkedKeys()
            val changed = includeVault != (KEY_VAULT in keys) ||
                (includeVault == true && (!isDeviceSecure || password == null))
            if (changed) showError(R.string.backup_failed_title)
            if (!changed && BackupStatusLiveData.value !is BackupStatus.Running && validate()) {
                FileJobService.backup(
                    keys.filter { it != KEY_VAULT }.map { Paths.get(it) }, includeVault == true,
                    target, password, requireContext()
                )
            } else {
                lifecycleScope.launch(Dispatchers.IO) { deleteDocumentIfEmpty(target) }
            }
        }
    }

    private fun bindItems() {
        val excluded = Settings.BACKUP_EXCLUDED.valueCompat
        binding.itemList.removeAllViews()
        for (item in items) {
            val itemBinding = BackupItemBinding.inflate(layoutInflater, binding.itemList, true)
            itemBinding.iconImage.setTintedCircleIcon(item.iconRes, item.colorRes)
            if (item.iconRes == R.drawable.directory_icon_white_24dp || Settings.isNewDesign && item.key.startsWith("/")) {
                itemBinding.iconImage.bindFolderIcon(Paths.get(item.key), themeTint = itemBinding.iconImage.imageTintList)
                itemBinding.iconImage.takeCircleAway()
            }
            itemBinding.titleText.text = item.title
            itemBinding.summaryText.text = item.summary
            itemBinding.summaryText.isVisible = item.summary != null
            // A path is cut in the middle; the sentence that the vault cannot be read is not.
            itemBinding.summaryText.setSingleLine(item.key != KEY_VAULT)
            itemBinding.checkBox.isChecked = item.key !in excluded
            itemBinding.root.reportCheckedState(itemBinding.checkBox)
            itemBinding.removeButton.isVisible = item.removable
            if (item.removable) {
                itemBinding.removeButton.contentDescription = getString(R.string.backup_remove_folder_format, item.title)
                itemBinding.removeButton.setOnClickListener { removeFolder(item.key) }
            }
            itemBinding.root.setOnClickListener {
                itemBinding.checkBox.toggle()
                setItemChecked(item.key, itemBinding.checkBox.isChecked)
                showError(null)
                updateProtection()
            }
        }
        val addBinding = BackupItemBinding.inflate(layoutInflater, binding.itemList, true)
        addBinding.iconImage.setTintedCircleIcon(
            R.drawable.add_icon_white_24dp, R.color.home_backup
        )
        addBinding.titleText.setText(R.string.backup_add_folder)
        addBinding.summaryText.isVisible = false
        addBinding.checkBox.isVisible = false
        addBinding.root.setOnClickListener {
            addFolderLauncher.launch(Paths.get(Environment.getExternalStorageDirectory().path))
        }
        if (Settings.isNewDesign) (binding.itemList.parent as ViewGroup).dressTexts()
        updateProtection()
    }

    // A folder the user added comes off the list; its files stay where they are. Undo puts it back as it was.
    private fun removeFolder(path: String) {
        val wasExcluded = path in Settings.BACKUP_EXCLUDED.valueCompat
        Settings.BACKUP_EXTRA_FOLDERS.putValue(Settings.BACKUP_EXTRA_FOLDERS.valueCompat - path)
        Settings.BACKUP_EXCLUDED.putValue(Settings.BACKUP_EXCLUDED.valueCompat - path)
        loadItems()
        Snackbar.make(binding.root, R.string.backup_folder_removed, Snackbar.LENGTH_LONG)
            .setAnchorView(binding.startBar)   // above "back up now", not behind it
            .setAction(R.string.backup_folder_removed_undo) {
                Settings.BACKUP_EXTRA_FOLDERS.putValue(Settings.BACKUP_EXTRA_FOLDERS.valueCompat + path)
                if (wasExcluded) Settings.BACKUP_EXCLUDED.putValue(Settings.BACKUP_EXCLUDED.valueCompat + path)
                loadItems()
            }
            .show()
    }

    private fun checkedKeys(): List<String> {
        val excluded = Settings.BACKUP_EXCLUDED.valueCompat
        return items.map { it.key }.filter { it !in excluded }
    }

    private fun setItemChecked(key: String, checked: Boolean) {
        val excluded = Settings.BACKUP_EXCLUDED.valueCompat
        Settings.BACKUP_EXCLUDED.putValue(if (checked) excluded - key else excluded + key)
    }

    private fun updateProtection() {
        // Vault files never leave the device unencrypted.
        val isVaultChecked = isVaultChecked
        if (isVaultChecked) {
            encryptSwitch.isChecked = true
        }
        binding.encryptRow.isEnabled = !isVaultChecked
        encryptSwitch.isEnabled = !isVaultChecked
        binding.encryptSummary.setText(
            if (isVaultChecked) {
                R.string.backup_encrypt_vault_summary
            } else {
                R.string.backup_encrypt_summary
            }
        )
        if (binding.passwordFields.isVisible != encryptSwitch.isChecked) {
            TransitionManager.beginDelayedTransition(binding.formContent)
            binding.passwordFields.isVisible = encryptSwitch.isChecked
        }
    }

    private fun showError(textRes: Int?) {
        binding.errorText.isVisible = textRes != null
        if (textRes != null) {
            binding.errorText.setText(textRes)
        }
    }

    private fun validate(): Boolean {
        val error = when {
            binding.usbRadio.isChecked && !hasUsb -> R.string.backup_target_usb_missing_error
            items.any { it.key !in Settings.BACKUP_EXCLUDED.valueCompat && !it.available } ->
                R.string.backup_folder_unavailable_error
            checkedKeys().isEmpty() -> R.string.backup_content_empty_error
            else -> null
        }
        showError(error)
        if (error != null) {
            return false
        }
        val password = password ?: return true
        val isVaultChecked = isVaultChecked
        val isShort = password.length <
            if (isVaultChecked) PASSWORD_VAULT_MIN_LENGTH else PASSWORD_MIN_LENGTH
        val isMismatch = !isShort && password != binding.passwordRepeatEdit.text.toString()
        binding.passwordLayout.error =
            when {
                !isShort -> null
                isVaultChecked -> getString(R.string.backup_password_short_vault_error)
                else -> getString(R.string.backup_password_short_error)
            }
        binding.passwordRepeatLayout.error =
            if (isMismatch) getString(R.string.backup_password_mismatch_error) else null
        when {
            isShort -> binding.passwordEdit.requestFocus()
            isMismatch -> binding.passwordRepeatEdit.requestFocus()
        }
        return !isShort && !isMismatch
    }

    private fun start() {
        if (pickerIncludesVault != null || !validate()) {
            return
        }
        if (!isVaultChecked) {
            pickTarget(includeVault = false)
        } else if (isDeviceSecure) {
            biometricPrompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(getString(R.string.backup_vault_prompt_title))
                    .setAllowedAuthenticators(vaultAuthenticators())
                    .build()
            )
        } else {
            showError(R.string.vault_no_screen_lock_title)
        }
    }

    // The system file picker is the one way to write to USB drives and cloud apps alike.
    private fun pickTarget(includeVault: Boolean) {
        if (pickerIncludesVault != null) return
        pickerIncludesVault = includeVault
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip")
            .putExtra(
                Intent.EXTRA_TITLE,
                getString(R.string.backup_file_name_format, LocalDate.now().toString()) + ".zip"
            )
        val volume = if (binding.sdRadio.isChecked) sdVolume else usbVolume
        if ((binding.usbRadio.isChecked || binding.sdRadio.isChecked) && volume != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Opens the picker right on the drive.
            @Suppress("DEPRECATION")
            intent.putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                volume.createOpenDocumentTreeIntentCompat()
                    .getParcelableExtra<Uri>(DocumentsContract.EXTRA_INITIAL_URI)
            )
        }
        try {
            createDocumentLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            pickerIncludesVault = null
            showToast(R.string.activity_not_found)
        }
    }

    private fun pickBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/zip")
        try {
            openBackupLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            showToast(R.string.activity_not_found)
        }
    }

    private fun showRestorePasswordDialog(source: Uri) {
        if (restorePasswordDialog?.isShowing == true) {
            return
        }
        val passwordBinding = ArchivePasswordDialogBinding.inflate(layoutInflater)
        passwordBinding.passwordEdit.doAfterTextChanged {
            passwordBinding.passwordLayout.error = null
        }
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.restore_password_title)
            .setMessage(R.string.restore_password_message)
            .setView(passwordBinding.root)
            .setPositiveButton(R.string.restore_password_action, null)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                if ((BackupStatusLiveData.value as? BackupStatus.RestoreNeedsPassword)?.source ==
                    source) {
                    BackupStatusLiveData.value = BackupStatus.Idle
                }
            }
            .create()
        restorePasswordDialog = dialog
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnCancelListener {
            if ((BackupStatusLiveData.value as? BackupStatus.RestoreNeedsPassword)?.source ==
                source) {
                BackupStatusLiveData.value = BackupStatus.Idle
            }
        }
        dialog.setOnDismissListener {
            if (restorePasswordDialog === dialog) {
                restorePasswordDialog = null
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val password = passwordBinding.passwordEdit.text.toString()
                if (password.isEmpty()) {
                    passwordBinding.passwordLayout.error =
                        getString(R.string.restore_password_empty_error)
                    return@setOnClickListener
                }
                FileJobService.inspectBackup(source, password, requireContext())
                dialog.dismiss()
            }
            // The keyboard's Done key checks too: a floating keyboard can cover the button.
            passwordBinding.passwordEdit.setOnEditorConfirmActionListener {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            passwordBinding.passwordEdit.requestFocus()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        // The dialog has its own window; the activity's FLAG_SECURE does not cover it.
        if (!BuildConfig.DEBUG) {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialog.show()
    }

    /** After the unlock prompt was left or failed: only an explicit yes restores without vault files. */
    private fun offerRestoreWithoutVault() {
        if (!isAdded || withoutVaultDialog?.isShowing == true) return
        withoutVaultDialog = MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.restore_without_vault_message)
            .setPositiveButton(R.string.restore_without_vault_action) { _, _ ->
                val current = BackupStatusLiveData.value as? BackupStatus.RestorePreview
                if (current != null) startRestore(current, false)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateStatus(status: BackupStatus) {
        val lastStatus = lastStatus
        val isChanged = lastStatus != null && lastStatus::class != status::class
        if (isChanged) {
            // A status that lasts less than the fade (a restore that fails or finishes at once) would lose its button:
            // the fade still running for the status before hides again, at its end, what it was fading out.
            TransitionManager.endTransitions(binding.contentLayout)
            TransitionManager.beginDelayedTransition(
                binding.contentLayout,
                // The transition would put the icon's scale back to where its own animation starts.
                MaterialFadeThrough().excludeTarget(binding.statusIcon, true)
            )
        }
        this.lastStatus = status
        val isIdle = status is BackupStatus.Idle
        if (!isIdle) {
            // The top bar lifts with the form's scroll position, also while the form is hidden.
            binding.formView.scrollTo(0, 0)
        }
        binding.formView.isVisible = isIdle
        binding.startBar.isVisible = isIdle
        binding.statusView.isVisible = !isIdle
        binding.progress.isVisible = false
        binding.percentText.isVisible = false
        binding.statusIcon.isVisible = true
        binding.cancelButton.isVisible = false
        binding.cancelButton.isEnabled = true
        binding.statusButton.isVisible = false
        binding.statusButton.isEnabled = true
        binding.statusMessage.text = null
        binding.statusDetail.text = null
        val context = requireContext()
        when (status) {
            is BackupStatus.Idle -> {}
            is BackupStatus.Running -> {
                showProgress(status.progress.takeIf { it >= 0 })
                binding.statusTitle.setText(R.string.backup_running_title)
                binding.statusMessage.maxLines = 1
                binding.statusMessage.text =
                    status.fileName ?: getString(R.string.backup_counting)
                binding.statusDetail.setText(R.string.backup_running_notice)
                binding.cancelButton.isVisible = true
                binding.cancelButton.setText(R.string.backup_cancel_action)
                binding.cancelButton.isEnabled = status.jobId != cancelledBackupJobId
                binding.cancelButton.setOnClickListener {
                    // The job posts Idle or Failed once it has stopped writing. Posting Idle
                    // early would let the next backup start while the cancelled one can still
                    // report Done.
                    cancelledBackupJobId = status.jobId
                    it.isEnabled = false
                    FileJobService.cancelJob(status.jobId)
                }
            }
            is BackupStatus.Done -> {
                binding.statusIcon.setTintedCircleIcon(
                    R.drawable.check_icon_control_normal_24dp, R.color.home_downloads
                )
                if (isChanged) {
                    binding.statusIcon.scaleX = 0.6f
                    binding.statusIcon.scaleY = 0.6f
                    binding.statusIcon.animate().scaleX(1f).scaleY(1f).setDuration(350)
                        .setInterpolator(OvershootInterpolator()).start()
                }
                binding.statusTitle.setText(R.string.backup_done_toast)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.text = context.getQuantityString(
                    R.plurals.backup_done_message_format, status.fileCount, status.fileCount,
                    status.size.asFileSize().formatHumanReadable(context)
                )
                binding.statusDetail.text = if (status.skipped.isNotEmpty()) {
                    skippedFilesText(context, status.skipped)
                } else {
                    getString(R.string.backup_done_restore_hint)
                }
                binding.statusButton.isVisible = true
                binding.statusButton.setText(R.string.backup_done_action)
                binding.statusButton.setOnClickListener {
                    BackupStatusLiveData.value = BackupStatus.Idle
                    requireActivity().finish()
                }
            }
            is BackupStatus.Failed -> {
                binding.statusIcon.setTintedCircleIcon(
                    R.drawable.error_icon_white_24dp, R.color.home_trash
                )
                // Grey says nothing went wrong.
                if (Settings.isNewDesign) binding.statusIcon.setOrbSign(R.drawable.error_icon_white_24dp, R.color.home_videos)
                binding.statusTitle.setText(R.string.backup_failed_title)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.text = status.message ?: getString(
                    when {
                        status.detail == null -> R.string.backup_failed_empty
                        status.isLarge -> R.string.backup_failed_large
                        else -> R.string.backup_failed_message
                    }
                )
                binding.statusDetail.text = status.detail
                binding.statusButton.isVisible = true
                binding.statusButton.setText(R.string.backup_retry_action)
                binding.statusButton.setOnClickListener {
                    BackupStatusLiveData.value = BackupStatus.Idle
                }
            }
            is BackupStatus.RestoreChecking -> {
                showProgress(null)
                binding.statusTitle.setText(R.string.restore_checking_title)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.setText(R.string.restore_checking_message)
                binding.cancelButton.isVisible = true
                binding.cancelButton.setText(R.string.restore_cancel_action)
                binding.cancelButton.isEnabled = status.jobId != cancelledRestoreJobId
                binding.cancelButton.setOnClickListener {
                    cancelledRestoreJobId = status.jobId
                    it.isEnabled = false
                    FileJobService.cancelJob(status.jobId)
                }
            }
            is BackupStatus.RestoreNeedsPassword -> {
                binding.statusIcon.setTintedCircleIcon(
                    R.drawable.lock_icon_white_24dp, R.color.home_vault
                )
                binding.statusTitle.setText(R.string.restore_password_title)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.setText(R.string.restore_password_message)
                showRestorePasswordDialog(status.source)
            }
            is BackupStatus.RestorePreview -> {
                binding.statusIcon.setTintedCircleIcon(
                    R.drawable.restore_icon_white_24dp, R.color.home_backup
                )
                binding.statusTitle.setText(R.string.restore_preview_title)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.text = context.getQuantityString(
                    R.plurals.restore_preview_files_format, status.fileCount, status.fileCount,
                    status.size.asFileSize().formatHumanReadable(context)
                )
                val details = mutableListOf(
                    getString(
                        R.string.restore_preview_destination_format,
                        Environment.getExternalStorageDirectory().path
                    ),
                    getString(R.string.restore_conflict_rule)
                )
                if (status.vaultFileCount > 0) {
                    details += context.getQuantityString(
                        R.plurals.restore_vault_preview_format, status.vaultFileCount, status.vaultFileCount
                    )
                }
                binding.statusDetail.text = details.joinToString("\n\n")
                binding.cancelButton.isVisible = true
                binding.cancelButton.setText(R.string.restore_choose_another_action)
                binding.cancelButton.setOnClickListener {
                    BackupStatusLiveData.value = BackupStatus.Idle
                    pickBackup()
                }
                binding.statusButton.isVisible = true
                binding.statusButton.setText(R.string.restore_confirm_action)
                binding.statusButton.setOnClickListener {
                    // A second tap before RestoreRunning arrives must not start another job.
                    it.isEnabled = false
                    // Vault files go back into the vault, so the vault is unlocked first, as for a backup of it.
                    if (status.vaultFileCount > 0 && isDeviceSecure) {
                        biometricPrompt.authenticate(
                            BiometricPrompt.PromptInfo.Builder()
                                .setTitle(getString(R.string.restore_vault_prompt_title))
                                .setAllowedAuthenticators(vaultAuthenticators())
                                .build()
                        )
                    } else {
                        startRestore(status, false)
                    }
                }
            }
            is BackupStatus.RestoreRunning -> {
                showProgress(status.progress)
                binding.statusTitle.setText(R.string.restore_running_title)
                binding.statusMessage.maxLines = 1
                binding.statusMessage.text =
                    status.fileName ?: getString(R.string.backup_counting)
                binding.statusDetail.setText(R.string.restore_running_notice)
                binding.cancelButton.isVisible = true
                binding.cancelButton.setText(R.string.restore_cancel_action)
                // Progress keeps coming until the cancelled job has stopped: the button stays off meanwhile.
                binding.cancelButton.isEnabled = status.jobId != cancelledRestoreJobId
                binding.cancelButton.setOnClickListener {
                    // The job posts RestoreFailed with the counts once it has stopped writing;
                    // until then no second restore can start.
                    cancelledRestoreJobId = status.jobId
                    it.isEnabled = false
                    FileJobService.cancelJob(status.jobId)
                }
            }
            is BackupStatus.RestoreDone -> {
                if (status.failed == 0) {
                    binding.statusIcon.setTintedCircleIcon(
                        R.drawable.check_icon_control_normal_24dp, R.color.home_downloads
                    )
                    animateDoneIcon(isChanged)
                } else {
                    binding.statusIcon.setTintedCircleIcon(
                        R.drawable.error_icon_white_24dp, R.color.home_trash
                    )
                }
                binding.statusTitle.setText(
                    if (status.failed == 0) {
                        R.string.restore_done_title
                    } else {
                        R.string.restore_done_with_problems_title
                    }
                )
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.text = getString(
                    R.string.restore_counts_format, status.restored, status.skipped, status.failed
                )
                val details = mutableListOf<String>()
                if (status.skipped > 0) {
                    details += getString(R.string.restore_done_detail)
                }
                if (status.failed > 0) {
                    details += getString(R.string.restore_done_failed_detail)
                }
                if (status.vaultRestored > 0) {
                    details += context.getQuantityString(
                        R.plurals.restore_vault_done_format, status.vaultRestored, status.vaultRestored
                    )
                }
                vaultNotice(status.vaultSkipped)?.let { details += it }
                binding.statusDetail.text = details.joinToString("\n\n")
                binding.statusButton.isVisible = true
                binding.statusButton.setText(R.string.backup_done_action)
                binding.statusButton.setOnClickListener {
                    BackupStatusLiveData.value = BackupStatus.Idle
                }
            }
            is BackupStatus.RestoreFailed -> {
                binding.statusIcon.setTintedCircleIcon(
                    R.drawable.error_icon_white_24dp, R.color.home_trash
                )
                binding.statusTitle.setText(R.string.restore_failed_title)
                binding.statusMessage.maxLines = Int.MAX_VALUE
                binding.statusMessage.text = status.message
                val details = mutableListOf(
                    getString(
                        R.string.restore_counts_format, status.restored, status.skipped, status.failed
                    )
                )
                vaultNotice(status.vaultSkipped)?.let { details += it }
                binding.statusDetail.text = details.joinToString("\n\n")
                binding.statusButton.isVisible = true
                binding.statusButton.setText(
                    if (status.passwordRequired && status.source != null) {
                        R.string.restore_retry_password_action
                    } else {
                        R.string.restore_choose_another_action
                    }
                )
                binding.statusButton.setOnClickListener {
                    if (status.passwordRequired && status.source != null) {
                        BackupStatusLiveData.value =
                            BackupStatus.RestoreNeedsPassword(status.source)
                    } else {
                        BackupStatusLiveData.value = BackupStatus.Idle
                        pickBackup()
                    }
                }
            }
        }
        binding.statusDetail.isVisible = !binding.statusDetail.text.isNullOrEmpty()
    }

    private fun showProgress(progress: Int?) {
        // The indicator refuses to change mode while it is visible.
        binding.progress.isVisible = false
        binding.progress.isIndeterminate = progress == null
        if (progress == null) {
            binding.percentText.text = null
        } else {
            binding.progress.setProgressCompat(progress, true)
            binding.percentText.text =
                NumberFormat.getPercentInstance().format(progress / 100.0)
            binding.percentText.isVisible = true
        }
        binding.statusIcon.isVisible = false
        binding.progress.isVisible = true
    }

    private fun animateDoneIcon(animate: Boolean) {
        if (!animate) {
            return
        }
        binding.statusIcon.scaleX = 0.6f
        binding.statusIcon.scaleY = 0.6f
        binding.statusIcon.animate().scaleX(1f).scaleY(1f).setDuration(350)
            .setInterpolator(OvershootInterpolator()).start()
    }

    private fun startRestore(preview: BackupStatus.RestorePreview, restoreVault: Boolean) {
        // Still the preview: a second call after RestoreRunning was posted must not start another job.
        if (BackupStatusLiveData.value !is BackupStatus.RestorePreview) return
        FileJobService.restoreBackup(
            preview.source, preview.password, preview.fileCount, preview.size, preview.vaultFileCount,
            restoreVault, requireContext()
        )
    }

    private fun vaultNotice(count: Int): String? =
        count.takeIf { it > 0 }?.let {
            requireContext().getQuantityString(
                R.plurals.restore_vault_not_supported_format, it, it
            )
        }

    companion object {
        private const val KEY_VAULT = "vault"

        private const val STATE_PICKER_VAULT = "pickerVault"
        private const val STATE_PENDING_TARGET = "pendingTarget"

        private const val PASSWORD_MIN_LENGTH = 8
        // The ZIP format derives its key cheaply, so guessing the vault's password offline must take longer.
        private const val PASSWORD_VAULT_MIN_LENGTH = 12

        private const val USB_POLL_INTERVAL_MILLIS = 1500L
        private const val ANDROID_MEDIA_PATH = "Android/media"

        class RemovableSplit(val usb: Int?, val sd: Int?)

        /**
         * Which mounted removable volume is the USB drive and which the SD card, by their kind. One of unknown kind
         * counts as USB only while a USB drive is plugged in.
         */
        internal fun splitRemovable(kinds: List<RemovableKind?>, massStorage: Boolean): RemovableSplit {
            var usb = kinds.indexOf(RemovableKind.USB).takeIf { it >= 0 }
            var sd = kinds.indices.firstOrNull { it != usb && kinds[it] == RemovableKind.SD }
            if (usb == null && massStorage) usb = kinds.indices.firstOrNull { it != sd }
            if (sd == null) sd = kinds.indices.firstOrNull { it != usb }
            return RemovableSplit(usb, sd)
        }

        private fun loadBackupItems(
            context: Context,
            standardDirectories: List<StandardDirectory>,
            extraFolders: Set<String>
        ): List<BackupItem> {
            val items = mutableListOf<BackupItem>()
            val vaultSummary = try {
                Vault.entriesIfCreated().size.takeIf { it > 0 }?.let {
                    context.getQuantityString(R.plurals.backup_vault_summary_format, it, it)
                }
            } catch (e: VaultKeyLostException) {
                // Nothing in it can be saved any more; the vault screen says so.
                e.printStackTrace()
                null
            } catch (e: IOException) {
                // Listed all the same: else the backup would leave the vault out and nobody would notice.
                e.printStackTrace()
                context.getString(R.string.vault_error_message)
            }
            if (vaultSummary != null) {
                items += BackupItem(
                    KEY_VAULT, R.drawable.lock_icon_white_24dp, R.color.home_vault,
                    context.getString(R.string.navigation_vault), vaultSummary
                )
            }
            val storage = Environment.getExternalStorageDirectory()
            val androidMedia = File(storage, ANDROID_MEDIA_PATH)
            val folders = storage.listFiles { file ->
                file.isDirectory && !file.isHidden && file.name != "Android" &&
                    !file.list().isNullOrEmpty()
            }.orEmpty().toMutableList()
            if (androidMedia.isDirectory && containsFiles(androidMedia)) {
                folders += androidMedia
            }
            items += folders.map { folder ->
                val standardDirectory = standardDirectories.find { it.relativePath == folder.name }
                val isAndroidMedia = folder == androidMedia
                BackupItem(
                    folder.path,
                    standardDirectory?.iconRes ?: R.drawable.directory_icon_white_24dp,
                    when {
                        isAndroidMedia -> R.color.home_images
                        folder.name == Environment.DIRECTORY_DCIM ||
                            folder.name == Environment.DIRECTORY_PICTURES -> R.color.home_images
                        folder.name == Environment.DIRECTORY_MOVIES -> R.color.home_videos
                        folder.name == Environment.DIRECTORY_MUSIC -> R.color.home_audio
                        folder.name == Environment.DIRECTORY_DOCUMENTS -> R.color.home_documents
                        folder.name == Environment.DIRECTORY_DOWNLOADS -> R.color.home_downloads
                        else -> R.color.home_archives
                    },
                    when {
                        isAndroidMedia -> context.getString(R.string.backup_android_media)
                        else -> standardDirectory?.getTitle(context) ?: folder.name
                    },
                    null
                )
            }.sortedBy { it.title.lowercase() }
            for (path in extraFolders.sorted()) {
                if (folders.none { it.path == path }) {
                    val file = File(path)
                    val isAvailable = file.isDirectory
                    items += BackupItem(
                        path, R.drawable.directory_icon_white_24dp, R.color.home_archives,
                        file.name,
                        // The path only says something new for a folder inside another one.
                        if (isAvailable) backupEntryName(path, storage.path).takeIf { it.contains('/') }
                        else context.getString(R.string.backup_folder_unavailable),
                        removable = true,
                        available = isAvailable
                    )
                }
            }
            return items
        }

        private fun containsFiles(folder: File, visited: MutableSet<String> = mutableSetOf()): Boolean {
            val canonical = try {
                folder.canonicalPath
            } catch (e: IOException) {
                return false
            }
            if (!visited.add(canonical)) return false
            return folder.listFiles()?.any { entry ->
                entry.isFile || entry.isDirectory && containsFiles(entry, visited)
            } == true
        }
    }
}

/** [key] is the folder path, or a fixed word for the vault. */
private class BackupItem(
    val key: String,
    val iconRes: Int,
    val colorRes: Int,
    val title: String,
    val summary: String?,
    /** Added by the user, so it can be taken off the list again. */
    val removable: Boolean = false,
    val available: Boolean = true
)

/** The row is the control; its box, radio button or switch only shows the state. */
private fun View.reportCheckedState(button: CompoundButton) {
    ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.isCheckable = true
            info.isChecked = button.isChecked
        }
    })
}
