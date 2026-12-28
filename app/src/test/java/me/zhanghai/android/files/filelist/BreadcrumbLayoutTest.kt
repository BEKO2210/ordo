/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.graphics.Rect
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.BreadcrumbItemBinding
import me.zhanghai.android.files.player.installTestFileSystem
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
class BreadcrumbLayoutTest {
    private val listener = RecordingListener()

    @Before
    fun setUp() {
        useRobolectricApplication()
        installTestFileSystem()
    }

    @Test
    fun rootDeepAndArchiveItemsRenderAndNavigateToTheirPaths() {
        val root = Paths.get("/")
        val storage = Paths.get("/storage")
        val deep = Paths.get("/storage/documents/reports")
        val archive = Paths.get("/downloads/backup.zip").createArchiveRootPath()
        val layout = BreadcrumbLayout(RuntimeEnvironment.getApplication()).apply {
            setListener(listener)
            setData(
                BreadcrumbData(
                    listOf(root, storage, deep, archive),
                    listOf("Root", "Storage", "Reports", "backup.zip").map { label ->
                        { _: Context -> label }
                    },
                    selectedIndex = 3
                )
            )
        }
        val items = (layout.getChildAt(1) as HorizontalScrollView).getChildAt(0) as LinearLayout

        assertEquals(4, items.childCount)
        assertEquals("Root", bindingAt(items, 0).text.text.toString())
        assertEquals("Reports", bindingAt(items, 2).text.text.toString())
        assertEquals("backup.zip", bindingAt(items, 3).text.text.toString())
        assertTrue(items.getChildAt(3).isActivated)
        assertFalse(bindingAt(items, 3).arrowImage.isVisible)
        assertTrue(bindingAt(items, 0).arrowImage.isVisible)

        items.getChildAt(3).performClick()
        assertTrue(listener.navigated.isEmpty())
        items.getChildAt(2).performClick()
        assertEquals(listOf(deep), listener.navigated)
        items.getChildAt(0).performClick()
        assertEquals(listOf(deep, root), listener.navigated)
        val menu = menuAt(items, 3)
        assertTrue(menu.menu.performIdentifierAction(R.id.action_copy_path, 0))
        assertEquals(listOf(archive), listener.copied)
        assertTrue(menu.menu.performIdentifierAction(R.id.action_open_in_new_task, 0))
        assertEquals(listOf(archive), listener.openedInNewTask)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun homeStaysAtTheStartWhenThePathScrollsInEitherDesignAndDirection() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles)
        for (design in listOf(false, true)) for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
            val layout = BreadcrumbLayout(context).apply {
                layoutDirection = direction
                if (design) setUpDesign()
                setListener(listener)
                setData(BreadcrumbData(
                    (0..20).map { Paths.get("/folder$it") },
                    (0..20).map { index -> { _: Context -> "Long folder name $index" } }, 20
                ))
            }
            val width = (320 * context.resources.displayMetrics.density).toInt()
            layout.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            layout.layout(0, 0, width, layout.measuredHeight)
            val home = layout.findViewById<View>(R.id.action_home)
            val scroll = layout.getChildAt(1) as HorizontalScrollView
            val start = home.left
            assertEquals(home.width + scroll.width, width)
            if (direction == View.LAYOUT_DIRECTION_LTR) {
                assertEquals(home.right, scroll.left)
            } else {
                assertEquals(scroll.right, home.left)
            }
            assertTrue(scroll.clipChildren)
            assertTrue(scroll.clipToPadding)
            val items = scroll.getChildAt(0) as LinearLayout
            for (offset in listOf(0, 500, items.width - scroll.width)) {
                scroll.scrollTo(offset, 0)
                if (offset > 0) assertTrue(scroll.scrollX > 0)
                assertEquals(start, home.left)
                val homeBounds = Rect()
                val clipBounds = Rect()
                assertTrue(home.getGlobalVisibleRect(homeBounds))
                assertTrue(scroll.getGlobalVisibleRect(clipBounds))
                assertFalse(Rect.intersects(homeBounds, clipBounds))
                var visibleTexts = 0
                for (index in 0 until items.childCount) {
                    val textBounds = Rect()
                    if (bindingAt(items, index).text.getGlobalVisibleRect(textBounds)) {
                        ++visibleTexts
                        assertTrue(clipBounds.contains(textBounds))
                        assertFalse(Rect.intersects(homeBounds, textBounds))
                    }
                }
                assertTrue(visibleTexts > 0)
                assertEquals(emptyList<String>(), layoutProblems(layout))
            }
            assertEquals(context.getString(R.string.navigation_home), home.contentDescription)
            assertTrue(home.width >= 48 * context.resources.displayMetrics.density)
            assertTrue(home.height >= 48 * context.resources.displayMetrics.density)
            assertEquals(if (direction == View.LAYOUT_DIRECTION_LTR) 0 else width - home.width, home.left)
            assertTrue(home.isVisible)
            layout.setPickerMode(true)
            assertFalse(home.isVisible)
            layout.setPickerMode(false)
            assertTrue(home.isVisible)
        }
    }

    private fun bindingAt(items: LinearLayout, index: Int): BreadcrumbItemBinding =
        tagAt(items, index).first

    private fun menuAt(items: LinearLayout, index: Int): PopupMenu =
        tagAt(items, index).second

    @Suppress("UNCHECKED_CAST")
    private fun tagAt(items: LinearLayout, index: Int): Pair<BreadcrumbItemBinding, PopupMenu> =
        items.getChildAt(index).tag as Pair<BreadcrumbItemBinding, PopupMenu>

    private class RecordingListener : BreadcrumbLayout.Listener {
        val navigated = mutableListOf<Path>()
        val copied = mutableListOf<Path>()
        val openedInNewTask = mutableListOf<Path>()

        override fun navigateTo(path: Path) {
            navigated.add(path)
        }

        override fun copyPath(path: Path) {
            copied.add(path)
        }

        override fun openInNewTask(path: Path) {
            openedInNewTask.add(path)
        }
    }
}
