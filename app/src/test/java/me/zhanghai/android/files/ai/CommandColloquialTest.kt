/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandColloquialTest {
    @Test
    fun everydayDeletesBecomeThePlainWord() {
        for ((typed, plain) in listOf(
            "hau die APKs in Downloads weg, wenn die schon über ein Jahr alt sind" to
                "lösche die APKs in Downloads, wenn die schon über ein Jahr alt sind",
            "hau mal alle apk dateien aus downloads raus, aber die signal app bitte behalten" to
                "lösche mal alle apk dateien aus downloads, aber die signal app bitte behalten",
            "mach die PDFs weg" to "lösche die PDFs",
            "weg mit den alten APKs in Download" to "lösche den alten APKs in Download",
            "die Screenshots älter als 19 Monate können weg" to "lösche die Screenshots älter als 19 Monate",
            "alle hintergrundbilder bei Wallpapers die älter als 2 jahre sind können weg" to
                "lösche alle hintergrundbilder bei Wallpapers die älter als 2 jahre sind",
            "die jpg dateien in Download koennen weg" to "lösche die jpg dateien in Download",
            "die alten ZIPs in Download bitte entsorgen" to "die alten ZIPs in Download bitte lösche",
            "Entsorge die ZIPs in Download" to "lösche die ZIPs in Download",
            "get rid of the mkv movies over 2 gb" to "delete the mkv movies over 2 gb",
            "need some space, trash every video in downloads bigger than 500 mb" to
                "need some space, delete every video in downloads bigger than 500 mb",
            "throw away the old installers in Download" to "delete the old installers in Download",
            "throw the old installers in Download away" to "delete the old installers in Download",
            "old zip downloads, older than a year — bin em" to "delete old zip downloads, older than a year",
            "please bin the old zips in Download" to "please delete the old zips in Download",
            "Trash all APKs in Download" to "delete all APKs in Download"
        )) assertEquals(typed, plain, CommandColloquial.plain(typed))
    }

    @Test
    fun aNounOrAnotherVerbStaysAsTyped() {
        for (typed in listOf(
            "open the trash", "show me what is in the trash bin", "Zeig mir den Ordner weg", "Verschiebe die PDFs aus Download nach Archiv",
            "mach einen Ordner Backup, die Fotos kommen da rein", "I bin the files, right?", "Was kann weg?",
            "Hau die Fotos nach Backup", "mach die Fotos aus Download raus und pack sie nach Backup",
            "die Fotos können raus aus Download",
            // a question, with or without its mark
            "was kann weg", "Welche Fotos in Download können weg", "which files can I trash all at once",
            // the bin as a thing, a noun that only starts like the verb
            "move the junk all into Archiv", "put it in the trash the next time", "Zeig mir die Rechnung der Entsorgung",
            "copy the files to bin all",
            // told about, not asked for; a file called like the verb
            "ich habe die PDFs in Download entsorgt", "copy PDFs named entsorge from Download to Backup"
        )) assertEquals(typed, typed, CommandColloquial.plain(typed))
    }
}
