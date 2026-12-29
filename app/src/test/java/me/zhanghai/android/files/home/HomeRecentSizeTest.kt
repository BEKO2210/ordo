/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.SignOnGlassDrawable
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HomeRecentSizeTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.DESIGN.putValue("golden")
    }

    @After
    fun tearDown() {
        Settings.DESIGN.putValue("classic")
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun context(width: Int, height: Int, fontScale: Float = 1f): ContextThemeWrapper {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        RuntimeEnvironment.setFontScale(fontScale)
        return ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Material3)
    }

    private fun adapter(row: Boolean, width: Int, count: Int = 20) = RecentFileAdapter({}, { _, _ -> }).apply {
        isRow = row
        columns = homeRecentColumns(width, Settings.isNewDesign)
        nameLines = homeRecentNameLines(width, Settings.isNewDesign)
        items = List(count) { index ->
            val name = "Holiday-photo-$index.png"
            RecentFile(Paths.get("/storage/emulated/0/Pictures/$name"), Uri.parse("file:///$name"), name, "image/png", null)
        }
    }

    private fun measure(view: View, width: Int, height: Int? = null) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height ?: 0, if (height == null) View.MeasureSpec.UNSPECIFIED else View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun recentList(width: Int, height: Int, fontScale: Float, row: Boolean): RecyclerView {
        val context = context(width, height, fontScale)
        return RecyclerView(context).apply {
            setPadding(8, 0, 8, 0)
            val recent = adapter(row, width)
            layoutManager = if (row) LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
                else GridLayoutManager(context, recent.columns)
            adapter = recent
            measure(this, width)
        }
    }

    @Test
    fun rowAndGridGivePicturesMoreRoomAtEveryWindowAndFontSize() {
        for (width in listOf(320, 360, 412, 600, 840)) for (fontScale in listOf(1f, 2f)) for (row in listOf(false, true)) {
            val list = recentList(width, 915, fontScale, row)
            val tile = list.getChildAt(0)
            val image = tile.findViewById<PhiImageView>(R.id.thumbnailImage)
            val name = tile.findViewById<TextView>(R.id.nameText)
            val margins = tile.layoutParams as ViewGroup.MarginLayoutParams
            assertEquals(2, name.maxLines)
            assertTrue(name.height >= name.lineHeight + name.paddingTop + name.paddingBottom)
            assertTrue(tile.height + margins.topMargin + margins.bottomMargin <= 915 / 3)
            assertEquals(minOf(image.width * 4 / 3, 915 / 3 - image.captionHeight), image.height)
            assertTrue(image.background is GlassDrawable)
            assertTrue(image.drawable is SignOnGlassDrawable)
            assertEquals(ImageView.ScaleType.FIT_XY, image.scaleType)
            if (width < 600) {
                assertEquals(3, (list.adapter as RecentFileAdapter).columns)
                if (row) {
                    val third = list.getChildAt(2)
                    assertTrue(third.left < width && third.right > width)
                    assertTrue(image.height >= image.width * 4 / 3 - 1)
                }
            }
        }
    }

    @Test
    fun lowLandscapeWindowsKeepThePreviousPreviewHeight() {
        for ((width, height) in listOf(840 to 360, 915 to 412, 600 to 320)) for (row in listOf(false, true)) {
            val list = recentList(width, height, 2f, row)
            val image = list.getChildAt(0).findViewById<PhiImageView>(R.id.thumbnailImage)
            assertEquals(phiTileHeight(image.legacyWidth), image.height)
        }
    }

    @Test
    fun classicKeepsFourTilesAndLandscapePreviews() {
        Settings.DESIGN.putValue("classic")
        val list = recentList(412, 915, 1f, true)
        assertEquals(4, (list.adapter as RecentFileAdapter).columns)
        val image = list.getChildAt(0).findViewById<PhiImageView>(R.id.thumbnailImage)
        assertEquals(phiTileHeight(image.width), image.height)
        assertFalse(image.focusCropEnabled)
    }

    @Test
    fun recycledPictureReturnsToAnUndistortedSignOnGlass() {
        val context = context(412, 915)
        val list = RecyclerView(context).apply { layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context) }
        val adapter = adapter(true, 412)
        val holder = adapter.onCreateViewHolder(list, 0)
        adapter.onBindViewHolder(holder, 0)
        measure(holder.itemView, holder.itemView.layoutParams.width)
        val image = holder.itemView.findViewById<PhiImageView>(R.id.thumbnailImage)
        image.setImageDrawable(BitmapDrawable(context.resources, Bitmap.createBitmap(100, 300, Bitmap.Config.ARGB_8888)))
        image.focusCropEnabled = true
        assertEquals(ImageView.ScaleType.MATRIX, image.scaleType)
        assertTrue(image.background is GlassDrawable)
        adapter.onViewRecycled(holder)
        adapter.onBindViewHolder(holder, 1)
        assertFalse(image.focusCropEnabled)
        assertEquals(ImageView.ScaleType.FIT_XY, image.scaleType)
        assertTrue(image.imageMatrix.isIdentity)
        assertTrue(image.drawable is SignOnGlassDrawable)
    }

    @Test
    fun firstCategoryRowRemainsVisibleOnA412By915Phone() {
        for (row in listOf(true, false)) for (fontScale in listOf(1f, 2f)) {
            val context = context(412, 915, fontScale)
            val binding = HomeFragmentBinding.inflate(LayoutInflater.from(context))
            GoldenHome(binding, {}, {})
            binding.permissionCard.visibility = View.GONE
            binding.recentEmpty.visibility = View.GONE
            binding.scrollView.setPadding(0, 100, 0, 50)
            val recent = adapter(row, 412, if (row) 20 else homeRecentGridRows(915, true, fontScale) * 3)
            if (!row) assertEquals(if (fontScale == 2f) 3 else 6, recent.itemCount)
            binding.recentList.layoutManager = if (row) LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
                else GridLayoutManager(context, 3)
            binding.recentList.adapter = recent
            val categories = TileAdapter().apply {
                columns = homeGoldenColumns(9, 412, fontScale)
                items = List(9) { HomeTile(R.drawable.image_icon_white_24dp, R.string.home_category_images, R.color.home_images, "12") {} }
            }
            binding.categoryList.layoutManager = categories.createLayoutManager(context)
            binding.categoryList.adapter = categories
            measure(binding.root, 412, 915)
            val first = binding.categoryList.getChildAt(0)
            val bounds = Rect()
            first.getDrawingRect(bounds)
            binding.root.offsetDescendantRectToMyCoords(first, bounds)
            assertTrue("row=$row font=$fontScale bottom=${bounds.bottom}", bounds.bottom <= 915 - 50)
            assertTrue(bounds.top >= 100)
        }
    }
}
