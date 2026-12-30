package pl.domowka;

import pl.domowka.ai.CardGenerator;
import pl.domowka.ai.Deck;
import pl.domowka.game.Game;
import pl.domowka.game.GameKind;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Pokój gry. Każde wywołanie z zewnątrz musi trzymać blokadę na obiekcie pokoju (synchronized),
 * dzięki temu gry nie martwią się o współbieżność.
 */
public class Room {
    static final int MAX_PLAYERS = 20;
    static final long HOST_ABSENCE_MS = 20_000;

    public final String code;
    public final List<Player> players = new ArrayList<>();
    public boolean impostorKnows = true;

    private final CardGenerator generator;
    private final ScheduledExecutorService scheduler;
    private final Consumer<Room> broadcaster;
    private final BiConsumer<Player, Map<String, ?>> sender;
    private final Map<GameKind, Deck> decks = new EnumMap<>(GameKind.class);

    private String hostId;
    private Game game;
    private String theme = "";
    private String notice;
    private int noticeId;
    long lastActive = System.currentTimeMillis();

    Room(String code, CardGenerator generator, ScheduledExecutorService scheduler, Consumer<Room> broadcaster,
         BiConsumer<Player, Map<String, ?>> sender) {
        this.code = code;
        this.generator = generator;
        this.scheduler = scheduler;
        this.broadcaster = broadcaster;
        this.sender = sender;
    }

    // --- gracze ---

    void add(Player p) {
        if (players.size() >= MAX_PLAYERS) throw new UserError("Pokój jest pełny.");
        if (players.stream().anyMatch(o -> o.name.equalsIgnoreCase(p.name)))
            throw new UserError("Ktoś w pokoju ma już to imię. Wpisz inne.");
        players.add(p);
        if (hostId == null) hostId = p.id;
    }

    void remove(Player p) {
        Player successor = nextAfter(p);
        if (!players.remove(p)) return;
        if (players.isEmpty()) {
            game = null;
            return;
        }
        if (p.id.equals(hostId))
            hostId = players.stream().filter(Player::online).findFirst().orElse(players.get(0)).id;
        if (game == null) return;
        if (players.size() < game.kind().minPlayers) {
            game = null;
            notify("Zostało za mało osób, wracamy do poczekalni.");
        } else {
            game.onLeave(p, successor);
        }
    }

    public Player nextAfter(Player p) {
        return players.get((players.indexOf(p) + 1) % players.size());
    }

    public Player find(String id) {
        return players.stream().filter(p -> p.id.equals(id)).findFirst().orElse(null);
    }

    public boolean isHost(Player p) {
        return p.id.equals(hostId);
    }

    private boolean hostAbsent() {
        Player h = find(hostId);
        return h == null || !h.online() && System.currentTimeMillis() - h.lastSeen >= HOST_ABSENCE_MS;
    }

    // --- akcje ---

    /** Zwraca gracza usuniętego z pokoju albo null. */
    Player act(Player p, String action, JsonNode data) {
        lastActive = System.currentTimeMillis();
        switch (action) {
            case "leave" -> {
                remove(p);
                return p;
            }
            case "claimHost" -> {
                if (hostAbsent()) {
                    hostId = p.id;
                    notify(p.name + " prowadzi teraz grę.");
                }
            }
            case "start", "endGame", "kick", "options", "resetScores" -> {
                if (!isHost(p)) throw new UserError("To może zrobić tylko osoba prowadząca.");
                return hostAct(action, data);
            }
            default -> {
                if (game != null) game.handle(p, action, data);
            }
        }
        return null;
    }

    private Player hostAct(String action, JsonNode data) {
        switch (action) {
            case "start" -> {
                if (game != null) return null;
                GameKind kind = GameKind.of(data.path("game").asString(""));
                if (players.size() < kind.minPlayers)
                    throw new UserError("Do tej gry potrzeba co najmniej " + kind.minPlayers + " osób.");
                game = kind.create(this);
                game.start();
            }
            case "endGame" -> game = null;
            case "resetScores" -> players.forEach(o -> o.score = 0);
            case "options" -> {
                if (data.has("impostorKnows")) impostorKnows = data.path("impostorKnows").asBoolean(true);
                if (data.has("theme")) {
                    String t = clean(data.path("theme").asString(""), 200);
                    if (!t.equals(theme)) {
                        theme = t;
                        decks.values().forEach(d -> d.changeTheme(t));
                    }
                }
            }
            case "kick" -> {
                Player target = find(data.path("id").asString(""));
                if (target != null && !isHost(target)) {
                    remove(target);
                    return target;
                }
            }
            default -> throw new IllegalArgumentException(action);
        }
        return null;
    }

    // --- usługi dla gier ---

    public Deck deck(GameKind kind) {
        return decks.computeIfAbsent(kind, k -> new Deck(k, generator, this, theme));
    }

    /** Wykona zadanie, o ile nadal trwa ta sama gra i ta sama tura. */
    public void later(long ms, Game g, Runnable task) {
        int turn = g.turn();
        scheduler.schedule(() -> locked(() -> {
            if (game == g && g.turn() == turn) task.run();
        }), ms, TimeUnit.MILLISECONDS);
    }

    /** Wejście do pokoju z innego wątku: blokada, zadanie, rozesłanie stanu. */
    public void locked(Runnable task) {
        synchronized (this) {
            task.run();
            broadcaster.accept(this);
        }
    }

    boolean quiet(String action) {
        return game != null && game.quiet(action);
    }

    /** Osobna wiadomość do jednego gracza, poza zwykłym stanem. */
    public void sendTo(Player p, Map<String, ?> message) {
        sender.accept(p, message);
    }

    public boolean isCurrent(Game g) {
        return game == g;
    }

    public void notify(String text) {
        notice = text;
        noticeId++;
    }

    public static String clean(String s, int max) {
        String t = s.strip().replaceAll("\\s+", " ");
        return t.length() > max ? t.substring(0, max) : t;
    }

    // --- stan widziany przez gracza ---

    Map<String, Object> view(Player me) {
        Map<String, Object> v = new HashMap<>();
        v.put("t", "state");
        v.put("code", code);
        v.put("me", me.id);
        v.put("host", hostId);
        v.put("canClaimHost", !isHost(me) && hostAbsent());
        v.put("players", players.stream()
                .map(p -> Map.of("id", p.id, "name", p.name, "score", p.score, "online", p.online())).toList());
        v.put("theme", theme);
        v.put("impostorKnows", impostorKnows);
        v.put("aiEnabled", generator.enabled());
        v.put("notice", notice);
        v.put("noticeId", noticeId);
        if (game != null) {
            v.put("game", game.kind().id);
            v.put("g", game.fullView(me));
        }
        return v;
    }
}
