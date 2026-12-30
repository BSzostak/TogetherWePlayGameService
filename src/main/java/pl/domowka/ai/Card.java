package pl.domowka.ai;

import java.util.List;

/**
 * Jedno wylosowane zadanie. Znaczenie pól zależy od gry: hasło i kategoria, hasło zwykłe i hasło impostora,
 * samo pytanie w {@code a} albo seria „Mniej więcej”: {@code a} to cecha, {@code b} jednostka, a items to obiekty.
 */
public record Card(String a, String b, boolean fromAi, List<Item> items) {
    public record Item(String name, double value) {}

    public Card(String a, String b, boolean fromAi) {
        this(a, b, fromAi, List.of());
    }

    /** Po tym poznajemy powtórkę. Seria może mieć tę samą cechę, byle z innymi obiektami. */
    String key() {
        return (items.isEmpty() ? a : a + ": " + items.get(0).name()).toLowerCase();
    }

    /** Opis dla modelu, żeby się nie powtarzał. */
    String summary() {
        return items.isEmpty() ? a : a + ": " + String.join(", ", items.stream().map(Item::name).toList());
    }
}
