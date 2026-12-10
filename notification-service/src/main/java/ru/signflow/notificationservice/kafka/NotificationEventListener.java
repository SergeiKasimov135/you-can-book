package ru.signflow.notificationservice.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import ru.signflow.notificationservice.event.NotificationEvent;
import ru.signflow.notificationservice.event.NotificationFormatter;
import ru.signflow.notificationservice.event.NotificationMessage;
import ru.signflow.notificationservice.websocket.NotificationSessions;
import tools.jackson.databind.json.JsonMapper;

@Component
public class NotificationEventListener {
    private static final Logger log = LoggerFactory.getLogger(NotificationEventListener.class);

    private final JsonMapper json;
    private final NotificationFormatter formatter;
    private final NotificationSessions sessions;

    public NotificationEventListener(JsonMapper json, NotificationFormatter formatter,
                                     NotificationSessions sessions) {
        this.json = json;
        this.formatter = formatter;
        this.sessions = sessions;
    }

    @KafkaListener(topics = "${app.kafka.topic}")
    public void receive(String payload) {
        final NotificationEvent event;
        final NotificationMessage message;
        final String text;
        try {
            event = json.readValue(payload, NotificationEvent.class);
            message = formatter.format(event);
            text = json.writeValueAsString(message);
        } catch (RuntimeException ex) {
            // A malformed event cannot be repaired by retrying the same Kafka record.
            log.warn("Discarding invalid notification event: {}", ex.getMessage());
            return;
        }

        int delivered = 0;
        for (Long userId : event.recipientUserIds()) {
            delivered += sessions.sendToUser(userId, text);
        }
        log.info("Notification {} ({}) sent to {} active WebSocket session(s)",
                event.messageId(), event.type(), delivered);
    }
}
