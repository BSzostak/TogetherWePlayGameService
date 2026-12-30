package pl.domowka.ai;

import org.springframework.core.io.ClassPathResource;
import pl.domowka.game.GameKind;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Lista na wypadek braku AI: pliki zapas/*.txt, jedna karta w wierszu, pola rozdzielone znakiem |, obiekty jako nazwa=liczba po średniku. */
final class Reserve {
    private static final Map<GameKind, List<Card>> CACHE = new ConcurrentHashMap<>();

    private Reserve() {}

    static List<Card> cards(GameKind kind) {
        return CACHE.computeIfAbsent(kind, k -> {
            try {
                return new ClassPathResource("zapas/" + k.id + ".txt").getContentAsString(StandardCharsets.UTF_8)
                        .lines().map(String::strip).filter(l -> !l.isEmpty())
                        .map(l -> l.split("\\|", 3))
                        .map(f -> new Card(f[0].strip(), f.length > 1 ? f[1].strip() : "", false,
                                f.length > 2 ? items(f[2]) : List.of())).toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private static List<Card.Item> items(String s) {
        return Arrays.stream(s.split(";")).map(i -> i.split("="))
                .map(i -> new Card.Item(i[0].strip(), Double.parseDouble(i[1].strip()))).toList();
    }
}
