/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * A password manager puts itself over every password field that does not say what it wants. Over the password of a new
 * backup it offered the one of a server (tablet W90, 27.12.2026): the backup would have been locked with a password its
 * owner did not choose.
 */
class PasswordFieldsTest {
    private val fields = File("src/main/res").listFiles { file -> file.name.startsWith("layout") }!!
        .flatMap { it.listFiles()!!.toList() }.flatMap { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            root.getElementsByTagName("*").let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }
                .filter { "assword" in it.getAttribute("android:inputType") }.map { file.name to it }
        }

    @Test
    fun everyPasswordFieldDecidesAboutAutofill() {
        assertTrue(fields.size >= 8)
        assertEquals(emptyList<String>(), fields.filter { (_, field) ->
            field.getAttribute("android:importantForAutofill") !in listOf("yes", "no")
        }.map { (name, field) -> "$name ${field.getAttribute("android:id")}" })
    }

    @Test
    fun onlyServersTakeSavedPasswords() {
        assertEquals(emptyList<String>(), fields.filter { (name, field) ->
            field.getAttribute("android:importantForAutofill") == "yes" && !name.matches(Regex("edit_.*_server_fragment.xml"))
        }.map { it.first })
    }
}
