/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.DeviceMemory
import me.zhanghai.android.files.editor.image.ai.ImageAi
import me.zhanghai.android.files.editor.image.ai.ImageAiModel
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.editor.image.ImageEditorViewModel
import me.zhanghai.android.files.editor.image.LinearGradientMask
import me.zhanghai.android.files.editor.image.LocalAdjustmentOperation
import me.zhanghai.android.files.editor.image.MaskPoint
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Draws the studio with a real photo into PNG files, the way a device's hardware renderer does. */
internal class StudioShots(private val folder: File) {
    private lateinit var activity: ImageEditorActivity

    fun run() {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        session("de-w411dp-h891dp-xxhdpi", 1f, "phone", "lake-tall.jpg", STUDIO_TOOLS)
        session("de-w411dp-h891dp-xxhdpi", 1f, "wide", "lake.jpg", listOf(Tool.LIGHT, Tool.COLOR, Tool.LOOKS))
        session("de-w360dp-h740dp-xxhdpi", 1f, "small", "dog.jpg", listOf(Tool.AI, Tool.LIGHT, Tool.LOCAL))
        session("de-w320dp-h640dp-xhdpi", 2f, "font200", "dog.jpg", listOf(Tool.AI, Tool.LIGHT, Tool.LOOKS, Tool.CROP, Tool.DETAIL))
        session("de-w891dp-h411dp-land-xxhdpi", 1f, "side", "lake.jpg", listOf(Tool.AI, Tool.LIGHT, Tool.LOOKS, Tool.CROP, Tool.CURVES))
        session("de-w1280dp-h800dp-land-xhdpi", 1f, "tablet", "lake.jpg", listOf(Tool.AI, Tool.LIGHT, Tool.LOOKS, Tool.CROP, Tool.LOCAL, Tool.CURVES, Tool.HSL, Tool.GRADING))
    }

