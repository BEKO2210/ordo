/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.app.Dialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.format.DateUtils
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.SubMenu
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.CoderMalfunctionError
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.FileTime
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.WordRow
import me.zhanghai.android.files.databinding.TextEditorFragmentBinding
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.design.dressPageFrame
import me.zhanghai.android.files.design.keepHeadline
import me.zhanghai.android.files.design.neutralRaised
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.wordTextSize
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.home.HomeNavigationGuard
import me.zhanghai.android.files.home.goHome
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ThemedFastScroller
import me.zhanghai.android.files.ui.applyPillColors
import me.zhanghai.android.files.ui.centreBarLabel
import me.zhanghai.android.files.ui.gestureEdges
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.addOnBackPressedCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.fadeInUnsafe
import me.zhanghai.android.files.util.fadeOutUnsafe
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.getColorByAttr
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
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.document.documentTool
import me.zhanghai.android.files.viewer.text.TextEditorViewModel.Home
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity
import me.zhanghai.android.files.viewer.text.home.TextPins
import me.zhanghai.android.files.viewer.text.home.isPublicText
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject

class TextEditorFragment : Fragment(), ConfirmReloadDialogFragment.Listener,
    ConfirmCloseDialogFragment.Listener, ConfirmLossySaveDialogFragment.Listener, GoToLineDialogFragment.Listener,
    HomeNavigationGuard {
    private val args by args<Args>()
    private val file: Path get() = viewModel.file.value
    private var fileState: FileState? = null

    private val createFileLauncher = registerForActivityResult(FileListActivity.SaveAsContract(), ::onCreateFileResult)

    private lateinit var binding: TextEditorFragmentBinding

    private lateinit var menuBinding: MenuBinding

    private val viewModel by viewModels {
        {
            val state = fileState
            val file = state?.file ?: args.file
            // The vault takes no changes, and its text stays in it.
            TextEditorViewModel(
                file, if (state != null) state.externalFileStorageRoots else args.externalFileStorageRoots,
                keepsDrafts = !args.readOnly && !VaultProvider.isVault(file), findDraft = findDraft(oldState, arguments?.getString(ARG_DRAFT), file)
            )
        }
    }

    private lateinit var onBackPressedCallback: OnBackPressedCallback

    private var isSettingText = false

    /** New design: whether "Save" is a button of its own at the moment; null for a menu that was just made. */
    private var savesFromBar: Boolean? = null

    // Until the window has looked for its draft, what it was told of it stands here.
    private var oldState: Bundle? = null

    private var saveAsTarget: FileListActivity.NewFile? = null
    // Waits for the answer to the question about lost characters.
    private var lossyTarget: FileListActivity.NewFile? = null
    // The text that may be saved although characters are lost. Another one is asked about again.
    private var lossyText: String? = null

    private var isHomeAllowed = false

    /** The surface to write on; null where only the plain field works. That field holds the text either way. */
    private var page: TextEditorPage? = null
    private var isTextShown = false
    private var gestureLeft = 0
    private var gestureRight = 0
    private lateinit var palette: TextPalette
    private lateinit var findBar: TextEditorFindBar
    private var reader: LargeTextReader? = null
    private val readOnly get() = args.readOnly || viewModel.largeText != null
    private lateinit var toolBar: TextEditorToolBar
    private var hasComments = false

    /** The keyboard is there, or the cursor was set: only then the tools take room from the text. */
    private var isWriting = false
    private var isKeyboardShown = false
    private var toolsBackCallback: OnBackPressedCallback? = null
    private var findBackCallback: OnBackPressedCallback? = null
    // Whether the keyboard belongs on the screen after "Go to line": a line was chosen, or it was there before.
    private var writesOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setHasOptionsMenu(true)
        fileState = savedInstanceState?.getStateOrNull()
        oldState = savedInstanceState

        lifecycleScope.launchWhenStarted {
            // Registered from the start and decided when it is used: one that came only with the first letter would lie above
            // the keyboard's own, and back would ask about the text instead of closing the keyboard (Android 13 and newer).
            onBackPressedCallback = object : OnBackPressedCallback(!args.readOnly) {
                override fun handleOnBackPressed() = beforeLeaving {
                    viewModel.homeTarget = null
                    if (viewModel.isTextChanged.value) showCloseQuestion() else finish()
                }
            }
            addOnBackPressedCallback(onBackPressedCallback)

            launch { viewModel.encoding.collect { onEncodingChanged(it) } }
            launch { viewModel.file.collect { onFileChanged() } }
            launch { viewModel.isPageLeaving.collect { if (!it) onPageLeft() } }
            launch { viewModel.textState.collect { onTextStateChanged(it) } }
            launch { viewModel.isTextChanged.collect { onIsTextChangedChanged(it) } }
            launch { viewModel.takenDraft.collect { takeDraft() } }
            launch { viewModel.isTaking.collect { applyLock() } }
            launch { viewModel.offeredDrafts.collect { offerDrafts(it) } }
            launch {
                viewModel.draftNotice.collect { notice ->
                    if (notice != null && notice != R.string.text_editor_draft_more) {
                        MaterialAlertDialogBuilder(requireContext()).setMessage(notice).setPositiveButton(android.R.string.ok, null).show()
                    } else if (notice != null) showToast(notice, Toast.LENGTH_LONG)
                    viewModel.draftNotice.value = null
                }
            }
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
            if (Settings.isNewDesign) {
                activity.dressPageFrame(binding.toolbar)
                binding.toolbar.apply {
                    minimumHeight = activity.dpToDimensionPixelSize(48)
                    contentInsetStartWithNavigation = minimumHeight
                    setPaddingRelative(resources.getDimensionPixelSize(R.dimen.toolbar_padding_start_compact), 0, activity.dpToDimensionPixelSize(13), 0)
                    children.filterIsInstance<android.widget.ImageButton>().firstOrNull()?.updateLayoutParams {
                        width = minimumHeight
                        height = minimumHeight
                    }
                    setTitleTextAppearance(activity, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
                    setTitleTextColor(activity.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
                }
            }
            binding.toolbar.setSubtitleTextAppearance(activity, R.style.TextAppearance_Ordo_Page_Info)
            binding.toolbar.setSubtitleTextColor(activity.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
            if (Settings.isNewDesign) {
                activity.findViewById<View>(R.id.pageBottomFade).isVisible = false
            } else {
                binding.toolbar.keepHeadline(pageMargin(activity), 20f, oneLine = true)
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

        applyPaper()
        setUpDocumentBar()
        kind.textSize.let { if (it > 0) binding.textEdit.textSize = it.toFloat() }
        ViewCompat.setOnApplyWindowInsetsListener(binding.pagePane) { _, insets ->
            onGestureEdges(insets)
            onKeyboard(insets.isVisible(WindowInsetsCompat.Type.ime()))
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
        savedInstanceState?.getString(STATE_VIEW)?.let { viewModel.view = it }
        // Wait for the size check before creating a WebView. The large reader never needs one.
        binding.scrollView.isVisible = false
        findBar = TextEditorFindBar(
            binding.findBar, args.readOnly, wide = resources.configuration.screenWidthDp >= 600, { page }, ::onFindClosed
        )
        toolBar = TextEditorToolBar(binding.toolBar, binding.toolPanel, isWide, { command, argument ->
            when (command) {
                TextEditorToolBar.LARGER -> changeTextSize { size -> TEXT_SIZES.firstOrNull { it > size } }
                TextEditorToolBar.SMALLER -> changeTextSize { size -> TEXT_SIZES.lastOrNull { it < size } }
                else -> page?.act(command, argument)
            }
        }, ::onToolPanel, onWriteOn = {
            page?.webView?.run {
                requestFocus()
                showSoftInput()
            }
        })
        binding.pagePane.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) binding.pagePane.post { toolBar.fitPanel() }
        }
        setUpViewSwitch()
        showView()
        if (viewModel.isFinding) findBar.restore()
        if (savedInstanceState != null) {
            savedInstanceState.getString(STATE_ENCODING)
                ?.let { viewModel.encoding.value = Charset.forName(it) }
        }
        binding.textEdit.doAfterTextChanged {
            if (isSettingText) {
                return@doAfterTextChanged
            }
            // Might happen if the animation is running and user is quick enough. Without its file a draft can be written on, too.
            if (viewModel.textState.value is DataState.Loading) {
                return@doAfterTextChanged
            }
            viewModel.isTextChanged.value = true
            onTyped()
        }

        // TODO: Request storage permission if not granted.
        trySaveAsTarget()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        if (!viewModel.hasLooked || viewModel.needsOldState) oldState?.let(outState::putAll)
        outState.putState(FileState(file, viewModel.externalFileStorageRoots))
        outState.putInt(STATE_READING_OFFSET, reader?.offset() ?: viewModel.readingOffset)
        viewModel.setEditTextSavedState(binding.textEdit.onSaveInstanceState())
        outState.putString(STATE_ENCODING, viewModel.encoding.value.name())
        outState.putString(STATE_VIEW, viewModel.view)
        // Only its name: a text in here would be a copy that nobody can take back. What the page tells later goes into the same draft.
        if (viewModel.hasLooked) {
            outState.putString(STATE_DRAFT, viewModel.draftId)
            outState.putLong(STATE_DRAFT_ASKED, viewModel.askedAtMs)
        }
    }

    private val isPageWritable: Boolean
        get() = page?.isOpen == true && !args.readOnly

    override fun onPause() {
        keepDraft()
        super.onPause()
    }

    /**
     * The sheet takes the whole width. Notes begin on the line of the title, as in any other app. Code is moved sideways with the finger, so it
     * keeps out of where the system's back gesture starts.
     */
    private fun onGestureEdges(insets: WindowInsetsCompat) {
        // Bars at the side are left out by the frame around the sheet already.
        insets.gestureEdges().let {
            gestureLeft = it.left
            gestureRight = it.right
        }
        val edge = binding.root.context.dpToDimensionPixelSize(TEXT_EDGE_DP)
        // Same as sidesOf in utils/text-editor/src/main.js.
        val (left, right) = if (kind.isProse) edge to edge else maxOf(gestureLeft, edge) to maxOf(gestureRight, edge)
        binding.textEdit.run { setPadding(left, paddingTop, right, paddingBottom) }
        binding.findBar.root.run {
            val narrow = context.dpToDimensionPixelSize(5)
            setPadding(maxOf(gestureLeft, narrow), paddingTop, maxOf(gestureRight, narrow), paddingBottom)
        }
        page?.setLook(pageLook())
    }

    private var knownKind: Pair<Path, TextEditorKind>? = null
    private val kind: TextEditorKind
        get() = knownKind?.takeIf { it.first == file }?.second
            ?: TextEditorKind(file.fileName?.toString().orEmpty()).also { knownKind = file to it }

    private val isWide: Boolean
        get() = resources.configuration.screenWidthDp >= 600

    /** What is shown of the file: two panes only where both have room, and "Formatted" only of what has such a view. */
    private val shownView: String
        get() = viewModel.view.takeIf { kind.hasFormat && (isWide || it != "both") } ?: "write"

    private fun setUpViewSwitch() = binding.viewSwitch.run {
        if (isWide) {
            binding.pagePane.removeView(this)
            val width = context.dpToDimensionPixelSize(minOf(320, resources.configuration.screenWidthDp - 360))
            binding.toolbar.addView(this, Toolbar.LayoutParams(width, layoutParams.height, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = context.dpToDimensionPixelSize(8)
            })
        }
        addTab(newTab().setId(R.id.textViewButton).setText(R.string.text_editor_plain))
        addTab(newTab().setId(R.id.formattedViewButton).setText(R.string.text_editor_formatted))
        applyPillColors()
        // The gallery's pill on a solid track, in the chosen editor colour.
        val track = neutralRaised(context)
        val fill = ColorUtils.blendARGB(track, palette.accent, 0.24f)
        backgroundTintList = ColorStateList.valueOf(track)
        setSelectedTabIndicatorColor(fill)
        setTabTextColors(readableOn(palette.ink, track), readableOn(palette.ink, fill))
        addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (!Motion.full) setScrollPosition(tab.position, 0f, true)
                // A restored view or a change to side-by-side already selected the right tab.
                if (tab.position != shownTab) chooseView(if (tab.position == 1) "read" else "write")
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) {
                if (shownView == "both") chooseView("write")
            }
        })
    }

    private val shownTab get() = if (shownView == "read") 1 else 0

    /** What was chosen is what the file is opened in next time. */
    private fun chooseView(view: String) {
        if (view != shownView) switchTo(view)
        showView()
        if (!args.readOnly && mayRemember(file, viewModel.externalFileStorageRoots)) TextViewStore.leave(nameOf(file), view)
    }

    private fun switchTo(view: String) {
        viewModel.view = view
        if (view == "read") {
            if (findBar.isOpen) findBar.close()
            isWriting = false
            page?.webView?.hideSoftInput()
        }
        showView()
        onLookChanged()
    }

    private lateinit var documentBar: LinearLayout

    private fun setUpDocumentBar() {
        val activity = requireActivity()
        fun dp(value: Int) = activity.dpToDimensionPixelSize(value)
        documentBar = WordRow(activity).apply {
            isVisible = false
            isBaselineAligned = false
            background = GradientDrawable().apply {
                cornerRadius = dp(21).toFloat()
                setColor(neutralRaised(activity))
            }
            val gap = maxOf(dp(13), (resources.displayMetrics.widthPixels - dp(480)) / 2)
            binding.pagePane.addView(this, LinearLayout.LayoutParams(-1, -2).apply { setMargins(gap, dp(5), gap, dp(5)) })
        }
        fun tool(label: Int, icon: Int, id: Int = View.NO_ID, action: () -> Unit) {
            val button = layoutInflater.inflate(R.layout.pdf_tool, documentBar, false) as MaterialButton
            button.id = id
            button.setText(label)
            button.setIconResource(icon)
            button.documentTool()
            button.setOnClickListener { action() }
            documentBar.addView(button)
        }
        tool(R.string.text_editor_line, R.drawable.settings_text_numbers_icon_white_24dp, R.id.action_go_to_line) { writingAction(::openGoToLine) }
        tool(R.string.pdf_tool_find, R.drawable.search_icon_control_normal_24dp, R.id.action_find) { writingAction(::openFind) }
        tool(R.string.text_tool_paper, R.drawable.image_editor_invert_icon_24dp) {
            val sheet = LibrarySheet(activity, R.string.text_tool_paper, R.drawable.document_icon_white_24dp)
            sheet.choices {
                pictures(TextPaper.entries, TextPaper.current(activity), TextPaper::label, { TextExample(activity, NewText.NOTE).apply { paper = it } }) {
                    it.select()
                    applyPaper()
                }
            }
            sheet.show()
        }
        tool(R.string.file_list_selection_more, R.drawable.more_line_icon_24dp, R.id.pdfMoreButton, ::more)
    }

    private fun writingAction(run: () -> Unit) {
        if (shownView == "read") chooseView("write")
        run()
    }

    private fun applyPaper() {
        val color = TextPaper.editorColor(requireContext())
        palette = TextPalette(requireContext(), color)
        for (pane in listOf(binding.scrollView, binding.pagePane)) {
            val surface = pane.background as? GradientDrawable
            if (surface == null) pane.setBackgroundColor(color) else surface.setColor(color)
        }
        binding.textEdit.run {
            setTextColor(palette.ink)
            highlightColor = palette.mark
            setLineSpacing(0f, TextSpacing.current.factor / 1.2f)
            if (Build.VERSION.SDK_INT >= 29) {
                textCursorDrawable?.mutate()?.let { cursor ->
                    cursor.setTint(palette.accent)
                    setTextCursorDrawable(cursor)
                }
            }
        }
        binding.readOnlyHint.setTextColor(palette.accent)
        reader?.notifyDataSetChanged()
        if (page != null) onLookChanged()
    }

    private suspend fun publicFile(path: Path): Boolean {
        if (args.readOnly || VaultProvider.isVault(path)) return false
        val roots = viewModel.externalFileStorageRoots
        return withContext(Dispatchers.IO) {
            mayRemember(path, roots) && java.io.File(path.toString()).isPublicText()
        } && file == path
    }

    private fun more() {
        val activity = requireActivity()
        val path = file
        viewLifecycleOwner.lifecycleScope.launch {
            val local = publicFile(path)
            val pinned = local && withContext(Dispatchers.IO) { TextPins().read(nameOf(path)) != null }
            if (!isResumed || path != file) return@launch
            fun checked(action: () -> Unit) {
                viewLifecycleOwner.lifecycleScope.launch {
                    if (publicFile(path)) action() else showToast(R.string.file_open_unavailable)
                }
            }
            val sheet = LibrarySheet(activity)
            val tools = Action(R.string.edit, R.drawable.edit_line_icon_24dp, ::moreTools)
            val hasPage = page?.isOpen == true
            sheet.writing(activity, kind, hasPage, shownView, ::chooseView, ::currentSize, { larger ->
                changeTextSize { current -> if (larger) TEXT_SIZES.firstOrNull { it > current } else TEXT_SIZES.lastOrNull { it < current } }
            }, ::applyPaper)
            sheet.group(R.string.video_more_file, R.drawable.document_icon_white_24dp, buildList {
                if (local) {
                    add(Action(if (pinned) R.string.pdf_unpin else R.string.pdf_pin, R.drawable.pdf_pin_24dp) {
                        checked { TextPins().set(listOf(path.toString()), !pinned) {} }
                    })
                    add(Action(R.string.share, R.drawable.share_line_icon_24dp) {
                        checked { FileJobService.share(listOf(path), listOf(MimeType.guessFromPath(path.toString())), activity) }
                    })
                    add(Action(R.string.pdf_tool_folder, R.drawable.video_folder_line_icon_24dp) {
                        checked { startActivitySafe(FileListActivity.createShowInFolderIntent(path)) }
                    })
                }
                if (reader != null && !documentBar.isVisible) {
                    add(Action(R.string.pdf_tool_find, R.drawable.search_icon_control_normal_24dp, ::openFind))
                }
                if (hasPage && !documentBar.isVisible) {
                    add(Action(R.string.pdf_tool_find, R.drawable.search_icon_control_normal_24dp) { writingAction(::openFind) })
                    add(Action(R.string.text_editor_go_to_line, R.drawable.settings_text_numbers_icon_white_24dp) { writingAction(::openGoToLine) })
                }
            }, shortcut = if (reader == null) tools else null)
            sheet.group(R.string.apps_open, R.drawable.open_with_line_icon_24dp, buildList {
                if (local) add(Action(R.string.pdf_tool_open_with, R.drawable.open_with_line_icon_24dp) {
                    checked { startActivitySafe(OpenWith.chooser(path, MimeType.guessFromPath(path.toString())).withoutExportedTextEditor(activity)) }
                })
                add(Action(R.string.text_tool_start, R.drawable.settings_home_icon_white_24dp) {
                    if (!guardHome(Home.TEXT)) openTextHome()
                })
                add(Action(R.string.settings_title, R.drawable.settings_line_icon_24dp) {
                    startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_TEXT))
                })
                add(Action(R.string.text_open_ordo, R.mipmap.launcher_icon) { goHome(activity) })
            })
            sheet.show()
        }
    }

    private fun moreTools() {
        val activity = requireActivity()
        val menu = menuBinding.menu
        val sheet = LibrarySheet(activity, R.string.edit, R.drawable.edit_line_icon_24dp)
        sheet.choices {
            fun command(id: Int, label: Int, icon: Int) {
                val item = menu.findItem(id)
                if (item.isVisible && item.isEnabled) row(label, icon) { onOptionsItemSelected(item) }
            }
            if (!args.readOnly && menuBinding.saveItem.isEnabled) {
                row(if (menuBinding.saveItem.title == getString(R.string.save)) R.string.save else R.string.save_as_title,
                    R.drawable.save_icon_control_normal_24dp) { save() }
            }
            command(R.id.action_undo, R.string.image_editor_undo, R.drawable.studio_undo_icon_24dp)
            command(R.id.action_redo, R.string.image_editor_redo, R.drawable.studio_redo_icon_24dp)
            command(R.id.action_beside, R.string.text_editor_beside, R.drawable.design_grid_icon_24dp)
            command(R.id.action_reload, R.string.reload, R.drawable.restore_icon_white_24dp)
            row(R.string.text_editor_encoding, R.drawable.text_file_icon_white_24dp) {
                val items = menuBinding.encodingSubMenu.children.toList()
                MaterialAlertDialogBuilder(activity).setTitle(R.string.text_editor_encoding)
                    .setSingleChoiceItems(items.map { it.title }.toTypedArray(), items.indexOfFirst { it.isChecked }) { dialog, index ->
                        dialog.dismiss()
                        onOptionsItemSelected(items[index])
                    }.show()
            }
        }
        sheet.show()
    }

    private fun showView() {
        // What one looks for needs its room on a phone, beside the keyboard.
        binding.viewSwitch.isVisible = kind.hasFormat && page?.isOpen == true && (isWide || !viewModel.isFinding)
        // Side by side the text is the one that is written on.
        if (binding.viewSwitch.selectedTabPosition != shownTab) binding.viewSwitch.getTabAt(shownTab)?.select()
        toolBar.show(kind, hasComments)
        val hasTools = isWriting && hasToolBar && shownView != "read" && !viewModel.isFinding
        if (!hasTools) toolBar.closePanel()
        binding.toolBar.isVisible = hasTools
        documentBar.findViewById<View>(R.id.action_go_to_line).isVisible = reader == null
        documentBar.isVisible = !hasTools && !isKeyboardShown && !viewModel.isFinding &&
            (reader != null || Settings.isNewDesign && page?.isOpen == true) && resources.configuration.screenHeightDp >= TOOL_BAR_MIN_HEIGHT_DP
        binding.readOnlyHint.isVisible = reader != null && !viewModel.isFinding
        if (::menuBinding.isInitialized) menuBinding.menu.findItem(R.id.pdf_more).isVisible = !documentBar.isVisible
    }

    private fun onWriting(writes: Boolean) {
        if (writes == isWriting) return
        isWriting = writes
        showView()
    }

    private fun onKeyboard(shown: Boolean) {
        if (shown == isKeyboardShown) return
        isKeyboardShown = shown
        // The panel takes the place of the keyboard.
        if (shown) toolBar.closePanel() else if (toolBar.isPanelOpen) return
        if (isWriting == shown) showView() else onWriting(shown)
    }

    private fun onToolPanel(isOpen: Boolean) {
        toolsBackCallback?.remove()
        toolsBackCallback = null
        if (!isOpen) return
        page?.webView?.hideSoftInput()
        toolsBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = toolBar.closePanel()
        }.also { requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, it) }
    }

    private fun currentSize() = (binding.textEdit.textSize / resources.displayMetrics.density / resources.configuration.fontScale).roundToInt()

    /** To the size that [next] makes of the present one in sp. */
    private fun changeTextSize(next: (Int) -> Int?) {
        val size = next(currentSize()) ?: return
        kind.textSize = size
        binding.textEdit.textSize = size.toFloat()
        reader?.notifyDataSetChanged()
        onLookChanged()
    }

    /** A picture that the text names, only from the folder of the file. Not for a file of another app: it was given that file alone. */
    private fun openPicture(name: String): InputStream? =
        if (viewModel.externalFileStorageRoots != null) null else pictureBeside(file, name)

    internal fun forgetPictures() {
        page?.forgetPictures()
    }

    private val hasToolBar: Boolean
        get() = !readOnly && resources.configuration.screenHeightDp >= TOOL_BAR_MIN_HEIGHT_DP

    override fun onStop() {
        super.onStop()

        keepDraft()
        val wasReading = reader != null
        if (!requireActivity().isChangingConfigurations) viewModel.readerStopped(true)
        if (wasReading) {
            reader?.offset()?.let { offset ->
                viewModel.readingOffset = offset
                if (!args.readOnly && mayRemember(file, viewModel.externalFileStorageRoots)) TextViewStore.leaveReading(nameOf(file), offset)
            }
            if (!requireActivity().isChangingConfigurations) closeReader()
            return
        }
        if (requireActivity().isChangingConfigurations || args.readOnly || !mayRemember(file, viewModel.externalFileStorageRoots)) return
        // Before the text was read there is no place in it.
        if (viewModel.textState.value is DataState.Success) leavePlace(edited = viewModel.isTextChanged.value)
    }

    /** What the field holds, and once the page has told its last letters, those too. */
    private fun keepDraft() {
        fun keep() = binding.textEdit.run { viewModel.keep(text.toString(), selectionEnd) }
        keep()
        if (isPageWritable && !requireActivity().isChangingConfigurations) page!!.read(patient = true) { keep() }
    }

    private var typedSince = 0L
    private val keepSoon = Runnable {
        typedSince = 0
        binding.textEdit.run { viewModel.keep(text.toString(), selectionEnd) }
    }

    /** The process can end at any moment: a few seconds after the last letter, or from time to time while there is no pause; rarer where writing takes long. */
    private fun onTyped() {
        val now = SystemClock.uptimeMillis()
        if (typedSince == 0L) typedSince = now
        val rest = 10 * viewModel.keptInMs
        val until = typedSince + maxOf(KEEP_AT_LEAST_MILLIS, rest)
        binding.root.removeCallbacks(keepSoon)
        binding.root.postDelayed(keepSoon, minOf(maxOf(KEEP_AFTER_MILLIS, rest), until - now).coerceAtLeast(0))
    }

    private fun leavePlace(edited: Boolean) {
        val (text, cursor) = binding.textEdit.run { text.toString() to selectionEnd }
        TextPlaceStore.leave(file, edited) { lineOf(text, cursor) }
    }

    override fun onStart() {
        super.onStart()
        viewModel.readerStopped(false)
        applyPaper()

        // It was said at once, too, but then one was just leaving.
        if (viewModel.isDraftFailed) {
            MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.text_editor_draft_failed)
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }

    override fun onDestroyView() {
        binding.root.removeCallbacks(keepSoon)
        closeReader()
        linkDialog?.dismiss()
        draftDialog?.dismiss()
        val page = page
        this.page = null
        if (page != null && page.isOpen && !args.readOnly && requireActivity().isChangingConfigurations) {
            viewModel.isPageLeaving.value = true
            val draft = viewModel.ownDraft
            page.leave {
                // Another draft has come into the window since: that is not what was typed on this page.
                if (viewModel.ownDraft == draft && !viewModel.isTaking.value) viewModel.lateText = binding.textEdit.text.toString()
                viewModel.isPageLeaving.value = false
            }
        } else {
            page?.close()
        }
        super.onDestroyView()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
        menu.findItem(R.id.action_home)?.isVisible = false
        menu.findItem(R.id.action_open_ordo).isVisible = false
        menu.findItem(R.id.pdf_more).isVisible = !documentBar.isVisible
        menu.findItem(R.id.action_home)?.setOnMenuItemClickListener {
            if (!guardHome(Home.TEXT)) openTextHome()
            true
        }
        menuBinding.saveItem.isVisible = !readOnly
        if (Settings.isNewDesign) {
            val button = menuBinding.saveItem.setActionView(R.layout.text_editor_save).actionView as MaterialButton
            button.icon = null
            val side = requireContext().dpToDimensionPixelSize(13)
            button.cornerRadius = requireContext().dpToDimensionPixelSize(16)
            button.minWidth = requireContext().dpToDimensionPixelSize(92)
            button.insetTop = requireContext().dpToDimensionPixelSize(4)
            button.insetBottom = button.insetTop
            button.setPaddingRelative(side, 0, side, 0)
            button.isAllCaps = false
            button.letterSpacing = 0f
            button.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> button.centreBarLabel() }
            button.setTextColor(requireContext().getColorByAttr(com.google.android.material.R.attr.colorOnPrimary))
            button.backgroundTintList = android.content.res.ColorStateList.valueOf(requireContext().getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
            button.setOnClickListener { menu.performIdentifierAction(R.id.action_save, 0) }
            savesFromBar = null
            showSaveButton()
        } else if (!args.readOnly) {
            val button = menuBinding.saveItem.setActionView(R.layout.text_editor_save).actionView as MaterialButton
            // Like the PDF viewer, but keep the word when the two lines no longer fit.
            if (resources.configuration.fontScale > 1.15f) {
                button.icon = null
                button.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> button.centreBarLabel() }
                button.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(button.textSize, wordTextSize(button.context)))
            }
            button.setOnClickListener { menu.performIdentifierAction(R.id.action_save, 0) }
        }
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)

        updateSaveMenuItem()
        updateEncodingMenuItems()
        menu.findItem(R.id.action_show_in_folder)?.isVisible =
            !VaultProvider.isVault(file) && !file.isArchivePath
        updatePageMenuItems()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.pdf_more -> { more(); true }
            R.id.action_open_ordo -> {
                goHome(requireActivity())
                true
            }
            R.id.action_save -> {
                save()
                true
            }
            R.id.action_reload -> {
                onReload()
                true
            }
            R.id.action_show_in_folder -> {
                startActivitySafe(FileListActivity.createShowInFolderIntent(file))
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
            R.id.action_beside -> {
                chooseView(if (shownView == "both") "write" else "both")
                true
            }
            R.id.action_line_numbers, R.id.action_wrap -> {
                val setting = if (item.itemId == R.id.action_wrap) kind.wrap else kind.lineNumbers
                setting.putValue(!setting.valueCompat)
                onLookChanged()
                true
            }
            TEXT_SIZE_ITEM -> {
                changeTextSize { item.order }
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
        // Without a change nobody was asked, and a draft may only be on its way to the screen.
        if (viewModel.isTextChanged.value) viewModel.forget()
        viewModel.isDiscarded = true
        if (viewModel.homeTarget != null) goHomeNow() else (requireActivity() as TextEditorActivity).leave()
    }

    /** Home ends the screens above it, this one too. */
    override fun onHomeNavigation(): Boolean {
        if (isHomeAllowed) {
            isHomeAllowed = false
            return false
        }
        return guardHome(Home.ORDO)
    }

    private fun guardHome(target: Home): Boolean {
        // A card of its own stays where it is, with all that is typed in it.
        if ((requireActivity() as TextEditorActivity).isDocument) return false
        if (!viewModel.isTextChanged.value && !isPageWritable) return false
        beforeLeaving {
            viewModel.homeTarget = target
            if (viewModel.isTextChanged.value) showCloseQuestion() else goHomeNow()
        }
        return true
    }

    private fun goHomeNow() {
        val target = viewModel.homeTarget
        viewModel.homeTarget = null
        if (target == Home.TEXT) openTextHome() else {
            isHomeAllowed = true
            goHome(requireActivity())
        }
    }

    private fun openTextHome() {
        val activity = requireActivity() as TextEditorActivity
        startActivitySafe(Intent(activity, TextLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (!activity.isDocument) activity.finish()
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
        menu.findItem(R.id.action_beside).run {
            isVisible = hasPage && kind.hasFormat && isWide
            isChecked = shownView == "both"
        }
        for (id in intArrayOf(R.id.action_find, R.id.action_go_to_line, R.id.action_line_numbers, R.id.action_wrap)) {
            menu.findItem(id).isVisible = hasPage && !isReading
        }
        if (reader != null) menu.findItem(R.id.action_find).isVisible = true
        for (id in intArrayOf(R.id.action_undo, R.id.action_redo)) menu.findItem(id).isVisible = hasPage && !args.readOnly && !isReading
        menu.findItem(R.id.action_line_numbers).isChecked = kind.lineNumbers.valueCompat
        menu.findItem(R.id.action_wrap).isChecked = kind.wrap.valueCompat
        val size = binding.textEdit.textSize
        menuBinding.textSizeSubMenu.children.find {
            abs(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, it.order.toFloat(), resources.displayMetrics) - size) < 0.5f
        }?.isChecked = true
    }

    private fun openFind() {
        if (reader != null) {
            findBar.open("")
            onFindOpened()
            return
        }
        if (page?.isOpen != true || shownView == "read") return
        // A selection made backwards starts behind its end.
        val (start, end) = binding.textEdit.run { listOf(selectionStart, selectionEnd) }.map { it.coerceAtLeast(0) }.sorted()
        findBar.open(binding.textEdit.text!!.substring(start, end))
        onFindOpened()
    }

    /** Back closes the bar first, before it asks about unsaved text. */
    private fun onFindOpened() {
        viewModel.isFinding = true
        showView()
        findBackCallback?.remove()
        findBackCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = findBar.close()
        }.also { requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, it) }
    }

    private fun onFindClosed() {
        viewModel.isFinding = false
        showView()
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

    private fun closeReader() {
        val current = reader ?: return
        current.offset()?.let { viewModel.readingOffset = it }
        current.close()
        reader = null
        findBar.reader = null
        binding.pagePane.isVisible = false
    }

    private fun onTextStateChanged(state: DataState<String>) {
        closeReader()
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
                val large = viewModel.largeText
                if (large != null) {
                    triedPage = false
                    page?.close()
                    page = null
                    binding.scrollView.isVisible = false
                    binding.pagePane.animate().cancel()
                    binding.pagePane.alpha = 1f
                    binding.pagePane.isVisible = true
                    val offset = oldState?.getInt(STATE_READING_OFFSET, viewModel.readingOffset) ?: viewModel.readingOffset
                    oldState?.remove(STATE_READING_OFFSET)
                    reader = LargeTextReader(large, binding, viewLifecycleOwner.lifecycleScope, findBar::show).also { it.jump(offset) }
                    findBar.reader = reader
                    findBar.resume()
                    if (findBar.isOpen) onFindOpened()
                    showView()
                    updatePageMenuItems()
                    return
                }
                ensureEditor()
                if (!viewModel.isTextChanged.value && viewModel.takenDraft.value == null) setText(state.data)
                takeDraft()
                showText(true)
                trySaveAsTarget()
            }
            is DataState.Error -> {
                state.throwable.printStackTrace()
                binding.progress.fadeOutUnsafe()
                binding.errorText.fadeInUnsafe()
                binding.errorText.text = when (state.throwable) {
                    is ReadLimitExceeded -> getString(R.string.text_large_limit)
                    is TextTooLargeException -> getString(R.string.text_large_read_only)
                    else -> state.throwable.toUserMessage(requireContext())
                }
                takeDraft()
                showText(viewModel.isTextChanged.value)
                trySaveAsTarget()
            }
        }
    }

    private var triedPage = false

    private fun ensureEditor() {
        if (page == null && !triedPage && !VaultProvider.isVault(file)) {
            triedPage = true
            page = TextEditorPage.create(requireActivity(), { binding.textEdit.text!! }, pageListener, ::openPicture)?.also {
                binding.pageFrame.addView(it.webView)
                ThemedFastScroller.create(it.webView)
            }
        }
        binding.scrollView.isVisible = page == null
    }

    /** Shows what was typed before and left without saving. It is said, for the text is not what the file holds. */
    private fun takeDraft() {
        if (viewModel.textState.value is DataState.Loading) return
        val draft = viewModel.takenDraft.value ?: return
        ensureEditor()
        // One goes on writing.
        if (viewModel.view == null) viewModel.view = "write"
        // First: the page is opened with the text as it may be written on from now.
        viewModel.onDraftTaken()
        putText(draft.text)
        showToast(R.string.text_editor_draft_back)
        // Without its file nothing was shown yet.
        if (!isTextShown) showText(true)
    }

    private var draftDialog: Dialog? = null

    private fun offerDrafts(drafts: List<TextEditorViewModel.Offer>) {
        draftDialog?.dismiss()
        draftDialog = null
        if (drafts.isEmpty()) return
        val context = requireContext()
        val choices = RadioGroup(context).apply {
            val padding = context.dpToDimensionPixelSize(21)
            setPadding(padding, padding / 2, padding, 0)
            drafts.forEachIndexed { i, offer ->
                val (entry, preview) = offer.entry to offer.preview
                addView(RadioButton(context).apply {
                    id = i + 1
                    minHeight = context.dpToDimensionPixelSize(48)
                    val time = DateUtils.formatDateTime(context, entry.savedAtMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
                    // Where it was typed, unless it was here.
                    val from = entry.file.takeIf { nameOf(it) != nameOf(file) }?.let(::readable)
                    text = listOfNotNull(preview.takeIf { it.isNotEmpty() }?.let { "„$it“" }, time, from).joinToString("\n")
                })
            }
            check(1)
        }
        fun choose(entry: TextDrafts.Entry?) {
            binding.textEdit.run { viewModel.choose(entry, text.toString(), selectionEnd) }
            // It may have ended at once.
            applyLock()
        }
        // Neither is lost, whatever the answer.
        draftDialog = MaterialAlertDialogBuilder(context).setTitle(R.string.text_editor_unsaved).setMessage(R.string.text_editor_draft_ask)
            .setView(NestedScrollView(context).apply { addView(choices) }).setCancelable(false)
            .setPositiveButton(R.string.text_editor_draft_show) { _, _ ->
                val chosen = drafts[choices.checkedRadioButtonId - 1].entry
                viewModel.isTaking.value = true
                applyLock()
                // What was typed before that counts, whether the page still answers or not.
                page?.read { choose(chosen) } ?: choose(chosen)
            }
            .setNegativeButton(R.string.text_editor_draft_file) { _, _ -> choose(null) }.show()
    }

    /** While a draft is on its way into the window nothing can be typed that it would replace. */
    private fun applyLock() {
        // The page may answer after the phone was turned: then the next screen asks for itself.
        if (view == null) return
        binding.textEdit.isEnabled = !viewModel.isTaking.value
        page?.isLocked = viewModel.isTaking.value
        page?.setLook(pageLook())
    }

    /** It was moved or renamed, or saved under another name. */
    private fun onFileChanged() {
        updateTitle()
        kind.textSize.let { if (it > 0) binding.textEdit.textSize = it.toFloat() }
        showView()
        onLookChanged()
        (requireActivity() as TextEditorActivity).describeCard(file)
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
        if (viewModel.view == null) {
            viewModel.view = viewModel.lastView ?: kind.firstView(text.orEmpty())
            showView()
        }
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
            showView()
            updatePageMenuItems()
            toolBar.setHistory(canUndo = false, canRedo = false)
            findBar.resume()
            if (findBar.isOpen) onFindOpened() else page?.webView?.requestFocus()
        }

        override fun onPageLost(wasOpen: Boolean) {
            page = null
            binding.pagePane.isVisible = false
            binding.scrollView.isVisible = true
            showView()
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

        override fun onPageHistory(canUndo: Boolean, canRedo: Boolean) {
            toolBar.setHistory(canUndo, canRedo)
            // A task that is ticked in the formatted view is not written.
            if (shownView != "read") onWriting(true)
        }

        override fun onPageKind(hasComments: Boolean) {
            this@TextEditorFragment.hasComments = hasComments
            showView()
        }

        override fun onPageTextSize(size: Float) =
            changeTextSize { (size / resources.configuration.fontScale).roundToInt().coerceIn(MIN_TEXT_SIZE, MAX_TEXT_SIZE) }
    }

    private var linkDialog: Dialog? = null

    /** A link can say one address and lead to another: where it truly leads is shown before anything is opened. */
    private fun askToOpen(address: String) {
        if (linkDialog?.isShowing == true || isStateSaved) return
        val link = TextLink.of(address)
        if (link == null) {
            if (TextLink.isUnclear(address)) showToast(R.string.text_editor_link_unseen, Toast.LENGTH_LONG)
            return
        }
        val message = SpannableStringBuilder()
        link.host?.let { host ->
            message.append(getString(R.string.text_editor_link_host, host)).append("\n\n")
            message.setSpan(StyleSpan(Typeface.BOLD), 0, message.length, 0)
            message.setSpan(RelativeSizeSpan(1.2f), 0, message.length, 0)
        }
        message.append(link.uri.toString())
        linkDialog = MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.text_editor_open_link).setMessage(message)
            .setPositiveButton(R.string.apps_open) { _, _ ->
                startActivitySafe(link.uri.createViewIntent().addCategory(Intent.CATEGORY_BROWSABLE))
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    /** The page looks like the plain field: its size, colours and margins. */
    private fun pageLook(): JSONObject {
        val context = binding.root.context
        val field = binding.textEdit
        val density = resources.displayMetrics.density
        val accent = palette.accent
        val paper = palette.paper
        val mark = palette.mark
        val colors = (mapOf(
            "text" to field.currentTextColor,
            "paper" to paper,
            "muted" to readableOn(context.getColorByAttr(android.R.attr.textColorSecondary), paper, mark),
            "accent" to accent,
            "mark" to mark,
            "shade" to ColorUtils.setAlphaComponent(field.currentTextColor, 0x14),
            "line" to ColorUtils.setAlphaComponent(field.currentTextColor, 0x40),
            "guide" to ColorUtils.setAlphaComponent(field.currentTextColor, 0x26),
            "error" to readableOn(context.getColorByAttr(androidx.appcompat.R.attr.colorError), paper, mark)
        ) + codeColors(paper, accent, mark)).mapValues { (_, color) -> "#%06x%02x".format(color and 0xFFFFFF, color ushr 24) }
        val fileName = file.fileName?.toString().orEmpty()
        return JSONObject().put("label", fileName)
            .put("prose", kind.isProse)
            .put("readOnly", args.readOnly || viewModel.isTaking.value).put("view", shownView).put("dark", ColorUtils.calculateLuminance(paper) < 0.18)
            .put("leading", TextSpacing.current.factor.toDouble())
            .put("numbers", kind.lineNumbers.valueCompat).put("wrap", kind.wrap.valueCompat)
            .put("sizes", JSONArray(listOf(MIN_TEXT_SIZE, MAX_TEXT_SIZE).map { (it * resources.configuration.fontScale).toDouble() }))
            .put("size", (field.textSize / density).toDouble()).put("top", (field.paddingTop / density).toDouble())
            .put("edge", TEXT_EDGE_DP).put("left", (gestureLeft / density).toDouble()).put("right", (gestureRight / density).toDouble())
            .put("rtl", resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL)
            .put("colors", JSONObject(colors)).put("words", JSONObject(PAGE_WORDS.mapValues { (_, word) -> getString(word, "{name}") }))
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
        // Keep the classic window title for the task. The toolbar has its own line for the state.
        requireActivity().title = if (changed && !Settings.isNewDesign) getString(R.string.text_editor_title_changed_format, fileName) else fileName
        binding.toolbar.run {
            title = fileName
            if (Settings.isNewDesign) children.filterIsInstance<TextView>().firstOrNull { it.text == fileName }?.apply {
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                contentDescription = fileName
            }
            subtitle = if (readOnly || viewModel.textState.value !is DataState.Success) null
            else getString(if (changed) R.string.text_editor_unsaved else R.string.text_editor_save_success)
            // Keep the state smaller than the name, even beside Save with a large system font.
            children.filterIsInstance<TextView>().lastOrNull { it.text == subtitle }?.let { label ->
                val max = wordTextSize(context).roundToInt()
                val min = context.dpToDimensionPixelSize(11)
                if (max > min && TextViewCompat.getAutoSizeTextType(label) == TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE) {
                    label.setTextSize(TypedValue.COMPLEX_UNIT_PX, max.toFloat())
                    // The labelled Save action can leave too little room even at the minimum size.
                    if (Settings.isNewDesign) {
                        label.isSingleLine = false
                        label.maxLines = 2
                    } else {
                        label.setHorizontallyScrolling(false)
                    }
                    TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(label, min, max, 1, TypedValue.COMPLEX_UNIT_PX)
                }
            }
        }
        if (Settings.isNewDesign) showSaveButton()
    }

    /** "Save" stands beside the name once there is something to save; until then it is among the other actions. */
    private fun showSaveButton() {
        if (view == null || !::menuBinding.isInitialized) return
        val unsaved = viewModel.isTextChanged.value
        if (unsaved != savesFromBar) {
            savesFromBar = unsaved
            menuBinding.saveItem.isVisible = unsaved && !args.readOnly
        }
    }

    private fun onReload() = settled {
        if (viewModel.isTextChanged.value) {
            if (!isStateSaved) ConfirmReloadDialogFragment.show(this)
        } else {
            reload()
        }
    }

    override fun reload() {
        // A draft on its way here has not been thrown away by anybody.
        if (viewModel.isTaking.value) return
        if (viewModel.isTextChanged.value) viewModel.forget()
        viewModel.isTextChanged.value = false
        viewModel.reload()
    }

    private fun save() {
        lossyTarget = null
        settled(::saveSettled)
    }

    /** Runs [block] unless saving [text] would lose characters and nobody has agreed to that yet: then it is asked. */
    private fun unlessLossy(text: String, block: () -> Unit) {
        lifecycleScope.launch {
            // A long text would hold up the screen.
            val loses = text != lossyText && if (text.length < 50_000) viewModel.savingLosesText(text)
                else withContext(Dispatchers.Default) { viewModel.savingLosesText(text) }
            if (loses) {
                if (!isStateSaved) ConfirmLossySaveDialogFragment.show(this@TextEditorFragment)
            } else block()
        }
    }

    private fun saveSettled() {
        val text = binding.textEdit.text.toString()
        fun mayWrite() = canSave(readOnly, viewModel.textState.value, viewModel.writeFileState.value)
        fun mayChoose() = canSaveAs(readOnly, viewModel.textState.value, viewModel.writeFileState.value, viewModel.isTextChanged.value)
        if (!mayWrite() && !mayChoose()) return
        unlessLossy(text) {
            // Once more: "Save" may have been tapped twice.
            if (mayChoose()) chooseSaveAsFile() else if (mayWrite()) {
                lossyText = null
                viewModel.writeFile(text, requireContext())
            }
        }
    }

    private fun chooseSaveAsFile() {
        val fileName = viewModel.file.value.fileName?.toString()
        val initialPath = Paths.get(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
        )
        // FileList's create-file mode confirms before it returns an existing path.
        createFileLauncher.launch(Triple(MimeType.TEXT_PLAIN, fileName, initialPath))
    }

    private fun onCreateFileResult(target: FileListActivity.NewFile?) {
        saveAsTarget = target ?: return
        trySaveAsTarget()
    }

    private fun trySaveAsTarget() {
        if (saveAsTarget != null) settled(::saveToTarget)
    }

    private fun saveToTarget() {
        val target = saveAsTarget ?: return
        if (!this::binding.isInitialized || viewModel.textState.value is DataState.Loading ||
            !viewModel.isTextChanged.value || !viewModel.writeFileState.value.isReady) {
            return
        }
        saveAsTarget = null
        val text = binding.textEdit.text.toString()
        // More may have been typed since the name was asked for.
        lossyTarget = target
        unlessLossy(text) {
            lossyTarget = null
            lossyText = null
            if (viewModel.writeFileState.value.isReady) viewModel.writeFileAs(target.path, text, requireContext(), target.replaced)
        }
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
                // Keystrokes after the snapshot must stay dirty, or the saved bytes replace them.
                if (savedTextIsCurrent(binding.textEdit.text.toString(), state.argument.second)) {
                    showWritten(state.argument.second, state.result)
                    viewModel.forget()
                } else keepDraft()
                if (mayRemember(file, viewModel.externalFileStorageRoots)) leavePlace(edited = true)
                updateSaveMenuItem()
                updateTitle()
            }
            // The service toasts write errors; an encoder failure happens before the service and needs its own.
            is ActionState.Error -> {
                if (state.throwable is CoderMalfunctionError || state.throwable is java.nio.charset.CharacterCodingException) {
                    showToast(R.string.text_editor_encode_failed)
                }
                if (state.throwable is TextTooLargeException) {
                    MaterialAlertDialogBuilder(requireContext()).setMessage(R.string.text_editor_size_limit)
                        .setPositiveButton(android.R.string.ok, null).show()
                }
                viewModel.finishWritingFile()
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
        menuBinding.saveItem.isVisible = !readOnly && (!Settings.isNewDesign || viewModel.isTextChanged.value)
        val saveAs = canSaveAs(
            readOnly, viewModel.textState.value, viewModel.writeFileState.value,
            viewModel.isTextChanged.value
        )
        menuBinding.saveItem.setTitle(if (saveAs) R.string.save_as_title else R.string.save)
        menuBinding.saveItem.isEnabled =
            saveAs || canSave(readOnly, viewModel.textState.value, viewModel.writeFileState.value)
        (menuBinding.saveItem.actionView as? MaterialButton)?.apply {
            text = menuBinding.saveItem.title
            if (Settings.isNewDesign) {
                val max = wordTextSize(context)
                val space = context.dpToDimensionPixelSize((resources.configuration.screenWidthDp - 212).coerceAtLeast(92)) - paddingLeft - paddingRight
                val width = paint.measureText(text.toString()).coerceAtLeast(1f)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(max, textSize * space / width))
            }
            isEnabled = menuBinding.saveItem.isEnabled
        }
    }

    @Parcelize
    private class FileState(
        val file: @WriteWith<ParcelableParceler> Path,
        val externalFileStorageRoots: List<String>?
    ) : ParcelableState

    // Android hands the ones that Ordo 1.4.0 wrote to this version: no field may be added.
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

/** Beside the text: the line that the title begins on. */
private const val TEXT_EDGE_DP = 16

/** Below, as on a phone held sideways, the keyboard would leave no line of text beside the bar. */
private const val TOOL_BAR_MIN_HEIGHT_DP = 480

private const val KEEP_AFTER_MILLIS = 3_000L
private const val KEEP_AT_LEAST_MILLIS = 15_000L

private const val TEXT_SIZE_ITEM = Menu.FIRST + 1
private val TEXT_SIZES = intArrayOf(10, 12, 14, 16, 18, 20, 24, 28)
/** With two fingers. */
private const val MIN_TEXT_SIZE = 8
private const val MAX_TEXT_SIZE = 40

/** What the page says itself (preview.js, checks.js); "{name}" is put in there. */
private val PAGE_WORDS = mapOf(
    "wrong" to R.string.text_editor_wrong, "bracketOpen" to R.string.text_editor_bracket_open, "bracketClose" to R.string.text_editor_bracket_close,
    "tagOpen" to R.string.text_editor_tag_open, "tagClose" to R.string.text_editor_tag_close, "more" to R.string.text_editor_rows_more
)

private const val STATE_READING_OFFSET = "readingOffset"
private const val STATE_ENCODING = "encoding"
private const val STATE_VIEW = "view"
/** The draft that was asked for (TextDrafts). */
internal const val ARG_DRAFT = "draft"

private const val STATE_DRAFT = "draft"
private const val STATE_DRAFT_ASKED = "draft_asked"

// Of Ordo 1.4.0, which kept the text itself in the state, or in a file if it was large. Only read.
private const val STATE_UNSAVED_TEXT = "unsaved_text"
private const val STATE_UNSAVED_TEXT_FILE = "unsaved_text_file"
private const val STATE_DRAFT_DIGEST = "draft_digest"
private const val STATE_DRAFT_STAMP_MILLIS = "draft_stamp_millis"
private const val STATE_DRAFT_STAMP_SIZE = "draft_stamp_size"

/**
 * How to find the draft a window shall go on with, by its [state] or else the one that was [asked] for; also what Ordo 1.4.0 left in the state.
 * To be called where the disk may be looked at.
 */
private fun findDraft(state: Bundle?, asked: String?, file: Path): () -> WantedDraft? = find@{
    if (state == null) return@find asked?.let { WantedDraft(it, 0) }
    val (text, name) = state.getString(STATE_UNSAVED_TEXT) to state.getString(STATE_UNSAVED_TEXT_FILE)
    if (text == null && name == null) return@find state.getString(STATE_DRAFT)?.let { WantedDraft(it, state.getLong(STATE_DRAFT_ASKED)) }
    val time = if (state.containsKey(STATE_DRAFT_STAMP_MILLIS)) FileTime.fromMillis(state.getLong(STATE_DRAFT_STAMP_MILLIS)) else null
    val size = state.getLong(STATE_DRAFT_STAMP_SIZE)
    val origin = TextOrigin(nameOf(file), null, time?.let { it to size }, size, state.getByteArray(STATE_DRAFT_DIGEST)?.toByteString())
    // One that is not found all the same is said to be gone.
    WantedDraft(TextDrafts.adopt(name, text) { TextDraft(origin, state.getString(STATE_ENCODING) ?: "UTF-8", 0, it) } ?: name ?: "", 0)
}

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
