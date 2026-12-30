/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.StrictMode
import android.text.Selection
import android.util.Log
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.SubMenu
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.FileTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextEditorFragmentBinding
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.filejob.writeStamp
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.home.goHome
import me.zhanghai.android.files.provider.common.isRegularFile
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.provider.content.isContentPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.ui.gestureEdges
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.createViewIntent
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
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.getStateOrNull
import me.zhanghai.android.files.util.hideSoftInput
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.onWindowFocus
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.showSoftInput
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.viewModels
import me.zhanghai.android.files.util.withDiskAccessAllowed
import me.zhanghai.android.files.vault.VaultProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CoderMalfunctionError
import java.nio.charset.Charset
import kotlin.coroutines.resume
import kotlin.math.abs
import org.json.JSONObject

class TextEditorFragment : Fragment(), ConfirmReloadDialogFragment.Listener,
    ConfirmCloseDialogFragment.Listener, ConfirmLossySaveDialogFragment.Listener, GoToLineDialogFragment.Listener,
    HomeNavigationGuard {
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
    private var saveAsStamp: Pair<FileTime, Long>? = null
    // Waits for the answer to the question about lost characters.
    private var lossyTarget: Path? = null
    // The text that may be saved although characters are lost. Another one is asked about again.
    private var lossyText: String? = null

    // What the page tells after the state was saved goes into this file: named there, but written only if there is something.
    private var lateDraftName: String? = null
    private var isHomeAllowed = false

    /** The surface to write on; null where only the plain field works. That field holds the text either way. */
    private var page: TextEditorPage? = null
    private var isTextShown = false
    private var gestureLeft = 0
    private var gestureRight = 0
    private lateinit var findBar: TextEditorFindBar
    private lateinit var keyBar: TextEditorKeyBar
    private var findBackCallback: OnBackPressedCallback? = null
    // Whether the keyboard belongs on the screen after "Go to line": a line was chosen, or it was there before.
    private var writesOn = false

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
            lateDraftName = savedInstanceState.getString(STATE_LATE_TEXT_FILE)
            restoredText = TextEditorDrafts.read(lateDraftName)
        }
        if (savedInstanceState != null && (restoredText != null || savedInstanceState.containsKey(STATE_UNSAVED_TEXT) ||
                savedInstanceState.containsKey(STATE_UNSAVED_TEXT_FILE))) {
            viewModel.restoreDraftStamp(
                savedInstanceState.getLong(STATE_DRAFT_STAMP_MILLIS)
                    .takeIf { savedInstanceState.containsKey(STATE_DRAFT_STAMP_MILLIS) },
                savedInstanceState.getLong(STATE_DRAFT_STAMP_SIZE),
                savedInstanceState.getByteArray(STATE_DRAFT_DIGEST)
            )
        }

        lifecycleScope.launchWhenStarted {
            // Registered from the start and decided when it is used: one that came only with the first letter would lie above
            // the keyboard's own, and back would ask about the text instead of closing the keyboard (Android 13 and newer).
            onBackPressedCallback = object : OnBackPressedCallback(!args.readOnly) {
                override fun handleOnBackPressed() = beforeLeaving {
                    viewModel.isGoingHome = false
                    if (viewModel.isTextChanged.value) showCloseQuestion() else finish()
                }
            }
            addOnBackPressedCallback(onBackPressedCallback)

            launch { viewModel.encoding.collect { onEncodingChanged(it) } }
            launch { viewModel.isPageLeaving.collect { if (!it) onPageLeft() } }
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
            // A sheet of paper that goes on below the screen.
            for (sheet in listOf(binding.scrollView, binding.pagePane)) sheet.apply {
                updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = activity.dpToDimensionPixelSize(13) }
                val radius = activity.dpToDimension(21)
                background = GradientDrawable().apply {
                    cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
                    setColor(activity.getColorByAttr(R.attr.ordoCardColor))
                }
            }
            // The page fills its frame up to the corners.
            binding.pagePane.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = activity.dpToDimension(21)
                    outline.setRoundRect(0, 0, view.width, view.height + radius.toInt(), radius)
                }
            }
            binding.pagePane.clipToOutline = true
            binding.textEdit.apply {
                val padding = activity.dpToDimensionPixelSize(if (resources.configuration.screenWidthDp >= 720) 34 else 21)
                setPadding(padding, padding, padding, padding)
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Page_Row)
                setLineSpacing(0f, 1.25f)
            }
        }

        Settings.TEXT_EDITOR_TEXT_SIZE.valueCompat.let { if (it > 0) binding.textEdit.textSize = it.toFloat() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.pagePane) { _, insets ->
            onGestureEdges(insets)
            insets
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
        // The vault's text goes into no other process.
        if (mayKeepUnsavedText(argsFile)) {
            savedInstanceState?.getString(STATE_VIEW)?.let { viewModel.view = it }
            page = TextEditorPage.create(activity, { binding.textEdit.text!! }, pageListener, ::openPicture)?.also {
                binding.scrollView.isVisible = false
                binding.pageFrame.addView(it.webView)
                ThemedFastScroller.create(it.webView)
            }
        }
        findBar = TextEditorFindBar(
            binding.findBar, args.readOnly, wide = resources.configuration.screenWidthDp >= 600, { page }, ::onFindClosed
        )
        keyBar = TextEditorKeyBar(binding.keyRow, wide = resources.configuration.screenWidthDp >= 600) { command, argument ->
            page?.act(command, argument)
        }
        showView()
        if (viewModel.isFinding) findBar.restore()
        if (savedInstanceState != null) {
            savedInstanceState.getString(STATE_ENCODING)
                ?.let { viewModel.encoding.value = Charset.forName(it) }
            // A changed text is still in the view model unless the process died.
            if (!viewModel.isTextChanged.value) {
                draftFileName = savedInstanceState.getString(STATE_UNSAVED_TEXT_FILE)
                val draft = savedInstanceState.getString(STATE_UNSAVED_TEXT) ?: TextEditorDrafts.read(draftFileName)
                if (restoredText == null) {
                    restoredText = draft
                    if (draft == null && draftFileName != null || savedInstanceState.getBoolean(STATE_UNSAVED_TEXT_LOST)) {
                        MaterialAlertDialogBuilder(activity).setMessage(R.string.text_editor_draft_lost)
                            .setPositiveButton(android.R.string.ok, null).show()
                    }
                }
            } else {
                restoredText = null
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
        outState.putString(STATE_VIEW, viewModel.view)
        if (!mayKeepUnsavedText(argsFile)) return
        // When the phone is turned the page stays until it has told everything.
        val hasLateDraft = isPageWritable && !requireActivity().isChangingConfigurations
        if (hasLateDraft) outState.putString(STATE_LATE_TEXT_FILE, awaitLateText())
        // What is in the field, also where the file could not be read again; else the draft that waits for its file.
        val text = binding.textEdit.text.toString().takeIf { viewModel.isTextChanged.value }
            ?: restoredText
        if (text == null && !hasLateDraft) return
        outState.putByteArray(STATE_DRAFT_DIGEST, viewModel.digestForDraft())
        viewModel.stampForDraft()?.let { stamp ->
            outState.putLong(STATE_DRAFT_STAMP_MILLIS, stamp.first.toMillis())
            outState.putLong(STATE_DRAFT_STAMP_SIZE, stamp.second)
        }
        if (text == null) return
        if (text.length <= MAX_KEPT_UNSAVED_TEXT_LENGTH) {
            outState.putString(STATE_UNSAVED_TEXT, text)
        } else {
            val before = draftFileName
            draftFileName = TextEditorDrafts.write(text, before)
            outState.putString(STATE_UNSAVED_TEXT_FILE, draftFileName)
            outState.putBoolean(STATE_UNSAVED_TEXT_LOST, draftFileName == before)
        }
    }

    private val isPageWritable: Boolean
        get() = page?.isOpen == true && !args.readOnly

    /** This state cannot wait for the page. What it had not told yet follows in a file of the name returned. */
    private fun awaitLateText(): String {
        // The one before belongs to the state that this one replaces.
        TextEditorDrafts.delete(lateDraftName)
        val name = TextEditorDrafts.newName()
        lateDraftName = name
        val kept = binding.textEdit.text.toString()
        page!!.read(patient = true) { done ->
            val text = binding.textEdit.text.toString()
            if (!done || lateDraftName != name || text == kept) return@read
            try {
                StrictMode::class.withDiskAccessAllowed { TextEditorDrafts.replace(name, text) }
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
        return name
    }

    override fun onPause() {
        // Asked now, the page has mostly told everything before the state is saved.
        if (isPageWritable) page!!.read(patient = true) {}
        super.onPause()
    }

    /**
     * The sheet takes the whole width. What can be touched keeps out of where the system's back gesture starts, so that marking
     * text never leaves the editor: where the gesture is off, that is nothing but a small edge.
     */
    private fun onGestureEdges(insets: WindowInsetsCompat) {
        // Bars at the side are left out by the frame around the sheet already.
        insets.gestureEdges().let {
            gestureLeft = it.left
            gestureRight = it.right
        }
        val edge = binding.root.context.dpToDimensionPixelSize(TEXT_EDGE_DP)
        binding.textEdit.run { setPadding(gestureLeft + edge, paddingTop, gestureRight + edge, paddingBottom) }
        binding.findBar.root.run {
            val narrow = context.dpToDimensionPixelSize(5)
            setPadding(maxOf(gestureLeft, narrow), paddingTop, maxOf(gestureRight, narrow), paddingBottom)
        }
        // Not only inside: what scrolls stays out of the edge as well.
        binding.keyBar.setPadding(gestureLeft, 0, gestureRight, 0)
        page?.setLook(pageLook())
    }

    private val isProse: Boolean
        get() = MimeType.guessFromPath(argsFile.fileName?.toString().orEmpty()).value in PROSE_TYPES

    private val isMarkdown: Boolean
        get() = argsFile.fileName?.toString().orEmpty().substringAfterLast('.', "").lowercase() in MARKDOWN_ENDINGS

    private val isWide: Boolean
        get() = resources.configuration.screenWidthDp >= 600

    /** What is shown of the file: two panes only where both have room, and a preview only of Markdown. */
    private val shownView: String
        get() = if (!isMarkdown || !isWide && viewModel.view == "both") "write" else viewModel.view

    private fun switchTo(view: String) {
        viewModel.view = view
        if (view == "read") {
            if (findBar.isOpen) findBar.close()
            page?.webView?.hideSoftInput()
        }
        showView()
        onLookChanged()
    }

    private fun showView() {
        binding.keyBar.isVisible = hasKeyBar && shownView != "read"
        keyBar.showFormats(isMarkdown)
    }

    /** A picture that the text names, only from the folder of the file. Not for a file of another app: it was given that file alone. */
    private fun openPicture(name: String): InputStream? =
        if (externalFileStorageRoots != null) null else pictureBeside(argsFile, name)

    private val hasKeyBar: Boolean
        get() = !args.readOnly && resources.configuration.screenHeightDp >= KEY_BAR_MIN_HEIGHT_DP

    override fun onStop() {
        super.onStop()

        if (requireActivity().isChangingConfigurations || args.readOnly || !mayRemember(argsFile, externalFileStorageRoots)) return
        keepDraft()
        // A letter still on its way from the page follows.
        if (isPageWritable) page!!.read(patient = true) { keepDraft() }
        // Before the text was read there is no place in it.
        if (viewModel.textState.value is DataState.Success) TextPlaceStore.leave(argsFile, currentLine(), edited = viewModel.isTextChanged.value)
    }

    private var keptText: String? = null

    /** Unsaved text outlives its editor, whichever way that ends, until it is saved or thrown away. */
    internal fun keepDraft() {
        if (!viewModel.isTextChanged.value || viewModel.isDiscarded || args.readOnly || !mayRemember(argsFile, externalFileStorageRoots)) return
        if (TextEditorActivity.isMovingIntoVault(argsFile)) return
        val text = binding.textEdit.text.toString()
        if (text == keptText) return
        keptText = text
        viewModel.hasKeptDraft = true
        val stamp = viewModel.stampForDraft()
        TextDrafts.keep(argsFile, TextDraft(
            text, viewModel.encoding.value.name(), currentLine(), stamp?.first?.toMillis(), stamp?.second ?: 0, viewModel.digestForDraft()
        ))
    }

    private fun forgetDraft() {
        keptText = null
        viewModel.hasKeptDraft = false
        if (mayRemember(argsFile, externalFileStorageRoots)) TextDrafts.forget(argsFile)
    }

    /** Counted from 0. */
    private fun currentLine(): Int = binding.textEdit.run {
        lineCount(text!!.substring(0, selectionEnd.coerceIn(0, text!!.length))) - 1
    }

    override fun onDestroyView() {
        linkDialog?.dismiss()
        val page = page
        this.page = null
        if (page != null && page.isOpen && !args.readOnly && requireActivity().isChangingConfigurations) {
            viewModel.isPageLeaving.value = true
            page.leave {
                viewModel.lateText = binding.textEdit.text.toString()
                viewModel.isPageLeaving.value = false
            }
        } else {
            page?.close()
        }
        super.onDestroyView()
    }

    override fun onDestroy() {
        super.onDestroy()

        if (requireActivity().isFinishing) {
            TextEditorDrafts.delete(draftFileName)
            TextEditorDrafts.delete(lateDraftName)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
        menuBinding.saveItem.isVisible = !args.readOnly
        // Beside "Save" the narrowest phones have no room for the name of the file.
        if (resources.configuration.screenWidthDp < 360) {
            menu.findItem(R.id.action_preview).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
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
        updatePageMenuItems()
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
            R.id.action_undo, R.id.action_redo -> {
                page?.act(if (item.itemId == R.id.action_undo) "undo" else "redo")
                true
            }
            R.id.action_find -> {
                openFind()
                true
            }
            R.id.action_go_to_line -> {
                openGoToLine()
                true
            }
            R.id.action_preview, R.id.action_beside -> {
                val view = if (item.itemId == R.id.action_beside) "both" else "read"
                switchTo(if (shownView == view) "write" else view)
                true
            }
            R.id.action_line_numbers, R.id.action_wrap -> {
                val setting = if (item.itemId == R.id.action_wrap) Settings.TEXT_EDITOR_WRAP else Settings.TEXT_EDITOR_LINE_NUMBERS
                setting.putValue(!setting.valueCompat)
                onLookChanged()
                true
            }
            TEXT_SIZE_ITEM -> {
                Settings.TEXT_EDITOR_TEXT_SIZE.putValue(item.order)
                binding.textEdit.textSize = item.order.toFloat()
                onLookChanged()
                true
            }
            Menu.FIRST -> {
                val encoding = Charset.forName(item.titleCondensed!!.toString())
                // Without unsaved text the file is read anew in it.
                settled { viewModel.encoding.value = encoding }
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

    /** As [settled], but a page that is still being opened, where nobody can have typed, holds up no one who leaves. */
    private fun beforeLeaving(block: () -> Unit) = if (isPageWritable) settled(block) else block()

    private fun showCloseQuestion() {
        if (!isStateSaved) ConfirmCloseDialogFragment.show(this)
    }

    /** The text is saved, or it is thrown away. */
    override fun finish() {
        if (viewModel.isTextChanged.value || viewModel.hasKeptDraft) forgetDraft()
        viewModel.isDiscarded = true
        if (viewModel.isGoingHome) goHomeNow() else (requireActivity() as TextEditorActivity).leave()
    }

    /** Home ends the screens above it, this one too. */
    override fun onHomeNavigation(): Boolean {
        if (isHomeAllowed) {
            isHomeAllowed = false
            return false
        }
        // A card of its own stays where it is, with all that is typed in it.
        if ((requireActivity() as TextEditorActivity).isDocument) return false
        if (!viewModel.isTextChanged.value && !isPageWritable) return false
        beforeLeaving {
            viewModel.isGoingHome = true
            if (viewModel.isTextChanged.value) showCloseQuestion() else goHomeNow()
        }
        return true
    }

    private fun goHomeNow() {
        viewModel.isGoingHome = false
        isHomeAllowed = true
        goHome(requireActivity())
    }

    private fun onLookChanged() {
        page?.setLook(pageLook())
        updatePageMenuItems()
    }

    /** What only the page can do is not offered without it. */
    private fun updatePageMenuItems() {
        if (!this::menuBinding.isInitialized) return
        val menu = menuBinding.menu
        val hasPage = page?.isOpen == true
        val isReading = shownView == "read"
        menu.findItem(R.id.action_preview).run {
            isVisible = hasPage && isMarkdown
            setTitle(if (isReading) R.string.text_editor_write else R.string.text_editor_preview)
            setIcon(if (isReading) R.drawable.action_rename_icon_24dp else R.drawable.image_editor_visibility_icon_24dp)
        }
        menu.findItem(R.id.action_beside).run {
            isVisible = hasPage && isMarkdown && isWide
            isChecked = shownView == "both"
        }
        for (id in intArrayOf(R.id.action_find, R.id.action_go_to_line, R.id.action_line_numbers, R.id.action_wrap)) {
            menu.findItem(id).isVisible = hasPage && !isReading
        }
        for (id in intArrayOf(R.id.action_undo, R.id.action_redo)) menu.findItem(id).isVisible = hasPage && !args.readOnly && !binding.keyBar.isVisible
        menu.findItem(R.id.action_line_numbers).isChecked = Settings.TEXT_EDITOR_LINE_NUMBERS.valueCompat
        menu.findItem(R.id.action_wrap).isChecked = Settings.TEXT_EDITOR_WRAP.valueCompat
        val size = binding.textEdit.textSize
        menuBinding.textSizeSubMenu.children.find {
            abs(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, it.order.toFloat(), resources.displayMetrics) - size) < 0.5f
        }?.isChecked = true
    }

    private fun openFind() {
        if (page?.isOpen != true || shownView == "read") return
        // A selection made backwards starts behind its end.
        val (start, end) = binding.textEdit.run { listOf(selectionStart, selectionEnd) }.map { it.coerceAtLeast(0) }.sorted()
        findBar.open(binding.textEdit.text!!.substring(start, end))
        onFindOpened()
    }

    /** Back closes the bar first, before it asks about unsaved text. */
    private fun onFindOpened() {
        viewModel.isFinding = true
        findBackCallback?.remove()
        findBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = findBar.close()
        }.also { requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, it) }
    }

    private fun onFindClosed() {
        viewModel.isFinding = false
        findBackCallback?.remove()
        findBackCallback = null
        page?.webView?.requestFocus()
    }

    private fun openGoToLine() {
        if (page?.isOpen != true) return
        val text = binding.textEdit.text.toString()
        writesOn = ViewCompat.getRootWindowInsets(binding.root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        GoToLineDialogFragment.show(
            lineCount(text.substring(0, binding.textEdit.selectionEnd.coerceAtLeast(0))), lineCount(text), this
        )
    }

    override fun goToLine(line: Int) {
        page?.act("line", line)
        writesOn = !args.readOnly
    }

    /** The dialog took its keyboard along, and Samsung's leaves half of itself behind when nobody says what comes next. */
    override fun onGoToLineClosed() {
        page?.webView?.run {
            requestFocus()
            onWindowFocus { if (writesOn) showSoftInput() else hideSoftInput() }
        }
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
                showText(false)
            }
            is DataState.Success -> {
                binding.progress.fadeOutUnsafe()
                binding.errorText.fadeOutUnsafe()
                if (!viewModel.isTextChanged.value) {
                    val restored = restoredText ?: takeKeptDraft()
                    restoredText = null
                    setText(restored ?: state.data)
                    if (restored != null) {
                        viewModel.isTextChanged.value = true
                    }
                }
                showText(true)
                trySaveAsTarget()
            }
            is DataState.Error -> {
                state.throwable.printStackTrace()
                binding.progress.fadeOutUnsafe()
                binding.errorText.fadeInUnsafe()
                binding.errorText.text = state.throwable.toUserMessage(requireContext())
                val restored = restoredText ?: takeKeptDraft()
                val changed = viewModel.isTextChanged.value
                if (restored != null || changed) {
                    if (restored != null && !changed) putText(restored)
                    showText(true)
                    viewModel.isTextChanged.value = true
                } else {
                    showText(false)
                }
                trySaveAsTarget()
            }
        }
    }

    /** What was typed before and left without saving (TextDrafts). It is said, for the text is not what the file holds. */
    private fun takeKeptDraft(): String? {
        val draft = viewModel.keptDraft ?: return null
        viewModel.keptDraft = null
        showToast(R.string.text_editor_draft_back)
        return draft.text
    }

    private fun setText(text: String?) {
        // This is also called after saving because we'll be updating our state of the unchanged
        // text, but we don't want to call TextView.setText() again which resets things like cursor
        // position.
        if (binding.textEdit.text.toString() != text) putText(text)
        viewModel.isTextChanged.value = false
    }

    private fun putText(text: String?) {
        isSettingText = true
        binding.textEdit.setText(text)
        isSettingText = false
        viewModel.takePlace()?.let { line -> Selection.setSelection(binding.textEdit.text!!, lineStart(text.orEmpty(), line)) }
        if (!viewModel.isPageLeaving.value) page?.open(pageLook())
    }

    /** The page of the screen before this one has told its last letters. */
    private fun onPageLeft() {
        val late = viewModel.lateText
        viewModel.lateText = null
        if (late != null && late != binding.textEdit.text.toString()) {
            putText(late)
            viewModel.isTextChanged.value = true
        }
        if (isTextShown) showText(true)
    }

    /** Shows or hides the text. The page comes into sight once it has been opened with it. */
    private fun showText(shown: Boolean) {
        isTextShown = shown
        val page = page
        if (page == null) {
            binding.textEdit.fadeToVisibilityUnsafe(shown)
            return
        }
        if (shown && !page.isOpen) {
            if (!page.isOpening && !viewModel.isPageLeaving.value) page.open(pageLook())
            binding.progress.fadeInUnsafe()
            return
        }
        binding.pagePane.fadeToVisibilityUnsafe(shown)
    }

    private val pageListener = object : TextEditorPage.Listener {
        override fun onPageOpened() {
            if (!isTextShown) return
            binding.progress.fadeOutUnsafe()
            showText(true)
            updatePageMenuItems()
            keyBar.setHistory(canUndo = false, canRedo = false)
            findBar.resume()
            if (findBar.isOpen) onFindOpened() else page?.webView?.requestFocus()
        }

        override fun onPageLost(wasOpen: Boolean) {
            page = null
            binding.pagePane.isVisible = false
            binding.scrollView.isVisible = true
            if (isTextShown) binding.progress.fadeOutUnsafe()
            showText(isTextShown)
            updatePageMenuItems()
            findBackCallback?.remove()
            if (wasOpen) showToast(R.string.text_editor_page_lost)
        }

        override fun onPageKey(key: String) {
            when (key) {
                "save" -> save()
                "find" -> openFind()
                "line" -> openGoToLine()
            }
        }

        override fun onPageFound(found: TextEditorPage.Found) = findBar.show(found)

        override fun onPageLink(address: String) = askToOpen(address)

        override fun onPageHistory(canUndo: Boolean, canRedo: Boolean) = keyBar.setHistory(canUndo, canRedo)
    }

    private var linkDialog: Dialog? = null

    /** A link can say one address and lead to another: the true one is shown before anything is opened. */
    private fun askToOpen(address: String) {
        val uri = Uri.parse(address)
        if (uri.scheme?.lowercase() !in LINK_SCHEMES || linkDialog?.isShowing == true || isStateSaved) return
        linkDialog = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.text_editor_open_link).setMessage(address)
            .setPositiveButton(R.string.apps_open) { _, _ ->
                startActivitySafe(uri.normalizeScheme().createViewIntent().addCategory(Intent.CATEGORY_BROWSABLE))
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** The page looks like the plain field: its size, colours and margins. */
    private fun pageLook(): JSONObject {
        val context = binding.root.context
        val field = binding.textEdit
        val density = resources.displayMetrics.density
        val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        val paper = context.getColorByAttr(if (Settings.isNewDesign) R.attr.ordoCardColor else android.R.attr.colorBackground)
        val mark = ColorUtils.setAlphaComponent(accent, 0x40)
        val colors = (mapOf(
            "text" to field.currentTextColor,
            "paper" to paper,
            "muted" to context.getColorByAttr(android.R.attr.textColorSecondary),
            "accent" to accent,
            "mark" to mark,
            "shade" to ColorUtils.setAlphaComponent(field.currentTextColor, 0x14),
            "line" to ColorUtils.setAlphaComponent(field.currentTextColor, 0x40),
            "error" to readableOn(context.getColorByAttr(androidx.appcompat.R.attr.colorError), paper)
        ) + codeColors(paper, accent, mark)).mapValues { (_, color) -> "#%06x%02x".format(color and 0xFFFFFF, color ushr 24) }
        val fileName = argsFile.fileName?.toString().orEmpty()
        return JSONObject().put("label", fileName)
            .put("prose", isProse)
            .put("readOnly", args.readOnly).put("view", shownView).put("dark", ColorUtils.calculateLuminance(paper) < 0.18)
            .put("numbers", Settings.TEXT_EDITOR_LINE_NUMBERS.valueCompat).put("wrap", Settings.TEXT_EDITOR_WRAP.valueCompat)
            .put("size", (field.textSize / density).toDouble()).put("top", (field.paddingTop / density).toDouble())
            .put("edge", TEXT_EDGE_DP).put("left", (gestureLeft / density).toDouble()).put("right", (gestureRight / density).toDouble())
            .put("rtl", resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            .put("colors", JSONObject(colors))
    }

    /** Whether the field now holds exactly what is shown; false when the page did not answer and is gone. */
    internal suspend fun settle(): Boolean {
        val page = page ?: return true
        return suspendCancellableCoroutine { continuation -> page.read { continuation.resume(it) } }
    }

    /** Runs [block] once the field holds exactly what is shown, and not at all when that cannot be told. */
    private fun settled(block: () -> Unit) {
        page?.read { if (it) block() } ?: block()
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

    private fun onReload() = settled {
        if (viewModel.isTextChanged.value) {
            if (!isStateSaved) ConfirmReloadDialogFragment.show(this)
        } else {
            reload()
        }
    }

    override fun reload() {
        if (viewModel.isTextChanged.value || viewModel.hasKeptDraft) forgetDraft()
        viewModel.isTextChanged.value = false
        viewModel.reload()
    }

    private fun save() {
        lossyTarget = null
        settled(::saveSettled)
    }

    /** True when saving [text] would lose characters and nobody has agreed yet: then that is asked. */
    private fun asksAboutLoss(text: String): Boolean {
        if (text == lossyText || !viewModel.savingLosesText(text)) return false
        if (!isStateSaved) ConfirmLossySaveDialogFragment.show(this)
        return true
    }

    private fun saveSettled() {
        val text = binding.textEdit.text.toString()
        if (canSaveAs(
                args.readOnly, viewModel.textState.value, viewModel.writeFileState.value,
                viewModel.isTextChanged.value
            )
        ) {
            if (asksAboutLoss(text)) return
            chooseSaveAsFile()
            return
        }
        if (!canSave(args.readOnly, viewModel.textState.value, viewModel.writeFileState.value)) return
        if (asksAboutLoss(text)) return
        lossyText = null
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
        lifecycleScope.launch {
            saveAsStamp = withContext(Dispatchers.IO) { path.writeStamp() }
            saveAsTarget = path
            trySaveAsTarget()
        }
    }

    private fun trySaveAsTarget() {
        if (saveAsTarget != null) settled(::saveToTarget)
    }

    private fun saveToTarget() {
        val path = saveAsTarget ?: return
        if (!this::binding.isInitialized || viewModel.textState.value is DataState.Loading ||
            !viewModel.isTextChanged.value || !viewModel.writeFileState.value.isReady) {
            return
        }
        saveAsTarget = null
        val text = binding.textEdit.text.toString()
        // More may have been typed since the name was asked for.
        if (asksAboutLoss(text)) {
            lossyTarget = path
            return
        }
        lossyText = null
        draftBeforeSave = draftFileName
        viewModel.writeFileAs(path, text, requireContext(), saveAsStamp)
    }

    override fun saveAnyway() {
        lossyText = binding.textEdit.text.toString()
        val target = lossyTarget
        if (target == null) {
            save()
        } else {
            lossyTarget = null
            saveAsTarget = target
            trySaveAsTarget()
        }
    }

    private fun onWriteFileStateChanged(state: ActionState<Pair<Path, String>, String>) {
        when (state) {
            is ActionState.Ready, is ActionState.Running -> updateSaveMenuItem()
            is ActionState.Success -> {
                showToast(R.string.text_editor_save_success)
                viewModel.finishWritingFile()
                restoredText = null
                if (state.argument.first != argsFile) {
                    // The file it was typed into keeps nothing of it.
                    if (viewModel.hasKeptDraft) forgetDraft()
                    argsFile = state.argument.first
                    externalFileStorageRoots = null
                    showView()
                    onLookChanged()
                }
                // Older than the file now: it must not come back if the next draft cannot be written. One written while
                // the file was being saved holds newer text and stays.
                if (draftFileName == draftBeforeSave) {
                    TextEditorDrafts.delete(draftFileName)
                    draftFileName = null
                }
                // Keystrokes after the snapshot must stay dirty, or the saved bytes replace them.
                if (savedTextIsCurrent(binding.textEdit.text.toString(), state.argument.second)) {
                    showWritten(state.argument.second, state.result)
                    forgetDraft()
                }
                if (mayRemember(argsFile, externalFileStorageRoots)) TextPlaceStore.leave(argsFile, currentLine(), edited = true)
                updateSaveMenuItem()
                updateTitle()
            }
            // The service toasts write errors; an encoder failure happens before the service and needs its own.
            is ActionState.Error -> {
                if (state.throwable is CoderMalfunctionError || state.throwable is java.nio.charset.CharacterCodingException) {
                    showToast(R.string.text_editor_encode_failed)
                }
                viewModel.finishWritingFile()
                if (state.throwable is TargetChangedException) {
                    // The list there asks before it replaces a file.
                    showToast(R.string.file_job_write_changed_title)
                    chooseSaveAsFile()
                }
            }
        }
    }

    /** [written] is in the file for [text], different where the encoding lacks a character. */
    private fun showWritten(text: String, written: String) {
        val page = page
        if (written == text || page?.isOpen != true) {
            setText(written)
            return
        }
        page.replace(text, written) { done ->
            if (done && binding.textEdit.text.toString() == written) viewModel.isTextChanged.value = false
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
        val encodingSubMenu: SubMenu,
        val textSizeSubMenu: SubMenu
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
                val textSizeSubMenu = menu.findItem(R.id.action_text_size).subMenu!!
                for (size in TEXT_SIZES) textSizeSubMenu.add(Menu.NONE, TEXT_SIZE_ITEM, size, size.toString())
                textSizeSubMenu.setGroupCheckable(Menu.NONE, true, true)
                return MenuBinding(menu, menu.findItem(R.id.action_save), encodingSubMenu, textSizeSubMenu)
            }
        }
    }
}

/** Beside the text, and the middle of a handle at the start of a line that marks it. */
private const val TEXT_EDGE_DP = 13

/** Below, as on a phone held sideways, the keyboard would leave no line of text beside the bar. */
private const val KEY_BAR_MIN_HEIGHT_DP = 480

private const val TEXT_SIZE_ITEM = Menu.FIRST + 1
private val TEXT_SIZES = intArrayOf(12, 14, 16, 18, 20, 24, 28)

/** Written for people: letters of their own width, the keyboard's suggestions, no brackets that close by themselves. */
private val PROSE_TYPES = setOf("text/plain", "text/markdown")

/** Same as in utils/text-editor/src/languages.js. */
private val MARKDOWN_ENDINGS = setOf("md", "markdown", "mkd", "mdown")
private val LINK_SCHEMES = setOf("http", "https", "mailto")

private const val STATE_ENCODING = "encoding"
private const val STATE_VIEW = "view"
private const val STATE_UNSAVED_TEXT = "unsaved_text"
private const val STATE_UNSAVED_TEXT_FILE = "unsaved_text_file"
private const val STATE_UNSAVED_TEXT_LOST = "unsaved_text_lost"
private const val STATE_LATE_TEXT_FILE = "late_text_file"
private const val STATE_DRAFT_DIGEST = "draft_digest"
private const val STATE_DRAFT_STAMP_MILLIS = "draft_stamp_millis"
private const val STATE_DRAFT_STAMP_SIZE = "draft_stamp_size"

// A saved state is limited (about 1 MB for everything); a string takes 2 bytes per character.
private const val MAX_KEPT_UNSAVED_TEXT_LENGTH = 100_000

internal val TextEditorDrafts = LargeDrafts("text-editor-drafts")

/** Text from the vault leaves it neither into the cache nor into the saved state. */
internal fun mayKeepUnsavedText(file: Path): Boolean = !VaultProvider.isVault(file)

/** The picture [name] in the folder of [file] or below it, also behind links; null for any other and for one too large to show. */
internal fun pictureBeside(file: Path, name: String): InputStream? = try {
    val folder = file.parent?.takeIf { !file.isContentPath && !VaultProvider.isVault(file) }?.toRealPath()
    val picture = folder?.resolve(name)?.toRealPath()
    if (picture == null || !picture.startsWith(folder) || !picture.isRegularFile() || picture.size() > MAX_PICTURE_SIZE) null
    else picture.newInputStream()
} catch (e: Exception) {
    Log.w("TextEditorFragment", "No picture beside the text", e)
    null
}

private const val MAX_PICTURE_SIZE = 32L * 1024 * 1024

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
