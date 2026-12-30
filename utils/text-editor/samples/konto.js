// Ein kleines Konto (ohne Klammer.
import { readFile } from "node:fs/promises"

const muster = /^([({\]]+)\s*(\d+)$/u
export class Konto {
  #buchungen = []
  constructor(name = "Haushalt") { this.name = name }
  buche(text, cent) {
    if (!cent) throw new Error(`Nichts zu buchen: ${text ?? `(${this.name})`}`)
    this.#buchungen.push({ text, cent, ...(muster.test(text) && { klammer: true }) })
    return this
  }
  get stand() { return this.#buchungen.reduce((summe, { cent }) => summe + cent, 0) / 100 }
}
export const lade = async datei => JSON.parse(await readFile(datei, "utf8"))
