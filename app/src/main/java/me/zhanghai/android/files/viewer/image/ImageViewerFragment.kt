/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.image

import android.app.Dialog
import android.content.Intent
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.ProgressBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.databinding.ImageViewerFragmentBinding
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeClipboard
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.showImageExportDialog
import me.zhanghai.android.files.editor.image.showRecipePasteDialog
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.RecipeBatchTarget
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.DepthPageTransformer
import me.zhanghai.android.files.ui.IconLabelButton
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.fitIconLabels
import me.zhanghai.android.files.ui.setGlassAmount
import me.zhanghai.android.files.ui.setUpGlass
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableListParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.createSendImageIntent
import me.zhanghai.android.files.util.extraPathList
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getStateOrNull
import me.zhanghai.android.files.util.mediumAnimTime
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.ownPath
import me.zhanghai.android.files.viewer.trashFailedDialog
import me.zhanghai.android.files.trash.bind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlin.math.abs

class ImageViewerFragment : Fragment(), ConfirmDeleteDialogFragment.Listener {
    private val editImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && ::adapter.isInitialized) {
            adapter.notifyItemChanged(binding.viewPager.currentItem)
            loadCurrentRecipe()
            requireActivity().invalidateOptionsMenu()
        }
    }
    private val args by args<Args>()
    private val argsPaths by lazy { args.intent.extraPathList }
    private val pathsModel by viewModels<ImageViewerPathsViewModel>()
    private val editedShareModel by viewModels<EditedShareViewModel>()

    private lateinit var paths: MutableList<Path>

    /** Elapsed realtime when a vault image left the screen, or 0 while it is visible. */
    private var vaultStoppedAt = 0L

    /** True after the window was focused. A background recreate never sets this, so its onStop keeps [vaultStoppedAt]. */
    private var vaultInFront = false

    private val vaultFocusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
        if (hasFocus) markVaultInFront()
    }

    private lateinit var binding: ImageViewerFragmentBinding

    /** The views' looks in the new design; null in the classic one. */
    private var design: ImageViewerDesign? = null

    private var systemBarsVisible: Boolean? = null
    private var currentRecipe: EditRecipe? = null
    private var recipeLoadJob: Job? = null
    private var shareJob: Job? = null
    private var shareChoiceDialog: Dialog? = null
    private var shareOptionsDialog: Dialog? = null
    private var shareProgressDialog: Dialog? = null

    private lateinit var adapter: ImageViewerAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        vaultStoppedAt = savedInstanceState?.getLong(STATE_VAULT_STOPPED_AT) ?: 0L
        // The model outlives a rotation. Its list wins over the state saved before the delete finished.
        // State is saved only after a delete, so a restore after process death often has none.
        pathsModel.ensure(restoredImageViewerPaths(savedInstanceState?.getStateOrNull<State>()?.paths, argsPaths))
        paths = pathsModel.paths.value.orEmpty().toMutableList()

        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        ImageViewerFragmentBinding.bind(
            inflater.inflate(
                if (Settings.isNewDesign) R.layout.image_viewer_fragment_design else R.layout.image_viewer_fragment,
                container, false
            )
        )
            .also { binding = it }
            .root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        if (paths.isEmpty() && !pathsModel.trashUndo.state.value!!.keepsViewerOpen) {
            // TODO: Show a toast.
            finish()
            return
        }

        val activity = activity as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        val insetsController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        // The immersive viewer is dark even when the device uses the light theme.
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            // Stable insets keep the toolbar still while transient system bars appear and disappear.
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.appBarLayout.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            val margin = resources.getDimensionPixelSize(if (design != null) R.dimen.phi_13 else R.dimen.image_viewer_bar_margin)
            binding.bottomBar.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = margin + bars.left
                rightMargin = margin + bars.right
                bottomMargin = margin + bars.bottom
            }
            fitBottomBar()
            // The status bar alone: on API 24-29 systemBars() includes the caption bar, which never counts as visible.
            val visible = insets.isVisible(WindowInsetsCompat.Type.statusBars())
            if (systemBarsVisible != visible) {
                systemBarsVisible = visible
                binding.appBarLayout.animate()
                    .alpha(if (visible) 1f else 0f)
                    .translationY(if (visible) 0f else -binding.appBarLayout.bottom.toFloat())
                    .setDuration(mediumAnimTime.toLong())
                    .setInterpolator(FastOutSlowInInterpolator())
                    .start()
                binding.bottomBar.animate()
                    .alpha(if (visible) 1f else 0f)
                    .translationY(if (visible) 0f else (binding.root.height - binding.bottomBar.top).toFloat())
                    .setDuration(mediumAnimTime.toLong())
                    .setInterpolator(FastOutSlowInInterpolator())
                    .start()
                design?.onBarsVisible(visible, mediumAnimTime.toLong())
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
        binding.root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) fitBottomBar()
        }
        insetsController.show(WindowInsetsCompat.Type.systemBars())
        setUpGlassBars()
        adapter = ImageViewerAdapter(
            viewLifecycleOwner,
            listener = {
                if (systemBarsVisible == false) {
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                } else {
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                }
            },
            gainmapListener = { path, hasGainmap ->
                if (paths.getOrNull(binding.viewPager.currentItem) == path) {
                    setDisplayedImageHasGainmap(hasGainmap)
                }
            },
            loadedListener = { countShown() }
        ).apply {
            replace(paths)
        }
        // The "Edited" chip sits just above the glass bar, wherever the bar ends up (3-button navigation, a taskbar).
        val barsLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val bar = binding.bottomBar
            val margin = binding.root.height - (design?.barsTop ?: bar.top) + resources.getDimensionPixelSize(R.dimen.image_viewer_bar_margin) / 2
            if (bar.top <= 0 || margin == adapter.editedChipBottomMargin) return@OnLayoutChangeListener
            adapter.editedChipBottomMargin = margin
            (binding.viewPager.getChildAt(0) as? ViewGroup)?.children?.forEach { page ->
                page.findViewById<View>(R.id.editedChip)?.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = margin }
            }
        }
        binding.bottomBar.addOnLayoutChangeListener(barsLayoutListener)
        // In the new design the film strip lies between the bar and the chip.
        binding.root.findViewById<View>(R.id.filmStrip)?.addOnLayoutChangeListener(barsLayoutListener)
        binding.viewPager.apply {
            // 1 is the default for the old androidx.viewpager.widget.ViewPager.
            offscreenPageLimit = 1
            // The pager's list keeps two pages that left the screen as they are, pictures included; with 0 they are
            // recycled at once and give their picture up. Coming back to one loads it from Coil's cache.
            (getChildAt(0) as? RecyclerView)?.setItemViewCacheSize(0)
            adapter = this@ImageViewerFragment.adapter
            // ViewPager saves its position and will restore it later.
            setCurrentItem(args.position, false)
            setPageTransformer(DepthPageTransformer)
            // A rename swaps the page and the pager takes the focus; its default highlight greyed the whole picture.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getChildAt(0).defaultFocusHighlightEnabled = false
            }
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    if (position !in paths.indices) return
                    updateTitle()
                    updateBottomBar()
                    design?.select(position, paths[position])
                    setDisplayedImageHasGainmap(this@ImageViewerFragment.adapter.hasGainmap(paths[position]))
                    loadCurrentRecipe()
                    countShown()
                }
            })
        }
        loadCurrentRecipe()
        pathsModel.trashUndo.bind(viewLifecycleOwner, binding.root) {
            val updated = pathsModel.paths.value.orEmpty()
            if (updated != paths || updated.isEmpty()) onPathsChanged(updated)
        }
        viewLifecycleOwner.lifecycleScope.launch {
            pathsModel.paths.filterNotNull().collect { updated ->
                if (updated == paths) return@collect
                onPathsChanged(updated)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            pathsModel.deleteError.collect { error ->
                if (error.trashMove) {
                    trashFailedDialog(requireContext(), error.path, error.message) {
                        pathsModel.delete(error.path, true)
                    }.show()
                } else {
                    showToast(error.message)
                }
            }
        }
        // Started only: the share sheet opens when the viewer is in front, also after a rotation during the render.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                editedShareModel.state.collect(::onEditedShareState)
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            ImageRecipeChanges.updates.collect {
                if (::adapter.isInitialized) {
                    adapter.notifyItemChanged(binding.viewPager.currentItem)
                    loadCurrentRecipe()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()

        if (::adapter.isInitialized) adapter.restorePictures()
        // Do not clear the leave time here. A recreate in the background also runs onStart, and
        // clearing it would let the following onStop start the two minutes over.
        if (!::paths.isInitialized || paths.none { VaultProvider.isVault(it) }) {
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

        if (!::binding.isInitialized) return
        if (paths.isNotEmpty()) design?.showTitle()
        val observer = binding.root.viewTreeObserver
        observer.removeOnWindowFocusChangeListener(vaultFocusListener)
        observer.addOnWindowFocusChangeListener(vaultFocusListener)
        if (binding.root.hasWindowFocus()) markVaultInFront()
    }

    override fun onPause() {
        if (::binding.isInitialized) {
            val observer = binding.root.viewTreeObserver
            if (observer.isAlive) observer.removeOnWindowFocusChangeListener(vaultFocusListener)
        }
        super.onPause()
    }

    override fun onStop() {
        super.onStop()

        // Not for a rotation: the pages are made anew then anyway.
        if (::adapter.isInitialized && activity?.isChangingConfigurations != true) adapter.releasePictures()
        val host = activity ?: return
        // A rotation must not count as leaving. A debug timeout of 0 would otherwise close on rotate.
        vaultStoppedAt = vaultLeaveOnStop(
            isVault = ::paths.isInitialized && paths.any { VaultProvider.isVault(it) },
            finishing = host.isFinishing,
            changingConfigurations = host.isChangingConfigurations,
            inFront = vaultInFront,
            stoppedAt = vaultStoppedAt,
            now = SystemClock.elapsedRealtime()
        )
        vaultInFront = false
    }

    private fun markVaultInFront() {
        if (activity?.isFinishing == true) return
        vaultInFront = true
        vaultStoppedAt = 0L
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)

        if (paths.isEmpty()) {
            // We did finish the activity in onActivityCreated(), however we will still be called
            // here before the activity is actually finished.
            return
        }

        updateTitle()
        design?.select(binding.viewPager.currentItem, currentPath)
        // A sheet restored after a rotation may have asked before the pager had its position back.
        detailsSheet?.bind()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        outState.putLong(STATE_VAULT_STOPPED_AT, vaultStoppedAt)
        // The intent already carries the opened list. A second copy of a long list overflows the
        // binder transaction. Keep a copy only after a delete changed it.
        if (::paths.isInitialized && shouldKeepImageViewerState(argsPaths, paths)) {
            outState.putState(State(paths))
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        // A Tresor image is not deleted or shared from here: restoring it is the way out of the vault.
        if (argsPaths.none { VaultProvider.isVault(it) }) {
            inflater.inflate(R.menu.image_viewer, menu)
        }
        // Everywhere, the Tresor too: the menu is the way to the details without the swipe (TalkBack).
        inflater.inflate(R.menu.image_viewer_details, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        if (::paths.isInitialized && paths.isEmpty()) {
            menu.clear()
            return
        }
        menu.findItem(R.id.action_edit_image)?.isVisible = ::paths.isInitialized && paths.isNotEmpty()
            && currentPath.isLinuxPath && !currentPath.isArchivePath
        // A picture of another app has no place in the file list.
        menu.findItem(R.id.action_show_in_folder)?.isVisible =
            ::paths.isInitialized && paths.isNotEmpty() && ownPath(currentPath.toUri().toString()) != null
        menu.findItem(R.id.action_copy_image_settings)?.isVisible = currentRecipe != null
        menu.findItem(R.id.action_paste_image_settings)?.isVisible =
            ::paths.isInitialized && paths.isNotEmpty() && currentPath.isLinuxPath &&
                !currentPath.isArchivePath && EditRecipeClipboard.load() != null
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_edit_image -> {
                editCurrentImage()
                true
            }
            R.id.action_copy_image_settings -> {
                currentRecipe?.let { recipe ->
                    showToast(
                        if (EditRecipeClipboard.copy(recipe)) {
                            R.string.image_recipe_copied
                        } else {
                            R.string.image_recipe_copy_error
                        }
                    )
                }
                true
            }
            R.id.action_paste_image_settings -> {
                EditRecipeClipboard.load()?.let { recipe ->
                    showRecipePasteDialog(
                        listOf(RecipeBatchTarget(currentPath.fileName.toString(), currentPath.toFile())),
                        recipe,
                        showExportChoice = false
                    )
                }
                true
            }
            R.id.action_delete -> {
                confirmDelete()
                true
            }
            R.id.action_show_in_folder -> {
                startActivitySafe(FileListActivity.createShowInFolderIntent(currentPath))
                true
            }
            R.id.action_share -> {
                share()
                true
            }
            R.id.action_details -> {
                showDetails()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipe = SWIPE_IGNORED

    /**
     * Every touch of the window, before the pages see it. True while a swipe up owns the gesture: it opened the
     * details, and the pages got a cancel so they neither pan nor take it as a tap.
     */
    internal fun onDetailsSwipeTouch(event: MotionEvent): Boolean {
        if (!::binding.isInitialized || view == null || !::paths.isInitialized || paths.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeDownX = event.rawX
                swipeDownY = event.rawY
                swipe = SWIPE_TRACKING
                return false
            }
            // A second finger zooms.
            MotionEvent.ACTION_POINTER_DOWN -> if (swipe == SWIPE_TRACKING) swipe = SWIPE_IGNORED
            MotionEvent.ACTION_MOVE -> if (swipe == SWIPE_TRACKING &&
                binding.viewPager.scrollState == ViewPager2.SCROLL_STATE_IDLE &&
                isDetailsSwipe(
                    event.rawX - swipeDownX, event.rawY - swipeDownY,
                    DETAILS_SWIPE_DP * resources.displayMetrics.density, isCurrentPageAtFitScale()
                )
            ) {
                swipe = SWIPE_OPENED
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                requireActivity().window.superDispatchTouchEvent(cancel)
                cancel.recycle()
                showDetails()
            }
        }
        val owned = swipe == SWIPE_OPENED
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            swipe = SWIPE_IGNORED
        }
        return owned
    }

    private fun isCurrentPageAtFitScale(): Boolean = currentHolder()?.isAtFitScale ?: true

    private fun currentHolder(): ImageViewerAdapter.ViewHolder? {
        val recyclerView = binding.viewPager.getChildAt(0) as? RecyclerView ?: return null
        return recyclerView.findViewHolderForAdapterPosition(binding.viewPager.currentItem)
            as? ImageViewerAdapter.ViewHolder
    }

    private fun showDetails() {
        if (childFragmentManager.isStateSaved || detailsSheet != null) return
        ImageDetailsSheet().show(childFragmentManager, ImageDetailsSheet.TAG)
    }

    private val detailsSheet: ImageDetailsSheet?
        get() = childFragmentManager.findFragmentByTag(ImageDetailsSheet.TAG) as? ImageDetailsSheet

    /**
     * The picture shrinks into the room above the details sheet, below the toolbar, as in a phone's own gallery;
     * 0 brings it back to full size.
     */
    internal fun fitAboveDetails(sheetHeight: Int, animate: Boolean) {
        val pager = binding.viewPager
        if (pager.height <= 0) return
        val top = binding.appBarLayout.bottom.coerceIn(0, pager.height - 1).toFloat()
        val shownHeight = currentHolder()?.shownHeight?.takeIf { it > 0f } ?: (pager.height - top)
        val (scale, shift) = detailsFit(pager.height.toFloat(), top, sheetHeight.toFloat(), shownHeight)
        pager.pivotX = pager.width / 2f
        pager.pivotY = pager.height / 2f
        pager.animate().cancel()
        if (animate && Motion.any) {
            pager.animate().scaleX(scale).scaleY(scale).translationY(shift).setDuration(mediumAnimTime.toLong())
                .setInterpolator(FastOutSlowInInterpolator()).start()
        } else {
            pager.scaleX = scale
            pager.scaleY = scale
            pager.translationY = shift
        }
    }

    private fun confirmDelete() {
        ConfirmDeleteDialogFragment.show(currentPath, this)
    }

    override fun delete(path: Path, permanently: Boolean) {
        // A network file deleted on the main thread throws NetworkOnMainThreadException, which is
        // not an IOException, and the viewer died. The model deletes off the main thread and keeps
        // the list across a rotation that would cancel this view.
        pathsModel.delete(path, permanently)
    }

    private fun onPathsChanged(updated: List<Path>) {
        paths = updated.toMutableList()
        // Keep pending focus in the model when the view is gone so a late restore cannot crash here.
        if (!::adapter.isInitialized || view == null) return
        if (paths.isEmpty()) {
            if (!pathsModel.trashUndo.state.value!!.keepsViewerOpen) {
                finish()
                return
            }
            recipeLoadJob?.cancel()
            currentRecipe = null
            detailsSheet?.dismissAllowingStateLoss()
            adapter.replace(paths)
            design?.show(paths)
            binding.bottomBar.isVisible = false
            requireActivity().title = resources.getQuantityString(R.plurals.trash_undo_message, 1, 1)
            binding.toolbar.subtitle = null
            requireActivity().invalidateOptionsMenu()
            setDisplayedImageHasGainmap(false)
            return
        }
        adapter.replace(paths)
        // ViewPager only asynchronously sets current item to 0, which isn't a desirable behavior
        // for us and will make updateTitle() crash for index out of bounds.
        val focus = pathsModel.takeFocusPage()
        if (focus != null) {
            binding.viewPager.setCurrentItem(focus.coerceIn(0, paths.lastIndex), false)
        } else if (binding.viewPager.currentItem > paths.lastIndex) {
            binding.viewPager.setCurrentItem(paths.lastIndex, false)
        }
        updateTitle()
        updateBottomBar()
        design?.run {
            show(paths)
            select(binding.viewPager.currentItem, currentPath)
        }
        loadCurrentRecipe()
        detailsSheet?.bind()
        setDisplayedImageHasGainmap(adapter.hasGainmap(currentPath))
        // Work around blank screen due to ViewPager2.PageTransformer not being called (and thus the
        // next item keeps its 0 alpha) when we have offscreenPageLimit = 1.
        binding.viewPager.doOnPreDraw { binding.viewPager.requestTransform() }
    }

    /** Both bars are glass over the picture; the bottom bar carries the actions the overflow also offers. */
    private fun setUpGlassBars() {
        if (Settings.isNewDesign) {
            design = ImageViewerDesign(binding, viewLifecycleOwner) { binding.viewPager.setCurrentItem(it, Motion.any) }.apply {
                show(paths)
                infoButton.setOnClickListener { showDetails() }
                bottomBarIconOnlySteps = iconOnlySteps
            }
        } else {
            setUpClassicGlassBars()
        }
        binding.editButton.setOnClickListener { editCurrentImage() }
        binding.shareButton.setOnClickListener { share() }
        binding.deleteButton.setOnClickListener { confirmDelete() }
        updateBottomBar()
    }

    private fun editCurrentImage() =
        editImage.launch(ImageEditorActivity.createIntent(requireContext(), currentPath), design?.editorOptions())

    private fun setUpClassicGlassBars() {
        val barColor = requireContext().getColorByAttr(com.google.android.material.R.attr.colorSurface)
        val activity = requireActivity()
        binding.appBarLayout.setUpGlass(binding.blurTarget, barColor, activity)
        binding.appBarLayout.setGlassAmount(barColor, 1f)
        binding.bottomBar.setUpGlass(binding.blurTarget, barColor, activity)
        binding.bottomBar.setGlassAmount(barColor, 1f)
        val radius = resources.getDimension(R.dimen.image_viewer_bar_corner)
        binding.bottomBar.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        binding.bottomBar.clipToOutline = true
        // A hairline keeps the pill legible over dark picture areas.
        binding.bottomBar.foreground = GradientDrawable().apply {
            cornerRadius = radius
            setStroke(resources.getDimensionPixelSize(R.dimen.image_viewer_bar_stroke), ColorUtils.setAlphaComponent(
                requireContext().getColorByAttr(com.google.android.material.R.attr.colorOutlineVariant), 0x66
            ))
        }
        val share = IconLabelButton(binding.shareButton)
        val delete = IconLabelButton(binding.deleteButton)
        // Edit is the bar's main action and keeps its word longest.
        bottomBarIconOnlySteps = listOf(
            listOf(share, delete), listOf(share, delete, IconLabelButton(binding.editButton))
        )
    }

    private var bottomBarIconOnlySteps: List<List<IconLabelButton>>? = null

    /**
     * One row with every button at any width and font size. A label that did not fit used to wrap letter by letter
     * in the last few pixels: the bar grew to twice its height and Delete was squeezed out of it.
     */
    private fun fitBottomBar() {
        val steps = bottomBarIconOnlySteps ?: return
        if (binding.root.width == 0) return
        val margins = binding.bottomBar.layoutParams as ViewGroup.MarginLayoutParams
        fitIconLabels(binding.bottomBar, binding.root.width - margins.leftMargin - margins.rightMargin, steps)
    }

    private fun updateBottomBar() {
        if (!::paths.isInitialized || paths.isEmpty() || view == null) return
        // A Tresor image is not deleted or shared from here, see onCreateOptionsMenu.
        val inVault = argsPaths.any { VaultProvider.isVault(it) }
        binding.shareButton.isVisible = !inVault
        binding.deleteButton.isVisible = !inVault
        binding.editButton.isVisible = currentPath.isLinuxPath && !currentPath.isArchivePath
        binding.bottomBar.isVisible = binding.shareButton.isVisible || binding.editButton.isVisible
        fitBottomBar()
    }

    private fun updateTitle() {
        if (paths.isEmpty()) return
        val path = currentPath
        requireActivity().title = path.fileName.toString()
        // In the new design the title bar shows the day instead (ImageViewerDesign.select).
        if (design != null) binding.viewPager.contentDescription = path.fileName.toString()
        val size = paths.size
        binding.toolbar.subtitle = if (size > 1) {
            getString(
                R.string.image_viewer_subtitle_format, binding.viewPager.currentItem + 1, size
            )
        } else {
            null
        }
    }

    /** The picture on screen counts once for the rating hint (about/RateOrdo), and only when it could be shown. */
    private fun countShown() {
        if (view == null) return
        val path = paths.getOrNull(binding.viewPager.currentItem) ?: return
        if (!adapter.isLoaded(path) || !pathsModel.countedPaths.add(path)) return
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { RateOrdo.recordSuccess(context) }
    }

    private fun loadCurrentRecipe() {
        if (!::paths.isInitialized || paths.isEmpty() || view == null) return
        val path = currentPath
        currentRecipe = null
        requireActivity().invalidateOptionsMenu()
        recipeLoadJob?.cancel()
        if (!path.isLinuxPath || path.isArchivePath) return
        val context = requireContext()
        recipeLoadJob = viewLifecycleOwner.lifecycleScope.launch {
            val recipe = try {
                withContext(Dispatchers.IO) {
                    loadRecipe(context, path)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Closed meanwhile: a failure comes through even then, but nobody is left to tell.
                ensureActive()
                showToast(e.message ?: getString(R.string.image_editor_error))
                null
            }
            if (path == paths.getOrNull(binding.viewPager.currentItem)) {
                currentRecipe = recipe
                requireActivity().invalidateOptionsMenu()
            }
        }
    }

    private fun loadRecipe(context: android.content.Context, path: Path): EditRecipe? =
        EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath())
            .load(path.toFile().toPath())?.recipe?.takeIf { it.operations.isNotEmpty() }

    private fun share() {
        val path = currentPath
        if (path.isArchivePath) {
            FileJobService.share(listOf(path), listOf(MimeType.IMAGE_ANY), requireContext())
            return
        }
        if (!path.isLinuxPath) {
            shareOriginal(path)
            return
        }
        // Read again, not the recipe of the page: a paste from the overflow saves without telling this fragment.
        val context = requireContext()
        shareJob?.cancel()
        shareJob = viewLifecycleOwner.lifecycleScope.launch {
            val recipe = withContext(Dispatchers.IO) { runCatching { loadRecipe(context, path) }.getOrNull() }
            if (shareAsksForVersion(recipe)) showShareChoice(path, recipe!!) else shareOriginal(path)
        }
    }

    private fun shareOriginal(path: Path) {
        val intent = path.fileProviderUri.createSendImageIntent().withChooser()
        startActivitySafe(intent)
    }

    /** The viewer shows the edit, so the edited version comes first and is preselected. */
    private fun showShareChoice(path: Path, recipe: EditRecipe) {
        var edited = true
        shareChoiceDialog?.dismiss()
        shareChoiceDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.image_viewer_share_which)
            .setSingleChoiceItems(
                arrayOf(getString(R.string.image_editor_edited), getString(R.string.image_editor_original)), 0
            ) { _, which -> edited = which == 0 }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.share) { _, _ ->
                // Rendering reads the file directly, past the provider's checks: never for Ordo's own private files.
                if (edited && !requireContext().isAppPrivatePath(path)) {
                    // The same choices as "Export a copy".
                    shareOptionsDialog = showImageExportDialog(requireContext(), R.string.share) { options ->
                        editedShareModel.render(path.toFile(), recipe, options)
                    }
                } else shareOriginal(path)
            }
            .setOnDismissListener { shareChoiceDialog = null }
            .show()
    }

    private fun onEditedShareState(state: EditedShareViewModel.State?) {
        if (state !is EditedShareViewModel.State.Rendering) {
            shareProgressDialog?.dismiss()
            shareProgressDialog = null
        }
        when (state) {
            is EditedShareViewModel.State.Rendering -> showShareProgress(state.progress)
            is EditedShareViewModel.State.Ready -> {
                editedShareModel.consume()
                startActivitySafe(
                    Paths.get(state.file.path).fileProviderUri.createSendImageIntent().withChooser()
                )
            }
            EditedShareViewModel.State.TooLarge -> {
                editedShareModel.consume()
                showToast(R.string.image_export_too_large)
            }
            EditedShareViewModel.State.Failed -> {
                editedShareModel.consume()
                showToast(R.string.image_viewer_share_edited_error)
            }
            null -> {}
        }
    }

    private fun showShareProgress(progress: Float) {
        val bar = shareProgressDialog?.findViewById<ProgressBar>(android.R.id.progress)
            ?: ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal)
                .apply { id = android.R.id.progress; max = 100 }
        bar.progress = (progress * 100).toInt()
        if (shareProgressDialog == null) shareProgressDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.image_viewer_share_preparing)
            .setView(bar)
            .setNegativeButton(R.string.image_editor_cancel) { _, _ -> editedShareModel.cancel() }
            .setCancelable(false)
            .show()
    }

    // A plain dialog outlives its window on rotation (WindowLeaked); a running render shows its progress again.
    override fun onDestroyView() {
        shareChoiceDialog?.dismiss()
        shareOptionsDialog?.dismiss()
        shareProgressDialog?.dismiss()
        shareProgressDialog = null
        super.onDestroyView()
    }

    internal val currentPath: Path
        get() = paths[binding.viewPager.currentItem]

    private fun setDisplayedImageHasGainmap(hasGainmap: Boolean) {
        (activity as? ImageViewerActivity)?.setDisplayedImageHasGainmap(hasGainmap)
    }

    @Parcelize
    class Args(val intent: Intent, val position: Int) : ParcelableArgs

    @Parcelize
    private class State(val paths: @WriteWith<ParcelableListParceler> List<Path>) : ParcelableState
}

