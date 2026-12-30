/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.util

import android.app.Application
import android.os.StrictMode
import java.io.File
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Android looks at the disk to name the cache: a violation on the main thread of an S21 (29.12.2026). */
@RunWith(RobolectricTestRunner::class)
class LargeDraftsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val policies = mutableListOf<String>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        Class.forName("me.zhanghai.android.files.app.AppProviderKt").getDeclaredField("application").apply { isAccessible = true }
            .set(null, object : Application() {
                override fun getCacheDir(): File = temp.root.also { policies += StrictMode.getThreadPolicy().toString() }
            })
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyLog().build())
    }

    @After
    fun tearDown() {
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.LAX)
        useRobolectricApplication()
    }

    @Test
    fun theCacheIsNamedWithTheDiskAllowed() {
        val strict = StrictMode.getThreadPolicy().toString()
        val drafts = LargeDrafts("drafts")
        val name = drafts.write("eins", null)!!
        assertEquals("eins", drafts.read(name))
        drafts.delete(name)
        assertNull(drafts.read(name))
        assertEquals(4, policies.size)
        policies.forEach { assertNotEquals(strict, it) }
        assertEquals("allowed for no longer than that", strict, StrictMode.getThreadPolicy().toString())
    }

    /** The name comes from a saved state: it names a draft and nothing else. */
    @Test
    fun aNameThatIsNoDraftsReachesNoFile() {
        val drafts = LargeDrafts("drafts")
        val outside = File(temp.root, "a.draft").apply { writeText("fremd") }
        val other = File(temp.root, "drafts/ab.txt").apply { parentFile!!.mkdirs(); writeText("fremd") }
        for (name in listOf("../a.draft", "ab.txt", outside.path, "", ".", "..", "a/../../a.draft", "a.draft/", "A.draft", "\u0000.draft")) {
            assertNull(name, drafts.read(name))
            drafts.delete(name)
            assertNotNull(name, runCatching { drafts.replace(name, "x") }.exceptionOrNull())
        }
        assertEquals("fremd", outside.readText())
        assertEquals("fremd", other.readText())
    }

    /** One nobody came back for goes after a week, but not where it was promised to stay; half an emoji comes back as it was. */
    @Test
    fun anOldDraftGoesUnlessItWasPromisedToStay() {
        for ((directory, drafts) in listOf("week" to LargeDrafts("week"), "stays" to LargeDrafts("stays", maxAgeMillis = null))) {
            val old = drafts.write("\ud83d alt", null)!!
            assertEquals("\ud83d alt", drafts.read(old))
            assertTrue(File(temp.root, "$directory/$old").setLastModified(System.currentTimeMillis() - 8L * 24 * 3600 * 1000))
            drafts.write("neu", null)
            assertEquals(if (directory == "week") null else "\ud83d alt", drafts.read(old))
        }
    }
}
