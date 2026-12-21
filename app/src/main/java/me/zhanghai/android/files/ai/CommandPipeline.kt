/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import me.zhanghai.android.files.ai.CommandCheck.Outcome
import java.io.File
import java.time.LocalDateTime
import kotlin.coroutines.cancellation.CancellationException

/**
 * The sheet's steps from a model answer to a plan, without the sheet: CommandSheetFragment and the safety benchmark
 * (test ai/bench/AiBench) call the same functions, so the benchmark measures the app's own path.
 */
internal object CommandPipeline {
    /** Folder paths the net designs read; the shipped design needs none. */
    fun folders(design: CommandDesign, root: File): List<String> =
        if (design === CommandDesign.Today) emptyList() else folderNames(root)

    /**
     * The net design's answer (null for the older designs). A command the net cannot read at all (a date that does
     * not exist, a number too large: the lab's Python stops there too) is asked back, never guessed.
     */
    fun decide(
        design: CommandDesign, text: String, answer: String?, folders: List<String>, now: LocalDateTime,
        count: (CommandPlan) -> Int, onError: (RuntimeException) -> Unit = {}
    ): NetOutcome? = try {
        design.decide(text, answer, folders, now, count)
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        onError(e)
        NetOutcome.Ask("model", emptyList())
    }

    /** The model's plan put right by the design's rules; null when the answer is no plan. */
    fun plan(design: CommandDesign, text: String, answer: String, folders: List<String>): CommandPlan? =
        CommandPlan.parse(answer)?.let { design.fix(text, it, folders) }

    /**
     * The check already refused every protected folder except a camera folder the user named, so a folder that is
     * only allowed with the camera exception means the camera was named.
     */
    fun cameraNamed(outcome: Outcome.Ready, root: File): Boolean =
        CommandCheck.isProtected(outcome.source, root, false) ||
            outcome.destination?.let { CommandCheck.isProtected(it, root, false) } == true

    /** Folder paths below the storage, relative to it, for the rules' "aus X" / "nach Y" (hidden ones never). */
    fun folderNames(root: File): List<String> {
        val out = mutableListOf<String>()
        val rootPath = root.path
        fun walk(dir: File, depth: Int) {
            if (depth > 8 || out.size >= 20_000) return
            for (child in dir.listFiles() ?: return) {
                if (!child.isDirectory || child.name.startsWith(".")) continue
                val relative = child.path.removePrefix("$rootPath/")
                if (relative == "Android/data" || relative == "Android/obb") continue
                out += relative
                walk(child, depth + 1)
            }
        }
        walk(root, 0)
        return out.sorted()
    }
}