/**
 * True when a one-finger drag by ([dx], [dy]) from the touch-down opens the details: up by at least [threshold], twice
 * as far up as sideways (a diagonal stays a page turn), and only at the fit scale, as a zoomed picture pans instead.
 */
internal fun isDetailsSwipe(dx: Float, dy: Float, threshold: Float, atFitScale: Boolean): Boolean =
    atFitScale && -dy >= threshold && -dy >= 2 * abs(dx)

private const val DETAILS_SWIPE_DP = 48
private const val SWIPE_IGNORED = 0
private const val SWIPE_TRACKING = 1
private const val SWIPE_OPENED = 2

/** True when the open list is no longer the one the intent carried, so the saved state must keep it. */
internal fun shouldKeepImageViewerState(openedPaths: List<*>, currentPaths: List<*>): Boolean =
    currentPaths != openedPaths

/** The list saved after a delete, else the one the intent carried: state is saved only after a delete. */
internal fun <T> restoredImageViewerPaths(saved: List<T>?, opened: List<T>): List<T> = saved ?: opened

/**
 * Scale and vertical shift that move the centred picture into the room between the toolbar and the details sheet,
 * shrinking it only when it does not fit there, as the phone's own gallery does. A closed sheet (0) gives (1, 0).
 */
internal fun detailsFit(pagerHeight: Float, top: Float, sheetHeight: Float, shownHeight: Float): Pair<Float, Float> {
    if (sheetHeight <= 0f) return 1f to 0f
    val room = (pagerHeight - sheetHeight - top).coerceAtLeast(0f)
    val scale = if (shownHeight <= 0f) 1f else (room / shownHeight).coerceIn(0f, 1f)
    return scale to (top + room / 2f - pagerHeight / 2f)
}
