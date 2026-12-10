package ru.signflow.notificationservice.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationFormatterTest {
    private final NotificationFormatter formatter = new NotificationFormatter();

    @Test
    void formatsEventCancellationForExistingBookers() {
        var event = new NotificationEvent(1, "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
                "EVENT_CANCELLED", "2030-11-10T18:00:00Z", 12L, List.of(3L, 4L),
                Map.of("eventTitle", "Концерт"));

        NotificationMessage message = formatter.format(event);

        assertEquals("Мероприятие «Концерт» отменено.", message.text());
        assertEquals(event.messageId(), message.messageId());
    }

    @Test
    void rejectsDuplicateRecipients() {
        var event = new NotificationEvent(1, "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
                "EVENT_CANCELLED", "2030-11-10T18:00:00Z", 12L, List.of(3L, 3L),
                Map.of("eventTitle", "Концерт"));

        assertThrows(IllegalArgumentException.class, () -> formatter.format(event));
    }

    @Test
    void rejectsMissingRescheduleDetails() {
        var event = new NotificationEvent(1, "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
                "EVENT_RESCHEDULED", "2030-11-10T18:00:00Z", 12L, List.of(3L),
                Map.of("eventTitle", "Концерт", "eventDate", "2030-11-11T18:00:00Z"));

        assertThrows(IllegalArgumentException.class, () -> formatter.format(event));
    }
}
