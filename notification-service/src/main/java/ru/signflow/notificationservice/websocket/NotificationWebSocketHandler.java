package ru.signflow.notificationservice.websocket;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import ru.signflow.notificationservice.auth.AuthenticatedUser;
import ru.signflow.notificationservice.auth.JwtTokenVerifier;
import tools.jackson.databind.json.JsonMapper;

@Component
public class NotificationWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(NotificationWebSocketHandler.class);

    private final JsonMapper json;
    private final JwtTokenVerifier tokens;
    private final NotificationSessions sessions;

    public NotificationWebSocketHandler(JsonMapper json, JwtTokenVerifier tokens,
                                        NotificationSessions sessions) {
        this.json = json;
        this.tokens = tokens;
        this.sessions = sessions;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        if (sessions.isAuthenticated(session.getId())) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        try {
            AuthRequest request = json.readValue(message.getPayload(), AuthRequest.class);
            if (request == null || !"AUTH".equals(request.type())) {
                throw new IllegalArgumentException("First WebSocket frame must be AUTH");
            }
            AuthenticatedUser user = tokens.verify(request.token());
            sessions.add(session, user);
            sessions.sendToSession(session.getId(), "{\"type\":\"AUTH_OK\"}");
            log.info("WebSocket session {} authenticated for user {}", session.getId(), user.userId());
        } catch (RuntimeException ex) {
            log.warn("Rejected WebSocket authentication for session {}: {}",
                    session.getId(), ex.getMessage());
            session.close(CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws IOException {
        sessions.remove(session.getId());
        session.close(CloseStatus.SERVER_ERROR);
    }

    private record AuthRequest(String type, String token) {
    }
}
