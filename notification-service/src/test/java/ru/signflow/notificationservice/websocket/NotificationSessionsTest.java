package ru.signflow.notificationservice.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import ru.signflow.notificationservice.auth.AuthenticatedUser;

class NotificationSessionsTest {
    @Test
    void sendsOnlyToMatchingAuthenticatedUser() throws Exception {
        NotificationSessions sessions = new NotificationSessions();
        WebSocketSession target = mock(WebSocketSession.class);
        WebSocketSession other = mock(WebSocketSession.class);
        when(target.getId()).thenReturn("target");
        when(other.getId()).thenReturn("other");
        when(target.isOpen()).thenReturn(true);
        when(other.isOpen()).thenReturn(true);
        Instant expiry = Instant.now().plusSeconds(60);
        sessions.add(target, new AuthenticatedUser(42, expiry));
        sessions.add(other, new AuthenticatedUser(43, expiry));

        assertEquals(1, sessions.sendToUser(42, "hello"));
        verify(target).sendMessage(any(TextMessage.class));
        verify(other, never()).sendMessage(any(TextMessage.class));
    }
}
