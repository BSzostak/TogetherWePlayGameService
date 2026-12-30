package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Zgadnij, czym jestem: jedna osoba opowiada, reszta wysyła odpowiedzi, opowiadający przyznaje punkt. */
class GuessGame extends Game {
    private record Answer(int id, String playerId, String name, String text, boolean close) {}

    private Player teller;
    private final List<Answer> answers = new ArrayList<>();
    private int nextId;
    private Map<String, Object> last;

    GuessGame(Room room) {
        super(room, GameKind.GUESS);
    }

    @Override
    public void start() {
        newTurn(room.players.get(ThreadLocalRandom.current().nextInt(room.players.size())));
    }

    private void newTurn(Player p) {
        teller = p;
        newWord();
    }

    private void newWord() {
        nextTurn();
        answers.clear();
        drawCard(c -> { });
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        boolean tells = p == teller;
        switch (action) {
            case "answer" -> {
                String text = Room.clean(data.path("text").asString(""), 80);
                if (tells || card == null || text.isEmpty() || answers.size() >= 500) return;
                if (answers.stream().anyMatch(a -> a.playerId.equals(p.id) && a.text.equalsIgnoreCase(text))) return;
                answers.add(new Answer(nextId++, p.id, p.name, text, isClose(text, card.a())));
            }
            case "award" -> {
                if (!tells) return;
                int id = data.path("id").asInt(-1);
                answers.stream().filter(a -> a.id == id).findFirst().ifPresent(a -> {
                    Player winner = room.find(a.playerId);
                    if (winner != null) winner.score++;
                    finish(a.name);
                });
            }
            case "swap" -> {
                if (tells && card != null) newWord();
            }
            case "skip" -> {
                if (!tells) requireHost(p);
                finish(null);
            }
            default -> { }
        }
    }

    private void finish(String winner) {
        last = card == null ? null : winner == null
                ? Map.of("word", card.a(), "teller", teller.name)
                : Map.of("word", card.a(), "teller", teller.name, "winner", winner);
        newTurn(room.nextAfter(teller));
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        if (gone == teller) newTurn(successor);
        else answers.removeIf(a -> a.playerId.equals(gone.id));
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("teller", teller.id);
        v.put("last", last);
        if (me == teller) {
            if (card != null) {
                v.put("word", card.a());
                v.put("category", card.b());
            }
            v.put("answers", answers);
        } else {
            v.put("answers", answers.stream().filter(a -> a.playerId.equals(me.id))
                    .map(a -> Map.of("id", a.id, "text", a.text)).toList());
        }
    }

    /** Podpowiedź dla opowiadającego: bez wielkości liter i ogonków, z tolerancją na literówki. */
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
