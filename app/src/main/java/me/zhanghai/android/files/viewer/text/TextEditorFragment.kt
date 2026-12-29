/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.SubMenu
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextEditorFragmentBinding
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.LargeDrafts
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.addOnBackPressedCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.fadeInUnsafe
import me.zhanghai.android.files.util.fadeOutUnsafe
import me.zhanghai.android.files.util.getStateOrNull
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.viewModels
import me.zhanghai.android.files.vault.VaultProvider
import java.nio.charset.CoderMalfunctionError
import java.nio.charset.Charset

class TextEditorFragment : Fragment(), ConfirmReloadDialogFragment.Listener,
    ConfirmCloseDialogFragment.Listener, ConfirmLossySaveDialogFragment.Listener {
    private val args by args<Args>()
    private lateinit var argsFile: Path
    private var externalFileStorageRoots: List<String>? = null

    private val createFileLauncher = registerForActivityResult(
        FileListActivity.CreateFileContract(), ::onCreateFileResult
    )

    private lateinit var binding: TextEditorFragmentBinding

    private lateinit var menuBinding: MenuBinding

    private val viewModel by viewModels {
        {
            TextEditorViewModel(argsFile, externalFileStorageRoots)
        }
    }

    private lateinit var onBackPressedCallback: OnBackPressedCallback

    private var isSettingText = false

    /** New design: whether "Save" is a button of its own at the moment; null for a menu that was just made. */
    private var savesFromBar: Boolean? = null

    /** Unsaved text kept over process death, shown instead of the file once it is read again. */
    private var restoredText: String? = null
    // Where unsaved text is kept that is too large for the saved state.
    private var draftFileName: String? = null
    private var draftBeforeSave: String? = null
    private var saveAsTarget: Path? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setHasOptionsMenu(true)
        val fileState = savedInstanceState?.getStateOrNull<FileState>()
        argsFile = fileState?.file ?: args.file
        externalFileStorageRoots = if (fileState != null) {
            fileState.externalFileStorageRoots
        } else {
            args.externalFileStorageRoots
        }
        // Before the ViewModel's first load runs: the draft stamp must win over the file's new stamp.
        if (savedInstanceState != null) {
            viewModel.restoreDraftStamp(
                savedInstanceState.getLong(STATE_DRAFT_STAMP_MILLIS)
                    .takeIf { savedInstanceState.containsKey(STATE_DRAFT_STAMP_MILLIS) },
                savedInstanceState.getLong(STATE_DRAFT_STAMP_SIZE),
                savedInstanceState.getByteArray(STATE_DRAFT_DIGEST)
            )
        }

        lifecycleScope.launchWhenStarted {
            onBackPressedCallback = object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    ConfirmCloseDialogFragment.show(this@TextEditorFragment)
                }
            }
            launch {
                viewModel.isTextChanged.collect {
                    onBackPressedCallback.isEnabled = viewModel.isTextChanged.value
                }
            }
            addOnBackPressedCallback(onBackPressedCallback)

            launch { viewModel.encoding.collect { onEncodingChanged(it) } }
            launch { viewModel.textState.collect { onTextStateChanged(it) } }
            launch { viewModel.isTextChanged.collect { onIsTextChangedChanged(it) } }
            launch { viewModel.writeFileState.collect { onWriteFileStateChanged(it) } }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        TextEditorFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.lifecycleScope.launchWhenCreated {
            activity.setSupportActionBar(binding.toolbar)
            activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
            activity.dressPage(binding.toolbar, titleSp = if (resources.configuration.smallestScreenWidthDp >= 600) 22f else 17f, oneLine = true)
            if (Settings.isNewDesign) {
                activity.findViewById<View>(R.id.pageBottomFade).isVisible = false
                binding.toolbar.setSubtitleTextAppearance(activity, R.style.TextAppearance_Ordo_Page_Info)
                binding.toolbar.setSubtitleTextColor(activity.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
                binding.toolbar.addOnLayoutChangeListener { toolbar, _, _, _, _, _, _, _, _ -> toolbar.post { showSaveButton() } }
            }
        }
        if (Settings.isNewDesign) {
            // A sheet of paper that goes on below the screen, on a wide one as wide as a line reads well.
            binding.scrollView.apply {
                val side = maxOf(0, activity.dpToDimensionPixelSize((resources.configuration.screenWidthDp - PAPER_DP) / 2))
                updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(side, activity.dpToDimensionPixelSize(13), side, 0) }
                val radius = activity.dpToDimension(21)
                background = GradientDrawable().apply {
                    cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
                    setColor(activity.getColorByAttr(R.attr.ordoCardColor))
                }
            }
            binding.textEdit.apply {
                val padding = activity.dpToDimensionPixelSize(if (resources.configuration.screenWidthDp >= PAPER_DP) 34 else 21)
                setPadding(padding, padding, padding, padding)
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Page_Row)
                setLineSpacing(0f, 1.25f)
            }
        }

        // TODO: Move reload-prevent here so that we can also handle save-as, etc. Or maybe just get
        //  rid of the mPathLiveData in TextEditorViewModel.
        ThemedFastScroller.create(binding.scrollView)
        // Manually save and restore state in view model to avoid TransactionTooLargeException.
        binding.textEdit.isSaveEnabled = false
        if (args.readOnly) {
            binding.textEdit.keyListener = null
            binding.textEdit.setTextIsSelectable(true)
        }
        val textEditSavedState = viewModel.removeEditTextSavedState()
        if (textEditSavedState != null) {
            binding.textEdit.onRestoreInstanceState(textEditSavedState)
        }
        if (savedInstanceState != null) {
            savedInstanceState.getString(STATE_ENCODING)
                ?.let { viewModel.encoding.value = Charset.forName(it) }
            // A changed text is still in the view model unless the process died.
            if (!viewModel.isTextChanged.value) {
                draftFileName = savedInstanceState.getString(STATE_UNSAVED_TEXT_FILE)
                restoredText = savedInstanceState.getString(STATE_UNSAVED_TEXT) ?: TextEditorDrafts.read(draftFileName)
            }
        }
        binding.textEdit.doAfterTextChanged {
            if (isSettingText) {
                return@doAfterTextChanged
            }
            // Might happen if the animation is running and user is quick enough.
            if (viewModel.textState.value !is DataState.Success) {
                return@doAfterTextChanged
            }
            viewModel.isTextChanged.value = true
        }

        // TODO: Request storage permission if not granted.
        trySaveAsTarget()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putState(FileState(argsFile, externalFileStorageRoots))
        viewModel.setEditTextSavedState(binding.textEdit.onSaveInstanceState())
        outState.putString(STATE_ENCODING, viewModel.encoding.value.name())
        if (!mayKeepUnsavedText(argsFile)) return
        // What is in the field, also where the file could not be read again; else the draft that waits for its file.
        val text = binding.textEdit.text.toString().takeIf { viewModel.isTextChanged.value }
            ?: restoredText
            ?: return
        outState.putByteArray(STATE_DRAFT_DIGEST, viewModel.digestForDraft())
        viewModel.stampForDraft()?.let { stamp ->
            outState.putLong(STATE_DRAFT_STAMP_MILLIS, stamp.first.toMillis())
            outState.putLong(STATE_DRAFT_STAMP_SIZE, stamp.second)
        }
        if (text.length <= MAX_KEPT_UNSAVED_TEXT_LENGTH) {
            outState.putString(STATE_UNSAVED_TEXT, text)
        } else {
            draftFileName = TextEditorDrafts.write(text, draftFileName)
            outState.putString(STATE_UNSAVED_TEXT_FILE, draftFileName)
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        if (requireActivity().isFinishing) TextEditorDrafts.delete(draftFileName)
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
        menuBinding.saveItem.isVisible = !args.readOnly
        // A disk is a riddle to who never had one.
        if (Settings.isNewDesign) {
            menuBinding.saveItem.icon = null
            savesFromBar = null
            showSaveButton()
        }
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)

        updateSaveMenuItem()
        updateEncodingMenuItems()
        menu.findItem(R.id.action_show_in_folder)?.isVisible =
            !VaultProvider.isVault(argsFile) && !argsFile.isArchivePath
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_save -> {
                save()
                true
            }
            R.id.action_reload -> {
                onReload()
                true
            }
            R.id.action_show_in_folder -> {
                startActivitySafe(FileListActivity.createShowInFolderIntent(argsFile))
                true
            }
            Menu.FIRST -> {
                viewModel.encoding.value = Charset.forName(item.titleCondensed!!.toString())
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    fun onSupportNavigateUp(): Boolean {
        if (onBackPressedCallback.isEnabled) {
            onBackPressedCallback.handleOnBackPressed()
            return true
        }
        return false
    }

    override fun finish() {
        requireActivity().finish()
    }

    private fun onEncodingChanged(encoding: Charset) {
        updateEncodingMenuItems()
    }

    private fun updateEncodingMenuItems() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val charsetName = viewModel.encoding.value.name()
        val charsetItem = menuBinding.encodingSubMenu.children
            .find { it.titleCondensed == charsetName }!!
        charsetItem.isChecked = true
    }

    private fun onTextStateChanged(state: DataState<String>) {
        updateSaveMenuItem()
        updateTitle()
        when (state) {
            is DataState.Loading -> {
                binding.progress.fadeInUnsafe()
                binding.errorText.fadeOutUnsafe()
                binding.textEdit.fadeOutUnsafe()
            }
            is DataState.Success -> {
                binding.progress.fadeOutUnsafe()
                binding.errorText.fadeOutUnsafe()
                binding.textEdit.fadeInUnsafe()
                if (!viewModel.isTextChanged.value) {
                    val restored = restoredText
                    restoredText = null
                    setText(restored ?: state.data)
                    if (restored != null) {
                        viewModel.isTextChanged.value = true
                    }
                }
                trySaveAsTarget()
            }
            is DataState.Error -> {
                state.throwable.printStackTrace()
                binding.progress.fadeOutUnsafe()
                binding.errorText.fadeInUnsafe()
                binding.errorText.text = state.throwable.toUserMessage(requireContext())
                val restored = restoredText
                val changed = viewModel.isTextChanged.value
                if (restored != null || changed) {
                    binding.textEdit.fadeInUnsafe()
                    if (restored != null && !changed) {
                        isSettingText = true
                        binding.textEdit.setText(restored)
                        isSettingText = false
                    }
                    viewModel.isTextChanged.value = true
                } else {
                    binding.textEdit.fadeOutUnsafe()
                }
                trySaveAsTarget()
            }
        }
    }

    private fun setText(text: String?) {
        // This is also called after saving because we'll be updating our state of the unchanged
        // text, but we don't want to call TextView.setText() again which resets things like cursor
        // position.
        if (binding.textEdit.text.toString() != text) {
            isSettingText = true
            binding.textEdit.setText(text)
            isSettingText = false
        }
        viewModel.isTextChanged.value = false
    }

    private fun onIsTextChangedChanged(changed: Boolean) {
        updateSaveMenuItem()
        updateTitle()
    }

    private fun updateTitle() {
        val fileName = viewModel.file.value.fileName.toString()
        val changed = viewModel.isTextChanged.value
        if (Settings.isNewDesign) {
            requireActivity().title = fileName
            // Nothing is said while the file is read, or when it cannot be.
            binding.toolbar.subtitle = if (args.readOnly || viewModel.textState.value !is DataState.Success) null
            else getString(if (changed) R.string.text_editor_unsaved else R.string.text_editor_save_success)
            showSaveButton()
            return
        }
        requireActivity().title = getString(
            if (changed) {
                R.string.text_editor_title_changed_format
            } else {
                R.string.text_editor_title_format
            }, fileName
        )
    }

    /** "Save" stands beside the name once there is something to save; until then it is among the other actions. */
    private fun showSaveButton() {
        if (view == null || !::menuBinding.isInitialized) return
        val unsaved = viewModel.isTextChanged.value
        if (unsaved != savesFromBar) {
            savesFromBar = unsaved
            menuBinding.saveItem.setShowAsAction(if (unsaved) MenuItem.SHOW_AS_ACTION_ALWAYS else MenuItem.SHOW_AS_ACTION_NEVER)
        }
        val button = binding.toolbar.findViewById<TextView>(R.id.action_save) ?: return
        val context = button.context
        val changed = viewModel.isTextChanged.value && button.isEnabled
        button.backgroundTintList =
            if (changed) ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)) else null
        button.setTextColor(
            context.getColorByAttr(
                if (changed) com.google.android.material.R.attr.colorOnPrimary else com.google.android.material.R.attr.colorOnSurface
            )
        )
    }

    private fun onReload() {
        if (viewModel.isTextChanged.value) {
            ConfirmReloadDialogFragment.show(this)
        } else {
            reload()
        }
    }

    override fun reload() {
        viewModel.isTextChanged.value = false
        viewModel.reload()
    }

    private fun save(lossyConfirmed: Boolean = false) {
        val text = binding.textEdit.text.toString()
        if (canSaveAs(
                args.readOnly, viewModel.textState.value, viewModel.writeFileState.value,
                viewModel.isTextChanged.value
            )
        ) {
            if (!lossyConfirmed && viewModel.savingLosesText(text)) {
                ConfirmLossySaveDialogFragment.show(this)
                return
            }
            chooseSaveAsFile()
            return
        }
        if (!canSave(args.readOnly, viewModel.textState.value, viewModel.writeFileState.value)) return
        if (!lossyConfirmed && viewModel.savingLosesText(text)) {
            ConfirmLossySaveDialogFragment.show(this)
            return
        }
        draftBeforeSave = draftFileName
        viewModel.writeFile(argsFile, text, requireContext())
    }

    private fun chooseSaveAsFile() {
        val fileName = viewModel.file.value.fileName?.toString()
        val initialPath = Paths.get(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
        )
        // FileList's create-file mode confirms before it returns an existing path.
        createFileLauncher.launch(Triple(MimeType.TEXT_PLAIN, fileName, initialPath))
    }

    private fun onCreateFileResult(path: Path?) {
        if (path == null) return
        saveAsTarget = path
        trySaveAsTarget()
    }

    private fun trySaveAsTarget() {
        val path = saveAsTarget ?: return
        if (!this::binding.isInitialized || viewModel.textState.value is DataState.Loading ||
            !viewModel.isTextChanged.value || !viewModel.writeFileState.value.isReady) {
            return
        }
        saveAsTarget = null
        draftBeforeSave = draftFileName
        viewModel.writeFileAs(path, binding.textEdit.text.toString(), requireContext())
    }

    override fun saveAnyway() {
        save(true)
    }

    private fun onWriteFileStateChanged(state: ActionState<Pair<Path, String>, String>) {
        when (state) {
            is ActionState.Ready, is ActionState.Running -> updateSaveMenuItem()
            is ActionState.Success -> {
                showToast(R.string.text_editor_save_success)
                viewModel.finishWritingFile()
                restoredText = null
                if (state.argument.first != argsFile) {
                    argsFile = state.argument.first
                    externalFileStorageRoots = null
                }
                // Older than the file now: it must not come back if the next draft cannot be written. One written while
                // the file was being saved holds newer text and stays.
                if (draftFileName == draftBeforeSave) {
                    TextEditorDrafts.delete(draftFileName)
                    draftFileName = null
                }
                // Keystrokes after the snapshot must stay dirty, or the saved bytes replace them.
                if (savedTextIsCurrent(binding.textEdit.text.toString(), state.argument.second)) {
                    setText(state.result)
                }
                updateSaveMenuItem()
                updateTitle()
            }
            // The service toasts write errors; an encoder failure happens before the service and needs its own.
            is ActionState.Error -> {
                if (state.throwable is CoderMalfunctionError || state.throwable is java.nio.charset.CharacterCodingException) {
                    showToast(R.string.text_editor_encode_failed)
                }
                viewModel.finishWritingFile()
            }
        }
    }

    private fun updateSaveMenuItem() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val saveAs = canSaveAs(
            args.readOnly, viewModel.textState.value, viewModel.writeFileState.value,
            viewModel.isTextChanged.value
        )
        menuBinding.saveItem.setTitle(if (saveAs) R.string.save_as_title else R.string.save)
        menuBinding.saveItem.isEnabled =
            saveAs || canSave(args.readOnly, viewModel.textState.value, viewModel.writeFileState.value)
    }

    @Parcelize
    private class FileState(
        val file: @WriteWith<ParcelableParceler> Path,
        val externalFileStorageRoots: List<String>?
    ) : ParcelableState

    @Parcelize
    class Args(
        val file: @WriteWith<ParcelableParceler> Path,
        val externalFileStorageRoots: List<String>?,
        val readOnly: Boolean = false
    ) : ParcelableArgs

    private class MenuBinding private constructor(
        val menu: Menu,
        val saveItem: MenuItem,
        val encodingSubMenu: SubMenu
    ) {
        companion object {
            fun inflate(menu: Menu, inflater: MenuInflater): MenuBinding {
                inflater.inflate(R.menu.text_editor, menu)
                val encodingSubMenu = menu.findItem(R.id.action_encoding).subMenu!!
                for ((charsetName, charset) in Charset.availableCharsets()) {
                    // HACK: Use titleCondensed to store charset name.
                    encodingSubMenu.add(Menu.NONE, Menu.FIRST, Menu.NONE, charset.displayName())
                        .titleCondensed = charsetName
                }
                encodingSubMenu.setGroupCheckable(Menu.NONE, true, true)
                return MenuBinding(menu, menu.findItem(R.id.action_save), encodingSubMenu)
            }
        }
    }
}

