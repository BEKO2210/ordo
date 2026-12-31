/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.view.MotionEvent
import androidx.core.view.forEach
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.withChooser
import android.content.ClipData
import android.content.ClipDescription
import android.content.ContentResolver
import android.content.Intent
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.os.PersistableBundle
import me.zhanghai.android.files.vault.closeOnVaultLock
import android.util.Log
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.design.drawToTheEdge
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.databinding.PdfViewerActivityBinding
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.home.goHome
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import me.zhanghai.android.files.ui.BarPadding
import me.zhanghai.android.files.ui.IconLabelButton
import me.zhanghai.android.files.ui.gestureEdges
import me.zhanghai.android.files.util.copyText
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.extraPathUri
import me.zhanghai.android.files.util.extraPathUriStrings
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.image.STATE_VAULT_STOPPED_AT
import me.zhanghai.android.files.viewer.image.debugVaultTimeoutOverride
import me.zhanghai.android.files.viewer.image.isVaultContentUri
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import me.zhanghai.android.files.viewer.image.vaultLeaveOnStop
import me.zhanghai.android.files.viewer.image.vaultViewerTimedOut
import me.zhanghai.android.files.viewer.image.vaultViewerTimeoutMillis
import me.zhanghai.android.files.viewer.Renamed
import me.zhanghai.android.files.viewer.text.TextEditorActivity

// Built-in PDF viewer; PDFium draws in a process of its own (PdfService): swipe between pages, pinch to zoom.
class PdfViewerActivity : AppActivity(), PageActivity, AppAccentActivity, GoToPageDialogFragment.Listener, PdfPasswordDialogFragment.Listener {
    override val appAccent get() = Settings.PDF_ACCENT
    private lateinit var binding: PdfViewerActivityBinding

    private var tools: PdfTools? = null
    private var pages: PdfPages? = null

    /** The pages currently bound, so the dark switch reaches them without keeping recycled views. */
    private val pageViews = mutableSetOf<PdfPageView>()

    /** Turns light into dark; null shows the pages as they are. */
    private var pageFilter: ColorFilter? = null

    /** Elapsed realtime when a vault PDF left the screen, or 0 while it is visible. */
    private var vaultStoppedAt = 0L

    /** True after the window was focused. A background recreate never sets this, so its onStop keeps [vaultStoppedAt]. */
    private var vaultInFront = false

    /** Stamped by Ordo's own screens ([FileListOrigin]); kept in the saved state, which no other app writes. */
    private var isOwnStart = false

    /** The document's own path, by which its page is remembered; null for one that leaves nothing behind. */
    private var rememberedPath: String?
        get() = memory.path
        set(value) { memory.path = value }

    internal val documentUri get() = rememberedPath?.let(URI::create)
    private val movedPath get() = rememberedPath?.takeIf { it != intent.extraPathUri }
    private val movedTitle get() = movedPath?.let { URI.create(it).path?.substringAfterLast('/') }

    /** Called with the text windows on the file worker, before a following vault move can start. */
    internal fun follow(changes: PathChanges) {
        val old = rememberedPath ?: return
        val moved = changes(old) as? Renamed.To ?: return
        rememberedPath = moved.name
        runOnUiThread {
            if (!isDestroyed && rememberedPath == moved.name) movedTitle?.let { supportActionBar?.title = it }
        }
    }

    /**
     * True once the pages were shown (or a prior recreation already said so). Survives a second recreation while
     * [openPdf] is still running, so the store is not asked again and the resume snackbar does not return.
     */
    private var pagesShown = false

    private var search: PdfSearch? = null

    internal val memory by viewModels<Memory>()

    /** Of a PDF in the vault or behind a password nothing that it says goes into the saved state, which leaves Ordo. */
    private val isConfidential get() = isVaultDocument() || memory.password != null

    internal var waitingForPassword = false
        private set
    private var reloading = false
    private val outlineDialog get() = supportFragmentManager.fragments.filterIsInstance<PdfOutlineDialogFragment>().firstOrNull()
    private var hasOutline = false
    private val firstPage = CompletableDeferred<Unit>()

    /** With the largest fonts the page line on a phone needs the room of the button. */
    private val isSearchInMenu get() = tools == null && resources.configuration.run { fontScale > 1.3f && screenWidthDp < 600 }

    /** Where the pages go once they are there. */
    private var pendingPlace: PdfPlace? = null
    private var pendingSelection: PdfSelection? = null
    private var pendingSearch: PdfSearch.State? = null

    private val isInFlow get() = binding.flowFrame.isVisible
    private val pageNow get() = if (isInFlow) binding.flow.page else binding.viewPager.currentItem

