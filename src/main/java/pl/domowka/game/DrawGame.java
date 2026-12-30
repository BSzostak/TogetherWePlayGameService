package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Kalambury rysunkowe: jedna osoba rysuje, reszta wpisuje odpowiedzi. Rysunek leci osobnymi, małymi wiadomościami;
 * numer rev pozwala telefonowi zauważyć, że coś mu umknęło, i poprosić o całość (akcja sync).
 */
class DrawGame extends Game {
    private static final long TIME_MS = 90_000;
    private static final int MAX_NUMBERS = 60_000;

    private enum Phase { READY, DRAW }

    private record Stroke(int c, int w, List<Integer> p) {}

    private record Answer(int id, String playerId, String name, String text) {}

    private Phase phase;
    private Player drawer;
    private long endsAt;
    private final List<Stroke> strokes = new ArrayList<>();
    private int numbers;
    private int rev;
    private final List<Answer> answers = new ArrayList<>();
    private int nextId;
    private Map<String, Object> last;

    DrawGame(Room room) {
        super(room, GameKind.DRAW);
    }

    @Override
    public void start() {
        newTurn(room.players.get(ThreadLocalRandom.current().nextInt(room.players.size())));
    }

    private void newTurn(Player p) {
        drawer = p;
        newWord();
    }

    private void newWord() {
        nextTurn();
        phase = Phase.READY;
        strokes.clear();
        numbers = 0;
        rev = 0;
        answers.clear();
        drawCard(c -> { });
    }

    @Override
    public boolean quiet(String action) {
        return switch (action) {
            case "draw", "undo", "clear", "sync" -> true;
            default -> false;
        };
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        boolean draws = p == drawer;
        switch (action) {
            case "go" -> {
                if (!draws || phase != Phase.READY || card == null) return;
                nextTurn();
                phase = Phase.DRAW;
                endsAt = System.currentTimeMillis() + TIME_MS;
                room.later(TIME_MS, this, () -> finish(null));
            }
            case "swap" -> {
                if (draws && phase == Phase.READY && card != null) newWord();
            }
            case "draw", "undo", "clear" -> {
                if (draws && phase == Phase.DRAW) change(action, data);
            }
            case "sync" -> room.sendTo(p, Map.of("t", "draw", "op", "full", "turn", turn(), "rev", rev, "strokes", strokes));
            case "answer" -> {
                String text = Room.clean(data.path("text").asString(""), 60);
                if (draws || phase != Phase.DRAW || text.isEmpty() || answers.size() >= 500) return;
                if (Answers.matches(text, card.a())) finish(p);
                else answers.add(new Answer(nextId++, p.id, p.name, text));
            }
            case "award" -> {
                if (!draws) return;
                int id = data.path("id").asInt(-1);
                answers.stream().filter(a -> a.id == id).findFirst().map(a -> room.find(a.playerId)).ifPresent(this::finish);
            }
            // Odpowiedź padła na głos przy stole.
            case "awardPlayer" -> {
                Player winner = room.find(data.path("id").asString(""));
                if (draws && phase == Phase.DRAW && winner != null && winner != drawer) finish(winner);
            }
            case "skip" -> {
                if (!draws) requireHost(p);
                finish(null);
            }
            default -> { }
        }
    }

    private void change(String op, JsonNode data) {
        Map<String, Object> m = new HashMap<>(Map.of("t", "draw", "op", op, "turn", turn()));
        switch (op) {
            case "undo" -> {
                if (strokes.isEmpty()) return;
                numbers -= strokes.remove(strokes.size() - 1).p.size();
            }
            case "clear" -> {
                strokes.clear();
                numbers = 0;
            }
            default -> {
                List<Integer> points = new ArrayList<>();
                for (JsonNode n : data.path("p")) points.add(clamp(n.asInt(0), 0, 1000));
                if (points.isEmpty() || points.size() % 2 != 0 || points.size() > 1000 || numbers + points.size() > MAX_NUMBERS) return;
                boolean fresh = data.path("n").asBoolean(false) || strokes.isEmpty();
                if (fresh) strokes.add(new Stroke(clamp(data.path("c").asInt(0), 0, 9), clamp(data.path("w").asInt(8), 2, 80), new ArrayList<>()));
                Stroke s = strokes.get(strokes.size() - 1);
                s.p.addAll(points);
                numbers += points.size();
                m.putAll(Map.of("n", fresh, "c", s.c, "w", s.w, "p", points));
            }
        }
        m.put("rev", ++rev);
        for (Player o : room.players) if (o != drawer) room.sendTo(o, m);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private void finish(Player winner) {
        last = null;
        if (card != null && phase == Phase.DRAW) {
            last = new HashMap<>(Map.of("word", card.a(), "drawer", drawer.name));
            if (winner != null) {
                winner.score++;
                drawer.score++;
                last.put("winner", winner.name);
            }
        }
        newTurn(room.nextAfter(drawer));
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        if (gone == drawer) newTurn(successor);
        else answers.removeIf(a -> a.playerId.equals(gone.id));
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("phase", phase.name().toLowerCase());
        v.put("drawer", drawer.id);
        v.put("last", last);
        v.put("rev", rev);
        v.put("answers", answers);
        if (phase == Phase.DRAW) v.put("msLeft", Math.max(0, endsAt - System.currentTimeMillis()));
        if (me == drawer && card != null) {
            v.put("word", card.a());
            v.put("category", card.b());
        } else if (phase == Phase.DRAW) {
            v.put("category", card.b());
        }
    }
}
