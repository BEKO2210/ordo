/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import me.zhanghai.android.files.ai.CommandNetPlan
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.gallery.GalleryImage
import me.zhanghai.android.files.gallery.GalleryQuery
import me.zhanghai.android.files.gallery.filterGalleryImages
import me.zhanghai.android.files.gallery.parseGalleryQuery
import me.zhanghai.android.files.util.TextCharset
import me.zhanghai.android.files.viewer.audio.M3u
import me.zhanghai.android.files.viewer.video.subtitles.ReadingAid
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleTimeline.Entry
import org.json.JSONException
import org.junit.Test

class InputLawTest {
    @Test(timeout = 9000)
    fun planReadersHandleDamagedAnswers() {
        val sample = CommandPlan("copy", "Docs", "Photos", extensions = listOf("png")).toJson().toByteArray()
        val deep = """{"x":""" + "[".repeat(10_000) + "]".repeat(10_000) + "}"
        draws(12609, checkMemory = true, edges = listOf(sample, deep.toByteArray()), generate = { mutate(sample) }) {
            val text = it.decodeToString()
            val plan = CommandPlan.parse(text)
            val map = CommandNetPlan.raw(text)
            if (it.contentEquals(sample)) check(plan?.source == "Docs" && map?.get("destination") == "Photos")
            if (text == deep) check(plan == null && map == null)
            if (plan != null) {
                check(plan.olderThanDays in 0..36500 && plan.newerThanDays in 0..36500)
                check(plan.limit >= 0 && plan.largerThanBytes >= 0)
            }
        }
    }

    @Test
    fun planUnitsAndFields() {
        val plan = CommandPlan("show", "Docs", olderThan = 2, newerThan = 3, ageUnit = "months",
            largerThan = 4, limit = 5, excludeTerms = listOf("x"), minBytes = 2, maxBytes = 8)
        check(plan.olderThanDays == 60 && plan.newerThanDays == 90 && plan.largerThanBytes == 4_000_000L)
        check(plan.copy(ageUnit = "years").olderThanDays == 730)
        check(plan.copy(olderThan = Int.MAX_VALUE).olderThanDays == 36_500)
        check(plan.hasExclusion && CommandPlan.parse(plan.toJson()) == plan)
        check(CommandPlan.parse("""{"limit":-1,"min_bytes":-1}""") == CommandPlan("none", ""))
        check(CommandPlan.parse("{") == null)
    }

    @Test(timeout = 9000)
    fun recipeCanBeSavedAgainOrRefused() {
        val sample = EditRecipe(listOf(ExposureOperation(1f))).toJson().toByteArray()
        draws(12610, checkMemory = true, edges = listOf(sample), generate = { mutate(sample) }) { bytes ->
            val loaded = try {
                EditRecipe.parse(bytes.decodeToString())
            } catch (_: JSONException) {
                return@draws
            } catch (_: IllegalArgumentException) {
                return@draws
            }
            val saved = loaded.recipe.toJson()
            check(EditRecipe.parse(saved).recipe.toJson() == saved)
        }
    }

    @Test(timeout = 9000)
    fun queriesHaveOrderedBounds() {
        val today = LocalDate.of(2026, 3, 29)
        val zone = ZoneId.of("Europe/Berlin")
        val samples = listOf("today", "29 March", "31.12.2025–2.1.2026", "März 2026", "Grüße").map { it.toByteArray() }
        draws(12611, checkMemory = true, edges = samples, generate = { mutate(samples.random(this)) }) { bytes ->
            val text = bytes.decodeToString()
            val query = parseGalleryQuery(text, today, zone)
            if (query is GalleryQuery.DateRange) check(query.startMillis < query.endMillisExclusive)
        }
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val images = listOf(start - 1, start, end - 1, end).map { GalleryImage("$it", "a", "image/jpeg", it, 0) }
        check(filterGalleryImages(images, "29 March", today, zone) == images.subList(1, 3))
        check(parseGalleryQuery("2.1.–1.1.2026", today, zone) is GalleryQuery.Name)
    }

    @Test(timeout = 9000)
    fun playlistsResolveAndReorder() {
        val dir = File("/music/lists")
        val samples = listOf("\uFEFF#EXTM3U\r\n#EXTINF:2,A\r\n../a.mp3\r\nb.mp3",
            "[playlist]\nFile1=../a.mp3\nNumberOfEntries=1\nVersion=2\n").map { it.toByteArray() }
        // PLS has a MIME mapping only. Its text can still appear in a file labelled M3U.
        draws(12612, checkMemory = true, edges = samples, generate = { mutate(samples.random(this)) }) { bytes ->
            val text = TextCharset.decode(bytes).text
            val paths = M3u.parse(text, dir)
            check(paths.all { it.startsWith('/') && M3u.normalize(it) == it })
        }
        check(M3u.parse("\uFEFF#EXTM3U\n #comment\n..\\b\nfile:///a\n c ", dir) ==
            listOf("/music/b", "/a", "/music/lists/ c "))
        check(M3u.relative("/other/a", dir.path) == "/other/a")
        val paths = listOf("/music/a", "/music/lists/#b", "/other/c")
        check(M3u.parse(M3u.write(paths, dir), dir) == paths)
        val input = "#EXTM3U\r\n#EXTINF:1,A\r\na\r\nb"
        check(M3u.reorder(input, dir, listOf(1, 0)) == "#EXTM3U\r\nb\n#EXTINF:1,A\r\na\r\n")
        val (rest, taken) = M3u.take(input, dir, "/music/lists/a")
        check(rest == "#EXTM3U\r\nb")
        check(M3u.putBack(rest, dir, "/music/lists/a", taken) == input)
        check(M3u.putBack(input, dir, "/music/lists/a", taken) == input)
    }

    @Test
    fun simultaneousCuesUseNextDistinctStart() {
        val entries = listOf(Entry(500_000, 900_000, listOf("C")), Entry(0, 1, listOf("A")), Entry(0, 2, listOf("B")))
        val extended = ReadingAid.extend(entries, 17) { it.single() }
        check(extended.map { it.endUs } == listOf(500_000L, 500_000L, 1_500_000L))
        val exact = Entry(0, 1_000_000, listOf("x".repeat(17)))
        check(!ReadingAid.extend(listOf(exact), 17) { it.single() }.single().fast)
        check(ReadingAid.cps("a", 0) == Double.POSITIVE_INFINITY)
    }
}
