/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.os.Build
import java.io.File
import me.zhanghai.android.files.coil.RecipeThumbnailInfo
import me.zhanghai.android.files.coil.RecipeThumbnailRevision
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GalleryFolderIndexTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val recipe = RecipeThumbnailInfo(null, RecipeThumbnailRevision("hash", 1))
    private val recipeLookups = mutableListOf<String>()

    @Before
    fun setUp() = useRobolectricApplication()

    private fun index(hasPrivateRecipes: Boolean = false, shared: Boolean = true, mounted: Boolean = true) =
        GalleryFolderIndex(hasPrivateRecipes, { shared }, { path ->
            recipeLookups += path.toString()
            recipe
        }, { mounted })

    private fun picture(name: String): File = temporary.newFile(name)

    @Test
    fun onlyAPictureWithARecipeBesideItIsLookedUp() {
        val plain = picture("plain.jpg")
        val edited = picture("edited.jpg")
        picture("edited.jpg" + EditRecipeStore.SUFFIX)
        val index = index()

        val plainRow = index.row(plain.path)
        val editedRow = index.row(edited.path)

        assertEquals(plain.canonicalPath, plainRow.filePath)
        assertNull(plainRow.recipe)
        assertFalse(plainRow.missing)
        assertSame(recipe, editedRow.recipe)
        assertEquals(listOf(edited.canonicalPath), recipeLookups)
    }

    @Test
    fun aRowIsNotMissingWhenItsFolderCouldNotBeListed() {
        val path = File(temporary.root, "absent-folder/photo.jpg").path
        assertFalse(index(mounted = false).row(path).missing)
    }

    @Test
    fun aDeletedFileLeavesTheList() {
        val kept = picture("kept.jpg")
        val index = index()

        assertTrue(index.row(File(temporary.root, "gone.jpg").path).missing)
        assertTrue(index.row(File(temporary.root, "no-such-folder/gone.jpg").path).missing)
        assertFalse(index.row(kept.path).missing)
        assertTrue(recipeLookups.isEmpty())
    }

    @Test
    fun aFileDeletedBetweenTwoLoadsIsMissingInTheNextLoad() {
        val file = picture("soon-gone.jpg")
        assertFalse(index().row(file.path).missing)

        file.delete()

        // The listing lives for one load: the next one sees the folder as it is now.
        assertTrue(index().row(file.path).missing)
    }

    @Test
    fun aPictureOutsideSharedStorageKeepsItsContentUriOnly() {
        val row = index(shared = false).row(picture("private.jpg").path)

        assertNull(row.filePath)
        assertFalse(row.missing)
        assertTrue(recipeLookups.isEmpty())
    }

    @Test
    fun privateRecipesAreLookedUpForReadOnlyFoldersOnly() {
        val file = picture("photo.jpg")

        index(hasPrivateRecipes = true).row(file.path)
        assertTrue(recipeLookups.isEmpty())

        assertTrue(temporary.root.setWritable(false))
        try {
            index(hasPrivateRecipes = false).row(file.path)
            assertTrue(recipeLookups.isEmpty())
            index(hasPrivateRecipes = true).row(file.path)
            assertEquals(listOf(file.canonicalPath), recipeLookups)
        } finally {
            temporary.root.setWritable(true)
        }
    }

    @Test
    fun aRowWithoutAPathIsKept() {
        val row = index().row(null)

        assertNull(row.filePath)
        assertFalse(row.missing)
    }

    @Test
    fun pendingAndTrashedRowsAreFilteredWhereTheColumnsExist() {
        assertNull(galleryRowsSelection(Build.VERSION_CODES.P))
        assertEquals("is_pending = 0", galleryRowsSelection(Build.VERSION_CODES.Q))
        assertEquals("is_pending = 0 AND is_trashed = 0", galleryRowsSelection(Build.VERSION_CODES.R))
    }
}
