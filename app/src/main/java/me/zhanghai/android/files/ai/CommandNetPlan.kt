/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/** What a net design (Guarded, Tuned) answers for one command, in the app's terms. */
sealed interface NetOutcome {
    /**
     * A plan for the usual checks, preview or result list. [warnings]: rules2's count check; [dropped]: words left out
     * because together with the others they found nothing; [leftOut]: words the user chose to go on without. All are said
     * in the preview or under the list.
     */
    data class Plan(
        val plan: CommandPlan, val warnings: List<String> = emptyList(), val dropped: List<String> = emptyList(),
        val leftOut: List<String> = emptyList()
    ) : NetOutcome

    /**
     * The net is unsure and asks back; [args] fill the question (a folder, a word). The typed command stays. [without]: what
     * the command means without the words the net is stuck on, for the user to choose; never carried out by itself.
     */
    data class Ask(val reason: String, val args: List<String>, val without: Plan? = null) : NetOutcome

    /** Something Ordo cannot do ([reason]: archive, convert, rename, share, open, restore, edit) or cannot know (memory). */
    data class Refuse(val reason: String) : NetOutcome
}

/** Turns the model's answer and the net's decision into the app's plan. */
internal object CommandNetPlan {
    /** The model's JSON answer as the map the net reads; null when it is no JSON object (the lab's `_bad` answer). */
    fun raw(answer: String?): Map<String, Any?>? = answer?.let {
        try {
            json(JSONObject(it))
        } catch (e: Exception) {
            null
        }
    }

    // Android's org.json has no keySet()
    fun json(o: JSONObject): Map<String, Any?> = o.keys().asSequence().toList().associateWith { value(o.get(it)) }

    fun value(v: Any?): Any? = when (v) {
        JSONObject.NULL, null -> null
        is JSONObject -> json(v)
        is JSONArray -> (0 until v.length()).map { value(v.get(it)) }
        is Number -> if (v.toDouble() == Math.floor(v.toDouble())) v.toLong() else v.toDouble()
        else -> v
    }

    /** A model answer that is no JSON is "none" in the lab (eval3: {"action": "none", "_bad": ...}). */
    private fun rawOrNone(answer: String?): Map<String, Any?> = raw(answer) ?: mapOf("action" to "none")

    fun guarded(text: String, answer: String?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int): NetOutcome {
        val raw = answer?.let { rawOrNone(it) }
        val names = try {
            joinedNames(text, raw, folders)
        } catch (e: TargetUnclear) {
            return e.ask
        } ?: return located(text, raw, folders, now, count)
        fun real(path: String) = names.stand.entries.fold(path) { p, (token, name) -> p.replace(token, name) }
        fun real(plan: CommandPlan) = plan.copy(source = real(plan.source), destination = real(plan.destination))
        return when (val outcome = located(names.text, names.raw, names.folders, now) { count(real(it)) }) {
            is NetOutcome.Plan -> outcome.copy(plan = real(outcome.plan))
            is NetOutcome.Ask -> outcome.copy(args = outcome.args.map(::real), without = outcome.without?.let { it.copy(plan = real(it.plan)) })
            is NetOutcome.Refuse -> outcome
        }
    }

    /** A command whose folders with "-" or "_" in the name stand as one word each; [stand]: the word and the folder's name. */
    private class Joined(val text: String, val raw: Map<String, Any?>?, val folders: List<String>, val stand: Map<String, String>)

    /**
     * The frozen net reads "ordo-e2e-ai" as three words, finds no folder of that name and asks, or takes another folder that is
     * really called "Ordo E2E AI". So a folder with "-" or "_" in its name that the command names becomes one word for the
     * net: as the folder is spelt, or with other separators when the model names it as well (a dictated "ordo e2e ai").
     * [TargetUnclear] when several folders read the same and no path says which. Null when no such folder is named.
     */
    private fun joinedNames(text: String, raw: Map<String, Any?>?, folders: List<String>): Joined? {
        val said = listOf("source", "destination").mapNotNull { raw?.get(it) as? String }.map { joined(it.trim('/').substringAfterLast('/')) }
        val byName = folders.groupBy { joined(it.substringAfterLast('/')) }
        var t = text
        var known = folders
        var answer = raw
        val stand = LinkedHashMap<String, String>()
        // the longest first: "foto-archiv-alt" before "foto-archiv"
        for ((name, alike) in byName.entries.filter { (_, all) -> all.any { SEPARATOR.containsMatchIn(it.substringAfterLast('/')) } }.sortedByDescending { it.key.length }) {
            val spelt = alike.map { it.substringAfterLast('/') }.filter { SEPARATOR.containsMatchIn(it) }.distinct()
                .map { Regex.escape(it) } + listOfNotNull(spelt(alike).takeIf { name in said })
            val at = Regex("(?<![\\p{L}\\p{N}_-])(?:${spelt.joinToString("|")})(?![\\p{L}\\p{N}_-]|\\.\\p{L})", RegexOption.IGNORE_CASE)
                .findAll(t).firstOrNull { !saidAsName(t, it) } ?: continue
            // the path typed in front of the name, and the folders it fits
            val typed = t.substring(0, at.range.last + 1).substringAfterLast(' ').let { if ('/' in it && it.length > at.value.length) it else "" }
            val fits = if (typed.isEmpty()) alike else alike.filter {
                val path = typed.replace(STORAGE, "")
                if (path != typed) joined(it) == joined(path) else "/${joined(it)}".endsWith("/${joined(path.trimStart('/'))}")
            }.ifEmpty { alike }
            // of two in one folder only the spelling of the whole path decides
            val folder = fits.singleOrNull() ?: fits.singleOrNull { typed.isNotEmpty() && "/$it".endsWith("/${typed.replace(STORAGE, "").trimStart('/')}", true) }
                ?: throw TargetUnclear(NetOutcome.Ask("ambiguous_folder", listOf(fits.joinToString(", "))))
            val token = "qx${stand.size}qx"
            stand[token] = folder.substringAfterLast('/')
            t = t.replaceRange(at.range, token)
            val there = folder.dropLast(stand.getValue(token).length) + token
            known = known.map { if (it == folder || it.startsWith("$folder/")) there + it.substring(folder.length) else it }
            answer = answer?.mapValues { (key, value) ->
                if ((key == "source" || key == "destination") && value is String && joined(value.trim('/').substringAfterLast('/')) == name) there else value
            }
        }
        return if (stand.isEmpty()) null else Joined(t, answer, known, stand)
    }

