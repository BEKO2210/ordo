/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import java.io.File
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.home.tour.AccessPictureView
import me.zhanghai.android.files.home.tour.HomePreview
import me.zhanghai.android.files.home.tour.TourLook
import me.zhanghai.android.files.home.tour.TourProgressView
import me.zhanghai.android.files.home.tour.TourSignView
import me.zhanghai.android.files.home.tour.TourStageView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * The first start: its five steps, what it stores, the ways out of it, and that it fits every screen. With ORDO_SHOTS=<folder>
 * [everyStepFitsEveryScreen] and [theMovingPictures] also leave a picture of every step there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class OnboardingActivityTest {
    private lateinit var controller: ActivityController<OnboardingActivity>
    private val activity: OnboardingActivity
        get() = controller.get()

    @Before
    fun setUp() {
        useRobolectricApplication()
        ShadowEnvironment.addExternalDir("emulated")
        reset()
        access(granted = false)
    }

    @After
    fun tearDown() {
        close()
        reset()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun reset() {
        Settings.DESIGN.putValue("classic")
        Settings.COLOUR_WORLD.putValue(0)
        Settings.MOTION.putValue("off")
        RuntimeEnvironment.getApplication().getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun access(granted: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", Process.myUid(), app.packageName,
            if (granted) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_ERRORED
        )
    }

    private fun close() {
        if (::controller.isInitialized && !activity.isDestroyed) controller.pause().stop().destroy()
    }

    private fun launch(intent: Intent = Intent(), state: Bundle? = null) {
        close()
        controller = Robolectric.buildActivity(OnboardingActivity::class.java, intent)
        if (state == null) controller.setup() else controller.setup(state)
        // The first window takes over Robolectric's animation scale, 0, which also is the end of all motion in Ordo.
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        idle()
    }

    /** The text of the button in classic stands on one flat colour. */
    @Test
    fun theButtonIsReadableInBothLooks() {
        for (night in listOf(true, false)) {
            RuntimeEnvironment.setQualifiers(if (night) PHONE.replace("notnight", "night") else PHONE)
            launch()
            for (look in listOf(TourLook(false, 0), TourLook(true, 0)) + ColourWorld.PICKS.map { TourLook(true, it) }) {
                assertTrue("$look", ColorUtils.calculateContrast(look.onAccent(activity), look.accent(activity)) >= 4.5)
            }
        }
    }

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun <T : View> view(id: Int): T = activity.findViewById(id)

    private fun tap(id: Int) {
        assertTrue(view<View>(id).performClick())
        idle()
    }

    private val pages = listOf(R.id.pageWelcome, R.id.pageLook, R.id.pageStage, R.id.pageAccess, R.id.pageReady)

    /** The one page that is on. */
    private fun page(): Int = pages.single { view<View>(it).isVisible }

    private val isDone: Boolean
        get() = activity.getSharedPreferences("onboarding", Context.MODE_PRIVATE).getBoolean("done", false)

    private fun answer(result: Int = Activity.RESULT_CANCELED) {
        val started = shadowOf(activity).nextStartedActivityForResult
        assertNotNull("the system's page is open", started)
        assertEquals("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", started.intent.action)
        shadowOf(activity).receiveResult(started.intent, result, null)
        idle()
    }

    @Test
    fun fiveStepsLeadIntoTheApp() {
        launch()
        assertEquals(R.id.pageWelcome, page())
        assertEquals("Seite 1 von 5", view<View>(R.id.progress).contentDescription)
        tap(R.id.nextButton)
        assertEquals(R.id.pageLook, page())
        tap(R.id.nextButton)
        assertEquals(R.id.pageStage, page())
        tap(R.id.nextButton)
        assertEquals(R.id.pageAccess, page())
        assertEquals("Zugriff erlauben", view<TextView>(R.id.nextButton).text)
        assertEquals("Android öffnet eine Seite: Schalter an, dann zurück.", view<TextView>(R.id.accessText).text)

        tap(R.id.nextButton)
        access(granted = true)
        answer()

        assertEquals("the access was the last question", R.id.pageReady, page())
        assertEquals(5f, view<TourProgressView>(R.id.progress).filled)
        assertFalse(isDone)
        tap(R.id.nextButton)
        assertTrue(isDone)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun aRefusedAccessStaysOnItsStepAndCanBeAskedForAgain() {
        launch()
        tap(R.id.skipButton)
        tap(R.id.nextButton)
        answer()
        assertEquals(R.id.pageAccess, page())
        assertEquals("Ohne Zugriff kann Ordo keine Dateien zeigen. Du kannst ihn jederzeit erlauben.", view<TextView>(R.id.accessText).text)
        tap(R.id.nextButton)
        answer()
        assertEquals(R.id.pageAccess, page())
    }

    @Test
    fun skippingShowsTheAccessOnceAndThenOpensTheApp() {
        launch()
        tap(R.id.skipButton)
        assertEquals(R.id.pageAccess, page())
        assertTrue("the way out stays", view<View>(R.id.skipButton).isVisible)
        assertFalse(isDone)
        tap(R.id.skipButton)
        assertTrue(isDone)
        assertTrue(activity.isFinishing)
        assertEquals("skipping chooses nothing", "classic", Settings.DESIGN.valueCompat)
    }

    @Test
    fun skippingWithAccessOpensTheAppAtOnce() {
        access(granted = true)
        launch()
        tap(R.id.skipButton)
        assertTrue(isDone)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun anAccessThatIsThereAlreadyIsNotAskedFor() {
        access(granted = true)
        launch()
        repeat(3) { tap(R.id.nextButton) }
        assertEquals(R.id.pageAccess, page())
        assertEquals("Zugriff erteilt. Alles bereit.", view<TextView>(R.id.accessText).text)
        tap(R.id.nextButton)
        assertEquals(R.id.pageReady, page())
        assertNull(shadowOf(activity).nextStartedActivityForResult)
    }

    /** A new install starts in the new look, also when the tour is skipped; a look that was chosen before stays. */
    @Test
    fun aNewInstallStartsInTheNewLook() {
        val app = RuntimeEnvironment.getApplication()
        fun forget() = defaultSharedPreferences.edit().remove(app.getString(R.string.pref_key_design)).commit()
        access(granted = true)
        forget()
        launch()
        tap(R.id.nextButton)
        assertTrue(view<View>(R.id.tourLookNew).isSelected)
        assertTrue(view<View>(R.id.worldRow).isVisible)
        tap(R.id.skipButton)
        assertEquals("golden", Settings.DESIGN.valueCompat)

        Settings.DESIGN.putValue("classic")
        launch()
        tap(R.id.nextButton)
        assertTrue("chosen before", view<View>(R.id.tourLookClassic).isSelected)

        // Who updates has never chosen either: the tour from the settings changes nothing by itself.
        forget()
        launch(OnboardingActivity.createReplayIntent())
        tap(R.id.nextButton)
        assertTrue(view<View>(R.id.tourLookClassic).isSelected)
        assertEquals("classic", Settings.DESIGN.valueCompat)
    }

    @Test
    fun theLookIsStoredWithTheTap() {
        launch()
        tap(R.id.nextButton)
        val worlds = view<ViewGroup>(R.id.worldRow)
        assertTrue("classic has no colour worlds", worlds.isInvisible)
        assertTrue(view<View>(R.id.tourLookClassic).isSelected)

        tap(R.id.tourLookNew)
        assertEquals("golden", Settings.DESIGN.valueCompat)
        assertTrue(view<View>(R.id.tourLookNew).isSelected)
        assertFalse(view<View>(R.id.tourLookClassic).isSelected)
        assertTrue(worlds.isVisible)
        assertEquals("Ordo's own and five more", 6, worlds.childCount)

        val picked = worlds.getChildAt(3)
        picked.performClick()
        assertTrue(picked.isSelected)
        assertTrue(Settings.COLOUR_WORLD.valueCompat in ColourWorld.PICKS)
        assertEquals(picked.tag, ColourWorld.current?.id)
        worlds.getChildAt(0).performClick()
        assertEquals(0, Settings.COLOUR_WORLD.valueCompat)

        tap(R.id.tourLookClassic)
        assertEquals("classic", Settings.DESIGN.valueCompat)
        assertTrue(worlds.isInvisible)
    }

    @Test
    fun theTourGoesOnAfterItsProcessWasEnded() {
        launch()
        tap(R.id.nextButton)
        tap(R.id.tourLookNew)
        tap(R.id.nextButton)
        repeat(2) { tap(R.id.stage) }
        assertEquals("Sag einfach, was du willst", shownSceneTitle())
        val state = Bundle()
        controller.saveInstanceState(state)

        launch(state = state)
        assertEquals(R.id.pageStage, page())
        assertEquals("Sag einfach, was du willst", shownSceneTitle())
        view<View>(R.id.progress).let { assertEquals("Seite 3 von 5", it.contentDescription) }
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals(R.id.pageLook, page())
        assertTrue(view<View>(R.id.tourLookNew).isSelected)
    }

    @Test
    fun theAccessCountsWhenAndroidEndedTheProcessMeanwhile() {
        launch()
        tap(R.id.skipButton)
        tap(R.id.nextButton)
        val state = Bundle()
        controller.saveInstanceState(state)

        access(granted = true)
        launch(state = state)
        assertEquals(R.id.pageAccess, page())
        assertEquals("Weiter", view<TextView>(R.id.nextButton).text)
        tap(R.id.nextButton)
        assertEquals(R.id.pageReady, page())
    }

    @Test
    fun backGoesOneStepBackAndFromTheFirstOutOfOrdoSoTheTourComesAgain() {
        launch()
        tap(R.id.nextButton)
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertEquals(R.id.pageWelcome, page())
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(isDone)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun theTourFromTheSettingsLeavesOutAnAccessThatIsThere() {
        access(granted = true)
        launch(OnboardingActivity.createReplayIntent())
        assertEquals("Seite 1 von 4", view<View>(R.id.progress).contentDescription)
        repeat(3) { tap(R.id.nextButton) }
        assertEquals(R.id.pageReady, page())

        access(granted = false)
        launch(OnboardingActivity.createReplayIntent())
        assertEquals("Seite 1 von 5", view<View>(R.id.progress).contentDescription)
    }

    @Test
    fun whoHasSeenItDoesNotGetItAfterAnUpdate() {
        val app = RuntimeEnvironment.getApplication()
        for (done in listOf(true, false)) {
            app.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", done).commit()
            val home = Robolectric.buildActivity(HomeActivity::class.java).setup()
            val opened = { shadowOf(home.get()).peekNextStartedActivityForResult() }
            if (done) {
                me.zhanghai.android.files.testing.idleMainUntil {
                    home.get().supportFragmentManager.findFragmentById(android.R.id.content) != null
                }
                assertNull(opened())
            } else {
                me.zhanghai.android.files.testing.idleMainUntil { opened() != null }
                assertEquals(OnboardingActivity::class.java.name, opened().intent.component!!.className)
            }
            home.pause().stop().destroy()
        }
    }

    /** A TV before Android 13 has no page for all files, so Ordo asks for the classic permission as on Android 7 to 10. */
    @Test
    @Config(sdk = [30])
    fun olderAndroidAsksWithItsOwnDialogAndThenOnlyTheSettingsHelp() {
        launch()
        tap(R.id.skipButton)
        assertEquals("Android fragt dich einmal.", view<TextView>(R.id.accessText).text)
        tap(R.id.nextButton)
        val asked = shadowOf(activity).lastRequestedPermission
        assertEquals(listOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), asked.requestedPermissions.toList())
        activity.onRequestPermissionsResult(
            asked.requestCode, asked.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)
        )
        idle()
        assertEquals(R.id.pageAccess, page())
        while (shadowOf(activity).nextStartedActivityForResult != null) Unit

        // Refused for good: the next tap opens the app's page instead of nothing.
        tap(R.id.nextButton)
        assertEquals(
            "android.settings.APPLICATION_DETAILS_SETTINGS", shadowOf(activity).nextStartedActivityForResult.intent.action
        )
    }

    private fun shownSceneTitle(): CharSequence {
        val words = view<ViewGroup>(R.id.sceneWords)
        val shown = (0 until words.childCount).map { words.getChildAt(it) }.single { it.isVisible }
        return shown.findViewById<TextView>(R.id.sceneTitle).text
    }

    @Test
    fun theStageGoesOnByItselfButNotForTalkBackAndNotWithoutMotion() {
        Settings.MOTION.putValue("full")
        launch()
        assertTrue(me.zhanghai.android.files.ui.Motion.full)
        repeat(2) { tap(R.id.nextButton); idle(600) }
        val stage = view<TourStageView>(R.id.stage)
        // Robolectric ends every endless animator after one turn, so the clock of the stage is turned by hand.
        stage.play()
        fun pass(seconds: Int) = repeat(seconds * 10) { stage.tick(100) }
        val seen = mutableListOf(stage.scene)
        repeat(4) { pass(3); seen += stage.scene }
        assertEquals("all four, then again", listOf(0, 1, 2, 3, 0), seen)

        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        stage.show(1, byHand = true)
        pass(6)
        assertEquals(1, stage.scene)
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(false)

        Settings.MOTION.putValue("off")
        launch()
        repeat(2) { tap(R.id.nextButton) }
        view<TourStageView>(R.id.stage).tick(6_000)
        assertEquals(0, view<TourStageView>(R.id.stage).scene)
    }

    @Test
    fun theLastStepOpensTheAppByItselfAfterItsBurst() {
        Settings.MOTION.putValue("full")
        access(granted = true)
        launch()
        repeat(4) { tap(R.id.nextButton) }
        assertEquals(R.id.pageReady, page())
        // Its animations turn Robolectric's clock on their own, so when it ends is not asked here.
        idle(4_000)
        assertTrue(activity.isFinishing)
        assertTrue(isDone)
    }

    private fun shot(name: String) {
        val folder = System.getenv("ORDO_SHOTS") ?: return
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun everyStepFitsEveryScreen() {
        val screens = listOf(
            Triple("phone-dark", PHONE.replace("notnight", "night"), 1f), Triple("phone-light", PHONE, 1f),
            Triple("small-dark", "de-w360dp-h640dp-port-night-xhdpi", 1f),
            Triple("large-text", "de-w360dp-h740dp-port-notnight-xhdpi", 2f),
            Triple("sideways", "de-w800dp-h360dp-land-night-xhdpi", 1f),
            Triple("sideways-large", "de-w800dp-h360dp-land-notnight-xhdpi", 1.5f),
            Triple("tablet", "de-w800dp-h1280dp-port-notnight-hdpi", 1f),
            Triple("tablet-land", "de-w1280dp-h800dp-land-night-hdpi", 1f),
            Triple("russian", "ru-w360dp-h740dp-port-night-xhdpi", 1f), Triple("hindi", "hi-w360dp-h740dp-port-notnight-xhdpi", 1.3f),
            Triple("japanese", "ja-w360dp-h740dp-port-night-xhdpi", 1f), Triple("french", "fr-w360dp-h740dp-port-notnight-xhdpi", 1.3f)
        )
        val problems = mutableListOf<String>()
        for ((name, qualifiers, fontScale) in screens) {
            close()
            reset()
            RuntimeEnvironment.setQualifiers(qualifiers)
            RuntimeEnvironment.setFontScale(fontScale)
            launch()
            fun look(step: String) {
                settleLayout(activity)
                shot("$name-$step")
                // The previews are pictures of a phone, cut off below like one.
                val previews = view<ViewGroup>(R.id.lookChooser).children.filterIsInstance<HomePreview>().toList() + view<HomePreview>(R.id.readyHome)
                previews.forEach { it.isInvisible = true }
                problems += layoutProblems(view(R.id.contentLayout)).map { "$name $step: $it" }
                previews.forEach { it.isVisible = true }
            }
            look("1-welcome")
            tap(R.id.nextButton)
            look("2-look-classic")
            tap(R.id.tourLookNew)
            look("2-look-new")
            tap(R.id.nextButton)
            for (scene in 0..3) {
                view<TourStageView>(R.id.stage).show(scene, byHand = false)
                look("3-stage-${scene + 1}")
            }
            tap(R.id.nextButton)
            look("4-access")
            access(granted = true)
            tap(R.id.nextButton)
            look("5-ready")
            access(granted = false)
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun theMovingPictures() {
        if (System.getenv("ORDO_SHOTS") == null) return
        for (night in listOf(true, false)) {
            close()
            reset()
            RuntimeEnvironment.setQualifiers(if (night) PHONE.replace("notnight", "night") else PHONE)
            val theme = if (night) "dark" else "light"
            launch()
            for (moment in listOf(0.15f, 0.35f, 0.6f, 0.9f, 1.3f)) {
                view<TourSignView>(R.id.welcomeSign).showAt(moment)
                settleLayout(activity)
                shot("move-$theme-welcome-${(moment * 100).toInt()}")
            }
            tap(R.id.nextButton)
            tap(R.id.tourLookNew)
            for (world in 1..5) {
                view<ViewGroup>(R.id.worldRow).getChildAt(world).performClick()
                settleLayout(activity)
                shot("move-$theme-world-$world")
            }
            view<ViewGroup>(R.id.worldRow).getChildAt(0).performClick()
            tap(R.id.nextButton)
            for (scene in 0..3) for (moment in listOf(0.3f, 0.8f, 1.2f, 1.6f, 2.0f)) {
                view<TourStageView>(R.id.stage).showAt(scene, moment)
                settleLayout(activity)
                shot("move-$theme-scene-${scene + 1}-${(moment * 100).toInt()}")
            }
            tap(R.id.nextButton)
            for (moment in listOf(0.7f, 1.05f, 1.3f)) {
                view<AccessPictureView>(R.id.accessPicture).showAt(moment)
                settleLayout(activity)
                shot("move-$theme-access-${(moment * 100).toInt()}")
            }
            access(granted = true)
            tap(R.id.nextButton)
            view<TourSignView>(R.id.readySign).isVisible = true
            for (moment in listOf(0.85f, 1.0f, 1.3f, 1.6f)) {
                view<TourSignView>(R.id.readySign).showAt(moment)
                settleLayout(activity)
                shot("move-$theme-ready-${(moment * 100).toInt()}")
            }
            access(granted = false)
        }
    }
}

private const val PHONE = "de-w412dp-h915dp-port-notnight-xhdpi"
