package pl.domowka;

import org.springframework.web.socket.WebSocketSession;

public class Player {
    public final String id;
    final String token;
    public final String name;
    public int score;
    WebSocketSession session;
    long lastSeen = System.currentTimeMillis();

    Player(String id, String token, String name) {
        this.id = id;
        this.token = token;
        this.name = name;
    }

    boolean online() {
        return session != null;
    }
}
