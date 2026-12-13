"""Запуск отдельным процессом: python -m app.outbox_worker."""
import asyncio
import json
import logging
from datetime import timedelta
from uuid import uuid4

from aiokafka import AIOKafkaProducer
from sqlalchemy import func, or_, select, update

from app.config import get_settings
from app.db import SessionFactory, engine
from app.models import NotificationOutbox as Outbox

log = logging.getLogger("outbox")
settings = get_settings()


async def claim() -> Outbox | None:
    """Временно закрепляем одну запись. Транзакция завершится до вызова Kafka."""
    async with SessionFactory.begin() as session:
        row = await session.scalar(
            select(Outbox)
            .where(
                Outbox.sent_at.is_(None),
                Outbox.next_attempt_at <= func.now(),
                or_(Outbox.locked_until.is_(None), Outbox.locked_until <= func.now()),
            )
            .order_by(Outbox.id)
            .limit(1)
            .with_for_update(skip_locked=True)
        )
        if row is not None:
            # Новый идентификатор каждой аренды защищает от запоздалого подтверждения.
            row.locked_by = uuid4()
            row.locked_until = func.now() + timedelta(seconds=60)
        return row


async def finish(row: Outbox, error: Exception | None) -> None:
    stmt = update(Outbox).where(
        Outbox.id == row.id, Outbox.locked_by == row.locked_by, Outbox.sent_at.is_(None)
    ).values(locked_by=None, locked_until=None)
    if error is None:
        stmt = stmt.values(sent_at=func.now(), last_error=None)
    else:
        # С десятой ошибки задержка составляет пять минут.
        delay = 2 ** row.attempts if row.attempts < 9 else 300
        stmt = stmt.values(
            attempts=row.attempts + 1,
            next_attempt_at=func.now() + timedelta(seconds=delay),
            last_error=repr(error)[:2000],
        )
    async with SessionFactory.begin() as session:
        result = await session.execute(stmt)
        if not result.rowcount:
            log.warning("Аренда %s уже перешла другому процессу", row.message_id)


async def publish(producer: AIOKafkaProducer, row: Outbox) -> None:
    try:
        key = str(row.event_id).encode()
        message = json.dumps(row.payload, ensure_ascii=False).encode()
        await asyncio.wait_for(
            producer.send_and_wait(settings.notification_topic, key=key, value=message),
            timeout=30,
        )
    except Exception as exc:
        log.warning("Сбой отправки %s: %r", row.message_id, exc)
        await finish(row, exc)
    else:
        await finish(row, None)
        log.info("Kafka подтвердила %s", row.message_id)


async def process_pending(producer: AIOKafkaProducer) -> None:
    while True:
        row = await claim()
        if row is None:
            await asyncio.sleep(1)
            continue
        await publish(producer, row)


async def run() -> None:
    while True:
        producer = AIOKafkaProducer(
            bootstrap_servers=settings.kafka_bootstrap_servers, acks="all", request_timeout_ms=10000
        )
        try:
            await producer.start()
            await process_pending(producer)
        except Exception:
            log.exception("Повторное подключение через 5 секунд")
        finally:
            await producer.stop()
        await asyncio.sleep(5)


async def main() -> None:
    logging.basicConfig(level=logging.INFO)
    try:
        await run()
    finally:
        await engine.dispose()


if __name__ == "__main__":
    asyncio.run(main())
