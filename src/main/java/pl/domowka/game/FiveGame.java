package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import pl.domowka.UserError;
import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** 5 sekund: jedna osoba czyta kategorię, druga w 5 sekund wymienia 3 rzeczy, reszta ocenia. */
class FiveGame extends Game {
    private static final long TIME_MS = 5_000;

    private enum Phase { READ, COUNT, JUDGE }

    private Phase phase;
    private Player active;
    private Player reader;
    private long endsAt;
    private final Map<String, Boolean> votes = new HashMap<>();
    private Map<String, Object> last;

    FiveGame(Room room) {
        super(room, GameKind.FIVE);
    }

    @Override
    public void start() {
        newTurn(room.players.get(ThreadLocalRandom.current().nextInt(room.players.size())));
    }

    private void newTurn(Player p) {
        active = p;
        reader = room.nextAfter(p);
        newCategory();
    }

    private void newCategory() {
        nextTurn();
        phase = Phase.READ;
        votes.clear();
        drawCard(c -> { });
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        switch (action) {
            case "swap" -> {
                if (p == reader && phase == Phase.READ && card != null) newCategory();
            }
            case "go" -> {
                if (p != reader) requireHost(p);
                if (phase != Phase.READ || card == null) return;
                nextTurn();
                phase = Phase.COUNT;
                endsAt = System.currentTimeMillis() + TIME_MS;
                room.later(TIME_MS, this, () -> {
                    nextTurn();
                    phase = Phase.JUDGE;
                });
            }
            case "judge" -> {
                if (phase != Phase.JUDGE || p == active) return;
                votes.put(p.id, data.path("ok").asBoolean(false));
                checkComplete();
            }
            case "closeVote" -> {
                requireHost(p);
                if (phase != Phase.JUDGE) return;
                if (votes.isEmpty()) throw new UserError("Nikt jeszcze nie zagłosował.");
                resolve();
            }
            case "skip" -> {
                requireHost(p);
                last = null;
                newTurn(room.nextAfter(active));
            }
            default -> { }
        }
    }

    private void checkComplete() {
        if (phase == Phase.JUDGE && room.players.stream().allMatch(p -> p == active || votes.containsKey(p.id))) resolve();
    }

    /** Remis na korzyść gracza. */
    private void resolve() {
        long yes = votes.values().stream().filter(b -> b).count();
        boolean ok = yes * 2 >= votes.size();
        if (ok) active.score++;
        last = Map.of("name", active.name, "category", card.a(), "ok", ok, "yes", yes, "no", votes.size() - yes);
        newTurn(room.nextAfter(active));
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        votes.remove(gone.id);
        if (gone == active) newTurn(successor);
        else if (gone == reader && phase == Phase.READ) reader = room.nextAfter(active);
        else checkComplete();
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("phase", phase.name().toLowerCase());
        v.put("active", active.id);
        v.put("reader", reader.id);
        v.put("last", last);
        if (card != null && (phase != Phase.READ || me == reader)) v.put("category", card.a());
        if (phase == Phase.COUNT) v.put("msLeft", Math.max(0, endsAt - System.currentTimeMillis()));
        if (phase == Phase.JUDGE) {
            v.put("myVote", votes.get(me.id));
            v.put("votes", votes.size());
            v.put("needed", room.players.size() - 1);
        }
    }
}
