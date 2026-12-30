#!/usr/bin/env python3
"""Ein kleines Konto (mit einer Klammer."""
import re
from dataclasses import dataclass, field


@dataclass
class Konto:
    name: str
    buchungen: list[tuple[str, int]] = field(default_factory=list)

    def buche(self, text: str, cent: int) -> None:
        # Nichts zu buchen :(
        if not cent:
            raise ValueError(f"{text!r} ohne Betrag {'(' * 2}")
        self.buchungen.append((text, cent))

    @property
    def stand(self) -> float:
        return sum(cent for _, cent in self.buchungen) / 100


if __name__ == "__main__":
    konto = Konto("Haushalt")
    konto.buche(re.sub(r"[(\[]", "", "Milch ("), -119)
    print(konto.stand, end="\n")
