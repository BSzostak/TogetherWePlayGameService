package pl.domowka;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Gdy AI odmawia (np. wyczerpany darmowy limit), gra toczy się dalej na liście zapasowej. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReserveTest {
    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void brokenAi(DynamicPropertyRegistry registry) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            ex.sendResponseHeaders(429, -1);
            ex.close();
        });
        server.start();
        registry.add("ai.url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
        registry.add("ai.key", () -> "test");
    }

    @Test
    void everyGameWorksWithoutAi() {
        PartyTest helper = new PartyTest();
        helper.port = port;
        List<PartyTest.Phone> all = helper.party(3);
        for (String game : List.of("guess", "impostor", "author", "five", "draw", "scale", "bomb")) {
            all.get(0).act("start", "game", game);
            for (PartyTest.Phone p : all) p.await(x -> x.state.path("game").asString("").equals(game));
            helper.settle(all, g -> true);
            assertThat(all.get(0).g().path("fromAi").asBoolean()).isFalse();
            all.get(0).act("endGame");
            for (PartyTest.Phone p : all) p.await(x -> !x.state.has("game"));
        }
    }
}
