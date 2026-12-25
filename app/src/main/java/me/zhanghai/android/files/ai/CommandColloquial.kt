/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

/**
 * Everyday ways to say "delete", put into the plain word the frozen net and the delete check know (#522): of 67
 * commands written by people who did not know the rules, these were shown as a list or refused instead of carried
 * out. Only phrases that mean nothing else. "trash" and "bin" count only as verbs in front of what goes: "open the
 * trash" must never become a delete. A request put as a question ("kannst du …?") is read as the request it is.
 */
internal object CommandColloquial {
    private const val DE = "lösche"
    private const val EN = "delete"
    // what a verb takes: a clause up to its particle, never across a comma or a full stop
    private const val OBJECT = "([^,.;!?]*?)"
    private const val WHAT = "(?=(?:all|every|any|the|those|these|that|this|my|old|both)(?!\\p{L}))"
    private val RULES: List<Pair<Regex, String>> = listOf(
        "(?<!\\p{L})(?:hau|haue|haut|hauen) $OBJECT (?:weg|raus)(?!\\p{L})" to "$DE $1",
        "(?<!\\p{L})(?:mach|mache|macht) $OBJECT weg(?!\\p{L})" to "$DE $1",
        "^\\s*weg mit " to "$DE ",
        "^$OBJECT (?:können|koennen|kann|könnten|koennten|könnte|koennte|dürfen|duerfen|darf|müssen|muessen|muss) (?:alle |jetzt |echt |dann |bitte )*weg(?!\\p{L})" to "$DE $1",
        // asked for, not told about ("ich habe die PDFs entsorgt"): the imperative where a command starts, or the infinitive
        "(^\\s*|[,;:.!\\u2013\\u2014-]\\s*|(?<!\\p{L})(?:bitte|und|dann|jetzt) )entsorge?(?!\\p{L})" to "$1$DE",
        "(?<!\\p{L})entsorgen(?=\\s*(?:$|[,;.!]))" to DE,
        "(?<!\\p{L})get rid of(?!\\p{L})" to EN,
        "(?<!\\p{L})throw (?:away|out) $WHAT" to "$EN ",
        "^\\s*(?:please |pls |just )?throw (?:away|out) " to "$EN ",
        // "alle Rechnungen, aber nix von Amazon": the net knows "außer", and took Amazon for what to look for
        "(?:,\\s*(?:aber |und )?| aber | und )(?:nix|nichts|keine) (?:von|vom) (?=\\p{L})" to " außer von ",
        "[, ]+but (?:nothing|none) (?:from|by|of) (?=\\p{L})" to " except from ",
        "(?<!\\p{L})throw $OBJECT (?:away|out)(?!\\p{L})" to "$EN $1",
        // a verb opens the command or its clause, or follows a word like "please"; after "the" or "to" it is the bin itself
        "(^\\s*|[,;:.!\\u2013\\u2014-]\\s*|(?<!\\p{L})(?:please|pls|just|and|then|now|you) )(?:trash|bin|toss|ditch|nuke|junk) $WHAT" to
            "$1$EN ",
        // why it should be tidied up, said after the command: "… aufräumen. da herrscht totales chaos". Only with words that
        // stress it: any other word ("it's last month's mess", "da ist Chaos bis auf die PDFs") may narrow the command.
        "[.,;!]\\s*(?:da|dort|hier|es|das|there|it|that)(?:['’]?s| is| ist| herrscht)(?!\\p{L})" +
            "(?: (?:a|an|the|such|total|totally|complete|completely|absolute|real|really|huge|big|so|just|ein|eine|einziges|" +
            "einzige|totales|totale|total|absolutes|absolute|völliges|völlige|echtes|echt|riesiges|großes|große|richtiges|so|voll|wirklich))*" +
            " (?:chaos|durcheinander|unordnung|mess|chaotisch|chaotic)(?: (?:in there|there|in here|here|right now|drin|da|dort|hier|gerade))?[.!]*\\s*$" to "",
        // "old zip downloads, older than a year: bin em"
        "^(.*?)[\\s,;:\\u2013\\u2014-]+(?:trash|bin|toss|ditch|nuke|junk) (?:em|them|it|those|these)\\W*$" to "$EN $1"
    ).map { (pattern, plain) -> Regex(pattern, RegexOption.IGNORE_CASE) to plain }

    // an apostrophe inside a word closes no quote: 'This Year's Budget'
    val QUOTED = Regex("[\"„“”«»][^\"„“”«»]*[\"„“”«»]|(?<!\\p{L})['‘‚](?:[^'’‘]|['’](?=\\p{L}))*['’‘](?!\\p{L})")

