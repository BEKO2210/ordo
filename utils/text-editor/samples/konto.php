<?php
// Ein kleines Konto
declare(strict_types=1);

final class Konto
{
    private array $buchungen = [];

    public function __construct(private string $name = 'Haushalt') {}

    public function buche(string $text, int $cent): static
    {
        if ($cent === 0) {
            throw new InvalidArgumentException("Nichts zu buchen: {$text} (");
        }
        $this->buchungen[] = [$text, $cent];
        return $this;
    }
}
