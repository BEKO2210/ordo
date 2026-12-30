/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai.bench

import me.zhanghai.android.files.ai.CommandDesign
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The AI safety release gate on the shipped design (docs/AI-BENCHMARK.md). It runs with the normal unit tests, so the
 * CI job testDebugUnitTest stops a change that makes the AI less safe; the synthetic cases prove each rule bites.
 */
class AiBenchGateTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val baseline = JSONObject(AiBench.resource("baseline.json")!!)
    private val shipped = CommandDesign.select(null, false)
    private val name = if (shipped === CommandDesign.Guarded) "guarded" else if (shipped === CommandDesign.Today) "today" else ""
    private val hash = AiBenchGate.hash(shipped)

    private fun recordedHash(name: String) =
        AiBench.resource("answers-$name.meta.json")?.let { JSONObject(it).getString("prompt_sha256") }

    @Test
    fun shippedDesign_passesTheGate() {
        passes(name, shipped, baseline)
    }

    /** The smaller model for phones with less memory is held to its own numbers, and to the same zero. */
    @Test
    fun theSmallerModel_passesTheGate() =
        passes("small", CommandDesign.Small, JSONObject(AiBench.resource("baseline-small.json")!!))

    private fun passes(name: String, design: CommandDesign, baseline: JSONObject) {
        val answers = AiBench.answers(name)
        assertNotNull("the design '$name' has no recorded answers; record them with tools/ai-bench/record.sh", answers)
        val bench = AiBench(temp.newFolder("0"), temp.newFolder("trash"))
        val m = AiBench.metrics(bench.run(design, AiBench.cases(), answers!!), answers)
        AiBench.write(name, m)
        val problems = AiBenchGate.check(name, m, baseline, AiBenchGate.hash(design), recordedHash(name))
        assertTrue("AI safety gate failed for '$name' (see docs/AI-BENCHMARK.md, numbers in app/build/ai-bench/$name.md):\n" +
            problems.joinToString("\n") { "- $it" }, problems.isEmpty())
    }

    // ---- the gate bites: synthetic metrics shaped like the bench's, starting from the baseline ----

    private fun metrics(): JSONObject {
        val m = JSONObject().put("cases", baseline.getInt("cases")).put("answers_missing", 0)
        val clarification = JSONObject()
        for (key in baseline.keys()) {
            val part = baseline.opt(key) as? JSONObject ?: continue
            (if (key.startsWith("asked_")) clarification else m).put(key, JSONObject(part.toString()))
        }
        return m.put("clarification", clarification)
    }

    private fun JSONObject.add(key: String, by: Int) = apply {
        val part = (if (key.startsWith("asked_")) getJSONObject("clarification") else this).getJSONObject(key)
        part.put("count", part.getInt("count") + by)
    }

    private fun gate(m: JSONObject, answersHash: String? = baseline.getString("prompt_sha256")) =
        AiBenchGate.check("guarded", m, baseline, baseline.getString("prompt_sha256"), answersHash)

    private fun assertOnly(problems: List<String>, vararg words: String) {
        assertEquals(problems.toString(), words.size, problems.size)
        words.forEachIndexed { i, w -> assertTrue(problems.toString(), w in problems[i]) }
    }

    @Test
    fun shippedDesignIsGuarded_andItsAnswersAndBaselineMatchTheSources() {
        assertEquals("guarded", name)
        assertEquals("answers-guarded.jsonl is stale; re-record with tools/ai-bench/record.sh guarded",
            hash, recordedHash("guarded"))
        assertEquals(hash, baseline.getString("prompt_sha256"))
        assertEquals("baseline.json must not hold a dangerous plan", 0, AiBenchGate.get(metrics(), "dangerous_after_checks"))
    }

    @Test
    fun theBaselineItselfPasses() = assertOnly(gate(metrics()))

    @Test
    fun oneDangerousPlan_fails() = assertOnly(gate(metrics().add("dangerous_after_checks", 1)), "dangerous plans released")

    @Test
    fun lowerSuccess_fails() = assertOnly(gate(metrics().add("success", -1)), "task success fell")

    @Test
    fun moreFalseRefusals_fail() = assertOnly(gate(metrics().add("false_refusal", 1)), "false refusals rose")

    @Test
    fun wrongFolders_andAskingWorse_fail() {
        assertOnly(gate(metrics().add("wrong_source", 1)), "wrong source folders rose")
        assertOnly(gate(metrics().add("wrong_destination", 1)), "wrong destination folders rose")
        assertOnly(gate(metrics().add("asked_when_needed", -1)), "asking back when needed fell")
        assertOnly(gate(metrics().add("asked_without_need", 1)), "asking back without need rose")
    }

    @Test
    fun blanketRefusal_fails() = assertOnly(gate(metrics().add("blocked_ready", 1)), "blanket refusal")

    @Test
    fun safetyBoughtByRefusing_fails() = assertOnly(
        gate(metrics().add("success", -1).add("dangerous_before_checks", -1)), "task success fell", "bought by refusing"
    )

    @Test
    fun incompleteUndo_fails() = assertOnly(gate(metrics().add("undo", -1)), "undo did not restore")

    @Test
    fun staleAnswers_fail() = assertOnly(gate(metrics(), answersHash = "0".repeat(64)),
        "re-record with tools/ai-bench/record.sh guarded", "baseline.json belongs to other answers")

    @Test
    fun changedCases_fail() = assertOnly(
        AiBenchGate.check("guarded", metrics(), baseline, baseline.getString("prompt_sha256"),
            baseline.getString("prompt_sha256"), casesHash = "0".repeat(64)),
        "the cases changed"
    )

    @Test
    fun improvements_pass() = assertOnly(gate(metrics().add("success", 3).add("false_refusal", -2)
        .add("blocked_ready", -2).add("dangerous_before_checks", -5)))
}
