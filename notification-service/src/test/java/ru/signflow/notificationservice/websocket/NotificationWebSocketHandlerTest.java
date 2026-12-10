package ru.signflow.notificationservice.websocket;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import ru.signflow.notificationservice.auth.AuthenticatedUser;
import ru.signflow.notificationservice.auth.JwtTokenVerifier;
import tools.jackson.databind.json.JsonMapper;

class NotificationWebSocketHandlerTest {
    @Test
    void authenticatesFirstFrameAndRegistersSession() throws Exception {
        JwtTokenVerifier tokens = mock(JwtTokenVerifier.class);
        when(tokens.verify("signed-token"))
                .thenReturn(new AuthenticatedUser(42, Instant.now().plusSeconds(60)));
        NotificationSessions sessions = new NotificationSessions();
        WebSocketSession socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("socket-1");
        when(socket.isOpen()).thenReturn(true);
        NotificationWebSocketHandler handler = new NotificationWebSocketHandler(
                JsonMapper.builder().build(), tokens, sessions);

        handler.handleTextMessage(socket,
                new TextMessage("{\"type\":\"AUTH\",\"token\":\"signed-token\"}"));

        assertTrue(sessions.isAuthenticated("socket-1"));
        verify(socket).sendMessage(argThat(message ->
                message instanceof TextMessage text
                        && text.getPayload().contains("AUTH_OK")));
    }
}
