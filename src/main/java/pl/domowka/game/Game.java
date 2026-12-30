package pl.domowka.game;

import pl.domowka.Player;
import pl.domowka.Room;
import pl.domowka.UserError;
import pl.domowka.ai.Card;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.function.Consumer;

/** Wspólna baza gier. Wszystko dzieje się pod blokadą pokoju, a po każdej akcji pokój rozsyła graczom stan. */
public abstract class Game {
    protected final Room room;
    private final GameKind kind;
    /** Rośnie przy każdej zmianie etapu. Akcje wysłane dla starego etapu (podwójne kliknięcie, spóźnienie) przepadają. */
    private int turn;
    /** Obecna karta albo null, gdy AI jeszcze ją wymyśla. */
    protected Card card;

    protected Game(Room room, GameKind kind) {
        this.room = room;
        this.kind = kind;
    }

    public abstract void start();

    protected abstract void act(Player p, String action, JsonNode data);

    /** Dopisuje do stanu to, co ten gracz może wiedzieć. */
    protected abstract void view(Player me, Map<String, Object> v);

    /** Gracz wyszedł z pokoju; successor to następna osoba w kolejce. */
    public abstract void onLeave(Player gone, Player successor);

    public GameKind kind() {
        return kind;
    }

    public int turn() {
        return turn;
    }

    public void handle(Player p, String action, JsonNode data) {
        if (data.path("turn").asInt(-1) == turn) act(p, action, data);
    }

    public Map<String, Object> fullView(Player me) {
        Map<String, Object> v = new java.util.HashMap<>();
        v.put("turn", turn);
        v.put("loading", card == null);
        v.put("fromAi", card != null && card.fromAi());
        view(me, v);
        return v;
    }

    protected void nextTurn() {
        turn++;
    }

    protected void drawCard(Consumer<Card> then) {
        card = null;
        int drawnIn = turn;
        room.deck(kind).draw(c -> {
            if (!room.isCurrent(this) || turn != drawnIn) return;
            card = c;
            then.accept(c);
        });
    }

    /** Zwraca true dla akcji, po których nie trzeba rozsyłać całego stanu (np. kolejny kawałek kreski). */
    public boolean quiet(String action) {
        return false;
    }

    protected void requireHost(Player p) {
        if (!room.isHost(p)) throw new UserError("To może zrobić tylko osoba prowadząca.");
    }

    protected String nameOf(String id) {
        Player p = room.find(id);
        return p == null ? "?" : p.name;
    }
}