private const val PAPER_DP = 720

private const val STATE_ENCODING = "encoding"
private const val STATE_UNSAVED_TEXT = "unsaved_text"
private const val STATE_UNSAVED_TEXT_FILE = "unsaved_text_file"
private const val STATE_DRAFT_DIGEST = "draft_digest"
private const val STATE_DRAFT_STAMP_MILLIS = "draft_stamp_millis"
private const val STATE_DRAFT_STAMP_SIZE = "draft_stamp_size"

// A saved state is limited (about 1 MB for everything); a string takes 2 bytes per character.
private const val MAX_KEPT_UNSAVED_TEXT_LENGTH = 100_000

internal val TextEditorDrafts = LargeDrafts("text-editor-drafts")

/** Text from the vault leaves it neither into the cache nor into the saved state. */
internal fun mayKeepUnsavedText(file: Path): Boolean = !VaultProvider.isVault(file)

/**
 * Save writes only text that was read: while loading or after a failed read the field holds no file
 * content, and saving it would empty the file.
 */
internal fun canSave(
    readOnly: Boolean,
    textState: DataState<String>,
    writeFileState: ActionState<*, *>
): Boolean = !readOnly && textState is DataState.Success && writeFileState.isReady

/** Unsaved text shown after its original file could not be read can only go to a newly chosen file. */
internal fun canSaveAs(
    readOnly: Boolean,
    textState: DataState<String>,
    writeFileState: ActionState<*, *>,
    textChanged: Boolean
): Boolean = !readOnly && textChanged && textState is DataState.Error && writeFileState.isReady

/** False when the user typed after the snapshot that was written, so the editor stays dirty. */
internal fun savedTextIsCurrent(current: String, saved: String): Boolean = current == saved