    /** Back ends the selection, then the search, then the full screen, then leaves. */
    private val selectionBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = pageViews.forEach { it.clearSelection() }
    }
    private val fullscreenBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setFullscreen(false)
    }
    private val searchBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            search?.close()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before the dialogs of a rotation come back.
        supportFragmentManager.registerFragmentLifecycleCallbacks(PdfDialogSecrecy(), false)
        super.onCreate(savedInstanceState)
        // Picked in Android's list for a file Ordo handed over itself: it opens the trusted way instead (#497).
        if (savedInstanceState == null && OpenWith.takeBack(this)) return

        vaultStoppedAt = savedInstanceState?.getLong(STATE_VAULT_STOPPED_AT) ?: 0L
        // Another app may have put anything into the extras: up to Android 12 looking for one unpacks them all.
        isOwnStart = savedInstanceState?.getBoolean(STATE_OWN_START)
            ?: FileListOrigin.consume(runCatching { intent.getStringExtra(FileListOrigin.EXTRA) }.getOrNull())
        // Only Ordo's own start needs them: a stranger's are never looked at again.
        if (isOwnStart) intent.removeExtra(FileListOrigin.EXTRA) else intent.replaceExtras(null as Bundle?)
        pagesShown = savedInstanceState?.getBoolean(STATE_PAGES_SHOWN) == true
        if (isOwnStart && !isVaultDocument() && rememberedPath == null) {
            // An archive entry gets a different temporary name every time.
            rememberedPath = (savedInstanceState?.getString(STATE_PATH) ?: intent.extraPathUri)
                ?.takeUnless(::isOwnOpenCachePath)
        }

        // Same as VaultActivity: screenshots stay empty outside debug builds. Set before the open,
        // so a vault PDF that fails to render is still covered.
        if (shouldSecureViewer(BuildConfig.DEBUG, vaultUris(), packageName)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (isVaultDocument()) closeOnVaultLock()

        if (isOwnStart) OwnWindow.present(this)
        binding = PdfViewerActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Register before opening the descriptor, including a recreation during the move.
        if (rememberedPath != null) TextEditorActivity.registerPdf(this)
        setSupportActionBar(binding.toolbar)
        if (Settings.isNewDesign) dressViewer()
        // Grows past the bar height when title and page line need more (large font scale).
        val toolbarHeight = binding.toolbar.minimumHeight
        val toolbarPadding = BarPadding(binding.toolbar)
        val errorPadding = binding.errorText.paddingTop
        val findPadding = binding.findBar.root.paddingLeft
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            )
            toolbarPadding.apply(bars)
            binding.toolbar.minimumHeight = toolbarHeight + bars.top
            if (tools != null && binding.toolbar.layoutParams.height != binding.toolbar.minimumHeight) {
                binding.toolbar.layoutParams = binding.toolbar.layoutParams.apply { height = binding.toolbar.minimumHeight }
            }
            // Its buttons keep clear of the back gesture.
            windowInsets.gestureEdges().let { binding.findBar.root.updatePadding(left = maxOf(it.left, findPadding), right = maxOf(it.right, findPadding)) }
            // Pages and the error line end above the navigation bar and the keyboard; the pager's gray still runs behind it.
            val navigation = windowInsets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            val edges = windowInsets.gestureEdges()
            tools?.softKeyboard(windowInsets.isVisible(WindowInsetsCompat.Type.ime()))
            tools?.insets(maxOf(navigation.left, edges.left), maxOf(navigation.right, edges.right), navigation.bottom)
            for (frame in listOf(binding.viewPager, binding.flowFrame)) frame.updatePadding(
                left = navigation.left, top = if (binding.bars.isVisible) 0 else bars.top, right = navigation.right,
                bottom = if (tools?.visible == true) 0 else navigation.bottom
            )
            binding.errorText.updatePadding(
                left = errorPadding + navigation.left, right = errorPadding + navigation.right,
                bottom = errorPadding + navigation.bottom
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
        binding.toolbar.setNavigationOnClickListener {
            if (tools != null) onBackPressedDispatcher.onBackPressed() else finish()
        }
        setUpDarkPages()
        Settings.PDF_CONTINUOUS.observe(this) { enabled ->
            if (pages != null && (isInFlow != enabled || modeJob?.isActive == true)) setContinuous(enabled)
        }
        binding.searchButton.setOnClickListener { openSearch() }
        // The last one added is asked first.
        for (back in listOf(fullscreenBack, searchBack, selectionBack)) onBackPressedDispatcher.addCallback(this, back)
        WindowCompat.getInsetsController(window, binding.root).systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (savedInstanceState?.getBoolean(STATE_FULLSCREEN) == true) setFullscreen(true)
        // The views would save the page they stand at by themselves.
        for (view in listOf(binding.viewPager, binding.flow)) view.isSaveFromParentEnabled = false
        fun <T : Parcelable> saved(key: String, type: Class<T>) = savedInstanceState?.let { BundleCompat.getParcelable(it, key, type) }
        pendingPlace = memory.place ?: saved(STATE_PLACE, PdfPlace::class.java)
        pendingSelection = memory.selection ?: saved(STATE_SELECTION, PdfSelection::class.java)
        pendingSearch = memory.search ?: saved(STATE_SEARCH, PdfSearch.State::class.java)
        binding.flow.onPage = { page -> pages?.let { showPageLine(page, it.count) } }
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            var opened: OpenedPdf? = null
            try {
                val uri = intent.data?.takeIf { isOwnStart || isAllowedExternalUri(it) }
                    ?: throw IllegalArgumentException("Missing or refused PDF URI")
                val isContinuous = Settings.PDF_CONTINUOUS.valueCompat
                val result = withContext(Dispatchers.IO) {
                    openPdf(movedPath?.let { Paths.get(URI.create(it)).fileProviderUri } ?: uri).also {
                        opened = it
                        if (isContinuous) it.pages.shapes
                    }
                }
                // Once: after a rotation the pager itself knows its page.
                val leftAt = rememberedPath?.takeIf { !pagesShown && Settings.PDF_REMEMBER.valueCompat }
                    ?.let { withContext(Dispatchers.IO) { PdfPageStore(this@PdfViewerActivity).read(it) } }
                // A fast open can finish before onPostCreate reapplies the window label.
                // AppCompat preserves an explicit action bar title across that callback.
                supportActionBar?.title = movedTitle ?: result.title
                pages = result.pages
                memory.version = result.pages.original
                pagesShown = true
                result.pages.onReplaced = { runOnUiThread(::scheduleReload) }
                if (result.pages.isReplaced) {
                    scheduleReload()
                    opened = null
                    return@launch
                }
                if (result.pages.truncated && !memory.limitShown) {
                    memory.limitShown = true
                    showToast(getString(R.string.pdf_viewer_limit, PDF_MAX_PAGES), Toast.LENGTH_LONG)
                }
                binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageSelected(position: Int) {
                        if (!isInFlow) showPageLine(position, result.pages.count)
                    }
                })
                showPages(isContinuous, pendingPlace)
                binding.darkButton.isVisible = true
                binding.searchButton.isVisible = !isSearchInMenu
                tools?.loaded(result.pages.count)
                invalidateOptionsMenu()
                setUpSearch(result.pages)
                if (result.pages.count > 1) offerGoToPage(result.pages.count)
                // A document that has become shorter starts at its first page.
                if (leftAt != null && leftAt in 1 until result.pages.count) continueAt(leftAt)
                opened = null
                // A long one takes a while, and the isolated process does one thing at a time.
                firstPage.await()
                while (result.pages.isDrawing) delay(20)
                hasOutline = withContext(Dispatchers.IO) { result.pages.outline }.isNotEmpty()
                if (hasOutline) tools?.outlineAvailable()
                outlineDialog?.loaded(result.pages.outline, headingNow(result.pages.outline))
                invalidateOptionsMenu()
            } catch (e: CancellationException) {
                throw e
            } catch (_: PdfPasswordNeeded) {
                outlineDialog?.dismissAllowingStateLoss()
                waitingForPassword = true
                showPendingPassword()
            } catch (_: PdfChanged) {
                scheduleReload()
            } catch (e: Exception) {
                // Covers missing data, unreadable files and broken PDFs.
                if (BuildConfig.DEBUG) Log.w("PdfViewer", e)
                outlineDialog?.dismissAllowingStateLoss()
                binding.viewPager.isVisible = false
                setFullscreen(false)
                binding.errorText.setText(when (e) {
                    is PdfUnavailable -> R.string.pdf_viewer_unavailable
                    is PdfStopped -> R.string.pdf_viewer_stopped
                    // Lent by another app for one time, and asked for again after a password or a rotation.
                    is SecurityException -> R.string.pdf_viewer_no_access
                    else -> R.string.pdf_viewer_error
                })
                binding.errorText.isVisible = true
                rememberedPath?.let {
                    withContext(Dispatchers.IO) { PdfPageStore(this@PdfViewerActivity).forgetIfGone(it) }
                }
            } finally {
                opened?.pages?.let { closeInBackground(it) }
            }
        }
    }

    private fun showPendingPassword() {
        if (!waitingForPassword || isFinishing || supportFragmentManager.isStateSaved) return
        waitingForPassword = false
        PdfPasswordDialogFragment.show(isWrong = memory.password != null, this)
    }

    override fun onPassword(text: String) {
        memory.password = text
        load()
    }

    // A search can discover the change after Android has saved the screen. Wait until it can save fresh state.
    private fun scheduleReload() {
        lifecycleScope.launch { lifecycle.withResumed { openReplaced() } }
    }

    /** Discard everything tied to the old contents, including dialogs and a remembered password. */
    private fun openReplaced() {
        if (isFinishing || isDestroyed || reloading) return
        reloading = true
        // A provider that keeps reporting new metadata must not put the screen into a restart loop.
        if (memory.awaitingFreshPage) {
            showToast(R.string.pdf_viewer_error)
            finish()
            return
        }
        memory.awaitingFreshPage = true
        for (dialog in supportFragmentManager.fragments.filterIsInstance<androidx.fragment.app.DialogFragment>()) {
            dialog.dismissAllowingStateLoss()
        }
        memory.apply {
            version = null
            password = null
            link = null
            pageDialog = null
            place = null
            selection = null
            search = null
            limitShown = false
        }
        showToast(R.string.pdf_viewer_replaced)
        recreate()
    }

    /** One page at a time or all below each other, at [place]. */
    private fun showPages(isContinuous: Boolean, place: PdfPlace?) {
        val pages = pages ?: return
        val at = place?.takeIf { it.page < pages.count }
        binding.viewPager.adapter = null
        binding.flow.adapter = null
        binding.viewPager.isVisible = !isContinuous
        binding.flowFrame.isVisible = isContinuous
        if (isContinuous) {
            pendingPlace = null
            binding.flow.shapes = pages.shapes
            binding.flow.adapter = PageAdapter(pages, isInFlow = true)
            at?.let(binding.flow::goTo)
        } else {
            pendingPlace = at
            binding.viewPager.adapter = PageAdapter(pages, isInFlow = false)
            at?.let { binding.viewPager.setCurrentItem(it.page, false) }
        }
    }

    private fun placeNow(): PdfPlace? = when {
        pages == null -> pendingPlace
        isInFlow -> binding.flow.place
        else -> pendingPlace?.takeIf { it.page == pageNow } ?: shownPage?.placeOn(pageNow) ?: PdfPlace(pageNow, 1f, 0.5f, 0.5f)
    }

    private var modeJob: Job? = null

    private fun setContinuous(on: Boolean) {
        val pages = pages ?: return
        val place = placeNow()
        // The last choice counts, not the one whose pages take longer.
        modeJob?.cancel()
        modeJob = lifecycleScope.launch {
            if (on) withContext(Dispatchers.IO) { pages.shapes }
            showPages(on, place)
            // The whole page was there: as wide as the screen it begins at its top.
            if (on && place != null && place.zoom <= 1f) goToPage(place.page + 1)
            showPageLine(place?.page ?: 0, pages.count)
        }
    }

    private fun dressViewer() {
        window.setBackgroundDrawable(ColorDrawable(getColorByAttr(android.R.attr.colorBackground)))
        drawToTheEdge()
        binding.toolbar.layoutParams.height = dpToDimensionPixelSize(48)
        tools = PdfTools(binding, ::choosePage, ::more)
    }

    private fun choosePage() {
        val count = pages?.count ?: return
        if (count == 1 && hasOutline) return PdfOutlineDialogFragment.show(this)
        if (!hasOutline) return GoToPageDialogFragment.show(pageNow + 1, count, this)
        val sheet = LibrarySheet(this, R.string.pdf_viewer_page_label, R.drawable.video_chapters_line_icon_24dp)
        sheet.group(R.string.pdf_tool_reading, R.drawable.document_icon_white_24dp, listOf(
            Action(R.string.pdf_viewer_go_to_page, R.drawable.document_icon_white_24dp) {
                GoToPageDialogFragment.show(pageNow + 1, count, this)
            },
            Action(R.string.pdf_viewer_outline, R.drawable.video_chapters_line_icon_24dp) { PdfOutlineDialogFragment.show(this) }
        ))
        sheet.show()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) tools?.touch()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_BACK) tools?.key()
        return super.dispatchKeyEvent(event)
    }

    /** Before the document is there, so that the screen does not start light. */
    private fun setUpDarkPages() {
        val button = binding.darkButton
        // With a large font the page line needs the room of the labels, on a phone sooner.
        if (tools == null) for (bare in listOf(binding.searchButton, button)) {
            bare.cornerRadius = dpToDimensionPixelSize(13)
            bare.backgroundTintList = android.content.res.ColorStateList.valueOf(
                getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHigh)
            )
            if (resources.configuration.fontScale <= 1.3f) continue
            bare.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            IconLabelButton(bare).showLabel(false)
        }
        button.contentDescription = getString(R.string.pdf_viewer_dark_pages)
        button.setOnClickListener { Settings.PDF_DARK_PAGES.putValue(!Settings.PDF_DARK_PAGES.valueCompat) }
        Settings.PDF_DARK_PAGES.observe(this) { dark ->
            button.markPaper(dark)
            ViewCompat.setStateDescription(
                button, getString(if (dark) R.string.audio_sound_on else R.string.audio_sound_off)
            )
            val ground = when {
                dark -> ContextCompat.getColor(this, R.color.pdf_viewer_background_dark)
                Settings.isNewDesign -> getColorByAttr(android.R.attr.colorBackground)
                else -> ContextCompat.getColor(this, R.color.pdf_viewer_background)
            }
            binding.viewPager.setBackgroundColor(ground)
            binding.flowFrame.setBackgroundColor(ground)
            // The page itself stays as it was drawn; only the way to the screen turns light into dark, pictures too.
            pageFilter = if (dark) ColorMatrixColorFilter(DARK_PAGES) else null
            pageViews.forEach { it.colorFilter = pageFilter }
        }
    }

    private fun showPageLine(position: Int, count: Int) {
        val full = getString(R.string.pdf_viewer_page_format, position + 1, count)
        if (binding.toolbar.subtitle == full) return
        if (tools != null) {
            val numbers = String.format(resources.configuration.locales[0], "%d/%d", position + 1, count)
            (binding.toolbar as PdfToolbar).page(numbers, full)
            return
        }
        val compact = resources.configuration.run { fontScale > 1.15f && screenWidthDp < 600 }
        val numbers = String.format(resources.configuration.locales[0], "%d/%d", position + 1, count)
        binding.toolbar.subtitle = if (compact) numbers else full
        val line = binding.toolbar.children.last { it is TextView } as TextView
        line.contentDescription = full
        // At the page limit leave the digits all the space of the subtitle.
        if (compact && count >= 10_000) {
            line.textSize = 12f
            line.letterSpacing = 0f
            line.setCompoundDrawablesRelative(null, null, null, null)
        } else if (count > 1 && line.compoundDrawablesRelative[2] == null) {
            val arrow = AppCompatResources.getDrawable(this, R.drawable.expand_more_icon_24dp)!!.mutate().apply {
                setBounds(0, 0, line.lineHeight, line.lineHeight)
                setTintList(line.textColors)
            }
            line.setCompoundDrawablesRelative(null, null, arrow, null)
        }
        // Keep the spoken line. Only the visible text needs a shorter notation when both numbers
        // do not fit with the words, the arrow and the actions in the available width.
        line.doOnNextLayout {
            if (line.contentDescription == full && (line.layout?.getEllipsisCount(0) ?: 0) > 0) {
                // With two five-digit numbers at large type even the arrow may have to give way.
                if (line.paint.measureText(numbers) > line.width - line.compoundPaddingLeft - line.compoundPaddingRight) {
                    line.setCompoundDrawablesRelative(null, null, null, null)
                }
                line.text = numbers
            }
        }
        line.requestLayout()
    }

    /** The page line is a thin line of text, so the whole bar beside the close button takes the tap. */
    private fun offerGoToPage(count: Int) {
        // The bar makes its line of text only with the first text.
        showPageLine(pageNow, count)
        // FOCUSABLE_AUTO for clickable views is API 26+; on 24–25 the bar must be focusable for D-pad/keyboard.
        binding.toolbar.isFocusable = true
        binding.toolbar.setOnClickListener {
            GoToPageDialogFragment.show(pageNow + 1, count, this)
        }
        ViewCompat.replaceAccessibilityAction(
            binding.toolbar, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            getString(R.string.pdf_viewer_go_to_page), null
        )
    }

    /** The page alone, without a bar of Ordo's or of the system's; a tap on the page brings them back. */
    private fun setFullscreen(on: Boolean) {
        binding.bars.isVisible = !on
        fullscreenBack.isEnabled = on
        tools?.reveal()
        WindowCompat.getInsetsController(window, binding.root).run {
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun openSearch() {
        setFullscreen(false)
        search?.open()
    }

    private fun setUpSearch(pages: PdfPages) {
        val search = PdfSearch(
            binding.findBar, lifecycleScope, pages, { pageNow }, ::showFound, { searchBack.isEnabled = it }
        )
        this.search = search
        pendingSearch?.let(search::restore)
        pendingSearch = null
    }

    /** Marks what is found on the pages that are there, and goes to [hit]. */
    private fun showFound(hit: PdfHit?) {
        if (hit != null) {
            if (isInFlow) hit.rows.firstOrNull()?.let { binding.flow.reveal(hit.page, it) }
            else if (hit.page != pageNow) goToPage(hit.page + 1)
        }
        for (view in pageViews) {
            showFound(view)
            if (hit != null && !isInFlow && view.tag == hit.page) hit.rows.firstOrNull()?.let(view::reveal)
        }
    }

    private fun showFound(view: PdfPageView) {
        val search = search ?: return
        val page = view.tag as? Int ?: return
        view.showFound(search.boxesOn(page), search.current?.takeIf { it.page == page })
    }

    private val shownPage get() = pageViews.find { it.tag == pageNow }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val count = pages?.count ?: return super.onKeyDown(keyCode, event)
        // The bars keep their own keys: a field its cursor, a row of buttons its arrows.
        if ((binding.bars.hasFocus() || tools?.focused == true) && !(event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_F)) return super.onKeyDown(keyCode, event)
        val page = pageNow
        val isMirrored = binding.root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        if (isInFlow) when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> return true.also { binding.flow.turn(1) }
            KeyEvent.KEYCODE_PAGE_UP -> return true.also { binding.flow.turn(-1) }
            KeyEvent.KEYCODE_DPAD_DOWN -> return true.also { binding.flow.turn(1, step = true) }
            KeyEvent.KEYCODE_DPAD_UP -> if (binding.flow.canScrollVertically(-1)) return true.also { binding.flow.turn(-1, step = true) }
        }
        val target = when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> page + 1
            KeyEvent.KEYCODE_PAGE_UP -> page - 1
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (isMirrored) page - 1 else page + 1
            KeyEvent.KEYCODE_DPAD_LEFT -> if (isMirrored) page + 1 else page - 1
            KeyEvent.KEYCODE_MOVE_HOME -> 0
            KeyEvent.KEYCODE_MOVE_END -> count - 1
            else -> null
        }
        when {
            target != null -> goToPage(target.coerceIn(0, count - 1) + 1)
            keyCode == KeyEvent.KEYCODE_F11 -> setFullscreen(binding.bars.isVisible)
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_F -> openSearch()
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_A -> shownPage?.selectAll()
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_C -> if (shownPage?.copySelection() != true) return super.onKeyDown(keyCode, event)
            keyCode == KeyEvent.KEYCODE_ESCAPE && onBackPressedDispatcher.hasEnabledCallbacks() -> onBackPressedDispatcher.onBackPressed()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private val partJobs = mutableMapOf<PdfPageView, Job>()

    private val pageHost = object : PdfPageView.Host {
        override fun onPageTap() {
            if (tools?.restoreOnTap() != true) setFullscreen(binding.bars.isVisible)
        }

        override fun followLink(view: PdfPageView, x: Float, y: Float): Boolean {
            val page = view.tag as? Int ?: return false
            // A finger is wider than a line of text.
            val roomX = dpToDimensionPixelSize(8) / view.width.toFloat()
            val link = pages?.links(page)?.firstOrNull {
                RectF(it.place).apply { inset(-roomX, -roomX * view.width / view.height) }.contains(x, y)
            } ?: return false
            if (link.page != null) jumpTo(link.page) else PdfLinkDialogFragment.show(link.address!!, this@PdfViewerActivity)
            return true
        }

        override fun askForPart(view: PdfPageView, part: PdfPart) {
            val page = view.tag as? Int ?: return
            val pages = pages ?: return
            partJobs.remove(view)?.cancel()
            partJobs[view] = lifecycleScope.launch {
                val job = coroutineContext[Job] ?: return@launch
                val picture = withContext(Dispatchers.IO) { pages.render(page, part) { job.isActive } }
                if (picture != null && view.tag == page) view.showPart(part, picture)
            }
        }

        override fun askForText(view: PdfPageView, use: (PdfText) -> Unit) {
            val page = view.tag as? Int ?: return
            val pages = pages ?: return
            lifecycleScope.launch {
                val text = withContext(Dispatchers.IO) { pages.text(page) }
                if (view.tag != page) return@launch
                when {
                    text == null -> showToast(R.string.pdf_viewer_text_error)
                    text.isBlank -> showToast(R.string.pdf_viewer_no_text)
                    else -> use(text)
                }
            }
        }

        override fun onSelectionChange(isSelected: Boolean) {
            selectionBack.isEnabled = isSelected
            tools?.selecting = isSelected
            if (isSelected) tools?.reveal()
        }

        override fun copy(text: String) {
            if (!isConfidential) return clipboardManager.copyText(text, this@PdfViewerActivity)
            // No preview of it on the screen, and a mark for keyboards that keep a history.
            val clip = ClipData.newPlainText(null, text)
            clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
            clipboardManager.setPrimaryClip(clip)
            showToast(R.string.video_info_copied)
        }
    }

    /** To a page the document leads to, with a way back. */
    internal fun jumpTo(page: Int) {
        val from = pageNow
        if (page == from) return
        goToPage(page + 1)
        resumeNotice = Snackbar.make(binding.root, getString(R.string.pdf_viewer_page_format, page + 1, pages?.count ?: 0), RESUME_NOTICE_MS)
            .setAction(getString(R.string.pdf_viewer_back_to_page_format, from + 1)) { goToPage(from + 1) }.also { notice ->
                tools?.let { notice.setAnchorView(it.anchor) }
                notice.show()
            }
    }

    /** Null until it was read, for which the main thread does not wait. */
    internal val outline: List<PdfHeading>? get() = if (hasOutline) pages?.outline else null

    /** The heading one reads under, or -1. */
    internal fun headingNow(headings: List<PdfHeading>): Int = headings.indexOfLast { it.page != null && it.page <= pageNow }

    // Material holds one that waits for another to go only weakly: a garbage collection meanwhile, and it never shows.
    private var resumeNotice: Snackbar? = null

    private fun continueAt(position: Int) {
        goToPage(position + 1)
        resumeNotice = Snackbar.make(
            binding.root, getString(R.string.pdf_viewer_resume_notice_format, position + 1), RESUME_NOTICE_MS
        ).setAction(R.string.music_resume_from_start) { goToPage(1) }.also { notice ->
            tools?.let { notice.setAnchorView(it.anchor) }
            notice.show()
        }
    }

    // Queued on the store thread so several stops keep order and a later read waits; the main thread stays free.
    private fun savePage(position: Int) {
        val path = rememberedPath ?: return
        PdfShelf(applicationContext).leave(path, position, pages?.count ?: return)
    }

    /** For TalkBack: which page it is, what it says, and what a tap does. */
    private fun describe(view: PdfPageView, position: Int) {
        val pages = pages ?: return
        val page = getString(R.string.pdf_viewer_page_format, position + 1, pages.count)
        view.contentDescription = page
        ViewCompat.replaceAccessibilityAction(
            view, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK, getString(R.string.pdf_viewer_toggle_bars), null
        )
        val accessibility = getSystemService(AccessibilityManager::class.java)
        if (accessibility?.isTouchExplorationEnabled != true) return
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) { pages.text(position)?.takeUnless { it.isBlank }?.plain() }
            if (view.tag == position && text != null && !view.canRetry) view.contentDescription = "$page\n$text"
        }
    }

    override fun goToPage(page: Int) {
        if (pages == null) pendingPlace = PdfPlace(page - 1, 1f, 0.5f, 0.5f)
        else if (isInFlow) binding.flow.goToPage(page - 1) else binding.viewPager.setCurrentItem(page - 1, false)
    }

    private fun openPdf(uri: Uri): OpenedPdf {
        val title = displayName(uri)
        fun pathVersion() = rememberedPath?.let { name ->
            runCatching {
                val attrs = Paths.get(URI.create(name)).readAttributes(BasicFileAttributes::class.java)
                PdfVersion(attrs.size(), attrs.lastModifiedTime().to(java.util.concurrent.TimeUnit.NANOSECONDS), attrs.fileKey())
            }.getOrNull()
        }
        val before = pathVersion()
        val file = contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("Cannot open PDF URI")
        // A provider can give us a descriptor without a path. Never reopen a one-time grant just to check it.
        fun version(): PdfVersion? = if (before != null) pathVersion() else runCatching {
            val stat = android.system.Os.fstat(file.fileDescriptor)
            val time = if (android.os.Build.VERSION.SDK_INT >= 27) {
                stat.st_mtim.tv_sec * 1_000_000_000L + stat.st_mtim.tv_nsec
            } else stat.st_mtime * 1_000_000_000L
            PdfVersion(stat.st_size, time, stat.st_dev to stat.st_ino)
        }.getOrNull()
        val current = version()
        if (before != null && current != null && (current != before || memory.version?.let { it != current } == true)) {
            file.close()
            throw PdfChanged()
        }
        val client = if (isVaultDocument()) PdfClient.vault(this) else PdfClient.get(this)
        return OpenedPdf(title, client.open(file, memory.password, ::version, current ?: before))
    }

    private class PdfChanged : Exception()

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) return it.getString(0) }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) Log.w("PdfViewer", e)
        }
        return Uri.decode(uri.lastPathSegment.orEmpty()).substringAfterLast('/')
    }

    override fun onStart() {
        super.onStart()

        // Do not clear the leave time here. A recreate in the background also runs onStart, and
        // clearing it would let the following onStop start the two minutes over.
        if (!isVaultDocument()) {
            vaultStoppedAt = 0L
            return
        }
        val timeout = vaultViewerTimeoutMillis(BuildConfig.DEBUG, debugVaultTimeoutOverride())
        if (vaultViewerTimedOut(vaultStoppedAt, SystemClock.elapsedRealtime(), timeout)) {
            vaultStoppedAt = 0L
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        showPendingPassword()

        if (hasWindowFocus()) markVaultInFront()
        pages?.let { document -> lifecycleScope.launch(Dispatchers.IO) { document.stillCurrent() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) markVaultInFront()
    }

    override fun onStop() {
        super.onStop()

        // A rotation must not count as leaving. A debug timeout of 0 would otherwise close on rotate.
        vaultStoppedAt = vaultLeaveOnStop(
            isVault = isVaultDocument(),
            finishing = isFinishing,
            changingConfigurations = isChangingConfigurations,
            inFront = vaultInFront,
            stoppedAt = vaultStoppedAt,
            now = SystemClock.elapsedRealtime()
        )
        vaultInFront = false
        if (pages?.isReplaced == false && !reloading) savePage(pageNow)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putLong(STATE_VAULT_STOPPED_AT, vaultStoppedAt)
        outState.putBoolean(STATE_OWN_START, isOwnStart)
        movedPath?.let { outState.putString(STATE_PATH, it) }
        outState.putBoolean(STATE_FULLSCREEN, fullscreenBack.isEnabled)
        outState.putBoolean(STATE_PAGES_SHOWN, pagesShown || pages != null)
        if (reloading) return
        memory.place = placeNow()
        memory.selection = shownPage?.let { page -> page.selectedRange?.let { (start, end) -> PdfSelection(page.tag as Int, start, end) } }
            ?: pendingSelection
        memory.search = search?.state ?: pendingSearch
        if (!isVaultDocument()) outState.putParcelable(STATE_PLACE, memory.place)
        if (!isConfidential) {
            outState.putParcelable(STATE_SELECTION, memory.selection)
            outState.putParcelable(STATE_SEARCH, memory.search)
        }
    }

    /** Ordo's own open-cache copy of an archive entry, not a user folder that happens to be named open_cache. */
    private fun isOwnOpenCachePath(pathUri: String): Boolean {
        // Resolving the path touches the storage, and this runs in onCreate: only for the few that can be meant.
        if ("/${AppPrivateStorage.OPEN_CACHE_DIRECTORY}/" !in pathUri) return false
        val path = try {
            val uri = URI.create(pathUri)
            if (uri.scheme != "file") return false
            File(uri).path
        } catch (e: Exception) {
            return false
        }
        return AppPrivateStorage.isInsideOpenCache(path, AppPrivateStorage.openCache(this))
    }

    // The same rule as AudioPlayerActivity: a caller never gets to point Ordo at a file through Ordo's own access.
    private fun isAllowedExternalUri(uri: Uri): Boolean {
        val authority = uri.authority
        return uri.scheme == ContentResolver.SCHEME_CONTENT
            && !authority.isNullOrEmpty()
            // "userId@authority" would slip past the own-authority check.
            && '@' !in authority
            && !isOwnAuthority(authority)
            && intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
    }

    private fun isOwnAuthority(authority: String): Boolean =
        authority.startsWith(BuildConfig.APPLICATION_ID)
            || authority.startsWith(packageName)

    private fun markVaultInFront() {
        if (isFinishing) return
        vaultInFront = true
        vaultStoppedAt = 0L
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)
        menuInflater.inflate(R.menu.pdf_viewer, menu)
        if (tools == null) menu.add(0, R.id.pdf_more, 0, R.string.file_list_selection_more)
            .setIcon(AppCompatResources.getDrawable(this, R.drawable.more_vertical_icon_white_24dp)!!.mutate().apply {
                setTint(getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
            })
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_show_in_folder)?.isVisible = pdfFolderPath() != null
        // Read by load() before it asks for this menu again: here nothing may wait for the document.
        menu.findItem(R.id.action_outline)?.isVisible = hasOutline
        menu.findItem(R.id.action_find)?.isVisible = isSearchInMenu && pages != null
        menu.findItem(R.id.action_continuous)?.run {
            isVisible = (pages?.count ?: 0) > 1
            isChecked = Settings.PDF_CONTINUOUS.valueCompat
        }
        if (pages != null) menu.forEach { it.isVisible = it.itemId == R.id.pdf_more }
        else menu.findItem(R.id.pdf_more)?.isVisible = false
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.pdf_more -> { more(); true }
            R.id.action_home -> {
                startActivitySafe(android.content.Intent(this, PdfLauncherActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
                true
            }
            R.id.action_open_ordo -> {
                goHome(this)
                true
            }
            R.id.action_settings -> {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_PDF))
                true
            }
            R.id.action_show_in_folder -> {
                pdfFolderPath()?.let { startActivitySafe(FileListActivity.createShowInFolderIntent(it)) }
                true
            }
            R.id.action_find -> {
                openSearch()
                true
            }
            R.id.action_outline -> {
                PdfOutlineDialogFragment.show(this)
                true
            }
            R.id.action_continuous -> {
                Settings.PDF_CONTINUOUS.putValue(!item.isChecked)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    /** Only a trusted local document can be pinned or leave the viewer. Recheck after the menu was opened. */
    private fun withPublicFile(block: (Path) -> Unit) {
        val uri = documentUri?.takeIf { it.scheme == "file" && !isConfidential } ?: return
        lifecycleScope.launch {
            if (withContext(Dispatchers.IO) { File(uri).isPublicPdfFile() } && documentUri == uri && !isConfidential) {
                block(Paths.get(uri))
            } else showToast(R.string.file_open_unavailable)
        }
    }

    private fun more() {
        val count = pages?.count ?: return
        val uri = documentUri?.takeIf { it.scheme == "file" && !isConfidential }
        lifecycleScope.launch {
            val shelf = PdfShelf(this@PdfViewerActivity)
            val pinned = withContext(Dispatchers.IO) {
                uri?.takeIf { File(it).isPublicPdfFile() }?.let { shelf.pins.read(it.toString()) != null }
            }
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return@launch
            val local = pinned != null && uri == documentUri && !isConfidential
            val sheet = LibrarySheet(this@PdfViewerActivity)
            val reading = buildList {
                if (isSearchInMenu) add(Action(R.string.pdf_tool_find, R.drawable.search_icon_control_normal_24dp, ::openSearch))
                if (hasOutline && tools == null) add(Action(R.string.pdf_viewer_outline, R.drawable.video_chapters_line_icon_24dp) {
                    PdfOutlineDialogFragment.show(this@PdfViewerActivity)
                })
            }
            val full = Action(R.string.pdf_tool_fullscreen, R.drawable.video_aspect_ratio_line_icon_24dp) { setFullscreen(true) }
            sheet.group(R.string.pdf_tool_reading, R.drawable.document_icon_white_24dp, reading, full) {
                if (count > 1) pdfChoice(this@PdfViewerActivity, PdfChoice.READING, isInFlow) {
                    Settings.PDF_CONTINUOUS.putValue(it)
                }
                pdfChoice(this@PdfViewerActivity, PdfChoice.PAPER, Settings.PDF_DARK_PAGES.valueCompat) {
                    Settings.PDF_DARK_PAGES.putValue(it)
                }
            }
            sheet.group(R.string.video_more_file, R.drawable.document_icon_white_24dp, buildList {
                if (local) {
                    add(Action(if (pinned == true) R.string.pdf_unpin else R.string.pdf_pin, R.drawable.pdf_pin_24dp) {
                        withPublicFile { shelf.pin(listOf(it.toUri().toString()), pinned != true) }
                    })
                    add(Action(R.string.share, R.drawable.share_line_icon_24dp) {
                        withPublicFile { FileJobService.share(listOf(it), listOf(MimeType.PDF), this@PdfViewerActivity) }
                    })
                }
                if (!isConfidential && pdfFolderPath() != null) add(Action(R.string.pdf_tool_folder, R.drawable.video_folder_line_icon_24dp) {
                    pdfFolderPath()?.let { startActivitySafe(FileListActivity.createShowInFolderIntent(it)) }
                })
            })
            sheet.group(R.string.apps_open, R.drawable.open_with_line_icon_24dp, buildList {
                if (local) add(Action(R.string.pdf_tool_open_with, R.drawable.open_with_line_icon_24dp) {
                    withPublicFile { startActivitySafe(it.createOpenIntent(MimeType.PDF).withChooser()) }
                })
                add(Action(R.string.pdf_tool_start, R.drawable.settings_home_icon_white_24dp) {
                    startActivitySafe(Intent(this@PdfViewerActivity, PdfLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    finish()
                })
                add(Action(R.string.settings_title, R.drawable.settings_line_icon_24dp) {
                    startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_PDF))
                })
                add(Action(R.string.text_open_ordo, R.mipmap.launcher_icon) { goHome(this@PdfViewerActivity) })
            })
            sheet.show()
        }
    }

    private fun pdfFolderPath(): Path? =
        rememberedPath?.let { runCatching { Paths.get(URI.create(it)) }.getOrNull() }
            ?.takeUnless { it.isArchivePath }

    internal fun coverForVault() {
        binding.root.visibility = View.INVISIBLE
    }

    internal fun finishVaultMove(moved: Boolean) {
        if (binding.root.visibility != View.INVISIBLE || isFinishing) return
        if (moved) {
            rememberedPath = null
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            finish()
        } else {
            binding.root.visibility = View.VISIBLE
        }
    }

    // Outlives the screen: closing waits for the page that is still being drawn.
    @OptIn(DelicateCoroutinesApi::class)
    private fun closeInBackground(document: PdfPages) {
        GlobalScope.launch(Dispatchers.IO) { document.close() }
    }

    override fun onDestroy() {
        TextEditorActivity.unregisterPdf(this)
        super.onDestroy()

        pages?.let(::closeInBackground)
    }

    // Strings only: building the path of a content: URI queries its app on the main thread (onCreate, onStart, onStop).
    private fun vaultUris(): List<String?> = intent.extraPathUriStrings

    internal fun isVaultDocument(): Boolean = intent.extraPathUriStrings.any { isVaultContentUri(it, packageName) }

    /** The page is there: where it was and what was selected on it come back. */
    private fun onDrawn(view: PdfPageView, page: Int) {
        if (!reloading) memory.awaitingFreshPage = false
        pendingPlace?.takeIf { it.page == page }?.let {
            pendingPlace = null
            view.goTo(it)
        }
        pendingSelection?.takeIf { it.page == page }?.let {
            pendingSelection = null
            view.select(it.start, it.end)
        }
        view.placeChanged()
    }

    private class OpenedPdf(val title: String, val pages: PdfPages)

    /** What a rotation keeps and the end of the process forgets. Nothing writes it down. */
    internal class Memory : ViewModel() {
        @Volatile var path: String? = null
        var password: String? = null
        var place: PdfPlace? = null
        var selection: PdfSelection? = null
        var search: PdfSearch.State? = null
        /** The address that is asked about. */
        var link: String? = null
        var version: PdfVersion? = null
        var pageDialog: GoToPageDialogFragment.Args? = null
        var limitShown = false
        var awaitingFreshPage = false
    }

    private inner class PageAdapter(private val pages: PdfPages, private val isInFlow: Boolean) :
        RecyclerView.Adapter<PageAdapter.ViewHolder>() {
        override fun getItemCount(): Int = pages.count

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
            ViewHolder(
                PdfPageView(parent.context, pageHost, isInFlow).apply {
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    colorFilter = pageFilter
                }
            )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.renderJob?.cancel()
            val view = holder.view
            view.setImageDrawable(null)
            view.tag = position
            view.colorFilter = pageFilter
            pageViews += view
            showFound(view)
            describe(view, position)
            render(holder, position, retry = false)
        }

        private fun render(holder: ViewHolder, position: Int, retry: Boolean) {
            val view = holder.view
            val metrics = resources.displayMetrics
            holder.renderJob = lifecycleScope.launch {
                val renderJob = coroutineContext[Job] ?: return@launch
                val bitmap = withContext(Dispatchers.IO) {
                    pages.render(position, metrics.widthPixels, metrics.heightPixels, isInFlow, retry) { renderJob.isActive }
                }
                firstPage.complete(Unit)
                if (renderJob.isActive && view.tag == position) {
                    view.setImageBitmap(bitmap)
                    if (bitmap != null) onDrawn(view, position)
                    if (bitmap == null && !pages.isReplaced) {
                        val message = getString(R.string.pdf_viewer_page_error_format, position + 1)
                        view.offerRetry(message) {
                            if (view.tag == position) {
                                describe(view, position)
                                render(holder, position, retry = true)
                            }
                        }
                        showToast(message, Toast.LENGTH_LONG)
                    }
                } else {
                    bitmap?.recycle()
                }
            }
        }

        override fun onViewRecycled(holder: ViewHolder) {
            super.onViewRecycled(holder)

            holder.renderJob?.cancel()
            holder.renderJob = null
            partJobs.remove(holder.view)?.cancel()
            holder.view.tag = null
            holder.view.setImageDrawable(null)
            pageViews -= holder.view
        }

        inner class ViewHolder(val view: PdfPageView) : RecyclerView.ViewHolder(view) {
            var renderJob: Job? = null
        }
    }
}

/**
 * The bitmap size for one page at [targetWidth]. A very tall page (a plan, a poster) would need hundreds of
 * megabytes at that width and end in an OutOfMemoryError, so the size is capped at [maxPixels].
 */
internal fun pdfRenderSize(
    pageWidth: Int, pageHeight: Int, targetWidth: Int, maxPixels: Long = PDF_MAX_PIXELS
): Pair<Int, Int> {
    val width = targetWidth.toLong().coerceAtLeast(1)
    val height = (width * pageHeight / pageWidth.coerceAtLeast(1)).coerceAtLeast(1)
    // Also no side that the graphics chip refuses: a page can be a thread, a million times as long as wide.
    val scale = minOf(1.0, Math.sqrt(maxPixels.toDouble() / width / height), PDF_MAX_SIDE.toDouble() / maxOf(width, height))
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}

/**
 * The width a page fills when it fits the screen. In landscape an upright page fits the height, a third of the
 * width: twice the screen width made a 16 MP (64 MB) bitmap per page on the A15 where 3 MP show the same.
 */
internal fun pdfFitWidth(pageWidth: Int, pageHeight: Int, screenWidth: Int, screenHeight: Int): Int =
    minOf(screenWidth.toLong(), screenHeight.toLong() * pageWidth / pageHeight.coerceAtLeast(1))
        .toInt().coerceAtLeast(1)

private const val PDF_MAX_SIDE = 8192

private const val STATE_PATH = "pdf_path"
private const val STATE_OWN_START = "own_start"
private const val STATE_PAGES_SHOWN = "pages_shown"
private const val STATE_FULLSCREEN = "fullscreen"
private const val STATE_SEARCH = "search"
private const val STATE_PLACE = "place"
private const val STATE_SELECTION = "selection"

private val INVERTED = floatArrayOf(
    -1f, 0f, 0f, 0f, 255f,
    0f, -1f, 0f, 0f, 255f,
    0f, 0f, -1f, 0f, 255f,
    0f, 0f, 0f, 1f, 0f
)

/** Half a turn of the hue at the same brightness, the hue-rotate(180deg) of https://www.w3.org/TR/filter-effects-1/ */
private val HUE_TURNED = floatArrayOf(
    -0.574f, 1.43f, 0.144f, 0f, 0f,
    0.426f, 0.43f, 0.144f, 0f, 0f,
    0.426f, 1.43f, -0.856f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f
)

/** Light and dark change places, and the turn takes the hues back to what they were: a blue link stays blue. */
private val DARK_PAGES by lazy { ColorMatrix().apply { setConcat(ColorMatrix(HUE_TURNED), ColorMatrix(INVERTED)) } }

// Longer than LENGTH_LONG: the action is read before it is tapped.
private const val RESUME_NOTICE_MS = 6_000
