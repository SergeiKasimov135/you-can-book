package ru.signflow.notificationservice.event;

/** JSON message delivered to an authenticated WebSocket client. */
public record NotificationMessage(
        String messageId,
        String type,
        String occurredAt,
        Long eventId,
        String text
) {
}