    private fun session(qualifiers: String, font: Float, name: String, photo: String, tools: List<Tool>) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        useRobolectricApplication()
        Settings.DESIGN.putValue("golden")
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = File(folder, photo)
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        activity = controller.get()
        val model = ViewModelProvider(activity.supportFragmentManager.fragments.single())[ImageEditorViewModel::class.java]
        waitFor { model.uiState.value.preview != null }
        settle()
        for (tool in tools) {
            activity.findViewById<ViewGroup>(R.id.toolRow).children.single { it.tag == tool }.performClick()
            settle()
            when (tool) {
                Tool.LIGHT -> {
                    repeat(9) { activity.findViewById<View>(R.id.plus).performClick() }
                    model.set(me.zhanghai.android.files.editor.image.ExposureOperation(.36f))
                    model.set(me.zhanghai.android.files.editor.image.ContrastOperation(1.18f))
                    model.set(me.zhanghai.android.files.editor.image.ToneOperation(highlights = -.5f, shadows = .24f))
                }
                Tool.LOOKS -> {
                    waitFor { model.uiState.value.looks.isNotEmpty() && model.uiState.value.looks.all { it.bitmap != null } }
                    settle()
                    activity.findViewById<View>(R.id.specialControl).cards().first { it.contentDescription == "Warm" }.performClick()
                    repeat(20) { activity.findViewById<View>(R.id.minus).performClick() }
                }
                Tool.COLOR -> if (name == "phone") {
                    activity.findViewById<View>(R.id.studioCompare).performClick()
                    settle()
                    shot("phone-compare")
                    activity.findViewById<View>(R.id.studioCompare).performClick()
                }
                Tool.GRADING -> model.set(me.zhanghai.android.files.editor.image.ColorGradingOperation(
                    shadowsHue = 210f, shadowsAmount = .6f, highlightsHue = 35f, highlightsAmount = .7f))
                else -> Unit
            }
            settle()
            settle()
            if (tool == Tool.AI) {
                val page = activity.findViewById<View>(R.id.studioContent).each().first { it is AiStudioPage } as AiStudioPage
                waitFor { page.aiCards().all { it.hint != null } }
                // The test machine has no 64-bit runtime for the models: show what a device sees.
                page.show(AiStudioState(true, mapOf(AiCard.CUTOUT to 183_123_818L, AiCard.ERASE to 14_134_376L), 2_452_346L))
                settle()
            }
            shot("$name-${tool.name.lowercase()}")
            if (tool == Tool.AI) {
                val page = activity.findViewById<View>(R.id.studioContent).each().first { it is AiStudioPage } as AiStudioPage
                if (name == "phone") cards()
                page.show(AiStudioState(true, emptyMap(), 0))
                eraseStep(name, model)
            }
            if (tool == Tool.LOCAL) areaStep(name)
        }
        controller.pause().stop().destroy()
    }

    private fun eraseStep(name: String, model: ImageEditorViewModel) {
        val fragment = activity.supportFragmentManager.fragments.single()
        val step = fragment.javaClass.getDeclaredField("aiStep").apply { isAccessible = true }.get(fragment) as AiStepFlow
        fragment.javaClass.getDeclaredMethod("openAiMode", me.zhanghai.android.files.editor.image.AiMode::class.java)
            .apply { isAccessible = true }.invoke(fragment, me.zhanghai.android.files.editor.image.AiMode.ERASE)
        settle()
        shot("$name-ai-erase")
        if (name != "phone") return
        val stroke = me.zhanghai.android.files.editor.image.BrushStroke(
            List(20) { MaskPoint(.78f + it * .009f, .5f + .01f * kotlin.math.sin(it.toFloat())) }, .12f, .3f)
        model.eraseStrokes = me.zhanghai.android.files.editor.image.BrushMask(listOf(stroke))
        step.update(model.uiState.value)
        settle()
        shot("$name-ai-erase-b")
        step.update(model.uiState.value.copy(exportProgress = .62f, exportTitle = R.string.image_editor_ai_erasing))
        settle()
        shot("$name-ai-erase-c")
        mockkObject(ImageAi)
        try {
            every { ImageAi.erase(any(), any(), any(), any()) } returns Unit
            model.erase(ImageAiModel.MI_GAN)
            waitFor { model.uiState.value.hasAi && !step.isOpen }
            settle()
            shot("$name-ai-erase-d")
        } finally {
            unmockkObject(ImageAi)
        }
    }

    /** A part of the photo in its three steps, then a second one. */
    private fun areaStep(name: String) {
        fun panel() = activity.findViewById<View>(R.id.controls).each()
        panel().filterIsInstance<AreaCardView>().first().performClick()
        settle()
        shot("$name-local-place")
        panel().filterIsInstance<android.widget.TextView>().first { it.text.toString() == "Weiter" }.performClick()
        settle()
        repeat(6) { activity.findViewById<View>(R.id.minus).performClick() }
        settle()
        shot("$name-local-change")
    }

    /** The cards over the picture: loading a model, working, done, failed. */
    private fun cards() {
        val fragment = activity.supportFragmentManager.fragments.single()
        val studio = fragment.javaClass.getDeclaredField("studio").apply { isAccessible = true }.get(fragment) as EditorStudio
        val page = activity.findViewById<View>(R.id.studioContent).each().first { it is AiStudioPage } as AiStudioPage
        page.show(AiStudioState(false, emptyMap(), 0))
        settle()
        shot("phone-ai-unsupported")
        studio.askToDownload(R.string.image_editor_ai_erase, activity.getString(R.string.image_editor_ai_download_text, "14 MB") + "\n\n" +
            DeviceMemory.memoryLine(activity, 3_700_000_000L, DeviceMemory.SMALL_AI_RAM) + "\n" +
            DeviceMemory.spaceLine(activity, 20_000_000_000L, 78_000_000L), "14 MB") {}
        settle()
        shot("phone-ai-download")
        studio.onBack()
        val download = studio.downloadView(R.string.image_editor_ai_subject) {}
        download.show("67 MB von 183 MB", .37f)
        settle()
        shot("phone-ai-loading")
        download.close()
        studio.showAiStudio(false)
        settle()
        val scan = activity.findViewById<View>(R.id.previewContainer).each().first { it is ScanLightView }
        scan.visibility = View.VISIBLE
        studio.showWork(R.string.image_editor_ai_erasing, .62f) {}
        settle()
        // The test's clock runs a repeating animation only once: put the light where a glance would find it.
        ScanLightView::class.java.getDeclaredField("at").apply { isAccessible = true }.setFloat(scan, .55f)
        scan.invalidate()
        shot("phone-ai-working")
        studio.hideWork()
        scan.visibility = View.GONE
        studio.showDone("/storage/emulated/0/DCIM/Camera", {}) {}
        settle()
        shot("phone-ai-done")
        studio.onBack()
        studio.showFailed(R.string.image_editor_error)
        settle()
        shot("phone-ai-failed")
        studio.onBack()
        studio.showAiStudio(true)
        settle()
    }

    private fun View.each(): Sequence<View> = sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.each() } ?: emptySequence())
    private fun View.cards() = each().filterIsInstance<LookCardView>()
    private fun View.aiCards() = each().filterIsInstance<AiCardView>().toList()
    private fun View.find(text: String) = each().filterIsInstance<android.widget.TextView>().first { it.text.toString() == text }

    private fun settle() = repeat(8) { settleLayout(activity) }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.yield()
        }
    }

    private fun shot(name: String) {
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        var result = -1
        PixelCopy.request(activity.window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
        check(result == PixelCopy.SUCCESS) { "PixelCopy $result" }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
