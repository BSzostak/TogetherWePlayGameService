package pl.domowka;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
class WebSocketConfig implements WebSocketConfigurer {
    private final RoomSocketHandler handler;

    WebSocketConfig(RoomSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Nie używamy ciasteczek, tożsamość gracza to token w wiadomości, więc źródło strony nie ma znaczenia.
        registry.addHandler(handler, "/ws").setAllowedOriginPatterns("*");
    }
}
