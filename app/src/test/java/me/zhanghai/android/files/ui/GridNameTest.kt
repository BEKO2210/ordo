/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.app.Activity
import android.os.Looper
import android.text.StaticLayout
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #677: the grid always cut names at the end, whatever the user had chosen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GridNameTest {
    private val long = "If You Don't Understand This You Will Never Get Rich.mkv"

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun view() = TextView(activity).also {
        // Posted work runs only for a view in a window.
        activity.setContentView(FrameLayout(activity).apply { addView(it, FrameLayout.LayoutParams(170, WRAP_CONTENT)) })
    }

    // TruncateAt is not resolvable on the unit-test compile classpath, so pass it reflectively.
    private val truncateAt = Class.forName("android.text.TextUtils\$TruncateAt")

    private fun show(name: String, where: String, view: TextView = view()): TextView {
        shadowOf(Looper.getMainLooper()).idle()
        WordBreaks::class.java.getMethod("showName", TextView::class.java, String::class.java, truncateAt)
            .invoke(WordBreaks, view, name, truncateAt.getField(where).get(null))
        shadowOf(Looper.getMainLooper()).idle()
        return view
    }

    private fun TextView.cut() = TextView::class.java.getMethod("getEllipsize").invoke(this).toString()

    private fun TextView.shown() = text.toString().replace("\u200B", "")

    @Test
    fun neitherCutSplitsAGraphemeWhenOnlyPartOfItWouldFit() {
        val shorten = WordBreaks::class.java.methods.single {
            it.name.startsWith("shortened") && it.parameterTypes.getOrNull(1) == truncateAt
        }
        val paint = TextView(activity).paint
        for (cluster in listOf("👍🏽", "🇩🇪", "👨‍👩‍👧‍👦", "ب\u0650")) {
            for (middle in listOf(false, true)) {
                val name = "a$cluster xyz ${cluster}z"
                val where = truncateAt.getField(if (middle) "MIDDLE" else "START").get(null)
                val lines = { candidate: String ->
                    val kept = candidate.replace("…\u200B", "")
                    val limit = if (middle) 2 * cluster.length else cluster.length
                    val text = if (kept.length <= limit) "a" else "a\nb\nc"
                    StaticLayout.Builder.obtain(text, 0, text.length, paint, 1000).build()
                }
                val result = shorten.invoke(WordBreaks, name, where, lines)
                assertEquals(name, if (middle) "a$cluster…\u200Bz" else "…\u200Bz", result)
            }
        }
    }

    @Test
    fun middleKeepsTheBeginningAndTheExtension() {
        val view = show(long, "MIDDLE")
        assertTrue(view.shown(), view.shown().matches(Regex("If You.*….*\\.mkv")))
        assertEquals(2, view.lineCount)
        assertEquals(long, view.contentDescription)
    }

    @Test
    fun startKeepsOnlyTheEnd() {
        val view = show(long, "START")
        assertTrue(view.shown(), view.shown().matches(Regex("….+\\.mkv")))
        assertTrue(view.lineCount <= 2)
    }

    @Test
    fun endAndMarqueeAreLeftToAndroid() {
        for (where in listOf("END", "MARQUEE")) {
            val view = show(long, where)
            assertEquals(long, view.shown())
            assertEquals("END", view.cut())
            assertEquals(2, view.maxLines)
        }
    }

    @Test
    fun aNameThatFitsStaysWhole() {
        assertEquals("Movies.ordolink", show("Movies.ordolink", "MIDDLE").shown())
    }

    @Test
    fun oneLongWordIsASingleLineCutWhereChosen() {
        for (where in listOf("START", "MIDDLE", "END")) {
            val view = show("confidentialconfidentialconfidentialconfidential", where)
            assertEquals(1, view.maxLines)
            assertEquals(where, view.cut())
        }
    }

    @Test
    fun aFolderKeepsItsDescription() {
        val view = view().apply { contentDescription = "Blue folder" }
        assertEquals("Blue folder", show(long, "MIDDLE", view).contentDescription)
    }

    @Test
    fun aRecycledRowForgetsTheShortenedName() {
        val view = show(long, "MIDDLE")
        show("a.txt", "MIDDLE", view)
        assertEquals("a.txt", view.shown())
    }
}
