/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.Manifest
import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings as SystemSettings
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.animation.AnticipateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.OnboardingActivityBinding
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.home.tour.PillDrawable
import me.zhanghai.android.files.home.tour.TourFlow
import me.zhanghai.android.files.home.tour.TourLook
import me.zhanghai.android.files.home.tour.TourPage
import me.zhanghai.android.files.home.tour.TourStep
import me.zhanghai.android.files.home.tour.isNight
import me.zhanghai.android.files.home.tour.isTourBeside
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ordoSpring
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.createManageAppAllFilesAccessPermissionIntent
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.loadPreferences
import me.zhanghai.android.files.util.supportsExternalStorageManager

/**
 * The first start: welcome, the look, what Ordo can do, access to the files, ready. The steps are [TourFlow]'s, the pictures
 * home/tour's; this screen puts them together. The settings open it again ([createReplayIntent]).
 */
class OnboardingActivity : AppActivity(), CustomThemeHelper.OnThemeChangedListener {
    private class Scene(
        @IdRes val id: Int, @DrawableRes val icon: Int, @StringRes val title: Int, @StringRes val text: Int,
        @StringRes val note: Int? = null
    )

    private lateinit var binding: OnboardingActivityBinding
    private lateinit var flow: TourFlow
    private lateinit var pages: Map<TourStep, View>
    private lateinit var titles: List<TextView>
    private lateinit var pill: PillDrawable
    private lateinit var swipe: GestureDetector
    private var look = TourLook.current
    private var pillColours = IntArray(3)
    private var pillAnimator: ValueAnimator? = null
    private var stageLook: TourLook? = null
    private var wasDenied = false
    private var opensAppSettings = false
    private var ending: Job? = null
    private var isLeaving = false

    private val scenes = listOf(
        Scene(R.id.tourScenePictures, R.drawable.image_icon_white_24dp, R.string.tour_pictures_title, R.string.tour_pictures_text),
        Scene(R.id.tourSceneMusic, R.drawable.audio_icon_white_24dp, R.string.tour_music_title, R.string.tour_music_text),
        Scene(
            R.id.tourSceneCommand, R.drawable.assistant_icon_white_24dp, R.string.tour_command_title,
            R.string.tour_command_text, R.string.tour_command_note
        ),
        Scene(R.id.tourSceneVault, R.drawable.lock_icon_white_24dp, R.string.tour_vault_title, R.string.tour_vault_text)
    )

    private val settingsPage = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { onAccessResult() }
    private val storagePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        // Android does not ask a third time: from then on only the app's page in the settings helps.
        opensAppSettings = !isGranted && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        onAccessResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val asksAccess = savedInstanceState?.getBoolean(STATE_ASKS_ACCESS)
            ?: !(intent.getBooleanExtra(EXTRA_REPLAY, false) && hasStorageAccess(this))
        flow = TourFlow(asksAccess, savedInstanceState?.getInt(STATE_STEP) ?: 0)
        wasDenied = savedInstanceState?.getBoolean(STATE_WAS_DENIED) == true

        binding = OnboardingActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        pages = mapOf(
            TourStep.WELCOME to binding.pageWelcome, TourStep.LOOK to binding.pageLook, TourStep.STAGE to binding.pageStage,
            TourStep.ACCESS to binding.pageAccess, TourStep.READY to binding.pageReady
        )
        // TalkBack says the headline of a page once when it comes on.
        for ((step, title) in mapOf(
            TourStep.WELCOME to R.string.onboarding_welcome_title, TourStep.LOOK to R.string.tour_look_title,
            TourStep.STAGE to scenes[0].title, TourStep.ACCESS to R.string.onboarding_access_title, TourStep.READY to R.string.tour_ready_title
        )) ViewCompat.setAccessibilityPaneTitle(pages.getValue(step), getString(title))
        setUpFrame()
        setUpScenes(savedInstanceState?.getInt(STATE_SCENE) ?: 0)
        titles = listOf(binding.welcomeTitle, binding.lookTitle, binding.accessTitle, binding.readyTitle) +
            (0 until binding.sceneWords.childCount).map { binding.sceneWords.getChildAt(it).findViewById<TextView>(R.id.sceneTitle) }

