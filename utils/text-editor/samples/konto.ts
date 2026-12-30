// Ein kleines Konto.
interface Buchung { readonly text: string; cent: number; tag?: Date }
type Leser<T> = (zeile: string) => T | undefined

export abstract class Konto<T extends Buchung = Buchung> {
  protected buchungen: T[] = []
  constructor(private readonly name: string) {}
  buche(...neue: T[]): this {
    this.buchungen.push(...neue.filter((b): b is T => b.cent !== 0))
    return this
  }
  get stand(): number { return this.buchungen.reduce((s, b) => s + b.cent, 0) / 100 }
  toString = () => `${this.name}: ${this.stand}`
}
