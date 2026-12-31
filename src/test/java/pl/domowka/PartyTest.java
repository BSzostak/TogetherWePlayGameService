package pl.domowka;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** Cała rozgrywka przez prawdziwe WebSockety, z podstawionym modelem AI. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PartyTest {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final List<String> PROMPTS = new CopyOnWriteArrayList<>();
    static final AtomicInteger SERIAL = new AtomicInteger();

    @org.springframework.beans.factory.annotation.Autowired
    RoomSocketHandler handler;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void fakeAi(DynamicPropertyRegistry registry) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", ex -> {
            PROMPTS.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            List<Map<String, Object>> cards = new ArrayList<>();
            boolean scale = PROMPTS.get(PROMPTS.size() - 1).contains("„Mniej więcej”");
            for (int i = 0; i < (scale ? 4 : 20); i++) {
                int n = SERIAL.incrementAndGet();
                if (scale) cards.add(Map.of("a", "cecha", "b", "kg", "obiekty", List.of(
                        Map.of("n", "x" + n, "w", 1), Map.of("n", "y" + n, "w", 10), Map.of("n", "za blisko" + n, "w", 10.2),
                        Map.of("n", "z" + n, "w", 0.5), Map.of("n", "v" + n, "w", 700))));
                else cards.add(Map.of("a", i == 0 && PROMPTS.get(PROMPTS.size() - 1).contains("Kto to napisał") ? "Co dostałeś " + n : "ai-słowo-" + n, "b", "ai-inne-" + n));
            }
            String content = JSON.writeValueAsString(Map.of("karty", cards));
            // Serie „Mniej więcej” dostawca odrzuca za format: program ma ponowić prośbę bez trybu JSON.
            if (scale && PROMPTS.get(PROMPTS.size() - 1).contains("response_format")) {
                ex.sendResponseHeaders(400, -1);
                ex.close();
                return;
            }
            byte[] body = JSON.writeValueAsBytes(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        registry.add("ai.url", () -> "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        registry.add("ai.key", () -> "test");
    }

    class Phone implements WebSocket.Listener {
        final WebSocket ws;
        final StringBuilder buffer = new StringBuilder();
        JsonNode state, seat, error, gone, save;
        final List<JsonNode> drawn = new ArrayList<>();

        Phone() {
            ws = HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/ws"), this).join();
        }

        @Override
        public CompletionStage<?> onText(WebSocket w, CharSequence data, boolean lastPart) {
            buffer.append(data);
            if (lastPart) {
                JsonNode m = JSON.readTree(buffer.toString());
                buffer.setLength(0);
                synchronized (this) {
                    switch (m.path("t").asString("")) {
                        case "state" -> state = m;
                        case "joined" -> seat = m;
                        case "save" -> save = m;
                        case "error" -> error = m;
                        case "gone" -> gone = m;
                        case "draw" -> drawn.add(m);
                        default -> { }
                    }
                    notifyAll();
                }
            }
            w.request(1);
            return null;
        }

        synchronized void await(Predicate<Phone> p) {
            long end = System.currentTimeMillis() + 8000;
            while (!p.test(this)) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) throw new AssertionError("Nie doczekano się stanu. Ostatni: " + state);
                try {
                    wait(left);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }

        void send(Map<String, ?> m) {
            ws.sendText(JSON.writeValueAsString(m), true).join();
        }

        void act(String action, Object... kv) {
            Map<String, Object> m = new HashMap<>(Map.of("t", "act", "a", action));
            if (state.has("g")) m.put("turn", g().path("turn").asInt());
            for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
            send(m);
        }

        synchronized JsonNode g() {
            return state.path("g");
        }

        String id() {
            return state.path("me").asString("");
        }

        int score() {
            for (JsonNode p : state.path("players")) if (p.path("id").asString("").equals(id())) return p.path("score").asInt();
            throw new AssertionError();
        }
    }

    /** Czeka, aż wszyscy zobaczą ten sam etap gry z gotową kartą. */
    void settle(List<Phone> all, Predicate<JsonNode> p) {
        for (Phone ph : all) ph.await(x -> x.state.has("g") && !x.g().path("loading").asBoolean() && p.test(x.g()));
    }

    List<Phone> party(int n) {
        List<Phone> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Phone p = new Phone();
            if (i == 0) p.send(Map.of("t", "create", "name", "G0"));
            else p.send(Map.of("t", "join", "code", all.get(0).seat.path("code").asString(""), "name", "G" + i));
            p.await(x -> x.state != null && x.seat != null);
            all.add(p);
        }
        for (Phone p : all) p.await(x -> x.state.path("players").size() == n);
        return all;
    }

    Phone by(List<Phone> all, String id) {
        return all.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void guessGame() {
        List<Phone> all = party(3);
        all.get(1).act("start", "game", "guess");
        all.get(1).await(p -> p.error != null);

        all.get(0).act("options", "theme", "lata 90.");
        all.get(0).act("start", "game", "guess");
        settle(all, g -> true);
        assertThat(PROMPTS).anyMatch(p -> p.contains("lata 90."));
        Phone teller = by(all, all.get(0).g().path("teller").asString(""));
        List<Phone> rest = all.stream().filter(p -> p != teller).toList();
        String word = teller.g().path("word").asString("");
        assertThat(word).startsWith("ai-słowo-");
        rest.forEach(p -> assertThat(p.state.toString()).doesNotContain(word));

        rest.get(0).act("answer", "text", word.toUpperCase());
        teller.await(p -> p.g().path("answers").size() == 1);
        JsonNode answer = teller.g().path("answers").path(0);
        assertThat(answer.path("close").asBoolean()).isTrue();
        rest.get(1).act("award", "id", answer.path("id").asInt());
        int turn = teller.g().path("turn").asInt();
        teller.act("award", "id", answer.path("id").asInt());
        teller.act("award", "id", answer.path("id").asInt(), "turn", turn);
        settle(all, g -> g.path("turn").asInt() > turn);
        assertThat(rest.get(0).score()).isEqualTo(1);
        assertThat(rest.get(1).score()).isZero();
        int next = (all.indexOf(teller) + 1) % 3;
        assertThat(teller.g().path("teller").asString("")).isEqualTo(all.get(next).id());

        // Odpowiedź na głos: zaznacza ją tylko osoba z hasłem i nie może wskazać siebie.
        Phone second = all.get(next);
        int before = teller.score(), secondTurn = second.g().path("turn").asInt();
        teller.act("awardPlayer", "id", teller.id());
        second.act("awardPlayer", "id", second.id());
        second.act("awardPlayer", "id", teller.id());
        settle(all, g -> g.path("turn").asInt() > secondTurn);
        assertThat(teller.score()).isEqualTo(before + 1);
        assertThat(second.g().path("last").path("winner").asString("")).isNotEmpty();
        next = (next + 1) % 3;
        Phone leaver = all.get(next), after = all.get((next + 1) % 3);

        // Opowiadający wychodzi: kolej przechodzi dalej.
        leaver.act("leave");
        leaver.await(p -> p.gone != null);
        List<Phone> left = all.stream().filter(p -> p != leaver).toList();
        settle(left, g -> g.path("teller").asString("").equals(after.id()));
    }

    @Test
    void impostorGame() {
        List<Phone> all = party(4);
        all.get(0).act("start", "game", "impostor");
        settle(all, g -> true);
        Phone impostor = all.stream().filter(p -> p.g().path("impostor").asBoolean()).findFirst().orElseThrow();
        List<Phone> crew = all.stream().filter(p -> p != impostor).toList();
        assertThat(crew.stream().map(p -> p.g().path("word").asString("")).distinct()).hasSize(1);
        assertThat(impostor.g().path("word").asString("")).isNotEqualTo(crew.get(0).g().path("word").asString(""));

        // Runda 1: pomyłka, gra toczy się dalej, a punkty nie zdradzają impostora.
        for (Phone p : all) p.act("vote", "id", p == crew.get(0) ? crew.get(1).id() : crew.get(0).id());
        settle(all, g -> g.path("round").asInt() == 2);
        assertThat(impostor.score()).isZero();
        assertThat(crew.get(0).g().path("lastVote").path("accused").asString("")).startsWith("G");

        // Runda 2: złapany.
        for (Phone p : all) p.act("vote", "id", p == impostor ? crew.get(0).id() : impostor.id());
        settle(all, g -> g.path("revealed").asBoolean());
        assertThat(impostor.g().path("caught").asBoolean()).isTrue();
        assertThat(impostor.score()).isEqualTo(1);
        crew.forEach(p -> assertThat(p.score()).isEqualTo(1));
        all.get(0).act("next");
        settle(all, g -> !g.path("revealed").asBoolean() && g.path("round").asInt() == 1);
    }

    @Test
    void authorGame() {
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "author");
        settle(all, g -> g.path("phase").asString("").equals("write"));
        // Pytania z formami zdradzającymi płeć odpadają.
        assertThat(all.get(0).g().path("question").asString("")).startsWith("ai-słowo-");
        for (Phone p : all) p.act("write", "text", "odpowiedź " + p.id());
        for (int n = 1; n <= 3; n++) {
            int number = n;
            settle(all, g -> g.path("phase").asString("").equals("guess") && g.path("number").asInt() == number);
            String author = all.get(0).g().path("answer").asString("").replace("odpowiedź ", "");
            for (Phone p : all) {
                assertThat(p.g().has("author")).isFalse();
                assertThat(p.g().path("own").asBoolean()).isEqualTo(p.id().equals(author));
                if (p.id().equals(author)) continue;
                // Przy pierwszej odpowiedzi wszyscy zgadują, potem nikt.
                String wrong = all.stream().map(Phone::id).filter(i -> !i.equals(author) && !i.equals(p.id())).findFirst().orElseThrow();
                p.act("guess", "id", number == 1 ? author : wrong);
            }
            settle(all, g -> g.path("phase").asString("").equals("reveal"));
            assertThat(all.get(0).g().path("author").asString("")).isEqualTo(author);
            all.get(0).act("next");
        }
        settle(all, g -> g.path("phase").asString("").equals("write"));
        assertThat(all.stream().mapToInt(Phone::score).sum()).isEqualTo(2 + 2 * 2);
    }

    @Test
    void fiveSeconds() {
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "five");
        settle(all, g -> g.path("phase").asString("").equals("read"));
        Phone active = by(all, all.get(0).g().path("active").asString(""));
        Phone reader = by(all, all.get(0).g().path("reader").asString(""));
        assertThat(active.g().has("category")).isFalse();
        assertThat(reader.g().has("category")).isTrue();
        reader.act("go");
        settle(all, g -> g.path("phase").asString("").equals("count"));
        long started = System.currentTimeMillis();
        settle(all, g -> g.path("phase").asString("").equals("judge"));
        assertThat(System.currentTimeMillis() - started).isBetween(4500L, 6000L);
        active.act("judge", "ok", true);
        for (Phone p : all) if (p != active) p.act("judge", "ok", true);
        settle(all, g -> g.path("phase").asString("").equals("read"));
        assertThat(active.score()).isEqualTo(1);
        assertThat(all.get(0).g().path("active").asString("")).isEqualTo(reader.id());
    }

    @Test
    void drawingGame() {
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "draw");
        settle(all, g -> g.path("phase").asString("").equals("ready"));
        Phone drawer = by(all, all.get(0).g().path("drawer").asString(""));
        List<Phone> rest = all.stream().filter(p -> p != drawer).toList();
        String word = drawer.g().path("word").asString("");
        drawer.act("go");
        settle(all, g -> g.path("phase").asString("").equals("draw"));
        rest.forEach(p -> assertThat(p.g().has("word")).isFalse());

        drawer.act("draw", "n", true, "c", 1, "w", 10, "p", List.of(1, 2, 5000, -4));
        drawer.act("draw", "n", false, "p", List.of(7, 8));
        rest.get(1).act("draw", "n", true, "p", List.of(1, 1));
        rest.get(0).await(p -> p.drawn.size() == 2);
        assertThat(rest.get(0).drawn.get(0).path("p").toString()).isEqualTo("[1,2,1000,0]");
        rest.get(0).act("sync");
        rest.get(0).await(p -> p.drawn.size() == 3);
        assertThat(rest.get(0).drawn.get(2).path("strokes").toString()).contains("[1,2,1000,0,7,8]");
        assertThat(rest.get(0).drawn.get(2).path("rev").asInt()).isEqualTo(2);

        rest.get(0).act("answer", "text", "coś innego");
        rest.get(1).await(p -> p.g().path("answers").size() == 1);
        rest.get(1).act("answer", "text", word.toUpperCase());
        settle(all, g -> g.path("phase").asString("").equals("ready"));
        assertThat(rest.get(1).score()).isEqualTo(1);
        assertThat(drawer.score()).isEqualTo(1);
        assertThat(rest.get(0).score()).isZero();

        // Druga tura: odpowiedź na głos.
        Phone next = by(all, all.get(0).g().path("drawer").asString(""));
        Phone loud = all.stream().filter(p -> p != next).findFirst().orElseThrow();
        next.act("go");
        settle(all, g -> g.path("phase").asString("").equals("draw"));
        int loudBefore = loud.score(), nextBefore = next.score();
        next.act("awardPlayer", "id", loud.id());
        settle(all, g -> g.path("phase").asString("").equals("ready"));
        assertThat(loud.score()).isEqualTo(loudBefore + 1);
        assertThat(next.score()).isEqualTo(nextBefore + 1);
    }

    @Test
    void bombGame() {
        System.setProperty("bomba.min", "1500");
        System.setProperty("bomba.max", "1600");
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "bomb");
        settle(all, g -> g.path("phase").asString("").equals("ready"));
        Phone first = by(all, all.get(0).g().path("holder").asString(""));
        Phone second = all.get((all.indexOf(first) + 1) % 3);
        assertThat(second.g().has("category")).isFalse();
        first.act("go");
        settle(all, g -> g.path("phase").asString("").equals("tick"));
        assertThat(first.state.toString()).doesNotContain("1500").doesNotContain("msLeft");
        // Podwójne dotknięcie podaje bombę tylko raz.
        first.act("pass", "from", first.id());
        first.act("pass", "from", first.id());
        settle(all, g -> g.path("holder").asString("").equals(second.id()));
        settle(all, g -> g.path("phase").asString("").equals("boom"));
        assertThat(all.get(0).g().path("holder").asString("")).isEqualTo(second.id());
        assertThat(second.score()).isZero();
        for (Phone p : all) if (p != second) assertThat(p.score()).isEqualTo(1);
        second.act("next");
        settle(all, g -> g.path("phase").asString("").equals("ready"));
        assertThat(all.get(0).g().path("holder").asString("")).isEqualTo(second.id());
    }

    @Test
    void scaleGame() {
        List<Phone> all = party(2);
        Phone host = all.get(0), guest = all.get(1);
        host.act("start", "game", "scale");
        settle(all, g -> g.path("phase").asString("").equals("place"));
        assertThat(host.g().path("fromAi").asBoolean()).isTrue();
        String first = host.g().path("line").path(0).path("name").asString("");
        for (int n = 2; ; n++) {
            assertThat(host.g().has("slot")).isFalse();
            host.act("place", "slot", 0);
            guest.act("place", "slot", n - 1);
            settle(all, g -> g.path("phase").asString("").equals("reveal"));
            JsonNode line = host.g().path("line");
            assertThat(line.size()).isEqualTo(n);
            for (int i = 1; i < n; i++)
                assertThat(line.path(i).path("value").asDouble()).isGreaterThan(1.1 * line.path(i - 1).path("value").asDouble() - 1e-9);
            int slot = host.g().path("slot").asInt();
            assertThat(host.g().path("ok").asBoolean()).isEqualTo(slot == 0);
            assertThat(guest.g().path("ok").asBoolean()).isEqualTo(slot == n - 1);
            host.act("next");
            settle(all, g -> g.path("phase").asString("").equals("place"));
            if (host.g().path("line").size() == 1) {
                assertThat(n).isEqualTo(4);
                break;
            }
        }
        assertThat(host.g().path("line").path(0).path("name").asString("")).isNotEqualTo(first);
    }

    Phone comeBack(Phone old, JsonNode save) {
        Phone p = new Phone();
        p.send(Map.of("t", "resume", "code", old.seat.path("code").asString(""), "token", old.seat.path("token").asString(""),
                "save", save.path("save").asString("")));
        return p;
    }

    void pointFor(List<Phone> all, int winner) {
        Phone teller = by(all, all.get(0).g().path("teller").asString("")), w = all.get(winner);
        int turn = teller.g().path("turn").asInt(), before = w.score();
        teller.act("awardPlayer", "id", w.id());
        settle(all, g -> g.path("turn").asInt() > turn);
        assertThat(w.score()).isEqualTo(before + 1);
    }

    int score(Phone seenBy, Phone who) {
        for (JsonNode p : seenBy.state.path("players")) if (p.path("id").asString("").equals(who.id())) return p.path("score").asInt();
        return -1;
    }

    @Test
    void roomComesBackAfterServerForgets() {
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "guess");
        settle(all, g -> true);
        int t = all.indexOf(by(all, all.get(0).g().path("teller").asString("")));
        int a = (t + 1) % 3, b = (t + 2) % 3;
        pointFor(all, a);
        all.forEach(p -> p.await(x -> x.save != null));
        // Ten telefon się blokuje i nie widzi następnego punktu ani nowego gracza.
        JsonNode stale = all.get(a).save;
        pointFor(all, b);
        Phone late = new Phone();
        late.send(Map.of("t", "join", "code", all.get(0).seat.path("code").asString(""), "name", "Nowy"));
        late.await(x -> x.state != null && x.save != null);
        all.forEach(p -> p.await(x -> x.state.path("players").size() == 4));
        assertThat(late.save.toString()).doesNotContain(late.seat.path("token").asString("")).doesNotContain("Nowy");
        JsonNode fresh = late.save;

        handler.forgetEverything();
        Phone a2 = comeBack(all.get(a), stale);
        a2.await(x -> x.state != null);
        assertThat(a2.state.path("players").size()).isEqualTo(3);
        assertThat(a2.state.has("game")).isFalse();
        assertThat(a2.state.path("notice").asString("")).contains("punkty");
        assertThat(score(a2, all.get(a))).isEqualTo(1);
        assertThat(score(a2, all.get(b))).isZero();
        // Nowszy zapis uzupełnia brakujący punkt i gracza, a powtórzony niczego nie dolicza.
        Phone late2 = comeBack(late, fresh);
        late2.await(x -> x.state != null && x.state.path("players").size() == 4);
        Phone b2 = comeBack(all.get(b), fresh);
        b2.await(x -> x.state != null);
        a2.await(x -> score(x, all.get(b)) == 1 && x.state.path("players").size() == 4);
        assertThat(score(b2, all.get(a))).isEqualTo(1);
        assertThat(score(b2, all.get(b))).isEqualTo(1);
        assertThat(a2.state.path("host").asString("")).isEqualTo(all.get(0).id());

        // Drugie wygaśnięcie z zapisem sprzed pierwszego też nie cofa punktów.
        b2.await(x -> x.save != null);
        JsonNode newest = b2.save;
        handler.forgetEverything();
        comeBack(all.get(a), stale).await(x -> x.state != null);
        Phone b3 = comeBack(all.get(b), newest);
        b3.await(x -> x.state != null && score(x, all.get(b)) == 1 && x.state.path("players").size() == 4);

        // Podrobiony zapis i telefon spoza pokoju nic nie odtworzą.
        handler.forgetEverything();
        String text = fresh.path("save").asString("");
        Phone forged = new Phone();
        forged.send(Map.of("t", "resume", "code", late.seat.path("code").asString(""), "token", late.seat.path("token").asString(""),
                "save", text.substring(0, 40) + (text.charAt(40) == 'A' ? 'B' : 'A') + text.substring(41)));
        forged.await(x -> x.gone != null);
        Phone stranger = new Phone();
        stranger.send(Map.of("t", "resume", "code", late.seat.path("code").asString(""), "token", "obcy", "save", text));
        stranger.await(x -> x.gone != null);
    }

    @Test
    void phoneComesBackAfterLosingConnection() {
        List<Phone> all = party(3);
        all.get(0).act("start", "game", "impostor");
        settle(all, g -> true);
        Phone lost = all.get(2);
        String word = lost.g().path("word").asString("");
        lost.ws.abort();
        all.get(0).await(p -> !p.state.path("players").path(2).path("online").asBoolean());

        Phone back = new Phone();
        back.send(Map.of("t", "resume", "code", lost.seat.path("code").asString(""), "token", lost.seat.path("token").asString("")));
        back.await(p -> p.state != null);
        assertThat(back.id()).isEqualTo(lost.id());
        assertThat(back.g().path("word").asString("")).isEqualTo(word);
    }

    @Test
    void wrongCodeAndDuplicateName() {
        List<Phone> all = party(1);
        Phone p = new Phone();
        p.send(Map.of("t", "join", "code", "QQQQ", "name", "X"));
        p.await(x -> x.error != null);
        p.error = null;
        p.send(Map.of("t", "join", "code", all.get(0).seat.path("code").asString(""), "name", "g0"));
        p.await(x -> x.error != null);
        assertThat(p.state).isNull();
    }
}