        binding.readySign.burst = true
        binding.lookChooser.onChoose = { isNew ->
            if (isNew != look.isNew) choose(look.copy(isNew = isNew))
        }
        binding.worldRow.onChoose = { id -> if (id != look.worldId) choose(look.copy(worldId = id)) }
        binding.skipButton.setOnClickListener { onSkip() }
        binding.nextButton.setOnClickListener { onNext() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isLeaving) return
                val from = flow.step
                if (flow.back()) showStep(from) else finishOnboarding()
            }
        })
        swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (isLeaving || abs(vx) < 1.5f * abs(vy) || abs(vx) < dpToDimension(400f)) return false
                // On the stage a swipe turns its scenes.
                if (e1 != null && flow.step == TourStep.STAGE && binding.stage.contains(e1)) return false
                // In right-to-left layouts the next page comes from the left.
                val forward = (vx < 0) != (binding.root.layoutDirection == View.LAYOUT_DIRECTION_RTL)
                val from = flow.step
                return when {
                    !forward -> flow.back().also { if (it) showStep(from) }
                    // A swipe never opens the system's settings and never ends the tour.
                    flow.step == TourStep.READY || flow.step == TourStep.ACCESS && !hasStorageAccess(this@OnboardingActivity) -> false
                    else -> { onNext(); true }
                }
            }
        })
        // The photos of the stage are painted while the first steps are read.
        lifecycleScope.launch(Dispatchers.Default) { binding.stage.prepare() }
        applyLook(animate = false)
        showStep(null)
    }

    /** Insets, a column that stays readable on wide screens, the primary button. */
    private fun setUpFrame() {
        val metrics = resources.displayMetrics
        val isWide = metrics.widthPixels > metrics.heightPixels
        // On a tablet a page of its own size in the middle, larger than on a phone and with larger letters.
        val widest = resources.getDimensionPixelSize(if (isWide) R.dimen.phi_987 else R.dimen.phi_610)
        val highest = resources.getDimensionPixelSize(if (isWide) R.dimen.phi_610 else R.dimen.phi_987)
        binding.contentLayout.updateLayoutParams<FrameLayout.LayoutParams> {
            if (metrics.widthPixels > widest) width = widest
            if (metrics.heightPixels > highest + dpToDimensionPixelSize(89)) height = highest
            gravity = Gravity.CENTER
        }
        if (resources.configuration.isTourBeside) {
            // The button stands under the words, so the picture has the whole height of its side.
            val side = resources.getDimensionPixelSize(R.dimen.phi_21)
            val footer = dpToDimensionPixelSize(34 + 5 + 56 + 21)
            binding.footer.updateLayoutParams<LinearLayout.LayoutParams> {
                width = (minOf(metrics.widthPixels, widest) - 2 * side - dpToDimensionPixelSize(34)) / 2
                gravity = Gravity.END
                topMargin = -footer
            }
            for (page in pages.values) {
                val pair = (page as ViewGroup).getChildAt(0) as TourPage
                pair.footer = footer
                val words = pair.getChildAt(1) as LinearLayout
                pair.removeView(words)
                words.gravity = Gravity.CENTER
                pair.addView(NestedScrollView(this).apply {
                    isFillViewport = true
                    isVerticalFadingEdgeEnabled = true
                    setFadingEdgeLength(dpToDimensionPixelSize(21))
                    isVerticalScrollBarEnabled = false
                    addView(words)
                })
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.contentLayout) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        // The stage and the two phones may be as high as the screen lets them, a sign alone would drift apart from its words.
        (binding.stage.parent as TourPage).pictureAspect = 1.4f
        (binding.lookChooser.parent as TourPage).pictureAspect = 1.6f
        (binding.accessPicture.parent as TourPage).pictureAspect = 0.85f
        pillColours = look.accents(this)
        pill = PillDrawable(this, pillColours)
        binding.nextButton.background = pill
        binding.nextButton.foreground = RippleDrawable(
            ColorStateList.valueOf(0x40FFFFFF), null,
            GradientDrawable().apply { cornerRadius = dpToDimension(28f); setColor(Color.WHITE) }
        )
        binding.nextButton.springOnTouch()
    }

    /** The signs under the stage, which also choose a scene, and the words of all four on top of each other. */
    private fun setUpScenes(current: Int) {
        scenes.forEachIndexed { index, scene ->
            binding.sceneRow.addView(ImageView(this).apply {
                id = scene.id
                contentDescription = getString(scene.title)
                isFocusable = true
                setPadding(0, 0, 0, 0)
                setOnClickListener { binding.stage.show(index, byHand = true) }
                springOnTouch()
            }, LinearLayout.LayoutParams(dpToDimensionPixelSize(56), dpToDimensionPixelSize(56)).apply {
                marginStart = dpToDimensionPixelSize(4)
                marginEnd = marginStart
            })
            LayoutInflater.from(this).inflate(R.layout.tour_scene_words, binding.sceneWords)
            binding.sceneWords.getChildAt(index).apply {
                findViewById<TextView>(R.id.sceneTitle).setText(scene.title)
                findViewById<TextView>(R.id.sceneText).setText(scene.text)
                findViewById<TextView>(R.id.sceneNote).apply {
                    isVisible = scene.note != null
                    scene.note?.let { setText(it) }
                }
            }
        }
        binding.stage.restore(current)
        binding.stage.onScene = ::showScene
        showScene(binding.stage.scene, byHand = false)
    }

    private fun showScene(current: Int, byHand: Boolean) {
        scenes.forEachIndexed { index, scene ->
            val words = binding.sceneWords.getChildAt(index)
            words.animate().cancel()
            val isCurrent = index == current
            if (isCurrent && words.isInvisible && Motion.any) {
                words.alpha = 0f
                words.animate().alpha(1f).setStartDelay(60).setDuration(280).start()
            } else {
                words.alpha = 1f
            }
            words.isInvisible = !isCurrent
            val sign = binding.sceneRow.getChildAt(index) as ImageView
            sign.isSelected = isCurrent
            val icon = AppCompatResources.getDrawable(this, scene.icon)!!.mutate()
            if (isCurrent) {
                sign.setImageDrawable(InsetDrawable(OrbDrawable(this, accentTone, icon), dpToDimensionPixelSize(6)))
                sign.scaleType = ImageView.ScaleType.FIT_XY
            } else {
                icon.setTint(getColorByAttr(android.R.attr.textColorSecondary))
                sign.setImageDrawable(icon)
                sign.scaleType = ImageView.ScaleType.CENTER
            }
        }
        // Said once and only when asked for: the scenes that come by themselves stop while TalkBack is on.
        if (byHand) binding.stage.announceForAccessibility("${getString(scenes[current].title)}. ${getString(scenes[current].text)}")
    }

    /** The one accent of the tour's own signs. */
    private val accentTone: KindTone
        get() = look.accentTone(this)

    /** Written at once, as a tap in the settings does; the screens behind take it over at the end ([finishOnboarding]). */
    private fun choose(chosen: TourLook) {
        look = chosen
        storeLook()
        applyLook(animate = true)
    }

    private fun storeLook() {
        Settings.DESIGN.putValue(if (look.isNew) "golden" else "classic")
        if (Settings.COLOUR_WORLD.value != look.worldId) Settings.COLOUR_WORLD.putValue(look.worldId)
    }

    private fun applyLook(animate: Boolean) {
        showLight(animate)
        binding.lookChooser.choose(look, animate)
        binding.worldRow.choose(look)
        for (sign in listOf(binding.welcomeSign, binding.readySign)) sign.setLook(look)
        binding.accessPicture.setLook(look)
        for ((view, icon) in listOf(
            binding.accessWhyOrb to R.drawable.directory_icon_white_24dp,
            binding.accessPrivateOrb to R.drawable.ai_privacy_icon_white_24dp
        )) view.setImageDrawable(OrbDrawable(this, accentTone, AppCompatResources.getDrawable(this, icon)))
        val font = if (look.isNew) ResourcesCompat.getFont(this, R.font.ordo_display) else Typeface.create("sans-serif-medium", Typeface.BOLD)
        binding.nextButton.typeface = font
        for (title in titles) {
            title.typeface = font
            title.letterSpacing = if (look.isNew) -0.02f else 0f
        }
        if (animate && Motion.any) {
            binding.lookTitle.alpha = 0f
            binding.lookTitle.animate().alpha(1f).setDuration(300).start()
        }
        colourButton(animate)
        showScene(binding.stage.scene, byHand = false)
    }

    private fun showLight(animate: Boolean) = binding.light.show(look, lit = flow.step == TourStep.WELCOME, animate)

    private fun colourButton(animate: Boolean) {
        val from = pillColours.copyOf()
        // The first step belongs to the new light, whatever is chosen on the second.
        val shown = if (flow.step == TourStep.WELCOME) look.copy(isNew = true) else look
        val to = shown.accents(this)
        binding.nextButton.setTextColor(shown.onAccent(this))
        pillAnimator?.cancel()
        fun paint(share: Float) {
            pillColours = IntArray(3) { ColorUtils.blendARGB(from[it], to[it], share) }
            pill.set(pillColours)
            binding.progress.setColour(if (shown.isNew && isNight) shown.tone(StudioTone.BLUE).light else pillColours[1])
        }
        if (!animate || !Motion.any) return paint(1f)
        pillAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            addUpdateListener { paint(it.animatedValue as Float) }
            start()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, flow.index)
        outState.putBoolean(STATE_ASKS_ACCESS, flow.asksAccess)
        outState.putInt(STATE_SCENE, binding.stage.scene)
        outState.putBoolean(STATE_WAS_DENIED, wasDenied)
    }

    override fun onResume() {
        super.onResume()
        updateAccess()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // What a swipe crosses must not take it for a tap.
        if (swipe.onTouchEvent(event)) event.action = MotionEvent.ACTION_CANCEL
        return super.dispatchTouchEvent(event)
    }

    private fun View.contains(event: MotionEvent): Boolean =
        Rect().let { getGlobalVisibleRect(it) && it.contains(event.x.toInt(), event.y.toInt()) }

    private fun onNext() {
        if (isLeaving) return
        when (flow.step) {
            TourStep.ACCESS -> if (!hasStorageAccess(this)) return requestAccess()
            TourStep.READY -> return leave()
            // Going on is a choice too: it stays when the default changes one day.
            TourStep.LOOK -> storeLook()
            else -> {}
        }
        val from = flow.step
        if (flow.next()) showStep(from) else finishOnboarding()
    }

    private fun onSkip() {
        if (isLeaving) return
        val from = flow.step
        if (flow.skip(hasStorageAccess(this))) showStep(from) else finishOnboarding()
    }

    /** Brings the page of the current step on, coming [from] another one or, with null, from nowhere. */
    private fun showStep(from: TourStep?) {
        val step = flow.step
        val page = pages.getValue(step)
        val animate = from != null && Motion.any
        for ((other, view) in pages) {
            view.animate().cancel()
            view.alpha = 1f
            view.translationX = 0f
            view.isVisible = view === page || animate && other == from
        }
        // The two phones have many small views: measured now, they come on without a hitch.
        if (from == null && step == TourStep.WELCOME) binding.pageLook.isInvisible = true
        if (animate) turnPage(pages.getValue(from!!), page, forward = step > from)
        binding.progress.count = flow.steps.size
        binding.progress.fillTo(flow.index + 1, animate = from != null)
        binding.progress.contentDescription = getString(R.string.onboarding_page, flow.index + 1, flow.steps.size)
        // Nothing is left to skip on the last page, whose button does the same.
        binding.skipButton.isInvisible = step == TourStep.READY
        if (from == null || TourStep.WELCOME in listOf(from, step)) {
            showLight(animate)
            colourButton(animate)
        }
        updateAccess()
        ending?.cancel()
        when (step) {
            TourStep.WELCOME -> binding.welcomeSign.play()
            TourStep.STAGE -> {
                if (stageLook != look) binding.stage.setLook(look)
                stageLook = look
                binding.stage.play()
            }
            TourStep.READY -> {
                binding.readySign.translationY = 0f
                binding.readySign.play()
                end()
            }
            else -> {}
        }
    }

    private fun turnPage(old: View, new: View, forward: Boolean) {
        val side = (if (forward) 1 else -1) * (if (binding.root.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1)
        old.animate().alpha(0f).translationX(-side * dpToDimension(55f)).setDuration(200).withEndAction { old.isVisible = false }.start()
        new.alpha = 0f
        new.translationX = side * dpToDimension(89f)
        new.animate().alpha(1f).setStartDelay(60).setDuration(260).start()
        SpringAnimation(new, DynamicAnimation.TRANSLATION_X).setSpring(ordoSpring()).start()
    }

    /** After the burst the home screen opens by itself, unless somebody reads with TalkBack or has motion switched off. */
    private fun end() {
        ending = lifecycleScope.launch {
            // The screens behind take the chosen look now: hidden, and before this page has to make room for them.
            delay(150)
            CustomThemeHelper.sync()
            if (!Motion.any || getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled) return@launch
            delay(READY_TIME)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) leave()
        }
    }

    private fun leave() {
        if (isLeaving) return
        isLeaving = true
        if (!Motion.any) return finishOnboarding()
        val words = (binding.readySign.parent as ViewGroup).getChildAt(1)
        words.animate().alpha(0f).setDuration(200).start()
        binding.nextButton.animate().alpha(0f).setDuration(200).start()
        binding.progress.animate().alpha(0f).setDuration(200).start()
        binding.readySign.animate().translationY(-binding.root.height.toFloat()).setDuration(480)
            .setInterpolator(AnticipateInterpolator(1.4f)).withEndAction { finishOnboarding() }.start()
    }

    private fun requestAccess() {
        val isAllFiles = Environment::class.supportsExternalStorageManager() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        when {
            isAllFiles -> try {
                settingsPage.launch(Environment::class.createManageAppAllFilesAccessPermissionIntent(packageName))
            } catch (e: ActivityNotFoundException) {
                openAppSettings()
            }
            opensAppSettings -> openAppSettings()
            else -> storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun openAppSettings() {
        try {
            settingsPage.launch(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (e: ActivityNotFoundException) {
            // No settings at all on this device: the home screen's own card asks again.
            onAccessResult()
        }
    }

    private fun onAccessResult() {
        wasDenied = !hasStorageAccess(this)
        updateAccess()
        if (!wasDenied && flow.step == TourStep.ACCESS) onNext()
    }

    private fun updateAccess() {
        val isGranted = hasStorageAccess(this)
        binding.accessPicture.isGranted = isGranted
        binding.accessText.setText(
            when {
                isGranted -> R.string.onboarding_access_done
                wasDenied -> R.string.tour_access_denied
                Environment::class.supportsExternalStorageManager() -> R.string.tour_access_switch
                else -> R.string.tour_access_dialog
            }
        )
        binding.nextButton.setText(
            when {
                flow.step == TourStep.READY -> R.string.onboarding_start
                flow.step == TourStep.ACCESS && !isGranted -> R.string.onboarding_allow
                else -> R.string.onboarding_next
            }
        )
    }

    private fun finishOnboarding() {
        isLeaving = true
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply()
        CustomThemeHelper.sync()
        finish()
        @Suppress("DEPRECATION")
        if (Motion.any) overridePendingTransition(R.anim.tour_home_in, R.anim.tour_out) else overridePendingTransition(0, 0)
    }

    // This screen draws both looks itself and changes between them without starting again.
    override fun onThemeChanged(theme: Int) {}

    companion object {
        private const val PREFS = "onboarding"
        private const val KEY_DONE = "done"
        private const val EXTRA_REPLAY = "replay"
        private const val STATE_STEP = "step"
        private const val STATE_ASKS_ACCESS = "asks_access"
        private const val STATE_SCENE = "scene"
        private const val STATE_WAS_DENIED = "was_denied"
        // The burst and the time to read four words.
        private const val READY_TIME = 1_900L

        /** The tour once more, from the settings; it does not ask for an access Ordo has. */
        fun createReplayIntent(): Intent = OnboardingActivity::class.createIntent().putExtra(EXTRA_REPLAY, true)

        suspend fun isDone(context: Context): Boolean =
            isDone { context.applicationContext.getSharedPreferences(PREFS, MODE_PRIVATE) }

        internal suspend fun isDone(open: () -> SharedPreferences): Boolean =
            loadPreferences(open).getBoolean(KEY_DONE, false)

        fun hasStorageAccess(context: Context): Boolean =
            if (Environment::class.supportsExternalStorageManager()) {
                Environment.isExternalStorageManager()
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
    }
}
