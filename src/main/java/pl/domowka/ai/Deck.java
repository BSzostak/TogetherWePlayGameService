package pl.domowka.ai;

import pl.domowka.Room;
import pl.domowka.game.GameKind;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Talia jednej gry w jednym pokoju. Model AI dorabia karty w tle, w trakcie gry, zanim się skończą.
 * Gdy modelu nie ma albo zawiedzie, karta pochodzi z listy zapasowej. Dostęp tylko pod blokadą pokoju.
 */
public class Deck {
    private static final int REFILL_BELOW = 6;

    private final GameKind kind;
    private final CardGenerator generator;
    private final Room room;
    private final Deque<Card> ready = new ArrayDeque<>();
    private final Set<String> used = new HashSet<>();
    private final List<String> history = new ArrayList<>();
    private List<Card> reserve = List.of();
    private Consumer<Card> waiting;
    private boolean loading;
    private String theme;
    private int epoch;

    public Deck(GameKind kind, CardGenerator generator, Room room, String theme) {
        this.kind = kind;
        this.generator = generator;
        this.room = room;
        this.theme = theme;
    }

    /** Oddaje kartę od razu albo gdy tylko powstanie. Nowe wywołanie zastępuje poprzednie czekające. */
    public void draw(Consumer<Card> consumer) {
        if (!ready.isEmpty()) {
            waiting = null;
            consumer.accept(ready.poll());
            if (ready.size() < REFILL_BELOW) refill();
        } else {
            waiting = consumer;
            refill();
        }
    }

    public void changeTheme(String newTheme) {
        theme = newTheme;
        ready.clear();
        epoch++;
        loading = false;
    }

    private void refill() {
        if (loading) return;
        if (!generator.available()) {
            serveWaiting();
            return;
        }
        loading = true;
        int started = epoch;
        List<String> recent = history.subList(Math.max(0, history.size() - 60), history.size());
        generator.generate(kind, theme, List.copyOf(recent)).whenComplete((cards, error) -> room.locked(() -> {
            if (started != epoch) return;
            loading = false;
            if (cards != null) for (Card c : cards) if (remember(c)) ready.add(c);
            serveWaiting();
        }));
    }

    private void serveWaiting() {
        if (waiting == null) return;
        Consumer<Card> consumer = waiting;
        waiting = null;
        consumer.accept(ready.isEmpty() ? fromReserve() : ready.poll());
    }

    private Card fromReserve() {
        for (int attempt = 0; attempt < 2; attempt++) {
            if (reserve.isEmpty()) {
                reserve = new ArrayList<>(Reserve.cards(kind));
                Collections.shuffle(reserve);
            }
            while (!reserve.isEmpty()) {
                Card c = reserve.remove(reserve.size() - 1);
                if (remember(c)) return c;
            }
            // Wszystko już było: zaczynamy listę od nowa.
            used.clear();
        }
        throw new IllegalStateException("Pusta lista zapasowa: " + kind);
    }

    private boolean remember(Card c) {
        if (!used.add(c.a().toLowerCase())) return false;
        history.add(c.a());
        return true;
    }
}
