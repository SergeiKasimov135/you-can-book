package ru.signflow.notificationservice.websocket;

import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import ru.signflow.notificationservice.auth.AuthenticatedUser;

@Component
public class NotificationSessions {
    private static final Logger log = LoggerFactory.getLogger(NotificationSessions.class);

    private final ConcurrentMap<String, Connection> bySession = new ConcurrentHashMap<>();
    private final ConcurrentMap<Long, Set<Connection>> byUser = new ConcurrentHashMap<>();

    public boolean isAuthenticated(String sessionId) {
        return bySession.containsKey(sessionId);
    }

    public void add(WebSocketSession session, AuthenticatedUser user) {
        var connection = new Connection(
                new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024),
                user.userId(), user.expiresAt()
        );
        if (bySession.putIfAbsent(session.getId(), connection) != null) {
            throw new IllegalStateException("WebSocket session is already authenticated");
        }
        byUser.computeIfAbsent(user.userId(), ignored -> ConcurrentHashMap.newKeySet())
                .add(connection);
    }

    public void remove(String sessionId) {
        Connection connection = bySession.remove(sessionId);
        if (connection != null) {
            byUser.computeIfPresent(connection.userId(), (ignored, connections) -> {
                connections.remove(connection);
                return connections.isEmpty() ? null : connections;
            });
        }
    }

    public void sendToSession(String sessionId, String text) throws IOException {
        Connection connection = bySession.get(sessionId);
        if (connection == null) {
            throw new IOException("WebSocket session is not authenticated");
        }
        connection.session().sendMessage(new TextMessage(text));
    }

    public int sendToUser(long userId, String text) {
        Set<Connection> connections = byUser.get(userId);
        if (connections == null) {
            return 0;
        }
        int delivered = 0;
        for (Connection connection : connections) {
            if (!connection.session().isOpen() || !Instant.now().isBefore(connection.expiresAt())) {
                disconnect(connection);
                continue;
            }
            try {
                connection.session().sendMessage(new TextMessage(text));
                delivered++;
            } catch (IOException | IllegalStateException ex) {
                log.warn("Failed to send to WebSocket session {}: {}",
                        connection.session().getId(), ex.getMessage());
                disconnect(connection);
            }
        }
        return delivered;
    }

    private void disconnect(Connection connection) {
        remove(connection.session().getId());
        try {
            connection.session().close(CloseStatus.POLICY_VIOLATION);
        } catch (IOException ignored) {
            // The session has already been removed from the registry.
        }
    }

    private record Connection(WebSocketSession session, long userId, Instant expiresAt) {
    }
}
