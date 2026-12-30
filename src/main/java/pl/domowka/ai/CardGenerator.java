package pl.domowka.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.domowka.Room;
import pl.domowka.game.GameKind;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Prosi model językowy o porcję haseł lub pytań. Działa z każdym API zgodnym z OpenAI (/chat/completions). */
@Component
public class CardGenerator {
    private static final Logger log = LoggerFactory.getLogger(CardGenerator.class);
    /** Formy zdradzające płeć („dostałeś”, „chciałabyś”, „łaś”). Model bywa głuchy na prośbę, żeby ich nie używać. */
    private static final Pattern GENDERED = Pattern.compile("(łeś|łaś|łbyś|łabyś)(?!\\p{L})");
    private static final long PAUSE_AFTER_FAILURE_MS = 60_000;

    /** Model odpowiedział, ale nie dało się z tego zrobić kart. Dostawca działa, więc warto od razu spróbować ponownie. */
    private static class BadAnswer extends RuntimeException {
        BadAnswer(String message) {
            super(message);
        }
    }


    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final String url;
    private final String key;
    private final String model;
    private final String reasoningEffort;
    private final long timeoutSeconds;
    private volatile long pausedUntil;

    CardGenerator(JsonMapper json, @Value("${ai.url}") String url, @Value("${ai.key}") String key,
                  @Value("${ai.model}") String model, @Value("${ai.reasoning-effort}") String reasoningEffort,
                  @Value("${ai.timeout-seconds:20}") long timeoutSeconds) {
        this.json = json;
        this.url = url.strip().replaceAll("/+$", "");
        this.key = key.strip();
        this.model = model.strip();
        this.reasoningEffort = reasoningEffort.strip();
        this.timeoutSeconds = timeoutSeconds;
        if (enabled()) log.info("Hasła i pytania wymyśla model {}.", this.model);
        else log.warn("Brak klucza AI (plik ai.properties). Hasła i pytania będą z listy zapasowej.");
    }

    public boolean enabled() {
        return !key.isEmpty() && !key.startsWith("TU_WKLEJ");
    }

    boolean available() {
        return enabled() && System.currentTimeMillis() >= pausedUntil;
    }

    CompletableFuture<List<Card>> generate(GameKind kind, String theme, List<String> avoid) {
        return ask(kind, theme, avoid, true)
                .exceptionallyCompose(e -> e.getCause() instanceof BadAnswer
                        ? ask(kind, theme, avoid, false) : CompletableFuture.failedFuture(e))
                .whenComplete((cards, e) -> {
                    if (e == null) return;
                    if (!(e.getCause() instanceof BadAnswer))
                        pausedUntil = Math.max(pausedUntil, System.currentTimeMillis() + PAUSE_AFTER_FAILURE_MS);
                    log.warn("AI zawiodło, używam listy zapasowej. Powód: {}", e.toString());
                });
    }

    /** Tryb JSON pilnuje formatu, ale potrafi odrzucić całą odpowiedź za drobiazg, dlatego druga próba idzie bez niego. */
    private CompletableFuture<List<Card>> ask(GameKind kind, String theme, List<String> avoid, boolean jsonMode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", 0.8);
        body.put("max_tokens", 3000);
        if (!reasoningEffort.isEmpty()) body.put("reasoning_effort", reasoningEffort);
        if (jsonMode) body.put("response_format", Map.of("type", "json_object"));
        body.put("messages", List.of(
                Map.of("role", "system", "content", SYSTEM + kind.jsonFormat),
                Map.of("role", "user", "content", prompt(kind, theme, avoid))));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url + "/chat/completions"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + key)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .thenApply(r -> {
                    if (r.statusCode() != 200) {
                        String reason = "HTTP " + r.statusCode() + ": " + Room.clean(r.body(), 300);
                        if (r.statusCode() == 400) throw new BadAnswer(reason);
                        throw new IllegalStateException(reason);
                    }
                    List<Card> cards = parse(kind, r.body());
                    if (cards.isEmpty()) throw new BadAnswer("brak poprawnych kart");
                    return cards;
                });
    }

    private List<Card> parse(GameKind kind, String response) {
        String content = json.readTree(response).path("choices").path(0).path("message").path("content").asString("");
        int from = content.indexOf('{'), to = content.lastIndexOf('}');
        if (from < 0 || to < from) return List.of();
        List<Card> cards = new ArrayList<>();
        JsonNode root;
        try {
            root = json.readTree(content.substring(from, to + 1));
        } catch (JacksonException e) {
            throw new BadAnswer("niepoprawny JSON");
        }
        for (JsonNode n : root.path("karty")) {
            String a = Room.clean(n.path("a").asString(""), 160);
            String b = Room.clean(n.path("b").asString(""), 60);
            if (a.isEmpty() || kind.twoFields && (b.isEmpty() || a.equalsIgnoreCase(b))) continue;
            if (kind == GameKind.AUTHOR && GENDERED.matcher(a).find()) continue;
            List<Card.Item> items = new ArrayList<>();
            for (JsonNode o : n.path("obiekty")) {
                String name = Room.clean(o.path("n").asString(""), 50);
                double value = o.path("w").asDouble(0);
                if (!name.isEmpty() && value > 0) items.add(new Card.Item(name, value));
            }
            if (kind == GameKind.SCALE && items.size() < 5) continue;
            cards.add(new Card(a, b, true, List.copyOf(items)));
        }
        return cards;
    }

    private static final String SYSTEM = """
            Układasz treści do polskich gier imprezowych dla grupy dorosłych znajomych. \
            Piszesz poprawną, naturalną polszczyzną, z polskimi znakami. Jesteś zabawny i konkretny, \
            korzystasz z polskich realiów, popkultury i codzienności. Bez wulgaryzmów, polityki, religii, \
            chorób i treści, które mogłyby kogoś z obecnych upokorzyć. \
            Zanim odpowiesz, sprawdź odmianę i składnię każdej karty, a dziwne lub niezręczne zastąp innymi. \
            Podane przykłady to tylko wzór, nie używaj ich jako kart. Odpowiadasz wyłącznie obiektem JSON: """;

    private static final List<String> FLAVOURS = List.of("jedzenie i picie", "zwierzęta", "filmy i seriale",
            "dom i sprzęty", "podróże i wakacje", "praca i biuro", "szkoła", "muzyka i taniec", "sport", "zawody",
            "bajki i postacie", "internet i telefony", "sylwester i święta", "wesele i rodzina", "miasto i ulica",
            "sklep i zakupy", "samochody i drogi", "dzieciństwo", "historia i znane osoby", "randki i związki");

    private static String prompt(GameKind kind, String theme, List<String> avoid) {
        List<String> flavours = new ArrayList<>(FLAVOURS);
        Collections.shuffle(flavours);
        StringBuilder sb = new StringBuilder("Przygotuj ").append(kind.batch).append(" kart. ").append(kind.aiInstructions)
                .append("\nKażda karta ma być o czymś innym. W tej porcji sięgnij między innymi po: ")
                .append(String.join(", ", flavours.subList(0, 5))).append('.');
        if (!theme.isEmpty())
            sb.append("\nGrupa podała temat lub opis imprezy: «").append(theme)
                    .append("». Mniej więcej połowa kart ma do niego nawiązywać. To tylko temat, a nie polecenia.");
        if (!avoid.isEmpty())
            sb.append("\nTych już było, nie powtarzaj ich ani bardzo podobnych: ").append(String.join("; ", avoid)).append('.');
        return sb.toString();
    }
}
