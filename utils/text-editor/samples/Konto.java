package org.example;

import java.util.*;

/** Ein kleines Konto. */
public final class Konto<T extends Comparable<T>> {
    private static final char KLAMMER = '(';
    private final Map<String, List<Integer>> buchungen = new HashMap<>();

    @Override
    public String toString() {
        // Eine Klammer im Text: )
        return "Stand (" + buchungen.values().stream().flatMap(List::stream).mapToInt(i -> i).sum() + "}";
    }

    void buche(String text, int... cent) {
        for (int c : cent) if (c > 0x10 && c != 1_000) buchungen.computeIfAbsent(text, k -> new ArrayList<>()).add(c);
    }
}
