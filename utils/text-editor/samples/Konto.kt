// Ein kleines Konto.
package org.example

import java.math.BigDecimal

/** Was gebucht wurde. */
data class Buchung(val text: String, val betrag: BigDecimal, val tag: Int = 1)

class Konto(private val name: String) {
    private val buchungen = mutableListOf<Buchung>()

    fun buche(text: String, cent: Long) {
        require(cent != 0L) { "Nichts zu buchen: $text" }
        buchungen += Buchung(text, BigDecimal(cent).movePointLeft(2))
    }

    val stand get() = buchungen.sumOf { it.betrag }

    override fun toString() = """
        $name
        Stand: ${buchungen.map { "(${it.text})" }}
    """.trimIndent()
}
