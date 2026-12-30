package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import pl.domowka.UserError;
import pl.domowka.ai.Card;
import tools.jackson.databind.JsonNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kto to napisał?: anonimowe odpowiedzi na jedno pytanie, potem zgadywanie autora każdej z nich. */
class AuthorGame extends Game {
    private enum Phase { WRITE, GUESS, REVEAL }

    private Phase phase;
    private final Map<String, String> answers = new LinkedHashMap<>();
    private final Deque<String> queue = new ArrayDeque<>();
    private final Map<String, String> guesses = new HashMap<>();
    private String author;
    private int shown;

    AuthorGame(Room room) {
        super(room, GameKind.AUTHOR);
    }

    @Override
    public void start() {
        newQuestion();
        drawCard(c -> { });
    }

    private void newQuestion() {
        nextTurn();
        phase = Phase.WRITE;
        answers.clear();
        queue.clear();
        guesses.clear();
        author = null;
        shown = 0;
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        switch (action) {
            case "write" -> {
                String text = Room.clean(data.path("text").asString(""), 200);
                if (phase != Phase.WRITE || card == null || text.isEmpty()) return;
                answers.put(p.id, text);
                checkComplete();
            }
            case "guess" -> {
                String target = data.path("id").asString("");
                if (phase != Phase.GUESS || target.equals(p.id) || !answers.containsKey(target)) return;
                guesses.put(p.id, target);
                checkComplete();
            }
            case "close" -> {
                requireHost(p);
                if (phase == Phase.WRITE) startGuessing();
                else if (phase == Phase.GUESS) reveal();
            }
            case "next" -> {
                requireHost(p);
                if (phase == Phase.REVEAL) nextAnswer();
            }
            case "newQuestion" -> {
                requireHost(p);
                String own = Room.clean(data.path("text").asString(""), 160);
                newQuestion();
                if (own.isEmpty()) drawCard(c -> { });
                else card = new Card(own, "", true);
            }
            default -> { }
        }
    }

    private void checkComplete() {
        if (phase == Phase.WRITE && room.players.stream().allMatch(p -> answers.containsKey(p.id))) startGuessing();
        else if (phase == Phase.GUESS && guessers().stream().allMatch(p -> guesses.containsKey(p.id))) reveal();
    }

    private void startGuessing() {
        if (answers.size() < 3) throw new UserError("Potrzeba co najmniej 3 odpowiedzi.");
        List<String> order = new ArrayList<>(answers.keySet());
        Collections.shuffle(order);
        queue.addAll(order);
        nextAnswer();
    }

    private void nextAnswer() {
        if (queue.isEmpty()) {
            newQuestion();
            drawCard(c -> { });
            return;
        }
        nextTurn();
        author = queue.poll();
        shown++;
        guesses.clear();
        phase = Phase.GUESS;
    }

    private List<Player> guessers() {
        return room.players.stream().filter(p -> !p.id.equals(author)).toList();
    }

    private void reveal() {
        nextTurn();
        phase = Phase.REVEAL;
        guesses.remove(author);
        List<Player> right = guessers().stream().filter(p -> author.equals(guesses.get(p.id))).toList();
        right.forEach(p -> p.score++);
        Player a = room.find(author);
        if (right.isEmpty() && a != null) a.score += 2;
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        answers.remove(gone.id);
        queue.remove(gone.id);
        guesses.remove(gone.id);
        if (phase == Phase.GUESS) {
            if (gone.id.equals(author)) {
                nextAnswer();
                return;
            }
            guesses.values().removeIf(gone.id::equals);
        }
        if (phase == Phase.WRITE && answers.size() < 3) return;
        checkComplete();
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("phase", phase.name().toLowerCase());
        if (card != null) v.put("question", card.a());
        if (phase == Phase.WRITE) {
            v.put("mine", answers.get(me.id));
            v.put("done", answers.keySet());
            return;
        }
        v.put("answer", answers.getOrDefault(author, ""));
        v.put("number", shown);
        v.put("total", shown + queue.size());
        v.put("authors", answers.keySet().stream().filter(id -> !id.equals(me.id)).sorted().toList());
        v.put("own", me.id.equals(author));
        v.put("myGuess", guesses.get(me.id));
        if (phase == Phase.GUESS) {
            // Bez głosu autora: inaczej licznik by go zdradził.
            v.put("votes", guessers().stream().filter(p -> guesses.containsKey(p.id)).count());
            v.put("needed", guessers().size());
        } else {
            v.put("author", author);
            v.put("authorName", nameOf(author));
            v.put("results", guesses.entrySet().stream().map(e -> Map.of("from", nameOf(e.getKey()),
                    "to", nameOf(e.getValue()), "ok", e.getValue().equals(author))).toList());
        }
    }
}
