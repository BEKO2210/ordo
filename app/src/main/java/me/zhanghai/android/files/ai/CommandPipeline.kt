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
    /** Only the original Today design needs no folder names. */
    fun folders(design: CommandDesign, root: File): List<String> =
        if (design === CommandDesign.Today) emptyList() else folderNames(root)

    /**
     * The net design's answer (null for the older designs). A command the net cannot read at all (a date that does
     * not exist, a number too large: the lab's Python stops there too) is asked back, never guessed.
     */
    fun decide(
        design: CommandDesign, text: String, answer: String?, folders: List<String>, now: LocalDateTime,
        count: (CommandPlan) -> Int, root: File? = null, onError: (RuntimeException) -> Unit = {}
    ): NetOutcome? = try {
        // The frozen net keeps path components intact. Mark only known folders in a folder position
        // as directories, so "Reisefotos aus Reisefotos" still has its first word as a filter.
        val command = folderWords(text, folders) { name ->
            if (CommandNet.splitCompounds(name.lowercase()) != name.lowercase()) "$name/" else name
        }
        // A WhatsApp search may read its media, but these paths are never general folder candidates.
        // "none" can also become a read-only storage question in the net.
        val known = if (root != null && text.contains("whatsapp", true) &&
            CommandNetPlan.raw(answer)?.get("action") in setOf("show", "none")) {
            val media = CommandNetLexicon.WA.trimEnd('/')
            val places = listOf(media.substringBeforeLast('/'), media) +
                CommandNetLexicon.MESSENGER.values.flatten().distinct().map { "$media/$it" }
            folders + places.filter { File(root, it).isDirectory }
        } else folders
        val outcome = design.decide(command, answer, known, now, count)
        if (outcome == null) {
            // K+R can shorten "Android/Pictures" to "Pictures". Check the original words and
            // answer before handing a change to the legacy path. A question may have become "show".
            if (answer != null && namesProtected(text, answer) &&
                plan(design, text, answer, folders)?.action in CommandCheck.ACTIONS) NetOutcome.Refuse(PROTECTED)
            else null
        } else {
            // The frozen net resolves "Download/../Android/data" or "/etc" to some real folder; such a path is refused
            // before that, as CommandCheck refuses it for the shipped design.
            if (outcome !is NetOutcome.Refuse && escapesStorage(text, answer, folders)) NetOutcome.Refuse(PROTECTED)
            // The net does not know the protected folders (folderNames leaves them out). It asks which folder is meant,
            // where no answer would help, or it takes the folder above and the hidden one's name for a file's name:
            // "Delete all files in Download/.cache" would offer the files in Download called "cache". Ordo leaves
            // these folders alone, and says so. Looking is left as it is.
            else if (namesProtected(text, answer) && (outcome is NetOutcome.Ask ||
                    outcome is NetOutcome.Plan && outcome.plan.action !in setOf("show", "none"))) NetOutcome.Refuse(PROTECTED)
            else outcome
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: RuntimeException) {
        onError(e)
        NetOutcome.Ask("model", emptyList())
    }

    const val PROTECTED = "protected"
    private val PATH = Regex("""\S*/\S*""")  // every word with a slash
    private val ROOT_ALIASES = setOf("sdcard", "storage", "mnt", "interner speicher", "internal storage")

    /**
     * Whether the command or the model names a path that leaves shared storage: a ".." step, or an absolute path whose
     * first folder is neither a storage alias nor a folder at the top of the storage.
     */
    fun escapesStorage(text: String, answer: String?, folders: List<String>): Boolean {
        val named = paths(text, answer)
        val top = folders.filter { '/' !in it }.map { it.lowercase() }.toSet()
        return named.any { path ->
            val clean = path.trim('"', '\'', '„', '“', '”').trimEnd(',', '.', '?', '!', ':', ';')
            val parts = clean.split('/')
            // dots are kept here: "Download/.." must still show its ".." step
            path.split('/').any { it.trim('"', '\'', '„', '“', '”', ',', '?', '!', ':', ';', ' ') == ".." } ||
                clean.startsWith("/") && parts.drop(1).firstOrNull()?.lowercase()?.let { it !in ROOT_ALIASES && it !in top } == true
        }
    }

    /** Every word with a slash in the command, and the model's source and destination. */
    private fun paths(text: String, answer: String?): List<String> {
        val named = PATH.findAll(text).map { it.value }.toMutableList()
        answer?.let { a ->
            runCatching { org.json.JSONObject(a) }.getOrNull()?.let { json ->
                listOf("source", "destination").mapNotNullTo(named) { json.optString(it).takeIf(String::isNotBlank) }
            }
        }
        return named
    }

    /**
     * Whether the command or the model names a folder Ordo's assistant never touches, as [CommandCheck.isProtected] has
     * it: everything below "Android", and every hidden folder ("Download/.cache").
     */
    fun namesProtected(text: String, answer: String?): Boolean = HIDDEN_FOLDER.containsMatchIn(text) || paths(text, answer).any { path ->
        // only a whole storage prefix is taken off: a folder of the user's may be called "0" or "emulated"
        val parts = path.split('/').map { it.trim('"', '\'', '„', '“', '”', ',', '?', '!', ':', ';', ' ').lowercase() }
            .filter { it.isNotEmpty() }.joinToString("/").replace(STORAGE_PREFIX, "").split('/')
        // "Download/..." trails off, "Download/.." is the escape above
        parts.firstOrNull() == "android" || parts.any { it.startsWith(".") && it.any { c -> c != '.' } }
    }

    // The storage by its names. A command is cut at its spaces, so "Internal storage/Android/data" arrives as
    // "storage/Android/data": the last word of such a name counts in front of "Android", where it can be nothing else.
    private val STORAGE_PREFIX = Regex(
        "^(?:storage/emulated/\\d+|storage/self/primary|mnt/sdcard|sdcard|interner speicher|internal storage|" +
            "(?:speicher|storage|mnt)(?=/android(?:/|$)))/"
    )

    // "the .cache folder in Download", "im Ordner .privat": a hidden folder named without a path. ".pdf" alone is a file type.
    private val HIDDEN_FOLDER = Regex(
        "(?<![\\p{L}\\p{N}])(?:ordner|folder|verzeichnis|directory)\\s+\\.\\p{L}|(?<![\\p{L}\\p{N}.*])\\.\\p{L}[\\p{L}\\p{N}_-]*[\\s-]+(?:ordner|folder|verzeichnis|directory)(?!\\p{L})",
        RegexOption.IGNORE_CASE
    )

    /** The model's plan put right by the design's rules; null when the answer is no plan. */
    fun plan(design: CommandDesign, text: String, answer: String, folders: List<String>): CommandPlan? =
        CommandPlan.parse(answer)?.let { raw ->
            val fixed = design.fix(text, raw, folders)
            // Debug K+R reads qualifiers separately. Keep its folder and safety decisions, but read
            // filters without the two resolved names. Never discard filters supplied by the model.
            val rest = folderWords(text, listOf(fixed.source, fixed.destination)) { "" }
            if (rest == text) return@let fixed
            val filters = design.fix(rest, raw, emptyList())
            fixed.copy(nameContains = filters.nameContains, contentContains = filters.contentContains,
                kinds = filters.kinds, extensions = filters.extensions)
        }

    private val FOLDER_WORD = Regex(
        """(?<![\p{L}\p{N}_./-])((?:aus|from|in|im|von|vom|inside|within|nach|to|into|ins|zu|zum|zur|ordner|folder|verzeichnis|directory)\s+""" +
            """(?:(?:den|dem|der|die|das|the|my|meinen|meinem|meiner|ordner|folder)\s+)*)(\p{L}+)(?![\p{L}\p{N}_/-]|\.\p{L})""",
        RegexOption.IGNORE_CASE
    )

    private fun folderWords(text: String, folders: List<String>, replace: (String) -> String) =
        FOLDER_WORD.replace(text) { match ->
            val name = match.groupValues[2]
            if (folders.any { it.substringAfterLast('/').equals(name, true) }) match.groupValues[1] + replace(name)
            else match.value
        }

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
                if (CommandCheck.isProtected(child, root, cameraNamed = relative.equals("DCIM/Camera", true))) continue
                out += relative
                walk(child, depth + 1)
            }
        }
        walk(root, 0)
        // K+R takes the first equally long match. Keep explicit paths and put shallow names first.
        return out.sortedWith(compareBy<String> { path -> path.count { it == '/' } }.thenBy { it })
    }
}
