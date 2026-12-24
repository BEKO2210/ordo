/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

/**
 * Everyday ways to say "delete", put into the plain word the frozen net and the delete check know (#522): of 67
 * commands written by people who did not know the rules, these were shown as a list or refused instead of carried
 * out. Only phrases that mean nothing else. "trash" and "bin" count only as verbs in front of what goes: "open the
 * trash" must never become a delete.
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
        "(?<!\\p{L})throw $OBJECT (?:away|out)(?!\\p{L})" to "$EN $1",
        // a verb opens the command or its clause, or follows a word like "please"; after "the" or "to" it is the bin itself
        "(^\\s*|[,;:.!\\u2013\\u2014-]\\s*|(?<!\\p{L})(?:please|pls|just|and|then|now|you) )(?:trash|bin|toss|ditch|nuke|junk) $WHAT" to
            "$1$EN ",
        // "old zip downloads, older than a year: bin em"
        "^(.*?)[\\s,;:\\u2013\\u2014-]+(?:trash|bin|toss|ditch|nuke|junk) (?:em|them|it|those|these)\\W*$" to "$EN $1"
    ).map { (pattern, plain) -> Regex(pattern, RegexOption.IGNORE_CASE) to plain }

    private val QUESTION = Regex(CommandNetLexicon.QUESTION_START, RegexOption.IGNORE_CASE)

    /**
     * [text] with its everyday delete in plain words. A question stays as typed, with or without its mark ("Was kann
     * weg", "Welche Fotos können weg?"): it must never read as a command to delete.
     */
    fun plain(text: String): String =
        if (text.trimEnd().endsWith('?') || QUESTION.containsMatchIn(text)) text
        else RULES.fold(text) { t, (rule, plain) -> rule.replace(t, plain) }
}
