package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Tykająca bomba: mówisz rzecz z kategorii i podajesz bombę dalej. U kogo wybuchnie, ten nie dostaje punktu. */
class BombGame extends Game {
    private enum Phase { READY, TICK, BOOM }

    private final long minMs = Long.getLong("bomba.min", 20_000);
    private final long maxMs = Long.getLong("bomba.max", 60_000);
    private Phase phase;
    /** Kto trzyma bombę; po wybuchu przegrany, który zaczyna następną rundę. */
    private Player holder;
    private long litAt;

    BombGame(Room room) {
        super(room, GameKind.BOMB);
    }

    @Override
    public void start() {
        holder = room.players.get(ThreadLocalRandom.current().nextInt(room.players.size()));
        newRound();
    }

    private void newRound() {
        nextTurn();
        phase = Phase.READY;
        drawCard(c -> { });
    }

    @Override
    protected void act(Player p, String action, JsonNode data) {
        switch (action) {
            case "swap" -> {
                if (p == holder && phase == Phase.READY && card != null) newRound();
            }
            case "go" -> {
                if (p != holder || phase != Phase.READY || card == null) return;
                nextTurn();
                phase = Phase.TICK;
                litAt = System.currentTimeMillis();
                room.later(ThreadLocalRandom.current().nextLong(minMs, maxMs + 1), this, this::explode);
            }
            case "pass" -> {
                // Pole from chroni przed podwójnym dotknięciem, które oddałoby bombę także za następną osobę.
                if (phase != Phase.TICK || !data.path("from").asString("").equals(holder.id)) return;
                if (p != holder) requireHost(p);
                holder = room.nextAfter(holder);
            }
            case "next" -> {
                if (p != holder) requireHost(p);
                if (phase == Phase.BOOM) newRound();
            }
            case "skip" -> {
                requireHost(p);
                if (phase != Phase.READY) return;
                holder = room.nextAfter(holder);
                newRound();
            }
            default -> { }
        }
    }

    private void explode() {
        nextTurn();
        phase = Phase.BOOM;
        for (Player p : room.players) if (p != holder) p.score++;
    }

    @Override
    public void onLeave(Player gone, Player successor) {
        if (gone == holder) holder = successor;
    }

    @Override
    protected void view(Player me, Map<String, Object> v) {
        v.put("phase", phase.name().toLowerCase());
        v.put("holder", holder.id);
        if (card != null && (phase != Phase.READY || me == holder)) v.put("category", card.a());
        // Telefon dostaje tylko czas, który minął. Ile zostało, wie wyłącznie serwer.
        if (phase == Phase.TICK) {
            v.put("elapsedMs", System.currentTimeMillis() - litAt);
            v.put("nextUp", room.nextAfter(holder).id);
        }
    }
}