    /** [rule] applied, but not inside a name in quotes: "Report but nothing from Amazon" is one file. */
    private fun outsideQuotes(text: String, rule: Regex, plain: String): String {
        val quoted = QUOTED.findAll(text).map { it.range }.toList()
        if (quoted.isEmpty()) return rule.replace(text, plain)
        return rule.replace(text) { m ->
            if (quoted.any { m.range.first >= it.first && m.range.last <= it.last }) m.value
            else plain.replace("$1", m.groupValues.getOrElse(1) { "" })
        }
    }

    private val QUESTION = Regex(CommandNetLexicon.QUESTION_START, RegexOption.IGNORE_CASE)

    // "kannst du Downloads mal nach Dateityp einsortieren?" asks for it to be done. The net reads no command in a question,
    // so the request goes on without its opening and its mark. Not when it asks how, whether or which, what Ordo can do
    // at all ("kannst du überhaupt …?"), offers a choice ("… oder …?") or speaks of the user ("…, die ich löschen kann?"),
    // and not with a negation ("kannst du nicht die PDFs …?": the net would spare the PDFs) or about the past.
    private val REQUEST = Regex(
        "^\\s*(?:(?:hey|hi|hallo|bitte|please)[,!]?\\s+)*(?:kannst du|kannste|könntest du|koenntest du|würdest du|wuerdest du|" +
            "can you|could you|would you|will you)(?: (?:mir|bitte|mal|eben|kurz|vielleicht|please|pls|just))*\\s+" +
            "(?![^?]*(?<!\\p{L})(?:wie|was|ob|wo|wann|warum|wieso|wieviel|welche[nrsm]?|oder|überhaupt|eigentlich|denn|ich|wir|" +
            "nicht|nich|kein\\p{L}*|nie|niemals|haben|hast|hättest|haettest|" +
            "how|what|which|whether|if|why|when|where|or|even|actually|i|we|not|no|never|have|had)(?!\\p{L}))" +
            "([^?]*?)\\s*\\?",
        RegexOption.IGNORE_CASE
    )

    // "nach Dateityp einsortieren" tidies up into subfolders; the net reads "einsortieren" as a move and asks where to
    // only the verb: after its "nach Dateityp", or in front of it as the first word of the command. Anywhere else the
    // word may be a folder ("in Einsortiert", "in dem Einsortieren nach Monat sortieren") and keeps its name.
    private const val BY_GROUP = "nach (?:%s)"
    private val SORT_IN = listOf("(?<!\\p{L})($BY_GROUP\\s+)ein(sortier(?:en|e)?)(?!\\p{L})" to "$1$2", "^(\\s*)ein(sortier(?:en|e)?)(?=\\s+$BY_GROUP(?!\\p{L}))" to "$1$2")
        .map { (pattern, plain) -> Regex(pattern.format(CommandNetLexicon.GROUP.values.joinToString("|")), RegexOption.IGNORE_CASE) to plain }

    // the whole command says the files are no longer needed: "Das Lasagne-Rezept in Dokumente brauch ich nich mehr"
    private val UNNEEDED = listOf(
        "^$OBJECT (?:brauch|brauche|brauchen) (?:ich|wir) (?:echt |wirklich |eh |jetzt )*(?:nich|nicht|nimmer|net) mehr\\W*$" to DE,
        "^\\s*(?:i|we) (?:don['’]?t|do not) need $OBJECT (?:anymore|any more|any longer)\\W*$" to EN
    ).map { (pattern, verb) -> Regex(pattern, RegexOption.IGNORE_CASE) to verb }

    // "I don't need to delete the PDFs anymore", "die PDFs zu löschen brauche ich nicht mehr": that calls an action off
    private fun namesAnAction(words: String): Boolean =
        Regex("[\\p{L}']+").findAll(words.lowercase()).any { it.value == "zu" || it.value == "to" || CommandNet.verbOf(it.value) != null }

    /**
     * [text] with its everyday delete in plain words. A question stays as typed, with or without its mark ("Was kann
     * weg", "Welche Fotos können weg?"): it must never read as a command to delete.
     */
    fun plain(text: String): String {
        val told = SORT_IN.fold(REQUEST.replaceFirst(text, "$1.")) { t, (rule, plain) -> rule.replace(t, plain) }
        if (told.trimEnd().endsWith('?') || QUESTION.containsMatchIn(told)) return told
        return UNNEEDED.fold(RULES.fold(told) { t, (rule, plain) -> outsideQuotes(t, rule, plain) }) { t, (rule, verb) ->
            rule.replace(t) { m -> if (namesAnAction(m.groupValues[1])) m.value else "$verb ${m.groupValues[1]}" }
        }
    }
}
