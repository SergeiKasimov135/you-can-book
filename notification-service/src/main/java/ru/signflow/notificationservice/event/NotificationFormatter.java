package ru.signflow.notificationservice.event;

import org.springframework.stereotype.Component;

@Component
public class NotificationFormatter {
    public NotificationMessage format(NotificationEvent event) {
        event.validate();
        String title = required(event, "eventTitle");
        String text = switch (NotificationEventType.valueOf(event.type())) {
            case BOOKING_CREATED -> "Новая бронь №" + required(event, "bookingId")
                    + " на мероприятие «" + title + "».";
            case BOOKING_CANCELLED -> "Бронь №" + required(event, "bookingId")
                    + " на мероприятие «" + title + "» отменена.";
            case INVITATION_CREATED -> required(event, "inviterName")
                    + " приглашает вас на мероприятие «" + title + "».";
            case EVENT_RESCHEDULED -> "Изменились дата или место мероприятия «" + title
                    + "». Новые данные: " + required(event, "eventDate") + ", "
                    + required(event, "locationName") + ".";
            case EVENT_CANCELLED -> "Мероприятие «" + title + "» отменено.";
        };
        return new NotificationMessage(
                event.messageId(), event.type(), event.occurredAt(), event.eventId(), text
        );
    }

    private static String required(NotificationEvent event, String key) {
        String value = event.details().get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing event detail: " + key);
        }
        return value.trim();
    }
}
