/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.util.loadPreferences
import java.time.LocalDateTime

/**
 * Prompt, grammar and word rules as one swappable unit, so a reworked design (docs/KI-ZEIGEN-PHASE0B.md, Phase 0c)
 * replaces only this. Everything after it (checks, preview, "show" list, runner) reads only the plan.
 */
interface CommandDesign {
    val system: String
    val grammar: String

    /** The language model this design was made for. */
    val model: CommandModel.Part get() = CommandModel.MODEL

    /** Memory that must be free before the model is loaded. */
    val workBytes: Long get() = CommandModel.WORK_BYTES

    /** A LoRA adapter for the model, downloaded and checked with it; null for the base model alone. */
    val adapter: CommandModel.Part? get() = null

    /** An answer without the model (a refusal or an existing screen), or null to ask the model. */
    fun route(text: String): CommandRules.Route?

    /** The model's plan with what the words decide put right. */
    fun fix(text: String, plan: CommandPlan, folders: List<String>): CommandPlan

    /**
     * The net designs decide the whole answer from the model's JSON [answer] (null: before the model, only a refusal
     * can come back) and the phone's folders; [count] is how many files a plan finds. Null for the older designs,
     * which use [route] and [fix].
     */
    fun decide(text: String, answer: String?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int)
        : NetOutcome? = null

    /**
     * The first design: move, copy, delete, organize; no rules, no "show". Shipped until 21.12.2026; now only a fallback
     * and comparison that a debug build picks through DebugAiActivity ("today"). The benchmark keeps reporting it.
     */
    object Today : CommandDesign {
        override val system = CommandPlanner.SYSTEM_TODAY
        override val grammar = CommandPlanner.GRAMMAR_TODAY
        override fun route(text: String): CommandRules.Route? = null
        override fun fix(text: String, plan: CommandPlan, folders: List<String>) = plan
    }

    /**
     * K+R with "show". Off for users: it reached 22/40 with 2 dangerous plans in the blind test
     * (tools/memory-lab/blind/results.md) and is being reworked. Only a debug build can switch it on.
     */
    object KR : CommandDesign {
        override val system = CommandPlanner.SYSTEM_K
        override val grammar = CommandPlanner.GRAMMAR_K
        override fun route(text: String) = CommandRules.route(text)
        override fun fix(text: String, plan: CommandPlan, folders: List<String>) = CommandRules.fix(text, plan, folders)
    }

    /**
     * Prompt C + the frozen net rules2.decide (lab 430da086), with "show". Blind tests on the lab phone: 29/50 (blind 2)
     * and 45/60 (blind 3) correct, 0 dangerous; today's design 16/50 and 11/60 with 8 and 15 dangerous plans.
     * The shipped design for everyone since 21.12.2026, held by the safety gate AiBenchGateTest (docs/AI-BENCHMARK.md).
     */
    object Guarded : CommandDesign {
        override val system = CommandNetLexicon.SYSTEM_C
        override val grammar = CommandNetLexicon.GRAMMAR_C
        override fun route(text: String): CommandRules.Route? = CommandRules.analysis(text)
        override fun fix(text: String, plan: CommandPlan, folders: List<String>) = plan
        override fun decide(text: String, answer: String?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int) =
            CommandNetPlan.guarded(text, answer, folders, now, count)
    }

    /**
     * [Guarded] for phones with less memory: the smaller model with Ordo's own training, asked with the short prompt it was
     * trained on. Same answers' form, same net, same checks; held by its own numbers in AiBenchGateTest.
     */
    object Small : CommandDesign by Guarded {
        override val system = SYSTEM_SMALL
        override val model = CommandModel.SMALL_MODEL
        override val workBytes = CommandModel.WORK_BYTES_SMALL
        override val adapter = CommandModel.SMALL_ADAPTER
    }

