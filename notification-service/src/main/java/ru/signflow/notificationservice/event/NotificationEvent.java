package ru.signflow.notificationservice.event;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Versioned JSON contract published to the notification-events Kafka topic. */
public record NotificationEvent(
        Integer version,
        String messageId,
        String type,
        String occurredAt,
        Long eventId,
        List<Long> recipientUserIds,
        Map<String, String> details
) {
    public void validate() {
        if (version == null || version != 1) {
            throw new IllegalArgumentException("Unsupported notification event version");
        }
        try {
            UUID.fromString(messageId);
            Instant.parse(occurredAt);
            NotificationEventType.valueOf(type);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new IllegalArgumentException("Invalid event ID, type or timestamp", ex);
        }
        if (eventId == null || eventId <= 0) {
            throw new IllegalArgumentException("eventId must be positive");
        }
        if (recipientUserIds == null || recipientUserIds.isEmpty()
                || recipientUserIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("recipientUserIds must contain positive IDs");
        }
        if (new HashSet<>(recipientUserIds).size() != recipientUserIds.size()) {
            throw new IllegalArgumentException("recipientUserIds must be unique");
        }
        if (details == null) {
            throw new IllegalArgumentException("details is required");
        }
    }
}
