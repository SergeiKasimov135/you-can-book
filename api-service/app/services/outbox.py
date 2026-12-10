from collections.abc import Iterable
from datetime import datetime, timezone
from uuid import uuid4

from sqlalchemy.ext.asyncio import AsyncSession

from app.models import Event, NotificationOutbox


def enqueue(session: AsyncSession, event: Event, kind: str,
            recipients: Iterable[int | None], **details: str) -> None:
    """Добавляет снимок события в транзакцию вызывающего сервиса."""
    ids = sorted({uid for uid in recipients if uid is not None})
    if not ids:
        return
    if event.id <= 0 or ids[0] <= 0:
        raise ValueError("ID мероприятия и получателей должны быть положительными")
    message_id = uuid4()
    payload = {
        "version": 1,
        "messageId": str(message_id),
        "type": kind,
        "occurredAt": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "eventId": event.id,
        "recipientUserIds": ids,
        "details": {"eventTitle": event.title, **details},
    }
    session.add(NotificationOutbox(message_id=message_id, event_id=event.id, payload=payload))
