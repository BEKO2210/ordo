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
            "throw away wallpapers older than a year" to "delete wallpapers older than a year",
            "finde unter Dokumente alle Rechnungen, aber nix von Amazon" to "finde unter Dokumente alle Rechnungen außer von Amazon",
            "Zeig alle PDFs in Dokumente seit Jahresanfang" to "Zeig alle PDFs in Dokumente aus diesem Jahr",
            "show the PDFs in Documents since the beginning of the year" to "show the PDFs in Documents from this year",
            "find all invoices in Documents but nothing from Amazon" to "find all invoices in Documents except from Amazon",
            "throw the old installers in Download away" to "delete the old installers in Download",
            "old zip downloads, older than a year — bin em" to "delete old zip downloads, older than a year",
            "please bin the old zips in Download" to "please delete the old zips in Download",
            "Trash all APKs in Download" to "delete all APKs in Download",
            "Das Lasagne-Rezept in Dokumente brauch ich nich mehr" to "lösche Das Lasagne-Rezept in Dokumente",
            "die alten APKs in Download brauche ich echt nicht mehr." to "lösche die alten APKs in Download",
            "I don't need the old installers in Download anymore" to "delete the old installers in Download"
        )) assertEquals(typed, plain, CommandColloquial.plain(typed))
    }

    @Test
    fun aRequestPutAsAQuestionIsARequest() {
        for ((typed, plain) in listOf(
            "kannst du Downloads mal nach Dateityp einsortieren? alles da drin" to "Downloads mal nach Dateityp sortieren. alles da drin",
            "kannst du meinen download ordner mal nach dateityp aufräumen? da herrscht totales chaos" to
                "meinen download ordner mal nach dateityp aufräumen",
            "Hey, könntest du bitte die PDFs aus Download nach Archiv verschieben?" to "die PDFs aus Download nach Archiv verschieben.",
            "Could you please move the PDFs from Download to Archiv?" to "move the PDFs from Download to Archiv.",
            "can you get rid of the mkv movies in Movies?" to "delete the mkv movies in Movies.",
            // into subfolders by type, not into one folder
            "Die Fotos in Download nach Monat einsortieren" to "Die Fotos in Download nach Monat sortieren",
            "Fotos aus Download in den Ordner Urlaub einsortieren" to "Fotos aus Download in den Ordner Urlaub einsortieren",
            "Die Fotos in Einsortiert nach Monat einsortieren" to "Die Fotos in Einsortiert nach Monat sortieren",
            "Einsortieren nach Typ: alles in Download" to "sortieren nach Typ: alles in Download",
            "Die Fotos in Einsortieren nach Monat sortieren" to "Die Fotos in Einsortieren nach Monat sortieren",
            "Die Fotos in dem Einsortieren nach Monat sortieren" to "Die Fotos in dem Einsortieren nach Monat sortieren",
            "Alles aus Download, Einsortieren nach Monat sortieren" to "Alles aus Download, Einsortieren nach Monat sortieren",
            "Die Fotos im Ordner Einsortieren nach Monat einsortieren" to "Die Fotos im Ordner Einsortieren nach Monat sortieren"
        )) assertEquals(typed, plain, CommandColloquial.plain(typed))
    }

    @Test
    fun aRemarkAboutTheMessIsNoPartOfTheCommand() {
        for ((typed, plain) in listOf(
            "Räum Download nach Dateityp auf. Da herrscht totales Chaos!" to "Räum Download nach Dateityp auf",
            "Sort Download by type, it's a mess in there" to "Sort Download by type",
            "can u sort Download by type, its a mess" to "can u sort Download by type",
            "Sortiere Download nach Monat, das ist ein einziges Durcheinander" to "Sortiere Download nach Monat"
        )) assertEquals(typed, plain, CommandColloquial.plain(typed))
        for (typed in listOf(
            // it narrows the command, or the word is a folder
            "Räum Download auf, da herrscht Chaos außer bei den PDFs", "Lösche in Download alles, da ist nur Chaos drin",
            "Sort Download by type, it is a mess but not the PDFs", "Verschiebe die PDFs aus Download nach Chaos",
            "Move all files from Download to Documents, it is a mess apart from the PDFs",
            "Move all files from Download to Documents, it is a mess excluding the PDFs",
            "Verschiebe alles aus Download nach Documents, da herrscht Chaos bis auf die PDFs",
            "Delete files in Download, it's last month's mess", "Räum Download auf, dass das Chaos endet",
            "Delete the files in Download, its the PDF mess",
            "Zeig mir den Ordner Durcheinander"
        )) assertEquals(typed, typed, CommandColloquial.plain(typed))
    }

    @Test
    fun askingHowWhetherOrWhichStaysAQuestion() {
        for (typed in listOf(
            "Kannst du mir sagen, wie ich die Fotos in Download lösche?", "kannst du mir zeigen welche PDFs in Download weg können?",
            "Can you tell me how to delete the videos in Movies?", "could you check if the APKs in Download can be trashed?",
            // what Ordo can do at all, a choice, a clause about the user
            "Kannst du überhaupt Dateien in Download löschen?", "Kannst du die Fotos in Download löschen oder ist das gefährlich?",
            "Kannst du mir die PDFs in Download zeigen, die ich löschen kann?", "can you even delete files in Download?",
            "could you delete the photos in Download or is that risky?",
            // a negation the net would read as "all but", the past
            "Kannst du nicht die PDFs in Download löschen?", "can you not delete the PDFs in Download?",
            "Would you have deleted the PDFs in Download?", "Hättest du die PDFs in Download gelöscht?",
            // the action is no longer needed, not the files
            "I don't need to delete the PDFs in Download anymore", "Die PDFs in Download zu löschen brauche ich nicht mehr",
            "Die PDFs in Download verschieben brauch ich nicht mehr",
            // asked about oneself, or no question at all
            "Kann ich die PDFs in Download löschen?", "Can I delete the videos in Movies?", "Kannst du auch Fotos löschen",
            // not the whole command, or something is kept
            "Die Fotos in Download brauch ich nicht mehr, die PDFs schon", "Zeig mir, was brauch ich nicht mehr",
            "Verschiebe die PDFs, die ich nicht mehr brauche, aus Download nach Archiv"
        )) assertEquals(typed, typed, CommandColloquial.plain(typed))
    }

    @Test
    fun aNounOrAnotherVerbStaysAsTyped() {
        for (typed in listOf(
            "show me what they throw away in Download", "Lösche nichts von Download",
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
