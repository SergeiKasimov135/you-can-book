# Notification Service (ЛР4)

Отдельный Java 21 / Spring Boot 4.1.1 процесс получает события из Kafka и
доставляет уведомления подключённым пользователям по WebSocket. API Service
остаётся на Python и должен публиковать события по контракту ниже.

## Запуск

Из корня проекта:

```bash
docker compose up -d --build kafka notification
docker compose logs -f notification
```

Локально, если Kafka из Compose доступна на порту 29092:

```bash
cd notification-service
./gradlew bootRun
```

Параметры: `KAFKA_BOOTSTRAP_SERVERS` (по умолчанию `localhost:29092`),
`NOTIFICATION_TOPIC` (`notification-events`), `NOTIFICATION_PORT` (`8081`),
`JWT_SECRET` (должен совпадать с API Service). Compose передаёт сервису адрес
`kafka:19092` и тот же `JWT_SECRET`, что и API Service. Kafka topic создаётся
при запуске сервиса с одной партицией и одним брокером.

## Формат события Kafka

Значение записи — UTF-8 JSON. Ключ записи — строковый `eventId`, чтобы события
одного мероприятия сохраняли порядок в пределах партиции. Контракт версии 1:

```json
{
  "version": 1,
  "messageId": "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
  "type": "EVENT_CANCELLED",
  "occurredAt": "2030-11-10T18:00:00Z",
  "eventId": 12,
  "recipientUserIds": [3, 4],
  "details": {
    "eventTitle": "Концерт"
  }
}
```

`messageId` — UUID события, `occurredAt` — время в UTC ISO-8601.
`recipientUserIds` содержит уникальные положительные ID пользователей.
Поддерживаются типы:

| Тип | Получатели | Обязательные поля `details` |
| --- | --- | --- |
| `BOOKING_CREATED` | организатор | `eventTitle`, `bookingId` |
| `BOOKING_CANCELLED` | организатор | `eventTitle`, `bookingId` |
| `INVITATION_CREATED` | приглашённый | `eventTitle`, `inviterName` |
| `EVENT_RESCHEDULED` | пользователи с активной бронью | `eventTitle`, `eventDate`, `locationName` |
| `EVENT_CANCELLED` | пользователи с бронью до отмены | `eventTitle` |

Пустой список получателей публиковать не нужно. Неверные события сервис
записывает в журнал и пропускает. Kafka consumer подтверждает обработанную
запись после возврата обработчика.

## WebSocket

Адрес: `ws://localhost:8081/ws/notifications`. Первое сообщение клиента:

```json
{"type":"AUTH","token":"<JWT из POST /api/auth/login>"}
```

Сервис проверяет подпись HS256, срок действия и `sub` JWT. При успехе отвечает
`{"type":"AUTH_OK"}` и связывает соединение с ID пользователя. При ошибке
закрывает соединение. Пока авторизация не прошла, уведомления не доставляются.
После истечения JWT соединение исключается при следующей доставке; для
продолжения работы клиенту нужен новый токен и новое соединение.

Формат уведомления:

```json
{
  "messageId": "8f648851-3ed2-49f7-bf38-5d1a7ee4105a",
  "type": "EVENT_CANCELLED",
  "occurredAt": "2030-11-10T18:00:00Z",
  "eventId": 12,
  "text": "Мероприятие «Концерт» отменено."
}
```

В `demo/NotificationClient.java` находится отдельный Java-клиент без
дополнительных библиотек. После получения JWT через `/api/auth/login`:

```bash
cd notification-service
YCB_TOKEN='<access_token>' java demo/NotificationClient.java
```

Клиент выводит сообщения в консоль. Для другого адреса WebSocket задайте
`YCB_WS_URL`. Сначала дождитесь `AUTH_OK`, затем выполняйте операцию в API.

Пока Python producer не добавлен, Java-часть можно проверить вручную. В
`demo/sample-event.txt` замените `recipientUserIds: [1]` на ID пользователя из
JWT (`sub`), затем из корня проекта отправьте запись в Kafka:

```bash
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server localhost:19092 --topic notification-events \
  --property parse.key=true --property key.separator=: \
  < notification-service/demo/sample-event.txt
```

Строка перед двоеточием (`12`) — Kafka key, равный `eventId`. Подключённый
Java-клиент нужного пользователя должен вывести уведомление.

## Что нужно добавить в Python API Service

Python-код в этой части работы не изменён. Чтобы подключить поток событий:

1. Добавить Kafka producer (`kafka:19092` внутри Compose,
   `localhost:29092` при локальном запуске API) и сериализацию JSON по
   указанному контракту. В `docker-compose.yml` передать API Service адрес
   брокера и имя topic, когда producer будет реализован.
2. При успешном `BookingService.book` публиковать `BOOKING_CREATED` для
   `event.organizer_id`, если организатор существует. В `BookingService.cancel`
   публиковать `BOOKING_CANCELLED` для организатора.
3. В `FriendService.invite` публиковать `INVITATION_CREATED` для
   `invitee_id`. В `FriendService.respond(accept=True)` также учитывать
   создание брони: этот путь не вызывает `BookingService.book`.
4. В `CatalogService.update_event` использовать уже рассчитанные `recipients`
   и публиковать `EVENT_RESCHEDULED` при изменении даты или площадки;
   передавать полные новые дату и название площадки. В `cancel_event` брать
   `recipients` до отмены броней и публиковать `EVENT_CANCELLED`.
5. Рекомендуется таблица outbox: записывать событие в той же транзакции, что
   и бронь/мероприятие, и отправлять его в Kafka отдельным процессом API.
   Иначе сбой между commit БД и отправкой потеряет уведомление.

Сервис доставляет только подключённым клиентам. История уведомлений и доставка
после переподключения в ЛР4 не реализованы. Разворачивать один экземпляр
Notification Service: при нескольких экземплярах Kafka consumer group
отдаст каждое событие только одному из них, а WebSocket-клиенты могут быть
подключены к другому.