    /**
     * The fine-tuned model (LoRA adapter, schema L, short prompt) + the frozen net rules3.decide (lab 13bfbed9). Debug
     * builds only: blind test 3 gave 44/60 (0 dangerous), below the 80 % the owner asked for; the adapter is not
     * published yet (a download answers 404, the sheet says so).
     */
    object Tuned : CommandDesign {
        override val system = CommandNetLexicon.SYSTEM_LORA
        override val grammar = CommandNetLexicon.GRAMMAR_L
        // The only part a retrained adapter changes (same prompt, grammar and net): file name, size, hash, address.
        override val adapter = CommandModel.Part(
            "ordo-commands-1.gguf", 42_485_408L, "30ac6052cf23a0052262f52c44dbd860533b164db33c599a76a674a2f84ede64",
            "https://github.com/BEKO2210/ordo/releases/download/ai-adapter-1/ordo-commands-1.gguf"
        )
        override fun route(text: String): CommandRules.Route? = null
        override fun fix(text: String, plan: CommandPlan, folders: List<String>) = plan
        override fun decide(text: String, answer: String?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int) =
            CommandNetPlan.tuned(text, answer, folders, now)
    }

    /** A design with an adapter added; everything else as [base]. Debug builds only, until an adapter ships. */
    class WithAdapter(base: CommandDesign, override val adapter: CommandModel.Part) : CommandDesign by base

    companion object {
        // Byte for byte the training's system prompt (tools/ai-bench/record.py reads it here).
        internal const val SYSTEM_SMALL = "You are Ordo's command reader. Turn one file manager command (German or English, typed or dictated) into a JSON plan with the fields action, source, destination, name_contains, content_contains, group_by. A question never changes anything."

        private const val PREFS = "ai_debug"
        private const val KEY_SHOW = "show_design"
        private const val KEY_ADAPTER = "adapter"
        private const val KEY_DESIGN = "design"

        /**
         * The design for the next command: [Guarded], or [Small] on a phone with less memory. Debug builds may override it
         * through DebugAiActivity ([Today], [KR], [Tuned], [Small]). The removed preview switch (key_ai_preview) is ignored if still stored.
         */
        suspend fun current(context: Context): CommandDesign =
            current(BuildConfig.DEBUG) {
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            }.let {
                if (it === Guarded && withContext(Dispatchers.IO) { CommandModel.usesSmall(context.applicationContext) }) Small else it
            }

        internal suspend fun current(debug: Boolean, open: () -> SharedPreferences): CommandDesign {
            // No debug preferences are opened in a release build.
            if (!debug) return select(null, false)
            val prefs = loadPreferences(open)
            val base = select(prefs.getString(KEY_DESIGN, null), prefs.getBoolean(KEY_SHOW, false))
            return prefs.getString(KEY_ADAPTER, null)?.let { parseAdapter(it) }?.let { WithAdapter(base, it) } ?: base
        }

        /** [pick] and [showKr]: the debug overrides (DebugAiActivity), null and false in a release build. */
        internal fun select(pick: String?, showKr: Boolean): CommandDesign = when (pick) {
            "today" -> Today
            "kr" -> KR
            "guarded" -> Guarded
            "tuned" -> Tuned
            "small" -> Small
            else -> if (showKr) KR else Guarded
        }

        /** "file name,size,sha256[,url]", as DebugAiActivity takes it; null when malformed. */
        internal fun parseAdapter(spec: String): CommandModel.Part? = spec.split(',').let { f ->
            if (f.size !in 3..4) null
            else runCatching { CommandModel.Part(f[0], f[1].toLong(), f[2], f.getOrElse(3) { "" }) }.getOrNull()
        }

        /** Debug builds only (DebugAiActivity): an adapter for the current design, or none with an empty [spec]. */
        fun setAdapter(context: Context, spec: String) {
            if (!BuildConfig.DEBUG) return
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .apply { if (spec.isEmpty()) remove(KEY_ADAPTER) else putString(KEY_ADAPTER, spec) }
                // commit: the activity finishes at once, and adb may stop the app right after (an apply would be lost).
                .commit()
        }

        /** Debug builds only (DebugAiActivity): today, kr, guarded, tuned or small; "" goes back to the default. */
        fun setDesign(context: Context, name: String) {
            if (!BuildConfig.DEBUG) return
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .apply { if (name.isEmpty()) remove(KEY_DESIGN) else putString(KEY_DESIGN, name) }.commit()
        }

        /** Debug builds only (DebugAiActivity): turns K+R with "show" on or off for real model commands. */
        fun setShowEnabled(context: Context, enabled: Boolean) {
            if (!BuildConfig.DEBUG) return
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SHOW, enabled).commit()
        }
    }
}
