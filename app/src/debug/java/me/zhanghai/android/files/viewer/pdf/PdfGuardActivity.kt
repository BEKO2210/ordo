/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.widget.ImageView
import java.io.File
import kotlin.concurrent.thread

// Only the shell can start this debug activity. Never accept a path or a caller-supplied memory limit.
class PdfGuardActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val stage = intent.getIntExtra("stage", -1)
        val run = intent.getLongExtra("run", -1)
        if (stage !in listOf(0, 64, 256) || run <= 0) return finish()
        val image = ImageView(this)
        setContentView(image)
        val metrics = resources.displayMetrics
        thread(name = "pdf-probe") {
            val client = PdfClient.get(this)
            fun fd(n: Int) = ParcelFileDescriptor.open(
                File(cacheDir, "probe-$run-$n.pdf"), ParcelFileDescriptor.MODE_READ_ONLY
            )
            fun valid(bitmap: Bitmap?) = bitmap != null &&
                bitmap.getPixel(bitmap.width / 2, bitmap.height / 2) == Color.BLACK &&
                bitmap.getPixel(2, 2) == Color.WHITE
            fun render(n: Int): Bitmap? = try {
                client.open(fd(n), null).use { it.render(0, metrics.widthPixels, metrics.heightPixels) }
            } catch (e: Exception) {
                Log.i("PdfGuard", "failure=${e.javaClass.simpleName}")
                null
            }
            pdfMemory("appStart-$run-$stage")
            val sampler = thread(name = "pdf-app-rss") {
                try {
                    while (true) {
                        Thread.sleep(50)
                        pdfMemory("appSample")
                    }
                } catch (_: InterruptedException) { }
            }
            try {
                val first = render(stage)
                val success = valid(first)
                first?.recycle()
                pdfMemory("appAfter")
                // No grace period for ActivityManager after a kill.
                val good = render(0)
                val recovered = valid(good)
                val preview = stage != 0 || runCatching {
                    val small = client.preview("probe-$run", 0, Color.WHITE, { fd(0) }) { _, _ -> 120 to 170 }
                    valid(small).also { small?.recycle() }
                }.getOrDefault(false)
                pdfMemory("appEnd")
                runOnUiThread {
                    image.setImageBitmap(good)
                    image.postOnAnimation {
                        image.postOnAnimation {
                            Log.i("PdfGuard", "done-$run-$stage first=$success recovered=$recovered " +
                                "preview=$preview t=${SystemClock.elapsedRealtime()}")
                        }
                    }
                }
            } finally {
                sampler.interrupt()
            }
        }
    }
}