    private val SEPARATOR = Regex("(?<=[\\p{L}\\p{N}])[-_](?=[\\p{L}\\p{N}])")

    /** A folder's name without what a keyboard, a dictation or a model writes differently between its words. */
    private fun joined(name: String) = name.lowercase().replace(Regex("[-_ ]"), "")

    /** The words of the name, with or without any separator between them. */
    private fun spelt(alike: List<String>): String = alike.map { it.substringAfterLast('/') }.maxByOrNull { SEPARATOR.findAll(it).count() }!!
        .split('-', '_', ' ').filter { it.isNotEmpty() }.joinToString("[-_ ]?") { Regex.escape(it) }

    /** With a target typed as a path put where it lies, see [typedTarget]. */
    private fun located(text: String, raw: Map<String, Any?>?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int): NetOutcome {
        val target = try {
            typedTarget(text, raw, folders)
        } catch (e: TargetUnclear) {
            return e.ask
        } ?: return intoNewFolder(text, guarded(text, text, raw, folders, now, count), folders)
        // The net reads the path like any folder it knows, and leaves none of its words over as a filter.
        val at = text.substring(0, target.at.first) + target.path + text.substring(target.at.last + 1)
        val outcome = guarded(text, at, raw!! + ("destination" to target.path), (folders + target.path).distinct(), now, count)
        fun elsewhere(plan: CommandPlan) = plan.action in setOf("move", "copy") && !plan.destination.equals(target.path, true)
        return when {
            outcome is NetOutcome.Plan && elsewhere(outcome.plan) -> NetOutcome.Ask("unknown_folder", listOf(target.typed))
            outcome is NetOutcome.Ask && outcome.without?.let { elsewhere(it.plan) } == true -> outcome.copy(without = null)
            else -> intoNewFolder(at, outcome, folders)
        }
    }

    /** [typed]: the command as the user wrote it; [text]: the same with a target path as the storage has it. */
    private fun guarded(
        typed: String, text: String, raw: Map<String, Any?>?, folders: List<String>, now: LocalDateTime, count: (CommandPlan) -> Int
    ): NetOutcome {
        val known = folders + listOfNotNull(newFolder(text, raw, folders))
        // in plain words also for the exceptions: "brauch ich nicht mehr" keeps nothing
        unknownTarget(text, raw, folders)?.let { return NetOutcome.Ask("unknown_folder", listOf(it)) }
        val said = CommandColloquial.plain(text)
        val read = { t: String -> careful(t, outcome(CommandNetDecide.guarded(rolling(t, known), raw, known, now) { count(plan(it)) }), count) }
        val first = read(said)
        val outcome = respelt(said, first, known, read) ?: withoutFillers(said, first, known, read)
        return notWiderThanSaid(said, onlyThatKind(said, offerWithout(typed, said, outcome, known, read, count), count))
    }

    /**
     * The net takes "screenshots" for pictures and "voice messages" for audio or for nothing: right in their own folders, but in
     * Download every photo would go. There only what is called a screenshot counts, and a voice message is asked about. As an
     * exception ("außer Screenshots") the net's wide reading spares more than said, which is right for a delete or a move; a
     * copy would leave the photos out without a word, so there only what is called a screenshot stays behind.
     */
    private fun onlyThatKind(said: String, outcome: NetOutcome, count: (CommandPlan) -> Int): NetOutcome {
        val plan = (outcome as? NetOutcome.Plan)?.plan ?: return outcome
        if (plan.action !in setOf("move", "copy", "delete")) return outcome
        val all = listOf(plan.source, plan.destination).map { it.substringAfterLast('/') }.filter { it.isNotEmpty() }
            .fold(said) { t, name -> t.replace(name, " ", ignoreCase = true) }
        val spared = SPARED.find(all)?.value.orEmpty()
        val sparedWord = (SCREENSHOTS.find(spared) ?: VOICE.find(spared))?.value
        val rest = if (sparedWord == null) all else SPARED.replace(all, " ")
        val none = plan.kinds.any { it in plan.excludeKinds }  // "all pictures except screenshots"
        if (sparedWord != null && (plan.action == "copy" || none)) {
            val named = plan.copy(excludeKinds = plan.excludeKinds - "image", excludeTerms = plan.excludeTerms + "screenshot")
            if (SCREENSHOTS.containsMatchIn(spared) && !PICTURES.containsMatchIn(SCREENSHOTS.replace(spared, "")) &&
                count(named) < count(named.copy(excludeTerms = plan.excludeTerms))) return outcome.copy(plan = named)
            if (none) return NetOutcome.Ask("uncovered", listOf(sparedWord))
        }
        val place = plan.source.lowercase()
        SCREENSHOTS.find(rest)?.takeIf { !SCREENSHOTS.containsMatchIn(place) && !SCREENSHOTS.containsMatchIn((plan.nameTerms + plan.textTerms).joinToString(" ")) }?.let {
            val named = plan.copy(nameTerms = plan.nameTerms + "screenshot")
            return if (count(named) > 0) outcome.copy(plan = named) else NetOutcome.Ask("uncovered", listOf(it.value))
        }
        VOICE.find(rest)?.takeIf { VOICE_PLACE.none { it in place } }?.let { return NetOutcome.Ask("uncovered", listOf(it.value)) }
        return outcome
    }

    /** An exception up to the screenshots or voice messages in it: "außer PDFs und den Screenshots". */
    private val SPARED = Regex(
        CommandNetLexicon.EXCL + "\\s+(?:(?:for|the|my|all|any|den|die|der|das|meine[nr]?|allen?|\\S+?(?:,| und| oder| and| or))\\s+)*" +
            "(?:(?:screenshot|bildschirmfoto)s?|(?:sprach|voice)[ -]?(?:nachricht|message|memo|note|notiz)\\p{L}*)", RegexOption.IGNORE_CASE
    )
    private val PICTURES = Regex("foto|photo|bild|picture|image", RegexOption.IGNORE_CASE)
    private val SCREENSHOTS = Regex("(?:screenshot|bildschirmfoto)s?", RegexOption.IGNORE_CASE)
    private val VOICE = Regex("(?:sprach|voice)[ -]?(?:nachricht|message|memo|note|notiz)\\p{L}*", RegexOption.IGNORE_CASE)
    private val VOICE_PLACE = listOf("whatsapp audio", "whatsapp voice", "voice", "sprach", "recording", "aufnahme")

