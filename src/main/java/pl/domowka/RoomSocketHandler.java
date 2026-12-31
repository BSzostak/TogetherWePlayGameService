package pl.domowka;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import pl.domowka.ai.CardGenerator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Łączy telefony z pokojami: zakładanie, dołączanie, powrót po zerwaniu połączenia i rozsyłanie stanu. */
@Component
class RoomSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(RoomSocketHandler.class);
    /** Bez liter i cyfr, które łatwo pomylić. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPRSTUWXYZ";
    private static final int MAX_ROOMS = 500;
    private static final long SILENCE_MS = 45_000;
    /** Tyle pokój czeka na graczy, gdy nikt nie jest połączony. */
    private static final long ROOM_TTL_MS = TimeUnit.HOURS.toMillis(4);

    /** Tak stary zapis z telefonu już nie odtworzy pokoju. */
    private static final long SAVE_TTL_MS = TimeUnit.HOURS.toMillis(12);

    private record Seat(Room room, Player player) {}

    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<String, Seat> seats = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
    private final HttpClient http = HttpClient.newHttpClient();
    private final SecureRandom random = new SecureRandom();
    private final JsonMapper json;
    private final CardGenerator generator;
    private final SaveSeal seal;

    RoomSocketHandler(JsonMapper json, CardGenerator generator, SaveSeal seal, @Value("${app.keep-alive-url}") String keepAliveUrl) {
        this.json = json;
        this.generator = generator;
        this.seal = seal;
        scheduler.scheduleWithFixedDelay(this::sweep, 5, 5, TimeUnit.SECONDS);
        if (!keepAliveUrl.isBlank())
            scheduler.scheduleWithFixedDelay(() -> keepAwake(keepAliveUrl), 8, 8, TimeUnit.MINUTES);
    }

    /**
     * Darmowy hosting usypia program po 15 minutach bez ruchu, a z nim pokoje. Dopóki jakiś pokój czeka na graczy
     * (najwyżej ROOM_TTL_MS), program odwiedza sam siebie pod publicznym adresem.
     */
    private void keepAwake(String url) {
        if (rooms.isEmpty()) return;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/api/health")).timeout(Duration.ofSeconds(20)).build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .whenComplete((r, e) -> {
                    if (e != null) log.warn("Nie udało się podtrzymać działania: {}", e.toString());
                });
    }

    @PreDestroy
    void stop() {
        scheduler.shutdownNow();
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        JsonNode m;
        try {
            m = json.readTree(message.getPayload());
        } catch (RuntimeException e) {
            return;
        }
        try {
            switch (m.path("t").asString("")) {
                case "ping" -> ping(session);
                case "create" -> enter(session, newRoom(), m);
                case "join" -> enter(session, room(m), m);
                case "resume" -> resume(session, m);
                case "act" -> act(session, m);
                default -> { }
            }
        } catch (UserError e) {
            send(session, Map.of("t", "error", "msg", e.getMessage()));
        } catch (RuntimeException e) {
            log.error("Błąd obsługi wiadomości", e);
            send(session, Map.of("t", "error", "msg", "Coś poszło nie tak. Spróbuj jeszcze raz."));
        }
    }

    private synchronized Room newRoom() {
        if (rooms.size() >= MAX_ROOMS) throw new UserError("Serwer ma już komplet pokojów. Spróbuj później.");
        String code;
        do {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            code = sb.toString();
        } while (rooms.containsKey(code));
        Room r = room(code);
        rooms.put(code, r);
        return r;
    }

    private Room room(String code) {
        return new Room(code, generator, scheduler, this::broadcast, (p, m) -> {
            if (p.session != null) send(p.session, m);
        });
    }

    /** Pokój z zapisu na telefonie, gdy serwer go nie pamięta, bo zasnął albo wystartował od nowa. */
    private synchronized Room restored(RoomSave save) {
        Room known = rooms.get(save.code());
        if (known != null) return known;
        if (rooms.size() >= MAX_ROOMS) throw new UserError("Serwer ma już komplet pokojów. Spróbuj później.");
        Room r = room(save.code());
        r.restore(save);
        rooms.put(save.code(), r);
        log.info("Pokój wrócił z zapisu na telefonie, graczy: {}", save.players().size());
        return r;
    }

    /** Zapis pasujący do tego miejsca w pokoju albo null. */
    private RoomSave save(JsonNode m, String code, String token) {
        String text = m.path("save").asString("");
        RoomSave s = text.isEmpty() ? null : seal.open(text);
        return s != null && s.code().equals(code) && System.currentTimeMillis() - s.at() < SAVE_TTL_MS
                && s.players().stream().anyMatch(p -> p.token().equals(token)) ? s : null;
    }

    /** Test: serwer traci pamięć, jak po restarcie. */
    void forgetEverything() {
        seats.values().forEach(s -> close(s.player.session));
        seats.clear();
        rooms.clear();
    }

    private Room room(JsonNode m) {
        Room r = rooms.get(m.path("code").asString("").strip().toUpperCase());
        if (r == null) throw new UserError("Nie ma pokoju o takim kodzie.");
        return r;
    }

    private void enter(WebSocketSession session, Room room, JsonNode m) {
        if (seats.containsKey(session.getId())) return;
        String name = Room.clean(m.path("name").asString(""), 16);
        if (name.isEmpty()) {
            if (room.players.isEmpty()) rooms.remove(room.code);
            throw new UserError("Wpisz swoje imię.");
        }
        synchronized (room) {
            Player p = new Player(UUID.randomUUID().toString().substring(0, 8), UUID.randomUUID().toString(), name);
            room.add(p);
            sit(session, room, p);
        }
    }

    private void resume(WebSocketSession session, JsonNode m) {
        String token = m.path("token").asString(""), code = m.path("code").asString("");
        RoomSave save = save(m, code, token);
        Room room = rooms.get(code);
        if (room == null && save != null) room = restored(save);
        if (room != null) {
            synchronized (room) {
                if (save != null) room.catchUp(save);
                for (Player p : room.players) {
                    if (p.token.equals(token)) {
                        sit(session, room, p);
                        return;
                    }
                }
            }
        }
        send(session, Map.of("t", "gone", "msg", "Tego pokoju już nie ma albo nie jesteś w nim graczem."));
    }

    private void sit(WebSocketSession session, Room room, Player p) {
        WebSocketSession old = p.session;
        if (old != null && !old.getId().equals(session.getId())) {
            seats.remove(old.getId());
            send(old, Map.of("t", "replaced"));
            close(old);
        }
        p.session = new ConcurrentWebSocketSessionDecorator(session, 5_000, 512 * 1024);
        p.lastSeen = System.currentTimeMillis();
        room.lastActive = p.lastSeen;
        seats.put(session.getId(), new Seat(room, p));
        send(p.session, Map.of("t", "joined", "code", room.code, "token", p.token));
        if (room.sealedSave != null) send(p.session, Map.of("t", "save", "save", room.sealedSave));
        broadcast(room);
    }

    private void act(WebSocketSession session, JsonNode m) {
        Seat seat = seats.get(session.getId());
        if (seat == null) return;
        synchronized (seat.room) {
            if (!seat.room.players.contains(seat.player)) return;
            seat.player.lastSeen = System.currentTimeMillis();
            String action = m.path("a").asString("");
            Player removed = seat.room.act(seat.player, action, m);
            if (seat.room.quiet(action)) return;
            if (removed != null && removed.session != null) {
                WebSocketSession s = removed.session;
                removed.session = null;
                seats.remove(s.getId());
                send(s, Map.of("t", "gone", "msg", removed == seat.player ? "" : "Osoba prowadząca usunęła Cię z pokoju."));
            }
            if (seat.room.players.isEmpty()) rooms.remove(seat.room.code);
            broadcast(seat.room);
        }
    }

    private void ping(WebSocketSession session) {
        Seat seat = seats.get(session.getId());
        if (seat != null) seat.player.lastSeen = System.currentTimeMillis();
        send(session, Map.of("t", "pong"));
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Seat seat = seats.remove(session.getId());
        if (seat != null) disconnect(seat, session.getId());
    }

    private void disconnect(Seat seat, String sessionId) {
        synchronized (seat.room) {
            Player p = seat.player;
            if (p.session == null || !p.session.getId().equals(sessionId)) return;
            p.session = null;
            p.lastSeen = System.currentTimeMillis();
            seat.room.lastActive = p.lastSeen;
            broadcast(seat.room);
            // Po tym czasie inni zobaczą przycisk przejęcia prowadzenia.
            if (seat.room.isHost(p))
                scheduler.schedule(() -> seat.room.locked(() -> { }), Room.HOST_ABSENCE_MS + 200, TimeUnit.MILLISECONDS);
        }
    }

    /** Zablokowany telefon często nie zamyka połączenia, więc ciszę traktujemy jak rozłączenie. */
    private void sweep() {
        try {
            long now = System.currentTimeMillis();
            seats.forEach((id, seat) -> {
                if (now - seat.player.lastSeen > SILENCE_MS && seats.remove(id, seat)) {
                    WebSocketSession s = seat.player.session;
                    disconnect(seat, id);
                    if (s != null) close(s);
                }
            });
            rooms.values().removeIf(r -> now - r.lastActive > ROOM_TTL_MS && r.players.stream().noneMatch(Player::online));
        } catch (RuntimeException e) {
            log.error("Błąd sprzątania", e);
        }
    }

    private void broadcast(Room room) {
        RoomSave changed = room.changedSave();
        if (changed != null) {
            room.sealedSave = seal.seal(changed);
            for (Player p : room.players) if (p.session != null) send(p.session, Map.of("t", "save", "save", room.sealedSave));
        }
        for (Player p : room.players) if (p.session != null) send(p.session, room.view(p));
    }

    private void send(WebSocketSession s, Map<String, ?> payload) {
        try {
            if (s.isOpen()) s.sendMessage(new TextMessage(json.writeValueAsString(payload)));
        } catch (Exception e) {
            log.debug("Nie udało się wysłać wiadomości", e);
        }
    }

    private static void close(WebSocketSession s) {
        try {
            s.close();
        } catch (Exception ignored) {
            // i tak już zerwane
        }
    }
}
