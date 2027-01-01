/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import org.robolectric.Shadows.shadowOf

/** Pictures of a screen for a person to look at, in the folder that ORDO_SHOTS names; without it nothing is written. */
val screenshotFolder: File? = System.getenv("ORDO_SHOTS")?.let(::File)?.takeIf { it.isDirectory }

/** Real photos to fill the screens with, from the folder that ORDO_SHOT_PHOTOS names, else "photos" in ORDO_SHOTS; empty without. */
val screenshotPhotos: List<File> =
    (System.getenv("ORDO_SHOT_PHOTOS")?.let(::File) ?: screenshotFolder?.resolve("photos"))?.listFiles { file -> file.extension == "jpg" }?.sorted().orEmpty()

/** What edge to edge has to keep clear of: 24 dp of status bar and of gesture bar. Robolectric's windows have none. */
fun showSystemBars(activity: Activity) {
    val height = (24 * activity.resources.displayMetrics.density).toInt()
    val insets = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, height, 0, 0))
        .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars(), Insets.of(0, height, 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, height))
        .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, height))
        .setVisible(WindowInsetsCompat.Type.systemBars(), true)
        .build()
    ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, insets)
}

/** Needs @GraphicsMode(NATIVE). [sheet] is a window over the activity, such as a dialog's. */
fun saveScreenshot(activity: Activity, name: String, sheet: Window? = null) {
    val folder = screenshotFolder ?: return
    val bitmap = picture(activity.window)
    if (sheet != null) Canvas(bitmap).run {
        // Robolectric dims nothing behind a window; a dialog stands in the middle.
        drawColor(0x99000000.toInt())
        val top = picture(sheet)
        drawBitmap(top, (width - top.width) / 2f, (height - top.height) / 2f, null)
    }
    File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    bitmap.recycle()
}

/** Through the renderer of a device where it runs, as the software canvas knows neither round clips nor blurs. */
internal fun picture(window: Window): Bitmap {
    val view = window.decorView
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    var copied = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching {
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
        PixelCopy.request(window, bitmap, { result -> copied = result == PixelCopy.SUCCESS }, Handler(Looper.getMainLooper()))
        shadowOf(Looper.getMainLooper()).idle()
    }.onFailure { it.printStackTrace() }
    if (!copied) view.draw(Canvas(bitmap))
    return bitmap
}
