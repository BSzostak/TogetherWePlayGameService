package pl.domowka.ai;

/**
 * Jedno wylosowane zadanie. Znaczenie pól zależy od gry: hasło i kategoria, hasło zwykłe i hasło impostora,
 * albo samo pytanie w {@code a}.
 */
public record Card(String a, String b, boolean fromAi) {}
