/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import me.zhanghai.android.files.ai.CommandRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which sentences open the storage analysis, and which must stay with the model, its checks and its preview. */
class CommandAnalysisRouteTest {
    private fun screen(text: String) = (CommandDesign.Guarded.route(text) as CommandRules.Route.Screen?)?.screen

    @Test
    fun questionsAboutTheWholePhoneOpenTheAnalysis() {
        for (text in listOf(
            "Zeig mir mal, was auf meinem Handy so viel Speicher frisst.", "Mein Handy ist voll", "Wieso ist der Speicher voll?",
            "Wie viel Speicher ist noch frei?", "Mach mal mein Handy bisschen sauber, aber lösch nichts Wichtiges.",
            "räum mal mein handy auf", "What is taking up all my storage?", "clean up my phone"
        )) assertEquals(text, Kind.STORAGE, screen(text))
        for (text in listOf(
            "Such mal alle Bilder, die ich doppelt aufm Handy hab.", "Hab ich doppelte Dateien?", "find duplicates"
        )) assertEquals(text, Kind.DUPLICATES, screen(text))
    }

    @Test
    fun aFolderAKindOfFileOrAChangeStaysACommand() {
        for (text in listOf(
            "Lösche die doppelten Dateien im Download", "Pack alle doppelten Bilder nach Archiv", "delete all duplicates",
            "Download aufräumen", "Räum den Ordner Download auf", "Wie viel Platz belegen meine Videos?", "clean up my pics",
            "Wo speichere ich meine Rechnungen?", "Was kann ich löschen?", "Zeig mir alle Videos, die größer als 500 MB sind",
            "Verschieb alles, was viel Platz braucht, nach Archiv", "Doppelte Rechnungen im Ordner Documents zeigen",
            "need some space, trash every video in downloads bigger than 500 mb"
        )) assertEquals(text, null, screen(text))
    }
}
