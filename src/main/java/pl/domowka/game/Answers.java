package pl.domowka.game;

import java.text.Normalizer;

/** Porównywanie wpisanych odpowiedzi z hasłem. */
final class Answers {
    private Answers() {}

    /** Ta sama odpowiedź, najwyżej z jedną literówką w dłuższym haśle. */
    static boolean matches(String answer, String word) {
        String a = fold(answer), w = fold(word);
        return a.equals(w) || w.length() >= 6 && distance(a, w) <= 1;
    }

    /** Podpowiedź dla prowadzącego turę: bez wielkości liter i ogonków, z tolerancją na literówki. */
    static boolean isClose(String answer, String word) {
        String a = fold(answer), w = fold(word);
        if (a.length() < 3) return a.equals(w);
        return a.contains(w) || w.contains(a) && a.length() * 2 >= w.length() || distance(a, w) <= Math.max(1, w.length() / 5);
    }

    private static String fold(String s) {
        return Normalizer.normalize(s.toLowerCase().replace('ł', 'l'), Normalizer.Form.NFD).replaceAll("[^a-z0-9]", "");
    }

    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int diagonal = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = Math.min(Math.min(row[j], row[j - 1]) + 1, diagonal + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                diagonal = row[j];
                row[j] = cost;
            }
        }
        return row[b.length()];
    }
}
