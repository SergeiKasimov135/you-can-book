package ru.signflow.notificationservice.kafka;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import ru.signflow.notificationservice.event.NotificationFormatter;
import ru.signflow.notificationservice.websocket.NotificationSessions;
import tools.jackson.databind.json.JsonMapper;

class NotificationEventListenerTest {
    private final NotificationSessions sessions = mock(NotificationSessions.class);
    private final NotificationEventListener listener = new NotificationEventListener(
            JsonMapper.builder().build(), new NotificationFormatter(), sessions);

    @Test
    void routesParsedKafkaEventToEachRecipient() {
        listener.receive("""
                {
                  "version": 1,
                  "messageId": "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
                  "type": "EVENT_CANCELLED",
                  "occurredAt": "2030-11-10T18:00:00Z",
                  "eventId": 12,
                  "recipientUserIds": [3, 4],
                  "details": {"eventTitle": "Концерт"}
                }
                """);

        verify(sessions).sendToUser(eq(3L), contains("Мероприятие"));
        verify(sessions).sendToUser(eq(4L), contains("Мероприятие"));
    }

    @Test
    void discardsMalformedEventsWithoutSending() {
        listener.receive("{\"type\":\"EVENT_CANCELLED\"}");

        verifyNoInteractions(sessions);
    }
}
