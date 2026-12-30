package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import pl.domowka.ai.Card;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Mniej więcej: rząd obiektów od najmniejszego do największego. Każdy nowy wszyscy naraz próbują wstawić w dobre miejsce. */
class ScaleGame extends Game {
    /** Obiekty o prawie równej wartości są nie do rozstrzygnięcia, zwłaszcza gdy liczby podaje AI. */
    private static final double MIN_RATIO = 1.1;

    private enum Phase { PLACE, REVEAL }

    private Phase phase;
    private final List<Card.Item> line = new ArrayList<>();
    private final List<Card.Item> pool = new ArrayList<>();
    private final Map<String, Integer> guesses = new HashMap<>();
    private Card.Item current;
    private int slot;

    ScaleGame(Room room) {
        super(room, GameKind.SCALE);
    }

    @Override
    public void start() {
        newSeries();
    }

    private void newSeries() {
        nextTurn();
        phase = Phase.PLACE;
        line.clear();
        pool.clear();
        guesses.clear();
        current = null;
        drawCard(c -> {
            pool.addAll(c.items());
            Collections.shuffle(pool);
            line.add(pool.remove(0));
            nextObject();
        });
    }

    private void nextObject() {
        guesses.clear();
        current = null;
        while (current == null && !pool.isEmpty()) {
            Card.Item c = pool.remove(0);
            if (line.stream().allMatch(o -> Math.max(o.value(), c.value()) / Math.min(o.value(), c.value()) >= MIN_RATIO)) current = c;
        }
        if (current == null) {
            newSeries();
            return;
        }
        nextTurn();
        phase = Phase.PLACE;
        slot = (int) line.stream().filter(o -> o.value() < current.value()).count();
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        switch (action) {
            case "place" -> {
                int at = data.path("slot").asInt(-1);
                if (phase != Phase.PLACE || current == null || at < 0 || at > line.size()) return;
                guesses.put(p.id, at);
                checkComplete();
            }
            case "close" -> {
                requireHost(p);
                if (phase == Phase.PLACE && current != null) reveal();
            }
            case "next" -> {
                requireHost(p);
                if (phase == Phase.REVEAL) nextObject();
            }
            case "newSeries" -> {
                requireHost(p);
                newSeries();
            }
            default -> { }
        }
    }

    private void checkComplete() {
        if (phase == Phase.PLACE && current != null && room.players.stream().allMatch(p -> guesses.containsKey(p.id))) reveal();
    }

    private void reveal() {
        nextTurn();
        phase = Phase.REVEAL;
        line.add(slot, current);
        for (Player p : room.players) if (right(p)) p.score++;
    }

    private boolean right(Player p) {
        return guesses.getOrDefault(p.id, -1) == slot;
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        guesses.remove(gone.id);
        checkComplete();
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("phase", phase.name().toLowerCase());
        if (card == null || current == null) return;
        v.put("trait", card.a());
        v.put("unit", card.b());
        v.put("line", line);
        v.put("object", current.name());
        v.put("mine", guesses.get(me.id));
        v.put("done", guesses.keySet());
        if (phase == Phase.REVEAL) {
            v.put("slot", slot);
            v.put("right", room.players.stream().filter(this::right).map(p -> p.name).toList());
            v.put("ok", right(me));
        }
    }
}
