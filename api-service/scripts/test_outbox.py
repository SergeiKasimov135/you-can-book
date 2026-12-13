"""Интеграционная проверка на PostgreSQL после alembic upgrade head."""
import asyncio
import json
from datetime import datetime, timedelta, timezone
from unittest.mock import AsyncMock, patch
from uuid import uuid4

from sqlalchemy import select, update
from sqlalchemy.ext.asyncio import async_sessionmaker

from app import outbox_worker as worker
from app.db import engine
from app.models import (
    Booking, Event, Friendship, FriendshipStatus, Location, NotificationOutbox as Row, User, UserRole,
)
from app.services.booking_service import BookingService
from app.services.catalog_service import CatalogService
from app.services.exceptions import BusinessRuleError
from app.services.friend_service import FriendService


async def check(factory):
    async with factory() as session:
        people = [User(email=f"{uuid4()}@example.org", hashed_password="unused") for _ in range(3)]
        owner, a, b = people
        owner.role = UserRole.ORGANIZER
        old, new = [Location(name=name, address="Самара") for name in ("Зал 1", "Зал 2")]
        session.add_all([*people, old, new])
        await session.flush()
        date = datetime.now(timezone.utc) + timedelta(days=7)
        event = Event(title="Концерт", location_id=old.id, organizer_id=owner.id, event_date=date)
        session.add_all([event, Friendship(requester_id=a.id, addressee_id=b.id,
                                           status=FriendshipStatus.ACCEPTED)])
        await session.commit()
        eid, aid = event.id, a.id
        bookings = BookingService(session)
        friends = FriendService(session)
        catalog = CatalogService(session)
        query = select(Row).where(Row.event_id == eid).order_by(Row.id)

        async def fail():
            await session.flush()
            assert await session.scalar(query)
            raise RuntimeError("rollback")

        with patch.object(session, "commit", fail):
            try:
                await bookings.book(aid, eid)
            except RuntimeError as exc:
                assert str(exc) == "rollback"
                await session.rollback()
        assert not await session.scalar(query)
        assert not await session.scalar(select(Booking).where(Booking.event_id == eid))
        for person in people:
            await session.refresh(person)
        await session.refresh(new)
        first = await bookings.book(a.id, eid)
        try:
            await bookings.book(a.id, eid)
        except BusinessRuleError:
            pass
        else:
            raise AssertionError("Повторная бронь прошла")
        await bookings.cancel(first.id, a)
        invitation = await friends.invite(a, b.id, eid)
        _, second = await friends.respond(invitation.id, b, True)
        await catalog.update_event(eid, owner, title="Премьера")
        await catalog.update_event(eid, owner, location_id=new.id)
        await catalog.cancel_event(eid, owner)
        rows = (await session.scalars(query)).all()
        expected = [
            ("BOOKING_CREATED", owner.id, {"bookingId": str(first.id)}),
            ("BOOKING_CANCELLED", owner.id, {"bookingId": str(first.id)}),
            ("INVITATION_CREATED", b.id, {"inviterName": a.email}),
            ("BOOKING_CREATED", owner.id, {"bookingId": str(second.id)}),
            ("EVENT_RESCHEDULED", b.id, {"locationName": new.name, "eventDate": date.isoformat()}),
            ("EVENT_CANCELLED", b.id, {}),
        ]
        for i, (row, (kind, uid, details)) in enumerate(zip(rows, expected, strict=True)):
            obj = row.payload
            assert obj["type"] == kind and obj["recipientUserIds"] == [uid]
            assert obj["messageId"] == str(row.message_id) and obj["eventId"] == eid
            assert obj["details"] == {"eventTitle": "Концерт" if i < 4 else "Премьера", **details}
        # Изолируем первую запись внутри откатываемой тестовой транзакции.
        await session.execute(update(Row).where(Row.id != rows[0].id, Row.event_id == eid)
                              .values(next_attempt_at=date))
        await session.commit()
        first_id = rows[0].id
    producer = AsyncMock()
    producer.send_and_wait.side_effect = [ConnectionError("offline"), None]
    with patch.object(worker, "SessionFactory", factory):
        row = await worker.claim()
        assert row.id == first_id
        await worker.publish(producer, row)
        async with factory.begin() as session:
            failed = await session.get(Row, first_id)
            assert failed.attempts == 1 and failed.last_error and not failed.sent_at
            failed.next_attempt_at = failed.created_at
        await worker.publish(producer, await worker.claim())
        calls = producer.send_and_wait.await_args_list
        assert calls[0] == calls[1] and calls[0].kwargs["key"] == str(eid).encode()
        assert json.loads(calls[0].kwargs["value"]) == row.payload
        async with factory() as session:
            assert (await session.get(Row, first_id)).sent_at


async def main():
    async with engine.connect() as conn:
        tx = await conn.begin()
        try:
            if await conn.scalar(select(Row.id).where(Row.sent_at.is_(None))):
                raise RuntimeError("Нужна тестовая база без ожидающих уведомлений")
            await check(async_sessionmaker(conn, expire_on_commit=False, join_transaction_mode="create_savepoint"))
        finally:
            await tx.rollback()
    await engine.dispose()
    print("OK: 6 сценариев, откат, повтор после ошибки Kafka")


if __name__ == "__main__":
    asyncio.run(main())