    /**
     * A change without any filter takes every file of the folder. The frozen net passes over some words that say otherwise:
     * "the text files", "some files", "the other files", "the file", "3 files" (only a note in the preview). Then the word is
     * asked about; "all", "every" or no such word at all still means the whole folder.
     */
    private fun notWiderThanSaid(said: String, outcome: NetOutcome): NetOutcome {
        val plan = (outcome as? NetOutcome.Plan)?.plan ?: return outcome
        if (plan.action !in setOf("move", "copy", "delete") || !takesAll(plan) || CommandCheck.duplicatesSaid(said, plan)) return outcome
        val rest = listOf(plan.source, plan.destination).map { it.substringAfterLast('/') }.filter { it.isNotEmpty() }
            .fold(said) { t, name -> t.replace(name, " ", ignoreCase = true) }
        val word = NARROWS.find(ORIGINALS_STAY.replace(rest, " "))?.value
            ?: ONE_FILE.find(rest)?.value?.trim()
            ?: (outcome.warnings.firstOrNull()?.let { Regex("\\d+").find(rest)?.value ?: Regex("\\d+").find(it)?.value })
        return if (word == null) outcome else NetOutcome.Ask("uncovered", listOf(word))
    }

    private val NARROWS = Regex(
        "(?<![\\p{L}\\p{N}])(?:text|texte|original(?:e|en|s)?|kopien?|copies|version(?:en|s)?|papers|papiere|unterlagen|listen?|lists?|" +
            "ergebniss?e?|results?|some|few|most|many|others?|remaining|andere[nr]?|einige[nr]?|paar|meisten|restlichen?|übrigen?|viele[nr]?|" +
            "wenige[nr]?|nur|only)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE
    )
    // "kopier alles, die Originale bleiben" narrows nothing
    private val ORIGINALS_STAY = Regex(
        "(?<!\\p{L})original\\p{L}* (?:bleib|behalt|soll|stay|keep|remain)\\p{L}*|(?<!\\p{L})(?:behalt|keep)\\p{L}* (?:die |das |the )?original\\p{L}*", RegexOption.IGNORE_CASE
    )
    // "die Datei", "the file", "one file": one of them; "every file", "jede Datei" is all of them
    private val ONE_FILE = Regex("(?<![\\p{L}\\p{N}])(?<!(?:every|each|any|jede|jeder|jegliche) )(?:datei|file|item)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    /**
     * "in einen neuen Ordner unter Documents, nenn ihn Scans": the user wants a new folder, so a plan that goes into one that
     * is there already, or not below the one named for it, lost its name or its place. Asked back, never carried out.
     */
    private fun intoNewFolder(text: String, outcome: NetOutcome, folders: List<String>): NetOutcome {
        val new = NEW_WANTED.find(text) ?: return outcome
        val after = text.substring(new.range.last + 1)
        val parent = BELOW.find(after)?.groupValues?.get(1)
            ?.let { CommandNet.resolveFolder(it.trimEnd('.', '/'), folders, CommandNet.prepare(text, folders).second).path }
        fun lost(plan: CommandPlan): Boolean {
            if (plan.action !in setOf("move", "copy")) return false
            val name = Regex.escape(plan.destination.substringAfterLast('/'))
            val path = Regex.escape(plan.destination)
            // "a new folder Steuer 2025" may exist by now: then it is the one named
            val named = Regex("^[\\s\"„“',:]*(?:(?:called|named|namens|genannt)\\s+[\"„“']?)?(?:$path|$name)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                .containsMatchIn(after) || new.groupValues[1].trim().equals(plan.destination.substringAfterLast('/'), true) ||
                new.groupValues[1].trim().equals(plan.destination, true)
            return folders.any { it.equals(plan.destination, true) } && !named ||
                // the net took the word itself for the name
                plan.destination.substringAfterLast('/').lowercase() in setOf("unterordner", "subfolder") ||
                parent != null && !plan.destination.startsWith("$parent/", true)
        }
        return when {
            outcome is NetOutcome.Plan && lost(outcome.plan) -> NetOutcome.Ask("no_dest", emptyList())
            outcome is NetOutcome.Ask && outcome.without?.let { lost(it.plan) } == true -> outcome.copy(without = null)
            else -> outcome
        }
    }

    // "a new folder", "nen neuen Unterordner", "a new Music/Downloaded folder"; not "aus dem neuen Ordner"
    private val NEW_WANTED = Regex(
        "(?<![\\p{L}\\p{N}])(?<!(?:aus|vom|von|from|im) )(?<!(?:aus|von|from|in) (?:dem|the|my) )(?<!(?:aus|von) (?:meinem) )" +
            "(?:(?:neue[nrsm]?|new) +((?:[^\\s,;:]+ +)?)(?:(?:unter|sub)-?)?(?:ordner|folder|verzeichnis|directory)|" +
            "(?<=(?:einen|nen|ein|a) )(?:unterordner|sub-?folder))(?![\\p{L}\\p{N}])",
        RegexOption.IGNORE_CASE
    )
    // the folder it is to lie in, right behind it or behind its name: "2026 im Gehalt Ordner", "unter documents"
    private val BELOW = Regex(
        "^(?:\\s+[^\\s,;:]+){0,2}?\\s+(?:unter|unterhalb von|von|of|im|in|inside|under|within)\\s+(?:(?:dem|den|der|the|my|meinem)\\s+)?(?:(?:ordner|folder)\\s+)?([^\\s,;:]+)",
        RegexOption.IGNORE_CASE
    )

    /** Where a target typed as a path lies: [path] below the storage, [typed] by the user, [at] in the command. */
    private class Target(val path: String, val typed: String, val at: IntRange)

    private class TargetUnclear(val ask: NetOutcome.Ask) : Exception()

    /**
     * The target the user typed as a path ("nach music/flac", "to Dokumente/Bank"): the folder that is there, or a new one
     * below the deepest folder that is. The words decide, not the model: it may shorten the path to "Music" or leave "musik"
     * as a new folder next to "Music", and the right files would land where nobody meant them. Null without such a path;
     * [TargetUnclear] when there are two targets, two folders of that name, or a name the path alone does not show whole.
     */
    private fun typedTarget(text: String, raw: Map<String, Any?>?, folders: List<String>): Target? {
        if (raw?.get("action") !in setOf("move", "copy", "delete", "organize")) return null
        val hits = TARGET_PATH.findAll(text).toList()
        val hit = hits.firstOrNull() ?: return null
        val quoted = hit.groups[1]
        val group = quoted ?: hit.groups[2]!!
        var typed = group.value.trimEnd('.', '/')
        if (".." in typed.split('/') || '/' !in typed) return null
        if (hits.size > 1) throw TargetUnclear(NetOutcome.Ask("ambiguous_folder", listOf(hits.joinToString(", ") { it.groups[1]?.value ?: it.groups[2]!!.value })))
        // "nach Dokumente/Steuer 2026": the rest of the name as the model gives it, if the user wrote it there
        val leaf = typed.substringAfterLast('/')
        val leafAt = group.range.first + typed.length - leaf.length
        val model = (raw?.get("destination") as? String)?.trim('/', ' ').orEmpty().substringAfterLast('/')
        val whole = model.length > leaf.length && model.startsWith("$leaf ", true) && text.startsWith(model, leafAt, true)
        if (whole) typed = typed.dropLast(leaf.length) + text.substring(leafAt, leafAt + model.length)
        val at = group.range.first until group.range.first + typed.length
        val next = Regex("^ +([\\p{L}\\p{N}]+)").find(text.substring(at.last + 1))?.groupValues?.get(1)?.lowercase()
        if (quoted == null && !whole && next != null && !model.equals(leaf, true) && next !in CommandNetLexicon.STOP &&
            next !in CommandNetLexicon.GENERIC && !CommandNet.isVerb(next)) {
            throw TargetUnclear(NetOutcome.Ask("unknown_folder", listOf("$typed $next")))
        }
        val parts = typed.replace(STORAGE, "").trim('/').split('/').filter { it.isNotEmpty() }
        val leaves = CommandNet.prepare(text, folders).second
        for (n in parts.size downTo 1) {
            val name = parts.take(n).joinToString("/")
            val found = CommandNet.resolveFolder(name, folders, leaves)
            val below = if (found.how == "missing") folders.filter { it.endsWith("/$name", true) } else found.paths
            if (below.size > 1) throw TargetUnclear(NetOutcome.Ask("ambiguous_folder", listOf(below.joinToString(", "))))
            // A name that is only similar may be a slip or a new folder's.
            if (found.how == "fuzzy") throw TargetUnclear(NetOutcome.Ask("unknown_folder", listOf(name)))
            val there = found.path ?: below.singleOrNull() ?: continue
            return Target((listOf(there) + parts.drop(n)).joinToString("/"), typed, at)
        }
        return Target(parts.joinToString("/"), typed, at)
    }

    // "in" only with an article, as for NEW_FOLDER; the first step starts with a letter: "nach 12/2025" is a date.
    private val TARGET_PATH = Regex(
        "(?<![\\p{L}\\p{N}])(?:nach|into|to|zu|zum|zur|ins|in(?=\\s+(?:den|die|das|the|einen|a)\\s))\\s+" +
            "(?:(?:den|die|das|the|einen|a|neuen|new|meinen|my)\\s+)*(?:(?:ordner|folder)\\s+)?" +
            "(?:[\"„“'](/?\\p{L}[^\"„“”']*/[^\"„“”']+)[\"“”']|((?:(?:interner speicher|internal storage)/)?/?\\p{L}[^\\s,;:!?\"„“”/]*(?:/[^\\s,;:!?\"„“”/]+)+))",
        RegexOption.IGNORE_CASE
    )
    private val STORAGE = Regex("^/?(?:storage/emulated/\\d+|mnt/sdcard|sdcard|interner speicher|internal storage)/", RegexOption.IGNORE_CASE)

    fun tuned(text: String, answer: String?, folders: List<String>, now: LocalDateTime): NetOutcome {
        val raw = answer?.let { rawOrNone(it) }
        val known = folders + listOfNotNull(newFolder(text, raw, folders))
        // no second reading without fillers here: Tuned counts no files, so it cannot tell a filler from a file's name
        val said = CommandColloquial.plain(text)
        return careful(said, outcome(CommandNetDecide.tuned(rolling(said, known), raw, known, now)), null)
    }

    /**
     * The net takes a word it does not know for part of a file's name and asks back when no file has it, also when the
     * word only stresses or is slang for a file: "obviously", "die ZIP-Klopper" (#522). When the words it is stuck on are
     * all of that kind, it reads the command once more without them. A file that does carry such a word is found with
     * it, so the net is not stuck there; any other unknown word is still asked about.
     */
    private fun withoutFillers(said: String, first: NetOutcome, folders: List<String>, read: (String) -> NetOutcome): NetOutcome {
        val stuck = (first as? NetOutcome.Ask)?.takeIf { it.reason == "uncovered" || it.reason == "no_reading" } ?: return first
        val words = stuck.args.flatMap { it.lowercase().split(' ') }.filter { it.isNotEmpty() }
        if (words.isEmpty() || !words.all { it in FILLERS || it in LOOSE }) return first
        val plain = blank(said, words, folders)
        if (plain == said) return first
        val again = read(plain)
        // Without the word nothing narrows the command any more: a noun like "Klopper" then stood for some of the files, and
        // every file of the folder would go. "pls" and "everything" stand for none.
        if (words.any { it !in SAYS_NOTHING } && (again as? NetOutcome.Plan)?.plan?.let { it.action != "organize" && takesAll(it) } == true) return first
        // "lose" means what lies in the folder itself. Tidying up takes only that anyway; a move would take the subfolders too.
        return if (words.any { it in LOOSE } && (again as? NetOutcome.Plan)?.plan?.action != "organize") first else again
    }

    /**
     * A folder the user misspelt or named together with the folder it lies in: "aus meinen downlaods", "bei den
     * screnshots", "aus uni semester 3" for Download/Uni/Semester3 (#522). The net finds no folder and asks back. Only
     * then the command is read once more with the folder's name put right, and only a plan counts: the preview names the
     * folder. Null when nothing was put right or the net is still stuck.
     */
    private fun respelt(said: String, first: NetOutcome, folders: List<String>, read: (String) -> NetOutcome): NetOutcome? {
        if ((first as? NetOutcome.Ask)?.reason !in setOf("uncovered", "no_reading", "no_source", "unknown_folder")) return null
        val byName = folders.groupBy { it.substringAfterLast('/').lowercase() }
        // the folders each fix stands for: the plan must end up in one of them
        val meant = ArrayList<Collection<String>>()
        // "uni semester 3", "Download/Uni/Semester3": the folder with the ones it lies in, as words or as a path. The net
        // reads such a folder by its own name only, so only a folder whose name no other folder has. A phone has
        // thousands of folders: only those whose name starts somewhere in the command are tried.
        val nested = folders.filter { path ->
            val name = path.substringAfterLast('/')
            '/' in path && said.contains(name.take(3), ignoreCase = true) && byName.getValue(name.lowercase()).size == 1 &&
                name.lowercase() !in CommandNetLexicon.ALIAS
        }.sortedByDescending { it.length }.fold(said) { t, path ->
            val parts = path.split('/')
            val above = parts.dropLast(2).joinToString("") { "(?:${Regex.escape(it)}[\\s/]+)?" } + Regex.escape(parts[parts.size - 2])
            val loose = parts.last().map { Regex.escape(it.toString()) }.joinToString("\\s*")
            Regex("(?<![\\p{L}\\p{N}/])$above[\\s/]+$loose(?![\\p{L}\\p{N}/])", RegexOption.IGNORE_CASE).replace(t) {
                meant += listOf(path)
                parts.last()
            }
        }
        val names = (CommandNetLexicon.ALIAS.keys + byName.keys).filter { it.length >= 6 && it.all(Char::isLetter) }.toSet()
        // only where a folder is named ("aus meinen downlaods", "bei den screnshots"), as a word of its own: a file's
        // name ("PDFs named downlaods", "Screnshots_2024.png") and an exception stay as typed
        val right = SLIP.replace(nested) { m ->
            val word = m.groupValues[2].lowercase()
            if (word in names || word in CommandNetLexicon.STOP || word in CommandNetLexicon.GENERIC || CommandNet.isVerb(word)) return@replace m.value
            // a slip inside the word: an ending ("Kameras") is no slip
            val name = names.singleOrNull { it.first() == word.first() && it.last() == word.last() && oneSlip(word, it) }
                ?: return@replace m.value
            meant += CommandNetLexicon.ALIAS[name].orEmpty() + byName[name].orEmpty()
            m.groupValues[1] + name
        }
        if (right == said) return null
        val plan = (read(right) as? NetOutcome.Plan) ?: return null
        return plan.takeIf { meant.all { paths -> plan.plan.source in paths || plan.plan.destination in paths } }
    }

    private val SLIP = Regex(
        "(?<![\\p{L}\\p{N}_./-])((?:aus|from|in|im|bei|unter|inside|within)\\s+(?:(?:den|dem|der|die|das|the|my|our|" +
            "mein(?:en|em|er|e)?|unser(?:en|em|er|e)?)\\s+)*)(\\p{L}{6,})(?![\\p{L}\\p{N}_/-]|\\.[\\p{L}\\p{N}])",
        RegexOption.IGNORE_CASE
    )

    /** [a] is [b] with one letter missing, added, wrong, or two neighbours swapped. */
    private fun oneSlip(a: String, b: String): Boolean {
        if (a == b || Math.abs(a.length - b.length) > 1) return false
        val same = a.commonPrefixWith(b).length
        val x = a.substring(same)
        val y = b.substring(same)
        return when {
            x.length < y.length -> x == y.drop(1)
            x.length > y.length -> x.drop(1) == y
            else -> x.drop(1) == y.drop(1) || x.length >= 2 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2)
        }
    }

    /** [said] without [words], but not inside the name of a folder or one the user spells out. */
    private fun blank(said: String, words: List<String>, folders: List<String>): String {
        // a folder called "Monster" keeps its name
        val named = folders.flatMap { listOf(it, it.substringAfterLast('/')) }.distinct()
            .filter { name -> words.any { name.contains(it, ignoreCase = true) } }
            .flatMap { Regex(Regex.escape(it), RegexOption.IGNORE_CASE).findAll(said).map { hit -> hit.range } }
        return words.fold(said) { t, w ->
            Regex("-?(?<![\\p{L}\\p{N}_])${Regex.escape(w)}(?![\\p{L}\\p{N}_]|\\.\\p{L})", RegexOption.IGNORE_CASE).replace(t) { m ->
                // same length, so the folders' places still hold for the next word
                if (saidAsName(t, m) || named.any { m.range.first >= it.first && m.range.last <= it.last }) m.value else " ".repeat(m.value.length)
            }
        }
    }

    /**
     * A question about a word the net can do nothing with ("die podcast folgen") gets the plan without it, for the user to
     * choose (#522). Not when the word may be what matters: a name spelt out, one that says which way or what to spare, or
     * the only thing that narrows the command. In a delete also not one that says whose files go ("von Vodafone").
     */
    private fun offerWithout(
        text: String, said: String, outcome: NetOutcome, folders: List<String>, read: (String) -> NetOutcome,
        count: (CommandPlan) -> Int
    ): NetOutcome {
        val ask = (outcome as? NetOutcome.Ask)?.takeIf { it.reason == "uncovered" || it.reason == "no_reading" } ?: return outcome
        val words = ask.args.flatMap { it.lowercase().split(' ') }.filter { it.isNotEmpty() }
        if (words.isEmpty() || words.any { it in MATTERS }) return outcome
        val plain = blank(said, words, folders)
        // each word must have gone: a part of a compound ("rechnung" of "Rechnungsordner") or of a name stays in the text
        if (words.any { Regex("(?<![\\p{L}\\p{N}])${Regex.escape(it)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).let { w -> !w.containsMatchIn(said) || w.containsMatchIn(plain) } }) return outcome
        // the exceptions of the whole command count, the words left out included
        val plan = careful(said, read(plain), count) as? NetOutcome.Plan ?: return outcome
        val p = plan.plan
        if (p.action !in setOf("move", "copy", "delete", "organize") || p.action == "delete" && words.any { saysWhose(said, it) }) return outcome
        val files = count(p)
        if (files == 0) return outcome
        if (p.action != "organize" && takesAll(p)) return outcome
        // a delete also not when the rest still names files, but every file of the folder is one of them
        if (p.action == "delete" && files == count(CommandPlan("delete", p.source))) return outcome
        // the check would refuse it on the tap: "…, except" with nothing behind it
        if (p.action == "delete" && !CommandCheck.deleteSaid(text, p)) return outcome
        return ask.copy(without = plan.copy(leftOut = words.map { typed(said, it) }))
    }

    /** "von Telekom", "von der Telekom", "der Telekom", "from my Vodafone", "Vodafone's": [word] says whose files are meant. */
    private fun saysWhose(said: String, word: String): Boolean {
        val w = Regex.escape(word)
        return Regex(
            "(?<!\\p{L})(?:(?:von|vom|mit|from|of|by|with)(?: (?:der|dem|den|the|my|our|mein\\p{L}*|unser\\p{L}*))*|der|des) $w(?!\\p{L})|" +
                "(?<!\\p{L})$w['’]s(?!\\p{L})", RegexOption.IGNORE_CASE
        ).containsMatchIn(said)
    }

    // older or newer, more or less, before or after, this or not
    private val MATTERS = setOf(
        "over", "under", "above", "below", "than", "more", "less", "before", "after", "since", "until", "older", "newer", "old", "new",
        "bigger", "smaller", "über", "unter", "mehr", "weniger", "vor", "nach", "seit", "bis", "älter", "jünger", "neuer", "alt", "neu",
        "größer", "kleiner", "only", "just", "nur", "bloß", "without", "ohne", "außer", "lose", "losen", "loose"
    )

    private fun takesAll(p: CommandPlan) = p == CommandPlan(p.action, p.source, p.destination)

    // a thank-you, a word that only stresses, and "everything"
    private val SAYS_NOTHING = setOf(
        "everything", "pls", "plz", "thx", "obviously", "course", "natürlich", "natuerlich", "selbstverständlich", "logischerweise"
    )
    // slang for a big file, and "bring Ordnung in den Ordner", "tidy up", "in den letzten 30 Tagen entstanden", where the
    // rest of the command already says it
    private val FILLERS = SAYS_NOTHING + setOf("bring", "bringe", "up", "entstanden", "klopper", "brocken", "dinger", "monster")
    private val LOOSE = setOf("lose", "losen", "loose", "stray", "herumliegende", "herumliegenden", "rumliegende", "rumliegenden")

    /**
     * English "the last month", with the article, is the 30 days up to now. The frozen net reads the calendar month before
     * this one, as for "last month": a command from another hand (#480) would have copied other PDFs than meant. So the
     * net gets the words it reads that way ("the last 30 days"); a folder of that name keeps its name.
     */
    private fun rolling(text: String, folders: List<String>): String {
        // The net knows this word for the folder, not for the files in it, and the English one for a place, not as an exception.
        val screens = outsideFolders(text, folders, SCREEN_PHOTO) { "Screenshots" }
            .let { t -> outsideFolders(t, folders, SPARED_VOICE) { it.groupValues[1] + "Sprachnachrichten" } }
        val year = outsideFolders(screens, folders, YEAR_START) { m -> if (m.value.startsWith("seit", true)) "aus diesem Jahr" else "from this year" }
        val plain = outsideFolders(year, folders, POSSESSIVE) { m -> m.groupValues[1] + m.groupValues[2] }
        // The net reads "vor 2026" as the year 2026, "nach 2025" as 2025, "vor mehr als 3 Wochen" as nothing and "up to 5 MB" as
        // 5 MB and more: a delete took exactly the files to keep. Said in the words it reads right. "nach 2025" is a time
        // only where nothing goes to a folder, or another "nach" says where.
        val before = outsideFolders(plain, folders, BEFORE_YEAR) { m -> "vor dem 1.1.${m.groupValues[1]}" }
        val after = if (GOES_TO.containsMatchIn(before) && Regex("(?<!\\p{L})nach ", RegexOption.IGNORE_CASE).findAll(before).count() < 2) before
            else outsideFolders(before, folders, AFTER_YEAR) { m -> "nach dem 31.12.${m.groupValues[1]}" }
        val ago = outsideFolders(after, folders, LONGER_AGO) { "älter als" }
        val upTo = outsideFolders(ago, folders, UP_TO) { "at most" }
        return outsideFolders(upTo, folders, THE_LAST) { m -> "the last ${DAYS.getValue(m.groupValues[1].lowercase())} days" }
    }

    /** [text] with every [time] replaced, but not inside the name of a folder the text names. */
    private fun outsideFolders(text: String, folders: List<String>, time: Regex, plain: (MatchResult) -> String): String {
        val named = folders.map { it.substringAfterLast('/') }.filter { time.containsMatchIn(it) }
            .flatMap { Regex(Regex.escape(it), RegexOption.IGNORE_CASE).findAll(text).map { hit -> hit.range } }
        return time.replace(text) { m ->
            if (saidAsName(text, m) || named.any { m.range.first in it && m.range.last in it }) m.value else plain(m)
        }
    }

    /**
     * Whether [m] is part of a name the user spells out: "the file named Bring", "called This Year's Budget", or anything
     * in quotes. A name without quotes ends at a comma or where the command goes on ("named Budget in Download from …").
     */
    private fun saidAsName(text: String, m: MatchResult): Boolean =
        CommandColloquial.QUOTED.findAll(text).any { m.range.first in it.range && m.range.last in it.range } ||
            NAMED.containsMatchIn(text.substring(0, m.range.first))

    private val NAMED = Regex(
        "(?<!\\p{L})(?:named|called|titled|names?|namens|namen|genannt|heißt|heisst|heißen|heissen)(?!\\p{L})" +
            "(?:(?![,;]| (?:in|into|from|to|under|within|nach|aus|im|ins|von|vom|unter|bei) ).)*$",
        RegexOption.IGNORE_CASE
    )

    private val YEAR_START = Regex(
        "(?<!\\p{L})(?:seit (?:dem )?(?:Jahresanfang|Jahresbeginn|(?:Anfang|Beginn) (?:des Jahres|dieses Jahres))|" +
            "since the (?:start|beginning) of (?:the|this) year)(?!\\p{L})",
        RegexOption.IGNORE_CASE
    )

    // "this year's payslips", also typed "this years payslips": the net knows only "this year" and would take every year
    // (#522). "the last months" without the apostrophe is a plural and stays.
    private val POSSESSIVE = Regex(
        "(?<!\\p{L})((?:this|last) (?:week|month|year)|today|yesterday)['’]s(?!\\p{L})|" +
            "(?<!\\p{L})(?<!(?:the|these|those) )((?:this|last) (?:week|month|year))s(?!\\p{L})",
        RegexOption.IGNORE_CASE
    )

    private val SPARED_VOICE = Regex(
        "((?<!\\p{L})(?:except(?: for)?|excluding|other than|apart from|but not|without)(?: (?:the|my|all|any|\\S+?(?:,| and| or)))* )voice ?(?:message|note|memo)s?(?!\\p{L})",
        RegexOption.IGNORE_CASE
    )
    private val SCREEN_PHOTO = Regex("(?<!\\p{L})bildschirmfotos?(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val BEFORE_YEAR = Regex("(?<!\\p{L})vor (?:dem Jahr )?((?:19|20)\\d\\d)(?![\\p{L}\\d.])", RegexOption.IGNORE_CASE)
    private val AFTER_YEAR = Regex("(?<!\\p{L})nach (?:dem Jahr )?((?:19|20)\\d\\d)(?![\\p{L}\\d.])", RegexOption.IGNORE_CASE)
    private val GOES_TO = Regex("(?<!\\p{L})\\p{L}*(?:schieb|kopier|pack|beweg|tu|räum|sortier|ordne|leg)\\p{L}*", RegexOption.IGNORE_CASE)
    private val LONGER_AGO = Regex("(?<!\\p{L})vor (?:mehr|länger) als(?= )", RegexOption.IGNORE_CASE)
    private val UP_TO = Regex("(?<!\\p{L})up to(?= \\d+(?:[.,]\\d+)? ?[KMGT]i?B)", RegexOption.IGNORE_CASE)

    // not "the last week of October"
    private val THE_LAST = Regex("(?<!\\p{L})the (?:last|past) (week|month|year)(?!\\p{L}| of )", RegexOption.IGNORE_CASE)
    private val DAYS = mapOf("week" to 7, "month" to 30, "year" to 365)

    /**
     * A new folder of several words or steps the user named as the target ("nach Steuer 2026", "nach Backup/Uni"). The
     * frozen net knows only folders that exist and would shorten it to one of them ("Steuer"), take a similar one ("Steuer
     * 2025") or its first word, and read the rest as a filter.
     */
    private fun newFolder(text: String, raw: Map<String, Any?>?, folders: List<String>): String? {
        val name = (raw?.get("destination") as? String)?.trim().orEmpty()
        // "delete" with a target is a move the model misread; the net corrects the action and needs the whole name.
        if (' ' !in name && '/' !in name || raw?.get("action") !in setOf("move", "copy", "organize", "delete")) return null
        // "sdcard/Download/X" and "/Download/X" name a folder from the top of the storage; the net resolves those.
        if (name.substringBefore('/').lowercase() in setOf("", "sdcard", "interner speicher", "internal storage")) return null
        if (folders.any { it.equals(name, true) || it.substringAfterLast('/').equals(name, true) }) return null
        return name.takeIf { Regex(NEW_FOLDER.format(Regex.escape(name)), RegexOption.IGNORE_CASE).containsMatchIn(text) }
    }

    /**
     * A target of several words with "the" in front and no capital, digit or word "folder": "to the application
     * documents". The user speaks of a folder that is there, and none is called that. A new folder of that name would
     * be made, or the net would take one that only sounds alike; the name is asked for instead.
     */
    private fun unknownTarget(text: String, raw: Map<String, Any?>?, folders: List<String>): String? {
        val given = (raw?.get("destination") as? String)?.trim().orEmpty()
        // As the user typed it: a model may write "Application Documents" for "application documents".
        val name = if (given.isEmpty()) "" else Regex(Regex.escape(given), RegexOption.IGNORE_CASE).findAll(text).lastOrNull()?.value ?: given
        if (' ' !in name || '/' in name || raw?.get("action") !in setOf("move", "copy")) return null
        if (name.any { it.isUpperCase() || it.isDigit() }) return null
        if (folders.any { it.equals(name, true) || it.substringAfterLast('/').equals(name, true) }) return null
        return name.takeIf { Regex(THE_TARGET.format(Regex.escape(name))).containsMatchIn(text) }
    }

    // case matters here: "to the Best of Italy" is a name, "to the application documents" a description
    private const val THE_TARGET = "(?<![\\p{L}\\p{N}])(?i:to|into|nach|zu|in)\\s+(?i:the|den|die|das)\\s+%s(?![\\p{L}\\p{N}])" +
        "(?!\\s+(?i:folder|directory|ordner|verzeichnis)(?!\\p{L}))"  // "the summer photos folder" gives the name itself

    /**
     * What the frozen net gets wrong when files would move or go: a word it left out because it found nothing with it, and
     * an exception it did not take in ("behalte", "keep", "den Lebenslauf nicht"), whose word it even reads as the filter.
     */
    private fun careful(text: String, outcome: NetOutcome, count: ((CommandPlan) -> Int)?): NetOutcome {
        val plan = (outcome as? NetOutcome.Plan)?.plan ?: return outcome
        if (plan.action !in setOf("move", "delete", "organize")) return outcome
        val lower = text.lowercase()
        // a folder of the plan may be called "Nothing", and a name in quotes says no "not"
        val said = listOf(plan.source, plan.destination).map { it.substringAfterLast('/').lowercase() }.filter { it.isNotEmpty() }
            .fold(CommandColloquial.QUOTED.replace(lower, " ")) { t, name ->
                Regex("(?<!\\p{L})(from|in|to|into|aus|im|nach) ${Regex.escape(name)}(?![\\p{L}\\p{N}])").replace(t, "$1")
            }
        return when {
            KEEP.containsMatchIn(lower) || !plan.hasExclusion && NOT.containsMatchIn(said) ||
                !plan.hasExclusion && plan.action != "organize" && NOTHING.containsMatchIn(said) ||
                hasUnreadException(lower) -> NetOutcome.Ask("exception", emptyList())
            outcome.dropped.isNotEmpty() ->
                NetOutcome.Ask("no_reading", listOf(outcome.dropped.joinToString(" ") { typed(text, it) }))
            else -> {
                // "außer Lebenslauf", but the file is called CV.pdf: then it would go with the others.
                val unknown = plan.excludeTerms.firstOrNull { term ->
                    count != null && count(plan.copy(excludeTerms = plan.excludeTerms - term)) <= count(plan)
                }
                if (unknown != null) NetOutcome.Ask("no_reading", listOf(typed(text, unknown))) else outcome
            }
        }
    }

    /**
     * The net reads an exception up to a comma or a preposition. What follows would become the filter, so exactly the
     * files to spare would go: "alles außer Fotos, PDFs", "außer Rechnungen von Vodafone". A folder may follow.
     */
    private fun hasUnreadException(lower: String): Boolean {
        val exception = EXCEPTION.find(lower) ?: return false
        return UNREAD.containsMatchIn(lower.substring(exception.range.last + 1).trimEnd('.', '!', '?', ' '))
    }

    private val EXCEPTION = Regex(CommandNetLexicon.EXCL)
    private val UNREAD = Regex("[;:.!?()&+/]|,(?!\\s*(from|to|into|in|aus|nach|im|ins)(?!\\p{L}))|(?<!\\p{L})(von|vom|of|by|mit|with|über|about|namens|named|called|sowie|plus|außer|ausser|except|sondern|but|aber)(?!\\p{L})")

    // "in" only with an article: the net reads a bare "in Old Stuff" as the source.
    private const val NEW_FOLDER = "(?<![\\p{L}\\p{N}])(?:nach|into|to|zu|zum|zur|in(?=\\s+(?:den|die|das|the|einen|a)\\s))\\s+(?:(?:den|die|das|the|einen|a|neuen|new)\\s+)*(?:(?:ordner|folder)\\s+)?%s(?![\\p{L}\\p{N}])"
    private val KEEP = Regex("(?<!\\p{L})(behalt\\p{L}*|behält|verschon\\p{L}*|lass|lasse|lassen|bleib\\p{L}*|brauch\\p{L}*|keep|spare|leave|need(?! (?:some |more |the )?(?:space|room|storage)))(?!\\p{L})")
    // "aber nix mit Telekom", "but nothing in Download". Tidying up "aber nichts löschen" is no exception.
    private val NOTHING = Regex("(?<!\\p{L})(nichts|nix|nothing|none)(?!\\p{L})")
    private val NOT = Regex("(?<!\\p{L})(nicht|nich|kein|keine|keinen|nie|niemals|not|no|never|don['’]?t)(?!\\p{L})")

    private fun outcome(d: NetDecision): NetOutcome = when (d.status) {
        "refuse" -> NetOutcome.Refuse(d.reason)
        "ask" -> NetOutcome.Ask(d.reason, d.args)
        else -> NetOutcome.Plan(plan(d.plan!!), d.warn, d.dropped)
    }

    /**
     * A filter word as the user typed it, for everything shown: the net keeps folded stems ("steuererklarung"), the user
     * wrote "Steuererklärung". The first word of [text] with that stem; else the part of a compound that is the word
     * ("Rechnung" from "Handyrechnung", never the whole compound, which would read narrower than the filter), with the
     * user's umlauts and a capital when the compound had one; else the stem itself. Display only; the plan keeps the stem.
     */
    fun typed(text: String, term: String): String {
        val words = Regex("[\\p{L}\\p{N}]+").findAll(text).map { it.value }.toList()
        val folded = CommandNet.fold(term)
        words.firstOrNull { CommandNet.stem(it) == folded || CommandNet.fold(it) == folded }?.let { return it }
        if (folded.length < 3) return term
        for (w in words) {
            // the tail of the compound with that stem ("rechnungen" in "Stromrechnungen"), else the shortest part
            val part = (1 until w.length).map { w.substring(it) }.firstOrNull { CommandNet.stem(it) == folded }
                ?: (0 until w.length).asSequence().flatMap { i -> (i + 1..w.length).asSequence().map { j -> w.substring(i, j) } }
                    .firstOrNull { CommandNet.fold(it) == folded }
                ?: continue
            return if (w[0].isUpperCase() && part[0].isLowerCase()) part.replaceFirstChar { it.titlecase() } else part
        }
        return term
    }

    @Suppress("UNCHECKED_CAST")
    fun plan(p: Map<String, Any>): CommandPlan {
        fun s(k: String) = p[k] as? String ?: ""
        fun l(k: String) = p[k] as? List<String> ?: emptyList()
        fun n(k: String) = (p[k] as? Number)?.toLong() ?: 0L
        // The lab's executor reads these words for the whole phone (phase0.execute); a model may write them for "show".
        val source = s("source").let { if (it.trim().lowercase() in setOf("handy", "telefon", "phone")) "" else it }
        return CommandPlan(
            action = s("action"), source = source, destination = s("destination"), kinds = l("kinds"),
            extensions = l("extensions"), sort = s("sort"), limit = n("limit").coerceIn(0, Int.MAX_VALUE.toLong()).toInt(),
            groupBy = s("group_by"), excludeKinds = l("exclude_kinds"), excludeExtensions = l("exclude_extensions"),
            excludeTerms = l("exclude_terms"), dateFrom = s("date_from"), dateTo = s("date_to"), minBytes = n("min_bytes"),
            maxBytes = n("max_bytes"), nameTerms = l("name_terms"), textTerms = l("text_terms")
        )
    }
}
